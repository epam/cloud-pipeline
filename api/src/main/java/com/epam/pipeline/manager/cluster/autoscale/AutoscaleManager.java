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

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.vo.TagsVO;
import com.epam.pipeline.entity.BaseEntity;
import com.epam.pipeline.entity.cluster.pool.InstanceRequest;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.pipeline.run.parameter.PipelineRunParameter;
import com.epam.pipeline.entity.pipeline.run.parameter.RuntimeParameter;
import com.epam.pipeline.entity.pipeline.run.parameter.RuntimeParameterType;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.exception.CmdExecutionException;
import com.epam.pipeline.exception.git.GitClientException;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.KubernetesManager;
import com.epam.pipeline.manager.cluster.NodesManager;
import com.epam.pipeline.manager.cluster.cleaner.RunCleaner;
import com.epam.pipeline.manager.cluster.pool.NodePoolManager;
import com.epam.pipeline.manager.metadata.MetadataManager;
import com.epam.pipeline.manager.parallel.ParallelExecutorService;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.pipeline.RunRegionShiftHandler;
import com.epam.pipeline.manager.pipeline.RunStatusManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.scheduling.AbstractSchedulingManager;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.ConfigBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientException;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.SchedulerLock;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;


import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import static com.epam.pipeline.manager.cluster.autoscale.AutoscaleContants.CP_NODEUP_RETRY_COUNT;
import static com.epam.pipeline.manager.cluster.autoscale.AutoscaleContants.NODEUP_INSUFFICIENT_CAPACITY_EXIT_CODE;
import static com.epam.pipeline.manager.cluster.autoscale.AutoscaleContants.NODEUP_LIMIT_EXCEEDED_EXIT_CODE;
import static com.epam.pipeline.manager.cluster.autoscale.AutoscaleContants.NODEUP_SPOT_FAILED_EXIT_CODE;
import static com.epam.pipeline.manager.cluster.autoscale.AutoscaleContants.NODE_LOCAL_PREFIX;
import static com.epam.pipeline.manager.cluster.autoscale.AutoscaleContants.NODE_POOL_PREFIX;

@Service
@Slf4j
@ConditionalOnProperty(value = "cluster.disable.autoscaling", matchIfMissing = true, havingValue = "false")
@SuppressWarnings("PMD.AvoidCatchingGenericException")
public class AutoscaleManager extends AbstractSchedulingManager implements InitializingBean {
    private final AutoscaleManagerCore core;

    @Autowired
    public AutoscaleManager(final AutoscaleManagerCore core) {
        this.core = core;
    }

    @Override
    public void afterPropertiesSet() {
        if (preferenceManager.getPreference(SystemPreferences.CLUSTER_ENABLE_AUTOSCALING)) {
            scheduleFixedDelaySecured(core::runAutoscaling, SystemPreferences.CLUSTER_AUTOSCALE_RATE,
                    "Autoscaling job");
        }
    }

    @Component
    static class AutoscaleManagerCore {
        private static final String NODE_PENDING_TAG = "NODE_PENDING";
        private static final String POOL_PENDING_TAG = "POOL_PENDING";

        private final PipelineRunManager pipelineRunManager;
        private final ParallelExecutorService executorService;
        private final AutoscalerService autoscalerService;
        private final NodesManager nodesManager;
        private final KubernetesManager kubernetesManager;
        private final CloudFacade cloudFacade;
        private final PreferenceManager preferenceManager;
        private final String kubeNamespace;
        private final NodePoolManager nodePoolManager;
        private final ReassignHandler reassignHandler;
        private final ScaleDownHandler scaleDownHandler;
        private final List<RunCleaner> runCleaners;
        private final PoolAutoscaler poolAutoscaler;
        private final RunRegionShiftHandler runRegionShiftHandler;
        private final MetadataManager metadataManager;
        private final MessageHelper messageHelper;
        private final String haDeployEnabled;
        private final Set<Long> nodeUpTaskInProgress = ConcurrentHashMap.newKeySet();
        private final Map<Long, Integer> nodeUpAttempts = new ConcurrentHashMap<>();
        private final Map<Long, Integer> spotNodeUpAttempts = new ConcurrentHashMap<>();
        private final Map<Long, Integer> poolNodeUpTaskInProgress = new ConcurrentHashMap<>();
        private final Map<Long, Integer> lostRunIds = new ConcurrentHashMap<>();
        private final RunStatusManager runStatusManager;

        @Autowired
        AutoscaleManagerCore(final PipelineRunManager pipelineRunManager,
                             final ParallelExecutorService executorService,
                             final AutoscalerService autoscalerService,
                             final NodesManager nodesManager,
                             final KubernetesManager kubernetesManager,
                             final PreferenceManager preferenceManager,
                             final @Value("${kube.namespace:default}") String kubeNamespace,
                             final CloudFacade cloudFacade,
                             final NodePoolManager nodePoolManager,
                             final ReassignHandler reassignHandler,
                             final ScaleDownHandler scaleDownHandler,
                             final List<RunCleaner> runCleaners,
                             final PoolAutoscaler poolAutoscaler,
                             final RunRegionShiftHandler runRegionShiftHandler,
                             final MetadataManager metadataManager,
                             final MessageHelper messageHelper,
                             final @Value("${ha.deploy.enabled:false}") String haDeployEnabled,
                             final RunStatusManager runStatusManager) {
            this.pipelineRunManager = pipelineRunManager;
            this.executorService = executorService;
            this.autoscalerService = autoscalerService;
            this.nodesManager = nodesManager;
            this.kubernetesManager = kubernetesManager;
            this.cloudFacade = cloudFacade;
            this.kubeNamespace = kubeNamespace;
            this.preferenceManager = preferenceManager;
            this.nodePoolManager = nodePoolManager;
            this.reassignHandler = reassignHandler;
            this.scaleDownHandler = scaleDownHandler;
            this.runCleaners = runCleaners;
            this.poolAutoscaler = poolAutoscaler;
            this.runRegionShiftHandler = runRegionShiftHandler;
            this.metadataManager = metadataManager;
            this.messageHelper = messageHelper;
            this.haDeployEnabled = haDeployEnabled;
            this.runStatusManager = runStatusManager;
        }

        @SchedulerLock(name = "AutoscaleManager_runAutoscaling", lockAtMostForString = "PT10M")
        public void runAutoscaling() {
            log.debug("Starting autoscaling job.");
            Config config = new ConfigBuilder().build();
            Set<String> scheduledRuns = new HashSet<>();

            Boolean disableReassign = preferenceManager.getPreference(SystemPreferences.CLUSTER_DISABLE_REASSIGN);
            Integer maxClusterSize = preferenceManager.getPreference(SystemPreferences.CLUSTER_MAX_SIZE);
            Integer nodeUpRetryCount = preferenceManager.getPreference(SystemPreferences.CLUSTER_NODEUP_RETRY_COUNT);
            Boolean killNotMatchingNodes = preferenceManager.getPreference(
                    SystemPreferences.CLUSTER_KILL_NOT_MATCHING_NODES);
            int maxNodeUpThreads = preferenceManager.getPreference(SystemPreferences.CLUSTER_NODEUP_MAX_THREADS);
            int spotMaxAttempts = preferenceManager.getPreference(SystemPreferences.CLUSTER_SPOT_MAX_ATTEMPTS);
            Map<String, RuntimeParameter> parametersMapping = preferenceManager
                    .getPreference(SystemPreferences.CLUSTER_RUN_PARAMETERS_MAPPING);
            Boolean randomScheduling = preferenceManager.getPreference(SystemPreferences.CLUSTER_RANDOM_SCHEDULING);


            try (KubernetesClient client = kubernetesManager.getKubernetesClient(config)) {
                Set<String> nodes = kubernetesManager.getSchedulableNodesIds(client);
                checkPendingPods(scheduledRuns, client, nodes, disableReassign, maxClusterSize, nodeUpRetryCount,
                        killNotMatchingNodes, maxNodeUpThreads, spotMaxAttempts, parametersMapping,
                        randomScheduling);
                Set<String> pods = kubernetesManager.getAllPodIds(client);
                scaleDownHandler.checkFreeNodes(scheduledRuns, client, pods);
                checkPoolNodes(client, maxNodeUpThreads);
                int clusterSize = kubernetesManager.getAvailableNodes(client).getItems().size();
                int nodeUpTasksSize = nodeUpTaskInProgress.size() + getPoolNodeUpTasksCount();

                log.debug(
                        "Finished autoscaling job. Minimum cluster size {}. Maximum cluster size {}. "
                                + "Current cluster size {}. Nodeup tasks in progress: {}. Total size: {}.",
                        preferenceManager.getPreference(SystemPreferences.CLUSTER_MIN_SIZE),
                        preferenceManager.getPreference(SystemPreferences.CLUSTER_MAX_SIZE),
                        clusterSize,
                        nodeUpTasksSize,
                        clusterSize + nodeUpTasksSize);
                log.debug("Current retry queue size: {}.", nodeUpAttempts.size());
                log.debug("Current pool instance queue: {}.", poolNodeUpTaskInProgress);
                log.debug("Current lost runs queue: {}.", lostRunIds);
            } catch (KubernetesClientException e) {
                log.error(e.getMessage(), e);
            }
            poolAutoscaler.adjustPoolSizes();
        }

        private void checkPendingPods(Set<String> scheduledRuns,
                                      KubernetesClient client,
                                      Set<String> nodes,
                                      Boolean disableReassign,
                                      Integer maxClusterSize,
                                      Integer nodeUpRetryCount,
                                      Boolean killNotMatchingNodes,
                                      int maxNodeUpThreads,
                                      int spotMaxAttempts,
                                      Map<String, RuntimeParameter> parametersMapping,
                                      Boolean randomScheduling) {
            List<CompletableFuture<Void>> tasks = new ArrayList<>();
            List<Pod> pods = new ArrayList<>(kubernetesManager.getPodList(client)
                    .getItems());
            List<Pod> orderedPipelines = getOrderedPipelines(pods, client, randomScheduling);
            Set<String> allPods = kubernetesManager.convertKubeItemsToRunIdSet(pods);
            Set<String> reassignedNodes = new HashSet<>();
            int nodeCount = kubernetesManager.getAvailableNodes(client).getItems().size();
            orderedPipelines.forEach(pod -> {
                if (kubernetesManager.isPodUnscheduled(pod)) {
                    processPod(pod, client, scheduledRuns, tasks, allPods, nodes,
                            reassignedNodes, disableReassign, maxClusterSize, nodeUpRetryCount,
                            killNotMatchingNodes, maxNodeUpThreads, spotMaxAttempts, parametersMapping,
                            nodeCount);
                }
            });
            if (!tasks.isEmpty()) {
                log.debug("Created {} nodeup tasks.", tasks.size());
            }
            log.debug("In progress {} nodeup tasks.", nodeUpTaskInProgress.size());
        }

        private void checkPoolNodes(final KubernetesClient client,
                                    final int maxNodeUpThreads) {
            final List<NodePool> activePools = nodePoolManager.getActivePools();
            if (CollectionUtils.isEmpty(activePools)) {
                return;
            }
            final List<Node> currentNodes = ListUtils.emptyIfNull(kubernetesManager.getAvailableNodes(client)
                    .getItems());
            activePools.forEach(pool -> {
                final Integer activeTasks = poolNodeUpTaskInProgress.getOrDefault(pool.getId(), 0);
                log.debug("{} instance(s) are already created for pool {}.", activeTasks, pool);
                if (activeTasks >= pool.getCount()) {
                    return;
                }
                final long matchingNodeCount = currentNodes.stream().filter(currentNode -> {
                    final String nodeIdLabel = MapUtils.emptyIfNull(currentNode.getMetadata().getLabels())
                            .get(KubernetesConstants.NODE_POOL_ID_LABEL);
                    return StringUtils.isNotBlank(nodeIdLabel) && NumberUtils.isDigits(nodeIdLabel) &&
                            pool.getId().equals(Long.parseLong(nodeIdLabel));
                }).count();
                log.debug("Found {} existing instances matching {}.", matchingNodeCount, pool);
                final long totalCount = activeTasks + matchingNodeCount;
                if (totalCount < pool.getCount()) {
                    final long nodesToCreate = pool.getCount() - totalCount;
                    log.debug("Creating {} pool instance(s) for {}.", nodesToCreate, pool);
                    LongStream.range(0, nodesToCreate).forEach(i -> createPoolNode(pool, client, maxNodeUpThreads));
                }
            });
        }

        private void createPoolNode(final NodePool node,
                                    final KubernetesClient client,
                                    final int maxNodeUpThreads) {
            final int currentClusterSize = getCurrentClusterSize(client);
            final Integer maxClusterSize = preferenceManager.getPreference(SystemPreferences.CLUSTER_MAX_SIZE);
            if (currentClusterSize >= maxClusterSize) {
                log.debug("Reached maximum cluster size {} - current size {}.", maxClusterSize, currentClusterSize);
                return;
            }
            if (!hasFreeNodeUpThreads(maxNodeUpThreads)) {
                return;
            }
            poolNodeUpTaskInProgress.merge(node.getId(), 1, (oldVal, newVal) -> oldVal + 1);
            CompletableFuture.runAsync(
                () -> {
                    Instant start = Instant.now();
                    String nodeId = NODE_POOL_PREFIX + nodesManager.getNextFreeNodeId();
                    cloudFacade.scaleUpPoolNode(nodeId, node);
                    Instant end = Instant.now();
                    poolNodeUpTaskInProgress.merge(node.getId(), 0, (oldVal, newVal) -> oldVal - 1);
                    log.debug("Time to create {} : {} s.", node, Duration.between(start, end).getSeconds());
                },
                executorService.getExecutorService())
                .exceptionally(e -> {
                    log.error(e.getMessage(), e);
                    poolNodeUpTaskInProgress.merge(node.getId(), 0, (oldVal, newVal) -> oldVal - 1);
                    return null;
                });
        }

        private void processPod(Pod pod, KubernetesClient client, Set<String> scheduledRuns,
                                List<CompletableFuture<Void>> tasks, Set<String> allPods, Set<String> nodes,
                                Set<String> reassignedNodes, Boolean disableReassign, Integer maxClusterSize,
                                Integer nodeUpRetryCount, Boolean killNotMatchingNodes, int maxNodeUpThreads,
                                int spotMaxAttempts, Map<String, RuntimeParameter> parametersMapping,
                                int nodeCount) {
            log.debug("Found an unscheduled pod: {}.", pod.getMetadata().getName());
            Map<String, String> labels = pod.getMetadata().getLabels();
            String runId = labels.get(KubernetesConstants.RUN_ID_LABEL);
            long longId = Long.parseLong(runId);
            if (nodeUpTaskInProgress.contains(longId)) {
                log.debug("Nodeup task for ID {} is already in progress.", runId);
                return;
            }
            // Check whether node with required RunID is available
            if (nodes.contains(runId)) {
                log.debug("Node with required ID {} already exists.", runId);
                return;
            }
            try {
                final PipelineRun run = pipelineRunManager.findRun(longId)
                        .orElseThrow(() -> new IllegalArgumentException("Failed to find run " + longId));
                final Optional<Long> requiredPoolId = run.getRequiredPoolId();
                // A pool-bound run waits by time, not by attempt count. So skip the attempt budget for it.
                int retryCount = nodeUpAttempts.getOrDefault(longId, 0); // TODO: should we lock here?
                if (!requiredPoolId.isPresent() && retryCount >= getNodeUpRetryCount(run, nodeUpRetryCount)) {
                    log.debug("Exceeded max nodeup attempts ({}) for run ID {}. Setting run status 'FAILURE'.",
                            retryCount, runId);
                    pipelineRunManager.updatePipelineStatusIfNotFinal(longId, TaskStatus.FAILURE);
                    removeNodeUpTask(longId);
                    return;
                }
                InstanceRequest requiredInstance = getNewRunInstance(run, spotMaxAttempts, parametersMapping);
                // check whether instance already exists
                RunInstance instance = cloudFacade.describeInstance(longId, requiredInstance.getInstance());
                if (instance != null && instance.getNodeId() != null) {
                    log.debug("Found {} instance for run ID {}.", instance.getNodeId(), runId);
                    unLabelPendingRun(run);
                    createNodeForRun(tasks, runId, requiredInstance);
                    return;
                }
                // A pool-bound run can only ever get a free node of its pool, so it is reassigned regardless.
                final boolean reassign = !disableReassign || requiredPoolId.isPresent();
                List<String> freeNodes = !reassign ? Collections.emptyList()
                        : getFreeNodes(nodes, allPods, reassignedNodes,
                            nodeId -> kubernetesManager.isNodeReady(client, nodeId));

                if (reassign) {
                    log.debug("Found {} free nodes.", freeNodes.size());
                    if (reassignHandler.tryReassignNode(client, scheduledRuns, reassignedNodes, runId,
                            longId, requiredInstance, freeNodes)) {
                        unLabelPendingRun(run);
                        return;
                    }
                }
                if (requiredPoolId.isPresent()) {
                    // No free node matched this cycle. The run is bound to one pool, so wait for that pool.
                    handleOccupiedPoolRun(longId, runId, run, requiredPoolId.get());
                    return;
                }
                if (!hasClusterCapacity(nodeCount, maxClusterSize)) {
                    labelPendingRun(run);
                    return;
                }
                int currentClusterSize = getCurrentClusterSize(nodeCount);
                if (currentClusterSize == maxClusterSize && killNotMatchingNodes) {
                    log.debug("Current cluster size {} has reached limit {}. Checking free nodes.",
                            currentClusterSize, maxClusterSize);

                    // a free node whose Ready condition is False can't take the run either,
                    // so it can be scaled down as well
                    List<String> nonMatchingFreeNodes = disableReassign ? Collections.emptyList()
                            : getFreeNodes(nodes, allPods, reassignedNodes,
                                nodeId -> isRunNode(nodeId) && kubernetesManager.isNodeAvailable(client, nodeId));

                    if (!CollectionUtils.isEmpty(nonMatchingFreeNodes)) {
                        String nodeId = nonMatchingFreeNodes.get(0);
                        //to remove node from free
                        reassignedNodes.add(nodeId);
                        log.debug("Scaling down unused node {}.", nodeId);
                        cloudFacade.scaleDownNode(Long.valueOf(nodeId));
                    } else {
                        log.debug("Exceeded maximum cluster size {}.", currentClusterSize);
                        log.debug("Leaving pending run {}.", runId);
                        labelPendingRun(run);
                        return;
                    }
                }
                if (!hasFreeNodeUpThreads(maxNodeUpThreads)) {
                    return;
                }
                scheduledRuns.add(runId);
                unLabelPendingRun(run);
                createNodeForRun(tasks, runId, requiredInstance);
            } catch (PoolReservationIncompatibleException e) {
                log.error("Run {} can never be assigned to its required pool: {}", runId, e.getMessage());
                pipelineRunManager.updateStateReasonMessageById(longId, e.getMessage());
                pipelineRunManager.updatePipelineStatusIfNotFinal(longId, TaskStatus.FAILURE);
                removeNodeUpTask(longId);
            } catch (Exception e) {
                log.error("Failed to create node for run {}.", runId);
                log.error("An error during pod processing: {}" + e.getMessage(), e);
            }
        }

        private List<String> getFreeNodes(final Set<String> nodes, final Set<String> allPods,
                                          final Set<String> reassignedNodes, final Predicate<String> nodeFilter) {
            return nodes.stream()
                    .filter(nodeId -> !allPods.contains(nodeId) && !reassignedNodes.contains(nodeId))
                    .filter(nodeFilter)
                    .collect(Collectors.toList());
        }

        /**
         * A pool node or a local node is not a node of a run: it has no run ID to scale it down by.
         * The pools keep their nodes, and the local nodes are never scaled down.
         */
        private boolean isRunNode(final String nodeId) {
            return !nodeId.startsWith(NODE_POOL_PREFIX) && !nodeId.startsWith(NODE_LOCAL_PREFIX);
        }

        private void labelPendingRun(final PipelineRun run) {
            // a copy: for a run with null tags, emptyIfNull gives an immutable map
            final Map<String, String> tags = new HashMap<>(MapUtils.emptyIfNull(run.getTags()));
            if (!tags.containsKey(NODE_PENDING_TAG)) {
                tags.put(NODE_PENDING_TAG, KubernetesConstants.TRUE_LABEL_VALUE);
                pipelineRunManager.updateTags(run.getId(), new TagsVO(tags), false);
            }
        }

        private void unLabelPendingRun(final PipelineRun run) {
            // a copy: for a run with null tags, emptyIfNull gives an immutable map
            final Map<String, String> tags = new HashMap<>(MapUtils.emptyIfNull(run.getTags()));
            final boolean hadNodePending = tags.remove(NODE_PENDING_TAG) != null;
            final boolean hadPoolPending = tags.remove(POOL_PENDING_TAG) != null;
            if (hadNodePending || hadPoolPending) {
                pipelineRunManager.updateTags(run.getId(), new TagsVO(tags), true);
            }
            if (hadPoolPending) {
                pipelineRunManager.updateStateReasonMessageById(run.getId(), null);
            }
        }

        private void handleOccupiedPoolRun(final long longId, final String runId,
                                           final PipelineRun run, final long poolId) {
            nodePoolManager.find(poolId).ifPresent(pool -> {
                if (pool.getEndDate() != null && DateUtils.nowUTC().isAfter(pool.getEndDate())) {
                    throw new PoolReservationIncompatibleException(
                            messageHelper.getMessage(
                                    MessageConstants.ERROR_NODE_POOL_ID_NO_LONGER_ACTIVE,
                                    pool.getName()));
                }
            });
            final Map<String, String> tags = new HashMap<>(MapUtils.emptyIfNull(run.getTags()));
            if (!tags.containsKey(POOL_PENDING_TAG)) {
                labelPoolPendingRun(longId, runId, run, poolId, tags);
            } else {
                checkPoolOccupiedTimeout(longId, runId, run, poolId);
            }
        }

        private void labelPoolPendingRun(final long longId, final String runId,
                                         final PipelineRun run, final long poolId,
                                         final Map<String, String> tags) {
            tags.put(POOL_PENDING_TAG, KubernetesConstants.TRUE_LABEL_VALUE);
            pipelineRunManager.updateTags(run.getId(), new TagsVO(tags), false);
            pipelineRunManager.updateStateReasonMessageById(longId,
                    messageHelper.getMessage(MessageConstants.INFO_NODE_POOL_ID_WAITING, poolId));
            log.debug("Run {} is waiting for pool {} to become available.", runId, poolId);
        }

        private void checkPoolOccupiedTimeout(final long longId, final String runId,
                                               final PipelineRun run, final long poolId) {
            final int poolOccupiedWaitSec = preferenceManager.getPreference(
                    SystemPreferences.CLUSTER_OCCUPIED_NODE_POOL_WAIT_SEC);
            if (poolOccupiedWaitSec <= 0) {
                log.debug("Run {} is waiting for pool {} indefinitely (cluster.occupied.node.pool.wait.sec=0).",
                        runId, poolId);
                return;
            }
            final long elapsedSec = (System.currentTimeMillis() - run.getStartDate().getTime()) / 1000;
            if (elapsedSec < poolOccupiedWaitSec) {
                log.debug("Run {} has been waiting for pool {} for {} s (limit: {} s).",
                        runId, poolId, elapsedSec, poolOccupiedWaitSec);
                return;
            }
            log.debug("Run {} timed out after {} s waiting for pool {}.", runId, elapsedSec, poolId);
            pipelineRunManager.updateStateReasonMessageById(longId,
                    messageHelper.getMessage(
                            MessageConstants.ERROR_NODE_POOL_ID_BUSY_WAIT_TIMEOUT, poolId, elapsedSec));
            pipelineRunManager.updatePipelineStatusIfNotFinal(longId, TaskStatus.FAILURE);
            removeNodeUpTask(longId);
        }

        private boolean hasClusterCapacity(final int nodeCount, final int maxClusterSize) {
            final int currentClusterSize = getCurrentClusterSize(nodeCount);
            if (currentClusterSize > maxClusterSize) {
                log.debug("Exceeded maximum cluster size {} - current size {}.",
                        maxClusterSize, currentClusterSize);
                return false;
            }
            return true;
        }

        private boolean hasFreeNodeUpThreads(int maxNodeUpThreads) {
            final int nodeUpTasks = nodeUpTaskInProgress.size() + getPoolNodeUpTasksCount();
            if (nodeUpTasks >= maxNodeUpThreads) {
                log.debug("Exceeded maximum node up tasks queue size {}.", nodeUpTasks);
                return false;
            }
            return true;
        }

        private List<Pod> getOrderedPipelines(List<Pod> items,
                                              KubernetesClient client,
                                              Boolean randomScheduling) {
            Map<Pod, Long> parentIds = new HashMap<>();
            Map<Pod, Long> priorityScore = new HashMap<>();
            List<Pod> checkedPods = new ArrayList<>();
            log.debug("Processing {} pending pods", items.size());

            final List<Long> activeRunIds = ListUtils.emptyIfNull(items).stream()
                    .map(p -> Long.parseLong(p.getMetadata().getLabels().get(KubernetesConstants.RUN_ID_LABEL)))
                    .collect(Collectors.toList());

            final Map<Long, PipelineRun> idToRun = ListUtils.emptyIfNull(
                    pipelineRunManager.loadPipelineRuns(activeRunIds))
                    .stream()
                    .collect(Collectors.toMap(BaseEntity::getId, Function.identity(), (r1, r2) -> r1));

            for (Pod pod : items) {
                Long runId = Long.parseLong(pod.getMetadata().getLabels().get(KubernetesConstants.RUN_ID_LABEL));
                try {
                    PipelineRun run = idToRun.get(runId);
                    if (run == null) {
                        handleLostRun(client, pod, runId);
                        continue;
                    }
                    lostRunIds.remove(runId);
                    if (run.getStatus().isFinal()) {
                        log.debug("Pipeline run {} is already in final status", runId);
                        continue;
                    }
                    if (run.getStatus() == TaskStatus.PAUSED) {
                        log.debug("Pipeline run {} is paused", runId);
                        continue;
                    }
                    checkedPods.add(pod);
                    if (!randomScheduling) {
                        List<PipelineRunParameter> runParameters = run.getPipelineRunParameters();
                        getParentId(parentIds, pod, runParameters);
                        priorityScore.put(pod, getParameterValue(runParameters, "priority-score", 0L));
                    }
                } catch (IllegalArgumentException e) {
                    log.error(e.getMessage(), e);
                    handleLostRun(client, pod, runId);
                }
            }
            if (!CollectionUtils.isEmpty(checkedPods)) {
                if (randomScheduling) {
                    return checkedPods;
                }
                checkedPods.sort((p1, p2) -> {
                    Long parentId1 = parentIds.get(p1);
                    Long parentId2 = parentIds.get(p2);
                    if (!parentId1.equals(parentId2)) {
                        return Long.compare(parentId1, parentId2);
                    }
                    return Long.compare(priorityScore.get(p2), priorityScore.get(p1));
                });
                return checkedPods;
            } else {
                return Collections.emptyList();
            }
        }

        private void handleLostRun(final KubernetesClient client, final Pod pod, final Long runId) {
            final Integer lostRunCount = lostRunIds.getOrDefault(runId, 1);
            final Integer lostRunAttempts = preferenceManager.getPreference(
                    SystemPreferences.CLUSTER_LOST_RUN_ATTEMPTS);
            if (lostRunCount > lostRunAttempts) {
                log.error("Failed to load pipeline run {}. Deleting associated pod.", runId);
                lostRunIds.remove(runId);
                cleanDeletedRun(client, pod, runId);
            } else {
                log.error("Failed to load pipeline run {}. Leaving pod alive for {} more attempt(s).",
                        runId, lostRunAttempts - lostRunCount);
                lostRunIds.put(runId, lostRunCount + 1);
            }
        }

        private void cleanDeletedRun(final KubernetesClient client, final Pod pod, final Long runId) {
            // If we failed to load a matching pipeline run for a pod, we delete it here, since
            // PodMonitor wont't process it either
            log.debug("Trying to clear resources for run {}.", runId);
            for (final RunCleaner cleaner : runCleaners) {
                try {
                    cleaner.cleanResources(runId);
                } catch (Exception e) {
                    log.error("Error during resources clean up.", e);
                }
            }
            deletePod(pod, client);
            removeNodeUpTask(runId);
        }

        private void deletePod(Pod pod, KubernetesClient client) {
            try {
                client.pods().inNamespace(kubeNamespace).withName(pod.getMetadata().getName()).delete();
            } catch (KubernetesClientException e) {
                log.error(e.getMessage(), e);
            }
        }

        private void getParentId(Map<Pod, Long> parentIds, Pod pod,
                                 List<PipelineRunParameter> runParameters) {
            boolean highNonBatchPriority = preferenceManager.getPreference(
                    SystemPreferences.CLUSTER_HIGH_NON_BATCH_PRIORITY);

            Long parentIdDefault = highNonBatchPriority ? 0L : Long.MAX_VALUE;
            Long parentID = getParameterValue(runParameters, "parent-id", parentIdDefault);
            if (!highNonBatchPriority && parentID == 0L) {
                parentIds.put(pod, Long.MAX_VALUE);
            } else {
                parentIds.put(pod, parentID);
            }
        }

        private Long getParameterValue(List<PipelineRunParameter> runParameters, String paramName, Long defaultValue) {
            Optional<PipelineRunParameter> value = ListUtils.emptyIfNull(runParameters).stream()
                    .filter(parameter -> parameter.getName().equals(paramName)).findAny();
            if (value.isPresent() && NumberUtils.isDigits(value.get().getValue())) {
                return Long.parseLong(value.get().getValue());
            } else {
                return defaultValue;
            }
        }

        private int getNodeUpRetryCount(final PipelineRun run, final int defaultRetryCount) {
            return run.getParameterValue(CP_NODEUP_RETRY_COUNT)
                    .map(value -> NumberUtils.toInt(value, 0))
                    .filter(count -> count > 0)
                    .orElse(defaultRetryCount);
        }

        private void createNodeForRun(List<CompletableFuture<Void>> tasks, String runId,
                                      InstanceRequest requiredInstance) {
            if (!cloudFacade.instanceScalingSupported(requiredInstance.getInstance().getCloudRegionId())) {
                log.debug("Node scaling is not supported for region requested run {}", runId);
                return;
            }
            long longId = Long.parseLong(runId);
            addNodeUpTask(longId);
            tasks.add(CompletableFuture.runAsync(() -> {

                //save required instance
                pipelineRunManager.updateRunInstance(longId, requiredInstance.getInstance());

                final String initialInstanceType = requiredInstance.getInstance().getNodeType();

                final List<String> allNodeTypesToTry = Stream.concat(
                        Stream.of(initialInstanceType),
                        ListUtils.emptyIfNull(requiredInstance.getInstance().getFallbackInstanceTypes()).stream()
                ).collect(Collectors.toList());

                CmdExecutionException catchedCmdException = null;
                for (String nodeType : allNodeTypesToTry) {
                    if (cancelNodeUpForNonMaster(longId, runId)) {
                        return;
                    }
                    try {
                        Instant start = Instant.now();
                        requiredInstance.getInstance().setNodeType(nodeType);
                        final RunInstance startedInstance = cloudFacade.scaleUpNode(
                                longId, requiredInstance.getInstance(), requiredInstance.getRuntimeParameters(),
                                requiredInstance.getTags()
                        );
                        //save instance ID and IP
                        pipelineRunManager.updateRunInstanceAndPrices(longId, startedInstance);
                        pipelineRunManager.updateRunInstanceStartDate(longId, DateUtils.nowUTC());
                        autoscalerService.registerDisks(longId, startedInstance);
                        runStatusManager.updatePriceForCurrentActiveRunStatus(longId);
                        removeNodeUpTask(longId);
                        Instant end = Instant.now();
                        log.debug("Time to create a node for run {} : {} s.", runId,
                                Duration.between(start, end).getSeconds());
                        return;
                    } catch (CmdExecutionException ex) {
                        Integer exitCode = ex.getExitCode();
                        if (!Objects.equals(NODEUP_INSUFFICIENT_CAPACITY_EXIT_CODE, exitCode)
                                && !Objects.equals(NODEUP_LIMIT_EXCEEDED_EXIT_CODE, exitCode)
                                && !Objects.equals(NODEUP_SPOT_FAILED_EXIT_CODE, exitCode)) {
                            throw ex;
                        }
                        catchedCmdException = ex;
                    }
                }
                throw Objects.requireNonNull(catchedCmdException,
                        "catchedCmdException must be set after exhausting all node types!"
                );
            }, executorService.getExecutorService()).exceptionally(e -> {
                log.error(e.getMessage(), e);
                try {
                    handleNodeUpFailure(longId, e);
                } catch (Exception unhandledError) {
                    log.error("Failed to handle nodeup failure for run {}.", runId, unhandledError);
                } finally {
                    // release nodeup task
                    removeNodeUpTask(longId, false);
                }
                return null;
            }));
        }

        private void handleNodeUpFailure(final long longId, final Throwable e) {
            if (e.getCause() instanceof CmdExecutionException &&
                    Objects.equals(NODEUP_SPOT_FAILED_EXIT_CODE,
                            ((CmdExecutionException) e.getCause()).getExitCode())) {
                spotNodeUpAttempts.merge(longId, 1, (oldVal, newVal) -> oldVal + 1);
            }
            if (e.getCause() instanceof CmdExecutionException && Objects.equals(
                    NODEUP_LIMIT_EXCEEDED_EXIT_CODE,
                    ((CmdExecutionException) e.getCause()).getExitCode())) {
                // do not fail and do not change attempts count if instance quota exceeded
                nodeUpAttempts.merge(longId, 1, (oldVal, newVal) -> oldVal - 1);
            }
            if (e.getCause() instanceof CmdExecutionException && Objects.equals(
                    NODEUP_INSUFFICIENT_CAPACITY_EXIT_CODE,
                    ((CmdExecutionException) e.getCause()).getExitCode())) {
                final int retryCount = nodeUpAttempts.getOrDefault(longId, 0);

                final PipelineRun runToReschedule = pipelineRunManager.findRun(longId)
                        .orElseThrow(() -> new IllegalArgumentException(
                                String.format("Cannot find run by id: %d", longId)));
                final int nodeUpRetryCount = getNodeUpRetryCount(runToReschedule,
                        preferenceManager.getPreference(SystemPreferences.CLUSTER_NODEUP_RETRY_COUNT));

                if (retryCount >= nodeUpRetryCount && !runToReschedule.getStatus().isFinal()) {
                    pipelineRunManager.updateStateReasonMessageById(longId, preferenceManager
                            .getPreference(SystemPreferences.LAUNCH_INSUFFICIENT_CAPACITY_MESSAGE));
                    runRegionShiftHandler.restartRunInAnotherRegion(longId);
                }
            }
        }

        private boolean cancelNodeUpForNonMaster(long longId, String runId) {
            if (StringUtils.equalsIgnoreCase(haDeployEnabled, Boolean.TRUE.toString())
                    && !kubernetesManager.isMasterHost()) {
                log.warn("Cancelling scheduling node for run #{} since host is not master.", runId);
                // If this pod becomes a master again, a leftover in-progress task would still count toward
                // cluster size and nodeup tasks limit => this task shall be removed.
                removeNodeUpTask(longId, false);
                return true;
            }
            return false;
        }

        private void addNodeUpTask(long longId) {
            nodeUpTaskInProgress.add(longId);
            nodeUpAttempts.merge(longId, 1, (oldVal, newVal) -> oldVal + 1);
        }

        private void removeNodeUpTask(long longId) {
            removeNodeUpTask(longId, true);
        }

        private void removeNodeUpTask(long longId, boolean clearAttempts) {
            nodeUpTaskInProgress.remove(longId);
            if (clearAttempts) {
                nodeUpAttempts.remove(longId);
                spotNodeUpAttempts.remove(longId);
            }
        }

        private int getCurrentClusterSize(KubernetesClient client) {
            return getCurrentClusterSize(kubernetesManager.getAvailableNodes(client).getItems().size());
        }

        private int getCurrentClusterSize(int nodeCount) {
            return nodeUpTaskInProgress.size() + getPoolNodeUpTasksCount() + nodeCount;
        }

        public InstanceRequest getNewRunInstance(final PipelineRun run,
                                                 final int spotMaxAttempts,
                                                 final Map<String, RuntimeParameter> parametersMapping)
                throws GitClientException {
            RunInstance instance;
            if (run.getInstance() == null || run.getInstance().isEmpty()) {
                PipelineConfiguration configuration = pipelineRunManager.loadRunConfiguration(run.getId());
                instance = autoscalerService.configurationToInstance(configuration);
            } else {
                instance = autoscalerService.fillInstance(run.getInstance());
            }

            if (instance.getSpot() != null && instance.getSpot() &&
                    spotNodeUpAttempts.getOrDefault(run.getId(), 0) >= spotMaxAttempts) {
                instance.setSpot(false);
                pipelineRunManager.updateRunInstanceAndPrices(run.getId(), instance);
            }
            final InstanceRequest instanceRequest = new InstanceRequest();
            instanceRequest.setInstance(instance);
            instanceRequest.setRequestedImage(run.getActualDockerImage());
            instanceRequest.setRuntimeParameters(buildRuntimeParameters(run, parametersMapping));
            instanceRequest.setTags(metadataManager.prepareCloudResourceTags(run));
            instanceRequest.setRequiredPoolId(run.getRequiredPoolId().orElse(null));
            return instanceRequest;
        }

        private Map<String, String> buildRuntimeParameters(final PipelineRun run,
                                                           final Map<String, RuntimeParameter> parametersMapping) {
            final Map<String, String> runtimeParameters = new HashMap<>();
            MapUtils.emptyIfNull(parametersMapping).forEach((runParameterName, parameter) ->
                run.getParameterValue(runParameterName)
                        .filter(StringUtils::isNotBlank)
                        .flatMap(parameterValue ->
                                Optional.ofNullable(getRuntimeParameterValue(parameter, parameterValue)))
                        .filter(StringUtils::isNotBlank)
                        .ifPresent(parameterValue -> runtimeParameters.put(parameter.getArgumentName(), parameterValue))
            );
            return runtimeParameters;
        }

        private String getRuntimeParameterValue(final RuntimeParameter parameter, final String parameterValue) {
            if (runtimeParameterIsFlag(parameter.getType())) {
                return Boolean.TRUE.toString().equalsIgnoreCase(parameterValue) ? "True" : null;
            }
            return parameterValue;
        }

        private boolean runtimeParameterIsFlag(final RuntimeParameterType type) {
            return Objects.nonNull(type) && type == RuntimeParameterType.BOOLEAN;
        }

        private int getPoolNodeUpTasksCount() {
            return MapUtils.emptyIfNull(poolNodeUpTaskInProgress)
                    .values()
                    .stream()
                    .mapToInt(i -> i)
                    .sum();
        }
    }
}
