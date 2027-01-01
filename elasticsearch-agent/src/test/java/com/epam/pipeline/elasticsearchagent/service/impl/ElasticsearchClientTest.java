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

import com.epam.pipeline.elasticsearchagent.AbstractSpringApplicationTest;
import com.epam.pipeline.elasticsearchagent.model.status.IndexInfo;
import com.epam.pipeline.elasticsearchagent.utils.FileIndexSettings;
import com.epam.pipeline.elasticsearchagent.utils.IndexRefresh;
import com.epam.pipeline.elasticsearchagent.utils.IndexSource;
import com.epam.pipeline.entity.utils.DateUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpHost;
import org.elasticsearch.ResourceAlreadyExistsException;
import org.elasticsearch.action.admin.indices.create.CreateIndexResponse;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.client.Client;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.elasticsearch.client.RestHighLevelClient;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.common.xcontent.XContentFactory;
import org.elasticsearch.common.xcontent.XContentType;
import org.elasticsearch.index.IndexNotFoundException;
import org.elasticsearch.node.InternalSettingsPreparer;
import org.elasticsearch.node.Node;
import org.elasticsearch.plugins.Plugin;
import org.elasticsearch.index.reindex.ReindexPlugin;
import org.elasticsearch.transport.Netty4Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@SuppressWarnings("unused")
@Slf4j
public class ElasticsearchClientTest extends AbstractSpringApplicationTest {

    private static final DateTimeFormatter DATE_FORMATTER =DateTimeFormatter.ofPattern("yyyy.MM.dd");
    private static final String PIPELINE_TOKEN = "s3-";
    private static final int SIZE_NAMBER = 115;
    private static final int ONE_AND_A_HALF_SEC = 1500;
    private static final int STATUS_RESPONSE = 201;
    private static final int SMALL_PAUSE = 500;
    private static final String BUCKET = "bucket";
    private static final int ELASTICSEARCH_DEFAULT_PORT = 9200;
    private static final long OLD_TIME = 1_000L;
    private static final long PASS_STARTED = 2_000L;
    private static final long NEW_TIME = 3_000L;

    private static Node node = null;

    private Client client;
    private RestHighLevelClient highLevelClient;
    private static CreateIndexResponse createIndexResponse;
    private static String indexName;

    @BeforeAll
    public static void setUpClass() throws Exception {
        Settings settings = Settings.builder()
                .put("path.home", "target/elasticsearch")
                .put("transport.type", "netty4")
                .put("http.enabled", true)
                .build();

        node = new PluginConfigurableNode(settings, Arrays.asList(Netty4Plugin.class, ReindexPlugin.class)).start();
        Client client = node.client();

        indexName = PIPELINE_TOKEN + DATE_FORMATTER.format(DateUtils.nowUTC());

        tryDelete(indexName, client);

        URL fileUrl = Thread.currentThread().getContextClassLoader()
                .getResource("templates/s3.json");
        String mappingsJson = Files.readAllLines(Paths.get(fileUrl.toURI())).stream().collect(Collectors.joining());
        while (true) {
            try {
                createIndexResponse = client.admin().indices().prepareCreate(indexName)
                        .addMapping(BUCKET, mappingsJson, XContentType.JSON).get();
                System.out.println(createIndexResponse.index());
                break;
            } catch (ResourceAlreadyExistsException e) {
                tryDelete(indexName, client);
                Thread.sleep(SMALL_PAUSE);
            }
        }

        Thread.sleep(ONE_AND_A_HALF_SEC); // Wait till all stuff is indexed
    }

    private static void tryDelete(String indexName, Client client) {
        try {
            client.admin().indices().prepareDelete(indexName).get();
        } catch (IndexNotFoundException e) {
            log.debug(e.getMessage());
        }

    }

    @BeforeEach
    public void setUp() throws Exception {
        client = node.client();
        RestClientBuilder lowLevelClient = RestClient.builder(
                new HttpHost("localhost", ELASTICSEARCH_DEFAULT_PORT, "http"));
        highLevelClient = new RestHighLevelClient(lowLevelClient);
    }

    @AfterAll
    public static void tearDownClass() throws Exception {
        node.close();
    }

    @Test
    public void testLoadDocument() throws IOException {
        IndexResponse indexResponse = client.prepareIndex(indexName, BUCKET, null)
                .setSource(XContentFactory.jsonBuilder()
                        .startObject()
                        .field("lastModified", "2018-10-22 18:20:20")
                        .field("size", SIZE_NAMBER)
                        .field("path", "s3://path/to/file")
                        .field("tags")
                        .startObject()
                        .field("key", "keyValue")
                        .field("value", "valueValue")
                        .endObject()
                        .endObject())
                .get();
        assertEquals(STATUS_RESPONSE, indexResponse.status().getStatus());

    }

    @Test
    public void shouldDisableAndRestoreRefreshOfIndex() {
        final ElasticsearchServiceClientImpl serviceClient = new ElasticsearchServiceClientImpl(highLevelClient);
        final String newIndex = "refresh-" + indexName;
        serviceClient.createIndex(newIndex, "{}");

        serviceClient.updateRefreshInterval(newIndex, "-1");
        assertEquals("-1", refreshInterval(newIndex));
        // an in-place pass finds a refresh a dead pass left disabled by this value
        assertEquals(IndexRefresh.DISABLED,
                serviceClient.getIndexSettings(newIndex).get(FileIndexSettings.INDEX_REFRESH_INTERVAL));

        serviceClient.updateRefreshInterval(newIndex, null);
        serviceClient.refreshIndex(newIndex);
        assertNull(refreshInterval(newIndex));
        serviceClient.deleteIndex(newIndex);
    }

    @Test
    public void shouldCreateAnIndexWithTheFileIndexSettingsAndUpdateThemOpen() {
        final ElasticsearchServiceClientImpl serviceClient = new ElasticsearchServiceClientImpl(highLevelClient);
        final String newIndex = "io-" + indexName;
        final Map<String, Object> settings = new HashMap<>(
                FileIndexSettings.of("30s", "async", "30s").forNewIndex());
        serviceClient.createIndex(newIndex, IndexSource.withIndexSettings("{}", settings));

        final Map<String, String> created = serviceClient.getIndexSettings(newIndex);
        assertEquals("30s", created.get("index.refresh_interval"));
        assertEquals("async", created.get("index.translog.durability").toLowerCase(Locale.ROOT));
        assertEquals("30s", created.get("index.translog.sync_interval"));

        serviceClient.updateIndexSettings(newIndex, FileIndexSettings.of("5s", "request", "").forOpenIndex());
        final Map<String, String> updated = serviceClient.getIndexSettings(newIndex);
        assertEquals("5s", updated.get("index.refresh_interval"));
        assertEquals("request", updated.get("index.translog.durability").toLowerCase(Locale.ROOT));
        serviceClient.deleteIndex(newIndex);
    }

    @Test
    public void shouldDeleteTheDocumentsIndexedBeforeAPass() {
        final ElasticsearchServiceClientImpl serviceClient = new ElasticsearchServiceClientImpl(highLevelClient);
        final String newIndex = "sweep-" + indexName;
        serviceClient.createIndex(newIndex, "{\"mappings\": {\"_doc\": {\"properties\": "
                + "{\"indexed_at\": {\"type\": \"date\", \"format\": \"epoch_millis\"}}}}}");
        client.prepareIndex(newIndex, "_doc", "old").setSource("indexed_at", OLD_TIME).get();
        client.prepareIndex(newIndex, "_doc", "new").setSource("indexed_at", NEW_TIME).get();
        serviceClient.refreshIndex(newIndex);

        assertEquals(1L, serviceClient.deleteDocumentsBefore(newIndex, "indexed_at", PASS_STARTED));

        assertFalse(client.prepareGet(newIndex, "_doc", "old").get().isExists());
        assertTrue(client.prepareGet(newIndex, "_doc", "new").get().isExists());
        serviceClient.deleteIndex(newIndex);
    }

    @Test
    public void shouldListTheIndexesWithTheirAliasesAndCreationDates() {
        final ElasticsearchServiceClientImpl serviceClient = new ElasticsearchServiceClientImpl(highLevelClient);
        final String aliased = "abcde-cp-list-file-1";
        final String unaliased = "fghij-cp-list-file-1";
        serviceClient.createIndex(aliased, "{}");
        serviceClient.createIndex(unaliased, "{}");
        serviceClient.createIndexAlias(aliased, "cp-list-file-1");

        final Map<String, IndexInfo> indexes = serviceClient.listIndices("*cp-list-file-*").stream()
                .collect(Collectors.toMap(IndexInfo::getName, Function.identity()));

        assertEquals(2, indexes.size());
        assertEquals(Collections.singletonList("cp-list-file-1"), indexes.get(aliased).getAliases());
        assertTrue(indexes.get(unaliased).getAliases().isEmpty());
        assertTrue(indexes.get(unaliased).getCreated() > 0);
        assertTrue(serviceClient.listIndices("*cp-missing-file-*").isEmpty());
        serviceClient.deleteIndex(aliased);
        serviceClient.deleteIndex(unaliased);
    }

    @Test
    public void shouldMoveAnAliasFromSeveralIndexesInOneRequest() {
        final ElasticsearchServiceClientImpl serviceClient = new ElasticsearchServiceClientImpl(highLevelClient);
        final String alias = "cp-move-file-1";
        final List<String> former = Arrays.asList("abcde-" + alias, "fghij-" + alias);
        final String next = "klmno-" + alias;
        former.forEach(index -> {
            serviceClient.createIndex(index, "{}");
            serviceClient.createIndexAlias(index, alias);
        });
        serviceClient.createIndex(next, "{}");
        assertEquals(new HashSet<>(former), new HashSet<>(serviceClient.getIndexNamesByAlias(alias)));

        serviceClient.moveIndexAlias(alias, next, former);

        assertEquals(Collections.singletonList(next), serviceClient.getIndexNamesByAlias(alias));
        assertEquals(next, serviceClient.getIndexNameByAlias(alias));
        assertTrue(serviceClient.getIndexNamesByAlias("cp-move-file-2").isEmpty());
        former.forEach(serviceClient::deleteIndex);
        serviceClient.deleteIndex(next);
    }

    private String refreshInterval(final String index) {
        return client.admin().indices().prepareGetSettings(index).get()
                .getSetting(index, "index.refresh_interval");
    }

    private static final class PluginConfigurableNode extends Node {
        private PluginConfigurableNode(Settings settings, Collection<Class<? extends Plugin>> classpathPlugins) {
            super(InternalSettingsPreparer.prepareEnvironment(settings, null), classpathPlugins, false);
        }

        @Override
        protected void registerDerivedNodeNameWithLogger(String nodeName) {
            //no op
        }
    }
}
