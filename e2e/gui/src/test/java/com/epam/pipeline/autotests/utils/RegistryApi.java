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
package com.epam.pipeline.autotests.utils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.net.ssl.SSLException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static java.lang.String.format;

/**
 * Calls the Docker Registry API v2 of the platform registry {@link C#DEFAULT_REGISTRY_IP}, as the admin of the tests.
 *
 * A JWT of {@link C#LOGIN} is issued by the API to the session of the GUI tab, so the tab must show a platform page,
 * as for {@link PlatformApi}. The registry token ({@code dockerRegistry/oauth}) and the registry itself are called
 * from the tests JVM: the registry sends no CORS headers to the GUI tab, and a browser extension, that authenticates
 * the GUI tab, may replace the authorization header of the token request. So the JVM must reach both the API and the
 * registry, and trust their certificates.
 */
public final class RegistryApi {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String MANIFEST_V2 = "application/vnd.docker.distribution.manifest.v2+json";
    private static final String OCI_MANIFEST = "application/vnd.oci.image.manifest.v1+json";
    private static final String ACCEPTED_MANIFESTS = MANIFEST_V2 + "," + OCI_MANIFEST;
    private static final int JWT_EXPIRATION_SECONDS = 900;
    private static final int TIMEOUT_MILLIS = 60_000;
    private static final String BEARER = "Bearer ";
    private static final String BASIC = "Basic ";

    private RegistryApi() {
    }

    /**
     * Puts the image {@code source} ({@code repository:tag} of the registry) into {@code repository:tag}: its blobs are
     * mounted from the source repository, nothing is uploaded, and its manifest is put as is. Several tags copied from
     * one source point to the same manifest, i.e. they have the same digest. Only an image manifest is copied, not
     * a manifest list.
     *
     * A manifest put is a push for the registry: it notifies the API, which registers the repository as a tool of
     * the tool group the repository is in, owned by {@link C#LOGIN}, and records the digest of the tag.
     */
    public static void copyImage(final String source, final String repository, final String tag) {
        final String sourceRepository = source.substring(0, source.lastIndexOf(':'));
        final String sourceTag = source.substring(source.lastIndexOf(':') + 1);
        final String token = token(format("repository:%s:pull", sourceRepository),
                format("repository:%s:pull,push", repository));
        final Response manifest = registry("GET", format("%s/manifests/%s", sourceRepository, sourceTag), token,
                ACCEPTED_MANIFESTS, null, null);
        manifest.expect(200);
        final JsonNode body = manifest.json();
        final List<String> blobs = new ArrayList<>();
        blobs.add(body.path("config").path("digest").asText());
        body.path("layers").forEach(layer -> blobs.add(layer.path("digest").asText()));
        for (final String blob : blobs) {
            registry("POST", format("%s/blobs/uploads/?mount=%s&from=%s", repository, blob, sourceRepository),
                    token, null, null, new byte[0]).expect(201);
        }
        registry("PUT", format("%s/manifests/%s", repository, tag), token, null, manifest.contentType, manifest.body)
                .expect(201);
    }

    /**
     * The tags of a repository of the registry, as the registry lists them. The API issues a pull token only for
     * a repository of a registered tool, so the repository must be the image of a tool.
     */
    public static List<String> tags(final String repository) {
        final Response response = registry("GET", format("%s/tags/list", repository),
                token(format("repository:%s:pull", repository)), null, null, null);
        final List<String> tags = new ArrayList<>();
        if (response.status == 404) {
            return tags;
        }
        response.expect(200);
        response.json().path("tags").forEach(tag -> tags.add(tag.asText()));
        return tags;
    }

    /**
     * A registry token for the given scopes. The scopes are separate {@code scope} parameters, as a docker client sends
     * them: the API does not split a scope parameter by spaces.
     */
    private static String token(final String... scopes) {
        final String scope = String.join(" ", scopes);
        final String jwt = PlatformApi.get(format("user/token?name=%s&expiration=%d",
                encode(C.LOGIN), JWT_EXPIRATION_SECONDS)).path("token").asText();
        final String basic = Base64.getEncoder()
                .encodeToString((C.LOGIN + ":" + jwt).getBytes(StandardCharsets.UTF_8));
        final StringBuilder url = new StringBuilder(format("%s/restapi/dockerRegistry/oauth?service=%s",
                C.ROOT_ADDRESS.replaceAll("/+$", ""), encode(C.DEFAULT_REGISTRY_IP)));
        for (final String requested : scopes) {
            url.append("&scope=").append(encode(requested));
        }
        final Response response = send("GET", url.toString(), BASIC + basic, null, null, null);
        final JsonNode json = response.json();
        final String token = json.path("token").asText();
        if (token.isEmpty()) {
            throw new IllegalStateException(format("No registry token for the scope %s: %s", scope,
                    json.path("message").asText(new String(response.body, StandardCharsets.UTF_8))));
        }
        return token;
    }

    private static Response registry(final String method, final String path, final String token,
                                     final String accept, final String contentType, final byte[] body) {
        return send(method, format("https://%s/v2/%s", C.DEFAULT_REGISTRY_IP, path), BEARER + token, accept,
                contentType, body);
    }

    private static Response send(final String method, final String url, final String authorization,
                                 final String accept, final String contentType, final byte[] body) {
        try {
            final HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(TIMEOUT_MILLIS);
            connection.setReadTimeout(TIMEOUT_MILLIS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", authorization);
            if (accept != null) {
                connection.setRequestProperty("Accept", accept);
            }
            if (body != null) {
                connection.setDoOutput(true);
                if (contentType != null) {
                    connection.setRequestProperty("Content-Type", contentType);
                }
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            final int status = connection.getResponseCode();
            final InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            return new Response(method + " " + url, status, connection.getContentType(), read(stream));
        } catch (SSLException e) {
            throw new IllegalStateException(format("%s %s: the JVM of the tests does not trust the certificate, add "
                    + "its CA to the trust store of the JDK the tests run with: %s", method, url, e.getMessage()), e);
        } catch (IOException e) {
            throw new IllegalStateException(format("%s %s: %s", method, url, e.getMessage()), e);
        }
    }

    private static byte[] read(final InputStream stream) throws IOException {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (stream == null) {
            return output.toByteArray();
        }
        try (InputStream input = stream) {
            final byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
        }
        return output.toByteArray();
    }

    private static String encode(final String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Response {
        private final String request;
        private final int status;
        private final String contentType;
        private final byte[] body;

        private Response(final String request, final int status, final String contentType, final byte[] body) {
            this.request = request;
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }

        private void expect(final int expected) {
            if (status != expected) {
                throw new IllegalStateException(format("%s: HTTP %d instead of %d: %s", request, status, expected,
                        new String(body, StandardCharsets.UTF_8)));
            }
        }

        private JsonNode json() {
            try {
                return JSON.readTree(body);
            } catch (IOException e) {
                throw new IllegalStateException(format("%s: not a JSON response", request), e);
            }
        }
    }
}
