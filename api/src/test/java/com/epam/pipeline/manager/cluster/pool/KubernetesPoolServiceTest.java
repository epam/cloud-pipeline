/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.cluster.pool;

import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.KubernetesManager;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.client.KubernetesClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.epam.pipeline.test.creator.cluster.pool.NodePoolCreatorUtils.getPoolWithoutSchedule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

public class KubernetesPoolServiceTest {

    private static final Long SHAREABLE_POOL_ID = 5L;
    private static final Long STANDARD_POOL_ID = 6L;

    // a spy, not a plain mock: occupiedShareableNodeNames must run for real, calling through to the
    // hasActivePodsOnNode stub below, rather than returning Mockito's default empty collection
    private final KubernetesManager kubernetesManager = spy(new KubernetesManager());
    private final KubernetesClient client = mock(KubernetesClient.class);
    private final KubernetesPoolService kubernetesPoolService = new KubernetesPoolService(kubernetesManager);

    @BeforeEach
    public void setUp() {
        doReturn(client).when(kubernetesManager).getKubernetesClient();
        doReturn(Collections.emptySet()).when(kubernetesManager).getAllPodIds(client);
    }

    @Test
    public void shouldCountAShareablePoolsOccupiedNodeInItsUsage() {
        final NodePool pool = shareablePool();
        final Node occupied = poolNode("node-occupied", SHAREABLE_POOL_ID);
        final Node idle = poolNode("node-idle", SHAREABLE_POOL_ID);
        doReturn(Arrays.asList(occupied, idle)).when(kubernetesManager).getNodes(client);
        doReturn(true).when(kubernetesManager).hasActivePodsOnNode(client, "node-occupied");
        doReturn(false).when(kubernetesManager).hasActivePodsOnNode(client, "node-idle");

        final List<NodePool> result = kubernetesPoolService.attachUsage(Collections.singletonList(pool));

        assertThat(result.get(0).getUsage()).isEqualTo(1L);
    }

    @Test
    public void shouldNotCountAShareablePoolsNodeWithNoRunPodsOnIt() {
        final NodePool pool = shareablePool();
        final Node idle = poolNode("node-idle", SHAREABLE_POOL_ID);
        doReturn(Collections.singletonList(idle)).when(kubernetesManager).getNodes(client);
        doReturn(false).when(kubernetesManager).hasActivePodsOnNode(client, "node-idle");

        final List<NodePool> result = kubernetesPoolService.attachUsage(Collections.singletonList(pool));

        assertThat(result.get(0).getUsage()).isEqualTo(0L);
    }

    /**
     * The steady-state case - a cluster with no shareable pool - must not cost a single extra pod query.
     */
    @Test
    public void shouldNotQueryPodsWhenNoPoolIsShareable() {
        final NodePool pool = getPoolWithoutSchedule(STANDARD_POOL_ID);
        final Node node = poolNode("node-1", STANDARD_POOL_ID);
        doReturn(Collections.singletonList(node)).when(kubernetesManager).getNodes(client);

        kubernetesPoolService.attachUsage(Collections.singletonList(pool));
        kubernetesPoolService.filterFullNodePools(Collections.singletonList(pool));

        verify(kubernetesManager, never()).hasActivePodsOnNode(any(), any());
    }

    /**
     * Having a run on it makes a shareable node occupied, not full - it may still have room for several more - so
     * such a pool is never reported full, and no occupancy is queried to decide that.
     */
    @Test
    public void shouldNeverTellAShareablePoolFullEvenWhenEveryNodeHasARunOnIt() {
        final NodePool pool = shareablePool();
        pool.setMaxSize(1);
        final Node occupied = poolNode("node-occupied", SHAREABLE_POOL_ID);
        doReturn(Collections.singletonList(occupied)).when(kubernetesManager).getNodes(client);

        final List<NodePool> result = kubernetesPoolService.filterFullNodePools(Collections.singletonList(pool));

        assertThat(result).isEmpty();
        verify(kubernetesManager, never()).hasActivePodsOnNode(any(), any());
    }

    @Test
    public void shouldStillTellAStandardPoolFullWhenItsClaimedNodesReachMaxSize() {
        final NodePool pool = getPoolWithoutSchedule(STANDARD_POOL_ID);
        pool.setMaxSize(1);
        final Node claimed = poolNode("node-claimed", STANDARD_POOL_ID);
        claimed.getMetadata().getLabels().put(KubernetesConstants.RUN_ID_LABEL, "42");
        doReturn(Collections.singletonList(claimed)).when(kubernetesManager).getNodes(client);
        doReturn(Collections.singleton("42")).when(kubernetesManager).getAllPodIds(client);

        final List<NodePool> result = kubernetesPoolService.filterFullNodePools(Collections.singletonList(pool));

        assertThat(result).hasSize(1);
    }

    /**
     * A shareable pool can't be autoscaled ({@code NodePoolValidator}), so its own fixture turns
     * {@code getPoolWithoutSchedule}'s default off.
     */
    private NodePool shareablePool() {
        final NodePool pool = getPoolWithoutSchedule(SHAREABLE_POOL_ID);
        pool.setPoolType(NodePoolType.SHAREABLE_NODE);
        pool.setAutoscaled(false);
        return pool;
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
}
