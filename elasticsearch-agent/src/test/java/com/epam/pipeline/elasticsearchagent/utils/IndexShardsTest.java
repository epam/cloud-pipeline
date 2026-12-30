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
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexShardsTest {

    private static final long PER_SHARD = 20_000_000L;
    private static final long DOCUMENTS_PER_SHARD = 10;
    private static final int MAX_SHARDS = 8;
    private static final long MANY = 1000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shouldGiveOneShardPerDocumentsPerShardUpToTheMax() {
        final IndexShards shards = IndexShards.DEFAULT;

        assertEquals(1, shards.forDocuments(0));
        assertEquals(1, shards.forDocuments(PER_SHARD));
        assertEquals(2, shards.forDocuments(PER_SHARD + 1));
        assertEquals(2, shards.forDocuments(2 * PER_SHARD - 1));
        assertEquals(4, shards.forDocuments(4 * PER_SHARD));
        assertEquals(5, shards.forDocuments(7 * PER_SHARD + 1));
        assertEquals(5, shards.forDocuments(Long.MAX_VALUE));
    }

    @Test
    void shouldUseTheGivenSettings() {
        final IndexShards shards = new IndexShards(DOCUMENTS_PER_SHARD, MAX_SHARDS);
        assertEquals(3, shards.forDocuments(2 * DOCUMENTS_PER_SHARD + 1));
        assertEquals(MAX_SHARDS, shards.forDocuments(MANY));
        // 1 disables more shards
        assertEquals(1, new IndexShards(DOCUMENTS_PER_SHARD, 1).forDocuments(MANY));
    }

    @Test
    void shouldNotAcceptSettingsBelowOne() {
        final IndexShards shards = new IndexShards(0, 0);

        assertEquals(1, shards.getDocumentsPerShard());
        assertEquals(1, shards.getMaxShards());
        assertEquals(1, shards.forDocuments(MANY));
    }

    @Test
    void shouldSetTheShardsOfTheStorageFileMappingAndKeepTheRest() throws IOException {
        final String mapping = resource("/templates/storage_file.json");

        final JsonNode result = MAPPER.readTree(IndexShards.withShards(mapping, 3));

        final JsonNode original = MAPPER.readTree(mapping);
        assertEquals(1, original.at("/settings/index/number_of_shards").asInt());
        assertEquals(3, result.at("/settings/index/number_of_shards").asInt());
        assertEquals(original.at("/settings/index/number_of_replicas"),
                result.at("/settings/index/number_of_replicas"));
        assertEquals(original.at("/settings/analysis"), result.at("/settings/analysis"));
        assertEquals(original.get("mappings"), result.get("mappings"));
    }

    @Test
    void shouldReplaceTheFlatFormsOfTheShards() throws IOException {
        final JsonNode result = MAPPER.readTree(IndexShards.withShards(
                "{\"settings\": {\"number_of_shards\": 1, \"index.number_of_shards\": 1, "
                        + "\"refresh_interval\": \"5s\"}}",
                4));

        final JsonNode settings = result.get("settings");
        assertFalse(settings.has("number_of_shards"));
        assertFalse(settings.has("index.number_of_shards"));
        assertEquals(4, settings.at("/index/number_of_shards").asInt());
        assertEquals("5s", settings.get("refresh_interval").asText());
    }

    @Test
    void shouldAddTheSettingsToASourceWithout() throws IOException {
        final JsonNode result = MAPPER.readTree(IndexShards.withShards("{\"mappings\": {\"_doc\": {}}}", 2));

        assertEquals(2, result.at("/settings/index/number_of_shards").asInt());
        assertTrue(result.has("mappings"));
    }

    @Test
    void shouldRejectASourceThatIsNotAJsonObject() {
        assertThrows(IllegalArgumentException.class, () -> IndexShards.withShards("[1, 2]", 2));
        assertThrows(IllegalArgumentException.class, () -> IndexShards.withShards("{not json", 2));
    }

    private static String resource(final String path) throws IOException {
        try (InputStream stream = IndexShardsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return IOUtils.toString(stream, StandardCharsets.UTF_8);
        }
    }
}
