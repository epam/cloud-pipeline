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

package com.epam.pipeline.elasticsearch;

import org.elasticsearch.ElasticsearchStatusException;
import org.opensearch.client.opensearch._types.OpenSearchException;

import java.util.Objects;

/**
 * Reads the HTTP status of a failed request from the exceptions that the V6 (Elasticsearch) and V7 (OpenSearch)
 * clients throw, so that a caller can tell e.g. a request that Elasticsearch rejects as invalid (400) from one
 * that it cannot take now (429, 5xx).
 */
public final class ElasticsearchErrors {

    private ElasticsearchErrors() {}

    /**
     * @return the HTTP status found in the error or in one of its causes, or {@code null} if the request got no
     *         answer, e.g. on a broken connection or a timeout
     */
    public static Integer getStatus(final Throwable requestError) {
        for (Throwable error = requestError; Objects.nonNull(error); error = error.getCause()) {
            if (error instanceof ElasticsearchStatusException) {
                return ((ElasticsearchStatusException) error).status().getStatus();
            }
            if (error instanceof org.elasticsearch.client.ResponseException) {
                return ((org.elasticsearch.client.ResponseException) error).getResponse()
                        .getStatusLine().getStatusCode();
            }
            if (error instanceof OpenSearchException) {
                return ((OpenSearchException) error).status();
            }
            if (error instanceof org.opensearch.client.transport.httpclient5.ResponseException) {
                return ((org.opensearch.client.transport.httpclient5.ResponseException) error).status();
            }
        }
        return null;
    }
}
