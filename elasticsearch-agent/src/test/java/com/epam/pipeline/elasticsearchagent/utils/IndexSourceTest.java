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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexSourceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shouldSetTheSettingsInTheIndexSettingsAndKeepTheRest() throws Exception {
        final String source = "{\"settings\": {\"index\": {\"number_of_replicas\": 0}, \"analysis\": {}},"
                + " \"mappings\": {\"_doc\": {}}}";

        final JsonNode result = MAPPER.readTree(IndexSource.withIndexSettings(source, settings()));

        final JsonNode index = result.path("settings").path("index");
        assertEquals("30s", index.path("refresh_interval").asText());
        assertEquals("async", index.path("translog.durability").asText());
        assertEquals(3, index.path("number_of_shards").asInt());
        assertEquals(0, index.path("number_of_replicas").asInt());
        assertFalse(result.path("settings").path("analysis").isMissingNode());
        assertFalse(result.path("mappings").path("_doc").isMissingNode());
    }

    @Test
    void shouldReplaceTheOtherFormsOfTheSameSettings() throws Exception {
        final String source = "{\"settings\": {\"refresh_interval\": \"1s\", \"index.translog.durability\": "
                + "\"request\", \"index\": {\"translog\": {\"durability\": \"request\", \"flush_threshold_size\": "
                + "\"1gb\"}}}}";

        final JsonNode settings = MAPPER.readTree(IndexSource.withIndexSettings(source, settings())).path("settings");

        assertEquals("{\"index\":{\"translog\":{\"flush_threshold_size\":\"1gb\"},\"refresh_interval\":\"30s\","
                + "\"translog.durability\":\"async\",\"number_of_shards\":3}}", MAPPER.writeValueAsString(settings));
    }

    @Test
    void shouldReplaceAPartlyFlatFormOfTheSameSetting() throws Exception {
        final String source = "{\"settings\": {\"index.translog\": {\"durability\": \"request\"}}}";

        final JsonNode settings = MAPPER.readTree(IndexSource.withIndexSettings(source, settings())).path("settings");

        assertTrue(settings.path("index.translog").path("durability").isMissingNode());
        assertEquals("async", settings.path("index").path("translog.durability").asText());
    }

    @Test
    void shouldAddTheSettingsToASourceWithoutSettings() throws Exception {
        final JsonNode index = MAPPER.readTree(IndexSource.withIndexSettings("{}", settings()))
                .path("settings").path("index");

        assertEquals("30s", index.path("refresh_interval").asText());
    }

    @Test
    void shouldRejectASourceThatIsNotAJsonObject() {
        assertThrows(IllegalArgumentException.class, () -> IndexSource.withIndexSettings("[]", settings()));
        assertThrows(IllegalArgumentException.class, () -> IndexSource.withIndexSettings("{", settings()));
    }

    private static Map<String, Object> settings() {
        final Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("refresh_interval", "30s");
        settings.put("translog.durability", "async");
        settings.put("number_of_shards", 3);
        return settings;
    }
}
