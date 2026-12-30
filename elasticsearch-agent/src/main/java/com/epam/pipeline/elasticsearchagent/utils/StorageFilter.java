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

import lombok.Value;
import org.apache.commons.lang3.StringUtils;

/**
 * The storages of its file types a search service indexes, so that several services can split the storages of a type:
 * the range of the documents the last successful indexing of a storage recorded, an attribute the storages must have
 * and one they must not have (besides the {@code Billing status=Exclude} of every service), and whether the service
 * takes the storages with no recorded documents yet (never indexed). The documents recorded change only when an
 * indexing succeeds, so a storage belongs to one service at a time, and moves to the next one at its next pass once it
 * grows past a range.
 */
@Value
public class StorageFilter {

    public static final String MIN_DOCUMENTS = "${sync.file.storage.min.documents:0}";
    public static final String MAX_DOCUMENTS = "${sync.file.storage.max.documents:}";
    public static final String INCLUDE_METADATA = "${sync.file.storage.include.metadata:}";
    public static final String EXCLUDE_METADATA = "${sync.file.storage.exclude.metadata:}";
    public static final String UNSIZED = "${sync.file.storage.unsized:}";

    /** Every storage: the default of a service. */
    public static final StorageFilter ALL = new StorageFilter(0, null, null, null, true);

    /** At least this many documents recorded. */
    long minDocuments;
    /** Fewer documents recorded than this, or {@code null} for no upper bound. */
    Long maxDocuments;
    /** An attribute the storages must have, or {@code null}. */
    Attribute include;
    /** An attribute the storages must not have, or {@code null}. */
    Attribute exclude;
    /** Whether the storages with no recorded documents are taken; it also takes the cleanup of deleted storages. */
    boolean unsized;

    public static StorageFilter of(final long minDocuments, final String maxDocuments, final String include,
                                   final String exclude, final String unsized) {
        return of(String.valueOf(minDocuments), maxDocuments, include, exclude, unsized);
    }

    /**
     * @param minDocuments a count, or empty for 0
     * @param unsized {@code true}, {@code false}, or empty: then the storages with no documents recorded are taken
     *                when the range starts at 0
     */
    public static StorageFilter of(final String minDocuments, final String maxDocuments, final String include,
                                   final String exclude, final String unsized) {
        final long min = StringUtils.isBlank(minDocuments) ? 0 : Long.parseLong(minDocuments.trim());
        if (min < 0) {
            throw new IllegalArgumentException(String.format(
                    "The min documents of the storages shall not be negative, not %d", min));
        }
        final Long max = StringUtils.isBlank(maxDocuments) ? null : Long.valueOf(maxDocuments.trim());
        if (max != null && max <= min) {
            throw new IllegalArgumentException(String.format(
                    "The max documents of the storages, %d, shall be above their min documents, %d", max, min));
        }
        return new StorageFilter(min, max, Attribute.parse(include), Attribute.parse(exclude),
                StringUtils.isBlank(unsized) ? min == 0 : parseBoolean(unsized.trim()));
    }

    private static boolean parseBoolean(final String text) {
        if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
            return Boolean.parseBoolean(text);
        }
        throw new IllegalArgumentException(String.format(
                "Whether the storages with no documents recorded are taken shall be true or false, not [%s]", text));
    }

    /** Whether the filter takes every storage. */
    public boolean isAll() {
        return minDocuments == 0 && maxDocuments == null && include == null && exclude == null && unsized;
    }

    /**
     * @param documents the documents the last successful indexing of a storage recorded, or {@code null}
     */
    public boolean takesDocuments(final Long documents) {
        if (documents == null) {
            return unsized;
        }
        return documents >= minDocuments && (maxDocuments == null || documents < maxDocuments);
    }

    @Override
    public String toString() {
        if (isAll()) {
            return "all storages";
        }
        final StringBuilder text = new StringBuilder("the storages with ")
                .append(minDocuments).append(maxDocuments == null ? " or more" : " to " + (maxDocuments - 1))
                .append(" documents");
        if (unsized) {
            text.append(", or none recorded yet");
        }
        if (include != null) {
            text.append(", with ").append(include);
        }
        if (exclude != null) {
            text.append(", without ").append(exclude);
        }
        return text.toString();
    }

    /**
     * A {@code key=value} attribute of a storage.
     */
    @Value
    public static class Attribute {
        String key;
        String value;

        /**
         * @return the attribute, or {@code null} for a blank text
         */
        public static Attribute parse(final String text) {
            if (StringUtils.isBlank(text)) {
                return null;
            }
            final int separator = text.indexOf('=');
            if (separator <= 0 || separator == text.length() - 1) {
                throw new IllegalArgumentException(String.format(
                        "A storage attribute shall be key=value, not [%s]", text));
            }
            return new Attribute(text.substring(0, separator).trim(), text.substring(separator + 1).trim());
        }

        @Override
        public String toString() {
            return key + "=" + value;
        }
    }
}
