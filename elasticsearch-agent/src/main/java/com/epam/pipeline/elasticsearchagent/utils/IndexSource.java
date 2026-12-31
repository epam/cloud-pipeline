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

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;

/**
 * Sets index settings in the source of a new index, a mapping file's JSON: the file itself is not changed.
 */
public final class IndexSource {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SETTINGS = "settings";
    private static final String INDEX = "index";

    private IndexSource() {
        // no-op
    }

    /**
     * @param settings the values by their keys relative to {@code index.}, e.g. {@code translog.durability}
     * @return the source with each value in {@code settings.index}, in place of any other form of the same setting
     */
    public static String withIndexSettings(final String source, final Map<String, ?> settings) {
        try {
            final JsonNode root = MAPPER.readTree(source);
            if (!(root instanceof ObjectNode)) {
                throw new IllegalArgumentException("The index source is not a JSON object");
            }
            final ObjectNode settingsNode = objectField((ObjectNode) root, SETTINGS);
            final ObjectNode index = objectField(settingsNode, INDEX);
            settings.forEach((key, value) -> {
                // the other forms of the same setting: Elasticsearch would read two values
                settingsNode.remove(key);
                settingsNode.remove(INDEX + "." + key);
                removePaths(settingsNode, key);
                removePaths(index, key);
                if (value instanceof Integer) {
                    index.put(key, (Integer) value);
                } else {
                    index.put(key, String.valueOf(value));
                }
            });
            return MAPPER.writeValueAsString(root);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to set the settings of the index source: " + e.getMessage(), e);
        }
    }

    /**
     * Removes the nested and the partly flat forms of a dotted key, e.g. {@code {"translog": {"durability": ...}}}
     * and {@code {"index.translog": {"durability": ...}}}.
     */
    private static void removePaths(final ObjectNode node, final String key) {
        removePath(node, key);
        final String[] parts = key.split("\\.");
        for (int i = 1; i < parts.length; i++) {
            final String head = String.join(".", Arrays.copyOfRange(parts, 0, i));
            final String rest = String.join(".", Arrays.copyOfRange(parts, i, parts.length));
            for (String flat : new String[]{head, INDEX + "." + head}) {
                final JsonNode child = node.get(flat);
                if (child instanceof ObjectNode) {
                    removePath((ObjectNode) child, rest);
                }
            }
        }
    }

    /**
     * Removes the nested form of a dotted key, e.g. {@code {"translog": {"durability": ...}}}.
     */
    private static void removePath(final ObjectNode node, final String key) {
        final String[] parts = key.split("\\.");
        ObjectNode parent = node;
        for (int i = 0; i < parts.length - 1; i++) {
            final JsonNode child = parent.get(parts[i]);
            if (!(child instanceof ObjectNode)) {
                return;
            }
            parent = (ObjectNode) child;
        }
        parent.remove(parts[parts.length - 1]);
    }

    private static ObjectNode objectField(final ObjectNode node, final String name) {
        final JsonNode field = node.get(name);
        return field instanceof ObjectNode ? (ObjectNode) field : node.putObject(name);
    }
}
