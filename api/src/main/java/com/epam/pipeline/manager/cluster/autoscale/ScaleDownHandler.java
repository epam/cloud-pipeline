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

package com.epam.pipeline.manager.cluster.autoscale;

import com.epam.pipeline.config.Constants;
import com.epam.pipeline.controller.vo.TagsVO;
import com.epam.pipeline.entity.cloud.CloudInstanceState;
import com.epam.pipeline.entity.cluster.NodeRegionLabels;
import com.epam.pipeline.entity.cluster.pool.InstanceRequest;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.RunningInstance;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunLog;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.KubernetesManager;
import com.epam.pipeline.manager.cluster.pool.NodePoolUtils;
import com.epam.pipeline.manager.pipeline.PipelineRunCRUDService;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.pipeline.RunLogManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.NodeList;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.PodList;
import io.fabric8.kubernetes.client.KubernetesClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@Slf4j
public class ScaleDownHandler {

    private static final DateTimeFormatter DATE_TIME_FORMATTER =
            DateTimeFormatter.ofPattern(Constants.FMT_ISO_LOCAL_DATE);
    private static final Duration FALLBACK_CLUSTER_NODE_UNAVAILABLE_GRACE_PERIOD = Duration.ofMinutes(30);
    private static final String NODE_UNAVAILABLE_TAG = "NODE_UNAVAILABLE";
    private static final String NODE_AVAILABILITY_MONITOR = "NodeAvailabilityMonitor";
    private static final String NODE_UNAVAILABLE_GRACE_PERIOD_MINUTES = "NODE_UNAVAILABLE_GRACE_PERIOD_MINUTES";

    private final AutoscalerService autoscalerService;
    private final CloudFacade cloudFacade;
    private final PipelineRunManager pipelineRunManager;
    private final RunLogManager runLogManager;
    private final KubernetesManager kubernetesManager;
    private final PipelineRunCRUDService runCRUDService;
    private final PreferenceManager preferenceManager;
    private final ReassignHandler reassignHandler;

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void checkFreeNodes(final Set<String> scheduledRuns,
                               final KubernetesClient client,
                               final Set<String> pods) {
        final List<InstanceRequest> requiredInstances = getRequiredInstances(scheduledRuns, client);
        final Duration grace = getUnavailabilityGracePeriod();
        for (Node node : kubernetesManager.getAvailableNodes(client).getItems()) {
            try {
                scaleDownNodeIfFree(scheduledRuns, client, pods, requiredInstances, node, grace);
            } catch (Exception e) {
                log.error("Node {} processing has failed.", getNodeName(node), e);
            }
        }
    }

    private Duration getUnavailabilityGracePeriod() {
        return Optional.of(SystemPreferences.CLUSTER_NODE_UNAVAILABLE_GRACE_PERIOD_MINUTES)
                .map(preferenceManager::getPreference)
                .map(Duration::ofMinutes)
                .orElse(FALLBACK_CLUSTER_NODE_UNAVAILABLE_GRACE_PERIOD);
    }

    private void scaleDownNodeIfFree(final Set<String> scheduledRuns,
                                     final KubernetesClient client,
                                     final Set<String> pods,
                                     final List<InstanceRequest> requiredInstances,
                                     final Node node,
                                     final Duration grace) {
        final String name = getNodeName(node);
        final String label = getNodeLabel(node);

        if (isPaused(node)) {
            log.debug("Skipping paused node {} #{}...", name, label);
            return;
        }

        if (isLocalNode(node)) {
            log.debug("Skipping node {} from local cluster", name);
            return;
        }

        if (isUnavailable(node)) {
            log.debug("Processing unavailable node {} #{}...", name, label);
            processUnavailableNode(client, node, grace);
            return;
        }

        if (!isAvailable(node)) {
            log.debug("Skipping node {} #{} which has not reported its readiness yet...", name, label);
            return;
        }

        if (isRecovered(node)) {
            log.debug("Processing recovered node {} #{}...", name, label);
            processRecoveredNode(node);
        }

        final Optional<NodePool> pool = isPooled(node)
                ? autoscalerService.findPool(label, client)
                : Optional.empty();

        if (isAssigned(node, scheduledRuns, pods, pool, client)) {
            log.debug("Skipping assigned node {} #{}...", name, label);
            return;
        }

        log.debug("Processing unassigned node {} #{}...", name, label);
        scaleDownNode(client, node, requiredInstances, pool);
    }

    private boolean isLocalNode(final Node node) {
        return MapUtils.emptyIfNull(node.getMetadata().getLabels())
                .getOrDefault("cloud_provider", "").equalsIgnoreCase("LOCAL");
    }

    private String getNodeName(final Node node) {
        return node.getMetadata().getName();
    }

    private String getNodeLabel(final Node node) {
        return node.getMetadata().getLabels().get(KubernetesConstants.RUN_ID_LABEL);
    }

    private String getNodeCloudInstanceId(final Node node) {
        return node.getMetadata().getLabels().get(KubernetesConstants.CLOUD_INSTANCE_ID);
    }

    private boolean isPaused(final Node node) {
        return node.getMetadata().getLabels().get(KubernetesConstants.PAUSED_NODE_LABEL) != null;
    }

    private boolean isUnavailable(final Node node) {
        return kubernetesManager.isNodeUnavailable(node);
    }

    private boolean isAvailable(final Node node) {
        return kubernetesManager.isNodeAvailable(node);
    }

    private void processUnavailableNode(final KubernetesClient client, final Node node, final Duration defaultGrace) {
        final LocalDateTime now = DateUtils.nowUTC();
        final LocalDateTime timestamp = kubernetesManager.getReadyTransitionDateTime(node).orElse(now);

        final Optional<PipelineRun> pipelineRun = findRun(node);
        final Duration grace = findNodeUnavailableGraceDuration(pipelineRun, defaultGrace);

        if (now.minus(grace).isBefore(timestamp)) {
            if (isUnavailableNodeLabeled(client, node)) {
                return;
            }
            log.debug("Marking unavailable node {} #{}", getNodeName(node), getNodeLabel(node));
            labelUnavailableNode(node, timestamp);

            pipelineRun.ifPresent(run -> {
                labelUnavailableNodeRun(run, timestamp);
                logUnavailableNodeRun(run, timestamp);
            });

            // check if instance already stopped or preempted/un-spotted and if so - scale down
            if (!isNodeAliveOnCloud(node)) {
                scaleDownUnavailableNode(client, node);
            }

            return;
        }
        scaleDownUnavailableNode(client, node);
    }

    private boolean isUnavailableNodeLabeled(final KubernetesClient client, final Node node) {
        return kubernetesManager.getNodeLabels(client, getNodeName(node))
                .containsKey(KubernetesConstants.UNAVAILABLE_NODE_LABEL);
    }

    private void labelUnavailableNode(final Node node, final LocalDateTime timestamp) {
        kubernetesManager.addNodeLabel(getNodeName(node), KubernetesConstants.UNAVAILABLE_NODE_LABEL,
                KubernetesConstants.KUBE_LABEL_DATE_FORMATTER.format(timestamp));
    }

    private void labelUnavailableNodeRun(final PipelineRun run, final LocalDateTime timestamp) {
        final Map<String, String> tags = new HashMap<>();
        tags.put(NODE_UNAVAILABLE_TAG, KubernetesConstants.TRUE_LABEL_VALUE);
        getTimestampTag(NODE_UNAVAILABLE_TAG).ifPresent(tag -> tags.put(tag, DATE_TIME_FORMATTER.format(timestamp)));
        pipelineRunManager.updateTags(run.getId(), new TagsVO(tags), false);
    }

    private void logUnavailableNodeRun(final PipelineRun run, final LocalDateTime timestamp) {
        log(run, String.format("Node %s has been unavailable since %s", run.getInstance().getNodeId(),
                DATE_TIME_FORMATTER.format(timestamp)));
    }

    private void log(final PipelineRun run, final String text) {
        runLogManager.saveLog(RunLog.builder()
                .date(DateUtils.now())
                .runId(run.getId())
                .instance(run.getPodId())
                .status(TaskStatus.RUNNING)
                .taskName(NODE_AVAILABILITY_MONITOR)
                .logText(text)
                .build());
    }

    private boolean isNodeAliveOnCloud(final Node node) {
        final String instanceId = getNodeCloudInstanceId(node);
        final String label = getNodeLabel(node);
        final CloudInstanceState state;
        if (isPooled(node)) {
            final NodeRegionLabels cloudRegion = kubernetesManager.getNodeRegion(label);
            state = cloudFacade.getInstanceState(cloudRegion, instanceId);
        } else {
            final Long runId = Long.parseLong(label);
            state = cloudFacade.getInstanceState(runId);
        }
        log.debug("Check if unavailable node {} is alive. Termination state: {}", instanceId, state);
        return state == CloudInstanceState.RUNNING;
    }

    private void scaleDownUnavailableNode(final KubernetesClient client, final Node node) {
        if (isPooled(node)) {
            scaleDownUnavailablePoolNode(node);
        } else {
            scaleDownUnavailableRunNode(client, node);
        }
    }

    private void scaleDownUnavailablePoolNode(final Node node) {
        final String name = getNodeName(node);
        final String label = getNodeLabel(node);
        log.debug("Scaling down unavailable pool node {} #{}.", name, label);
        cloudFacade.scaleDownPoolNode(label);
    }

    private void scaleDownUnavailableRunNode(final KubernetesClient client, final Node node) {
        final String name = getNodeName(node);
        final String label = getNodeLabel(node);
        final Long runId = Long.parseLong(label);
        if (autoscalerService.getPreviousRunInstance(label, client) != null) {
            log.debug("Failing run of unavailable node {} #{}.", name, label);
            pipelineRunManager.updatePipelineStatusIfNotFinal(runId, TaskStatus.FAILURE);
            updatePodStatus(node, runId);
        }
        log.debug("Scaling down unavailable node {} #{}.", name, label);
        cloudFacade.scaleDownNode(runId);
    }

    private boolean isPooled(final Node node) {
        return getNodeLabel(node).startsWith(AutoscaleContants.NODE_POOL_PREFIX);
    }

    private boolean isRecovered(final Node node) {
        return getLabels(node).containsKey(KubernetesConstants.UNAVAILABLE_NODE_LABEL);
    }

    private Map<String, String> getLabels(final Node node) {
        return Optional.ofNullable(node)
                .map(Node::getMetadata)
                .map(ObjectMeta::getLabels)
                .orElseGet(Collections::emptyMap);
    }

    private void processRecoveredNode(final Node node) {
        final LocalDateTime now = DateUtils.nowUTC();
        final LocalDateTime timestamp = kubernetesManager.getReadyTransitionDateTime(node).orElse(now);
        log.debug("Marking recovered node {} #{}", getNodeName(node), getNodeLabel(node));
        labelRecoveredNode(node);
        findRun(node).ifPresent(run -> {
            labelRecoveredNodeRun(run);
            logRecoveredNodeRun(run, timestamp);
        });
    }

    private void labelRecoveredNode(final Node node) {
        kubernetesManager.removeNodeLabel(getNodeName(node), KubernetesConstants.UNAVAILABLE_NODE_LABEL);
    }

    private void labelRecoveredNodeRun(final PipelineRun run) {
        final Map<String, String> tags = MapUtils.emptyIfNull(run.getTags());
        tags.remove(NODE_UNAVAILABLE_TAG);
        getTimestampTag(NODE_UNAVAILABLE_TAG).ifPresent(tags::remove);
        pipelineRunManager.updateTags(run.getId(), new TagsVO(tags), true);
    }

    private void logRecoveredNodeRun(final PipelineRun run, final LocalDateTime timestamp) {
        log(run, String.format("Node %s has been available since %s", run.getInstance().getNodeId(),
                DATE_TIME_FORMATTER.format(timestamp)));
    }

    private Optional<PipelineRun> findRun(final Node node) {
        return Optional.ofNullable(getNodeLabel(node))
                .map(NumberUtils::toLong)
                .filter(runId -> runId > 0)
                .flatMap(pipelineRunManager::findRun);
    }

    private boolean isAssigned(final Node node, final Set<String> runs, final Set<String> pods,
                               final Optional<NodePool> pool, final KubernetesClient client) {
        final String label = getNodeLabel(node);
        if (runs.contains(label) || pods.contains(label)) {
            return true;
        }
        // an empty pool here can also mean a deleted one, not only "not pooled" - that falls through to the
        // query too, same as a shareable pool
        if (!isPooled(node) || pool.filter(found -> !NodePoolUtils.isShareable(found)).isPresent()) {
            return false;
        }
        // a pool node is never seen by runs/pods, which are keyed by a run's own label; query its pods instead,
        // unless it is a standard pool's free node - the common case, which must not cost a query
        return kubernetesManager.hasActivePodsOnNode(client, getNodeName(node));
    }

    private void scaleDownNode(final KubernetesClient client, final Node node,
                               final List<InstanceRequest> requiredInstances, final Optional<NodePool> pool) {
        if (isPooled(node)) {
            scaleDownPoolNodeIfNotRequired(client, node, requiredInstances, pool);
        } else {
            scaleDownRunNodeIfNotRequired(client, node, requiredInstances);
        }
    }

    private void scaleDownPoolNodeIfNotRequired(final KubernetesClient client, final Node node,
                                                final List<InstanceRequest> requiredInstances,
                                                final Optional<NodePool> pool) {
        final String nodeLabel = getNodeLabel(node);

        if (!pool.isPresent()) {
            log.debug("Scaling down pool node {} for a deleted pool.", nodeLabel);
            cloudFacade.scaleDownPoolNode(nodeLabel);
            return;
        }
        final NodePool nodePool = pool.get();
        final RunningInstance poolInstance = nodePool.toRunningInstance();
        final Optional<InstanceRequest> matchingPipeline = requiredInstances.stream()
                .filter(instance -> isEligibleForNode(instance, poolInstance))
                .filter(instance -> autoscalerService.requirementsMatch(poolInstance, instance))
                .findFirst();
        if (matchingPipeline.isPresent()) {
            requiredInstances.remove(matchingPipeline.get());
            log.debug("Leaving node {} free since it possibly matches a pending run.", nodeLabel);
        } else if (matchesActivePool(nodePool, client)) {
            log.debug("Leaving {} node in cluster as it matches an active pool.", nodePool);
        } else {
            log.debug("Scaling down pool node {}.", nodeLabel);
            cloudFacade.scaleDownPoolNode(nodeLabel);
        }
    }

    private void scaleDownRunNodeIfNotRequired(final KubernetesClient client, final Node node,
                                               final List<InstanceRequest> requiredInstances) {
        final String nodeLabel = getNodeLabel(node);
        final Long currentRunId = Long.parseLong(nodeLabel);
        final RunningInstance previousConfiguration = autoscalerService.getPreviousRunInstance(nodeLabel, client);

        if (previousConfiguration == null) {
            log.debug("Scaling down {} node for deleted pipeline.", nodeLabel);
            cloudFacade.scaleDownNode(currentRunId);
            return;
        }
        if (KubernetesConstants.WINDOWS.equalsIgnoreCase(previousConfiguration.getInstance().getNodePlatform())) {
            log.debug("Scaling down node {} for finished Windows-based pipeline.", nodeLabel);
            cloudFacade.scaleDownNode(currentRunId);
            return;
        }

        // A run bound to a node pool with CP_CAP_POOL_ID may only ever take that pool's own free node
        // (ReassignHandler.attemptReassign enforces this). This node is of that pool too when it is a
        // pool node reassigned to a previous run: reassignment does not touch pool_id, so it (and so
        // previousConfiguration.getPool()) still names the pool the node belongs to.
        final Optional<InstanceRequest> matchingPipeline = requiredInstances.stream()
                .filter(instance -> isEligibleForNode(instance, previousConfiguration))
                .filter(instance -> autoscalerService
                        .requirementsMatch(previousConfiguration, instance))
                .findFirst();
        if (matchingPipeline.isPresent()) {
            requiredInstances.remove(matchingPipeline.get());
            log.debug("Leaving node {} free since it possibly matches a pending run.", nodeLabel);
        } else if (matchesActivePool(nodeLabel, client)) {
            log.debug("Leaving {} node in cluster as it matches active schedule.", nodeLabel);
        } else {
            if (cloudFacade.isNodeExpired(currentRunId)) {
                log.debug("Scaling down expired node {}.", nodeLabel);
                cloudFacade.scaleDownNode(currentRunId);
            } else {
                log.debug("Leaving node {} free.", nodeLabel);
            }
        }
    }

    /**
     * A request bound to a node pool is eligible for this node only when the node is that pool's own -
     * never a node with no pool, and never another pool's. An unbound request is eligible for any node.
     * Shared by {@link #scaleDownRunNodeIfNotRequired} (a plain node, or a pool node reassigned to a run
     * and so still labeled with its pool) and {@link #scaleDownPoolNodeIfNotRequired} (a pool's own,
     * still-unassigned node) - both pass a {@link RunningInstance} whose {@link RunningInstance#getPool()}
     * names the pool the node actually belongs to, or {@code null} for a node with none.
     *
     * <p>A shareable pool's node is eligible for no request at all: no run is ever given such a node by the
     * autoscaler - its runs are placed on it by the pool's own selector - so keeping it for a pending run
     * would take that run's request out of {@code requiredInstances} and let a free node the run really
     * could have taken be scaled down as not required.
     */
    private boolean isEligibleForNode(final InstanceRequest instance, final RunningInstance node) {
        if (NodePoolUtils.isShareable(node.getPool())) {
            return false;
        }
        final Long requiredPoolId = instance.getRequiredPoolId();
        if (requiredPoolId == null) {
            return true;
        }
        return Optional.ofNullable(node.getPool())
                .map(NodePool::getId)
                .filter(requiredPoolId::equals)
                .isPresent();
    }

    private boolean matchesActivePool(final String nodeLabel,
                                      final KubernetesClient client) {
        return autoscalerService.findPool(nodeLabel, client)
                .map(node -> matchesActivePool(node, client))
                .orElse(false);
    }

    private boolean matchesActivePool(final NodePool nodePool,
                                      final KubernetesClient client) {
        if (!nodePool.isActive(DateUtils.nowUTC())) {
            return false;
        }
        final NodeList nodes = client.nodes()
                .withLabel(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(nodePool.getId()))
                .list();
        return nodes.getItems().size() <= nodePool.getCount();
    }

    private void updatePodStatus(final Node node, final Long id) {
        try {
            log.debug("Trying to update pod {} status ", id);
            final PipelineRun run = runCRUDService.loadRunById(id);
            final String currentStatus = run.getPodStatus() == null ? "" : run.getPodStatus();
            final String status = kubernetesManager.updateStatusWithNodeConditions(
                    new StringBuilder(currentStatus), node);
            if (!status.isEmpty() && !currentStatus.equals(status)) {
                pipelineRunManager.updatePodStatus(id, status);
            }
        } catch (IllegalArgumentException e) {
            log.debug(e.getMessage(), e);
        }
    }

    /**
     * Collects the instances of the pending runs that a free node can be kept for.
     * A pending run that may not get a free node is left out: it will never take one.
     *
     * <p>A run bound to a node pool with {@code CP_CAP_POOL_ID} is included, but its request carries
     * {@link InstanceRequest#getRequiredPoolId()}: only that pool's own free nodes may take it, so
     * neither {@link #scaleDownRunNodeIfNotRequired} nor {@link #scaleDownPoolNodeIfNotRequired} may
     * match it against a node of no pool or another pool - see {@link #isEligibleForNode}.
     */
    private List<InstanceRequest> getRequiredInstances(
            final Set<String> scheduledRuns,
            final KubernetesClient client) {
        final PodList podList = kubernetesManager.getPodList(client);
        return ListUtils.emptyIfNull(podList.getItems())
                .stream()
                .filter(kubernetesManager::isPodUnscheduled)
                .map(pod -> pod.getMetadata().getLabels().get(KubernetesConstants.RUN_ID_LABEL))
                .filter(runId -> !scheduledRuns.contains(runId))
                .map(runId -> runCRUDService.loadRunById(Long.parseLong(runId)))
                .filter(reassignHandler::isReassignAllowed)
                .map(pipelineRun -> {
                    final InstanceRequest instanceRequest = new InstanceRequest();
                    instanceRequest.setRequestedImage(pipelineRun.getActualDockerImage());
                    instanceRequest.setInstance(autoscalerService.fillInstance(pipelineRun.getInstance()));
                    instanceRequest.setRequiredPoolId(pipelineRun.getRequiredPoolId().orElse(null));
                    return instanceRequest;
                })
                .collect(Collectors.toList());
    }

    private Optional<String> getTimestampTag(final String name) {
        return Optional.of(SystemPreferences.SYSTEM_RUN_TAG_DATE_SUFFIX)
                .map(preferenceManager::getPreference)
                .filter(StringUtils::isNotEmpty)
                .map(suffix -> name + suffix);
    }

    private Duration findNodeUnavailableGraceDuration(final Optional<PipelineRun> pipelineRun,
                                                      final Duration defaultDuration) {
        return pipelineRun
                .map(run -> MapUtils.emptyIfNull(run.getEnvVars()).get(NODE_UNAVAILABLE_GRACE_PERIOD_MINUTES))
                .filter(StringUtils::isNotBlank)
                .filter(StringUtils::isNumeric)
                .map(NumberUtils::toInt)
                .filter(intValue -> intValue >= 0)
                .map(Duration::ofMinutes)
                .orElse(defaultDuration);
    }
}
