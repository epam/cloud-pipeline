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
import org.elasticsearch.common.unit.TimeValue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The settings of the storage file indexes that decide how often their writes go to the disk. The defaults of
 * Elasticsearch fsync the translog for every bulk and refresh every second: on a network file system each of these
 * is a round trip, and the write threads wait on them. An empty value keeps the default of Elasticsearch.
 * The settings go into a new index when it is created: the mapping file, whose hash decides whether the storages are
 * built into new indexes, stays as it is.
 * An in-place pass may disable the refresh of the index until it ends, as a build does: each refresh writes new
 * segment files, and a long pass on a network file system spends most of its time on them.
 */
@Value
public class FileIndexSettings {

    public static final String REFRESH_INTERVAL = "${sync.file.index.refresh.interval:30s}";
    public static final String TRANSLOG_DURABILITY = "${sync.file.index.translog.durability:async}";
    public static final String TRANSLOG_SYNC_INTERVAL = "${sync.file.index.translog.sync.interval:30s}";
    public static final String IN_PLACE_REFRESH_DISABLED = "${sync.file.index.in.place.refresh.disabled:true}";
    /** The defaults of Elasticsearch: nothing is set, and an in-place pass keeps the refresh of the index. */
    public static final FileIndexSettings ELASTICSEARCH_DEFAULTS = new FileIndexSettings(null, null, null, false);
    /** The full key of the refresh interval, as the settings of an open index give it. */
    public static final String INDEX_REFRESH_INTERVAL = "index.refresh_interval";

    static final String REFRESH_INTERVAL_KEY = "refresh_interval";
    static final String TRANSLOG_DURABILITY_KEY = "translog.durability";
    static final String TRANSLOG_SYNC_INTERVAL_KEY = "translog.sync_interval";
    private static final String INDEX_PREFIX = "index.";

    /** {@code index.refresh_interval}, or {@code null}. */
    String refreshInterval;
    /** {@code index.translog.durability}: {@code request} or {@code async}, or {@code null}. */
    String translogDurability;
    /** {@code index.translog.sync_interval}, or {@code null}; it is set on the new indexes only. */
    String translogSyncInterval;
    /** Whether an in-place pass disables the refresh of the index until it ends. */
    boolean inPlaceRefreshDisabled;

    /**
     * @return the settings, with an in-place pass that keeps the refresh of the index
     */
    public static FileIndexSettings of(final String refreshInterval, final String translogDurability,
                                       final String translogSyncInterval) {
        return of(refreshInterval, translogDurability, translogSyncInterval, false);
    }

    public static FileIndexSettings of(final String refreshInterval, final String translogDurability,
                                       final String translogSyncInterval, final boolean inPlaceRefreshDisabled) {
        final String durability = StringUtils.trimToNull(translogDurability);
        if (durability != null && !"request".equalsIgnoreCase(durability) && !"async".equalsIgnoreCase(durability)) {
            throw new IllegalArgumentException(String.format(
                    "The translog durability of the file indexes shall be request or async, not [%s]", durability));
        }
        return new FileIndexSettings(interval(refreshInterval, REFRESH_INTERVAL_KEY),
                durability == null ? null : durability.toLowerCase(Locale.ROOT),
                interval(translogSyncInterval, TRANSLOG_SYNC_INTERVAL_KEY), inPlaceRefreshDisabled);
    }

    /**
     * An interval Elasticsearch would reject fails the start, not every new index: e.g. {@code 30s}, {@code 500ms}.
     */
    private static String interval(final String text, final String key) {
        final String value = StringUtils.trimToNull(text);
        if (value != null) {
            try {
                TimeValue.parseTimeValue(value, key);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(String.format(
                        "The %s of the file indexes shall be a time, e.g. 30s, not [%s]", key, value), e);
            }
        }
        return value;
    }

    /**
     * @return the settings of a new index, relative to {@code index.}
     */
    public Map<String, String> forNewIndex() {
        final Map<String, String> settings = dynamic(false);
        if (translogSyncInterval != null) {
            settings.put(TRANSLOG_SYNC_INTERVAL_KEY, translogSyncInterval);
        }
        return Collections.unmodifiableMap(settings);
    }

    /**
     * @return the settings that can be changed on an open index, with their full {@code index.} keys
     */
    public Map<String, String> forOpenIndex() {
        return Collections.unmodifiableMap(dynamic(true));
    }

    /**
     * @return whether no index setting is set; the refresh of the in-place passes is not one
     */
    public boolean isEmpty() {
        return refreshInterval == null && translogDurability == null && translogSyncInterval == null;
    }

    @Override
    public String toString() {
        return (isEmpty() ? "the Elasticsearch defaults" : forNewIndex().toString())
                + (inPlaceRefreshDisabled ? ", the refresh disabled during an in-place pass" : "");
    }

    private Map<String, String> dynamic(final boolean fullKeys) {
        final Map<String, String> settings = new LinkedHashMap<>();
        final String prefix = fullKeys ? INDEX_PREFIX : "";
        if (refreshInterval != null) {
            settings.put(prefix + REFRESH_INTERVAL_KEY, refreshInterval);
        }
        if (translogDurability != null) {
            settings.put(prefix + TRANSLOG_DURABILITY_KEY, translogDurability);
        }
        return settings;
    }
}
