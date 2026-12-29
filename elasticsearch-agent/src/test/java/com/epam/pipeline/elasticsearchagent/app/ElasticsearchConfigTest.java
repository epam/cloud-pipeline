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

package com.epam.pipeline.elasticsearchagent.app;

import org.elasticsearch.client.Request;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ElasticsearchConfigTest {

    // The I/O reactor of the HTTP client checks the socket timeouts once a second
    private static final int SOCKET_TIMEOUT = 2000;
    private static final int BACKLOG = 50;
    private static final int DEFAULT_SOCKET_TIMEOUT = 120_000;

    private ServerSocket server;
    private final List<Socket> accepted = new CopyOnWriteArrayList<>();
    private Thread acceptor;

    /** A server that accepts the connections and never answers. */
    @BeforeEach
    void startSilentServer() throws IOException {
        server = new ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress());
        acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    accepted.add(server.accept());
                } catch (IOException e) {
                    return;
                }
            }
        });
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterEach
    void stopSilentServer() throws IOException {
        server.close();
        for (Socket socket : accepted) {
            socket.close();
        }
    }

    @Test
    void shouldGiveUpOnARequestAfterTheSocketTimeout() throws IOException {
        try (RestClient client = config(SOCKET_TIMEOUT).getRestClientBuilder().build()) {
            final long started = System.currentTimeMillis();
            final IOException error = assertThrows(IOException.class,
                () -> client.performRequest(new Request("GET", "/")));
            final long took = System.currentTimeMillis() - started;

            assertTrue(error instanceof SocketTimeoutException, String.valueOf(error));
            assertTrue(took >= SOCKET_TIMEOUT && took < 2 * SOCKET_TIMEOUT, "took " + took + " ms");
        }
    }

    @Test
    void shouldLeaveTheSocketTimeoutToEndARequest() {
        assertEquals(2 * DEFAULT_SOCKET_TIMEOUT, ElasticsearchConfig.maxRetryTimeout(DEFAULT_SOCKET_TIMEOUT));
        assertEquals(Integer.MAX_VALUE, ElasticsearchConfig.maxRetryTimeout(Integer.MAX_VALUE));
        // no socket timeout: no limit
        assertEquals(Integer.MAX_VALUE, ElasticsearchConfig.maxRetryTimeout(0));
        assertEquals(Integer.MAX_VALUE, ElasticsearchConfig.maxRetryTimeout(-1));
    }

    @Test
    void shouldBuildTheClientWithTheMaxRetryTimeout() throws IOException {
        for (int socketTimeout : new int[]{SOCKET_TIMEOUT, 0}) {
            try (RestClient client = config(socketTimeout).getRestClientBuilder().build()) {
                assertEquals((long) ElasticsearchConfig.maxRetryTimeout(socketTimeout),
                        ReflectionTestUtils.getField(client, "maxRetryTimeoutMillis"));
            }
        }
    }

    private ElasticsearchConfig config(final int socketTimeout) {
        final ElasticsearchConfig config = new ElasticsearchConfig();
        ReflectionTestUtils.setField(config, "elasticsearchUrl", server.getInetAddress().getHostAddress());
        ReflectionTestUtils.setField(config, "elasticsearchPort", server.getLocalPort());
        ReflectionTestUtils.setField(config, "elasticsearchScheme", "http");
        ReflectionTestUtils.setField(config, "maxConnections", 2);
        ReflectionTestUtils.setField(config, "socketTimeout", socketTimeout);
        return config;
    }
}
