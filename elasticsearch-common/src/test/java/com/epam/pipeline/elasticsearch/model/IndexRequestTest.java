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
package com.epam.pipeline.elasticsearch.model;

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IndexRequestTest {

    private static final String INDEX = "cp-pipeline-run";
    // {"f":"abc"}
    private static final long SOURCE_SIZE = 11;

    @Test
    void shouldReturnSourceSizeForV6() {
        assertEquals(SOURCE_SIZE, request(ElasticStackVersion.V6).sourceSize());
    }

    @Test
    void shouldReturnSourceSizeForV7() {
        assertEquals(SOURCE_SIZE, request(ElasticStackVersion.V7).sourceSize());
    }

    @Test
    void shouldReturnZeroSizeWithoutSource() {
        assertEquals(0, new IndexRequest(INDEX, ElasticStackVersion.V6).sourceSize());
        assertEquals(0, new IndexRequest(INDEX, ElasticStackVersion.V7).sourceSize());
    }

    @Test
    void shouldRecalculateSizeWhenSourceChanges() {
        final IndexRequest request = request(ElasticStackVersion.V7);
        assertEquals(SOURCE_SIZE, request.sourceSize());

        request.source(Collections.singletonMap("f", "abcd"));

        assertEquals(SOURCE_SIZE + 1, request.sourceSize());
    }

    private static IndexRequest request(final ElasticStackVersion version) {
        return new IndexRequest(INDEX, version).id("1").source(Collections.singletonMap("f", "abc"));
    }
}
