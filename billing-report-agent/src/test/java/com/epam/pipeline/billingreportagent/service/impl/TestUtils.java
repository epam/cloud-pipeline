/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.billingreportagent.service.impl;

import com.epam.pipeline.billingreportagent.service.EntityToBillingRequestConverter;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.region.AwsRegion;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.commons.collections4.CollectionUtils;
import org.elasticsearch.common.Strings;
import org.elasticsearch.common.xcontent.NamedXContentRegistry;
import org.elasticsearch.common.xcontent.XContentFactory;
import org.elasticsearch.common.xcontent.json.JsonXContentParser;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class TestUtils {

    public static final String COMMON_INDEX_PREFIX = "cp-billing-";
    public static final String RUN_BILLING_PREFIX = COMMON_INDEX_PREFIX + "pipeline-run-";
    public static final String STORAGE_BILLING_PREFIX = COMMON_INDEX_PREFIX + "storage-";

    private TestUtils() {
    }

    public static void verifyStringArray(final Collection<String> expected, final Object object) {
        ArrayList<String> actual = toStringArray(object);

        if (CollectionUtils.isEmpty(expected)) {
            if (CollectionUtils.isNotEmpty(actual)) {
                throw new IllegalArgumentException("Expected list is empty but actual not");
            }
            return;
        }

        assertEquals(expected.size(), actual.size());
        expected.forEach(element -> assertTrue(actual.contains(element)));
    }

    /**
     * @return the document as the Elasticsearch 6 client sends it, after checking that the OpenSearch client
     * sends the same one
     */
    public static Map<String, Object> getPuttedObject(final Map<String, ?> content) throws IOException {
        final String v6 = Strings.toString(XContentFactory.jsonBuilder().map(content));
        final String v7 = new JacksonJsonpMapper().objectMapper().writeValueAsString(content);
        final ObjectMapper json = new ObjectMapper();
        assertEquals(withoutNulls(json.readTree(v6)), withoutNulls(json.readTree(v7)));
        final JsonXContentParser parser = new JsonXContentParser(NamedXContentRegistry.EMPTY, null,
                new JsonFactory().createParser(v6));
        return parser.map();
    }

    private static JsonNode withoutNulls(final JsonNode node) {
        if (node.isObject()) {
            final ObjectNode copy = JsonNodeFactory.instance.objectNode();
            node.fields().forEachRemaining(field -> {
                if (!field.getValue().isNull()) {
                    copy.set(field.getKey(), withoutNulls(field.getValue()));
                }
            });
            return copy;
        }
        if (node.isArray()) {
            final ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            node.forEach(item -> copy.add(withoutNulls(item)));
            return copy;
        }
        return node;
    }

    public static PipelineRun createTestPipelineRun(final Long runId, final Long pipelineId, final String tool,
                                                    final BigDecimal price, final LocalDateTime date,
                                                    final RunInstance instance) {
        final PipelineRun run = new PipelineRun();
        run.setId(runId);
        run.setPipelineId(pipelineId);
        run.setDockerImage(tool);
        run.setPricePerHour(price);
        run.setInstance(instance);
        run.setStatus(TaskStatus.RUNNING);
        run.setInstanceStartDateTime(date);
        return run;
    }

    public static RunInstance createTestInstance(final Long regionId, final String nodeType) {
        final RunInstance instance = new RunInstance();
        instance.setCloudRegionId(regionId);
        instance.setNodeType(nodeType);
        return instance;
    }

    public static AbstractCloudRegion createTestRegion(final Long regionId) {
        final AwsRegion region = new AwsRegion();
        region.setId(regionId);
        return region;
    }

    public static AbstractCloudRegion createTestRegion(final Long regionId, final String code) {
        final AwsRegion region = new AwsRegion();
        region.setId(regionId);
        region.setRegionCode(code);
        return region;
    }

    public static String buildBillingIndex(final String prefix, final LocalDateTime syncDate) {
        return prefix
               + EntityToBillingRequestConverter.SIMPLE_DATE_FORMAT.format(syncDate.toLocalDate());
    }

    private static ArrayList<String> toStringArray(final Object object) {
        return new ArrayList<>((Collection<? extends String>) object);
    }
}
