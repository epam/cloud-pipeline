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

import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.pool.InstanceRequest;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.RunningInstance;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.manager.ObjectCreatorUtils;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cluster.NodeDiskManager;
import com.epam.pipeline.manager.cluster.pool.NodePoolManager;
import com.epam.pipeline.manager.pipeline.PipelineRunCRUDService;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Arrays;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SuppressWarnings("PMD.UnusedPrivateField")
public class AutoscalerServiceImplTest {

    private static final String INSTANCE_TYPE = "m5.large";
    private static final String FALLBACK_TYPE_1 = "c5.large";
    private static final String FALLBACK_TYPE_2 = "r4.large";
    private static final int DEFAULT_INSTANCE_HDD = 30;
    private static final Long POOL_ID = 5L;
    private static final Long OTHER_POOL_ID = 6L;
    private static final int POOL_DISK = 500;
    private static final int RUN_DISK = 50;
    private static final int DISK_DELTA = 100;
    private static final String IMAGE = "library/tool:latest";
    private static final String POOL_AMI = "ami-0123456789abcdef0";

    @Mock
    private PreferenceManager preferenceManager;

    @Mock
    private CloudRegionManager cloudRegionManager;

    @Mock
    private PipelineRunManager pipelineRunManager;

    @Mock
    private PipelineRunCRUDService runCRUDService;

    @Mock
    private NodePoolManager nodePoolManager;

    @Mock
    private CloudFacade cloudFacade;

    @Mock
    private NodeDiskManager nodeDiskManager;

    @InjectMocks
    private AutoscalerServiceImpl autoscalerService;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        final AwsRegion defaultRegion = ObjectCreatorUtils.getDefaultAwsRegion();
        defaultRegion.setId(1L);
        when(cloudRegionManager.loadDefaultRegion()).thenReturn(defaultRegion);
        when(preferenceManager.getPreference(SystemPreferences.CLUSTER_INSTANCE_HDD)).thenReturn(DEFAULT_INSTANCE_HDD);
        when(preferenceManager.getPreference(SystemPreferences.CLUSTER_REASSIGN_DISK_DELTA)).thenReturn(DISK_DELTA);
    }

    @Test
    public void shouldMatchANodeOfTheRequiredPoolWhateverItsRequirementsSay() {
        assertThat(autoscalerService.requirementsMatch(poolNode(), request(POOL_ID))).isTrue();
    }

    @Test
    public void shouldMatchANodeOfAnotherPoolByItsRequirements() {
        assertThat(autoscalerService.requirementsMatch(poolNode(), request(OTHER_POOL_ID))).isFalse();
        assertThat(autoscalerService.requirementsMatch(poolNode(), request(null))).isFalse();
    }

    @Test
    public void shouldMatchANodeOfTheRequiredPoolWithItsOwnAmiToARunThatAsksForNone() {
        final RunningInstance node = poolNodeWithAmi();
        final InstanceRequest request = request(POOL_ID);
        request.getInstance().setEffectiveNodeDisk(POOL_DISK);

        assertThat(autoscalerService.requirementsMatch(node, request)).isTrue();
    }

    @Test
    public void shouldNotMatchANodeOfAPoolWithItsOwnAmiToAnUnboundRunThatAsksForNone() {
        final RunningInstance node = poolNodeWithAmi();
        final InstanceRequest request = request(null);
        request.getInstance().setEffectiveNodeDisk(POOL_DISK);

        assertThat(autoscalerService.requirementsMatch(node, request)).isFalse();
    }

    @Test
    public void shouldStillPreferANodeOfTheRequiredPoolWithTheImagePulled() {
        final InstanceRequest request = request(POOL_ID);
        request.setRequestedImage(IMAGE);
        final RunningInstance withImage = poolNode();
        withImage.setPrePulledImages(Collections.singleton(IMAGE));

        assertThat(autoscalerService.requirementsMatchWithImages(withImage, request)).isTrue();
        assertThat(autoscalerService.requirementsMatchWithImages(poolNode(), request)).isFalse();
    }

    @Test
    public void shouldNotSetFallbackInstanceTypesWhenFeatureIsDisabled() {
        when(preferenceManager.getPreference(SystemPreferences.CLUSTER_FALLBACK_INSTANCE_TYPES_MAX_COUNT))
                .thenReturn(-1);

        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setInstanceType(INSTANCE_TYPE);
        configuration.setFallbackInstanceTypes(Arrays.asList(FALLBACK_TYPE_1, FALLBACK_TYPE_2));

        final RunInstance instance = autoscalerService.configurationToInstance(configuration);

        assertThat(instance.getFallbackInstanceTypes()).isNullOrEmpty();
    }

    @Test
    public void shouldSetFallbackInstanceTypesWhenFeatureIsEnabled() {
        when(preferenceManager.getPreference(SystemPreferences.CLUSTER_FALLBACK_INSTANCE_TYPES_MAX_COUNT))
                .thenReturn(5);

        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setInstanceType(INSTANCE_TYPE);
        configuration.setFallbackInstanceTypes(Arrays.asList(FALLBACK_TYPE_1, FALLBACK_TYPE_2));

        final RunInstance instance = autoscalerService.configurationToInstance(configuration);

        assertThat(instance.getFallbackInstanceTypes())
                .containsExactlyInAnyOrder(FALLBACK_TYPE_1, FALLBACK_TYPE_2);
    }

    @Test
    public void shouldSetNullFallbackInstanceTypesWhenNoneProvidedAndFeatureIsEnabled() {
        when(preferenceManager.getPreference(SystemPreferences.CLUSTER_FALLBACK_INSTANCE_TYPES_MAX_COUNT))
                .thenReturn(5);

        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setInstanceType(INSTANCE_TYPE);

        final RunInstance instance = autoscalerService.configurationToInstance(configuration);

        assertThat(instance.getFallbackInstanceTypes()).isNullOrEmpty();
    }

    /** A node of pool {@link #POOL_ID} whose disk is too big for {@link #request} by the delta rule. */
    private static RunningInstance poolNode() {
        final NodePool pool = new NodePool();
        pool.setId(POOL_ID);
        pool.setInstanceType(INSTANCE_TYPE);
        pool.setInstanceDisk(POOL_DISK);
        pool.setRegionId(1L);
        pool.setDockerImages(Collections.emptySet());
        return pool.toRunningInstance();
    }

    /** A node of pool {@link #POOL_ID} that fits {@link #request} by disk, but runs the pool's own AMI. */
    private static RunningInstance poolNodeWithAmi() {
        final NodePool pool = new NodePool();
        pool.setId(POOL_ID);
        pool.setInstanceType(INSTANCE_TYPE);
        pool.setInstanceDisk(POOL_DISK);
        pool.setRegionId(1L);
        pool.setDockerImages(Collections.emptySet());
        final AMIConfiguration amiConfiguration = new AMIConfiguration();
        amiConfiguration.setAmi(POOL_AMI);
        pool.setAmiConfiguration(amiConfiguration);
        return pool.toRunningInstance();
    }

    private static InstanceRequest request(final Long requiredPoolId) {
        final RunInstance instance = new RunInstance();
        instance.setNodeType(INSTANCE_TYPE);
        instance.setEffectiveNodeDisk(RUN_DISK);
        instance.setCloudRegionId(1L);
        instance.setSpot(false);
        final InstanceRequest request = new InstanceRequest();
        request.setInstance(instance);
        request.setRequiredPoolId(requiredPoolId);
        return request;
    }
}
