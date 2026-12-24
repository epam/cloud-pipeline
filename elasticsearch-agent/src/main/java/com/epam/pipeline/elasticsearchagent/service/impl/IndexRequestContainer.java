/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearch.model.BulkResponse;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearchagent.service.BulkRequestCreator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Collects the documents of an index and sends them in bulks of {@code bulkSize}.
 * With {@code concurrentRequests} above 1, a bulk is sent in the background while the next one is collected,
 * up to that many bulks at once; {@link #close()} waits for them. A bulk that fails fails the next
 * {@link #add(DocWriteRequest)} or the {@link #close()}, as a synchronous bulk fails its own call.
 * Not thread-safe: one container is filled by one thread.
 */
@Slf4j
public class IndexRequestContainer implements AutoCloseable {

    private final List<DocWriteRequest> requests = new ArrayList<>();
    private final BulkRequestCreator bulkRequestCreator;
    private final Integer bulkSize;
    private final int concurrentRequests;
    private final ExecutorService senders;
    private final Semaphore inFlight;
    private final AtomicLong indexedCount = new AtomicLong();
    private final AtomicLong failedCount = new AtomicLong();
    private final AtomicReference<RuntimeException> sendFailure = new AtomicReference<>();
    private boolean closed;
    private long addedCount;
    /** A background bulk failed and its failure was thrown: the index is dropped, nothing more is sent. */
    private boolean failureThrown;

    public IndexRequestContainer(final BulkRequestCreator bulkRequestCreator, final Integer bulkSize) {
        this(bulkRequestCreator, bulkSize, 1);
    }

    public IndexRequestContainer(final BulkRequestCreator bulkRequestCreator, final Integer bulkSize,
                                 final int concurrentRequests) {
        this.bulkRequestCreator = bulkRequestCreator;
        this.bulkSize = bulkSize;
        this.concurrentRequests = Math.max(1, concurrentRequests);
        this.senders = this.concurrentRequests > 1
                ? Executors.newFixedThreadPool(this.concurrentRequests, new CustomizableThreadFactory("bulk-"))
                : null;
        this.inFlight = new Semaphore(this.concurrentRequests);
    }

    /**
     * @return the documents that were indexed over every bulk sent so far
     */
    public long getIndexedCount() {
        return indexedCount.get();
    }

    /**
     * @return the documents that failed over every bulk sent so far
     */
    public long getFailedCount() {
        return failedCount.get();
    }

    /**
     * @return the documents added so far
     */
    public long getAddedCount() {
        return addedCount;
    }

    /**
     * Sends the documents added so far, and waits until every bulk sent is done: a listing position saved after
     * it has all its documents written.
     */
    public void checkpoint() {
        if (!requests.isEmpty()) {
            flush();
        }
        awaitSent();
        throwSendFailure();
    }

    public void add(final DocWriteRequest request) {
        throwSendFailure();
        addedCount++;
        requests.add(request);
        if (requests.size() == bulkSize) {
            flush();
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            if (!failureThrown && !requests.isEmpty()) {
                flush();
            }
            awaitSent();
            if (!failureThrown) {
                throwSendFailure();
            }
        } finally {
            if (senders != null) {
                senders.shutdownNow();
            }
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void flush() {
        final List<DocWriteRequest> bulk = new ArrayList<>(requests);
        requests.clear();
        if (senders == null) {
            count(bulk, bulkRequestCreator.sendRequest(bulk));
            return;
        }
        acquire(1);
        try {
            senders.execute(() -> {
                try {
                    count(bulk, bulkRequestCreator.sendRequest(bulk));
                } catch (RuntimeException e) {
                    sendFailure.compareAndSet(null, e);
                } finally {
                    inFlight.release();
                }
            });
        } catch (RuntimeException e) {
            inFlight.release();
            throw e;
        }
    }

    private void count(final List<DocWriteRequest> bulk, final BulkResponse documents) {
        long successfulRequestsCount = 0L;
        if (documents != null && documents.getItems() != null) {
            successfulRequestsCount = Arrays
                    .stream(documents.getItems())
                    .filter(response -> !response.isFailed())
                    .count();
            Arrays.stream(documents.getItems())
                    .filter(BulkItemResponse::isFailed)
                    .forEach(response -> log.error("Elastic request failed: {}", response.getFailureMessage()));
        }
        indexedCount.addAndGet(successfulRequestsCount);
        failedCount.addAndGet(bulk.size() - successfulRequestsCount);
        log.info("{} files has been uploaded", successfulRequestsCount);
    }

    private void awaitSent() {
        if (senders == null) {
            return;
        }
        acquire(concurrentRequests);
        inFlight.release(concurrentRequests);
    }

    private void acquire(final int permits) {
        try {
            inFlight.acquire(permits);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending the documents", e);
        }
    }

    /**
     * Throws the failure of a background bulk once: the try-with-resources around the container calls
     * {@link #close()} after an {@link #add(DocWriteRequest)} threw it, and must not throw the same one again.
     */
    private void throwSendFailure() {
        final RuntimeException failure = sendFailure.getAndSet(null);
        if (failure != null) {
            failureThrown = true;
            throw failure;
        }
    }
}
