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
package org.opensearch.client.transport.httpclient5;

import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.HttpVersion;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.apache.hc.core5.http.message.RequestLine;

import java.io.IOException;

/**
 * Test helper: the constructors of {@link Response} and {@link ResponseException} are package-private.
 */
public final class ResponseExceptions {

    private static final int PORT = 9200;

    private ResponseExceptions() {}

    public static ResponseException withStatus(final int status) throws IOException {
        return new ResponseException(new Response(new RequestLine("POST", "/_bulk", HttpVersion.HTTP_1_1),
                new HttpHost("http", "localhost", PORT), new BasicClassicHttpResponse(status, "failed")));
    }
}
