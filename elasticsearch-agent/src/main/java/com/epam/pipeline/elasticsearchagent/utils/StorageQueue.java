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
 * The storages of one indexing pass, in their order, with the storages that a user asked to reindex taken first.
 * The requests are read again before each storage, so a request made during a long pass is served right after the
 * storage being indexed, even for a storage that this pass indexed already. A storage is taken for a request once
 * per pass at most: if the request cannot be cleared, e.g. the database is down, the pass still ends.
 */
public final class StorageQueue<T> {

    private final Map<Long, T> storages = new LinkedHashMap<>();
    private final Map<Long, Integer> positions = new HashMap<>();
    private final Map<Long, T> remaining;
    private final Set<Long> takenForRequest = new HashSet<>();
    private final Supplier<Set<Long>> requested;

    public StorageQueue(final Collection<T> storages, final Function<T, Long> getId,
                        final Supplier<Set<Long>> requested) {
        storages.forEach(storage -> {
            final Long id = getId.apply(storage);
            this.positions.putIfAbsent(id, this.positions.size());
            this.storages.putIfAbsent(id, storage);
        });
        this.remaining = new LinkedHashMap<>(this.storages);
        this.requested = requested;
    }

    public int size() {
        return storages.size();
    }

    /**
     * @return the next storage to index: the first requested one not taken for a request yet,
     * otherwise the next one in order; empty when the pass is over
     */
    public Optional<T> next() {
        final Optional<Long> requestedId = nextRequested();
        if (requestedId.isPresent()) {
            takenForRequest.add(requestedId.get());
            remaining.remove(requestedId.get());
            return Optional.of(storages.get(requestedId.get()));
        }
        if (remaining.isEmpty()) {
            return Optional.empty();
        }
        final Long id = remaining.keySet().iterator().next();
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
