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

package com.epam.pipeline.manager.search;

import com.epam.pipeline.entity.search.index.SearchIndexServiceStorages;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * How the storage filters of the running pods of a file type cover its storages. A storage is described by the
 * documents recorded for it (none yet: unsized) and by its attributes. It is enough to check the document counts
 * at the bounds of the filters, and, for each attribute key of the filters, each of their values and any other one.
 */
final class StorageFilterCoverage {

    /** The combinations of attribute values checked at most: beyond it the coverage is not judged. */
    private static final int MAX_WORLDS = 4096;

    private final List<SearchIndexServiceStorages> filters;
    private final List<Long> points;
    private final List<Map<String, String>> worlds;

    /**
     * @param filters the filter of each running pod, {@code null} for a pod that takes all storages
     */
    StorageFilterCoverage(final List<SearchIndexServiceStorages> filters) {
        this.filters = filters;
        this.points = points(filters);
        this.worlds = worlds(filters);
    }

    /**
     * @return whether some storages are taken by more than one pod
     */
    boolean isOverlapping() {
        if (worlds == null) {
            // too many attributes to judge: at least the pods that take all storages
            return filters.stream().filter(Objects::isNull).count() > 1;
        }
        return check(takers -> takers > 1);
    }

    /**
     * @return whether some storages are taken by no pod
     */
    boolean isUncovered() {
        return !filters.isEmpty() && worlds != null && check(takers -> takers == 0);
    }

    private boolean check(final IntPredicate matches) {
        for (final Map<String, String> world : worlds) {
            for (final Long documents : points) {
                final int takers = (int) filters.stream().filter(filter -> takes(filter, documents, world)).count();
                if (matches.test(takers)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * @param documents the documents recorded for a storage, {@code null} for none yet
     * @param world the attribute value of each key, {@code null} for the values the filters do not name
     */
    static boolean takes(final SearchIndexServiceStorages filter, final Long documents,
                         final Map<String, String> world) {
        if (filter == null) {
            return true;
        }
        final boolean sized = documents == null
                ? filter.isUnsized()
                : documents >= filter.getMinDocuments()
                    && (filter.getMaxDocuments() == null || documents < filter.getMaxDocuments());
        return sized && matches(filter.getInclude(), world, true) && matches(filter.getExclude(), world, false);
    }

    private static boolean matches(final String attribute, final Map<String, String> world, final boolean has) {
        if (StringUtils.isBlank(attribute)) {
            return true;
        }
        final String[] pair = split(attribute);
        return Objects.equals(world.get(pair[0]), pair[1]) == has;
    }

    private static List<Long> points(final List<SearchIndexServiceStorages> filters) {
        final Set<Long> points = new TreeSet<>();
        points.add(0L);
        filters.stream().filter(Objects::nonNull).forEach(filter -> {
            points.add(filter.getMinDocuments());
            if (filter.getMaxDocuments() != null) {
                points.add(filter.getMaxDocuments());
            }
        });
        final List<Long> result = new ArrayList<>(points);
        result.add(null);
        return result;
    }

    /**
     * @return the combinations of attribute values, or {@code null} for too many of them
     */
    private static List<Map<String, String>> worlds(final List<SearchIndexServiceStorages> filters) {
        final Map<String, Set<String>> values = new LinkedHashMap<>();
        filters.stream().filter(Objects::nonNull)
                .flatMap(filter -> Stream.of(filter.getInclude(), filter.getExclude()))
                .filter(StringUtils::isNotBlank)
                .map(StorageFilterCoverage::split)
                .forEach(pair -> values.computeIfAbsent(pair[0], key -> new LinkedHashSet<>()).add(pair[1]));
        List<Map<String, String>> worlds = Collections.singletonList(Collections.emptyMap());
        for (final Map.Entry<String, Set<String>> key : values.entrySet()) {
            final List<String> options = new ArrayList<>(key.getValue());
            options.add(null);
            if ((long) worlds.size() * options.size() > MAX_WORLDS) {
                return null;
            }
            worlds = worlds.stream()
                    .flatMap(world -> options.stream().map(value -> {
                        final Map<String, String> next = new HashMap<>(world);
                        next.put(key.getKey(), value);
                        return next;
                    }))
                    .collect(Collectors.toList());
        }
        return worlds;
    }

    private static String[] split(final String attribute) {
        final int separator = attribute.indexOf('=');
        return separator < 0
                ? new String[]{attribute.trim(), ""}
                : new String[]{attribute.substring(0, separator).trim(), attribute.substring(separator + 1).trim()};
    }
}
