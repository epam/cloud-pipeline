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
import com.epam.pipeline.entity.configuration.PipeConfValueVO;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.Optional;

/**
 * This class is responsible for validating a run's eligibility to be assigned to a specific pool.
 */
@Service
@RequiredArgsConstructor
public class RunPoolCompatibilityService {

    private final NodePoolManager nodePoolManager;
    private final PoolFilterMatcher poolFilterMatcher;
    private final MessageHelper messageHelper;

    /**
     * The pool the run is bound to, having refused the launch where the two cannot go together.
     *
     * <p>Despite the name this also validates: everything knowable without a live free node is checked here,
     * because every node of a pool is created alike from the pool's own static configuration.
     *
     * <p>What is not: a pool with no free node right now, which stays the autoscaler's job
     * ({@code ReassignHandler}) since it is often temporary - a reservation pool is legitimately empty before its
     * window starts - the pool's filters, which are {@link #checkFilters}'s, and the pool's launch config, which
     * the caller ({@code PipelineRunManager#applyLaunchConfig}) applies itself on the pool this returns.
     *
     * <p>The four validations are plain field comparisons and each passes a run that asked for nothing. The
     * default-filling of {@code AutoscalerService} ({@code configurationToInstance}) is deliberately not reused: a
     * run that asked for no type or region has nothing to compare, and must not be refused over a platform default
     * it never requested.
     *
     * @param configuration of the run being launched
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
     * Refuses a run the pool's filters do not admit, naming the filter that rejected it. The filters ask about the
     * run, so this waits until it is built; for a shareable pool it is the only moment they can be asked at all,
     * such a run's pod carrying no {@code type=pipeline} label for the autoscaler's pending query to find, while
     * {@code ReassignHandler} asks again later. Every run bound to the pool is
     * asked, a cluster worker included - which it is only where {@link PipelineRun#CP_CAP_POOL_ID} is inherited.
     *
     * @param pool the pool the run is bound to, as {@link #resolvePoolForRun} validated it in the same launch
     */
    public void checkFilters(final NodePool pool, final PipelineRun run) {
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
