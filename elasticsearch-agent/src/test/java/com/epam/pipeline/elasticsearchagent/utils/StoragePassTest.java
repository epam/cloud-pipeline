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
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class StoragePassTest {

    private static final long DOCUMENTS = 10L;
    private static final int THREADS = 4;
    private static final long STORAGES = 20L;
    private static final long TIMEOUT_SEC = 5L;

    private final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);

    @Test
    void shouldIndexEachStorageOnceWithSeveralThreadsAtOnce() throws InterruptedException {
        final List<Long> storages = LongStream.rangeClosed(1, STORAGES).boxed().collect(Collectors.toList());
        final Set<Long> indexed = ConcurrentHashMap.newKeySet();
        final CountDownLatch together = new CountDownLatch(THREADS);

        final StoragePass.Result result = StoragePass.run(queue(storages), THREADS, "S3_FILE", recorder,
            String::valueOf, storage -> {
                together.countDown();
                awaitQuietly(together);
                assertTrue(indexed.add(storage), "indexed twice: " + storage);
                return OptionalLong.of(DOCUMENTS);
            });

        assertEquals(0, together.getCount());
        assertEquals(storages.size(), indexed.size());
        assertEquals(STORAGES * DOCUMENTS, result.getDocuments());
        assertEquals(0, result.getFailed());
        assertEquals(storages.size(), result.getStorages());
        for (int worker = 1; worker <= THREADS; worker++) {
            verify(recorder, atLeastOnce()).activity(eq("S3_FILE #" + worker),
                    anyString());
            verify(recorder).activity(eq("S3_FILE #" + worker), isNull());
        }
    }

    @Test
    void shouldCountFailedStoragesAndGoOnAfterAnException() {
        final StoragePass.Result result = StoragePass.run(queue(Arrays.asList(1L, 2L, 3L)), 1, "NFS_FILE", recorder,
            String::valueOf, storage -> {
                if (storage == 2L) {
                    throw new IllegalStateException("walk failed");
                }
                return storage == 3L ? OptionalLong.empty() : OptionalLong.of(DOCUMENTS);
            });

        assertEquals(DOCUMENTS, result.getDocuments());
        assertEquals(2, result.getFailed());
        assertEquals(3, result.getStorages());
        verify(recorder).activity("NFS_FILE", "storage 1 of 3, 1");
        verify(recorder).activity("NFS_FILE", null);
    }

    @Test
    void shouldCountStoragesNotIndexedAfterAWorkerDiedAsFailed() {
        final List<Long> storages = LongStream.rangeClosed(1, STORAGES).boxed().collect(Collectors.toList());

        final StoragePass.Result result = StoragePass.run(queue(storages), 2, "S3_FILE", recorder, String::valueOf,
            storage -> {
                if (storage == 1L) {
                    throw new OutOfMemoryError("grouping versions");
                }
                return OptionalLong.of(DOCUMENTS);
            });

        assertEquals(STORAGES, result.getDocuments() / DOCUMENTS + result.getFailed());
        assertTrue(result.getFailed() >= 1);
    }

    @Test
    void shouldRunEmptyPass() {
        final StoragePass.Result result = StoragePass.run(queue(Collections.<Long>emptyList()), THREADS,
                "GS_FILE", recorder, String::valueOf, storage -> OptionalLong.of(DOCUMENTS));

        assertEquals(0, result.getStorages());
    }

    @Test
    void shouldServeRequestMadeDuringThePassWithSeveralWorkers() {
        final List<Long> storages = LongStream.rangeClosed(1, STORAGES).boxed().collect(Collectors.toList());
        final Set<Long> requested = ConcurrentHashMap.newKeySet();
        final List<Long> indexed = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        StoragePass.run(new StorageQueue<>(storages, Function.identity(), () -> requested), 2, "S3_FILE", recorder,
            String::valueOf, storage -> {
                indexed.add(storage);
                if (storage == STORAGES / 2) {
                    // storage 1 was indexed already: a user asks for it again
                    requested.add(1L);
                } else if (storage == 1L && indexed.size() > 1) {
                    requested.remove(1L);
                }
                return OptionalLong.of(DOCUMENTS);
            });

        assertEquals(STORAGES + 1, indexed.size());
        assertEquals(2, indexed.stream().filter(storage -> storage == 1L).count());
    }

    private static StorageQueue<Long> queue(final List<Long> storages) {
        return new StorageQueue<>(storages, Function.identity(), Collections::emptySet);
    }

    private static void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await(TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
