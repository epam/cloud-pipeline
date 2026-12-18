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
import com.epam.pipeline.entity.cluster.pool.filter.PoolFilterOperator;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilter;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilterType;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.manager.cluster.autoscale.filter.PoolFilterHandler;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.test.creator.pipeline.PipelineCreatorUtils.getPipelineRun;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class PoolFilterMatcherTest {

    private static final String ANOTHER_OWNER = "ANOTHER_USER";

    private final PipelineRun run = getPipelineRun(ID);

    @Test
    public void shouldAdmitAnyRunToAPoolWithoutAFilter() {
        final PoolFilterMatcher matcher = matcher();
        final NodePool pool = pool();

        assertThat(matcher.hasNoPoolFilter(pool)).isTrue();
        assertThat(matcher.findRejectingFilter(pool, run)).isEmpty();
    }

    @Test
    public void shouldAdmitAnyRunToAPoolWhoseFilterHoldsNoFilters() {
        final PoolFilterMatcher matcher = matcher();
        final NodePool pool = pool();
        pool.setFilter(new PoolFilter(PoolFilterOperator.AND, Collections.emptyList()));

        assertThat(matcher.hasNoPoolFilter(pool)).isTrue();
        assertThat(matcher.findRejectingFilter(pool, run)).isEmpty();
    }

    @Test
    public void shouldReportAPoolWithAFilterAsRestrictingRuns() {
        assertThat(matcher().hasNoPoolFilter(filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.RUN_OWNER)))
                .isFalse();
    }

    @Test
    public void shouldAdmitARunThatSatisfiesEveryFilterOfAnAndFilter() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.DOCKER_IMAGE,
                PoolInstanceFilterType.PIPELINE_ID);

        assertThat(matcher(handler(PoolInstanceFilterType.DOCKER_IMAGE, true),
                handler(PoolInstanceFilterType.PIPELINE_ID, true))
                .findRejectingFilter(pool, run)).isEmpty();
    }

    @Test
    public void shouldReportTheFirstFailingFilterOfAnAndFilter() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.DOCKER_IMAGE,
                PoolInstanceFilterType.PIPELINE_ID);

        final Optional<PoolInstanceFilter> rejecting = matcher(
                handler(PoolInstanceFilterType.DOCKER_IMAGE, false),
                handler(PoolInstanceFilterType.PIPELINE_ID, false))
                .findRejectingFilter(pool, run);

        assertThat(rejecting).isPresent();
        assertThat(rejecting.get().getType()).isEqualTo(PoolInstanceFilterType.DOCKER_IMAGE);
    }

    @Test
    public void shouldReportTheFailingFilterOfAnAndFilterWhateverItsPlace() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.DOCKER_IMAGE,
                PoolInstanceFilterType.PIPELINE_ID);

        final Optional<PoolInstanceFilter> rejecting = matcher(
                handler(PoolInstanceFilterType.DOCKER_IMAGE, true),
                handler(PoolInstanceFilterType.PIPELINE_ID, false))
                .findRejectingFilter(pool, run);

        assertThat(rejecting).isPresent();
        assertThat(rejecting.get().getType()).isEqualTo(PoolInstanceFilterType.PIPELINE_ID);
    }

    @Test
    public void shouldAdmitARunThatSatisfiesOneFilterOfAnOrFilter() {
        final NodePool pool = filteredPool(PoolFilterOperator.OR, PoolInstanceFilterType.DOCKER_IMAGE,
                PoolInstanceFilterType.PIPELINE_ID);

        assertThat(matcher(handler(PoolInstanceFilterType.DOCKER_IMAGE, false),
                handler(PoolInstanceFilterType.PIPELINE_ID, true))
                .findRejectingFilter(pool, run)).isEmpty();
    }

    @Test
    public void shouldReportTheFirstFilterWhenEveryFilterOfAnOrFilterRejectsTheRun() {
        final NodePool pool = filteredPool(PoolFilterOperator.OR, PoolInstanceFilterType.DOCKER_IMAGE,
                PoolInstanceFilterType.PIPELINE_ID);

        final Optional<PoolInstanceFilter> rejecting = matcher(
                handler(PoolInstanceFilterType.DOCKER_IMAGE, false),
                handler(PoolInstanceFilterType.PIPELINE_ID, false))
                .findRejectingFilter(pool, run);

        assertThat(rejecting).isPresent();
        assertThat(rejecting.get().getType()).isEqualTo(PoolInstanceFilterType.DOCKER_IMAGE);
    }

    @Test
    public void shouldRejectARunWhoseFilterTypeHasNoHandler() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.DOCKER_IMAGE);

        assertThat(matcher().findRejectingFilter(pool, run)).isPresent();
    }

    @Test
    public void shouldNotHoldARunOwnerFilterAgainstThePoolsOwnOwner() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.RUN_OWNER);
        pool.setOwner(TEST_STRING);
        final PoolFilterHandler ownerHandler = handler(PoolInstanceFilterType.RUN_OWNER, false);

        assertThat(matcher(ownerHandler).findRejectingFilter(pool, run)).isEmpty();
        verify(ownerHandler, never()).matches(any(), any());
    }

    @Test
    public void shouldNotHoldARunOwnerGroupFilterAgainstThePoolsOwnOwner() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.RUN_OWNER_GROUP);
        pool.setOwner(TEST_STRING.toUpperCase());

        assertThat(matcher(handler(PoolInstanceFilterType.RUN_OWNER_GROUP, false))
                .findRejectingFilter(pool, run)).isEmpty();
    }

    @Test
    public void shouldHoldAFilterAboutTheRunItselfAgainstThePoolsOwnOwner() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.DOCKER_IMAGE);
        pool.setOwner(TEST_STRING);

        assertThat(matcher(handler(PoolInstanceFilterType.DOCKER_IMAGE, false))
                .findRejectingFilter(pool, run)).isPresent();
    }

    @Test
    public void shouldHoldARunOwnerFilterAgainstARunOfAnotherUserThanThePoolsOwner() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.RUN_OWNER);
        pool.setOwner(ANOTHER_OWNER);

        assertThat(matcher(handler(PoolInstanceFilterType.RUN_OWNER, false))
                .findRejectingFilter(pool, run)).isPresent();
    }

    @Test
    public void shouldHoldARunOwnerFilterAgainstEveryRunWhenThePoolHasNoOwner() {
        final NodePool pool = filteredPool(PoolFilterOperator.AND, PoolInstanceFilterType.RUN_OWNER);

        assertThat(matcher(handler(PoolInstanceFilterType.RUN_OWNER, false))
                .findRejectingFilter(pool, run)).isPresent();
    }

    private PoolFilterMatcher matcher(final PoolFilterHandler... handlers) {
        return new PoolFilterMatcher(Arrays.asList(handlers));
    }

    @SuppressWarnings("unchecked")
    private PoolFilterHandler handler(final PoolInstanceFilterType type, final boolean matches) {
        final PoolFilterHandler handler = mock(PoolFilterHandler.class);
        doReturn(type).when(handler).type();
        doReturn(matches).when(handler).matches(any(), any());
        return handler;
    }

    private static NodePool pool() {
        final NodePool pool = new NodePool();
        pool.setId(ID);
        pool.setName(TEST_STRING);
        return pool;
    }

    /** A pool with one filter per given type, in that order, combined with the given operator. */
    private static NodePool filteredPool(final PoolFilterOperator operator, final PoolInstanceFilterType... types) {
        final List<PoolInstanceFilter> filters = Arrays.stream(types)
                .map(type -> {
                    final PoolInstanceFilter filter = mock(PoolInstanceFilter.class);
                    doReturn(type).when(filter).getType();
                    return filter;
                })
                .collect(Collectors.toList());
        final NodePool pool = pool();
        pool.setFilter(new PoolFilter(operator, filters));
        return pool;
    }
}
