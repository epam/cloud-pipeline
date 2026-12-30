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

import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.manager.cloud.aws.capacityreservation.AwsCapacityReservationService;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NodePoolUtilsTest {

    @Test
    public void shouldTellAPoolWhoseLaunchConfigurationTargetsAReservation() {
        assertTrue(NodePoolUtils.targetsCapacityReservation(poolWithSpec(Collections.singletonMap(
                AwsCapacityReservationService.CAPACITY_RESERVATION_SPECIFICATION, Collections.emptyMap()))));
    }

    @Test
    public void shouldNotTellAPoolWhoseSpecificationIsAboutSomethingElse() {
        assertFalse(NodePoolUtils.targetsCapacityReservation(poolWithSpec(Collections.singletonMap(
                "IamInstanceProfile", Collections.emptyMap()))));
    }

    @Test
    public void shouldNotTellAPoolWithNoSpecificationOrNoLaunchConfiguration() {
        assertFalse(NodePoolUtils.targetsCapacityReservation(poolWithSpec(null)));
        assertFalse(NodePoolUtils.targetsCapacityReservation(new NodePool()));
    }

    @Test
    public void shouldTellAShareablePool() {
        final NodePool pool = new NodePool();
        pool.setPoolType(NodePoolType.SHAREABLE_NODE);

        assertTrue(NodePoolUtils.isShareable(pool));
    }

    @Test
    public void shouldNotTellAPoolOfAnotherTypeOrNoPoolAtAll() {
        final NodePool standard = new NodePool();
        standard.setPoolType(NodePoolType.STANDARD);

        assertFalse(NodePoolUtils.isShareable(standard));
        assertFalse(NodePoolUtils.isShareable(new NodePool()));
        assertFalse(NodePoolUtils.isShareable(null));
    }

    private NodePool poolWithSpec(final Map<String, Object> additionalSpec) {
        final AMIConfiguration amiConfiguration = new AMIConfiguration();
        amiConfiguration.setAdditionalSpec(additionalSpec);
        final NodePool pool = new NodePool();
        pool.setAmiConfiguration(amiConfiguration);
        return pool;
    }

    @Test
    public void shouldCountANodeActiveByItsOwnRunIdAmongActivePodIds() {
        final Node node = poolNode("node-1", 1L, "42");

        final long count = NodePoolUtils.determineActiveNodesCount(Collections.singletonList(node),
                Collections.singleton("42"), Collections.emptySet(), 1L);

        assertEquals(1L, count);
    }

    /**
     * A shareable pool's node keeps its own {@code p-<id>} runid label for life, so its runs' pods never match it
     * through {@code activePodIds} - only through the node's own name, in {@code occupiedPoolNodeNames}.
     */
    @Test
    public void shouldCountAPoolNodeActiveByItsOwnNameWhenItsRunIdNeverMatches() {
        final Node node = poolNode("node-1", 5L, "p-5");

        final long count = NodePoolUtils.determineActiveNodesCount(Collections.singletonList(node),
                Collections.emptySet(), Collections.singleton("node-1"), 5L);

        assertEquals(1L, count);
    }

    @Test
    public void shouldNotCountANodeOfAnotherPoolEvenWhenOccupied() {
        final Node node = poolNode("node-1", 5L, "p-5");

        final long count = NodePoolUtils.determineActiveNodesCount(Collections.singletonList(node),
                Collections.emptySet(), Collections.singleton("node-1"), 6L);

        assertEquals(0L, count);
    }

    @Test
    public void shouldNotCountAnIdleNodeOfTheMatchingPool() {
        final Node node = poolNode("node-1", 5L, "p-5");

        final long count = NodePoolUtils.determineActiveNodesCount(Collections.singletonList(node),
                Collections.emptySet(), Collections.emptySet(), 5L);

        assertEquals(0L, count);
    }

    /**
     * A non-numeric {@code pool_id} label used to reach {@code Long.parseLong} and throw, failing the whole
     * pool-autoscaler tick: the blank-or-non-digit guard read {@code &&} where {@code ||} was meant.
     */
    @Test
    public void shouldIgnoreANodeWithANonNumericPoolIdLabelInsteadOfThrowing() {
        final Node node = poolNode("node-1", null, "p-5");
        node.getMetadata().getLabels().put(KubernetesConstants.NODE_POOL_ID_LABEL, "abc");

        final long count = NodePoolUtils.determineActiveNodesCount(Collections.singletonList(node),
                Collections.emptySet(), Collections.singleton("node-1"), 5L);

        assertEquals(0L, count);
    }

    @Test
    public void shouldIgnoreANodeWithNoPoolIdLabelAtAll() {
        final Node node = new Node();
        final ObjectMeta metadata = new ObjectMeta();
        metadata.setName("node-1");
        metadata.setLabels(new HashMap<>());
        node.setMetadata(metadata);

        final long count = NodePoolUtils.determineActiveNodesCount(Collections.singletonList(node),
                Collections.emptySet(), Collections.singleton("node-1"), 5L);

        assertEquals(0L, count);
    }

    /**
     * The overload for callers with no occupancy to supply: it still counts a node by its own run id, and counts no
     * node by its name - so a shareable pool's node, whose label never matches, is not counted at all.
     */
    @Test
    public void shouldCountOnlyByRunIdWhenCalledWithoutOccupiedNodeNames() {
        final Node byRunId = poolNode("node-1", 5L, "42");
        final Node byNameOnly = poolNode("node-2", 5L, "p-5");

        final long count = NodePoolUtils.determineActiveNodesCount(Arrays.asList(byRunId, byNameOnly),
                Collections.singleton("42"), 5L);

        assertEquals(1L, count);
    }

    @Test
    public void shouldCountEachOccupiedNodeOfTheSamePoolOnce() {
        final Node first = poolNode("node-1", 5L, "p-5");
        final Node second = poolNode("node-2", 5L, "p-5");

        final long count = NodePoolUtils.determineActiveNodesCount(Arrays.asList(first, second),
                Collections.emptySet(), new HashSet<>(Arrays.asList("node-1", "node-2")), 5L);

        assertEquals(2L, count);
    }

    private Node poolNode(final String name, final Long poolId, final String runIdLabel) {
        final Map<String, String> labels = new HashMap<>();
        if (poolId != null) {
            labels.put(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(poolId));
        }
        labels.put(KubernetesConstants.RUN_ID_LABEL, runIdLabel);
        final ObjectMeta metadata = new ObjectMeta();
        metadata.setName(name);
        metadata.setLabels(labels);
        final Node node = new Node();
        node.setMetadata(metadata);
        return node;
    }
}
