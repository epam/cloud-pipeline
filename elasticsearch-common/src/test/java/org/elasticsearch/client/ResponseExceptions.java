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
package org.elasticsearch.client;

import org.apache.http.HttpHost;
import org.apache.http.HttpVersion;
import org.apache.http.message.BasicHttpResponse;
import org.apache.http.message.BasicRequestLine;
import org.apache.http.message.BasicStatusLine;

import java.io.IOException;

/**
 * Test helper: the constructor of {@link Response} is package-private.
 */
public final class ResponseExceptions {

    private static final int PORT = 9200;

    private ResponseExceptions() {}

    public static ResponseException withStatus(final int status) throws IOException {
        return new ResponseException(new Response(new BasicRequestLine("POST", "/_bulk", HttpVersion.HTTP_1_1),
                new HttpHost("localhost", PORT),
                new BasicHttpResponse(new BasicStatusLine(HttpVersion.HTTP_1_1, status, "failed"))));
    }
}
