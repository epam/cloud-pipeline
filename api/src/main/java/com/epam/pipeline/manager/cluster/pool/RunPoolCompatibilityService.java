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

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.configuration.PipeConfValueVO;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * This class is responsible for validating a run's eligibility to be assigned to a specific pool.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class RunPoolCompatibilityService {

    private final NodePoolManager nodePoolManager;
    private final PoolFilterMatcher poolFilterMatcher;
    private final MessageHelper messageHelper;

    /**
     * The pool the run is bound to, having refused the launch where the two cannot go together.
     *
     * <p>Despite the name this also validates and applies: everything knowable without a live free node is checked
     * here, because every node of a pool is created alike from the pool's own static configuration.
     *
     * <p>What is not: a pool with no free node right now, which stays the autoscaler's job
     * ({@code ReassignHandler}) since it is often temporary - a reservation pool is legitimately empty before its
     * window starts - and the pool's filters, which are {@link #checkFilters}'s.
     *
     * <p>The four validations are plain field comparisons and each passes a run that asked for nothing. The
     * default-filling of {@code AutoscalerService} ({@code configurationToInstance}) is deliberately not reused: a
     * run that asked for no type or region has nothing to compare, and must not be refused over a platform default
     * it never requested.
     *
     * <p>Callers must run this ahead of {@code calculateDynamicParameterValues} and
     * {@code checkCapacityRequirements}, so that a parameter the pool supplies is resolved and validated like one
     * the request sent.
     *
     * @param configuration of the run being launched, which this may add parameters and a node selector to
     * @return the pool the run is bound to, or empty where it is bound to none
     */
    public Optional<NodePool> resolvePoolForRun(final PipelineConfiguration configuration) {
        final Optional<NodePool> targetPool = findTargetPool(configuration);
        if (!targetPool.isPresent()) {
            return Optional.empty();
        }
        final NodePool pool = targetPool.get();
        validateInstanceType(configuration, pool);
        validateRegion(configuration, pool);
        validateInstanceDisk(configuration, pool);
        validateInstanceImage(configuration, pool);
        applyLaunchConfig(configuration, pool);
        return targetPool;
    }

    private void validateInstanceType(final PipelineConfiguration configuration, final NodePool pool) {
        final String instanceType = configuration.getInstanceType();
        Assert.isTrue(StringUtils.isBlank(instanceType) || StringUtils.equals(instanceType, pool.getInstanceType()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_INSTANCE_MISMATCH, pool.getName()));
    }

    private void validateRegion(final PipelineConfiguration configuration, final NodePool pool) {
        final Long regionId = configuration.getCloudRegionId();
        Assert.isTrue(regionId == null || pool.getRegionId() == null || regionId.equals(pool.getRegionId()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_REGION_MISMATCH, pool.getName()));
    }

    /**
     * The run takes the pool's node as it is - no disk is attached for it and {@code cluster.reassign.disk.delta}
     * does not apply - so it must ask for no more disk, and no other image, than the node already has.
     */
    private void validateInstanceDisk(final PipelineConfiguration configuration, final NodePool pool) {
        final String instanceDisk = configuration.getInstanceDisk();
        Assert.isTrue(StringUtils.isBlank(instanceDisk) || Integer.parseInt(instanceDisk) <= pool.getInstanceDisk(),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_DISK_MISMATCH, pool.getName(),
                        instanceDisk, String.valueOf(pool.getInstanceDisk())));
    }

    private void validateInstanceImage(final PipelineConfiguration configuration, final NodePool pool) {
        final String instanceImage = configuration.getInstanceImage();
        Assert.isTrue(StringUtils.isBlank(instanceImage)
                        || StringUtils.equals(instanceImage, pool.resolveInstanceImage()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_IMAGE_MISMATCH, pool.getName(),
                        instanceImage));
    }

    /**
     * Writes the pool's own launch configuration into the run's configuration.
     *
     * <p>Only a shareable pool has one at all, see {@link NodePoolLaunchConfigBuilder}. Every other pool type has
     * none, so this does nothing for them and the caller's own policy and parameters stay as they are.
     *
     * <p>Its two parts are applied with opposite precedence. {@code kubeAssignPolicy} names the node selector
     * of the pool ({@code pool_id}) and is the authoritative source for it, so it overrides any
     * {@code podAssignPolicy} the caller sent - the launch form works the same way for a pool it offers.
     * {@code additionalParameters} are defaults instead: a parameter the request already carries keeps the
     * value the request gave it, so a caller can still override what the pool suggests. An entry with no value
     * is skipped, on the same rule {@code PipelineConfigurationManager} applies to an empty-valued parameter
     * the request sent, so the two paths agree on what an empty entry means.
     *
     * <p>One limit of applying parameters this late: custom-capability expansion is already over
     * ({@code PipelineConfigurationLaunchCapabilitiesProcessor}, in {@code PipelineConfigurationManager}), so a
     * {@code CP_CAP_CUSTOM_*} flag from a pool does not pull in that capability's declared {@code params}. Its
     * {@code commands} still run, the job container reading {@code launch.capabilities} itself.
     */
    private void applyLaunchConfig(final PipelineConfiguration configuration, final NodePool pool) {
        final NodePoolLaunchConfig launchConfig = pool.getLaunchConfig();
        if (launchConfig == null) {
            return;
        }
        Optional.ofNullable(launchConfig.getKubeAssignPolicy()).ifPresent(configuration::setPodAssignPolicy);
        final Map<String, String> additionalParameters = MapUtils.emptyIfNull(
                launchConfig.getAdditionalParameters());
        if (additionalParameters.isEmpty()) {
            return;
        }
        final Map<String, PipeConfValueVO> merged =
                new LinkedHashMap<>(MapUtils.emptyIfNull(configuration.getParameters()));
        additionalParameters.entrySet().stream()
                .filter(entry -> StringUtils.isNotEmpty(entry.getValue()))
                .forEach(entry -> merged.putIfAbsent(entry.getKey(), new PipeConfValueVO(entry.getValue())));
        configuration.setParameters(merged);
    }

    /**
     * Refuses a run the pool's filters do not admit, naming the filter that rejected it.
     *
     * <p>The filters ask about the run - its owner, image, pipeline, configuration and parameters - so this waits
     * until the run has been built, apart from the checks in {@link #resolvePoolForRun} that need only the pool.
     *
     * <p>For a run bound to a <b>shareable</b> pool it is the only moment the question can be asked at all: such a
     * run is placed by the pool's own node selector rather than by its own run id, so {@code PipelineExecutor}
     * gives its pod no {@code type=pipeline} label and the autoscaler's pending-pod query never returns it. A run
     * bound to any other pool type does reach the autoscaler, so there this only moves the refusal earlier.
     *
     * <p>The answer is not frozen here - a {@code RUN_OWNER_GROUP} filter reads the owner's current groups, and a
     * pool's filters can be edited after the launch - so {@code ReassignHandler} asking the same question of every
     * pool node it hands out is not redundant.
     *
     * @param pool      the pool the run is bound to, as {@link #resolvePoolForRun} validated it in the same launch
     * @param clusterId set only for a worker of a cluster launch, which is exempt - see {@link #isClusterWorker}
     */
    public void checkFilters(final NodePool pool, final PipelineRun run, final String clusterId) {
        if (isClusterWorker(clusterId)) {
            log.debug("Run #{} is a worker of cluster {}, so the pool's filters are not asked about it again.",
                    run.getId(), clusterId);
            return;
        }
        poolFilterMatcher.findRejectingFilter(pool, run)
                .ifPresent(filter -> {
                    throw new IllegalArgumentException(messageHelper.getMessage(
                            MessageConstants.ERROR_NODE_POOL_FILTER_MISMATCH,
                            pool.getName(), filter.getType().name()));
                });
    }

    /**
     * The pool the run names in {@link PipelineRun#CP_CAP_POOL_ID}, which is the only thing that binds a run to a
     * pool: {@link PipelineRun#getRequiredPoolId()} reads that parameter and nothing else. A run without it is
     * bound to no pool, whatever node selector it carries, and no pool's filters are asked about it here.
     */
    private Optional<NodePool> findTargetPool(final PipelineConfiguration configuration) {
        final PipeConfValueVO poolIdParam = MapUtils.emptyIfNull(configuration.getParameters())
                .get(PipelineRun.CP_CAP_POOL_ID);
        if (poolIdParam == null || StringUtils.isBlank(poolIdParam.getValue())) {
            return Optional.empty();
        }
        final String poolIdValue = poolIdParam.getValue();
        final Long poolId = parsePoolId(poolIdValue);
        Assert.notNull(poolId,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_POOL_ID_INVALID, poolIdValue));
        return Optional.of(nodePoolManager.find(poolId)
                .orElseThrow(() -> new IllegalArgumentException(
                        messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_NOT_FOUND, poolId))));
    }

    /**
     * Whether this launch is one of the workers a cluster launch starts with it, whose master has already passed
     * the pool's filters. A node an autoscaled cluster adds later is not one: the grid engine's autoscaler starts
     * it through {@code pipe run}, as a run in its own right, so it is checked like any other.
     *
     * <p>A worker's parameters are rebuilt as a subset of its master's
     * ({@code PipelineConfigurationManager#generateWorkerConfiguration}), so a {@code RUN_PARAMETER} filter the
     * master satisfies can reject every worker of it - and by then the master is committed and its pod created,
     * each launch committing on its own, so refusing the worker would leave half a cluster running. The master's
     * admission covers its workers, and cannot admit anyone the pool refused: it carries the same owner and image.
     *
     * <p>{@code clusterId} is the signal because only the two cluster paths set it, at the call site. Nothing a
     * launch request carries reaches it - unlike {@code cluster_role}, which a pipeline's {@code config.json} may
     * declare.
     */
    private boolean isClusterWorker(final String clusterId) {
        return StringUtils.isNotBlank(clusterId);
    }

    private Long parsePoolId(final String value) {
        if (!NumberUtils.isDigits(value)) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
