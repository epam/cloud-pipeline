/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.elasticsearchagent.model.status.IndexInfo;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.elasticsearch.cluster.metadata.AliasMetaData;
import org.elasticsearch.action.support.IndicesOptions;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.index.reindex.BulkByScrollResponse;
import org.elasticsearch.index.reindex.DeleteByQueryRequest;
import org.elasticsearch.action.admin.indices.refresh.RefreshRequest;
import org.elasticsearch.action.admin.indices.settings.get.GetSettingsRequest;
import org.elasticsearch.action.admin.indices.settings.get.GetSettingsResponse;
import org.elasticsearch.action.admin.indices.settings.put.UpdateSettingsRequest;
import org.elasticsearch.action.support.master.AcknowledgedResponse;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.action.admin.indices.alias.IndicesAliasesRequest;
import org.elasticsearch.action.admin.indices.alias.IndicesAliasesRequest.AliasActions;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.admin.indices.create.CreateIndexRequest;
import org.elasticsearch.action.admin.indices.create.CreateIndexResponse;
import org.elasticsearch.action.admin.indices.delete.DeleteIndexRequest;
import org.elasticsearch.action.admin.indices.get.GetIndexRequest;
import org.elasticsearch.action.admin.indices.get.GetIndexResponse;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.search.MultiSearchRequest;
import org.elasticsearch.action.search.MultiSearchResponse;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.action.search.SearchScrollRequest;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.client.core.CountRequest;
import org.elasticsearch.common.xcontent.XContentType;
import org.elasticsearch.rest.RestStatus;
import org.elasticsearch.search.Scroll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.Collection;
import java.util.stream.Collectors;
import java.util.Arrays;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class ElasticsearchServiceClientImpl implements ElasticsearchServiceClient {

    private static final String REFRESH_INTERVAL = "index.refresh_interval";

    private RestHighLevelClient client;

    @Autowired
    public ElasticsearchServiceClientImpl(RestHighLevelClient client) {
        this.client = client;
    }

    @Override
    public void createIndex(String indexName, String source) {

        log.debug("Start to create Elasticsearch index ...");

        CreateIndexRequest request = new CreateIndexRequest(indexName);
        request.source(source, XContentType.JSON);

        try {
            if (isIndexExists(indexName)) {
                log.debug("Index with name {} already exists", indexName);
                return;
            }
            CreateIndexResponse createIndexResponse = client.indices().create(request, RequestOptions.DEFAULT);

            Assert.isTrue(createIndexResponse.isAcknowledged(),
                    "Create Elasticsearch index: " + createIndexResponse.toString());
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to create index request: " + e.getMessage(), e);
        }

        log.debug("Elasticsearch index with name {} was created.", indexName);
    }

    @Override
    public BulkResponse sendRequests(String indexName, List<? extends DocWriteRequest> docWriteRequests) {
        if (CollectionUtils.isEmpty(docWriteRequests)) {
            log.warn("Index requests are empty. ");
            return null;
        }
        BulkRequest bulkRequest = new BulkRequest();
        docWriteRequests.forEach(bulkRequest::add);

        log.debug("Start to insert documents for index {}", indexName);

        try {
            BulkResponse bulkResponse = client.bulk(bulkRequest, RequestOptions.DEFAULT);
            Assert.isTrue(bulkResponse.status() == RestStatus.OK,
                    "Failed to create Elasticsearch documents: " + bulkResponse.toString());

            log.debug("Stop to insert documents for index {}", indexName);

            return bulkResponse;
        } catch(IOException e) {
            throw new ElasticsearchException("Failed to insert Elasticsearch documents: " + e.getMessage(), e);
        }
    }

    @Override
    public void deleteIndex(String indexName) {
        log.debug("Start to delete index...");
        try {
            if (!isIndexExists(indexName)) {
                log.debug("Index with name does not exist. ");
                return;
            }

            DeleteIndexRequest request = new DeleteIndexRequest(indexName);
            client.indices().delete(request, RequestOptions.DEFAULT);

        } catch (ElasticsearchException exception) {
            if (exception.status() == RestStatus.NOT_FOUND) {
                throw new ElasticsearchException("Response status " + RestStatus.NOT_FOUND + ": " +
                        exception.getMessage(), exception);
            }
            throw new ElasticsearchException("Failed to delete Elasticsearch index: " + exception.getMessage(),
                    exception);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to delete Elasticsearch index: " + e.getMessage(), e);
        }
        log.debug("Stop to delete index...");
    }

    @Override
    public boolean isIndexExists(String indexName) {
        GetIndexRequest request = new GetIndexRequest();
        request.indices(indexName);
        try {
            return client.indices().exists(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to send the request to checks index " + e.getMessage(), e);
        }
    }

    @Override
    public long countDocuments(final String indexName) {
        try {
            return client.count(new CountRequest(indexName), RequestOptions.DEFAULT).getCount();
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to count the documents of index " + indexName + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public void createIndexAlias(final String indexName, final String indexAlias) {
        IndicesAliasesRequest request = new IndicesAliasesRequest();
        AliasActions aliasAction =
                new AliasActions(AliasActions.Type.ADD)
                        .index(indexName)
                        .alias(indexAlias);
        request.addAliasAction(aliasAction);
        try {
            client.indices().updateAliases(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to send create alias request" + e.getMessage(), e);
        }
    }

    @Override
    public Map<String, String> getIndexSettings(final String indexName) {
        try {
            final GetSettingsResponse response = client.indices().getSettings(
                    new GetSettingsRequest().indices(indexName), RequestOptions.DEFAULT);
            final Settings settings = response.getIndexToSettings().get(indexName);
            if (settings == null) {
                return Collections.emptyMap();
            }
            final Map<String, String> values = new HashMap<>();
            settings.keySet().forEach(key -> values.put(key, settings.get(key)));
            return values;
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to get the settings of index " + indexName + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public void updateIndexSettings(final String indexName, final Map<String, String> settings) {
        final Settings.Builder builder = Settings.builder();
        settings.forEach(builder::put);
        try {
            final AcknowledgedResponse response = client.indices().putSettings(
                    new UpdateSettingsRequest(indexName).settings(builder), RequestOptions.DEFAULT);
            if (!response.isAcknowledged()) {
                // the master applies the settings, only not every node confirmed them within the timeout
                log.warn("The update of the settings {} of index {} is not acknowledged yet", settings, indexName);
            }
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to update the settings of index " + indexName + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public void updateRefreshInterval(final String indexName, final String refreshInterval) {
        final Settings.Builder settings = Settings.builder();
        if (refreshInterval == null) {
            settings.putNull(REFRESH_INTERVAL);
        } else {
            settings.put(REFRESH_INTERVAL, refreshInterval);
        }
        try {
            final AcknowledgedResponse response = client.indices().putSettings(
                    new UpdateSettingsRequest(indexName).settings(settings), RequestOptions.DEFAULT);
            Assert.isTrue(response.isAcknowledged(), "Update the refresh interval of index " + indexName);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to update the settings of index " + indexName + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public long deleteDocumentsBefore(final String indexName, final String field, final long before) {
        final DeleteByQueryRequest request = new DeleteByQueryRequest(indexName);
        request.setQuery(QueryBuilders.rangeQuery(field).lt(before));
        request.setConflicts("proceed");
        request.setRefresh(true);
        try {
            final BulkByScrollResponse response = client.deleteByQuery(request, RequestOptions.DEFAULT);
            Assert.isTrue(response.getBulkFailures().isEmpty() && response.getSearchFailures().isEmpty(),
                    "Failed to delete the old documents of index " + indexName + ": " + response);
            return response.getDeleted();
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to delete the old documents of index " + indexName + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public List<IndexInfo> listIndices(final String pattern) {
        final GetIndexRequest request = new GetIndexRequest();
        request.indices(pattern);
        request.indicesOptions(IndicesOptions.lenientExpandOpen());
        try {
            final GetIndexResponse response = client.indices().get(request, RequestOptions.DEFAULT);
            return Arrays.stream(response.indices())
                    .map(name -> new IndexInfo(name,
                            ListUtils.emptyIfNull(response.aliases().get(name)).stream()
                                    .map(AliasMetaData::alias)
                                    .collect(Collectors.toList()),
                            response.settings().get(name).getAsLong("index.creation_date", 0L)))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to list the indexes " + pattern + ": " + e.getMessage(), e);
        }
    }

    @Override
    public void refreshIndex(final String indexName) {
        try {
            client.indices().refresh(new RefreshRequest(indexName), RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to refresh index " + indexName + ": " + e.getMessage(), e);
        }
    }

    @Override
    public String getIndexNameByAlias(final String alias) {
        if (!isIndexExists(alias)) {
            return null;
        }
        try {
            GetIndexRequest request = new GetIndexRequest();
            request.indices(alias);

            GetIndexResponse getIndexResponse = client.indices().get(request, RequestOptions.DEFAULT);
            if (getIndexResponse.aliases().isEmpty()) {
                throw new ElasticsearchException("No alias is available.");
            }
            String[] indices = getIndexResponse.indices();
            if (indices.length != 1) {
                throw new ElasticsearchException("Unexpected indexes count: {}", indices.length);
            }
            return indices[0];
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to get alias name:" + e.getMessage(), e);
        }
    }

    @Override
    public List<String> getIndexNamesByAlias(final String alias) {
        if (!isIndexExists(alias)) {
            return Collections.emptyList();
        }
        final GetIndexRequest request = new GetIndexRequest();
        request.indices(alias);
        try {
            final GetIndexResponse response = client.indices().get(request, RequestOptions.DEFAULT);
            if (response.aliases().isEmpty()) {
                throw new ElasticsearchException("No alias is available.");
            }
            return Arrays.asList(response.indices());
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to get alias name:" + e.getMessage(), e);
        }
    }

    @Override
    public void moveIndexAlias(final String alias, final String indexName, final Collection<String> fromIndexes) {
        final IndicesAliasesRequest request = new IndicesAliasesRequest();
        request.addAliasAction(new AliasActions(AliasActions.Type.ADD).index(indexName).alias(alias));
        fromIndexes.stream()
                .filter(index -> !index.equals(indexName))
                .forEach(index -> request.addAliasAction(
                        new AliasActions(AliasActions.Type.REMOVE).index(index).alias(alias)));
        try {
            client.indices().updateAliases(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to move alias " + alias + ": " + e.getMessage(), e);
        }
    }

    @Override
    public SearchResponse search(final SearchRequest request) {
        try {
            return client.search(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to find results for search query:" + e.getMessage(), e);
        }
    }

    @Override
    public SearchResponse nextScrollPage(final String scrollId, final Scroll scroll) {
        final SearchScrollRequest searchScrollRequest = new SearchScrollRequest();
        searchScrollRequest.scrollId(scrollId);
        searchScrollRequest.scroll(scroll);
        try {
            return client.scroll(searchScrollRequest, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to retrieve next scroll page for [{}]: {}",
                                             scrollId, e.getMessage(), e);
        }
    }

    @Override
    public MultiSearchResponse search(final MultiSearchRequest request) {
        try {
            return client.msearch(request, RequestOptions.DEFAULT);
        } catch (IOException e) {
            throw new ElasticsearchException("Failed to find results for multi-search query:" + e.getMessage(), e);
        }
    }
}
