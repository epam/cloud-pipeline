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
package com.epam.pipeline.manager.kube;

import com.epam.pipeline.manager.cluster.KubernetesManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.util.FakeKubernetesApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
public class KubernetesNetworkingServiceTest {

    private static final String NAMESPACE = "default";
    private static final String POLICY_NAME = "cp-nfs-policy";
    private static final String POLICY_PATH =
            "/apis/networking.k8s.io/v1/namespaces/" + NAMESPACE + "/networkpolicies/" + POLICY_NAME;
    private static final String EXISTING_IP = "10.0.0.1";
    private static final String NEW_IP = "10.0.0.2";
    private static final String RESOURCE_VERSION = "7";
    private static final String GET = "GET";
    private static final String PUT = "PUT";
    private static final String POLICY = "{\"apiVersion\":\"networking.k8s.io/v1\",\"kind\":\"NetworkPolicy\","
            + "\"metadata\":{\"name\":\"" + POLICY_NAME + "\",\"namespace\":\"" + NAMESPACE + "\","
            + "\"resourceVersion\":\"" + RESOURCE_VERSION + "\"},"
            + "\"spec\":{\"podSelector\":{},\"policyTypes\":[\"Egress\"],"
            + "\"egress\":[{\"to\":[{\"ipBlock\":{\"cidr\":\"" + EXISTING_IP + "/32\"}}]}]}}";

    private final ObjectMapper mapper = new ObjectMapper();
    private final PreferenceManager preferenceManager = mock(PreferenceManager.class);
    private final KubernetesManager kubernetesManager = mock(KubernetesManager.class);
    private FakeKubernetesApi kubernetesApi;
    private KubernetesNetworkingService service;

    @BeforeEach
    public void setUp() throws IOException {
        kubernetesApi = new FakeKubernetesApi();
        when(kubernetesManager.getKubernetesClient()).thenAnswer(invocation -> kubernetesApi.client());
        doReturn(false).when(preferenceManager)
                .getPreference(SystemPreferences.DATA_STORAGE_NFS_NETWORK_ACCESS_RESTRICTED);
        doReturn(POLICY_NAME).when(preferenceManager).getPreference(SystemPreferences.KUBE_NETWORK_POLICY_NAME);
        service = new KubernetesNetworkingService(preferenceManager, kubernetesManager, NAMESPACE);
    }

    @AfterEach
    public void tearDown() {
        kubernetesApi.close();
    }

    @Test
    public void shouldAddEgressIpBlockToNetworkPolicy() throws IOException {
        kubernetesApi.respond(GET, POLICY_PATH, POLICY).respond(PUT, POLICY_PATH, POLICY);

        service.updateEgressIpBlocks(Collections.singletonList(NEW_IP));

        final JsonNode policy = updatedPolicy();
        assertThat(cidrs(policy)).containsExactly(EXISTING_IP + "/32", NEW_IP + "/32");
        assertThat(policy.at("/metadata/resourceVersion").asText()).isEqualTo(RESOURCE_VERSION);
    }

    @Test
    public void shouldRemoveEgressIpBlockFromNetworkPolicy() throws IOException {
        kubernetesApi.respond(GET, POLICY_PATH, POLICY).respond(PUT, POLICY_PATH, POLICY);

        service.deleteEgressIpBlocks(Collections.singletonList(EXISTING_IP));

        assertThat(cidrs(updatedPolicy())).isEmpty();
    }

    @Test
    public void shouldFailIfNetworkPolicyIsMissing() {
        assertThatThrownBy(() -> service.updateEgressIpBlocks(Collections.singletonList(NEW_IP)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(POLICY_NAME);
        assertThat(kubernetesApi.findRequest(PUT, POLICY_PATH)).isEmpty();
    }

    @Test
    public void shouldFailToRemoveIfNetworkPolicyIsMissing() {
        assertThatThrownBy(() -> service.deleteEgressIpBlocks(Collections.singletonList(EXISTING_IP)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(POLICY_NAME);
        assertThat(kubernetesApi.findRequest(PUT, POLICY_PATH)).isEmpty();
    }

    @Test
    public void shouldNotCallKubernetesIfNfsNetworkAccessIsRestricted() {
        doReturn(true).when(preferenceManager)
                .getPreference(SystemPreferences.DATA_STORAGE_NFS_NETWORK_ACCESS_RESTRICTED);

        service.updateEgressIpBlocks(Collections.singletonList(NEW_IP));
        service.deleteEgressIpBlocks(Collections.singletonList(EXISTING_IP));

        assertThat(kubernetesApi.getRequests()).isEmpty();
        verify(kubernetesManager, never()).getKubernetesClient();
    }

    private JsonNode updatedPolicy() throws IOException {
        return mapper.readTree(kubernetesApi.findRequest(PUT, POLICY_PATH)
                .orElseThrow(() -> new AssertionError("The network policy was not updated"))
                .getBody());
    }

    private List<String> cidrs(final JsonNode policy) {
        return StreamSupport.stream(policy.at("/spec/egress").spliterator(), false)
                .map(rule -> rule.at("/to/0/ipBlock/cidr").asText())
                .collect(Collectors.toList());
    }
}
