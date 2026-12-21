/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.monitor.monitoring.pool;

import com.epam.pipeline.entity.cluster.ContainerInstance;
import com.epam.pipeline.entity.cluster.ContainerInstanceStatus;
import com.epam.pipeline.entity.cluster.MachineType;
import com.epam.pipeline.entity.cluster.NodeInstance;
import com.epam.pipeline.entity.cluster.PodInstance;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.monitor.rest.CloudPipelineAPIClient;
import com.epam.pipeline.vo.FilterNodesVO;
import com.epam.pipeline.vo.cluster.pool.NodePoolUsage;
import com.epam.pipeline.vo.cluster.pool.PoolLabel;
import com.epam.pipeline.vo.cluster.pool.Requests;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class NodePoolMonitoringServiceTest {

    private static final String ENABLE_PREFERENCE = "monitoring.node.pool.usage.enable";
    private static final String REQUESTS_PREFERENCE = "monitoring.node.pool.request.names";
    private static final Long POOL_ID = 1L;
    private static final String POOL_ID_LABEL = "pool_id";
    private static final String CPU = "cpu";
    private static final String POOL_NODE = "pool-node";
    private static final String GPU_TYPE_LABEL = "nvidia-gpu-type";
    private static final String GPU_TYPE = "h100";
    private static final long NODE_CPU = 8L;
    private static final long RUNNING_POD_CPU = 2L;
    private static final long PENDING_POD_CPU = 1L;

    private final CloudPipelineAPIClient client = mock(CloudPipelineAPIClient.class);
    private final NodePoolMonitoringService service =
            new NodePoolMonitoringService(client, ENABLE_PREFERENCE, REQUESTS_PREFERENCE);

    @BeforeEach
    void setUp() {
        when(client.getBooleanPreference(ENABLE_PREFERENCE)).thenReturn(true);
        when(client.<List<String>>getObjectPreference(REQUESTS_PREFERENCE))
                .thenReturn(Collections.singletonList(CPU));
        when(client.loadRunsByPool(POOL_ID)).thenReturn(Collections.emptyList());
        when(client.filterNodes(any(FilterNodesVO.class), eq(MachineType.KUBE)))
                .thenReturn(Collections.singletonList(node()));
        when(client.filterPods(anyMap())).thenReturn(Arrays.asList(
                pod(POOL_NODE, "Running", ContainerInstanceStatus.RUNNING, RUNNING_POD_CPU),
                pod(null, "Pending", ContainerInstanceStatus.WAITING, PENDING_POD_CPU)));
    }

    @Test
    void shouldCountShareablePoolRunsByPoolIdSelectorOfLaunchConfig() {
        final NodePool pool = pool(NodePoolType.SHAREABLE_NODE);
        pool.setLaunchConfig(launchConfig(POOL_ID_LABEL, POOL_ID.toString()));

        final NodePoolUsage usage = monitor(pool);

        verify(client).filterPods(Collections.singletonMap(POOL_ID_LABEL, POOL_ID.toString()));
        assertEquals(1L, usage.getActiveRunsCount());
        assertEquals(1L, usage.getPendingRunsCount());
        final Requests cpu = usage.getRequestsStats().get(CPU);
        assertEquals(RUNNING_POD_CPU, cpu.getActive());
        assertEquals(PENDING_POD_CPU, cpu.getPending());
        assertEquals(NODE_CPU, cpu.getTotal());
    }

    @Test
    void shouldCountShareablePoolRunsByPinnedSelectorInsteadOfMonitoredLabels() {
        final NodePool pool = pool(NodePoolType.SHAREABLE_NODE);
        pool.setKubeLabels(Collections.singletonMap("env", new PoolLabel("prod", true)));
        pool.setLaunchConfig(launchConfig(GPU_TYPE_LABEL, GPU_TYPE));

        final NodePoolUsage usage = monitor(pool);

        verify(client).filterPods(Collections.singletonMap(GPU_TYPE_LABEL, GPU_TYPE));
        assertEquals(1L, usage.getActiveRunsCount());
    }

    @Test
    void shouldCountShareablePoolRunsByMonitoredLabelsWhenSelectorIsBlank() {
        final NodePool pool = pool(NodePoolType.SHAREABLE_NODE);
        pool.setKubeLabels(Collections.singletonMap(GPU_TYPE_LABEL, new PoolLabel(GPU_TYPE, true)));
        pool.setLaunchConfig(launchConfig(POOL_ID_LABEL, " "));

        final NodePoolUsage usage = monitor(pool);

        verify(client).filterPods(Collections.singletonMap(GPU_TYPE_LABEL, GPU_TYPE));
        assertEquals(1L, usage.getActiveRunsCount());
    }

    @Test
    void shouldCountStandardPoolRunsByMonitoredLabels() {
        final NodePool pool = pool(NodePoolType.STANDARD);
        pool.setKubeLabels(Collections.singletonMap(GPU_TYPE_LABEL, new PoolLabel(GPU_TYPE, true)));

        final NodePoolUsage usage = monitor(pool);

        verify(client).filterPods(Collections.singletonMap(GPU_TYPE_LABEL, GPU_TYPE));
        assertEquals(1L, usage.getActiveRunsCount());
        assertEquals(1L, usage.getPendingRunsCount());
    }

    @Test
    void shouldSkipRunMetricsOfStandardPoolWithoutMonitoredLabels() {
        final NodePool pool = pool(NodePoolType.STANDARD);
        pool.setKubeLabels(Collections.singletonMap(GPU_TYPE_LABEL, new PoolLabel(GPU_TYPE, false)));

        final NodePoolUsage usage = monitor(pool);

        verify(client, never()).filterPods(anyMap());
        assertNull(usage.getActiveRunsCount());
        assertNull(usage.getPendingRunsCount());
        assertNull(usage.getRequestsStats());
    }

    private NodePoolUsage monitor(final NodePool pool) {
        when(client.loadAllNodePools()).thenReturn(Collections.singletonList(pool));
        service.monitor();
        final ArgumentCaptor<List<NodePoolUsage>> captor = ArgumentCaptor.forClass(List.class);
        verify(client).saveNodePoolUsage(captor.capture());
        assertEquals(1, captor.getValue().size());
        return captor.getValue().get(0);
    }

    private static NodePool pool(final NodePoolType type) {
        final NodePool pool = new NodePool();
        pool.setId(POOL_ID);
        pool.setCount(1);
        pool.setPoolType(type);
        return pool;
    }

    private static NodePoolLaunchConfig launchConfig(final String label, final String value) {
        return new NodePoolLaunchConfig(new NodePoolLaunchConfig.KubeAssignPolicy(
                new NodePoolLaunchConfig.Selector(label, value)));
    }

    private static NodeInstance node() {
        final NodeInstance node = new NodeInstance();
        node.setName(POOL_NODE);
        node.setAllocatable(Collections.singletonMap(CPU, String.valueOf(NODE_CPU)));
        return node;
    }

    private static PodInstance pod(final String nodeName, final String phase, final String containerStatus,
                                   final long cpu) {
        final ContainerInstanceStatus status = new ContainerInstanceStatus();
        status.setStatus(containerStatus);
        final ContainerInstance container = new ContainerInstance();
        container.setStatus(status);
        container.setRequests(Collections.singletonMap(CPU, String.valueOf(cpu)));
        final PodInstance pod = new PodInstance();
        pod.setNodeName(nodeName);
        pod.setPhase(phase);
        pod.setContainers(Collections.singletonList(container));
        return pod;
    }
}
