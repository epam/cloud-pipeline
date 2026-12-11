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

package com.epam.pipeline.elasticsearchagent.utils;

import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.common.util.concurrent.EsRejectedExecutionException;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BulkRetryTest {

    private static final String INDEX = "cp-s3-file-1";
    private static final int ATTEMPTS = 3;

    @Test
    void shouldSendAgainOnlyTheRejectedDocuments() {
        final List<List<String>> sent = new ArrayList<>();
        final List<DocWriteRequest> requests = Arrays.asList(request("a"), request("b"), request("c"));

        final BulkResponse response = BulkRetry.send(bulk -> {
            final List<String> ids = new ArrayList<>();
            bulk.forEach(request -> ids.add(request.id()));
            sent.add(ids);
            final BulkItemResponse[] items = new BulkItemResponse[bulk.size()];
            for (int i = 0; i < items.length; i++) {
                final String id = bulk.get(i).id();
                items[i] = sent.size() == 1 && !"a".equals(id) ? rejected(i, id) : indexed(i, id);
            }
            return new BulkResponse(items, 1);
        }, requests, ATTEMPTS, Duration.ZERO);

        assertEquals(Arrays.asList(Arrays.asList("a", "b", "c"), Arrays.asList("b", "c")), sent);
        assertFalse(response.hasFailures());
        assertEquals(3, response.getItems().length);
    }

    @Test
    void shouldKeepDocumentsRejectedOnEveryAttemptAsFailed() {
        final List<DocWriteRequest> requests = Arrays.asList(request("a"), request("b"));
        final int[] calls = {0};

        final BulkResponse response = BulkRetry.send(bulk -> {
            calls[0]++;
            final BulkItemResponse[] items = new BulkItemResponse[bulk.size()];
            for (int i = 0; i < items.length; i++) {
                items[i] = "b".equals(bulk.get(i).id()) ? rejected(i, "b") : indexed(i, bulk.get(i).id());
            }
            return new BulkResponse(items, 1);
        }, requests, ATTEMPTS, Duration.ZERO);

        assertEquals(ATTEMPTS, calls[0]);
        assertTrue(response.getItems()[1].isFailed());
        assertFalse(response.getItems()[0].isFailed());
    }

    @Test
    void shouldNotSendAgainABulkThatFailedAsAWhole() {
        final int[] calls = {0};

        assertThrows(IllegalStateException.class, () -> BulkRetry.send(bulk -> {
            calls[0]++;
            throw new IllegalStateException("Failed to insert Elasticsearch documents: timeout");
        }, Arrays.asList(request("a")), ATTEMPTS, Duration.ZERO));
        assertEquals(1, calls[0]);
    }

    private static DocWriteRequest request(final String id) {
        return new IndexRequest(INDEX, "_doc", id);
    }

    private static BulkItemResponse indexed(final int position, final String id) {
        return new BulkItemResponse(position, DocWriteRequest.OpType.INDEX,
                new IndexResponse(new ShardId(new Index(INDEX, "uuid"), 0), "_doc", id, 1, 1, 1, true));
    }

    private static BulkItemResponse rejected(final int position, final String id) {
        return new BulkItemResponse(position, DocWriteRequest.OpType.INDEX,
                new BulkItemResponse.Failure(INDEX, "_doc", id, new EsRejectedExecutionException("queue is full")));
    }
}
