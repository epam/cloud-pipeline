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
package com.epam.pipeline.elasticsearchagent.app;

import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.elasticsearch.client.RestHighLevelClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ElasticsearchConfig {

    @Value("${elasticsearch.client.url:#{null}}")
    private String elasticsearchUrl;
    @Value("${elasticsearch.client.port:9200}")
    private int elasticsearchPort;
    @Value("${elasticsearch.client.scheme:http}")
    private String elasticsearchScheme;
    /** The connections to Elasticsearch: the storages are indexed at once, each with its bulk requests. */
    @Value("${elasticsearch.client.max.connections:50}")
    private int maxConnections;
    /**
     * How long a request waits for data from Elasticsearch, in milliseconds; 0 is no limit. The client's own default
     * is 30 seconds, which a bulk of a storage can take while Elasticsearch is slow to write.
     */
    @Value("${elasticsearch.client.socket.timeout:120000}")
    private int socketTimeout;

    @Bean
    public RestHighLevelClient elasticsearchClient() {
        return new RestHighLevelClient(getRestClientBuilder());
    }

    @Bean
    public RestClient lowLevelClient() {
        return getRestClientBuilder().build();
    }

    @SuppressWarnings("deprecation")
    RestClientBuilder getRestClientBuilder() {
        return RestClient.builder(new HttpHost(elasticsearchUrl, elasticsearchPort, elasticsearchScheme))
                .setHttpClientConfigCallback(builder -> builder
                        .setMaxConnTotal(maxConnections)
                        .setMaxConnPerRoute(maxConnections))
                .setRequestConfigCallback(config -> config.setSocketTimeout(socketTimeout))
                // The client of Elasticsearch 6 also gives up on a request after its max retry timeout, 90 seconds by
                // default: above the socket timeout, it leaves the socket timeout to end a request that hangs
                .setMaxRetryTimeoutMillis(maxRetryTimeout(socketTimeout));
    }

    /** 0 or less is no socket timeout: the client then has to wait without a limit too. */
    static int maxRetryTimeout(final int socketTimeout) {
        return socketTimeout <= 0 || socketTimeout > Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE : socketTimeout * 2;
    }
}

