/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.elasticsearchagent.utils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;

public final class ESConstants {

    public static final String DOC_MAPPING_TYPE = "_doc";
    public static final String HIDDEN_FILE_NAME = ".DS_Store";
    public static final String STORAGE_CLASS_LABEL = "StorageClass";
    public static final String FILE_DATE_PATTERN = "yyyy-MM-dd HH:mm:ss.SSS";
    /**
     * The dates of the storage file documents, in UTC. A formatter is thread-safe, unlike the shared
     * SimpleDateFormat it replaces, which made the storages unsafe to index at once.
     */
    public static final DateTimeFormatter FILE_DATE_FORMAT =
            DateTimeFormatter.ofPattern(FILE_DATE_PATTERN).withZone(ZoneOffset.UTC);

    private ESConstants() {
        //
    }

    public static String formatFileDate(final Date date) {
        return date == null ? null : FILE_DATE_FORMAT.format(Instant.ofEpochMilli(date.getTime()));
    }

    public static String formatFileDate(final Instant instant) {
        return instant == null ? null : FILE_DATE_FORMAT.format(instant);
    }

    /**
     * @return the UTC date and time of a storage file document date
     */
    public static LocalDateTime parseFileDate(final String date) {
        return LocalDateTime.parse(date, DateTimeFormatter.ofPattern(FILE_DATE_PATTERN));
    }

    /**
     * @return the expiration of GCP credentials, an RFC 3339 UTC time, e.g. {@code 2026-12-10T12:00:00Z}
     */
    public static Date parseGsDate(final String date) {
        return Date.from(Instant.parse(date));
    }
}
