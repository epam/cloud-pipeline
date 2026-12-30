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

package com.epam.pipeline.monitor.service.elasticsearch;

import com.epam.pipeline.entity.reporter.NodeReporterGpuUsages;
import com.epam.pipeline.monitor.config.ElasticsearchConfiguration;
import com.epam.pipeline.monitor.model.node.GpuUsageStats;
import com.epam.pipeline.monitor.model.node.GpuUsageSummary;
import com.epam.pipeline.monitor.model.node.GpuUsages;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks what is sent to Elasticsearch 5 and to OpenSearch 3 with the settings of the application.properties.
 * The answers are the ones these servers gave.
 */
@ExtendWith(OutputCaptureExtension.class)
class MonitoringSearchServersTest {

    private static final String SECRET = "metrics:Pa55-word";
    private static final String OPENSEARCH = "--CP_HEAPSTER_ELK_TYPE=opensearch";
    private static final String AUTH = "--CP_HEAPSTER_ELK_AUTH_SECRET=" + SECRET;
    private static final String CREATED_BY_ELASTICSEARCH = "{\"took\":13,\"errors\":false,\"items\":[{\"index\":"
            + "{\"_index\":\"cp-gpu-monitor-2026.12.29\",\"_type\":\"gpu\",\"_id\":\"1\",\"_version\":1,"
            + "\"result\":\"created\",\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0},\"created\":true,"
            + "\"status\":201}}]}";
    private static final String CREATED_BY_OPENSEARCH = "{\"took\":13,\"errors\":false,\"items\":[{\"index\":"
            + "{\"_index\":\"cp-gpu-monitor-2026.12.29\",\"_id\":\"1\",\"_version\":1,\"result\":\"created\","
            + "\"_shards\":{\"total\":1,\"successful\":1,\"failed\":0},\"_seq_no\":0,\"_primary_term\":1,"
            + "\"status\":201}}]}";
    private static final String REJECTED = "{\"took\":1,\"errors\":true,\"items\":[{\"index\":"
            + "{\"_index\":\"cp-gpu-monitor-2026.12.29\",\"_id\":\"rejected-id\",\"status\":400,\"error\":"
            + "{\"type\":\"mapper_parsing_exception\",\"reason\":\"failed to parse\"}}}]}";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long RUN_ID = 42L;
    private static final int VALUE = 10;

    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<String> bodies = Collections.synchronizedList(new ArrayList<>());
    private final List<String> contentTypes = Collections.synchronizedList(new ArrayList<>());
    private final List<String> credentials = Collections.synchronizedList(new ArrayList<>());
    private int headStatus = HttpStatus.SC_NOT_FOUND;
    private int bulkStatus = HttpStatus.SC_OK;
    private String bulkResponse = CREATED_BY_ELASTICSEARCH;
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::answer);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void shouldSendDocumentTypesToElasticsearchByDefault() throws IOException {
        saveUsages();

        assertRequests();
        assertThat(bodies.get(1)).isEqualTo(readMapping("cp_monitor_gpu_index.json"));
        assertThat(bulkActions()).extracting(action -> action.path("_type").asText())
                .containsExactly("gpu", "gpu_aggs", "gpu_aggs");
        assertThat(credentials).containsOnly("null");
    }

    @Test
    void shouldSendNoDocumentTypesToOpenSearch(final CapturedOutput output) throws IOException {
        bulkResponse = CREATED_BY_OPENSEARCH;

        saveUsages(OPENSEARCH, AUTH, "--CP_HEAPSTER_ELK_MAX_REPLICAS=2");

        assertRequests();
        final JsonNode index = MAPPER.readTree(bodies.get(1));
        assertThat(index.at("/settings/index/number_of_shards").asInt()).isEqualTo(1);
        assertThat(index.at("/settings/index/auto_expand_replicas").asText()).isEqualTo("0-2");
        assertThat(index.path("mappings").fieldNames()).toIterable().containsExactly("properties");
        assertThat(bulkActions()).noneMatch(action -> action.has("_type"));
        assertThat(bulkActions()).allMatch(action -> action.has("_id"));
        assertThat(credentials).containsOnly("Basic " + encoded());
        assertThat(output.getAll()).doesNotContain("Error for doc", "Partial error");
    }

    @Test
    void shouldAllowOneReplicaInOpenSearchByDefault() throws IOException {
        saveUsages(OPENSEARCH);

        assertThat(MAPPER.readTree(bodies.get(1)).at("/settings/index/auto_expand_replicas").asText())
                .isEqualTo("0-1");
    }

    @Test
    void shouldMapTheSameFieldsInBothServers() throws IOException {
        final Map<String, String> typed = new HashMap<>();
        MAPPER.readTree(readMapping("cp_monitor_gpu_index.json")).path("mappings")
                .forEach(type -> collectFields("", type, typed));
        final Map<String, String> flat = new HashMap<>();
        collectFields("", MAPPER.readTree(readMapping("cp_monitor_gpu_opensearch_index.json")).path("mappings"), flat);

        assertThat(flat).isEqualTo(typed);
    }

    @Test
    void shouldNotCreateAnExistingIndex() {
        headStatus = HttpStatus.SC_OK;

        saveUsages();

        assertThat(requests).hasSize(2).noneMatch(request -> request.startsWith("PUT"));
    }

    @Test
    void shouldLogRejectedDocuments(final CapturedOutput output) {
        bulkResponse = REJECTED;

        saveUsages(OPENSEARCH, AUTH);

        assertThat(output.getAll()).contains("Error for doc rejected-id index cp-gpu-monitor-2026.12.29",
                "failed to parse");
        assertSecretIsNotIn(output.getAll());
    }

    @Test
    void shouldLogRejectedBulkWithoutTheSecret(final CapturedOutput output) {
        bulkStatus = HttpStatus.SC_UNAUTHORIZED;
        bulkResponse = "Unauthorized";

        saveUsages(OPENSEARCH, AUTH);

        assertThat(output.getAll()).contains("Partial error during index sync", "401 Unauthorized");
        assertSecretIsNotIn(output.getAll());
    }

    @Test
    void shouldNotStartWithUnknownServerType() {
        assertThatThrownBy(() -> saveUsages("--CP_HEAPSTER_ELK_TYPE=solr")).hasStackTraceContaining("solr");
    }

    private void saveUsages(final String... arguments) {
        final GpuUsageSummary summary = GpuUsageSummary.builder()
                .gpuUtilization(VALUE).memoryUtilization(VALUE).memoryUsage(VALUE).build();
        final GpuUsageStats stats = GpuUsageStats.builder().deviceName("Tesla T4").activeGpusUtilization(VALUE)
                .average(summary).min(summary).max(summary).build();
        final NodeReporterGpuUsages usage = NodeReporterGpuUsages.builder().name("Tesla T4").index("0")
                .utilizationGpu(VALUE).memoryUtilization(VALUE).memoryUsed(VALUE).runId(RUN_ID).build();
        final GpuUsages usages = GpuUsages.builder().nodename("node").timestamp(LocalDateTime.now())
                .usages(Collections.singletonList(usage)).stats(stats)
                .statsByRun(Collections.singletonMap(RUN_ID, stats)).build();
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(ElasticsearchConfiguration.class,
                ElasticsearchService.class, MonitoringElasticsearchService.class)
                .web(WebApplicationType.NONE)
                .run(ArrayUtils.addAll(arguments,
                        "--CP_HEAPSTER_ELK_INTERNAL_HOST=" + server.getAddress().getHostString(),
                        "--CP_HEAPSTER_ELK_INTERNAL_PORT=" + server.getAddress().getPort()))) {
            context.getBean(MonitoringElasticsearchService.class).saveGpuUsages(Collections.singletonList(usages));
        }
    }

    private void answer(final HttpExchange exchange) throws IOException {
        try (InputStream body = exchange.getRequestBody()) {
            bodies.add(new String(body.readAllBytes(), StandardCharsets.UTF_8));
        }
        requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
        contentTypes.add(exchange.getRequestHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        credentials.add(String.valueOf(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION)));
        exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, "application/json; charset=UTF-8");
        switch (exchange.getRequestMethod()) {
            case "HEAD":
                exchange.sendResponseHeaders(headStatus, -1);
                break;
            case "PUT":
                respond(exchange, HttpStatus.SC_OK, "{\"acknowledged\":true}");
                break;
            default:
                respond(exchange, bulkStatus, bulkResponse);
        }
        exchange.close();
    }

    private void respond(final HttpExchange exchange, final int status, final String body) throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private void assertRequests() {
        assertThat(requests).hasSize(3);
        assertThat(requests.get(0)).matches("HEAD /cp-gpu-monitor-\\d{4}\\.\\d{2}\\.\\d{2}");
        assertThat(requests.get(1)).isEqualTo(requests.get(0).replace("HEAD", "PUT"));
        assertThat(requests.get(2)).isEqualTo("POST /_bulk");
        assertThat(contentTypes.get(2)).isEqualTo("application/x-ndjson");
    }

    private List<JsonNode> bulkActions() {
        final String[] lines = bodies.get(2).split("\n");
        return Arrays.stream(lines).map(this::parse).filter(line -> line.has("index"))
                .map(line -> line.path("index")).collect(Collectors.toList());
    }

    private JsonNode parse(final String json) {
        try {
            return MAPPER.readTree(json);
        } catch (IOException e) {
            throw new IllegalArgumentException(json, e);
        }
    }

    private void collectFields(final String path, final JsonNode mapping, final Map<String, String> fields) {
        mapping.path("properties").fields().forEachRemaining(field -> {
            final String name = path + field.getKey();
            if (field.getValue().has("properties")) {
                collectFields(name + ".", field.getValue(), fields);
            } else {
                fields.put(name, field.getValue().toString());
            }
        });
    }

    private String readMapping(final String name) throws IOException {
        try (InputStream mapping = getClass().getResourceAsStream("/templates/" + name)) {
            return new String(mapping.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private void assertSecretIsNotIn(final String output) {
        assertThat(output).doesNotContain("Pa55-word", encoded());
    }

    private String encoded() {
        return Base64.getEncoder().encodeToString(SECRET.getBytes(StandardCharsets.UTF_8));
    }
}
