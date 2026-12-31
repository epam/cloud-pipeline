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

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The storages of a file type that a search service takes, by its {@link StorageFilter}.
 */
public final class StorageSelection {

    private StorageSelection() {
        // no-op
    }

    /**
     * @param attributeStorages the ids of the storages that have an attribute
     * @return the ids of the storages the service takes; empty when the filter needs the documents of the storages and
     * they cannot be read: the service would take the storages of another one
     */
    public static <T> Optional<Set<Long>> taken(final Collection<T> storages, final Function<T, Long> getId,
                                                final StorageFilter filter, final IndexStatusRecorder recorder,
                                                final Function<StorageFilter.Attribute, Set<Long>> attributeStorages) {
        final Set<Long> ids = storages.stream().map(getId).collect(Collectors.toSet());
        if (filter.isAll()) {
            return Optional.of(ids);
        }
        final Optional<Map<Long, Long>> documents = isRangeAll(filter)
                ? Optional.of(Collections.emptyMap())
                : recorder.lastDocuments();
        if (!documents.isPresent()) {
            return Optional.empty();
        }
        final Set<Long> included = filter.getInclude() == null ? null : attributeStorages.apply(filter.getInclude());
        final Set<Long> excluded = filter.getExclude() == null
                ? Collections.emptySet()
                : attributeStorages.apply(filter.getExclude());
        return Optional.of(ids.stream()
                .filter(id -> included == null || included.contains(id))
                .filter(id -> !excluded.contains(id))
                .filter(id -> isRangeAll(filter) || filter.takesDocuments(documents.get().get(id)))
                .collect(Collectors.toSet()));
    }

    /**
     * Whether the service still takes a storage, right before a worker indexes it: its documents may have moved it to
     * another service since the pass started, e.g. when another pass of this service indexed it meanwhile, and a
     * request to index it first would have both services index it at once. The attributes are not read again.
     * @return whether the service still takes the storage, or empty when the documents cannot be read
     */
    public static Optional<Boolean> stillTaken(final Long storageId, final StorageFilter filter,
                                               final IndexStatusRecorder recorder) {
        if (isRangeAll(filter)) {
            return Optional.of(true);
        }
        return recorder.lastDocuments().map(documents -> filter.takesDocuments(documents.get(storageId)));
    }

    /** A filter by attributes only: the documents of the storages do not matter. */
    private static boolean isRangeAll(final StorageFilter filter) {
        return filter.getMinDocuments() == 0 && filter.getMaxDocuments() == null && filter.isUnsized();
    }
}
