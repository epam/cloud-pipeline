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

import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.NodeCondition;
import io.fabric8.kubernetes.api.model.NodeList;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodCondition;
import io.fabric8.kubernetes.api.model.PodList;
import io.fabric8.kubernetes.api.model.PodStatus;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.FilterWatchListDeletable;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.PodResource;
import io.fabric8.kubernetes.client.dsl.Resource;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.epam.pipeline.test.creator.cluster.NodeCreatorUtils.getEmptyNode;
import static com.epam.pipeline.test.creator.cluster.NodeCreatorUtils.getNodeCondition;
import static com.epam.pipeline.test.creator.cluster.NodeCreatorUtils.getNodeWithConditions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

public class KubernetesManagerTest {

    private static final String NODE_ID = "1";
    private static final String NODE_START = "2026-10-13T09:00:53Z";
    private static final String HEARTBEAT = "2026-10-13T10:50:43Z";
    private static final String TRANSITION = "2026-10-13T10:51:30Z";
    private static final LocalDateTime TRANSITION_DATE_TIME = LocalDateTime.parse("2026-10-13T10:51:30");
    private static final String FLANNEL_IS_UP = "FlannelIsUp";
    private static final String KUBELET_READY = "KubeletReady";
    private static final String KUBELET_NOT_READY = "KubeletNotReady";
    private static final String NODE_STATUS_UNKNOWN = "NodeStatusUnknown";
    private static final String NODE_STATUS_NEVER_UPDATED = "NodeStatusNeverUpdated";
    private static final String CONTAINERS_NOT_READY = "ContainersNotReady";
    private static final String NODE_NAME = "ip-10-0-0-1";

    private final KubernetesManager kubernetesManager = new KubernetesManager();

    @Test
    public void shouldTreatNodeAsAvailableWhenReadyIsTrue() {
        final Node node = getFlannelNode(KubernetesConstants.TRUE, KUBELET_READY);

        assertThat(kubernetesManager.isNodeAvailable(node)).isTrue();
        assertThat(kubernetesManager.isNodeUnavailable(node)).isFalse();
    }

    @Test
    public void shouldTreatNodeAsUnavailableWhenReadyIsUnknownBehindNetworkCondition() {
        final Node node = getFlannelNode(KubernetesConstants.UNKNOWN, NODE_STATUS_UNKNOWN);

        assertThat(kubernetesManager.isNodeUnavailable(node)).isTrue();
        assertThat(kubernetesManager.isNodeAvailable(node)).isFalse();
    }

    @Test
    public void shouldTreatNodeAsUnavailableWhenKubeletNeverPostedStatus() {
        final Node node = getNodeWithConditions(Collections.emptyMap(), getNodeCondition(
                KubernetesConstants.READY, KubernetesConstants.UNKNOWN, NODE_STATUS_NEVER_UPDATED,
                NODE_START, TRANSITION));

        assertThat(kubernetesManager.isNodeUnavailable(node)).isTrue();
        assertThat(kubernetesManager.isNodeAvailable(node)).isFalse();
    }

    @Test
    public void shouldNotTreatNodeAsUnavailableWhenReadyIsFalse() {
        final Node node = getFlannelNode(KubernetesConstants.FALSE, KUBELET_NOT_READY);

        assertThat(kubernetesManager.isNodeUnavailable(node)).isFalse();
        assertThat(kubernetesManager.isNodeAvailable(node)).isTrue();
    }

    @Test
    public void shouldTreatNodeWithoutReadyConditionAsNeitherAvailableNorUnavailable() {
        assertNeitherAvailableNorUnavailable(getNodeWithConditions(Collections.emptyMap(), getNetworkCondition()));
        assertNeitherAvailableNorUnavailable(getNodeWithConditions(Collections.emptyMap()));
        assertNeitherAvailableNorUnavailable(getEmptyNode());
    }

    @Test
    public void shouldTakeConditionDateTimeFromReadyTransitionTime() {
        final Node node = getFlannelNode(KubernetesConstants.UNKNOWN, NODE_STATUS_UNKNOWN);

        assertThat(kubernetesManager.getReadyTransitionDateTime(node)).isEqualTo(Optional.of(TRANSITION_DATE_TIME));
    }

    @Test
    public void shouldNotReturnConditionDateTimeWithoutReadyCondition() {
        final Node node = getNodeWithConditions(Collections.emptyMap(), getNetworkCondition());

        assertThat(kubernetesManager.getReadyTransitionDateTime(node)).isEqualTo(Optional.empty());
    }

    @Test
    public void shouldTreatNodeAsReadyWhenReadyIsTrue() {
        assertThat(isNodeReady(getFlannelNode(KubernetesConstants.TRUE, KUBELET_READY))).isTrue();
    }

    @Test
    public void shouldNotTreatNodeAsReadyWhenReadyIsNotTrue() {
        assertThat(isNodeReady(getFlannelNode(KubernetesConstants.FALSE, KUBELET_NOT_READY))).isFalse();
        assertThat(isNodeReady(getFlannelNode(KubernetesConstants.UNKNOWN, NODE_STATUS_UNKNOWN))).isFalse();
        assertThat(isNodeReady(getNodeWithConditions(Collections.emptyMap(), getNetworkCondition()))).isFalse();
    }

    @Test
    public void shouldTreatNotReadyNodeAsAvailableButNotReady() {
        final KubernetesClient client = getClient(getFlannelNode(KubernetesConstants.FALSE, KUBELET_NOT_READY));

        assertThat(kubernetesManager.isNodeAvailable(client, NODE_ID)).isTrue();
        assertThat(kubernetesManager.isNodeReady(client, NODE_ID)).isFalse();
    }

    private boolean isNodeReady(final Node node) {
        return kubernetesManager.isNodeReady(getClient(node), NODE_ID);
    }

    @SuppressWarnings("unchecked")
    private KubernetesClient getClient(final Node node) {
        final KubernetesClient client = mock(KubernetesClient.class);
        final NonNamespaceOperation<Node, NodeList, Resource<Node>> nodes =
                mock(NonNamespaceOperation.class);
        final FilterWatchListDeletable<Node, NodeList, Resource<Node>> runNodes =
                mock(FilterWatchListDeletable.class);
        final FilterWatchListDeletable<Node, NodeList, Resource<Node>> notPausedRunNodes =
                mock(FilterWatchListDeletable.class);
        doReturn(nodes).when(client).nodes();
        doReturn(runNodes).when(nodes).withLabel(KubernetesConstants.RUN_ID_LABEL, NODE_ID);
        doReturn(notPausedRunNodes).when(runNodes).withoutLabel(KubernetesConstants.PAUSED_NODE_LABEL);
        doReturn(new NodeList("", Collections.singletonList(node), "", null)).when(notPausedRunNodes).list();
        return client;
    }

    @Test
    public void shouldTreatPodAsUnscheduledWhenUnschedulableConditionIsFirst() {
        final Pod pod = getPendingPod(
                getPodCondition(KubernetesConstants.POD_SCHEDULED_CONDITION_TYPE,
                        KubernetesConstants.POD_UNSCHEDULABLE),
                getPodCondition(KubernetesConstants.READY, CONTAINERS_NOT_READY));

        assertThat(kubernetesManager.isPodUnscheduled(pod)).isTrue();
    }

    @Test
    public void shouldTreatPodAsUnscheduledWhenUnschedulableConditionIsLast() {
        final Pod pod = getPendingPod(
                getPodCondition(KubernetesConstants.READY, CONTAINERS_NOT_READY),
                getPodCondition(KubernetesConstants.POD_SCHEDULED_CONDITION_TYPE,
                        KubernetesConstants.POD_UNSCHEDULABLE));

        assertThat(kubernetesManager.isPodUnscheduled(pod)).isTrue();
    }

    @Test
    public void shouldTreatPodAsUnscheduledWhenUnschedulableConditionIsInTheMiddle() {
        final Pod pod = getPendingPod(
                getPodCondition(KubernetesConstants.READY, CONTAINERS_NOT_READY),
                getPodCondition(KubernetesConstants.POD_SCHEDULED_CONDITION_TYPE,
                        KubernetesConstants.POD_UNSCHEDULABLE),
                getPodCondition(KubernetesConstants.NETWORK_UNAVAILABLE, FLANNEL_IS_UP));

        assertThat(kubernetesManager.isPodUnscheduled(pod)).isTrue();
    }

    @Test
    public void shouldNotTreatPodAsUnscheduledWhenUnschedulableConditionIsAbsent() {
        final Pod pod = getPendingPod(getPodCondition(KubernetesConstants.READY, CONTAINERS_NOT_READY));

        assertThat(kubernetesManager.isPodUnscheduled(pod)).isFalse();
    }

    @Test
    public void shouldNotTreatPodAsUnscheduledWithEmptyConditionList() {
        final Pod pod = getPendingPod();

        assertThat(kubernetesManager.isPodUnscheduled(pod)).isFalse();
    }

    @Test
    public void shouldTellNodeHasRunPodsWhenAnAlivePodIsOnIt() {
        final Pod pod = getPodWithPhase(KubernetesConstants.POD_RUNNING_PHASE);
        final KubernetesClient client = getPodsClient(Collections.singletonList(pod));

        assertThat(kubernetesManager.hasActivePodsOnNode(client, NODE_NAME)).isTrue();
    }

    @Test
    public void shouldNotTellNodeHasRunPodsWhenEveryPodOnItHasFinished() {
        final Pod succeeded = getPodWithPhase(KubernetesConstants.POD_SUCCEEDED_PHASE);
        final Pod failed = getPodWithPhase(KubernetesConstants.POD_FAILED_PHASE);
        final KubernetesClient client = getPodsClient(Arrays.asList(succeeded, failed));

        assertThat(kubernetesManager.hasActivePodsOnNode(client, NODE_NAME)).isFalse();
    }

    @Test
    public void shouldNotTellNodeHasRunPodsWithNoPodsOnIt() {
        final KubernetesClient client = getPodsClient(Collections.emptyList());

        assertThat(kubernetesManager.hasActivePodsOnNode(client, NODE_NAME)).isFalse();
    }

    /**
     * A pod that has only just been created may report no status at all yet - not provably finished, so treated
     * as still alive rather than risking the node it sits on being scaled down under it.
     */
    @Test
    public void shouldTellNodeHasRunPodsWhenAPodHasNoStatusYet() {
        final KubernetesClient client = getPodsClient(Collections.singletonList(new Pod()));

        assertThat(kubernetesManager.hasActivePodsOnNode(client, NODE_NAME)).isTrue();
    }

    @Test
    public void shouldSkipTheQueryWhenNoPoolIsShareable() {
        final KubernetesManager spyManager = spy(kubernetesManager);
        final NodePool standard = new NodePool();
        standard.setId(1L);
        standard.setPoolType(NodePoolType.STANDARD);

        final Set<String> result = spyManager.findOccupiedShareableNodeNames(mock(KubernetesClient.class),
                Collections.singletonList(poolNode("node-1", 1L)), Collections.singletonList(standard));

        assertThat(result).isEmpty();
        verify(spyManager, never()).hasActivePodsOnNode(any(), any());
    }

    @Test
    public void shouldNameOnlyTheShareablePoolsOccupiedNodes() {
        final KubernetesManager spyManager = spy(kubernetesManager);
        final NodePool shareable = new NodePool();
        shareable.setId(5L);
        shareable.setPoolType(NodePoolType.SHAREABLE_NODE);
        final Node occupied = poolNode("node-occupied", 5L);
        final Node idle = poolNode("node-idle", 5L);
        final KubernetesClient client = mock(KubernetesClient.class);
        doReturn(true).when(spyManager).hasActivePodsOnNode(client, "node-occupied");
        doReturn(false).when(spyManager).hasActivePodsOnNode(client, "node-idle");

        final Set<String> result = spyManager.findOccupiedShareableNodeNames(client, Arrays.asList(occupied, idle),
                Collections.singletonList(shareable));

        assertThat(result).containsExactly("node-occupied");
    }

    private Node poolNode(final String name, final Long poolId) {
        final Map<String, String> labels = new HashMap<>();
        labels.put(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(poolId));
        final ObjectMeta metadata = new ObjectMeta();
        metadata.setName(name);
        metadata.setLabels(labels);
        final Node node = new Node();
        node.setMetadata(metadata);
        return node;
    }

    private Pod getPodWithPhase(final String phase) {
        final PodStatus status = new PodStatus();
        status.setPhase(phase);
        final Pod pod = new Pod();
        pod.setStatus(status);
        return pod;
    }

    @SuppressWarnings("unchecked")
    private KubernetesClient getPodsClient(final List<Pod> pods) {
        final KubernetesClient client = mock(KubernetesClient.class);
        final MixedOperation<Pod, PodList, PodResource> podsOp = mock(MixedOperation.class);
        final NonNamespaceOperation<Pod, PodList, PodResource> namespaced = mock(NonNamespaceOperation.class);
        final FilterWatchListDeletable<Pod, PodList, PodResource> byField = mock(FilterWatchListDeletable.class);
        final FilterWatchListDeletable<Pod, PodList, PodResource> byFieldAndLabel =
                mock(FilterWatchListDeletable.class);
        doReturn(podsOp).when(client).pods();
        doReturn(namespaced).when(podsOp).inNamespace(null);
        doReturn(byField).when(namespaced).withField(KubernetesConstants.POD_NODE_SELECTOR, NODE_NAME);
        doReturn(byFieldAndLabel).when(byField).withLabel(KubernetesConstants.RUN_ID_LABEL);
        doReturn(new PodList("", pods, "", null)).when(byFieldAndLabel).list();
        return client;
    }

    private Pod getPendingPod(final PodCondition... conditions) {
        final PodStatus status = new PodStatus();
        status.setPhase(KubernetesConstants.POD_PENDING_PHASE);
        status.setConditions(Arrays.asList(conditions));
        final Pod pod = new Pod();
        pod.setStatus(status);
        return pod;
    }

    private PodCondition getPodCondition(final String type, final String reason) {
        final PodCondition condition = new PodCondition();
        condition.setType(type);
        condition.setReason(reason);
        return condition;
    }

    private void assertNeitherAvailableNorUnavailable(final Node node) {
        assertThat(kubernetesManager.isNodeAvailable(node)).isFalse();
        assertThat(kubernetesManager.isNodeUnavailable(node)).isFalse();
    }

    /**
     * Flannel puts NetworkUnavailable first and never updates it after the node start.
     */
    private Node getFlannelNode(final String readyStatus, final String readyReason) {
        return getNodeWithConditions(Collections.emptyMap(),
                getNetworkCondition(),
                getNodeCondition(KubernetesConstants.READY, readyStatus, readyReason, HEARTBEAT, TRANSITION));
    }

    private NodeCondition getNetworkCondition() {
        return getNodeCondition(KubernetesConstants.NETWORK_UNAVAILABLE, KubernetesConstants.FALSE, FLANNEL_IS_UP,
                NODE_START, NODE_START);
    }
}
