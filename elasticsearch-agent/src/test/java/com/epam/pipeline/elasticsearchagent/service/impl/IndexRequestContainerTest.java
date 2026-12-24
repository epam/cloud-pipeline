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

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.model.BulkResponse;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkResponseV6;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IndexRequestContainerTest {

    private static final String INDEX = "cp-s3-file-1";
    private static final int BULK_SIZE = 2;
    private static final long TIMEOUT_SEC = 5L;
    private static final long SETTLE_MS = 200L;

    @Test
    void shouldSendBulksOneByOneAndCountThem() {
        final AtomicInteger bulks = new AtomicInteger();
        final IndexRequestContainer container = new IndexRequestContainer(requests -> {
            bulks.incrementAndGet();
            return response(requests);
        }, BULK_SIZE);

        add(container, 5);
        container.close();
        container.close();

        assertEquals(3, bulks.get());
        assertEquals(5, container.getIndexedCount());
        assertEquals(0, container.getFailedCount());
    }

    @Test
    void shouldSendTwoBulksAtOnceAndWaitForThemOnClose() {
        final CountDownLatch together = new CountDownLatch(2);
        final IndexRequestContainer container = new IndexRequestContainer(requests -> {
            together.countDown();
            await(together);
            return response(requests);
        }, BULK_SIZE, 2);

        add(container, 4);
        container.close();

        assertEquals(0, together.getCount());
        assertEquals(4, container.getIndexedCount());
    }

    @Test
    void shouldFailOnCloseWhenBulkSentInBackgroundFails() {
        final IndexRequestContainer container = new IndexRequestContainer(requests -> {
            throw new IllegalStateException("Failed to create Elasticsearch documents");
        }, BULK_SIZE, 2);

        add(container, 2);

        assertThrows(IllegalStateException.class, container::close);
    }

    @Test
    void shouldThrowTheFailureOfABackgroundBulkOnceAndSendNothingMore() {
        final AtomicInteger bulks = new AtomicInteger();
        final IllegalStateException failure = new IllegalStateException("Failed to create Elasticsearch documents");
        final CountDownLatch failed = new CountDownLatch(1);
        final IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> {
            try (IndexRequestContainer container = new IndexRequestContainer(requests -> {
                bulks.incrementAndGet();
                failed.countDown();
                throw failure;
            }, BULK_SIZE, 2)) {
                add(container, 2);
                await(failed);
                Thread.sleep(SETTLE_MS);
                add(container, 1);
            }
        });

        assertEquals(failure, thrown);
        assertEquals(0, thrown.getSuppressed().length);
        assertEquals(1, bulks.get());
    }

    private static void add(final IndexRequestContainer container, final int count) {
        for (int i = 0; i < count; i++) {
            container.add(new IndexRequest(INDEX, "_doc", String.valueOf(i), ElasticStackVersion.V6));
        }
    }

    private static BulkResponse response(final List<? extends DocWriteRequest> requests) {
        final BulkItemResponse[] items = new BulkItemResponse[requests.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = new BulkItemResponse(i, org.elasticsearch.action.DocWriteRequest.OpType.INDEX,
                    new IndexResponse(new ShardId(new Index(INDEX, "uuid"), 0), "_doc", String.valueOf(i),
                            1, 1, 1, true));
        }
        return new BulkResponseV6(new org.elasticsearch.action.bulk.BulkResponse(items, 1));
    }

    private static void await(final CountDownLatch latch) {
        try {
            latch.await(TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
