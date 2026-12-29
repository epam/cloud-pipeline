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

import org.apache.http.ConnectionClosedException;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.rest.RestStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentFailuresTest {

    private static final String INDEX = "cp-pipeline-run";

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
    void shouldSeeTimeoutsAndLostConnectionsAsTransient() {
        assertTrue(DocumentFailures.isTransient(new ElasticsearchException("Failed to insert Elasticsearch documents",
                new SocketTimeoutException("30,000 milliseconds timeout on connection http-outgoing-2 [ACTIVE]"))));
        assertTrue(DocumentFailures.isTransient(
                new ElasticsearchException("Failed to insert", new ConnectException("Connection refused"))));
        assertTrue(DocumentFailures.isTransient(
                new ElasticsearchException("Failed to insert", new IOException("Broken pipe"))));
        assertTrue(DocumentFailures.isTransient(
                new ElasticsearchException("Failed to insert", new IOException("Connection reset by peer"))));
        assertTrue(DocumentFailures.isTransient(new ElasticsearchException("Failed to insert",
                new IOException("listener timeout after waiting for [90000] ms"))));
        // httpcore-nio, when Elasticsearch closes the connection before it answers, e.g. while it restarts
        assertTrue(DocumentFailures.isTransient(new ElasticsearchException("Failed to insert",
                new ConnectionClosedException("Connection closed unexpectedly"))));
        assertTrue(DocumentFailures.isTransient(new IllegalStateException("wrapped",
                new ElasticsearchException("Failed to insert", new SocketTimeoutException("Read timed out")))));
    }

    @Test
    void shouldNotSeeOtherErrorsAsTransient() {
        assertFalse(DocumentFailures.isTransient(status(RestStatus.BAD_REQUEST)));
        assertFalse(DocumentFailures.isTransient(status(RestStatus.TOO_MANY_REQUESTS)));
        assertFalse(DocumentFailures.isTransient(new ElasticsearchException("Failed")));
        assertFalse(DocumentFailures.isTransient(
                new ElasticsearchException("Failed to insert", new IOException("Unexpected end of stream"))));
        assertFalse(DocumentFailures.isTransient(new IllegalArgumentException("Failed")));
        assertFalse(DocumentFailures.isTransient(null));
    }

    @Test
    void shouldAttributeItemFailuresByStatus() {
        assertTrue(DocumentFailures.isCausedByDocument(failedItem(new IllegalArgumentException("mapping"))));
        assertFalse(DocumentFailures.isCausedByDocument(failedItem(status(RestStatus.TOO_MANY_REQUESTS))));
        final ShardId shardId = new ShardId(new Index(INDEX, "uuid"), 1);
        assertFalse(DocumentFailures.isCausedByDocument(new BulkItemResponse(1, DocWriteRequest.OpType.INDEX,
                new IndexResponse(shardId, "_doc", "1", 1, 1, 1, true))));
    }

    private static ElasticsearchStatusException status(final RestStatus status) {
        return new ElasticsearchStatusException("failed", status);
    }

    private static BulkItemResponse failedItem(final Exception cause) {
        return new BulkItemResponse(1, DocWriteRequest.OpType.INDEX,
                new BulkItemResponse.Failure(INDEX, "_doc", "1", cause));
    }
}
