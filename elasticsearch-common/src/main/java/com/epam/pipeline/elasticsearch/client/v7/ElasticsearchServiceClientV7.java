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

package com.epam.pipeline.elasticsearch.client.v7;

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.ElasticsearchException;
import com.epam.pipeline.elasticsearch.client.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearch.model.DeleteRequest;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexInfo;
import com.epam.pipeline.elasticsearch.model.MultiSearchRequest;
import com.epam.pipeline.elasticsearch.model.MultiSearchResponse;
import com.epam.pipeline.elasticsearch.model.Scroll;
import com.epam.pipeline.elasticsearch.model.SearchRequest;
import com.epam.pipeline.elasticsearch.model.SearchResponse;
import com.epam.pipeline.elasticsearch.model.v7.action.DocWriterRequestFactoryV7;
import com.epam.pipeline.elasticsearch.model.v7.action.bulk.BulkItemResponseV7;
import com.epam.pipeline.elasticsearch.model.v7.action.bulk.BulkResponseV7;
import com.epam.pipeline.elasticsearch.model.v7.action.search.MultiSearchRequestV7;
import com.epam.pipeline.elasticsearch.model.v7.action.search.MultiSearchResponseV7;
import com.epam.pipeline.elasticsearch.model.v7.action.search.SearchRequestV7;
import com.epam.pipeline.elasticsearch.model.v7.action.search.SearchResponseV7;
import com.epam.pipeline.elasticsearch.model.v7.search.ScrollV7;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManager;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.util.Timeout;
import org.opensearch.client.json.JsonData;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.Conflicts;
import org.opensearch.client.opensearch._types.ExpandWildcard;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch._types.Refresh;
import org.opensearch.client.opensearch._types.query_dsl.Query;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.opensearch.client.opensearch.core.DeleteByQueryResponse;
import org.opensearch.client.opensearch.core.MsearchResponse;
import org.opensearch.client.opensearch.core.ScrollRequest;
import org.opensearch.client.opensearch.core.bulk.BulkOperation;
import org.opensearch.client.opensearch.generic.Body;
import org.opensearch.client.opensearch.generic.Request;
import org.opensearch.client.opensearch.generic.Requests;
import org.opensearch.client.opensearch.generic.Response;
import org.opensearch.client.opensearch.indices.CreateIndexResponse;
import org.opensearch.client.opensearch.indices.GetIndexResponse;
import org.opensearch.client.opensearch.indices.IndexSettings;
import org.opensearch.client.opensearch.indices.update_aliases.Action;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonParser;
import java.io.IOException;
import javax.net.ssl.SSLContext;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
public class ElasticsearchServiceClientV7 implements ElasticsearchServiceClient {

    private static final String DEFAULT_SCROLL_KEEPALIVE = "1m";
    private static final int HTTP_ERROR = 300;

    @SuppressWarnings("unchecked")
    private static final Class<Map<String, Object>> DOCUMENT_CLASS =
            (Class<Map<String, Object>>) (Class<?>) Map.class;

    private final OpenSearchClient client;
    private final JacksonJsonpMapper mapper;

    public ElasticsearchServiceClientV7(final String elasticsearchUrl,
                                        final int elasticsearchPort,
                                        final String elasticsearchScheme,
                                        final String elasticsearchAuth) {
        this(elasticsearchUrl, elasticsearchPort, elasticsearchScheme, null, elasticsearchAuth);
    }

    public ElasticsearchServiceClientV7(final String elasticsearchUrl,
                                        final int elasticsearchPort,
                                        final String elasticsearchScheme,
                                        final Integer socketTimeout,
                                        final String elasticsearchAuth) {
        this(elasticsearchUrl, elasticsearchPort, elasticsearchScheme, socketTimeout, elasticsearchAuth, null);
    }

    /**
     * @param maxConnections the connections to the cluster, in total and per node; {@code null} keeps the
     *                       client's default
     */
    public ElasticsearchServiceClientV7(final String elasticsearchUrl,
                                        final int elasticsearchPort,
                                        final String elasticsearchScheme,
                                        final Integer socketTimeout,
                                        final String elasticsearchAuth,
                                        final Integer maxConnections) {
        this.mapper = new JacksonJsonpMapper();
        final HttpHost host = new HttpHost(elasticsearchScheme, elasticsearchUrl, elasticsearchPort);
        final ApacheHttpClient5TransportBuilder builder =
                ApacheHttpClient5TransportBuilder.builder(host)
                        .setMapper(mapper);

        final boolean withAuth = StringUtils.isNotBlank(elasticsearchAuth);
        final boolean withPool = maxConnections != null && maxConnections > 0;
        if (withAuth || withPool) {
            builder.setHttpClientConfigCallback(httpClientBuilder -> {
                if (withAuth) {
                    final String encodedAuth = Base64.getEncoder()
                            .encodeToString(elasticsearchAuth.getBytes(StandardCharsets.UTF_8));
                    httpClientBuilder.setDefaultHeaders(List.of(
                            new BasicHeader("Authorization", "Basic " + encodedAuth)));
                }
                if (withPool) {
                    httpClientBuilder.setConnectionManager(buildConnectionManager(maxConnections));
                }
                return httpClientBuilder;
            });
        }
        if (socketTimeout != null && socketTimeout != 0) {
            builder.setRequestConfigCallback(reqConfigBuilder ->
                    reqConfigBuilder.setResponseTimeout(Timeout.ofMilliseconds(socketTimeout)));
        }
        this.client = new OpenSearchClient(builder.build());
    }

    ElasticsearchServiceClientV7(final OpenSearchClient client) {
        this.mapper = new JacksonJsonpMapper();
        this.client = client;
    }

    // replaces the transport's own manager, so it repeats that manager's default SSL context and connection timeouts
    static PoolingAsyncClientConnectionManager buildConnectionManager(final int maxConnections) {
        try {
            return PoolingAsyncClientConnectionManagerBuilder.create()
                    .setMaxConnTotal(maxConnections)
                    .setMaxConnPerRoute(maxConnections)
                    .setDefaultConnectionConfig(ConnectionConfig.custom()
                            .setConnectTimeout(Timeout.ofMilliseconds(
                                    ApacheHttpClient5TransportBuilder.DEFAULT_CONNECT_TIMEOUT_MILLIS))
                            .setSocketTimeout(Timeout.ofMilliseconds(
                                    ApacheHttpClient5TransportBuilder.DEFAULT_RESPONSE_TIMEOUT_MILLIS))
                            .build())
                    .setTlsStrategy(ClientTlsStrategyBuilder.create()
                            .setSslContext(SSLContext.getDefault())
                            .build())
                    .build();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot create the default SSL context", e);
        }
    }

    @Override
    public ElasticStackVersion getVersion() {
        return ElasticStackVersion.V7;
    }

    @Override
    public void createIndex(final String indexName, final String source) {
        log.debug("Start to create Elasticsearch index ...");
        try {
            if (isIndexExists(indexName)) {
                log.debug("Index with name {} already exists", indexName);
                return;
            }
            final ObjectMapper objectMapper = mapper.objectMapper();
            final JsonNode json = objectMapper.readTree(source);
            final CreateIndexResponse response = client.indices().create(request -> {
                request.index(indexName);
                if (json.has("mappings")) {
                    request.mappings(m -> {
                        final JsonParser parser = mapper.jsonProvider()
                                .createParser(new StringReader(json.get("mappings").toString()));
                        return org.opensearch.client.opensearch._types.mapping.TypeMapping._DESERIALIZER
                                .deserialize(parser, mapper).toBuilder();
                    });
                }
                if (json.has("settings")) {
                    request.settings(s -> {
                        final JsonParser parser = mapper.jsonProvider()
                                .createParser(new StringReader(json.get("settings").toString()));
                        return org.opensearch.client.opensearch.indices.IndexSettings._DESERIALIZER
                                .deserialize(parser, mapper).toBuilder();
                    });
                }
                return request;
            });
            if (!response.acknowledged()) {
                throw new IllegalStateException("Create Elasticsearch index: " + response);
            }
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to create index request: " + e.getMessage(), e);
        }
        log.debug("Elasticsearch index with name {} was created.", indexName);
    }


    @Override
    public BulkResponseV7 sendRequests(final @Nullable String indexName,
                                       final List<? extends DocWriteRequest> docWriteRequests) {
        if (CollectionUtils.isEmpty(docWriteRequests)) {
            log.warn("Index requests are empty. ");
            return null;
        }
        final List<BulkOperation> bulkOperations = docWriteRequests.stream()
                .map(DocWriterRequestFactoryV7::toRequest)
                .collect(Collectors.toList());

        if (StringUtils.isNotBlank(indexName)) {
            log.debug("Start to insert documents for index {}", indexName);
        } else {
            log.debug("Start to bulk insert of {} documents", docWriteRequests.size());
        }

        try {
            final org.opensearch.client.opensearch.core.BulkResponse bulkResponse =
                    client.bulk(BulkRequest.of(r -> {
                        r.operations(bulkOperations);
                        if (StringUtils.isNotBlank(indexName)) {
                            r.index(indexName);
                        }
                        return r;
                    }));

            // as with V6, the failed items are returned in the response, so that the caller can tell them
            // from the items that are indexed
            if (bulkResponse.errors()) {
                log.debug("Some of {} documents are not indexed", bulkOperations.size());
            }

            if (StringUtils.isNotBlank(indexName)) {
                log.debug("Stop to insert documents for index {}", indexName);
            } else {
                log.debug("Stop to bulk documents insert");
            }

            return BulkResponseV7.builder()
                    .response(bulkResponse)
                    .build();
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to insert Elasticsearch documents: " + e.getMessage(), e);
        }
    }

    @Override
    public void indexChunk(final List<DocWriteRequest> documentRequests) {
        final BulkResponseV7 response = sendRequests(null, documentRequests);
        if (Objects.isNull(response)) {
            log.debug("No documents were created in Elasticsearch for {} request(s).", documentRequests.size());
            return;
        }
        final Map<Boolean, List<BulkItemResponseV7>> indexResults = Arrays.stream(response.getItems())
                .collect(Collectors.partitioningBy(BulkItemResponseV7::isFailed));
        final List<BulkItemResponseV7> failed = indexResults.get(true);
        if (CollectionUtils.isNotEmpty(failed)) {
            log.error("Failed to insert {} of {} document(s) into Elasticsearch.",
                    failed.size(), documentRequests.size());
            failed.forEach(item -> log.error("Error for doc {} index {}: {}.",
                    item.getId(), item.getIndex(), item.getFailureMessage()));
        }
        final List<BulkItemResponseV7> successful = indexResults.get(false);
        if (CollectionUtils.isNotEmpty(successful)) {
            log.debug("Successfully inserted {} of {} document(s) into Elasticsearch).",
                    successful.size(), documentRequests.size());
        }
    }

    @Override
    public void deleteIndex(final String indexName) {
        log.debug("Start to delete index...");
        try {
            if (!isIndexExists(indexName)) {
                log.debug("Index with name does not exist. ");
                return;
            }
            client.indices().delete(r -> r.index(indexName));
        } catch (OpenSearchException | IOException e) {
            throw new ElasticsearchException("Failed to delete Elasticsearch index: " + e.getMessage(), e);
        }
        log.debug("Stop to delete index...");
    }

    @Override
    public boolean isIndexExists(final String indexName) {
        try {
            return client.indices().exists(r -> r.index(indexName)).value();
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to send the request to checks index " + e.getMessage(), e);
        }
    }

    @Override
    public void createIndexAlias(final String indexName, final String indexAlias) {
        try {
            client.indices().updateAliases(r -> r.actions(a ->
                    a.add(add -> add.index(indexName).alias(indexAlias))));
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to send create alias request" + e.getMessage(), e);
        }
    }

    @Override
    public String getIndexNameByAlias(final String alias) {
        if (!isIndexExists(alias)) {
            return null;
        }
        try {
            final GetIndexResponse response = client.indices().get(r -> r.index(alias));
            if (response.result().isEmpty()) {
                throw new ElasticsearchException("No alias is available.");
            }
            if (response.result().size() != 1) {
                throw new ElasticsearchException(
                        String.format("Unexpected indexes count: %s", response.result().size()));
            }
            return response.result().keySet().iterator().next();
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to get alias name:" + e.getMessage(), e);
        }
    }

    @Override
    public List<String> findIndices(final String pattern) {
        try {
            final GetIndexResponse response = client.indices().get(r -> r.index(pattern));
            if (response.result().isEmpty()) {
                return Collections.emptyList();
            }
            return new ArrayList<>(response.result().keySet());
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to get indices for pattern:" + e.getMessage(), e);
        }
    }

    @Override
    public List<String> getIndexNamesByAlias(final String alias) {
        if (!isIndexExists(alias)) {
            return Collections.emptyList();
        }
        try {
            final GetIndexResponse response = client.indices().get(r -> r.index(alias));
            if (response.result().isEmpty()) {
                throw new ElasticsearchException("No alias is available.");
            }
            return new ArrayList<>(response.result().keySet());
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to get alias name:" + e.getMessage(), e);
        }
    }

    @Override
    public void moveIndexAlias(final String alias, final String indexName, final Collection<String> fromIndexes) {
        final List<Action> actions = new ArrayList<>();
        actions.add(Action.of(a -> a.add(add -> add.index(indexName).alias(alias))));
        fromIndexes.stream()
                .filter(index -> !index.equals(indexName))
                .forEach(index -> actions.add(Action.of(a -> a.remove(remove -> remove.index(index).alias(alias)))));
        try {
            client.indices().updateAliases(r -> r.actions(actions));
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to move alias " + alias + ": " + e.getMessage(), e);
        }
    }

    @Override
    public List<IndexInfo> listIndices(final String pattern) {
        try {
            final GetIndexResponse response = client.indices().get(r -> r.index(pattern)
                    .ignoreUnavailable(true)
                    .allowNoIndices(true)
                    .expandWildcards(ExpandWildcard.Open));
            return response.result().entrySet().stream()
                    .map(entry -> new IndexInfo(entry.getKey(),
                            new ArrayList<>(MapUtils.emptyIfNull(entry.getValue().aliases()).keySet()),
                            getCreationDate(entry.getValue().settings())))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to list the indexes " + pattern + ": " + e.getMessage(), e);
        }
    }

    @Override
    public void updateRefreshInterval(final String indexName, final @Nullable String refreshInterval) {
        // the typed settings cannot send the explicit null that restores the default
        final JsonObject settings = Json.createObjectBuilder()
                .add("index", Json.createObjectBuilder()
                        .add("refresh_interval",
                                refreshInterval == null ? JsonValue.NULL : Json.createValue(refreshInterval)))
                .build();
        final Request request = Requests.builder()
                .method("PUT")
                .endpoint("/" + indexName + "/_settings")
                .json(settings)
                .build();
        try (Response response = client.generic().execute(request)) {
            final String body = response.getBody().map(Body::bodyAsString).orElse(StringUtils.EMPTY);
            if (response.getStatus() >= HTTP_ERROR) {
                throw new ElasticsearchException(String.format("Failed to update the settings of index %s: %d %s",
                        indexName, response.getStatus(), body));
            }
            if (!mapper.objectMapper().readTree(body).path("acknowledged").asBoolean(false)) {
                throw new IllegalStateException("Update the refresh interval of index " + indexName);
            }
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to update the settings of index " + indexName + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public void refreshIndex(final String indexName) {
        try {
            client.indices().refresh(r -> r.index(indexName));
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to refresh index " + indexName + ": " + e.getMessage(), e);
        }
    }

    @Override
    public long deleteDocumentsBefore(final String indexName, final String field, final long before) {
        try {
            final DeleteByQueryResponse response = client.deleteByQuery(r -> r.index(indexName)
                    .query(q -> q.range(range -> range.field(field).lt(JsonData.of(before))))
                    .conflicts(Conflicts.Proceed)
                    .refresh(Refresh.True));
            if (CollectionUtils.isNotEmpty(response.failures())) {
                throw new IllegalStateException("Failed to delete the old documents of index " + indexName
                        + ": " + response);
            }
            return Optional.ofNullable(response.deleted()).orElse(0L);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to delete the old documents of index " + indexName + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public SearchResponse search(final SearchRequest request) {
        try {
            final SearchRequestV7 inner = (SearchRequestV7) request.getInner();
            return new SearchResponseV7(client.search(inner.build(), DOCUMENT_CLASS));
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to find results for search query:" + e.getMessage(), e);
        }
    }

    @Override
    public SearchResponse nextScrollPage(final String scrollId, final Scroll scroll) {
        final String keepAlive = (scroll instanceof ScrollV7)
                ? ((ScrollV7) scroll).getKeepAlive()
                : DEFAULT_SCROLL_KEEPALIVE;
        try {
            return new SearchResponseV7(
                    client.scroll(ScrollRequest.of(r ->
                            r.scrollId(scrollId).scroll(t -> t.time(keepAlive))), DOCUMENT_CLASS));
        } catch (IOException e) {
            throw new ElasticsearchException(String.format("Failed to retrieve next scroll page for [%s]: %s",
                    scrollId, e.getMessage()), e);
        }
    }

    @Override
    public SearchResponse nextScrollPage(final String scrollId) {
        return nextScrollPage(scrollId, new ScrollV7(DEFAULT_SCROLL_KEEPALIVE));
    }

    @Override
    public MultiSearchResponse search(final MultiSearchRequest request) {
        try {
            final MultiSearchRequestV7 inner = (MultiSearchRequestV7) request.getInner();
            final MsearchResponse<Map<String, Object>> response =
                    client.msearch(inner.buildMsearchRequest(), DOCUMENT_CLASS);
            return new MultiSearchResponse(new MultiSearchResponseV7(response));
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to find results for multi-search query:" + e.getMessage(), e);
        }
    }

    @Override
    public List<DocWriteRequest> getDeleteRequestsByTerm(final String field,
                                                         final String value,
                                                         final String indexName) {
        final Query query = Query.of(q -> q.term(t -> t.field(field).value(FieldValue.of(value))));
        try {
            return buildDeleteRequests(indexName, query);
        } catch (OpenSearchException | IOException e) {
            return Collections.emptyList();
        }
    }

    @Override
    public List<DocWriteRequest> getDeleteRequests(final String id,
                                                   final String indexName) {
        final String wildcardId = getWildcardId(id);
        final Query query = Query.of(q -> q.wildcard(w -> w.field("id").value(wildcardId)));
        log.debug("Search request: {}", query);
        try {
            final List<DocWriteRequest> requests = buildDeleteRequests(indexName, query);
            if (CollectionUtils.isEmpty(requests)) {
                return Collections.singletonList(
                        new DeleteRequest(indexName, wildcardId, ElasticStackVersion.V7));
            }
            return requests;
        } catch (OpenSearchException | IOException e) {
            return Collections.emptyList();
        }
    }

    private List<DocWriteRequest> buildDeleteRequests(final String indexName,
                                                      final Query query) throws IOException {
        final org.opensearch.client.opensearch.core.SearchResponse<Map<String, Object>> response =
                client.search(org.opensearch.client.opensearch.core.SearchRequest.of(r ->
                        r.index(indexName).query(query)), DOCUMENT_CLASS);
        if (response.hits().total() == null || response.hits().total().value() == 0) {
            log.debug("No documents found for {} {}", indexName, query);
            return Collections.emptyList();
        }
        return response.hits().hits().stream()
                .map(hit -> {
                    log.debug("Found {} entry doc: {}", indexName, hit.id());
                    return (DocWriteRequest) new DeleteRequest(indexName, hit.id(), ElasticStackVersion.V7);
                })
                .collect(Collectors.toList());
    }

    // GET <index> returns the settings nested under "index", unless they are flat
    private static long getCreationDate(final @Nullable IndexSettings settings) {
        if (settings == null) {
            return 0L;
        }
        final Long created = Optional.ofNullable(settings.index())
                .map(IndexSettings::creationDate)
                .orElse(settings.creationDate());
        return Optional.ofNullable(created).orElse(0L);
    }

    private String getWildcardId(final String id) {
        return id + ID_DELIMITER + WILDCARD;
    }
}
