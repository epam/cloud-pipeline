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

package com.epam.pipeline.manager.utils;

import com.epam.pipeline.entity.search.ElasticStackVersion;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.utils.elasticsearch.ELKVersionedRestHighLevelClient;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.elasticsearch.action.bulk.BulkRequest;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.action.search.MultiSearchRequest;
import org.elasticsearch.action.search.MultiSearchResponse;
import org.elasticsearch.action.search.SearchRequest;
import org.elasticsearch.action.support.IndicesOptions;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.common.Strings;
import org.elasticsearch.common.xcontent.XContentType;
import org.elasticsearch.search.aggregations.AggregationBuilders;
import org.elasticsearch.search.aggregations.metrics.sum.Sum;
import org.elasticsearch.search.builder.SearchSourceBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GlobalSearchElasticHelperTest {

    private static final String INDEX = "security_log";
    private static final String DOCUMENT = "{\"message\":\"login\"}";
    private static final String BULK_RESPONSE = "{\"took\":1,\"errors\":false,\"items\":[{\"index\":"
            + "{\"_index\":\"security_log\",\"_id\":\"1\",\"_version\":1,\"result\":\"created\","
            + "\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0},\"_seq_no\":0,\"_primary_term\":1,"
            + "\"status\":201}}]}";
    private static final String MSEARCH_RESPONSE = "{\"took\":1,\"responses\":[{\"took\":1,\"timed_out\":false,"
            + "\"_shards\":{\"total\":1,\"successful\":1,\"skipped\":0,\"failed\":0},"
            + "\"hits\":{\"total\":3,\"max_score\":0.0,\"hits\":[]},"
            + "\"aggregations\":{\"sum#size\":{\"value\":42.0}},\"status\":200}]}";
    private static final double SIZE = 42.0;
    private static final int SOCKET_TIMEOUT = 1000;

    @RegisterExtension
    static final WireMockExtension ELASTIC = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private final PreferenceManager preferenceManager = mock(PreferenceManager.class);

    @BeforeEach
    public void setUp() {
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_HOST)).thenReturn("localhost");
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_PORT))
                .thenReturn(ELASTIC.getPort());
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_SCHEME)).thenReturn("http");
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_SOCKET_TIMEOUT))
                .thenReturn(SOCKET_TIMEOUT);
        ELASTIC.stubFor(post(urlPathEqualTo("/_bulk")).willReturn(okJson(BULK_RESPONSE)));
        ELASTIC.stubFor(post(urlPathEqualTo("/_msearch")).willReturn(okJson(MSEARCH_RESPONSE)));
    }

    @Test
    public void shouldSendBasicAuthorizationWhenAuthIsSet() throws IOException {
        bulk(new GlobalSearchElasticHelper(preferenceManager, "user:pass"), ElasticStackVersion.V7);

        ELASTIC.verify(postRequestedFor(urlPathEqualTo("/_bulk"))
                .withHeader("Authorization", equalTo("Basic dXNlcjpwYXNz")));
    }

    @Test
    public void shouldSendNoAuthorizationWhenAuthIsEmpty() throws IOException {
        bulk(new GlobalSearchElasticHelper(preferenceManager, ""), ElasticStackVersion.V6);

        ELASTIC.verify(postRequestedFor(urlPathEqualTo("/_bulk")).withHeader("Authorization", absent()));
    }

    @Test
    public void shouldSendDocumentTypeInBulkOnV6() throws IOException {
        bulk(new GlobalSearchElasticHelper(preferenceManager, null), ElasticStackVersion.V6);

        ELASTIC.verify(postRequestedFor(urlPathEqualTo("/_bulk")).withRequestBody(equalTo(
                "{\"index\":{\"_index\":\"security_log\",\"_type\":\"_doc\",\"_id\":\"1\"}}\n" + DOCUMENT + "\n")));
    }

    @Test
    public void shouldSendNoDocumentTypeInBulkOnV7() throws IOException {
        final BulkResponse response = bulk(new GlobalSearchElasticHelper(preferenceManager, null),
                ElasticStackVersion.V7);

        assertFalse(response.hasFailures());
        assertEquals("1", response.getItems()[0].getId());
        ELASTIC.verify(postRequestedFor(urlPathEqualTo("/_bulk")).withRequestBody(equalTo(
                "{\"index\":{\"_index\":\"security_log\",\"_id\":\"1\"}}\n" + DOCUMENT + "\n")));
    }

    @Test
    public void shouldSendTypesInMultiSearchOnV6() throws IOException {
        msearch(ElasticStackVersion.V6);

        ELASTIC.verify(postRequestedFor(urlPathEqualTo("/_msearch")).withRequestBody(equalTo(
                "{\"index\":[\"cp-s3-file-1\"],\"expand_wildcards\":\"open\",\"ignore_unavailable\":true,"
                        + "\"allow_no_indices\":true,\"types\":[],\"search_type\":\"query_then_fetch\"}\n"
                        + sumQuery())));
    }

    @Test
    public void shouldSendNoTypesInMultiSearchOnV7() throws IOException {
        final MultiSearchResponse response = msearch(ElasticStackVersion.V7);

        final Sum size = response.getResponses()[0].getResponse().getAggregations().get("size");
        assertEquals(SIZE, size.getValue());
        ELASTIC.verify(postRequestedFor(urlPathEqualTo("/_msearch"))
                .withQueryParam("typed_keys", equalTo("true"))
                .withQueryParam("rest_total_hits_as_int", equalTo("true"))
                .withRequestBody(equalTo("{\"index\":[\"cp-s3-file-1\"],\"expand_wildcards\":\"open\","
                        + "\"ignore_unavailable\":true,\"allow_no_indices\":true,"
                        + "\"search_type\":\"query_then_fetch\"}\n" + sumQuery())));
    }

    private BulkResponse bulk(final GlobalSearchElasticHelper helper,
                              final ElasticStackVersion version) throws IOException {
        final BulkRequest request = new BulkRequest()
                .add(new IndexRequest(INDEX, "_doc").id("1").source(DOCUMENT, XContentType.JSON));
        try (ELKVersionedRestHighLevelClient client = helper.buildClient()) {
            return client.bulk(request, RequestOptions.DEFAULT, version);
        }
    }

    private MultiSearchResponse msearch(final ElasticStackVersion version) throws IOException {
        final MultiSearchRequest request = new MultiSearchRequest().add(new SearchRequest("cp-s3-file-1")
                .indicesOptions(IndicesOptions.lenientExpandOpen())
                .source(sumSource()));
        try (ELKVersionedRestHighLevelClient client =
                     new GlobalSearchElasticHelper(preferenceManager, null).buildClient()) {
            return client.msearch(request, RequestOptions.DEFAULT, version);
        }
    }

    private static SearchSourceBuilder sumSource() {
        return new SearchSourceBuilder().size(0).aggregation(AggregationBuilders.sum("size").field("size"));
    }

    private static String sumQuery() {
        return Strings.toString(sumSource()) + "\n";
    }
}
