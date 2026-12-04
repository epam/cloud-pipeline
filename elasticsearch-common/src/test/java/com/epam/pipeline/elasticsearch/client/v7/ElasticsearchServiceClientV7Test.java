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
package com.epam.pipeline.elasticsearch.client.v7;

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearch.model.BulkResponse;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import org.junit.jupiter.api.Test;
import org.opensearch.client.json.JsonpMapper;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.opensearch.core.bulk.OperationType;
import org.opensearch.client.transport.Endpoint;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.TransportOptions;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElasticsearchServiceClientV7Test {

    private static final String INDEX = "cp-pipeline-run";
    private static final int CREATED = 201;
    private static final int BAD_REQUEST = 400;

    @Test
    void shouldReturnFailedItemsOfBulkRequest() {
        final org.opensearch.client.opensearch.core.BulkResponse response =
                org.opensearch.client.opensearch.core.BulkResponse.of(b -> b
                        .errors(true)
                        .took(1)
                        .items(Arrays.asList(
                                BulkResponseItem.of(i -> i.operationType(OperationType.Index).index(INDEX).id("1")
                                        .status(CREATED)),
                                BulkResponseItem.of(i -> i.operationType(OperationType.Index).index(INDEX).id("2")
                                        .status(BAD_REQUEST)
                                        .error(e -> e.type("mapper_parsing_exception").reason("failed to parse"))))));
        final ElasticsearchServiceClientV7 client =
                new ElasticsearchServiceClientV7(new OpenSearchClient(new StubTransport(response)));

        final BulkResponse result = client.sendRequests(INDEX, Arrays.asList(document("1"), document("2")));

        final BulkItemResponse[] items = result.getItems();
        assertEquals(2, items.length);
        assertFalse(items[0].isFailed());
        assertNull(items[0].getFailureStatus());
        assertTrue(items[1].isFailed());
        assertEquals(BAD_REQUEST, (int) items[1].getFailureStatus());
        assertEquals("failed to parse", items[1].getFailureMessage());
    }

    private static DocWriteRequest document(final String id) {
        return new IndexRequest(INDEX, ElasticStackVersion.V7).id(id).source(Collections.singletonMap("f", id));
    }

    private static final class StubTransport implements OpenSearchTransport {

        private final Object response;
        private final JsonpMapper mapper = new JacksonJsonpMapper();

        StubTransport(final Object response) {
            this.response = response;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <Q, R, E> R performRequest(final Q request, final Endpoint<Q, R, E> endpoint,
                                          final TransportOptions options) {
            return (R) response;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <Q, R, E> CompletableFuture<R> performRequestAsync(final Q request, final Endpoint<Q, R, E> endpoint,
                                                                  final TransportOptions options) {
            return CompletableFuture.completedFuture((R) response);
        }

        @Override
        public JsonpMapper jsonpMapper() {
            return mapper;
        }

        @Override
        public TransportOptions options() {
            return null;
        }

        @Override
        public void close() {
            // nothing to close
        }
    }
}
