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

package com.epam.pipeline.vmmonitor.service.k8s;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The deployment names of both property files: the jar's own one, and the one of the cp-vm-monitor image.
 */
public class DeploymentNamesPropertyTest {

    private static final String OWN_PROPERTIES = "src/main/resources/application.properties";
    private static final String IMAGE_PROPERTIES = "../deploy/docker/cp-vm-monitor/config/application.properties";
    private static final String HEAPSTER_ELK = "cp-heapster-elk";
    private static final String HEAPSTER = "cp-heapster";
    private static final String COLLECTOR = "cp-metrics-collector";

    @ParameterizedTest
    @ValueSource(strings = {OWN_PROPERTIES, IMAGE_PROPERTIES})
    public void shouldCheckHeapsterByDefault(final String properties) throws IOException {
        final List<String> names = deploymentNames(properties, Collections.emptyMap());

        assertTrue(names.containsAll(Arrays.asList(HEAPSTER_ELK, HEAPSTER, "cp-api-db", "cp-dav")));
        assertFalse(names.contains(COLLECTOR));
    }

    @ParameterizedTest
    @ValueSource(strings = {OWN_PROPERTIES, IMAGE_PROPERTIES})
    public void shouldCheckTheGivenDeploymentsInPlaceOfHeapster(final String properties) throws IOException {
        final List<String> names = deploymentNames(properties,
                Collections.singletonMap("CP_VM_MONITOR_DEPLOY_HEAPSTER_NAMES", COLLECTOR));

        assertTrue(names.containsAll(Arrays.asList(COLLECTOR, "cp-api-db", "cp-dav")));
        assertFalse(names.contains(HEAPSTER_ELK));
        assertFalse(names.contains(HEAPSTER));
    }

    @ParameterizedTest
    @ValueSource(strings = {OWN_PROPERTIES, IMAGE_PROPERTIES})
    public void shouldPreferTheWholeListOfNames(final String properties) throws IOException {
        assertEquals(Collections.singletonList(HEAPSTER),
                deploymentNames(properties, Collections.singletonMap("CP_VM_MONITOR_DEPLOY_NAMES", HEAPSTER)));
    }

    private static List<String> deploymentNames(final String properties, final Map<String, Object> environment)
            throws IOException {
        final MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("environment", environment));
        sources.addLast(new ResourcePropertySource(new FileSystemResource(properties)));
        return Arrays.asList(new PropertySourcesPropertyResolver(sources)
                .getRequiredProperty("monitor.k8s.deployment.names").split(","));
    }
}
