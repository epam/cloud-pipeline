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

package com.epam.pipeline.app;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(securedEnabled = true)
@Import({ImpersonationSecurityConfiguration.class,
    JWTSecurityConfiguration.class,
    SAMLSecurityConfiguration.class,
    AclSecurityConfiguration.class})
public class SecurityConfig {

    /**
     * The origins allowed to call the API from a browser, with credentials (cookies or the authorization header),
     * as a comma-separated list of origin patterns, e.g. "https://*.example.com,https://app.example.org".
     * "*" allows any origin. An empty list allows no cross-origin calls.
     */
    @Value("${api.security.cors.allowed.origins:*}")
    private String corsAllowedOrigins;

    @Bean
    public WebMvcConfigurer corsConfigurer() {
        final String[] originPatterns = parseOriginPatterns(corsAllowedOrigins);
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(final CorsRegistry registry) {
                addCorsMapping(registry, originPatterns);
            }
        };
    }

    static String[] parseOriginPatterns(final String origins) {
        if (origins == null) {
            return new String[0];
        }
        return Arrays.stream(origins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toArray(String[]::new);
    }

    static void addCorsMapping(final CorsRegistry registry, final String[] originPatterns) {
        if (originPatterns.length == 0) {
            return;
        }
        // Origin patterns rather than origins: Spring rejects the "*" origin together with credentials,
        // while the "*" pattern answers with the origin of the request
        registry.addMapping("/**")
                .allowedOriginPatterns(originPatterns)
                .allowedMethods("*")
                .allowedHeaders("*")
                .allowCredentials(true);
    }
}
