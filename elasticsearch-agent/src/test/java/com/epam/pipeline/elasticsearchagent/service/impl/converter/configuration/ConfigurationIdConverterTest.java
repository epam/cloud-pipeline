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
package com.epam.pipeline.elasticsearchagent.service.impl.converter.configuration;

import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkItemResponseV6;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigurationIdConverterTest {

    private static final String INDEX = "cp-run-configuration";
    private static final long CONFIGURATION_ID = 12L;
    private static final String DOCUMENT_ID = CONFIGURATION_ID + "-entry";

    private final ConfigurationIdConverter idConverter = new ConfigurationIdConverter();

    @Test
    void shouldGetConfigurationIdFromIndexAndDocumentId() {
        assertEquals(CONFIGURATION_ID, (long) idConverter.getId(INDEX, DOCUMENT_ID));
    }

    @Test
    void shouldGetConfigurationIdFromBulkItemResponse() {
        final ShardId shardId = new ShardId(new Index(INDEX, "uuid"), 1);
        final BulkItemResponseV6 response = new BulkItemResponseV6(new BulkItemResponse(1,
                DocWriteRequest.OpType.INDEX, new IndexResponse(shardId, "_doc", DOCUMENT_ID, 1, 1, 1, true)));

        assertEquals(CONFIGURATION_ID, (long) idConverter.getId(response));
    }
}
