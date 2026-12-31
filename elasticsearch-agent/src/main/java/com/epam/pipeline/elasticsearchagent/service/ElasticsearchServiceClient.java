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
package com.epam.pipeline.elasticsearchagent.service;

import com.epam.pipeline.elasticsearchagent.model.status.IndexInfo;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.search.MultiSearchRequest;
import org.elasticsearch.action.search.MultiSearchResponse;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.search.SearchResponse;
import org.elasticsearch.search.Scroll;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface ElasticsearchServiceClient {

    void createIndex(String indexName, String source);
    BulkResponse sendRequests(String indexName, List<? extends DocWriteRequest> docWriteRequests);
    void deleteIndex(String indexName);
    boolean isIndexExists(String indexName);

    /**
     * @return the documents of an index, as its last refresh shows them
     */
    long countDocuments(String indexName);
    void createIndexAlias(String indexName, String indexAlias);

    /**
     * Sets {@code index.refresh_interval} of an index, e.g. {@code -1} to disable the refresh while it is built;
     * {@code null} restores the default.
     */
    void updateRefreshInterval(String indexName, String refreshInterval);

    /**
     * @return the settings set on an index, by their full keys, e.g. {@code index.refresh_interval}: the ones left
     * to the defaults of Elasticsearch are not there
     */
    Map<String, String> getIndexSettings(String indexName);

    /**
     * Sets dynamic settings of an open index, by their full keys.
     */
    void updateIndexSettings(String indexName, Map<String, String> settings);
    void refreshIndex(String indexName);

    /**
     * Deletes the documents of an index whose {@code field} (epoch milliseconds) is before {@code before}.
     *
     * @return the count of the deleted documents
     */
    long deleteDocumentsBefore(String indexName, String field, long before);

    /**
     * @return the indexes matching the pattern, with their aliases and when they were created
     */
    List<IndexInfo> listIndices(String pattern);
    String getIndexNameByAlias(String alias);

    /**
     * @return the indexes the alias points to, empty if there is no such alias
     */
    List<String> getIndexNamesByAlias(String alias);

    /**
     * Points the alias to the index and away from the other indexes, in one atomic request.
     */
    void moveIndexAlias(String alias, String indexName, Collection<String> fromIndexes);
    SearchResponse search(SearchRequest request);
    SearchResponse nextScrollPage(String scrollId, Scroll scroll);
    MultiSearchResponse search(MultiSearchRequest request);
}
