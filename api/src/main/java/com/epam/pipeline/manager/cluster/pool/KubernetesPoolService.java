/*
 * Copyright 2022 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.cluster.pool;

import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.manager.cluster.KubernetesManager;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.client.KubernetesClient;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.ListUtils;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.epam.pipeline.manager.cluster.pool.NodePoolUtils.determineActiveNodesCount;

@Service
@RequiredArgsConstructor
public class KubernetesPoolService {
    private final KubernetesManager kubernetesManager;

    public List<NodePool> filterFullNodePools(final List<NodePool> activePools) {
        try (KubernetesClient kubernetesClient = kubernetesManager.getKubernetesClient()) {
            final List<Node> availableNodes = kubernetesManager.getNodes(kubernetesClient);
            final Set<String> activePodIds = kubernetesManager.getAllPodIds(kubernetesClient);
            return activePools.stream()
                    .filter(pool -> !NodePoolUtils.isShareable(pool))
                    .filter(pool -> isFull(pool, availableNodes, activePodIds))
                    .collect(Collectors.toList());
        }
    }

    public List<NodePool> attachUsage(final List<NodePool> pools) {
        //TODO: This is extremely inefficient for large clusters, fix
        try (KubernetesClient kubernetesClient = kubernetesManager.getKubernetesClient()) {
            final List<Node> availableNodes = kubernetesManager.getNodes(kubernetesClient);
            final Set<String> activePodIds = kubernetesManager.getAllPodIds(kubernetesClient);
            final Set<String> occupiedShareableNodeNames =
                    findOccupiedShareableNodeNames(kubernetesClient, availableNodes, pools);
            pools.forEach(pool -> pool.setUsage(
                    determineActiveNodesCount(availableNodes, activePodIds, occupiedShareableNodeNames,
                            pool.getId())));
            return pools;
        }
    }

    /**
     * The names of a shareable pool's nodes - among {@code pools} - that have a live run pod on them. Such a node
     * keeps a run label of its own for life, so it never appears in {@code activePodIds} the way a standard pool's
     * claimed node does, and its pods have to be looked up by the node they sit on instead. Costs nothing when
     * none of {@code pools} is shareable.
     */
    private Set<String> findOccupiedShareableNodeNames(final KubernetesClient client,
                                                       final List<Node> availableNodes,
                                                       final List<NodePool> pools) {
        final Set<Long> shareablePoolIds = pools.stream()
                .filter(NodePoolUtils::isShareable)
                .map(NodePool::getId)
                .collect(Collectors.toSet());
        if (shareablePoolIds.isEmpty()) {
            return Collections.emptySet();
        }
        return ListUtils.emptyIfNull(availableNodes).stream()
                .filter(node -> shareablePoolIds.contains(NodePoolUtils.parsePoolId(node)))
                .map(node -> node.getMetadata().getName())
                .filter(name -> kubernetesManager.hasActivePodsOnNode(client, name))
                .collect(Collectors.toSet());
    }

    /**
     * A shareable pool is left out above rather than measured here: a node of one counts as occupied as soon as any
     * single run is on it, which says nothing about whether it has room for another. Calling such a pool full would
     * notify about a pool that can still take runs, so fullness is not reported for it at all until it is measured
     * against the capacity its {@code launchConfig} divides a node into.
     */
    private boolean isFull(final NodePool pool, final List<Node> availableNodes, final Set<String> activePodIds) {
        return determineActiveNodesCount(availableNodes, activePodIds, pool.getId())
                >= Optional.ofNullable(pool.getMaxSize()).orElse(pool.getCount());
    }
}
