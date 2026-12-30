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
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.Value;

import java.io.IOException;

/**
 * The shards of a new storage file index: one per {@code documentsPerShard} documents of the index it replaces,
 * from 1 to {@code maxShards}. Elasticsearch spreads the shards of an index across its nodes, so the build of a large
 * storage writes on several nodes, and each shard stays smaller. The count goes into the settings of the new index
 * only: the mapping file, whose hash decides whether the storages are built into new indexes, stays as it is.
 */
@Value
public class IndexShards {

    public static final String DOCUMENTS_PER_SHARD = "${sync.file.index.shard.documents:20000000}";
    public static final String MAX_SHARDS = "${sync.file.index.max.shards:5}";
    public static final IndexShards DEFAULT = new IndexShards(20_000_000L, 5);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    long documentsPerShard;
    int maxShards;

    public IndexShards(final long documentsPerShard, final int maxShards) {
        this.documentsPerShard = Math.max(1, documentsPerShard);
        this.maxShards = Math.max(1, maxShards);
    }

    /**
     * @param documents the documents of the index a new one replaces, or 0 when there is none
     */
    public int forDocuments(final long documents) {
        if (documents <= documentsPerShard) {
            return 1;
        }
        // rounded up, without an overflow for a count near Long.MAX_VALUE
        final long shards = documents / documentsPerShard + (documents % documentsPerShard == 0 ? 0 : 1);
        return (int) Math.min(maxShards, shards);
    }

    /**
     * @return the source of an index, a mapping file's JSON, with {@code settings.index.number_of_shards} set
     */
    public static String withShards(final String source, final int shards) {
        try {
            final JsonNode root = MAPPER.readTree(source);
            if (!(root instanceof ObjectNode)) {
                throw new IllegalArgumentException("The index source is not a JSON object");
            }
            final ObjectNode settings = objectField((ObjectNode) root, "settings");
            // the flat forms of the same setting: Elasticsearch would read two values
            settings.remove("number_of_shards");
            settings.remove("index.number_of_shards");
            objectField(settings, "index").put("number_of_shards", shards);
            return MAPPER.writeValueAsString(root);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to set the shards of the index source: " + e.getMessage(), e);
        }
    }

    private static ObjectNode objectField(final ObjectNode node, final String name) {
        final JsonNode field = node.get(name);
        return field instanceof ObjectNode ? (ObjectNode) field : node.putObject(name);
    }
}
