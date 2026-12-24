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

package com.epam.pipeline.elasticsearch.client;

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.client.v6.ElasticsearchServiceClientV6;
import com.epam.pipeline.elasticsearch.client.v7.ElasticsearchServiceClientV7;
import com.epam.pipeline.elasticsearch.model.IndexInfo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The index operations of both clients against a stub server: the request each one sends, and how each one reads
 * the response.
 */
class ElasticsearchServiceClientIndexTest {

    private static final String INDEX = "cp-storage-1";
    private static final String OLD_INDEX = "cp-storage-0";
    private static final String ALIAS = "cp-storage";
    private static final String FIELD = "lastModified";
    private static final long BEFORE = 1_700_000_000_000L;
    private static final long CREATED = 1_600_000_000_000L;
    private static final long DELETED = 3L;
    private static final int OK = 200;
    private static final int NOT_FOUND = 404;
    private static final int BAD_REQUEST = 400;
    private static final String ACKNOWLEDGED = "{\"acknowledged\":true}";
    private static final ObjectMapper JSON = new ObjectMapper();

    private StubElasticsearchServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new StubElasticsearchServer();
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldListIndicesWithAliasesAndCreationDate(final ElasticStackVersion version) {
        server.answer("GET", "/" + ALIAS + "-*", OK, "{"
                + index(INDEX, ALIAS, CREATED) + ","
                + index(OLD_INDEX, null, CREATED + 1) + "}");

        final List<IndexInfo> indices = client(version).listIndices(ALIAS + "-*");

        assertEquals(Arrays.asList(
                new IndexInfo(INDEX, Collections.singletonList(ALIAS), CREATED),
                new IndexInfo(OLD_INDEX, Collections.emptyList(), CREATED + 1)),
                indices.stream().sorted((a, b) -> b.getName().compareTo(a.getName())).toList());
        final String query = server.getLast("GET", "/" + ALIAS + "-*").query();
        assertTrue(query.contains("ignore_unavailable=true"), query);
        assertTrue(query.contains("allow_no_indices=true"), query);
        assertTrue(query.contains("expand_wildcards=open"), query);
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldListNoIndices(final ElasticStackVersion version) {
        server.answer("GET", "/" + ALIAS + "-*", OK, "{}");

        assertEquals(Collections.emptyList(), client(version).listIndices(ALIAS + "-*"));
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldUpdateRefreshInterval(final ElasticStackVersion version) throws IOException {
        server.answer("PUT", "/" + INDEX + "/_settings", OK, ACKNOWLEDGED);

        client(version).updateRefreshInterval(INDEX, "-1");

        assertEquals("-1", refreshInterval(server.getLast("PUT", "/" + INDEX + "/_settings").body()).asText());
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldRestoreDefaultRefreshIntervalWithNull(final ElasticStackVersion version) throws IOException {
        server.answer("PUT", "/" + INDEX + "/_settings", OK, ACKNOWLEDGED);

        client(version).updateRefreshInterval(INDEX, null);

        assertTrue(refreshInterval(server.getLast("PUT", "/" + INDEX + "/_settings").body()).isNull());
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldFailToUpdateRefreshIntervalOnError(final ElasticStackVersion version) {
        server.answer("PUT", "/" + INDEX + "/_settings", BAD_REQUEST, error());

        assertThrows(RuntimeException.class, () -> client(version).updateRefreshInterval(INDEX, "-1"));
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldFailToUpdateRefreshIntervalIfNotAcknowledged(final ElasticStackVersion version) {
        server.answer("PUT", "/" + INDEX + "/_settings", OK, "{\"acknowledged\":false}");

        assertThrows(IllegalStateException.class, () -> client(version).updateRefreshInterval(INDEX, null));
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldRefreshIndex(final ElasticStackVersion version) {
        server.answer("POST", "/" + INDEX + "/_refresh", OK,
                "{\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0}}");

        client(version).refreshIndex(INDEX);

        server.getLast("POST", "/" + INDEX + "/_refresh");
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldDeleteDocumentsBefore(final ElasticStackVersion version) throws IOException {
        server.answer("POST", "/" + INDEX + "/_delete_by_query", OK, deleteByQuery("[]"));

        assertEquals(DELETED, client(version).deleteDocumentsBefore(INDEX, FIELD, BEFORE));

        final StubElasticsearchServer.Received request = server.getLast("POST", "/" + INDEX + "/_delete_by_query");
        assertTrue(request.query().contains("conflicts=proceed"), request.query());
        assertTrue(request.query().contains("refresh=true"), request.query());
        final JsonNode range = JSON.readTree(request.body()).path("query").path("range").path(FIELD);
        // V6 writes "lt" as an exclusive "to"
        if (range.has("lt")) {
            assertEquals(BEFORE, range.get("lt").asLong());
        } else {
            assertEquals(BEFORE, range.get("to").asLong());
            assertEquals(false, range.get("include_upper").asBoolean());
        }
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldFailToDeleteDocumentsBeforeOnFailures(final ElasticStackVersion version) {
        server.answer("POST", "/" + INDEX + "/_delete_by_query", OK, deleteByQuery("[{\"index\":\"" + INDEX
                + "\",\"type\":\"_doc\",\"id\":\"1\",\"status\":409,"
                + "\"cause\":{\"type\":\"version_conflict_engine_exception\",\"reason\":\"conflict\"}}]"));

        assertThrows(IllegalStateException.class, () -> client(version).deleteDocumentsBefore(INDEX, FIELD, BEFORE));
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldGetIndexNamesByAlias(final ElasticStackVersion version) {
        server.answer("HEAD", "/" + ALIAS, OK, "")
                .answer("GET", "/" + ALIAS, OK, "{" + index(INDEX, ALIAS, CREATED) + "}");

        assertEquals(Collections.singletonList(INDEX), client(version).getIndexNamesByAlias(ALIAS));
    }

    // an index named as the alias appears when documents are written before the first build
    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldGetIndexNamedAsAlias(final ElasticStackVersion version) {
        server.answer("HEAD", "/" + ALIAS, OK, "")
                .answer("GET", "/" + ALIAS, OK, "{" + index(ALIAS, null, CREATED) + "}");

        assertEquals(Collections.singletonList(ALIAS), client(version).getIndexNamesByAlias(ALIAS));
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldGetNoIndexNamesByMissingAlias(final ElasticStackVersion version) {
        server.answer("HEAD", "/" + ALIAS, NOT_FOUND, "");

        assertEquals(Collections.emptyList(), client(version).getIndexNamesByAlias(ALIAS));
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldMoveIndexAliasInOneRequest(final ElasticStackVersion version) throws IOException {
        server.answer("POST", "/_aliases", OK, ACKNOWLEDGED);

        client(version).moveIndexAlias(ALIAS, INDEX, Arrays.asList(OLD_INDEX, INDEX));

        final JsonNode actions = JSON.readTree(server.getLast("POST", "/_aliases").body()).path("actions");
        assertEquals(2, actions.size());
        assertAliasAction(actions.get(0).path("add"), INDEX);
        assertAliasAction(actions.get(1).path("remove"), OLD_INDEX);
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldGetNoDeleteRequestsFromMissingIndex(final ElasticStackVersion version) {
        server.answer("POST", "/" + INDEX + "/_search", NOT_FOUND, indexNotFound());

        assertEquals(Collections.emptyList(), client(version).getDeleteRequestsByTerm(FIELD, "v1", INDEX));
        assertEquals(Collections.emptyList(), client(version).getDeleteRequests("1", INDEX));
    }

    private ElasticsearchServiceClient client(final ElasticStackVersion version) {
        return version == ElasticStackVersion.V6
                ? new ElasticsearchServiceClientV6("localhost", server.getPort(), "http", null)
                : new ElasticsearchServiceClientV7("localhost", server.getPort(), "http", null);
    }

    // V6 writes the index and alias of an action as one-item arrays
    private static void assertAliasAction(final JsonNode action, final String index) {
        assertEquals(index, action.has("index") ? action.get("index").asText() : action.get("indices").get(0).asText());
        assertEquals(ALIAS, action.has("alias") ? action.get("alias").asText() : action.get("aliases").get(0).asText());
    }

    // V6 writes the settings flat, V7 nested
    private static JsonNode refreshInterval(final String body) throws IOException {
        final JsonNode settings = JSON.readTree(body);
        return settings.has("index.refresh_interval")
                ? settings.get("index.refresh_interval")
                : settings.path("index").get("refresh_interval");
    }

    private static String index(final String name, final String alias, final long created) {
        final String aliases = alias == null ? "{}" : "{\"" + alias + "\":{}}";
        return "\"" + name + "\":{\"aliases\":" + aliases + ",\"mappings\":{},\"settings\":{\"index\":{"
                + "\"creation_date\":\"" + created + "\",\"number_of_shards\":\"1\",\"number_of_replicas\":\"0\","
                + "\"uuid\":\"uuid-" + name + "\",\"provided_name\":\"" + name + "\"}}}";
    }

    private static String deleteByQuery(final String failures) {
        return "{\"took\":5,\"timed_out\":false,\"total\":" + DELETED + ",\"deleted\":" + DELETED + ","
                + "\"batches\":1,\"version_conflicts\":0,\"noops\":0,\"retries\":{\"bulk\":0,\"search\":0},"
                + "\"throttled_millis\":0,\"requests_per_second\":-1.0,\"throttled_until_millis\":0,"
                + "\"failures\":" + failures + "}";
    }

    private static String indexNotFound() {
        return "{\"error\":{\"root_cause\":[{\"type\":\"index_not_found_exception\",\"reason\":\"no such index\"}],"
                + "\"type\":\"index_not_found_exception\",\"reason\":\"no such index\",\"index\":\"" + INDEX + "\"},"
                + "\"status\":404}";
    }

    private static String error() {
        return "{\"error\":{\"root_cause\":[{\"type\":\"illegal_argument_exception\",\"reason\":\"bad\"}],"
                + "\"type\":\"illegal_argument_exception\",\"reason\":\"bad\"},\"status\":400}";
    }
}
