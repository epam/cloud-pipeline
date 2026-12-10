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

import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;

import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * One pass of a file synchronizer over its storages, indexing up to {@code threads} storages at once.
 * The workers take the storages from one queue, in the given order. With one thread the pass runs in the
 * caller's thread, as a plain loop.
 */
@Slf4j
public final class StoragePass {

    private StoragePass() {
        // no-op
    }

    @Value
    public static class Result {
        long documents;
        int failed;
        int storages;
    }

    /**
     * @param index indexes a storage, and returns the count of its indexed documents, or empty if it failed
     */
    public static <T> Result run(final List<T> storages, final int threads, final String syncType,
                                 final IndexStatusRecorder recorder, final Function<T, String> getName,
                                 final Function<T, OptionalLong> index) {
        final int workers = Math.max(1, Math.min(threads, storages.size()));
        final Worker<T> worker = new Worker<>(new ConcurrentLinkedQueue<>(storages), storages.size(), recorder,
                getName, index);
        if (workers == 1) {
            worker.run(syncType);
            return worker.result();
        }
        final ExecutorService pool = Executors.newFixedThreadPool(workers,
                new CustomizableThreadFactory(syncType.toLowerCase(Locale.ROOT) + "-index-"));
        try {
            final List<Future<?>> results = IntStream.rangeClosed(1, workers)
                    .mapToObj(number -> pool.submit(() -> worker.run(syncType + " #" + number)))
                    .collect(Collectors.toList());
            for (Future<?> result : results) {
                result.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("The {} pass is interrupted", syncType);
        } catch (ExecutionException e) {
            log.error("A worker of the {} pass failed: {}", syncType, e.getMessage(), e);
        } finally {
            pool.shutdownNow();
        }
        return worker.result();
    }

    private static final class Worker<T> {
        private final Queue<T> queue;
        private final int total;
        private final IndexStatusRecorder recorder;
        private final Function<T, String> getName;
        private final Function<T, OptionalLong> index;
        private final AtomicInteger taken = new AtomicInteger();
        private final AtomicInteger failed = new AtomicInteger();
        private final AtomicLong documents = new AtomicLong();

        private Worker(final Queue<T> queue, final int total, final IndexStatusRecorder recorder,
                       final Function<T, String> getName, final Function<T, OptionalLong> index) {
            this.queue = queue;
            this.total = total;
            this.recorder = recorder;
            this.getName = getName;
            this.index = index;
        }

        @SuppressWarnings("PMD.AvoidCatchingGenericException")
        void run(final String activityKey) {
            try {
                T storage = queue.poll();
                while (storage != null && !Thread.currentThread().isInterrupted()) {
                    recorder.activity(activityKey, String.format("storage %d of %d, %s",
                            taken.incrementAndGet(), total, getName.apply(storage)));
                    OptionalLong indexed;
                    try {
                        indexed = index.apply(storage);
                    } catch (RuntimeException e) {
                        log.error("Failed to index storage {}: {}", getName.apply(storage), e.getMessage(), e);
                        indexed = OptionalLong.empty();
                    } catch (Error e) {
                        failed.incrementAndGet();
                        throw e;
                    }
                    if (indexed.isPresent()) {
                        documents.addAndGet(indexed.getAsLong());
                    } else {
                        failed.incrementAndGet();
                    }
                    storage = queue.poll();
                }
            } finally {
                recorder.activity(activityKey, null);
            }
        }

        /**
         * The storages left in the queue, e.g. when a worker died, count as failed: they were not indexed.
         */
        Result result() {
            return new Result(documents.get(), failed.get() + queue.size(), taken.get());
        }
    }
}
