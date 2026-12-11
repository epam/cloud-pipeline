/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.epam.pipeline.elasticsearchagent.service.impl;

import com.amazonaws.AmazonClientException;
import com.amazonaws.AmazonServiceException;
import com.amazonaws.auth.AWSCredentials;
import com.amazonaws.auth.AWSCredentialsProvider;
import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicSessionCredentials;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import com.amazonaws.services.s3.model.GetObjectRequest;
import com.amazonaws.services.s3.model.ListObjectsV2Request;
import com.amazonaws.services.s3.model.ListObjectsV2Result;
import com.amazonaws.services.s3.model.ListVersionsRequest;
import com.amazonaws.services.s3.model.S3Object;
import com.amazonaws.services.s3.model.S3ObjectSummary;
import com.amazonaws.services.s3.model.S3VersionSummary;
import com.amazonaws.services.s3.model.VersionListing;
import com.epam.pipeline.elasticsearchagent.utils.ListingPosition;
import com.epam.pipeline.elasticsearchagent.utils.Retry;
import com.epam.pipeline.elasticsearchagent.service.ObjectStorageFileManager;
import com.epam.pipeline.elasticsearchagent.utils.ESConstants;
import com.epam.pipeline.entity.datastorage.DataStorageFile;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.datastorage.TemporaryCredentials;
import com.epam.pipeline.utils.StreamUtils;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.Set;
import java.util.HashSet;
import java.util.Arrays;
import java.io.InputStream;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;


public class S3FileManager implements ObjectStorageFileManager {

    private static final int HTTP_SERVER_ERROR = 500;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final Set<String> THROTTLING_ERRORS = new HashSet<>(Arrays.asList(
            "SlowDown", "Throttling", "ThrottlingException", "RequestTimeout"));

    private static final String DELIMITER = "/";
    @Getter
    private final DataStorageType type = DataStorageType.S3;

    public S3FileManager() {
        //
    }


    @Override
    public Stream<DataStorageFile> files(final String storage, final String path,
                                         final Supplier<TemporaryCredentials> credentialsSupplier) {
        return files(storage, path, credentialsSupplier, ListingPosition.NONE);
    }

    /**
     * Lists the files after the key the position resumes from: S3 lists the keys in their order, so the last key
     * of a page is where the listing resumes after it.
     */
    @Override
    public Stream<DataStorageFile> files(final String storage, final String path,
                                         final Supplier<TemporaryCredentials> credentialsSupplier,
                                         final ListingPosition position) {
        // refreshable: listing a large bucket can outlast its temporary credentials
        final AmazonS3 client = getS3Client(credentialsSupplier);
        return StreamUtils.from(new S3PageIterator(client, storage, path, position))
                .flatMap(List::stream);
    }

    public InputStream readFileContent(final String storage, final String path,
                                       final Supplier<TemporaryCredentials> credentialsSupplier) {
        final AmazonS3 client = getS3Client(credentialsSupplier.get());
        final S3Object object = client.getObject(new GetObjectRequest(storage, path));
        return object.getObjectContent();
    }

    public void deleteFile(final String storage, final String path,
                           final Supplier<TemporaryCredentials> credentialsSupplier) {
        final AmazonS3 client = getS3Client(credentialsSupplier.get());
        client.deleteObject(storage, path);
    }

    @Override
    public Stream<DataStorageFile> versions(final String storage,
                                            final String path,
                                            final Supplier<TemporaryCredentials> credentialsSupplier,
                                            final boolean showDeleted) {
        final AmazonS3 client = getS3Client(credentialsSupplier);
        return StreamUtils.from(new S3VersionPageIterator(client, storage, path))
                .flatMap(List::stream)
                .filter(f -> showDeleted || !f.getDeleteMarker());
    }

    private AmazonS3 getS3Client(final TemporaryCredentials credentials) {
        BasicSessionCredentials sessionCredentials = new BasicSessionCredentials(credentials.getKeyId(),
                credentials.getAccessKey(), credentials.getToken());

        return AmazonS3ClientBuilder.standard()
                .withCredentials(new AWSStaticCredentialsProvider(sessionCredentials))
                .withRegion(credentials.getRegion())
                .build();
    }

    private AmazonS3 getS3Client(final Supplier<TemporaryCredentials> credentialsSupplier) {
        final CloudPipelineRefreshableAWSCredentialsProvider credentialsProvider =
                new CloudPipelineRefreshableAWSCredentialsProvider(credentialsSupplier);
        return AmazonS3ClientBuilder.standard()
                .withCredentials(credentialsProvider)
                .withRegion(credentialsProvider.getRegion())
                .build();
    }

    /**
     * A failure worth another attempt, after the SDK's own retries: the service failed or throttled, or the
     * connection did. Not an access, a missing bucket or another client error, which fail the storage at once.
     */
    static boolean isRetryable(final RuntimeException e) {
        if (e instanceof AmazonServiceException) {
            final AmazonServiceException serviceException = (AmazonServiceException) e;
            return serviceException.getStatusCode() >= HTTP_SERVER_ERROR
                    || serviceException.getStatusCode() == HTTP_TOO_MANY_REQUESTS
                    || THROTTLING_ERRORS.contains(serviceException.getErrorCode());
        }
        return e instanceof AmazonClientException && ((AmazonClientException) e).isRetryable();
    }

    @RequiredArgsConstructor
    public static class CloudPipelineRefreshableAWSCredentialsProvider implements AWSCredentialsProvider {

        private static final Duration DEFAULT_EXPIRE_DURATION = Duration.ofMinutes(15);
        private static final DateTimeFormatter TEMPORARY_CREDENTIALS_DATE_TIME_FORMATTER =
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z");

        private final Supplier<TemporaryCredentials> credentialsSupplier;

        private AWSCredentials credentials;
        private ZonedDateTime expiration;
        private String region;

        @Override
        public synchronized AWSCredentials getCredentials() {
            if (isCredentialsExpired()) {
                refresh();
            }
            return credentials;
        }

        private boolean isCredentialsExpired() {
            return credentials == null || expiration != null
                    && Duration.between(ZonedDateTime.now(), expiration).compareTo(DEFAULT_EXPIRE_DURATION) < 0;
        }

        @Override
        public synchronized void refresh() {
            final TemporaryCredentials temporaryCredentials = credentialsSupplier.get();
            credentials = new BasicSessionCredentials(temporaryCredentials.getKeyId(),
                    temporaryCredentials.getAccessKey(),
                    temporaryCredentials.getToken());
            // the credentials of a region with its own S3 endpoint have no expiration: they never expire
            expiration = StringUtils.isBlank(temporaryCredentials.getExpirationTime())
                    ? null
                    : ZonedDateTime.parse(temporaryCredentials.getExpirationTime(),
                            TEMPORARY_CREDENTIALS_DATE_TIME_FORMATTER);
            region = temporaryCredentials.getRegion();
        }

        public synchronized String getRegion() {
            getCredentials();
            return region;
        }
    }

    public static class S3PageIterator implements Iterator<List<DataStorageFile>> {

        private final AmazonS3 client;
        private final String bucket;
        private final String path;
        private final ListingPosition position;

        private String continuationToken;
        private List<DataStorageFile> items;
        private String lastKey;

        public S3PageIterator(final AmazonS3 client, final String bucket, final String path) {
            this(client, bucket, path, ListingPosition.NONE);
        }

        public S3PageIterator(final AmazonS3 client, final String bucket, final String path,
                              final ListingPosition position) {
            this.client = client;
            this.bucket = bucket;
            this.path = path;
            this.position = position;
        }

        @Override
        public boolean hasNext() {
            return items == null || StringUtils.isNotBlank(continuationToken);
        }

        @Override
        public List<DataStorageFile> next() {
            if (items != null && lastKey != null) {
                position.getOnPage().accept(lastKey);
            }
            final ListObjectsV2Request request = new ListObjectsV2Request()
                    .withBucketName(bucket)
                    .withPrefix(path)
                    .withContinuationToken(continuationToken);
            if (items == null && StringUtils.isNotBlank(position.getResumeFrom())) {
                request.withStartAfter(position.getResumeFrom());
            }
            final ListObjectsV2Result objectsListing = Retry.call("list S3 bucket " + bucket,
                S3FileManager::isRetryable, () -> client.listObjectsV2(request));
            continuationToken = objectsListing.isTruncated() ? objectsListing.getNextContinuationToken() : null;
            final List<S3ObjectSummary> summaries = objectsListing.getObjectSummaries();
            if (!summaries.isEmpty()) {
                lastKey = summaries.get(summaries.size() - 1).getKey();
            }
            items = objectsListing.getObjectSummaries()
                .stream()
                .filter(file -> !StringUtils.endsWithIgnoreCase(file.getKey(),
                                                                ESConstants.HIDDEN_FILE_NAME.toLowerCase()))
                .filter(file -> !StringUtils.endsWithIgnoreCase(file.getKey(), S3FileManager.DELIMITER))
                .map(this::convertToStorageFile)
                .collect(Collectors.toList());
            return items;
        }

        private DataStorageFile convertToStorageFile(final S3ObjectSummary s3ObjectSummary) {
            final DataStorageFile file = new DataStorageFile();
            file.setName(s3ObjectSummary.getKey());
            file.setPath(s3ObjectSummary.getKey());
            file.setSize(s3ObjectSummary.getSize());
            file.setVersion(null);
            file.setChanged(ESConstants.formatFileDate(s3ObjectSummary.getLastModified()));
            file.setDeleteMarker(null);
            file.setLabels(Optional.ofNullable(s3ObjectSummary.getStorageClass())
                               .map(it -> Collections.singletonMap(ESConstants.STORAGE_CLASS_LABEL, it))
                               .orElseGet(Collections::emptyMap));
            return file;
        }
    }

    @RequiredArgsConstructor
    private static final class S3VersionPageIterator implements Iterator<List<DataStorageFile>> {

        private final AmazonS3 client;
        private final String bucket;
        private final String path;

        private String nextKeyMarker;
        private String nextVersionIdMarker;
        private List<DataStorageFile> items;

        @Override
        public boolean hasNext() {
            return items == null
                    || StringUtils.isNotBlank(nextKeyMarker)
                    || StringUtils.isNotBlank(nextVersionIdMarker);
        }

        @Override
        public List<DataStorageFile> next() {
            final VersionListing versionListing = Retry.call("list S3 bucket versions " + bucket,
                S3FileManager::isRetryable, () -> client.listVersions(new ListVersionsRequest()
                    .withBucketName(bucket)
                    .withPrefix(path)
                    .withKeyMarker(nextKeyMarker)
                    .withVersionIdMarker(nextVersionIdMarker)));
            if (versionListing.isTruncated()) {
                nextKeyMarker = versionListing.getNextKeyMarker();
                nextVersionIdMarker = versionListing.getNextVersionIdMarker();
            } else {
                nextKeyMarker = null;
                nextVersionIdMarker = null;
            }
            items = versionListing.getVersionSummaries()
                    .stream()
                    .filter(file -> !StringUtils.endsWithIgnoreCase(file.getKey(),
                            ESConstants.HIDDEN_FILE_NAME.toLowerCase()))
                    .filter(file -> !StringUtils.endsWithIgnoreCase(file.getKey(), S3FileManager.DELIMITER))
                    .map(this::convertToStorageFile)
                    .collect(Collectors.toList());
            return items;
        }

        private DataStorageFile convertToStorageFile(final S3VersionSummary summary) {
            final DataStorageFile file = new DataStorageFile();
            file.setName(FilenameUtils.getName(summary.getKey()));
            file.setPath(summary.getKey());
            file.setSize(summary.getSize());
            if (summary.getVersionId() != null && !summary.getVersionId().equals("null")) {
                file.setVersion(summary.getVersionId());
            }
            file.setChanged(ESConstants.formatFileDate(summary.getLastModified()));
            file.setDeleteMarker(summary.isDeleteMarker());
            final Map<String, String> labels = new HashMap<>();
            labels.put("LATEST", BooleanUtils.toStringTrueFalse(summary.isLatest()));
            Optional.ofNullable(summary.getStorageClass())
                    .ifPresent(it -> labels.put(ESConstants.STORAGE_CLASS_LABEL, it));
            file.setLabels(labels);
            file.setLatest(summary.isLatest());
            return file;
        }
    }
}
