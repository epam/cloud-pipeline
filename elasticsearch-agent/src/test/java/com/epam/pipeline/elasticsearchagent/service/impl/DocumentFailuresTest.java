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

import com.epam.pipeline.elasticsearch.ElasticsearchException;
import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkItemResponseV6;
import com.epam.pipeline.elasticsearch.model.v7.action.bulk.BulkItemResponseV7;
import org.apache.hc.core5.http.ConnectionClosedException;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.rest.RestStatus;
import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch._types.ErrorResponse;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.opensearch.core.bulk.OperationType;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentFailuresTest {

    private static final String INDEX = "cp-pipeline-run";
    private static final int BAD_REQUEST = 400;
    private static final int TOO_MANY_REQUESTS = 429;

    @Test
    void shouldAttributeBadRequestAndTooLargeRequestToDocument() {
        assertTrue(DocumentFailures.isCausedByDocument(status(RestStatus.BAD_REQUEST)));
        assertTrue(DocumentFailures.isCausedByDocument(status(RestStatus.REQUEST_ENTITY_TOO_LARGE)));
    }

    @Test
    void shouldNotAttributeElasticsearchStatusesToDocument() {
        assertFalse(DocumentFailures.isCausedByDocument(status(RestStatus.TOO_MANY_REQUESTS)));
        assertFalse(DocumentFailures.isCausedByDocument(status(RestStatus.FORBIDDEN)));
        assertFalse(DocumentFailures.isCausedByDocument(status(RestStatus.SERVICE_UNAVAILABLE)));
        assertFalse(DocumentFailures.isCausedByDocument(status(RestStatus.INTERNAL_SERVER_ERROR)));
    }

    @Test
    void shouldAttributeBrokenPipeToDocument() {
        assertTrue(DocumentFailures.isCausedByDocument(
                new ElasticsearchException("Failed to insert", new IOException("Broken pipe"))));
    }

    @Test
    void shouldAttributeConnectionResetToDocument() {
        assertTrue(DocumentFailures.isCausedByDocument(
                new ElasticsearchException("Failed to insert", new IOException("Connection reset by peer"))));
    }

    @Test
    void shouldAttributeConnectionClosedByOpenSearchToDocument() {
        assertTrue(DocumentFailures.isCausedByDocument(new ElasticsearchException("Failed to insert",
                new ConnectionClosedException("Connection closed by peer"))));
    }

    @Test
    void shouldNotAttributeListenerTimeoutToDocument() {
        // the synchronous client of Elasticsearch 6 throws a plain IOException on its retry timeout
        assertFalse(DocumentFailures.isCausedByDocument(new ElasticsearchException("Failed to insert",
                new IOException("listener timeout after waiting for [30000] ms"))));
    }

    @Test
    void shouldNotAttributeTimeoutsAndRefusedConnectionsToDocument() {
        assertFalse(DocumentFailures.isCausedByDocument(
                new ElasticsearchException("Failed to insert", new SocketTimeoutException("Read timed out"))));
        assertFalse(DocumentFailures.isCausedByDocument(
                new ElasticsearchException("Failed to insert", new ConnectException("Connection refused"))));
    }

    @Test
    void shouldNotAttributeOtherErrorsToDocument() {
        assertFalse(DocumentFailures.isCausedByDocument(new ElasticsearchException("Failed")));
        assertFalse(DocumentFailures.isCausedByDocument(new IllegalArgumentException("Failed")));
    }

    @Test
    void shouldAttributeOpenSearchErrorsByStatus() {
        assertTrue(DocumentFailures.isCausedByDocument(openSearchError(BAD_REQUEST)));
        assertFalse(DocumentFailures.isCausedByDocument(openSearchError(TOO_MANY_REQUESTS)));
    }

    @Test
    void shouldAttributeItemFailuresByStatus() {
        assertTrue(DocumentFailures.isCausedByDocument(failedItem(new IllegalArgumentException("mapping"))));
        assertFalse(DocumentFailures.isCausedByDocument(failedItem(status(RestStatus.TOO_MANY_REQUESTS))));
        final ShardId shardId = new ShardId(new Index(INDEX, "uuid"), 1);
        assertFalse(DocumentFailures.isCausedByDocument(new BulkItemResponseV6(new BulkItemResponse(1,
                DocWriteRequest.OpType.INDEX, new IndexResponse(shardId, "_doc", "1", 1, 1, 1, true)))));
    }

    @Test
    void shouldAttributeOpenSearchItemFailuresByStatus() {
        assertTrue(DocumentFailures.isCausedByDocument(openSearchItem(BAD_REQUEST)));
        assertFalse(DocumentFailures.isCausedByDocument(openSearchItem(TOO_MANY_REQUESTS)));
    }

    private static ElasticsearchStatusException status(final RestStatus status) {
        return new ElasticsearchStatusException("failed", status);
    }

    private static BulkItemResponseV6 failedItem(final Exception cause) {
        return new BulkItemResponseV6(new BulkItemResponse(1, DocWriteRequest.OpType.INDEX,
                new BulkItemResponse.Failure(INDEX, "_doc", "1", cause)));
    }

    private static OpenSearchException openSearchError(final int status) {
        return new OpenSearchException(ErrorResponse.of(r -> r
                .status(status)
                .error(e -> e.type("error").reason("failed"))));
    }

    private static BulkItemResponseV7 openSearchItem(final int status) {
        return new BulkItemResponseV7(BulkResponseItem.of(b -> b
                .operationType(OperationType.Index).index(INDEX).id("1").status(status)
                .error(e -> e.type("error").reason("failed"))));
    }
}
