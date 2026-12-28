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

package com.epam.pipeline.app;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class SecurityConfigCorsTest {

    private static final String API_PATH = "/restapi/datastorage/1/list/page";
    private static final String APP_ORIGIN = "https://app.example.com";
    private static final String OTHER_APP_ORIGIN = "https://other.example.org";
    private static final String FOREIGN_ORIGIN = "https://foreign.example.net";

    @Test
    public void defaultAllowsAnyOriginWithCredentials() throws IOException {
        final CorsConfiguration config = corsConfiguration("*");

        assertAllowed(preflight(config, APP_ORIGIN), APP_ORIGIN);
        assertAllowed(preflight(config, FOREIGN_ORIGIN), FOREIGN_ORIGIN);
        assertAllowed(get(config, APP_ORIGIN), APP_ORIGIN);
    }

    @Test
    public void listedOriginPatternsAreAllowedWithCredentials() throws IOException {
        final CorsConfiguration config = corsConfiguration(" https://*.example.com , " + OTHER_APP_ORIGIN + ",");

        assertAllowed(preflight(config, APP_ORIGIN), APP_ORIGIN);
        assertAllowed(preflight(config, OTHER_APP_ORIGIN), OTHER_APP_ORIGIN);
        assertAllowed(get(config, OTHER_APP_ORIGIN), OTHER_APP_ORIGIN);
    }

    @Test
    public void originsOutsideTheListAreRejected() throws IOException {
        final CorsConfiguration config = corsConfiguration("https://*.example.com");

        assertRejected(preflight(config, FOREIGN_ORIGIN));
        assertRejected(preflight(config, "http://app.example.com"));
        assertRejected(get(config, FOREIGN_ORIGIN));
    }

    @Test
    public void emptyListAddsNoCorsMapping() {
        assertThat(corsConfigurations("")).isEmpty();
        assertThat(corsConfigurations(" , ")).isEmpty();
        assertThat(corsConfigurations(null)).isEmpty();
    }

    private static Map<String, CorsConfiguration> corsConfigurations(final String allowedOrigins) {
        final SecurityConfig securityConfig = new SecurityConfig();
        ReflectionTestUtils.setField(securityConfig, "corsAllowedOrigins", allowedOrigins);
        final InspectableCorsRegistry registry = new InspectableCorsRegistry();
        securityConfig.corsConfigurer().addCorsMappings(registry);
        return registry.configurations();
    }

    private static CorsConfiguration corsConfiguration(final String allowedOrigins) {
        final Map<String, CorsConfiguration> configurations = corsConfigurations(allowedOrigins);
        assertThat(configurations).containsOnlyKeys("/**");
        final CorsConfiguration config = configurations.get("/**");
        // Spring rejects a configuration that allows credentials for the "*" origin
        config.validateAllowCredentials();
        return config;
    }

    private static MockHttpServletResponse preflight(final CorsConfiguration config, final String origin)
            throws IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", API_PATH);
        request.addHeader(HttpHeaders.ORIGIN, origin);
        request.addHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET");
        request.addHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type");
        return process(config, request);
    }

    private static MockHttpServletResponse get(final CorsConfiguration config, final String origin)
            throws IOException {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", API_PATH);
        request.addHeader(HttpHeaders.ORIGIN, origin);
        return process(config, request);
    }

    private static MockHttpServletResponse process(final CorsConfiguration config,
                                                   final MockHttpServletRequest request) throws IOException {
        final MockHttpServletResponse response = new MockHttpServletResponse();
        new DefaultCorsProcessor().processRequest(config, request, response);
        return response;
    }

    private static void assertAllowed(final MockHttpServletResponse response, final String origin) {
        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isEqualTo(origin);
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS)).isEqualTo("true");
    }

    private static void assertRejected(final MockHttpServletResponse response) {
        assertThat(response.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNull();
    }

    private static final class InspectableCorsRegistry extends CorsRegistry {
        Map<String, CorsConfiguration> configurations() {
            return getCorsConfigurations();
        }
    }
}
