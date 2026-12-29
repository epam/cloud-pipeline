/*
 * Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.app;

import com.epam.pipeline.dao.monitoring.metricrequester.HeapsterElasticRestHighLevelClient;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpHost;
import org.apache.http.message.BasicHeader;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.elasticsearch.client.RestHighLevelClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Configuration
@ConditionalOnProperty("monitoring.elasticsearch.url")
public class ElasticsearchConfig {

    @Value("${monitoring.elasticsearch.url:#{null}}")
    private String elasticsearchUrl;
    @Value("${monitoring.elasticsearch.port:9200}")
    private int elasticsearchPort;
    @Value("${monitoring.elasticsearch.scheme:http}")
    private String elasticsearchScheme;
    /** Basic auth credentials as {@code user:password}, no authentication if empty. */
    @Value("${monitoring.elasticsearch.auth:}")
    private String elasticsearchAuth;

    @Bean
    public RestHighLevelClient elasticsearchClient(final RestClientBuilder lowLevelClientBuilder) {
        return new RestHighLevelClient(lowLevelClientBuilder);
    }

    @Bean
    public HeapsterElasticRestHighLevelClient heapsterElasticRestHighLevelClient(
            final RestClientBuilder lowLevelClientBuilder) {
        return new HeapsterElasticRestHighLevelClient(lowLevelClientBuilder);
    }

    @Bean
    public RestClient lowLevelClient(final RestClientBuilder lowLevelClientBuilder) {
        return lowLevelClientBuilder.build();
    }

    @Bean
    public RestClientBuilder lowLevelClientBuilder() {
        final RestClientBuilder builder = RestClient.builder(
                new HttpHost(elasticsearchUrl, elasticsearchPort, elasticsearchScheme));
        if (StringUtils.isNotBlank(elasticsearchAuth)) {
            final String credentials = Base64.getEncoder()
                    .encodeToString(elasticsearchAuth.getBytes(StandardCharsets.UTF_8));
            builder.setDefaultHeaders(new Header[]{
                new BasicHeader(HttpHeaders.AUTHORIZATION, "Basic " + credentials)
            });
        }
        return builder;
    }
}
