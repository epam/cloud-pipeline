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
import com.epam.pipeline.entity.cluster.pool.filter.PoolFilter;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilter;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilterType;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.manager.cluster.autoscale.filter.PoolFilterHandler;
import com.epam.pipeline.utils.CommonUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Answers whether a node pool's filters admit a run. Asked in two places: by the autoscaler, before it offers one
 * of the pool's free nodes to a run ({@code ReassignHandler}), and by the launch of a run bound to a pool
 * ({@link RunPoolCompatibilityService#checkFilters}).
 */
@Component
@Slf4j
public class PoolFilterMatcher {

    private final Map<PoolInstanceFilterType, PoolFilterHandler> filterHandlers;

    public PoolFilterMatcher(final List<PoolFilterHandler> filterHandlers) {
        this.filterHandlers = CommonUtils.groupByKey(filterHandlers, PoolFilterHandler::type);
    }

    /**
     * The filter that keeps the run off the pool's nodes, or empty where the pool has no filter or the run
     * satisfies it.
     *
     * <p>Only this method knows the overall answer, which is why {@link #matches} answers per filter and never
     * reports a rejection itself: under OR one failing filter means nothing. The filter returned is the first
     * failing one under AND, and under OR - where none matched - the first of them, there being none to blame.
     */
    public Optional<PoolInstanceFilter> findRejectingFilter(final NodePool pool, final PipelineRun run) {
        if (hasNoPoolFilter(pool)) {
            return Optional.empty();
        }
        final PoolFilter poolFilter = pool.getFilter();
        final List<PoolInstanceFilter> filters = poolFilter.filters();
        switch (poolFilter.operator()) {
            case AND:
                return filters.stream()
                        .filter(filter -> !matches(pool, filter, run))
                        .findFirst();
            case OR:
                return filters.stream().anyMatch(filter -> matches(pool, filter, run))
                        ? Optional.empty()
                        : Optional.of(filters.get(0));
            default:
                throw new IllegalArgumentException("Unsupported filter operator: " + poolFilter.operator());
        }
    }

    public boolean hasNoPoolFilter(final NodePool pool) {
        final PoolFilter poolFilter = pool.getFilter();
        return poolFilter == null || poolFilter.isEmpty();
    }

    /**
     * A filter about whose runs the pool serves does not hold against the pool's own owner, who uses its nodes
     * whatever it says; a filter about the run itself - its image, its pipeline, its parameters - holds for the
     * owner as for anyone else.
     */
    private boolean matches(final NodePool pool, final PoolInstanceFilter filter, final PipelineRun run) {
        final PoolInstanceFilterType type = filter.getType();
        if ((PoolInstanceFilterType.RUN_OWNER == type || PoolInstanceFilterType.RUN_OWNER_GROUP == type)
                && ownsPool(pool, run)) {
            log.debug("Run {} belongs to the owner of the pool, so pool filter {} does not apply to it.",
                    run.getId(), filter);
            return true;
        }
        log.debug("Matching run {} to pool filter {}.", run.getId(), filter);
        return Optional.ofNullable(filterHandlers.get(type))
                .map(handler -> handler.matches(filter, run))
                .orElseGet(() -> {
                    log.debug("Failed to find a handler for pool filter {}.", filter);
                    return false;
                });
    }

    private boolean ownsPool(final NodePool pool, final PipelineRun run) {
        return StringUtils.isNotBlank(pool.getOwner())
                && StringUtils.equalsIgnoreCase(pool.getOwner(), run.getOwner());
    }
}
