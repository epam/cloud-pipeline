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

package com.epam.pipeline.dao.monitoring;

import com.epam.pipeline.app.ElasticsearchConfig;
import com.epam.pipeline.dao.monitoring.metricrequester.AbstractMetricRequester;
import com.epam.pipeline.dao.monitoring.metricrequester.GPUAggregationRequester;
import com.epam.pipeline.dao.monitoring.metricrequester.HeapsterElasticRestHighLevelClient;
import com.epam.pipeline.entity.cluster.monitoring.ELKUsageMetric;
import com.epam.pipeline.entity.cluster.monitoring.MonitoringStats;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import org.apache.http.HttpHeaders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Reads the responses saved from Elasticsearch 5.6.6 and OpenSearch 3.9.0, which held the same documents.
 */
@SuppressWarnings("PMD.TooManyStaticImports")
public class MonitoringSearchServersTest {

    private static final String ELASTICSEARCH = "elasticsearch-5";
    private static final String OPENSEARCH = "opensearch-3";
    private static final String HTTP = "http";
    private static final String HEAPSTER_SEARCH = "/heapster-2026.12.29/_search";
    private static final String GPU_SEARCH = "/cp-gpu-monitor-2026.12.29/_search";
    private static final String NODE = "ip-10-0-0-10.ec2.internal";
    private static final String WORKER = "cp-mc-137-worker";
    private static final String POD = "mc-load";
    private static final LocalDateTime FROM = LocalDateTime.of(2026, 12, 29, 9, 55);
    private static final LocalDateTime TO = LocalDateTime.of(2026, 12, 29, 10, 15);
    private static final Duration INTERVAL = Duration.ofMinutes(2);
    private static final double DELTA = 0.0001;
    private static final double NODE_CPU = 485.275;
    private static final double WORKER_CPU = 295.0;
    private static final long DISK_CAPACITY = 32132542464L;
    private static final long DISK_USAGE = 31457280L;
    private static final double GPU_UTILIZATION = 6.5;
    private static final int HTTPS_PORT = 443;

    @RegisterExtension
    static WireMockExtension server = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @ParameterizedTest
    @ValueSource(strings = {ELASTICSEARCH, OPENSEARCH})
    void shouldLoadNodeMetrics(final String type) {
        respondWith(type, "node-cpu.json");
        final HeapsterElasticRestHighLevelClient client = client("");

        final Map<String, Double> metrics = new MonitoringESDao(client, client.getLowLevelClient())
                .loadMetrics(ELKUsageMetric.CPU, Arrays.asList(NODE, WORKER), FROM, TO);

        assertEquals(2, metrics.size());
        assertEquals(NODE_CPU, metrics.get(NODE), DELTA);
        assertEquals(WORKER_CPU, metrics.get(WORKER), DELTA);
        server.verify(searchWithoutType(HEAPSTER_SEARCH));
    }

    @ParameterizedTest
    @ValueSource(strings = {ELASTICSEARCH, OPENSEARCH})
    void shouldLoadPodFileSystemStats(final String type) {
        respondWith(type, "pod-filesystem.json");

        final List<MonitoringStats> stats = AbstractMetricRequester.getStatsRequester(ELKUsageMetric.POD_FS, client(""))
                .requestStats(NODE, FROM, TO, INTERVAL, POD);

        assertEquals(2, stats.size());
        assertEquals("2026-12-29T10:00:00Z", stats.get(0).getStartTime());
        final MonitoringStats.DisksUsage.DiskStats disk = stats.get(0).getDisksUsage().getStatsByDevices()
                .get("/dev/nvme0n1p1");
        assertEquals(DISK_CAPACITY, disk.getCapacity());
        assertEquals(DISK_USAGE, disk.getUsableSpace());
        server.verify(searchWithoutType(HEAPSTER_SEARCH));
    }

    @ParameterizedTest
    @ValueSource(strings = {ELASTICSEARCH, OPENSEARCH})
    void shouldLoadGpuStats(final String type) {
        respondWith(type, "gpu-chart.json");

        final List<MonitoringStats> stats = new GPUAggregationRequester(client(""))
                .requestStats("gpu-node", FROM, TO, INTERVAL, null);

        assertEquals(5, stats.size());
        assertEquals("Tesla T4", stats.get(0).getGpuDeviceName());
        assertEquals(GPU_UTILIZATION, stats.get(0).getGpuUsage().getGpuUtilization().getAverage(), DELTA);
        server.verify(searchWithoutType(GPU_SEARCH));
    }

    @Test
    void shouldSendBasicAuth() {
        respondWith(OPENSEARCH, "node-cpu.json");

        loadCpu("user:pass");

        server.verify(postRequestedFor(anyUrl())
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Basic dXNlcjpwYXNz")));
    }

    @Test
    void shouldNotSendAuthIfItIsNotConfigured() {
        respondWith(ELASTICSEARCH, "node-cpu.json");

        loadCpu("");

        server.verify(postRequestedFor(anyUrl()).withoutHeader(HttpHeaders.AUTHORIZATION));
    }

    @Test
    void shouldUseConfiguredScheme() {
        assertEquals("https://localhost:" + HTTPS_PORT, config("https", HTTPS_PORT, "").lowLevelClientBuilder().build()
                .getNodes().get(0).getHost().toURI());
    }

    private static void respondWith(final String type, final String file) {
        server.stubFor(post(anyUrl()).willReturn(aResponse()
                .withHeader(HttpHeaders.CONTENT_TYPE, "application/json")
                .withBodyFile("monitoring/" + type + "/" + file)));
    }

    private static RequestPatternBuilder searchWithoutType(final String path) {
        return postRequestedFor(urlPathEqualTo(path)).withRequestBody(notContaining("_type\""));
    }

    private static void loadCpu(final String auth) {
        final HeapsterElasticRestHighLevelClient client = client(auth);
        new MonitoringESDao(client, client.getLowLevelClient())
                .loadMetrics(ELKUsageMetric.CPU, Arrays.asList(NODE, WORKER), FROM, TO);
    }

    private static HeapsterElasticRestHighLevelClient client(final String auth) {
        final ElasticsearchConfig config = config(HTTP, server.getPort(), auth);
        return config.heapsterElasticRestHighLevelClient(config.lowLevelClientBuilder());
    }

    private static ElasticsearchConfig config(final String scheme, final int port, final String auth) {
        final ElasticsearchConfig config = new ElasticsearchConfig();
        ReflectionTestUtils.setField(config, "elasticsearchUrl", "localhost");
        ReflectionTestUtils.setField(config, "elasticsearchPort", port);
        ReflectionTestUtils.setField(config, "elasticsearchScheme", scheme);
        ReflectionTestUtils.setField(config, "elasticsearchAuth", auth);
        return config;
    }
}
