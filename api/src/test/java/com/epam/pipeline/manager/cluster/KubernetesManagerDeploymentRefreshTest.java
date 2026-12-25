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
package com.epam.pipeline.manager.cluster;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.util.FakeKubernetesApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

public class KubernetesManagerDeploymentRefreshTest {

    private static final String NAMESPACE = "default";
    private static final String DEPLOYMENT = "cp-api-srv";
    private static final String DEPLOYMENT_PATH = "/apis/apps/v1/namespaces/" + NAMESPACE + "/deployments/"
            + DEPLOYMENT;
    private static final String PODS_PATH = "/api/v1/namespaces/" + NAMESPACE + "/pods";
    private static final String GET = "GET";
    private static final String PATCH = "PATCH";
    private static final String DEPLOYMENT_JSON = "{\"apiVersion\":\"apps/v1\",\"kind\":\"Deployment\","
            + "\"metadata\":{\"name\":\"" + DEPLOYMENT + "\",\"namespace\":\"" + NAMESPACE + "\"}}";
    private static final String NO_PODS = "{\"apiVersion\":\"v1\",\"kind\":\"PodList\",\"items\":[]}";
    private static final Map<String, String> SELECTOR = Collections.singletonMap("cloud-pipeline/cp-api-srv", "true");

    private FakeKubernetesApi kubernetesApi;
    private KubernetesManager kubernetesManager;

    @BeforeEach
    public void setUp() throws IOException {
        kubernetesApi = new FakeKubernetesApi();
        kubernetesManager = spy(new KubernetesManager());
        ReflectionTestUtils.setField(kubernetesManager, "messageHelper", mock(MessageHelper.class));
        ReflectionTestUtils.setField(kubernetesManager, "deploymentRefreshRetries", 1);
        ReflectionTestUtils.setField(kubernetesManager, "deploymentRefreshTimeoutSec", 0);
        doAnswer(invocation -> kubernetesApi.client()).when(kubernetesManager).getKubernetesClient();
    }

    @AfterEach
    public void tearDown() {
        kubernetesApi.close();
    }

    @Test
    public void shouldRefreshDeploymentWithStrategicMergePatchOfTemplateLabel() throws IOException {
        // fabric8 reads the deployment before it sends the patch
        kubernetesApi.respond(GET, DEPLOYMENT_PATH, DEPLOYMENT_JSON)
                .respond(PATCH, DEPLOYMENT_PATH, DEPLOYMENT_JSON)
                .respond(GET, PODS_PATH, NO_PODS);

        assertThat(kubernetesManager.refreshDeployment(NAMESPACE, DEPLOYMENT, SELECTOR)).isTrue();

        final FakeKubernetesApi.Request patch = kubernetesApi.findRequest(PATCH, DEPLOYMENT_PATH)
                .orElseThrow(() -> new AssertionError("The deployment was not patched"));
        assertThat(patch.getContentType()).startsWith("application/strategic-merge-patch+json");
        final JsonNode body = new ObjectMapper().readTree(patch.getBody());
        assertThat(body.at("/spec/template/metadata/labels/cp-updated").asText()).isNotBlank();
        assertThat(body.size()).isEqualTo(1);
    }

    @Test
    public void shouldNotRefreshMissingDeployment() {
        kubernetesApi.respond(GET, PODS_PATH, NO_PODS);

        assertThat(kubernetesManager.refreshDeployment(NAMESPACE, DEPLOYMENT, SELECTOR)).isFalse();
        assertThat(kubernetesApi.findRequest(GET, PODS_PATH)).isEmpty();
    }
}
