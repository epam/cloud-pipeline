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
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * More requests at once than the client's default pool of 10 connections per node: each one is answered only
 * after all of them have reached the server.
 */
class ElasticsearchServiceClientPoolTest {

    private static final int REQUESTS = 15;
    private static final int MAX_CONNECTIONS = 20;
    private static final long WAIT_SECONDS = 5;
    private static final String AUTH = "user:p#ss";
    private static final String AUTH_HEADER =
            "Basic " + Base64.getEncoder().encodeToString(AUTH.getBytes(StandardCharsets.UTF_8));

    private final CountDownLatch arrived = new CountDownLatch(REQUESTS);
    private final Set<String> authHeaders = ConcurrentHashMap.newKeySet();
    private ExecutorService serverThreads;
    private ExecutorService clientThreads;
    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        serverThreads = Executors.newCachedThreadPool();
        clientThreads = Executors.newFixedThreadPool(REQUESTS);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            authHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            arrived.countDown();
            final boolean together = await();
            exchange.sendResponseHeaders(together ? HttpURLConnection.HTTP_OK : HttpURLConnection.HTTP_INTERNAL_ERROR,
                    -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        serverThreads.shutdownNow();
        clientThreads.shutdownNow();
    }

    @ParameterizedTest
    @EnumSource(ElasticStackVersion.class)
    void shouldSendMoreRequestsAtOnceThanTheDefaultPool(final ElasticStackVersion version) throws Exception {
        final ElasticsearchServiceClient client = version == ElasticStackVersion.V6
                ? new ElasticsearchServiceClientV6("localhost", port(), "http", null, AUTH, MAX_CONNECTIONS)
                : new ElasticsearchServiceClientV7("localhost", port(), "http", null, AUTH, MAX_CONNECTIONS);

        final List<Future<Boolean>> exists = IntStream.range(0, REQUESTS)
                .mapToObj(i -> clientThreads.submit(() -> client.isIndexExists("index-" + i)))
                .toList();

        for (final Future<Boolean> result : exists) {
            assertTrue(result.get(WAIT_SECONDS * 2, TimeUnit.SECONDS));
        }
        assertEquals(Set.of(AUTH_HEADER), authHeaders);
    }

    private boolean await() {
        try {
            return arrived.await(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private int port() {
        return server.getAddress().getPort();
    }
}
