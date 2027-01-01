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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileIndexSettingsTest {

    @Test
    void shouldGiveTheSettingsOfANewIndexAndTheOnesOfAnOpenIndex() {
        final FileIndexSettings settings = FileIndexSettings.of("30s", "async", "30s");

        final Map<String, String> created = new LinkedHashMap<>();
        created.put("refresh_interval", "30s");
        created.put("translog.durability", "async");
        created.put("translog.sync_interval", "30s");
        assertEquals(created, settings.forNewIndex());
        final Map<String, String> open = new LinkedHashMap<>();
        open.put("index.refresh_interval", "30s");
        open.put("index.translog.durability", "async");
        assertEquals(open, settings.forOpenIndex());
    }

    @Test
    void shouldLeaveTheBlankSettingsToElasticsearch() {
        final FileIndexSettings settings = FileIndexSettings.of(" ", "", null);

        assertTrue(settings.isEmpty());
        assertEquals(FileIndexSettings.ELASTICSEARCH_DEFAULTS, settings);
        assertTrue(settings.forNewIndex().isEmpty());
        assertTrue(settings.forOpenIndex().isEmpty());
        assertEquals("the Elasticsearch defaults", settings.toString());
    }

    @Test
    void shouldDisableTheRefreshOfAnInPlacePassWhenAsked() {
        final FileIndexSettings settings = FileIndexSettings.of("", "", "", true);

        assertTrue(settings.isInPlaceRefreshDisabled());
        // not an index setting: a new index gets the settings of the mapping
        assertTrue(settings.isEmpty());
        assertTrue(settings.forOpenIndex().isEmpty());
        assertEquals("the Elasticsearch defaults, the refresh disabled during an in-place pass", settings.toString());
        assertFalse(FileIndexSettings.of("30s", "async", "30s").isInPlaceRefreshDisabled());
        assertFalse(FileIndexSettings.ELASTICSEARCH_DEFAULTS.isInPlaceRefreshDisabled());
    }

    @Test
    void shouldSetOnlyTheGivenSettings() {
        final FileIndexSettings settings = FileIndexSettings.of("", "REQUEST", "");

        assertEquals(Collections.singletonMap("translog.durability", "request"), settings.forNewIndex());
        assertEquals(Collections.singletonMap("index.translog.durability", "request"), settings.forOpenIndex());
    }

    @Test
    void shouldSetTheSyncIntervalOnTheNewIndexesOnly() {
        final FileIndexSettings settings = FileIndexSettings.of("", "", "10s");

        assertEquals(Collections.singletonMap("translog.sync_interval", "10s"), settings.forNewIndex());
        assertTrue(settings.forOpenIndex().isEmpty());
    }

    @Test
    void shouldRejectAnIntervalElasticsearchWouldNotRead() {
        assertThrows(IllegalArgumentException.class, () -> FileIndexSettings.of("30x", "async", "30s"));
        assertThrows(IllegalArgumentException.class, () -> FileIndexSettings.of("30s", "async", "soon"));
        assertEquals(Collections.singletonMap("refresh_interval", "500ms"),
                FileIndexSettings.of("500ms", "", "").forNewIndex());
    }

    @Test
    void shouldRejectAnUnknownDurability() {
        assertThrows(IllegalArgumentException.class, () -> FileIndexSettings.of("30s", "sometimes", "30s"));
    }
}
