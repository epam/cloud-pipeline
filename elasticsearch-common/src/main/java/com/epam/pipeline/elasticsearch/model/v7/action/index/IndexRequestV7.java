/*
 * Copyright 2025 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.elasticsearch.model.v7.action.index;

import com.epam.pipeline.elasticsearch.model.IndexRequestInner;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

@Slf4j
@SuppressWarnings("PMD.ShortMethodName")
public class IndexRequestV7 implements IndexRequestInner {

    private static final ObjectMapper SIZE_MAPPER = new ObjectMapper();

    private String index;
    private String id;
    private Map<String, Object> source;
    private Long sourceSize;

    public IndexRequestV7(final String indexName) {
        this.index = indexName;
    }

    public IndexRequestV7(final String indexName, final String objectId) {
        this.index = indexName;
        this.id = objectId;
    }

    @Override
    @SuppressWarnings("unchecked")
    public IndexRequestInner source(final Map<String, ?> content) {
        this.source = (Map<String, Object>) content;
        this.sourceSize = null;
        return this;
    }

    @Override
    public IndexRequestInner id(final String id) {
        this.id = id;
        return this;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String index() {
        return index;
    }

    @Override
    public String type() {
        throw new UnsupportedOperationException("Type is not supported for ElasticStack 7 version.");
    }

    @Override
    public Map<String, ?> sourceAsMap() {
        return source;
    }

    @Override
    public long sourceSize() {
        if (sourceSize == null) {
            sourceSize = calculateSourceSize();
        }
        return sourceSize;
    }

    private long calculateSourceSize() {
        if (source == null) {
            return 0;
        }
        try {
            return SIZE_MAPPER.writeValueAsBytes(source).length;
        } catch (JsonProcessingException e) {
            log.warn("Cannot measure the source of document {} of {}: {}", id, index, e.getMessage());
            return 0;
        }
    }
}
