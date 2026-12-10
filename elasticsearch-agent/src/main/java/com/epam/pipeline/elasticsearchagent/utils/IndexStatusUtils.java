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
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Helpers of the search index status recording.
 */
public final class IndexStatusUtils {

    private IndexStatusUtils() {
        // no-op
    }

    /**
     * Orders the storages of a pass: the ones a user asked to reindex first, then the ones never indexed, then
     * the ones with the oldest successful indexing. The order of the storages is kept among equals.
     */
    public static <T> List<T> indexingOrder(final Collection<T> storages, final Collection<Long> requested,
                                            final Map<Long, LocalDateTime> lastSuccess,
                                            final Function<T, Long> getId) {
        final Collection<Long> requestedIds = CollectionUtils.emptyIfNull(requested);
        final Map<Long, LocalDateTime> successes = MapUtils.emptyIfNull(lastSuccess);
        return storages.stream()
                .sorted(Comparator
                        .comparing((T storage) -> !requestedIds.contains(getId.apply(storage)))
                        .thenComparing(storage -> successes.get(getId.apply(storage)),
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .collect(Collectors.toList());
    }

    /**
     * @return the storages to index in a pass: the requested ones, and the ones not indexed successfully within
     * {@code minAge}. A small file type would otherwise rebuild all its indexes on every short pass.
     */
    public static <T> List<T> dueForIndexing(final Collection<T> storages, final Collection<Long> requested,
                                             final Map<Long, LocalDateTime> lastSuccess, final Duration minAge,
                                             final Function<T, Long> getId) {
        if (minAge == null || minAge.isZero() || minAge.isNegative()) {
            return storages.stream().collect(Collectors.toList());
        }
        final Collection<Long> requestedIds = CollectionUtils.emptyIfNull(requested);
        final Map<Long, LocalDateTime> successes = MapUtils.emptyIfNull(lastSuccess);
        final LocalDateTime indexedAfter = now().minus(minAge);
        return storages.stream()
                .filter(storage -> requestedIds.contains(getId.apply(storage))
                        || successes.get(getId.apply(storage)) == null
                        || successes.get(getId.apply(storage)).isBefore(indexedAfter))
                .collect(Collectors.toList());
    }

    /**
     * @return the error text to show: the exception's class and message, and the root cause's
     */
    public static String errorMessage(final Throwable e) {
        final String message = ExceptionUtils.getMessage(e);
        final String rootCause = ExceptionUtils.getRootCauseMessage(e);
        return message.equals(rootCause) ? message : message + " (" + rootCause + ")";
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(Clock.systemUTC()).truncatedTo(ChronoUnit.MILLIS);
    }
}
