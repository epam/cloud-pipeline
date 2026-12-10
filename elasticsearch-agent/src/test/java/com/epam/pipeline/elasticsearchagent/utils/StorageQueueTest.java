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

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StorageQueueTest {

    @Test
    void shouldKeepTheOrderWithoutRequests() {
        assertEquals(Arrays.asList(1L, 2L, 3L), drain(queue(Collections.emptySet(), 1L, 2L, 3L)));
    }

    @Test
    void shouldTakeRequestedStoragesFirstInTheirOrder() {
        assertEquals(Arrays.asList(2L, 4L, 1L, 3L), drain(queue(new HashSet<>(Arrays.asList(4L, 2L, 9L)),
                1L, 2L, 3L, 4L)));
    }

    @Test
    void shouldServeRequestMadeDuringThePassAfterTheCurrentStorage() {
        final Set<Long> requested = new HashSet<>();
        final StorageQueue<Long> queue = new StorageQueue<>(Arrays.asList(1L, 2L, 3L, 4L), Function.identity(),
            () -> requested);
        final List<Long> taken = new ArrayList<>();

        taken.add(queue.next().get());
        taken.add(queue.next().get());
        // storage 1 was indexed already, and storage 4 is still ahead: both are requested now
        requested.addAll(Arrays.asList(1L, 4L));
        taken.add(queue.next().get());
        requested.remove(1L);
        taken.add(queue.next().get());
        requested.remove(4L);
        taken.add(queue.next().get());

        assertEquals(Arrays.asList(1L, 2L, 1L, 4L, 3L), taken);
        assertEquals(Optional.empty(), queue.next());
    }

    @Test
    void shouldTakeStorageForRequestOncePerPassWhenRequestIsNotCleared() {
        final Set<Long> neverCleared = Collections.singleton(2L);

        assertEquals(Arrays.asList(2L, 1L, 3L), drain(queue(neverCleared, 1L, 2L, 3L)));
    }

    private static StorageQueue<Long> queue(final Set<Long> requested, final Long... ids) {
        return new StorageQueue<>(Arrays.asList(ids), Function.identity(), () -> requested);
    }

    private static List<Long> drain(final StorageQueue<Long> queue) {
        final List<Long> taken = new ArrayList<>();
        Optional<Long> next = queue.next();
        while (next.isPresent()) {
            taken.add(next.get());
            next = queue.next();
        }
        return taken;
    }
}
