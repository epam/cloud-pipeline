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

package com.epam.pipeline.manager.cluster.autoscale;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.entity.cluster.pool.InstanceRequest;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.cluster.pool.RunningInstance;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.pipeline.run.parameter.PipelineRunParameter;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.KubernetesManager;
import com.epam.pipeline.manager.cluster.pool.PoolFilterMatcher;
import com.epam.pipeline.manager.metadata.MetadataManager;
import com.epam.pipeline.manager.pipeline.PipelineRunCRUDService;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.pipeline.RunLogManager;
import com.epam.pipeline.manager.pipeline.RunStatusManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.NodeList;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodList;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.FilterWatchListDeletable;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class ScaleDownHandlerTest {

    private static final Long FREE_NODE_RUN_ID = 1L;
    private static final String FREE_NODE_LABEL = String.valueOf(FREE_NODE_RUN_ID);
    private static final Long PENDING_RUN_ID = 2L;
    private static final String CP_CREATE_NEW_NODE = "CP_CREATE_NEW_NODE";
    private static final String CP_CAP_DEDICATED_INSTANCE = "CP_CAP_DEDICATED_INSTANCE";
    private static final String CP_CAP_POOL_ID = "CP_CAP_POOL_ID";

    private final AutoscalerService autoscalerService = mock(AutoscalerService.class);
    private final CloudFacade cloudFacade = mock(CloudFacade.class);
    private final PipelineRunManager pipelineRunManager = mock(PipelineRunManager.class);
    private final KubernetesManager kubernetesManager = mock(KubernetesManager.class);
    private final PipelineRunCRUDService runCRUDService = mock(PipelineRunCRUDService.class);
    private final PreferenceManager preferenceManager = mock(PreferenceManager.class);
    private final KubernetesClient client = mock(KubernetesClient.class);
    private final IAMProfileVerifier iamProfileVerifier = mock(IAMProfileVerifier.class);
    private final ReassignHandler reassignHandler = new ReassignHandler(autoscalerService, cloudFacade,
            pipelineRunManager, new PoolFilterMatcher(Collections.emptyList()), mock(MetadataManager.class),
            iamProfileVerifier, mock(RunStatusManager.class), mock(MessageHelper.class), preferenceManager);

    private final ScaleDownHandler scaleDownHandler = new ScaleDownHandler(autoscalerService, cloudFacade,
            pipelineRunManager, mock(RunLogManager.class), kubernetesManager, runCRUDService, preferenceManager,
            reassignHandler);

    private PipelineRun pendingRun;
    private RunningInstance freeNode;

    /**
     * A free run node matches the pending run and has expired, so it is kept only for the pending run.
     */
    @BeforeEach
    public void setUp() {
        pendingRun = new PipelineRun();
        pendingRun.setId(PENDING_RUN_ID);
        pendingRun.setInstance(new RunInstance());
        pendingRun.setPipelineRunParameters(Collections.emptyList());
        doReturn(pendingRun).when(runCRUDService).loadRunById(PENDING_RUN_ID);
        doReturn(false).when(preferenceManager).getPreference(SystemPreferences.CLUSTER_DISABLE_REASSIGN);

        final PodList pods = new PodList();
        pods.setItems(Collections.singletonList(getPod(PENDING_RUN_ID)));
        doReturn(pods).when(kubernetesManager).getPodList(client);
        doReturn(true).when(kubernetesManager).isPodUnscheduled(any(Pod.class));
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(FREE_NODE_LABEL)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        // the node has reported its readiness, so it is processed as a free node
        doReturn(true).when(kubernetesManager).isNodeAvailable(any(Node.class));

        freeNode = new RunningInstance();
        freeNode.setInstance(new RunInstance());
        doReturn(freeNode).when(autoscalerService).getPreviousRunInstance(FREE_NODE_LABEL, client);
        doReturn(true).when(autoscalerService).requirementsMatch(eq(freeNode), any(InstanceRequest.class));
        doReturn(Optional.empty()).when(autoscalerService).findPool(FREE_NODE_LABEL, client);
        doReturn(true).when(cloudFacade).isNodeExpired(FREE_NODE_RUN_ID);
    }

    @Test
    public void shouldKeepFreeNodeForPendingRunWhichMayGetIt() {
        checkFreeNodes();

        verifyFreeNodeKept();
    }

    @Test
    public void shouldKeepFreeNodeForPendingRunWithNullParameterList() {
        pendingRun.setPipelineRunParameters(null);

        checkFreeNodes();

        verifyFreeNodeKept();
    }

    @Test
    public void shouldNotKeepFreeNodeForPendingRunWithCreateNewNodeParameter() {
        pendingRun.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(CP_CREATE_NEW_NODE, "true")));

        checkFreeNodes();

        verify(cloudFacade).scaleDownNode(FREE_NODE_RUN_ID);
    }

    @Test
    public void shouldNotKeepFreeNodeForPendingRunWithDedicatedInstanceParameter() {
        pendingRun.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(CP_CAP_DEDICATED_INSTANCE, "true")));

        checkFreeNodes();

        verify(cloudFacade).scaleDownNode(FREE_NODE_RUN_ID);
    }

    @Test
    public void shouldNotKeepFreeNodeForPendingRunWithPoolIdParameter() {
        pendingRun.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(CP_CAP_POOL_ID, "1")));

        checkFreeNodes();

        verify(cloudFacade).scaleDownNode(FREE_NODE_RUN_ID);
    }

    /**
     * A node reassigned from a pool to a run keeps its pool label (only RUN_ID_LABEL is relabeled on
     * reassignment), so {@code previousConfiguration.getPool()} still names that pool once it frees up
     * again - and a pending run bound to that same pool may still take it.
     */
    @Test
    public void shouldKeepFreeNodeForPendingRunBoundToTheSamePoolAsAReassignedPoolNode() {
        final NodePool pool = new NodePool();
        pool.setId(1L);
        freeNode.setPool(pool);
        pendingRun.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(CP_CAP_POOL_ID, "1")));

        checkFreeNodes();

        verifyFreeNodeKept();
    }

    @Test
    public void shouldNotKeepFreeNodeForPendingRunBoundToADifferentPoolThanAReassignedPoolNode() {
        final NodePool pool = new NodePool();
        pool.setId(2L);
        freeNode.setPool(pool);
        pendingRun.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(CP_CAP_POOL_ID, "1")));

        checkFreeNodes();

        verify(cloudFacade).scaleDownNode(FREE_NODE_RUN_ID);
    }

    /**
     * A pool's own, still-unassigned free node is matched by instance specs alone
     * ({@code AutoscalerService#requirementsMatch}, which is not pool-aware), so a pending run bound to
     * a *different* pool must not be allowed to claim it - that would both leave a node idle that the
     * run can never be assigned to, and consume the run's own slot in {@code requiredInstances}, risking
     * its actual pool's node being scaled down instead later in the same pass.
     */
    @Test
    public void shouldNotKeepPoolNodeForPendingRunBoundToADifferentPool() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodePool pool = new NodePool();
        pool.setId(5L);
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.of(pool)).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(autoscalerService)
                .requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));
        pendingRun.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(CP_CAP_POOL_ID, "1")));

        checkFreeNodes();

        verify(cloudFacade).scaleDownPoolNode(poolNodeLabel);
    }

    @Test
    public void shouldKeepPoolNodeForPendingRunBoundToTheSamePool() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodePool pool = new NodePool();
        pool.setId(5L);
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.of(pool)).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(autoscalerService)
                .requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));
        pendingRun.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(CP_CAP_POOL_ID, "5")));

        checkFreeNodes();

        verify(cloudFacade, never()).scaleDownPoolNode(anyString());
    }

    @Test
    public void shouldKeepPoolNodeForARunBoundToThePoolThatReassignWouldOtherwiseRefuse() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodePool pool = new NodePool();
        pool.setId(5L);
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.of(pool)).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(autoscalerService)
                .requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));
        doReturn(true).when(iamProfileVerifier).isImageRestricted(pendingRun);
        doReturn(true).when(preferenceManager).getPreference(SystemPreferences.CLUSTER_DISABLE_REASSIGN);
        pendingRun.setPipelineRunParameters(Arrays.asList(
                new PipelineRunParameter(CP_CAP_POOL_ID, "5"),
                new PipelineRunParameter(CP_CREATE_NEW_NODE, "true")));

        checkFreeNodes();

        verify(cloudFacade, never()).scaleDownPoolNode(anyString());
    }

    @Test
    public void shouldKeepPoolNodeForPendingRunWithoutPoolIdParameter() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodePool pool = new NodePool();
        pool.setId(5L);
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.of(pool)).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(autoscalerService)
                .requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));

        checkFreeNodes();

        verify(cloudFacade, never()).scaleDownPoolNode(anyString());
    }

    @Test
    public void shouldNotKeepAShareablePoolsNodeForAPendingRunThatCannotTakeIt() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        mockShareablePoolNode(poolNodeLabel, Collections.singletonList(getNode(poolNodeLabel)));

        checkFreeNodes();

        verify(cloudFacade).scaleDownPoolNode(poolNodeLabel);
    }

    @Test
    public void shouldStillKeepAFreeRunNodeWhenAShareablePoolsNodeMatchedTheSamePendingRun() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        // the pool's node is processed first, so it is the one that would have taken the pending run's request
        mockShareablePoolNode(poolNodeLabel,
                Arrays.asList(getNode(poolNodeLabel), getNode(FREE_NODE_LABEL)));

        checkFreeNodes();

        verify(cloudFacade, never()).scaleDownNode(FREE_NODE_RUN_ID);
    }

    /**
     * {@code scaleDownPoolNodeIfNotRequired} scales down a node of a deleted pool immediately, with no further
     * check at all - the one trigger an occupied node had no protection against before this fix.
     */
    @Test
    public void shouldKeepAnOccupiedPoolNodeWhenItsPoolHasBeenDeleted() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.empty()).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(kubernetesManager).hasActivePodsOnNode(client, poolNodeLabel);

        checkFreeNodes();

        verify(cloudFacade, never()).scaleDownPoolNode(anyString());
    }

    /**
     * The other half of the deleted-pool case: once such a node is idle it still has to be torn down, and this is
     * the only place that ever does it. Routing it to {@code scaleDownRunNodeIfNotRequired} instead would parse
     * its {@code p-} label as a run id and throw, leaving the node in the cluster for good.
     */
    @Test
    public void shouldScaleDownAnIdlePoolNodeWhenItsPoolHasBeenDeleted() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.empty()).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(false).when(kubernetesManager).hasActivePodsOnNode(client, poolNodeLabel);

        checkFreeNodes();

        verify(cloudFacade).scaleDownPoolNode(poolNodeLabel);
    }

    /**
     * A shareable pool is never autoscaled, but its schedule window can still close or its {@code endDate} pass,
     * which {@code NodePool#isActive} treats the same as a pool with no nodes wanted at all - the default
     * {@link #mockShareablePoolNode} pool, whose {@code count} is left at 0.
     */
    @Test
    public void shouldKeepAnOccupiedShareablePoolsNodeWhenItsPoolIsInactive() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        mockShareablePoolNode(poolNodeLabel, Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(true).when(kubernetesManager).hasActivePodsOnNode(client, poolNodeLabel);

        checkFreeNodes();

        verify(cloudFacade, never()).scaleDownPoolNode(anyString());
    }

    @Test
    public void shouldKeepAnOccupiedShareablePoolsNodeWhenItsCountHasBeenLowered() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodePool pool = new NodePool();
        pool.setId(5L);
        pool.setPoolType(NodePoolType.SHAREABLE_NODE);
        pool.setCount(1);
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.of(pool)).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(autoscalerService)
                .requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));
        doReturn(true).when(kubernetesManager).hasActivePodsOnNode(client, poolNodeLabel);
        mockClusterPoolNodeCount(5L, 2);

        checkFreeNodes();

        verify(cloudFacade, never()).scaleDownPoolNode(anyString());
    }

    /**
     * A standard pool's still-free node is the common steady-state case, and must not cost a pod query: its pool,
     * once resolved, is enough on its own to tell the node is not shareable.
     */
    @Test
    public void shouldNotQueryPodsForAStandardPoolsFreeNodeWhosePoolIsKnown() {
        final String poolNodeLabel = AutoscaleContants.NODE_POOL_PREFIX + "5";
        final NodePool pool = new NodePool();
        pool.setId(5L);
        final NodeList nodes = new NodeList();
        nodes.setItems(Collections.singletonList(getNode(poolNodeLabel)));
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.of(pool)).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(autoscalerService)
                .requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));

        checkFreeNodes();

        verify(kubernetesManager, never()).hasActivePodsOnNode(any(), anyString());
    }

    @SuppressWarnings("unchecked")
    private void mockClusterPoolNodeCount(final Long poolId, final int existingNodeCount) {
        final NonNamespaceOperation<Node, NodeList, Resource<Node>> nodes = mock(NonNamespaceOperation.class);
        final FilterWatchListDeletable<Node, NodeList, Resource<Node>> filtered =
                mock(FilterWatchListDeletable.class);
        doReturn(nodes).when(client).nodes();
        doReturn(filtered).when(nodes).withLabel(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(poolId));
        final List<Node> items = new ArrayList<>();
        for (int i = 0; i < existingNodeCount; i++) {
            items.add(new Node());
        }
        doReturn(new NodeList("", items, "", null)).when(filtered).list();
    }

    @Test
    public void shouldNotKeepFreeNodeForPendingWindowsRun() {
        pendingRun.setPlatform(KubernetesConstants.WINDOWS);

        checkFreeNodes();

        verify(cloudFacade).scaleDownNode(FREE_NODE_RUN_ID);
    }

    @Test
    public void shouldNotKeepFreeNodeForPendingRunWithRestrictedImage() {
        doReturn(true).when(iamProfileVerifier).isImageRestricted(pendingRun);

        checkFreeNodes();

        verify(cloudFacade).scaleDownNode(FREE_NODE_RUN_ID);
    }

    @Test
    public void shouldNotKeepFreeNodeForPendingRunWhenReassignIsDisabled() {
        doReturn(true).when(preferenceManager).getPreference(SystemPreferences.CLUSTER_DISABLE_REASSIGN);

        checkFreeNodes();

        verify(cloudFacade).scaleDownNode(FREE_NODE_RUN_ID);
    }

    /**
     * The node is matched with the pending run and kept for it: its expiration is not checked.
     */
    private void verifyFreeNodeKept() {
        verify(autoscalerService).requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));
        verify(cloudFacade, never()).isNodeExpired(anyLong());
        verify(cloudFacade, never()).scaleDownNode(anyLong());
    }

    /** A shareable pool whose node is in the cluster, matching the pending run on everything but its type. */
    private void mockShareablePoolNode(final String poolNodeLabel, final List<Node> clusterNodes) {
        final NodePool pool = new NodePool();
        pool.setId(5L);
        pool.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodeList nodes = new NodeList();
        nodes.setItems(clusterNodes);
        doReturn(nodes).when(kubernetesManager).getAvailableNodes(client);
        doReturn(Optional.of(pool)).when(autoscalerService).findPool(poolNodeLabel, client);
        doReturn(true).when(autoscalerService)
                .requirementsMatch(any(RunningInstance.class), any(InstanceRequest.class));
    }

    private void checkFreeNodes() {
        scaleDownHandler.checkFreeNodes(Collections.emptySet(), client, Collections.emptySet());
    }

    private Pod getPod(final Long runId) {
        final Pod pod = new Pod();
        pod.setMetadata(getMetadata(String.valueOf(runId)));
        return pod;
    }

    private Node getNode(final String runIdLabel) {
        final Node node = new Node();
        node.setMetadata(getMetadata(runIdLabel));
        return node;
    }

    private ObjectMeta getMetadata(final String runIdLabel) {
        final ObjectMeta metadata = new ObjectMeta();
        metadata.setName(runIdLabel);
        metadata.setLabels(Collections.singletonMap(KubernetesConstants.RUN_ID_LABEL, runIdLabel));
        return metadata;
    }
}
