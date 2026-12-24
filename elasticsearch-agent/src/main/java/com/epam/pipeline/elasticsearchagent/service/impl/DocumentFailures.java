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
package com.epam.pipeline.elasticsearchagent.service.impl;

import com.epam.pipeline.elasticsearch.ElasticsearchErrors;
import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Objects;

/**
 * Tells a failure that the document itself causes, which fails again at each attempt, from a failure of
 * Elasticsearch, which may pass.
 * <p>
 * Caused by the document: a 400 (e.g. a mapping error), a 413, and a connection that Elasticsearch breaks while
 * the request is sent ("Broken pipe", "Connection reset", "Connection closed", e.g. on a request over
 * {@code http.max_content_length}).
 * Anything else - 403 of a cluster block, 429, 5xx, timeouts, a refused connection - is a failure of
 * Elasticsearch. Both the Elasticsearch (V6) and the OpenSearch (V7) clients are covered: the status of an error
 * is read by {@link ElasticsearchErrors}.
 */
public final class DocumentFailures {

    private static final int BAD_REQUEST = 400;
    private static final int REQUEST_ENTITY_TOO_LARGE = 413;

    private DocumentFailures() {}

    public static boolean isCausedByDocument(final BulkItemResponse item) {
        return item.isFailed() && isCausedByDocument(item.getFailureStatus());
    }

    public static boolean isCausedByDocument(final Throwable requestError) {
        final Integer status = ElasticsearchErrors.getStatus(requestError);
        if (Objects.nonNull(status)) {
            return isCausedByDocument(status);
        }
        boolean brokenConnection = false;
        for (Throwable error = requestError; Objects.nonNull(error); error = error.getCause()) {
            if (error instanceof SocketTimeoutException || error instanceof ConnectException) {
                return false;
            }
            brokenConnection |= error instanceof IOException && isBrokenConnection(error.getMessage());
        }
        return brokenConnection;
    }

    private static boolean isBrokenConnection(final String message) {
        final String text = StringUtils.lowerCase(message);
        // "Connection closed": the OpenSearch (V7) client reports a connection that the server closes this way
        return StringUtils.contains(text, "broken pipe") || StringUtils.contains(text, "connection reset")
                || StringUtils.contains(text, "connection closed");
    }

    private static boolean isCausedByDocument(final Integer status) {
        return Objects.nonNull(status) && (status == BAD_REQUEST || status == REQUEST_ENTITY_TOO_LARGE);
    }
}
