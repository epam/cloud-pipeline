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

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.ListObjectsV2Request;
import com.amazonaws.services.s3.model.ListObjectsV2Result;
import com.amazonaws.services.s3.model.S3ObjectSummary;
import com.epam.pipeline.elasticsearchagent.utils.ListingCheckpoint;
import com.epam.pipeline.elasticsearchagent.utils.ListingPosition;
import com.google.api.gax.paging.Page;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.Storage;
import com.microsoft.azure.storage.blob.ContainerURL;
import com.microsoft.azure.storage.blob.models.ContainerListBlobFlatSegmentResponse;
import com.microsoft.azure.storage.blob.models.ListBlobsFlatSegmentResponse;
import io.reactivex.Single;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ListingResumeTest {

    private static final String BUCKET = "bucket";

    @Test
    void shouldResumeS3ListingAfterTheLastKeyAndTellTheLastKeyOfEachPage() {
        final AmazonS3 client = mock(AmazonS3.class);
        when(client.listObjectsV2(any(ListObjectsV2Request.class)))
                .thenReturn(page(true, "next", "a/1", "a/2"))
                .thenReturn(page(false, null, "b/1"));
        final List<String> positions = new ArrayList<>();

        final S3FileManager.S3PageIterator iterator = new S3FileManager.S3PageIterator(client, BUCKET, "",
                new ListingPosition("0/9", positions::add));
        iterator.next();
        iterator.next();

        assertFalse(iterator.hasNext());
        assertEquals(Collections.singletonList("a/2"), positions);
        final ArgumentCaptor<ListObjectsV2Request> requests = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        verify(client, times(2)).listObjectsV2(requests.capture());
        assertEquals("0/9", requests.getAllValues().get(0).getStartAfter());
        assertNull(requests.getAllValues().get(1).getStartAfter());
        assertEquals("next", requests.getAllValues().get(1).getContinuationToken());
    }

    @Test
    void shouldResumeAzureListingFromTheMarkerAndTellTheMarkerOfEachPage() {
        final ContainerURL container = mock(ContainerURL.class);
        final ContainerListBlobFlatSegmentResponse first = segment("m2");
        final ContainerListBlobFlatSegmentResponse last = segment(null);
        when(container.listBlobsFlatSegment(any(), any()))
                .thenReturn(Single.just(first))
                .thenReturn(Single.just(last));
        final List<String> positions = new ArrayList<>();

        final AzureBlobManager.AzureFlatSegmentIterator iterator = new AzureBlobManager.AzureFlatSegmentIterator(
                () -> container, "", new ListingPosition("m1", positions::add));
        iterator.next();
        iterator.next();

        assertFalse(iterator.hasNext());
        assertEquals(Collections.singletonList("m2"), positions);
        verify(container).listBlobsFlatSegment(eq("m1"), any());
        verify(container).listBlobsFlatSegment(eq("m2"), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldResumeGcsListingFromThePageTokenAndTellTheTokenOfEachPage() {
        final Storage storage = mock(Storage.class);
        final Page<Blob> first = mock(Page.class);
        final Page<Blob> second = mock(Page.class);
        when(storage.list(eq(BUCKET), any(Storage.BlobListOption.class), any(Storage.BlobListOption.class)))
                .thenReturn(first);
        when(first.hasNextPage()).thenReturn(true);
        when(first.getNextPageToken()).thenReturn("t2");
        when(first.getNextPage()).thenReturn(second);
        when(second.hasNextPage()).thenReturn(false);
        final List<String> positions = new ArrayList<>();

        final GsBucketFileManager.GsPageIterator iterator = new GsBucketFileManager.GsPageIterator(storage, BUCKET,
                "", new ListingPosition("t1", positions::add));
        iterator.next();
        iterator.next();

        assertFalse(iterator.hasNext());
        assertEquals(Collections.singletonList("t2"), positions);
    }

    @Test
    void shouldSavePositionOnlyAfterTheDocumentsBeforeItAreWritten() {
        final List<String> sent = new ArrayList<>();
        final IndexRequestContainer container = new IndexRequestContainer(requests -> {
            requests.forEach(request -> sent.add(request.id()));
            return null;
        }, 1000);
        final List<String> saved = new ArrayList<>();
        final ListingCheckpoint checkpoint = new ListingCheckpoint(container, position -> {
            assertEquals(3, sent.size());
            saved.add(position);
        }, 3);

        container.add(new IndexRequest("index", "_doc", "1", ElasticStackVersion.V6));
        checkpoint.onPage("p1");
        container.add(new IndexRequest("index", "_doc", "2", ElasticStackVersion.V6));
        container.add(new IndexRequest("index", "_doc", "3", ElasticStackVersion.V6));
        checkpoint.onPage("p2");
        checkpoint.onPage(null);

        assertEquals(Collections.singletonList("p2"), saved);
        assertEquals(Arrays.asList("1", "2", "3"), sent);
    }

    private static ListObjectsV2Result page(final boolean truncated, final String token, final String... keys) {
        final ListObjectsV2Result result = new ListObjectsV2Result();
        result.setTruncated(truncated);
        result.setNextContinuationToken(token);
        for (String key : keys) {
            final S3ObjectSummary summary = new S3ObjectSummary();
            summary.setKey(key);
            summary.setLastModified(new java.util.Date());
            result.getObjectSummaries().add(summary);
        }
        return result;
    }

    private static ContainerListBlobFlatSegmentResponse segment(final String nextMarker) {
        final ContainerListBlobFlatSegmentResponse response = mock(ContainerListBlobFlatSegmentResponse.class);
        when(response.body()).thenReturn(new ListBlobsFlatSegmentResponse().withNextMarker(nextMarker));
        return response;
    }
}
