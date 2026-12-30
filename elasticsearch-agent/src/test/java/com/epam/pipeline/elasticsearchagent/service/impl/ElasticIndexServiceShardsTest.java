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

package com.epam.pipeline.elasticsearchagent.service.impl;

import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ElasticIndexServiceShardsTest {

    private static final String INDEX = "abcde-cp-s3-file-7";
    private static final String MAPPING = "classpath:/templates/storage_file.json";
    private static final int SHARDS = 3;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ElasticsearchServiceClient client = mock(ElasticsearchServiceClient.class);
    private final ElasticIndexService service = new ElasticIndexService();

    @Test
    void shouldCreateTheIndexWithTheGivenShardsAndTheRestOfTheMapping() throws Exception {
        ReflectionTestUtils.setField(service, "elasticsearchServiceClient", client);

        service.createIndexIfNotExist(INDEX, MAPPING, SHARDS);

        final ArgumentCaptor<String> source = ArgumentCaptor.forClass(String.class);
        verify(client).createIndex(eq(INDEX), source.capture());
        final JsonNode created = MAPPER.readTree(source.getValue());
        final JsonNode mapping = MAPPER.readTree(service.readMapping(MAPPING));
        assertEquals(SHARDS, created.at("/settings/index/number_of_shards").asInt());
        assertEquals(mapping.get("mappings"), created.get("mappings"));
        assertEquals(mapping.at("/settings/analysis"), created.at("/settings/analysis"));
    }

    @Test
    void shouldCreateTheIndexWithTheMappingAsItIsWithoutShards() throws Exception {
        ReflectionTestUtils.setField(service, "elasticsearchServiceClient", client);

        service.createIndexIfNotExist(INDEX, MAPPING);

        verify(client).createIndex(INDEX, service.readMapping(MAPPING));
    }
}
