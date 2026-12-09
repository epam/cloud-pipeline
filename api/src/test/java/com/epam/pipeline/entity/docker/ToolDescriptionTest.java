/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.entity.docker;

import com.epam.pipeline.config.JsonMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The versions are serialized with the mapper of the API responses, which skips null and empty properties.
 */
public class ToolDescriptionTest {

    private static final long TOOL_ID = 1L;
    private static final String VERSION = "latest";

    private final JsonMapper mapper = new JsonMapper();

    @Test
    public void shouldSendEmptyVersionsIfVersionsAreNotSet() throws JsonProcessingException {
        final JsonNode json = mapper.readTree(mapper.writeValueAsString(new ToolDescription(TOOL_ID)));

        assertTrue(json.path("versions").isArray());
        assertEquals(0, json.path("versions").size());
    }

    @Test
    public void shouldSendEmptyVersionsIfThereAreNoVersions() throws JsonProcessingException {
        final ToolDescription description = new ToolDescription(TOOL_ID);
        description.setVersions(Collections.emptyList());

        final JsonNode json = mapper.readTree(mapper.writeValueAsString(description));

        assertTrue(json.path("versions").isArray());
        assertEquals(0, json.path("versions").size());
    }

    @Test
    public void shouldSendVersions() throws JsonProcessingException {
        final ToolDescription description = new ToolDescription(TOOL_ID);
        description.setVersions(Collections.singletonList(ToolVersionAttributes.builder().version(VERSION).build()));

        final JsonNode json = mapper.readTree(mapper.writeValueAsString(description));

        assertEquals(1, json.path("versions").size());
        assertEquals(VERSION, json.path("versions").get(0).path("version").asText());
    }
}
