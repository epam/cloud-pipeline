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

package com.epam.pipeline.elasticsearch;

import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.rest.RestStatus;
import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch._types.ErrorResponse;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.transport.TransportException;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ElasticsearchErrorsTest {

    private static final int TOO_MANY_REQUESTS = 429;
    private static final int BAD_REQUEST = 400;
    private static final int FORBIDDEN = 403;
    private static final int TOO_LARGE = 413;

    @Test
    void shouldReadStatusOfElasticsearchV6Error() {
        assertEquals(TOO_MANY_REQUESTS, (int) ElasticsearchErrors.getStatus(
                new ElasticsearchStatusException("rejected", RestStatus.TOO_MANY_REQUESTS)));
    }

    @Test
    void shouldReadStatusOfOpenSearchError() {
        assertEquals(BAD_REQUEST, (int) ElasticsearchErrors.getStatus(new OpenSearchException(ErrorResponse.of(r -> r
                .status(BAD_REQUEST)
                .error(e -> e.type("mapper_parsing_exception").reason("failed to parse"))))));
    }

    @Test
    void shouldReadStatusOfElasticsearchV6ResponseError() throws IOException {
        assertEquals(TOO_LARGE, (int) ElasticsearchErrors.getStatus(new ElasticsearchException("Failed to insert",
                org.elasticsearch.client.ResponseExceptions.withStatus(TOO_LARGE))));
    }

    @Test
    void shouldReadStatusOfOpenSearchResponseError() throws IOException {
        // the OpenSearch transport throws this for 413, 429 and 5xx, and wraps it in a TransportException for 403
        assertEquals(TOO_LARGE, (int) ElasticsearchErrors.getStatus(new ElasticsearchException("Failed to insert",
                org.opensearch.client.transport.httpclient5.ResponseExceptions.withStatus(TOO_LARGE))));
        assertEquals(FORBIDDEN, (int) ElasticsearchErrors.getStatus(new ElasticsearchException("Failed to insert",
                new TransportException("Forbidden",
                        org.opensearch.client.transport.httpclient5.ResponseExceptions.withStatus(FORBIDDEN)))));
    }

    @Test
    void shouldReadStatusOfWrappedError() {
        assertEquals(TOO_MANY_REQUESTS, (int) ElasticsearchErrors.getStatus(new ElasticsearchException(
                "Failed to insert", new ElasticsearchStatusException("rejected", RestStatus.TOO_MANY_REQUESTS))));
    }

    @Test
    void shouldReturnNoStatusIfRequestGotNoAnswer() {
        assertNull(ElasticsearchErrors.getStatus(
                new ElasticsearchException("Failed to insert", new IOException("Broken pipe"))));
        assertNull(ElasticsearchErrors.getStatus(null));
    }
}
