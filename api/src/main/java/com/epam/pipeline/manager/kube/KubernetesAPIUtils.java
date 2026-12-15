/*
 * Copyright 2021 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.kube;

import com.epam.pipeline.manager.datastorage.providers.ProviderUtils;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.ConfigBuilder;
import io.fabric8.kubernetes.client.internal.SSLUtils;
import okhttp3.Credentials;
import okhttp3.OkHttpClient;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import retrofit2.Call;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.jackson.JacksonConverterFactory;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.net.Proxy;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public interface KubernetesAPIUtils {

    String AUTHORIZATION_HEADER = "Authorization";
    String PROXY_AUTHORIZATION_HEADER = "Proxy-Authorization";
    String USER_AGENT_HEADER = "User-Agent";
    String BEARER_PREFIX = "Bearer ";
    String HTTP_PROTOCOL = "http";

    static Retrofit buildRetrofit() {
        return buildRetrofit(null);
    }

    static Retrofit buildRetrofit(final String urlPrefix) {
        final Config kubeConfig = new ConfigBuilder().build();
        final OkHttpClient client = buildHttpClient(kubeConfig);
        final ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return new Retrofit.Builder()
                .baseUrl(buildBasePath(kubeConfig, urlPrefix))
                .addConverterFactory(JacksonConverterFactory.create(mapper))
                .client(client)
                .build();
    }

    /**
     * Builds an {@link OkHttpClient} talking to the kube API with the credentials of the given config.
     *
     * <p>Up to fabric8 4 this was {@code HttpClientUtils.createHttpClient(config)}. Since fabric8 5 that method
     * returns the library's own HTTP client abstraction rather than an OkHttp one, so the Retrofit clients
     * assemble the same client here, from the same config: the TLS material, the credentials, the timeouts
     * and the proxy. Websocket and TLS version options are left out - these clients make plain calls only.
     */
    static OkHttpClient buildHttpClient(final Config kubeConfig) {
        final OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .followRedirects(true)
                .followSslRedirects(true);
        applyTlsConfiguration(builder, kubeConfig);
        if (kubeConfig.isTrustCerts() || kubeConfig.isDisableHostnameVerification()) {
            builder.hostnameVerifier((hostname, session) -> true);
        }
        applyAuthentication(builder, kubeConfig);
        applyTimeouts(builder, kubeConfig);
        applyProxy(builder, kubeConfig);
        if (StringUtils.isNotBlank(kubeConfig.getUserAgent())) {
            builder.addNetworkInterceptor(chain -> chain.proceed(chain.request().newBuilder()
                    .header(USER_AGENT_HEADER, kubeConfig.getUserAgent())
                    .build()));
        }
        return builder.build();
    }

    static void applyTlsConfiguration(final OkHttpClient.Builder builder, final Config kubeConfig) {
        try {
            final TrustManager[] trustManagers = SSLUtils.trustManagers(kubeConfig);
            final KeyManager[] keyManagers = SSLUtils.keyManagers(kubeConfig);
            final SSLSocketFactory socketFactory = SSLUtils.sslContext(keyManagers, trustManagers).getSocketFactory();
            findTrustManager(trustManagers)
                    .ifPresent(trustManager -> builder.sslSocketFactory(socketFactory, trustManager));
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Failed to configure TLS for a kube API client: " + e.getMessage(), e);
        }
    }

    static Optional<X509TrustManager> findTrustManager(final TrustManager[] trustManagers) {
        return Arrays.stream(ArrayUtils.nullToEmpty(trustManagers, TrustManager[].class))
                .filter(Objects::nonNull)
                .filter(X509TrustManager.class::isInstance)
                .map(X509TrustManager.class::cast)
                .findFirst();
    }

    /**
     * Basic credentials win over the token, as they did in fabric8 4 and earlier.
     */
    static void applyAuthentication(final OkHttpClient.Builder builder, final Config kubeConfig) {
        if (StringUtils.isNotBlank(kubeConfig.getUsername()) && StringUtils.isNotBlank(kubeConfig.getPassword())) {
            final String credentials = Credentials.basic(kubeConfig.getUsername(), kubeConfig.getPassword());
            builder.addInterceptor(chain -> chain.proceed(chain.request().newBuilder()
                    .header(AUTHORIZATION_HEADER, credentials)
                    .build()));
            return;
        }
        final String token = resolveToken(kubeConfig);
        if (StringUtils.isNotBlank(token)) {
            builder.addInterceptor(chain -> chain.proceed(chain.request().newBuilder()
                    .header(AUTHORIZATION_HEADER, BEARER_PREFIX + token)
                    .build()));
        }
    }

    static void applyTimeouts(final OkHttpClient.Builder builder, final Config kubeConfig) {
        Optional.ofNullable(kubeConfig.getConnectionTimeout())
                .filter(timeout -> timeout > 0)
                .ifPresent(timeout -> builder.connectTimeout(timeout, TimeUnit.MILLISECONDS));
        Optional.ofNullable(kubeConfig.getRequestTimeout())
                .filter(timeout -> timeout > 0)
                .ifPresent(timeout -> builder.readTimeout(timeout, TimeUnit.MILLISECONDS));
    }

    static void applyProxy(final OkHttpClient.Builder builder, final Config kubeConfig) {
        final URL proxyUrl = resolveProxyUrl(kubeConfig);
        if (Objects.isNull(proxyUrl)) {
            return;
        }
        builder.proxy(new Proxy(Proxy.Type.HTTP, new InetSocketAddress(proxyUrl.getHost(), proxyUrl.getPort())));
        if (StringUtils.isNotBlank(kubeConfig.getProxyUsername())) {
            final String credentials = Credentials.basic(kubeConfig.getProxyUsername(), kubeConfig.getProxyPassword());
            builder.proxyAuthenticator((route, response) -> response.request().newBuilder()
                    .header(PROXY_AUTHORIZATION_HEADER, credentials)
                    .build());
        }
    }

    static URL resolveProxyUrl(final Config kubeConfig) {
        try {
            final URL master = new URL(kubeConfig.getMasterUrl());
            final boolean excluded = Arrays.stream(ArrayUtils.nullToEmpty(kubeConfig.getNoProxy()))
                    .anyMatch(noProxy -> master.getHost().endsWith(noProxy));
            if (excluded) {
                return null;
            }
            final String proxy = HTTP_PROTOCOL.equals(master.getProtocol())
                    ? kubeConfig.getHttpProxy()
                    : kubeConfig.getHttpsProxy();
            return StringUtils.isBlank(proxy) ? null : new URL(proxy);
        } catch (MalformedURLException e) {
            throw new IllegalStateException("Invalid proxy configuration for a kube API client: " + e.getMessage(), e);
        }
    }

    static String resolveToken(final Config kubeConfig) {
        return StringUtils.isNotBlank(kubeConfig.getOauthToken())
                ? kubeConfig.getOauthToken()
                : kubeConfig.getAutoOAuthToken();
    }

    static <T> T executeRequest(final Call<T> request) {
        try {
            final Response<T> response = request.execute();
            if (response.isSuccessful()) {
                return response.body();
            }
            throw new IllegalStateException("Error in response from kube API received: "
                    + extractErrorMessage(response));
        } catch (IOException e) {
            throw new IllegalStateException("Request to kube API failed: " + e.getMessage());
        }
    }

    static String extractErrorMessage(final Response<?> response) throws IOException {
        return response.errorBody() == null ? "" : response.errorBody().string();
    }

    static String buildBasePath(final Config kubeConfig, final String urlPrefix) {
        final String kubeMasterPath = ProviderUtils.withTrailingDelimiter(kubeConfig.getMasterUrl());
        return StringUtils.isBlank(urlPrefix)
                ? kubeMasterPath
                : kubeMasterPath
                + ProviderUtils.withTrailingDelimiter(ProviderUtils.withoutLeadingDelimiter(urlPrefix));
    }
}
