/*
 * Copyright 2021 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.manager.cloud.aws.capacityreservation.AwsCapacityReservationService;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import io.fabric8.kubernetes.api.model.Node;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface NodePoolUtils {

    /**
     * Counts by run label alone, for the callers that have no occupancy to supply. A shareable pool's node is never
     * counted this way - it keeps a run label of its own for life, so it is never among {@code activePodIds} - which
     * is why a caller that must see such a node takes the overload below instead.
     */
    static long determineActiveNodesCount(final List<Node> availableNodes,
                                          final Set<String> activePodIds,
                                          final Long poolId) {
        return determineActiveNodesCount(availableNodes, activePodIds, Collections.emptySet(), poolId);
    }

    static long determineActiveNodesCount(final List<Node> availableNodes,
                                          final Set<String> activePodIds,
                                          final Set<String> occupiedPoolNodeNames,
                                          final Long poolId) {
        return ListUtils.emptyIfNull(availableNodes)
                .stream()
                .filter(currentNode -> {
                    final Map<String, String> labels = MapUtils.emptyIfNull(currentNode.getMetadata().getLabels());
                    final String nodeIdLabel = labels.get(KubernetesConstants.NODE_POOL_ID_LABEL);
                    if (StringUtils.isBlank(nodeIdLabel) || !NumberUtils.isDigits(nodeIdLabel)) {
                        return false;
                    }
                    if (!poolId.equals(Long.parseLong(nodeIdLabel))) {
                        return false;
                    }
                    if (activePodIds.contains(labels.get(KubernetesConstants.RUN_ID_LABEL))) {
                        return true;
                    }
                    return occupiedPoolNodeNames.contains(currentNode.getMetadata().getName());
                })
                .count();
    }

    static Long parsePoolId(final Node node) {
        final String label = MapUtils.emptyIfNull(node.getMetadata().getLabels())
                .get(KubernetesConstants.NODE_POOL_ID_LABEL);
        return NumberUtils.isDigits(label) ? Long.parseLong(label) : null;
    }

    /**
     * Whether the pool's nodes are launched into a capacity reservation: its own launch configuration carries a
     * capacity reservation specification. That is the case for a pool a reservation request backs, while the
     * reservation is scheduled or live - its end takes the specification off again - and for a pool an
     * administrator pointed at a reservation by hand.
     */
    static boolean targetsCapacityReservation(final NodePool pool) {
        return Optional.ofNullable(pool.getAmiConfiguration())
                .map(AMIConfiguration::getAdditionalSpec)
                .map(spec -> spec.containsKey(AwsCapacityReservationService.CAPACITY_RESERVATION_SPECIFICATION))
                .orElse(false);
    }

    /**
     * Whether several runs share one node of this pool. Such a node is never given to a single run: its runs are
     * placed on it by the pool's own {@code pool_id} selector, and it keeps its {@code p-<id>} run label for its
     * whole life.
     */
    static boolean isShareable(final NodePool pool) {
        return pool != null && NodePoolType.SHAREABLE_NODE == pool.getPoolType();
    }
}
