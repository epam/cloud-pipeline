/*
 * Copyright 2017-2024 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.monitor.service.elasticsearch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.apache.http.client.methods.HttpHead;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.entity.ContentType;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.rest.RestStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Slf4j
public class ElasticsearchService {

    // Without a charset: Elasticsearch 5 logs a deprecation warning for each request that has one
    private static final ContentType NDJSON = ContentType.create("application/x-ndjson");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final RestHighLevelClient elasticsearchClient;
    private final int bulkSize;
    private final ElasticsearchType type;

    public ElasticsearchService(final RestHighLevelClient elasticsearchClient,
                               @Value("${es.index.bulk.size:1000}") final int bulkSize,
                               @Value("${es.type:elasticsearch}") final ElasticsearchType type) {
        this.elasticsearchClient = elasticsearchClient;
        this.bulkSize = bulkSize;
        this.type = type;
    }

    public void createIndexIfNotExists(final String indexName, final String source) {
        log.debug("Start to create Elasticsearch index ...");
        try {
            if (isIndexExists(indexName)) {
                log.debug("Index with name {} already exists", indexName);
                return;
            }
            final Request request = new Request(HttpPut.METHOD_NAME, "/" + indexName);
            request.setJsonEntity(source);

            final Response response = elasticsearchClient.getLowLevelClient().performRequest(request);
            final int statusCode = response.getStatusLine().getStatusCode();
            Assert.isTrue(statusCode == RestStatus.OK.getStatus(),
                    "Create Elasticsearch index: " + response);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to create index request: " + e.getMessage(), e);
        }
        log.debug("Elasticsearch index with name {} was created.", indexName);
    }

    public void insertBulkDocuments(final List<IndexRequest> indexRequests) {
        ListUtils.partition(indexRequests, bulkSize).forEach(this::insertDocuments);
    }

    /**
     * Uses the low level client, as the bulk API of the high level one always sends a document type and requires
     * it in the response, and OpenSearch has none.
     */
    private void insertDocuments(final List<IndexRequest> indexRequests) {
        final Request request = new Request(HttpPost.METHOD_NAME, "/_bulk");
        request.setEntity(new ByteArrayEntity(indexRequests.stream()
                .map(this::toBulkLines)
                .collect(Collectors.joining()).getBytes(StandardCharsets.UTF_8), NDJSON));
        try (InputStream response = elasticsearchClient.getLowLevelClient().performRequest(request)
                .getEntity().getContent()) {
            MAPPER.readTree(response).path("items").findValues("index").stream()
                    .filter(item -> item.has("error"))
                    .forEach(item -> log.error("Error for doc {} index {}: {}.",
                            item.path("_id").asText(), item.path("_index").asText(), item.path("error")));
        } catch (IOException e) {
            log.error("Partial error during index sync: {}.", e.getMessage());
        }
    }

    private String toBulkLines(final IndexRequest indexRequest) {
        final ObjectNode action = MAPPER.createObjectNode();
        final ObjectNode index = action.putObject("index").put("_index", indexRequest.index());
        if (type != ElasticsearchType.OPENSEARCH) {
            index.put("_type", indexRequest.type());
        }
        index.put("_id", indexRequest.id());
        return action + "\n" + indexRequest.source().utf8ToString() + "\n";
    }

    private boolean isIndexExists(final String indexName) {
        try {
            final Request request = new Request(HttpHead.METHOD_NAME, "/" + indexName);
            final Response response = elasticsearchClient.getLowLevelClient().performRequest(request);
            final int statusCode = response.getStatusLine().getStatusCode();
            if (statusCode == RestStatus.NOT_FOUND.getStatus()) {
                return false;
            }
            if (statusCode == RestStatus.OK.getStatus()) {
                return true;
            }
            throw new ElasticsearchException("Failed to send the request to checks index " + response);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to send the request to checks index " + e.getMessage(), e);
        }
    }
}
