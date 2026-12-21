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
import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilter;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilterType;
import com.epam.pipeline.entity.configuration.PipeConfValueVO;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.test.creator.pipeline.PipelineCreatorUtils.getPipelineRun;
import static java.util.Arrays.asList;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class RunPoolCompatibilityServiceTest {

    private static final String INSTANCE_TYPE = "m5.large";
    private static final String OTHER_INSTANCE_TYPE = "other.type";
    private static final Long REGION_ID = ID;
    private static final Long OTHER_REGION_ID = 42L;
    private static final int POOL_DISK = 100;
    private static final String POOL_NAME = "pool";
    private static final String POOL_AMI = "ami-pool";
    private static final String OTHER_AMI = "ami-other";
    private static final String POOL_PARAMETER = "CP_CAP_POOL_PARAMETER";
    private static final String EMPTY_POOL_PARAMETER = "CP_CAP_POOL_PARAMETER_EMPTY";
    private static final String POOL_PARAMETER_VALUE = "pool-value";
    private static final String CALLER_PARAMETER_VALUE = "caller-value";

    private final NodePoolManager nodePoolManager = mock(NodePoolManager.class);
    private final PoolFilterMatcher poolFilterMatcher = mock(PoolFilterMatcher.class);
    private final MessageHelper messageHelper = mock(MessageHelper.class);
    private final RunPoolCompatibilityService service =
            new RunPoolCompatibilityService(nodePoolManager, poolFilterMatcher, messageHelper);

    private final PipelineConfiguration configuration = configuration();
    private final PipelineRun run = getPipelineRun(ID);

    @Test
    public void shouldResolveNoPoolWhenTheRunNamesNone() {
        assertThat(service.resolvePoolForRun(configuration), is(Optional.empty()));

        verify(nodePoolManager, never()).find(any());
    }

    @Test
    public void shouldResolveNoPoolWhenThePoolParameterIsBlank() {
        setPoolIdParameter("");

        assertThat(service.resolvePoolForRun(configuration), is(Optional.empty()));

        verify(nodePoolManager, never()).find(any());
    }

    @Test
    public void shouldResolveNoPoolForARunThatOnlyPinsAPoolsNodeSelector() {
        // binding a run to a pool is the pool parameter's job alone - a selector the request pinned itself is left
        // to the Kubernetes scheduler, and no pool check applies to such a run
        configuration.setPodAssignPolicy(selectorPolicy(KubernetesConstants.NODE_POOL_ID_LABEL,
                String.valueOf(ID_2)));

        assertThat(service.resolvePoolForRun(configuration), is(Optional.empty()));

        verify(nodePoolManager, never()).find(any());
    }

    @Test
    public void shouldRejectAnUnknownPool() {
        setPoolIdParameter(String.valueOf(ID_2));
        doReturn(Optional.empty()).when(nodePoolManager).find(ID_2);

        assertThrows(IllegalArgumentException.class, () -> service.resolvePoolForRun(configuration));
    }

    @Test
    public void shouldRejectAMalformedPoolId() {
        setPoolIdParameter("not-a-number");

        assertThrows(IllegalArgumentException.class, () -> service.resolvePoolForRun(configuration));
        verify(nodePoolManager, never()).find(any());
    }

    @Test
    public void shouldRejectAPoolWhoseInstanceTypeDoesNotMatchTheRun() {
        configuration.setInstanceType(INSTANCE_TYPE);
        mockPool(poolWithInstanceType(OTHER_INSTANCE_TYPE));

        assertThrows(IllegalArgumentException.class, () -> service.resolvePoolForRun(configuration));
    }

    @Test
    public void shouldAcceptAPoolWhoseInstanceTypeMatchesTheRun() {
        configuration.setInstanceType(INSTANCE_TYPE);
        final NodePool pool = poolWithInstanceType(INSTANCE_TYPE);
        mockPool(pool);

        assertThat(service.resolvePoolForRun(configuration), is(Optional.of(pool)));
    }

    @Test
    public void shouldNotCheckTheInstanceTypeWhenTheRunRequestsNone() {
        // there is nothing concrete to compare, so a pool of any instance type must be accepted
        mockPool(poolWithInstanceType(OTHER_INSTANCE_TYPE));

        assertTrue(service.resolvePoolForRun(configuration).isPresent());
    }

    @Test
    public void shouldRejectAPoolWhoseRegionDoesNotMatchTheRun() {
        mockPool(poolWithRegion(OTHER_REGION_ID));

        assertThrows(IllegalArgumentException.class, () -> service.resolvePoolForRun(configuration));
    }

    @Test
    public void shouldAcceptAPoolWhoseRegionMatchesTheRun() {
        mockPool(poolWithRegion(REGION_ID));

        assertTrue(service.resolvePoolForRun(configuration).isPresent());
    }

    @Test
    public void shouldRejectAPoolWhoseDiskIsSmallerThanTheRunRequests() {
        configuration.setInstanceDisk(String.valueOf(POOL_DISK + 1));
        mockPool(poolWithRegion(REGION_ID));

        assertThrows(IllegalArgumentException.class, () -> service.resolvePoolForRun(configuration));
    }

    @Test
    public void shouldAcceptAPoolWhoseDiskIsAsBigAsTheRunRequests() {
        configuration.setInstanceDisk(String.valueOf(POOL_DISK));
        mockPool(poolWithRegion(REGION_ID));

        assertTrue(service.resolvePoolForRun(configuration).isPresent());
    }

    @Test
    public void shouldRejectAPoolWhoseImageIsNotTheOneTheRunRequests() {
        configuration.setInstanceImage(OTHER_AMI);
        mockPool(poolWithAmi(POOL_AMI));

        assertThrows(IllegalArgumentException.class, () -> service.resolvePoolForRun(configuration));
    }

    @Test
    public void shouldAcceptAPoolWhoseImageIsTheOneTheRunRequests() {
        configuration.setInstanceImage(POOL_AMI);
        mockPool(poolWithAmi(POOL_AMI));

        assertTrue(service.resolvePoolForRun(configuration).isPresent());
    }

    @Test
    public void shouldNotCheckTheImageWhenTheRunRequestsNone() {
        mockPool(poolWithAmi(POOL_AMI));

        assertTrue(service.resolvePoolForRun(configuration).isPresent());
    }

    @Test
    public void shouldApplyThePoolsOwnPodAssignPolicy() {
        mockPool(poolWithAssignPolicy(poolIdSelectorPolicy(ID_2)));

        service.resolvePoolForRun(configuration);

        assertTrue(configuration.getPodAssignPolicy()
                .isMatch(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(ID_2)));
    }

    @Test
    public void shouldOverrideACallerSuppliedPodAssignPolicyWithThePoolsOwn() {
        configuration.setPodAssignPolicy(selectorPolicy("custom-label", "custom-value"));
        mockPool(poolWithAssignPolicy(poolIdSelectorPolicy(ID_2)));

        service.resolvePoolForRun(configuration);

        assertTrue(configuration.getPodAssignPolicy()
                .isMatch(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(ID_2)));
    }

    @Test
    public void shouldLeaveThePodAssignPolicyAloneWhenThePoolHasNoLaunchConfig() {
        mockPool(poolWithInstanceType(null));

        service.resolvePoolForRun(configuration);

        assertThat(configuration.getPodAssignPolicy(), is((RunContainerSpec) null));
    }

    @Test
    public void shouldApplyThePoolsAdditionalParameters() {
        mockPool(poolWithAdditionalParameters(Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE)));

        service.resolvePoolForRun(configuration);

        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(POOL_PARAMETER_VALUE));
    }

    @Test
    public void shouldApplyBothThePoolsSelectorAndItsAdditionalParameters() {
        mockPool(poolWithLaunchConfig(poolIdSelectorPolicy(ID_2),
                Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE)));

        service.resolvePoolForRun(configuration);

        assertTrue(configuration.getPodAssignPolicy()
                .isMatch(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(ID_2)));
        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(POOL_PARAMETER_VALUE));
    }

    @Test
    public void shouldKeepACallerParameterThePoolAlsoDeclares() {
        setPoolIdParameter(String.valueOf(ID_2));
        configuration.getParameters().put(POOL_PARAMETER, new PipeConfValueVO(CALLER_PARAMETER_VALUE));
        doReturn(Optional.of(poolWithAdditionalParameters(
                Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE)))).when(nodePoolManager).find(ID_2);

        service.resolvePoolForRun(configuration);

        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(CALLER_PARAMETER_VALUE));
    }

    @Test
    public void shouldNotMutateTheParameterMapItWasGiven() {
        configuration.setParameters(Collections.singletonMap(
                PipelineRun.CP_CAP_POOL_ID, new PipeConfValueVO(String.valueOf(ID_2))));
        doReturn(Optional.of(poolWithAdditionalParameters(
                Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE)))).when(nodePoolManager).find(ID_2);

        service.resolvePoolForRun(configuration);

        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(POOL_PARAMETER_VALUE));
    }

    @Test
    public void shouldSkipAPoolParameterThatCarriesNoValue() {
        final Map<String, String> additionalParameters = new HashMap<>();
        additionalParameters.put(POOL_PARAMETER, null);
        additionalParameters.put(EMPTY_POOL_PARAMETER, "");
        mockPool(poolWithAdditionalParameters(additionalParameters));

        service.resolvePoolForRun(configuration);

        assertFalse(configuration.getParameters().containsKey(POOL_PARAMETER));
        assertFalse(configuration.getParameters().containsKey(EMPTY_POOL_PARAMETER));
    }

    @Test
    public void shouldLeaveTheParametersAloneWhenThePoolDeclaresNoneOfItsOwn() {
        mockPool(poolWithAdditionalParameters(Collections.emptyMap()));

        service.resolvePoolForRun(configuration);

        assertThat(configuration.getParameters().keySet(), is(Collections.singleton(PipelineRun.CP_CAP_POOL_ID)));
    }

    @Test
    public void shouldApplyNoAdditionalParametersWhenThePoolHasNoLaunchConfig() {
        setPoolIdParameter(String.valueOf(ID_2));
        configuration.getParameters().put(POOL_PARAMETER, new PipeConfValueVO(CALLER_PARAMETER_VALUE));
        doReturn(Optional.of(poolWithInstanceType(null))).when(nodePoolManager).find(ID_2);

        service.resolvePoolForRun(configuration);

        assertThat(configuration.getParameters().keySet(),
                is(new HashSet<>(asList(PipelineRun.CP_CAP_POOL_ID, POOL_PARAMETER))));
        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(CALLER_PARAMETER_VALUE));
    }

    @Test
    public void shouldRejectARunTheShareablePoolsFiltersDoNotAdmit() {
        // issue 5137's own reproduction: a run bound to a shareable pool whose filters admit someone else
        final NodePool pool = shareablePool();
        doReturn(Optional.of(poolFilter(PoolInstanceFilterType.RUN_OWNER)))
                .when(poolFilterMatcher).findRejectingFilter(pool, run);

        assertThrows(IllegalArgumentException.class, () -> service.checkFilters(pool, run));
        verify(messageHelper).getMessage(MessageConstants.ERROR_NODE_POOL_FILTER_MISMATCH, POOL_NAME,
                PoolInstanceFilterType.RUN_OWNER.name());
    }

    @Test
    public void shouldRejectARunAStandardPoolsFiltersDoNotAdmit() {
        // the same refusal, arriving at the launch instead of on a later autoscaler tick
        final NodePool pool = poolWithInstanceType(null);
        doReturn(Optional.of(poolFilter(PoolInstanceFilterType.DOCKER_IMAGE)))
                .when(poolFilterMatcher).findRejectingFilter(pool, run);

        assertThrows(IllegalArgumentException.class, () -> service.checkFilters(pool, run));
    }

    @Test
    public void shouldAcceptARunThePoolsFiltersAdmit() {
        final NodePool pool = shareablePool();

        service.checkFilters(pool, run);

        verify(poolFilterMatcher).findRejectingFilter(pool, run);
    }

    @Test
    public void shouldRejectAWorkerRunBoundToThePoolTheFiltersDoNotAdmit() {
        // pins that no run is exempt: a worker reaching here is one bound to the pool like any other, which is why
        // nothing in this service looks at the run's parent or its cluster
        final NodePool pool = shareablePool();
        run.setParentRunId(ID_2);
        doReturn(Optional.of(poolFilter(PoolInstanceFilterType.RUN_PARAMETER)))
                .when(poolFilterMatcher).findRejectingFilter(pool, run);

        assertThrows(IllegalArgumentException.class, () -> service.checkFilters(pool, run));
        verify(messageHelper).getMessage(MessageConstants.ERROR_NODE_POOL_FILTER_MISMATCH, POOL_NAME,
                PoolInstanceFilterType.RUN_PARAMETER.name());
    }

    private static PipelineConfiguration configuration() {
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setCloudRegionId(REGION_ID);
        return configuration;
    }

    private void mockPool(final NodePool pool) {
        setPoolIdParameter(String.valueOf(ID_2));
        doReturn(Optional.of(pool)).when(nodePoolManager).find(ID_2);
    }

    private void setPoolIdParameter(final String value) {
        final Map<String, PipeConfValueVO> parameters = new HashMap<>();
        parameters.put(PipelineRun.CP_CAP_POOL_ID, new PipeConfValueVO(value));
        configuration.setParameters(parameters);
    }

    private PoolInstanceFilter poolFilter(final PoolInstanceFilterType type) {
        final PoolInstanceFilter filter = mock(PoolInstanceFilter.class);
        doReturn(type).when(filter).getType();
        return filter;
    }

    private NodePool poolWithInstanceType(final String instanceType) {
        final NodePool pool = pool();
        pool.setInstanceType(instanceType);
        return pool;
    }

    private NodePool poolWithRegion(final Long regionId) {
        final NodePool pool = pool();
        pool.setRegionId(regionId);
        return pool;
    }

    private NodePool poolWithAmi(final String ami) {
        final NodePool pool = poolWithRegion(REGION_ID);
        final AMIConfiguration amiConfiguration = new AMIConfiguration();
        amiConfiguration.setAmi(ami);
        pool.setAmiConfiguration(amiConfiguration);
        return pool;
    }

    private NodePool poolWithAssignPolicy(final RunContainerSpec policy) {
        return poolWithLaunchConfig(policy, null);
    }

    private NodePool poolWithAdditionalParameters(final Map<String, String> additionalParameters) {
        return poolWithLaunchConfig(null, additionalParameters);
    }

    private NodePool poolWithLaunchConfig(final RunContainerSpec policy,
                                          final Map<String, String> additionalParameters) {
        final NodePool pool = pool();
        final NodePoolLaunchConfig launchConfig = new NodePoolLaunchConfig();
        launchConfig.setKubeAssignPolicy(policy);
        launchConfig.setAdditionalParameters(additionalParameters);
        pool.setLaunchConfig(launchConfig);
        return pool;
    }

    /** A pool whose nodes several runs share - the type whose filters issue 5137 reports as lost. */
    private NodePool shareablePool() {
        final NodePool pool = poolWithLaunchConfig(poolIdSelectorPolicy(ID_2), null);
        pool.setPoolType(NodePoolType.SHAREABLE_NODE);
        return pool;
    }

    private NodePool pool() {
        final NodePool pool = new NodePool();
        pool.setId(ID_2);
        pool.setName(POOL_NAME);
        pool.setInstanceDisk(POOL_DISK);
        return pool;
    }

    private RunContainerSpec poolIdSelectorPolicy(final Long poolId) {
        return selectorPolicy(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(poolId));
    }

    private RunContainerSpec selectorPolicy(final String label, final String value) {
        return RunContainerSpec.builder()
                .selector(RunContainerSpec.PodAssignSelector.builder()
                        .label(label)
                        .value(value)
                        .build())
                .build();
    }
}
