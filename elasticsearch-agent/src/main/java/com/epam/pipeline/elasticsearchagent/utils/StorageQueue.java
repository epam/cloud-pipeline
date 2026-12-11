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

import org.apache.commons.collections4.CollectionUtils;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The storages of one indexing pass, shared by the workers that index them at once.
 * The pass indexes its due storages in their order, with the storages that a user asked to reindex taken first.
 * The requests are read again before each storage, so a request made during a long pass is served right after a
 * storage being indexed, even for a storage this pass indexed already, or skipped as indexed recently. A storage
 * is taken for a request once per pass at most: if the request cannot be cleared, e.g. the database is down,
 * the pass still ends.
 */
public final class StorageQueue<T> {

    private final Map<Long, T> storages = new LinkedHashMap<>();
    private final Map<Long, Integer> positions = new HashMap<>();
    private final Map<Long, T> remaining = new LinkedHashMap<>();
    private final Set<Long> takenForRequest = new HashSet<>();
    private final Supplier<Set<Long>> requested;
    private int takenSinceStart;

    public StorageQueue(final Collection<T> storages, final Function<T, Long> getId,
                        final Supplier<Set<Long>> requested) {
        this(storages, storages, getId, requested);
    }

    /**
     * @param storages every storage a request may name, in the order to serve the requests
     * @param due the storages to index in this pass, in their order
     */
    public StorageQueue(final Collection<T> storages, final Collection<T> due, final Function<T, Long> getId,
                        final Supplier<Set<Long>> requested) {
        storages.forEach(storage -> {
            final Long id = getId.apply(storage);
            this.positions.putIfAbsent(id, this.positions.size());
            this.storages.putIfAbsent(id, storage);
        });
        due.forEach(storage -> this.remaining.putIfAbsent(getId.apply(storage), storage));
        this.requested = requested;
    }

    /**
     * @return the count of the storages due in this pass
     */
    public synchronized int size() {
        return remaining.size() + takenSinceStart;
    }

    /**
     * @return the count of the due storages not taken yet
     */
    public synchronized int remaining() {
        return remaining.size();
    }

    /**
     * @return the next storage to index: the first requested one not taken for a request yet,
     * otherwise the next due one; empty when the pass is over
     */
    public synchronized Optional<T> next() {
        final Optional<Long> requestedId = nextRequested();
        if (requestedId.isPresent()) {
            takenForRequest.add(requestedId.get());
            if (remaining.remove(requestedId.get()) != null) {
                takenSinceStart++;
            }
            return Optional.of(storages.get(requestedId.get()));
        }
        if (remaining.isEmpty()) {
            return Optional.empty();
        }
        final Long id = remaining.keySet().iterator().next();
        takenSinceStart++;
        return Optional.of(remaining.remove(id));
    }

    private Optional<Long> nextRequested() {
        final Set<Long> ids = requested.get();
        if (CollectionUtils.isEmpty(ids)) {
            return Optional.empty();
        }
        return ids.stream()
                .filter(positions::containsKey)
                .filter(id -> !takenForRequest.contains(id))
                .min((a, b) -> Integer.compare(positions.get(a), positions.get(b)));
    }
}
