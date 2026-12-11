/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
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
import com.epam.pipeline.entity.datastorage.TemporaryCredentials;
import com.epam.pipeline.entity.datastorage.DataStorageException;
import com.microsoft.azure.storage.blob.StorageException;
import com.microsoft.azure.storage.blob.models.StorageErrorException;
import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StorageRetryTest {

    private static final int SERVER_ERROR = 503;
    private static final int FORBIDDEN = 403;
    private static final int THROTTLED = 429;
    private static final int NOT_FOUND = 404;
    private static final long EXPIRING_MINUTES = 5L;
    private static final DateTimeFormatter EXPIRATION_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z");

    @Test
    void shouldRetryOnlyTransientS3Failures() {
        assertTrue(S3FileManager.isRetryable(serviceException(SERVER_ERROR, "InternalError")));
        assertTrue(S3FileManager.isRetryable(serviceException(FORBIDDEN, "SlowDown")));
        assertTrue(S3FileManager.isRetryable(new AmazonClientException("Unable to execute HTTP request")));
        assertFalse(S3FileManager.isRetryable(serviceException(FORBIDDEN, "AccessDenied")));
        assertFalse(S3FileManager.isRetryable(serviceException(NOT_FOUND, "NoSuchBucket")));
        assertFalse(S3FileManager.isRetryable(new IllegalStateException("not an SDK error")));
    }

    @Test
    void shouldRetryOnlyTransientAzureFailures() {
        assertTrue(AzureBlobManager.isRetryable(azure(storageException(SERVER_ERROR))));
        assertTrue(AzureBlobManager.isRetryable(azure(storageException(THROTTLED))));
        assertTrue(AzureBlobManager.isRetryable(azure(new java.io.IOException("connection reset"))));
        assertFalse(AzureBlobManager.isRetryable(azure(storageException(FORBIDDEN))));
        assertFalse(AzureBlobManager.isRetryable(azure(mock(StorageErrorException.class))));
    }

    @Test
    void shouldBuildAzureContainerAgainWhenCredentialsExpireSoon() {
        final AtomicInteger loads = new AtomicInteger();
        final AzureBlobManager.RefreshableContainer expiring = new AzureBlobManager.RefreshableContainer(
            "container", () -> {
                loads.incrementAndGet();
                return credentials(ZonedDateTime.now(ZoneOffset.UTC).plusMinutes(EXPIRING_MINUTES));
            });

        expiring.get();
        expiring.get();
        assertEquals(2, loads.get());

        loads.set(0);
        final AzureBlobManager.RefreshableContainer valid = new AzureBlobManager.RefreshableContainer(
            "container", () -> {
                loads.incrementAndGet();
                return credentials(ZonedDateTime.now(ZoneOffset.UTC).plusHours(1));
            });

        assertSame(valid.get(), valid.get());
        assertEquals(1, loads.get());
    }

    @Test
    void shouldNotRefreshS3CredentialsWithoutExpiration() {
        final AtomicInteger loads = new AtomicInteger();
        final S3FileManager.CloudPipelineRefreshableAWSCredentialsProvider provider =
            new S3FileManager.CloudPipelineRefreshableAWSCredentialsProvider(() -> {
                loads.incrementAndGet();
                return TemporaryCredentials.builder().keyId("key").accessKey("secret").token("token")
                        .region("us-east-1").build();
            });

        provider.getCredentials();
        provider.getCredentials();

        assertEquals(1, loads.get());
        assertEquals("us-east-1", provider.getRegion());
    }

    private static TemporaryCredentials credentials(final ZonedDateTime expiration) {
        return TemporaryCredentials.builder()
                .accessKey("account")
                .token("?sv=2020-08-04&sig=signature")
                .expirationTime(EXPIRATION_FORMAT.format(expiration))
                .build();
    }

    private static AmazonServiceException serviceException(final int status, final String code) {
        final AmazonServiceException e = new AmazonServiceException(code);
        e.setStatusCode(status);
        e.setErrorCode(code);
        return e;
    }

    private static StorageException storageException(final int status) {
        final StorageException e = mock(StorageException.class);
        when(e.statusCode()).thenReturn(status);
        return e;
    }

    private static DataStorageException azure(final Throwable cause) {
        return new DataStorageException(cause.getMessage(), cause);
    }
}
