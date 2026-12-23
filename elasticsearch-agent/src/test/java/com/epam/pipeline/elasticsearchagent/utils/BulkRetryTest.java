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

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearch.model.BulkResponse;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkItemResponseV6;
import com.epam.pipeline.elasticsearch.model.v7.action.bulk.BulkItemResponseV7;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.common.util.concurrent.EsRejectedExecutionException;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.opensearch.core.bulk.OperationType;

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
    private static final int TOO_MANY_REQUESTS = 429;
    private static final int CREATED = 201;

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
            return () -> items;
        }, requests, ATTEMPTS, Duration.ZERO);

        assertEquals(Arrays.asList(Arrays.asList("a", "b", "c"), Arrays.asList("b", "c")), sent);
        assertFalse(Arrays.stream(response.getItems()).anyMatch(BulkItemResponse::isFailed));
        assertEquals(3, response.getItems().length);
    }

    @Test
    void shouldSendAgainTheDocumentsOpenSearchRejected() {
        final List<List<String>> sent = new ArrayList<>();

        final BulkResponse response = BulkRetry.send(bulk -> {
            final List<String> ids = new ArrayList<>();
            bulk.forEach(request -> ids.add(request.id()));
            sent.add(ids);
            final BulkItemResponse[] items = bulk.stream()
                    .map(request -> openSearchItem(request.id(), sent.size() == 1 ? TOO_MANY_REQUESTS : CREATED))
                    .toArray(BulkItemResponse[]::new);
            return () -> items;
        }, Arrays.asList(request("a")), ATTEMPTS, Duration.ZERO);

        assertEquals(Arrays.asList(Arrays.asList("a"), Arrays.asList("a")), sent);
        assertFalse(response.getItems()[0].isFailed());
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
            return () -> items;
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
        return new IndexRequest(INDEX, "_doc", id, ElasticStackVersion.V6);
    }

    private static BulkItemResponse indexed(final int position, final String id) {
        return new BulkItemResponseV6(new org.elasticsearch.action.bulk.BulkItemResponse(position,
                org.elasticsearch.action.DocWriteRequest.OpType.INDEX,
                new IndexResponse(new ShardId(new Index(INDEX, "uuid"), 0), "_doc", id, 1, 1, 1, true)));
    }

    private static BulkItemResponse rejected(final int position, final String id) {
        return new BulkItemResponseV6(new org.elasticsearch.action.bulk.BulkItemResponse(position,
                org.elasticsearch.action.DocWriteRequest.OpType.INDEX,
                new org.elasticsearch.action.bulk.BulkItemResponse.Failure(INDEX, "_doc", id,
                        new EsRejectedExecutionException("queue is full"))));
    }

    private static BulkItemResponse openSearchItem(final String id, final int status) {
        return new BulkItemResponseV7(BulkResponseItem.of(item -> {
            item.operationType(OperationType.Index).index(INDEX).id(id).status(status);
            if (status == TOO_MANY_REQUESTS) {
                item.error(error -> error.type("es_rejected_execution_exception").reason("queue is full"));
            }
            return item;
        }));
    }
}
