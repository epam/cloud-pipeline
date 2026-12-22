/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.pipeline;

import com.epam.pipeline.acl.folder.FolderApiService;
import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.dao.pipeline.PipelineRunDao;
import com.epam.pipeline.entity.BaseEntity;
import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.InstanceOffer;
import com.epam.pipeline.entity.cluster.InstancePrice;
import com.epam.pipeline.entity.cluster.PriceType;
import com.epam.pipeline.entity.configuration.PipeConfValueVO;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.contextual.ContextualPreferenceExternalResource;
import com.epam.pipeline.entity.metadata.FolderWithMetadata;
import com.epam.pipeline.entity.notification.NotificationType;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.pipeline.run.PipelineStartNotificationRequest;
import com.epam.pipeline.entity.pipeline.run.RunStatus;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec;
import com.epam.pipeline.entity.pipeline.run.parameter.PipelineRunParameter;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilter;
import com.epam.pipeline.entity.cluster.pool.filter.instancefilter.PoolInstanceFilterType;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.manager.cloud.aws.capacityreservation.AwsCapacityReservationService;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.pool.NodePoolManager;
import com.epam.pipeline.manager.cluster.pool.PoolFilterMatcher;
import com.epam.pipeline.manager.cluster.pool.RunPoolCompatibilityService;
import com.epam.pipeline.manager.credits.PlatformUsageCreditsLaunchService;
import com.epam.pipeline.manager.datastorage.DataStorageManager;
import com.epam.pipeline.manager.docker.ToolVersionManager;
import com.epam.pipeline.manager.execution.PipelineLauncher;
import com.epam.pipeline.manager.git.GitManager;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.manager.notification.ContextualNotificationRegistrationManager;
import com.epam.pipeline.manager.preference.AbstractSystemPreference;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.CheckPermissionHelper;
import com.epam.pipeline.manager.security.run.RunPermissionManager;
import org.apache.commons.collections4.ListUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static com.epam.pipeline.entity.contextual.ContextualPreferenceLevel.REGION;
import static com.epam.pipeline.entity.contextual.ContextualPreferenceLevel.TOOL;
import static com.epam.pipeline.manager.preference.SystemPreferences.CLUSTER_DOCKER_EXTRA_MULTI;
import static com.epam.pipeline.manager.preference.SystemPreferences.CLUSTER_FALLBACK_INSTANCE_TYPES_MAX_COUNT;
import static com.epam.pipeline.manager.preference.SystemPreferences.CLUSTER_INSTANCE_HDD_EXTRA_MULTI;
import static com.epam.pipeline.manager.preference.SystemPreferences.CLUSTER_SPOT;
import static com.epam.pipeline.manager.preference.SystemPreferences.COMMIT_TIMEOUT;
import static com.epam.pipeline.manager.preference.SystemPreferences.LAUNCH_DOCKER_IMAGE_PIN_DIGEST;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_3;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_NAME;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.test.creator.configuration.ConfigurationCreatorUtils.getPipelineConfiguration;
import static com.epam.pipeline.test.creator.docker.DockerCreatorUtils.VERSION;
import static com.epam.pipeline.test.creator.docker.DockerCreatorUtils.getTool;
import static com.epam.pipeline.test.creator.pipeline.PipelineCreatorUtils.getPipelineRun;
import static com.epam.pipeline.test.creator.pipeline.PipelineCreatorUtils.getPipelineRunWithInstance;
import static com.epam.pipeline.test.creator.region.RegionCreatorUtils.getDefaultAwsRegion;
import static com.epam.pipeline.test.creator.region.RegionCreatorUtils.getNonDefaultAwsRegion;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static java.lang.Integer.parseInt;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toMap;
import static org.hamcrest.core.Is.is;
import static org.hamcrest.core.IsNull.notNullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.quality.Strictness.LENIENT;

@SuppressWarnings("PMD.UnusedPrivateField")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = LENIENT)  // Ignores unused stubs; remove after per-test refactoring
public class PipelineRunManagerLaunchTest {
    private static final float PRICE_PER_HOUR = 12F;
    private static final float COMPUTE_PRICE_PER_HOUR = 11F;
    private static final float DISK_PRICE_PER_HOUR = 1F;
    private static final long REGION_ID = 1L;
    private static final long NON_ALLOWED_REGION_ID = 2L;
    private static final long NON_DEFAULT_REGION_ID = 3L;
    private static final String INSTANCE_TYPE = "m5.large";
    private static final long PARENT_RUN_ID = 5L;
    private static final String INSTANCE_DISK = "1";
    private static final int POOL_DISK = 100;
    private static final String POOL_NAME = "pool";
    private static final String CLUSTER_ID = "7";
    private static final String PARENT_RUN_ID_PARAMETER = "parent-id";
    private static final String PERMISSION_NAME = "READ";
    private static final String SPOT = PriceType.SPOT.getLiteral();
    private static final String ON_DEMAND = PriceType.ON_DEMAND.getLiteral();
    private static final String DEFAULT_COMMAND = "sleep";
    private static final String TEST_USER = "user";
    private static final String TEST_USER_2 = "user2";
    private static final String IMAGE = "testImage";
    private static final String DIGEST = "sha256:digest";
    private static final String ANOTHER_DIGEST = "sha256:another";
    private static final String DEFAULT_VERSION = "defaultVersion";
    private static final String STRING_TYPE = "string";
    private static final String RESOLVED_VALUE = "resolved";
    private static final LocalDateTime TEST_PERIOD = LocalDateTime.of(2019, 4, 2, 0, 0);
    private static final LocalDateTime TEST_PERIOD_18 = TEST_PERIOD.plusHours(18);
    private static final int HOURS_18 = 18;
    private static final RunStatus TEST_STATUS_1 = new RunStatus(ID, TaskStatus.RUNNING, null, TEST_PERIOD);
    private static final RunStatus TEST_STATUS_2 = new RunStatus(ID, TaskStatus.STOPPED, null,
            TEST_PERIOD.plusHours(HOURS_18));
    private static final RunStatus TEST_STATUS_3 = new RunStatus(ID_2, TaskStatus.RUNNING, null,
            TEST_PERIOD.plusHours(HOURS_18));
    private static final long PIPELINE_ID = 1L;
    private static final long FOLDER_ID = 1L;
    private static final String POOL_PARAMETER = "CP_CAP_POOL_PARAMETER";
    private static final String EMPTY_POOL_PARAMETER = "CP_CAP_POOL_PARAMETER_EMPTY";
    private static final String POOL_PARAMETER_VALUE = "pool-value";
    private static final String CALLER_PARAMETER_VALUE = "caller-value";

    @InjectMocks
    private final PipelineRunManager pipelineRunManager = new PipelineRunManager();

    @Mock
    private ToolManager toolManager;

    @Mock
    private AuthManager securityManager;

    @Mock
    private RunPermissionManager permissionManager;

    @Mock
    private DataStorageManager dataStorageManager;

    @Mock
    private PipelineConfigurationManager pipelineConfigurationManager;

    @Mock
    private MessageHelper messageHelper;

    @Mock
    private InstanceOfferManager instanceOfferManager;

    @Mock
    private PipelineLauncher pipelineLauncher;

    @Mock
    private CloudRegionManager cloudRegionManager;

    @Mock
    private ToolVersionManager toolVersionManager;

    @Mock
    private CheckPermissionHelper permissionHelper;

    @Mock
    private PipelineRunDao pipelineRunDao;

    @Mock
    private PreferenceManager preferenceManager;

    @Mock
    private RunStatusManager runStatusManager;

    @Mock
    private PipelineVersionManager pipelineVersionManager;

    @Mock
    private GitManager gitManager;

    @Mock
    private ContextualNotificationRegistrationManager contextualNotificationRegistrationManager;

    @Mock
    private FolderApiService folderApiService;

    @Mock
    private PlatformUsageCreditsLaunchService platformUsageCreditsLaunchService;

    @Mock
    private RestartRunManager restartRunManager;

    @Mock
    private NodePoolManager nodePoolManager;

    @Mock
    private PoolFilterMatcher poolFilterMatcher;

    private final Tool tool = getTool(IMAGE, DEFAULT_COMMAND);
    private final AwsRegion defaultAwsRegion = getDefaultAwsRegion(ID);
    private final AwsRegion nonAllowedAwsRegion = getNonDefaultAwsRegion(ID_2);
    private final AwsRegion notDefaultAwsRegion = getNonDefaultAwsRegion(ID_3);
    private final PipelineConfiguration configuration = getPipelineConfiguration(
            IMAGE, INSTANCE_DISK, true, defaultAwsRegion.getId());
    private final PipelineConfiguration configurationWithoutRegion = getPipelineConfiguration(IMAGE, INSTANCE_DISK);
    private final InstancePrice price = new InstancePrice(configuration.getInstanceType(),
            parseInt(configuration.getInstanceDisk()), PRICE_PER_HOUR, COMPUTE_PRICE_PER_HOUR, DISK_PRICE_PER_HOUR);
    private final PipelineRun parentRun = getPipelineRunWithInstance(PARENT_RUN_ID, TEST_USER, NON_DEFAULT_REGION_ID);
    private final ContextualPreferenceExternalResource toolResource = new ContextualPreferenceExternalResource(
            TOOL, tool.getId().toString());
    private final ContextualPreferenceExternalResource defaultRegionResource =
            new ContextualPreferenceExternalResource(REGION, defaultAwsRegion.getId().toString());
    private final ContextualPreferenceExternalResource nonAllowedRegionResource =
            new ContextualPreferenceExternalResource(REGION, nonAllowedAwsRegion.getId().toString());
    private final List<ContextualPreferenceExternalResource> defaultRegionResources =
            singletonList(defaultRegionResource);
    private final List<ContextualPreferenceExternalResource> resources = asList(toolResource, defaultRegionResource);
    public static final PipelineStartNotificationRequest NOTIFICATION_REQUEST = new PipelineStartNotificationRequest(
            NotificationType.PIPELINE_RUN_STATUS, emptyList(), emptyList(), TEST_STRING, TEST_STRING);
    public static final List<PipelineStartNotificationRequest> NOTIFICATION_REQUESTS =
            singletonList(NOTIFICATION_REQUEST);

    @BeforeEach
    public void setUp() {
        //initMocks(this);

        mock(CLUSTER_DOCKER_EXTRA_MULTI);
        mock(CLUSTER_FALLBACK_INSTANCE_TYPES_MAX_COUNT);
        mock(CLUSTER_INSTANCE_HDD_EXTRA_MULTI);
        mock(CLUSTER_SPOT);
        mock(COMMIT_TIMEOUT);
        mock(configuration);
        mock(tool);
        mock(parentRun);
        mock(price);
        mock(defaultAwsRegion);
        mockRestricted(nonAllowedAwsRegion);
        mock(notDefaultAwsRegion);
        doReturn(defaultAwsRegion).when(cloudRegionManager).loadDefaultRegion();

        doReturn(true).when(instanceOfferManager)
                .isInstanceAllowed(anyString(), any(), any(), anyBoolean());
        doReturn(true).when(instanceOfferManager).isPriceTypeAllowed(anyString(), any(), anyBoolean());
        doReturn(true).when(permissionHelper).isAllowed(any(), any());
        doReturn(Optional.empty()).when(pipelineVersionManager).resolvePipelineVersion(any(), any());
        doReturn(true).when(preferenceManager).getPreference(LAUNCH_DOCKER_IMAGE_PIN_DIGEST);
        doReturn(Optional.empty()).when(toolManager).resolveImageDigest(any(), any());
        // the real service, not a mock: what is left here are claims about the launch - that it consults the pool
        // at all, in the right order, and with a run that is already built. The rules themselves are pinned by
        // RunPoolCompatibilityServiceTest.
        ReflectionTestUtils.setField(pipelineRunManager, "poolCompatibilityService",
                new RunPoolCompatibilityService(nodePoolManager, poolFilterMatcher, messageHelper));
    }

    @Test
    public void launchPipelineShouldPinDockerImageDigestBeforePodLaunch() {
        doReturn(DEFAULT_VERSION).when(toolManager).resolveDefaultVersion(tool);
        doReturn(Optional.of(DIGEST)).when(toolManager).resolveImageDigest(eq(tool.getImage()), any());
        final AtomicReference<String> launchedDigest = new AtomicReference<>();
        doAnswer(invocation -> {
            launchedDigest.set(((PipelineRun) invocation.getArguments()[0]).getActualDockerImageDigest());
            return DEFAULT_COMMAND;
        }).when(pipelineLauncher).launch(any(), any(), any(), any());

        final PipelineRun run = launchTool(configuration, INSTANCE_TYPE);

        assertEquals(DIGEST, launchedDigest.get());
        assertEquals(DIGEST, run.getActualDockerImageDigest());
        verify(toolManager).resolveImageDigest(tool.getImage(), DEFAULT_VERSION);
    }

    @Test
    public void launchPipelineShouldNotPinDockerImageDigestIfItIsNotResolved() {
        final PipelineRun run = launchTool(configuration, INSTANCE_TYPE);

        assertNull(run.getActualDockerImageDigest());
    }

    @Test
    public void launchPipelineShouldNotPinDockerImageDigestIfPinningIsDisabled() {
        doReturn(false).when(preferenceManager).getPreference(LAUNCH_DOCKER_IMAGE_PIN_DIGEST);
        doReturn(Optional.of(DIGEST)).when(toolManager).resolveImageDigest(eq(tool.getImage()), any());

        final PipelineRun run = launchTool(configuration, INSTANCE_TYPE);

        assertNull(run.getActualDockerImageDigest());
        verify(toolManager, never()).resolveImageDigest(anyString(), any());
    }

    @Test
    public void launchPipelineShouldValidateToolInstanceType() {
        launchTool(configuration, INSTANCE_TYPE);

        verify(instanceOfferManager).isToolInstanceAllowed(eq(INSTANCE_TYPE),
                eq(resources), eq(REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineShouldValidatePriceType() {
        launchTool(configuration, INSTANCE_TYPE);

        verify(instanceOfferManager).isPriceTypeAllowed(eq(SPOT), eq(resources), eq(false));
    }

    @Test
    public void launchPipelineShouldFailOnNotAllowedToolInstanceType() {
        doReturn(false).when(instanceOfferManager)
                .isToolInstanceAllowed(eq(INSTANCE_TYPE), eq(resources), eq(REGION_ID), eq(true));

        assertThrows(() -> launchTool(configuration, INSTANCE_TYPE));
        verify(instanceOfferManager)
                .isToolInstanceAllowed(eq(INSTANCE_TYPE), eq(resources), eq(REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineShouldNotValidateToolInstanceTypeIfItIsNotSpecified() {
        launchTool(configuration, null);

        verify(instanceOfferManager, times(0)).isInstanceAllowed(any(), eq(REGION_ID), eq(true));
        verify(instanceOfferManager, times(0)).isToolInstanceAllowed(any(), any(), eq(REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineShouldValidateToolInstanceTypeInTheSpecifiedRegion() {
        configuration.setCloudRegionId(NON_ALLOWED_REGION_ID);

        assertThrows(() -> launchTool(configuration, INSTANCE_TYPE));
        verify(instanceOfferManager).isToolInstanceAllowed(eq(INSTANCE_TYPE),
                eq(asList(toolResource, nonAllowedRegionResource)), eq(NON_ALLOWED_REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineShouldValidatePipelineInstanceType() {
        launchPipeline(configuration, INSTANCE_TYPE);

        verify(instanceOfferManager).isInstanceAllowed(eq(INSTANCE_TYPE),
                eq(defaultRegionResources), eq(REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineFromProjectShouldSetUpProjectId() {
        final FolderWithMetadata folder = new FolderWithMetadata();
        final Pipeline pipeline = new Pipeline(PIPELINE_ID);
        pipeline.setName(TEST_NAME);
        folder.setId(FOLDER_ID);
        doReturn(folder).when(folderApiService).getProject(eq(PIPELINE_ID), eq(AclClass.PIPELINE));
        doReturn(Optional.of(VERSION)).when(pipelineVersionManager).resolvePipelineVersion(eq(pipeline), any());
        doReturn(VERSION).when(gitManager).getRevisionName(any());

        final PipelineRun run = launchPipeline(configuration, pipeline, null, null, null);
        assertNotNull(run.getProjectId());
        assertEquals(FOLDER_ID, run.getProjectId().longValue());
    }

    @Test
    public void launchPipelineWithoutProjectShouldSetProjectIdAsNull() {
        doReturn(null).when(folderApiService).getProject(PIPELINE_ID, AclClass.PIPELINE);
        final PipelineRun run = launchPipeline(configuration, new Pipeline(PIPELINE_ID), null, null, null);
        assertNull(run.getProjectId());
    }

    @Test
    public void launchPipelineShouldValidatePipelineInstanceTypeInTheSpecifiedRegion() {
        configuration.setCloudRegionId(NON_ALLOWED_REGION_ID);
        doReturn(false).when(instanceOfferManager).isInstanceAllowed(eq(INSTANCE_TYPE),
                eq(singletonList(nonAllowedRegionResource)), eq(NON_ALLOWED_REGION_ID), eq(true));

        assertThrows(() -> launchPipeline(configuration, INSTANCE_TYPE));
        verify(instanceOfferManager).isInstanceAllowed(eq(INSTANCE_TYPE),
                eq(singletonList(nonAllowedRegionResource)), eq(NON_ALLOWED_REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineShouldFailOnNotAllowedInstanceType() {
        doReturn(false).when(instanceOfferManager).isInstanceAllowed(eq(INSTANCE_TYPE),
                eq(defaultRegionResources), eq(REGION_ID), eq(true));

        assertThrows(() -> launchPipeline(configuration, INSTANCE_TYPE));
        verify(instanceOfferManager).isInstanceAllowed(eq(INSTANCE_TYPE),
                eq(defaultRegionResources), eq(REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineShouldNotValidatePipelineInstanceTypeIfItIsNotSpecified() {
        launchPipeline(configuration, null);

        verify(instanceOfferManager, times(0)).isInstanceAllowed(any(), eq(REGION_ID), eq(true));
    }

    @Test
    public void launchPipelineShouldValidatePriceTypeAsOnDemandIfItIsNotSpecified() {
        configuration.setIsSpot(null);

        launchPipeline(configuration, INSTANCE_TYPE);
        verify(instanceOfferManager).isPriceTypeAllowed(eq(ON_DEMAND), eq(defaultRegionResources), eq(false));
    }

    @Test
    public void launchPipelineShouldFailOnNotAllowedPriceType() {
        doReturn(false).when(instanceOfferManager).isPriceTypeAllowed(eq(SPOT),
                eq(defaultRegionResources), eq(false));

        assertThrows(() -> launchPipeline(configuration, INSTANCE_TYPE));
        verify(instanceOfferManager).isPriceTypeAllowed(eq(SPOT), eq(defaultRegionResources), eq(false));
    }

    @Test
    public void launchPipelineShouldFailIfToolCloudRegionIsConfiguredAndItDiffersFromRunConfigurationOne() {
        final PipelineConfiguration toolConfiguration = new PipelineConfiguration();
        toolConfiguration.setCloudRegionId(NON_DEFAULT_REGION_ID);
        doReturn(toolConfiguration).when(pipelineConfigurationManager)
                .getConfigurationForTool(eq(tool), eq(configuration));

        assertThrows(() -> launchPipeline(configuration, null));
        assertThrows(() -> launchTool(configuration, null));
    }

    @Test
    public void launchPipelineShouldNotFailIfToolCloudRegionIsConfiguredAndItDiffersFromDefaultOne() {
        final PipelineConfiguration toolConfiguration = new PipelineConfiguration();
        toolConfiguration.setCloudRegionId(NON_DEFAULT_REGION_ID);
        doReturn(toolConfiguration).when(pipelineConfigurationManager)
                .getConfigurationForTool(eq(tool), eq(configurationWithoutRegion));

        launchPipeline(configurationWithoutRegion, null);
        launchTool(configurationWithoutRegion, null);

        verify(cloudRegionManager, times(4)).load(eq(NON_DEFAULT_REGION_ID));
        verify(permissionHelper, times(2)).isAdmin();
        verify(permissionHelper, times(2)).isAllowed(eq(PERMISSION_NAME), eq(notDefaultAwsRegion));
    }

    @Test
    public void launchPipelineShouldFailIfCloudRegionIsNotAllowed() {
        doReturn(false).when(permissionHelper).isAllowed(eq(PERMISSION_NAME), eq(defaultAwsRegion));

        assertThrows(() -> launchPipeline(configuration, null));
    }

    @Test
    public void runShouldUseCloudRegionFromConfiguration() {
        final PipelineRun pipelineRun = launchPipeline(configuration, INSTANCE_TYPE);

        assertThat(pipelineRun.getInstance().getCloudRegionId(), is(REGION_ID));

        verify(cloudRegionManager).load(eq(REGION_ID));
    }

    @Test
    public void workerRunShouldUseCloudRegionFromConfiguration() {
        final PipelineRun pipelineRun = launchPipelineWithParentId(configuration);

        assertThat(pipelineRun.getInstance().getCloudRegionId(), is(REGION_ID));
    }

    @Test
    public void runShouldUseDefaultCloudRegionIfThereIsNoParentRunAndNoRegionConfiguration() {
        final PipelineRun pipelineRun = launchPipeline(configurationWithoutRegion, INSTANCE_TYPE);

        assertThat(pipelineRun.getInstance().getCloudRegionId(), is(REGION_ID));

        verify(cloudRegionManager).loadDefaultRegion();
    }

    @Test
    public void workerRunShouldUseParentRunCloudRegionWithParentRunIdPassedExplicitlyIfThereIsNoRegionConfiguration() {
        final PipelineRun pipelineRun = launchPipelineWithParentId(configurationWithoutRegion);

        assertThat(pipelineRun.getInstance().getCloudRegionId(), is(NON_DEFAULT_REGION_ID));
    }

    @Test
    public void workerRunShouldUseParentRunCloudRegionWithParentRunIdPassedAsParameterIfThereIsNoRegionConfiguration() {
        final PipelineConfiguration configurationWithParentId = configurationWithoutRegion;
        final HashMap<String, PipeConfValueVO> parameters = new HashMap<>();
        parameters.put(PARENT_RUN_ID_PARAMETER, new PipeConfValueVO(Long.toString(PARENT_RUN_ID)));
        configurationWithParentId.setParameters(parameters);
        final PipelineRun pipelineRun = launchPipeline(configurationWithParentId, INSTANCE_TYPE);

        assertThat(pipelineRun.getInstance().getCloudRegionId(), is(NON_DEFAULT_REGION_ID));
    }

    @Test
    public void pipelineRunShouldDisablePauseIfRunLaunchedWithNonRunIdPodAssignPolicy() {
        final PipelineConfiguration configurationWithNonRunIdAssignPolicy = configuration;
        configurationWithNonRunIdAssignPolicy.setPodAssignPolicy(
            RunContainerSpec.builder()
                .selector(
                    RunContainerSpec.PodAssignSelector.builder()
                            .label(KubernetesConstants.CP_LABEL_PREFIX + "some-tag")
                            .value("some-value").build()
                ).build()
        );
        final PipelineRun pipelineRun = launchPipeline(configurationWithNonRunIdAssignPolicy, INSTANCE_TYPE);

        assertThat(pipelineRun.isPauseDisabled(), is(true));
        assertThat(pipelineRun.isNonPause(), is(true));
    }

    @Test
    public void pipelineRunShouldNotDisablePauseIfRunLaunchedRunIdPodAssignPolicy() {
        final PipelineRun pipelineRun = launchPipeline(configuration, INSTANCE_TYPE);

        assertThat(pipelineRun.isPauseDisabled(), is(false));
        assertThat(pipelineRun.isNonPause(), is(false));
    }

    @Test
    public void pipelineRunShouldDisablePauseIfRunIsBoundToAPoolLaunchingIntoAReservation() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(poolTargetingReservation())).when(nodePoolManager).find(ID_2);

        final PipelineRun pipelineRun = launchPipeline(configuration, INSTANCE_TYPE);

        assertThat(pipelineRun.isPauseDisabled(), is(true));
        assertThat(pipelineRun.isNonPause(), is(true));
    }

    @Test
    public void pipelineRunShouldNotDisablePauseIfRunIsBoundToAnOrdinaryPool() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(poolWithInstanceType(INSTANCE_TYPE))).when(nodePoolManager).find(ID_2);

        final PipelineRun pipelineRun = launchPipeline(configuration, INSTANCE_TYPE);

        assertThat(pipelineRun.isPauseDisabled(), is(false));
        assertThat(pipelineRun.isNonPause(), is(false));
    }

    @Test
    public void launchPipelineShouldRegisterNotificationsRequestsIfSpecified() {
        final PipelineRun pipelineRun = launchPipelineWithNotificationRequests(configuration);

        verify(contextualNotificationRegistrationManager).register(eq(NOTIFICATION_REQUESTS), eq(pipelineRun));
    }

    @Test
    public void shouldLoadRunsActivityStats() {
        doReturn(asList(getPipelineRun(ID, TEST_USER), getPipelineRun(ID_2, TEST_USER)))
                .when(pipelineRunDao).loadPipelineRunsActiveInPeriod(eq(TEST_PERIOD), eq(TEST_PERIOD_18), eq(false));
        doReturn(getStatusMap()).when(runStatusManager).loadRunStatus(anyList(), anyBoolean());

        Map<Long, PipelineRun> runMap = pipelineRunManager
                .loadRunsActivityStats(TEST_PERIOD, TEST_PERIOD_18, false).stream()
                .collect(toMap(BaseEntity::getId, identity()));

        assertEquals(asList(TEST_STATUS_1, TEST_STATUS_2), runMap.get(ID).getRunStatuses());
        assertEquals(singletonList(TEST_STATUS_3), runMap.get(ID_2).getRunStatuses());

        verify(pipelineRunDao).loadPipelineRunsActiveInPeriod(
                any(LocalDateTime.class), any(LocalDateTime.class), anyBoolean());
        verify(runStatusManager).loadRunStatus(anyList(), anyBoolean());
    }

    @Test
    public void shouldSetOriginalOwnerCorrectly() {
        doReturn(TEST_USER).when(securityManager).getAuthorizedUser();
        doReturn(SystemPreferences.LAUNCH_ORIGINAL_OWNER_PARAMETER.getDefaultValue())
                .when(preferenceManager).getPreference(SystemPreferences.LAUNCH_ORIGINAL_OWNER_PARAMETER);

        final PipelineConfiguration configuration = getPipelineConfiguration(
                IMAGE, INSTANCE_DISK, true, defaultAwsRegion.getId()
        );

        PipelineRun pipelineRun = launchTool(configuration, INSTANCE_TYPE);
        assertEquals(pipelineRun.getOriginalOwner(), TEST_USER);

        configuration.setParameters(
            Collections.singletonMap(
                SystemPreferences.LAUNCH_ORIGINAL_OWNER_PARAMETER.getDefaultValue(),
                new PipeConfValueVO(TEST_USER_2)
            )
        );
        pipelineRun = launchTool(configuration, INSTANCE_TYPE);
        assertEquals(pipelineRun.getOriginalOwner(), TEST_USER_2);
    }

    @Test
    public void launchPipelineDoesNotValidateAnyPoolWhenTheParameterIsAbsent() {
        launchPipeline(configuration, INSTANCE_TYPE);

        verify(nodePoolManager, never()).find(any());
    }

    @Test
    public void launchPipelineRejectsARunTheShareablePoolsFiltersDoNotAdmit() {
        // issue 5137's own reproduction: a run naming a shareable pool whose filters admit someone else
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(shareablePool())).when(nodePoolManager).find(ID_2);
        doReturn(Optional.of(poolFilter(PoolInstanceFilterType.RUN_OWNER)))
                .when(poolFilterMatcher).findRejectingFilter(any(), any());

        assertThrows(IllegalArgumentException.class, () -> launchPipeline(configuration, INSTANCE_TYPE));
        verify(pipelineLauncher, never()).launch(any(), any(), any(), any());
        verify(pipelineRunDao, never()).createPipelineRun(any());
        verify(messageHelper).getMessage(MessageConstants.ERROR_NODE_POOL_FILTER_MISMATCH, POOL_NAME,
                PoolInstanceFilterType.RUN_OWNER.name());
    }

    @Test
    public void launchPipelineAsksNoFilterAboutAClusterWorkerThatInheritedNoPool() {
        // the usual case, since a worker's parameters are rebuilt as a subset of its master's and the pool
        // parameter is not among them (PipelineConfigurationManagerTest covers that drop): bound to no pool, the
        // worker has no filters to be asked about
        doReturn(Optional.of(poolFilter(PoolInstanceFilterType.RUN_PARAMETER)))
                .when(poolFilterMatcher).findRejectingFilter(any(), any());

        assertNotNull(launchClusterWorker(configuration));

        verify(nodePoolManager, never()).find(any());
        verify(poolFilterMatcher, never()).findRejectingFilter(any(), any());
    }

    @Test
    public void launchPipelineRejectsAClusterWorkerThatInheritedAPoolWhoseFiltersDoNotAdmitIt() {
        // pins that a cluster launch buys no exemption: where CP_CAP_POOL_ID was named inheritable the worker
        // arrives bound to the pool, and the launch refuses it as it refuses any other run
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(shareablePool())).when(nodePoolManager).find(ID_2);
        doReturn(Optional.of(poolFilter(PoolInstanceFilterType.RUN_PARAMETER)))
                .when(poolFilterMatcher).findRejectingFilter(any(), any());

        assertThrows(IllegalArgumentException.class, () -> launchClusterWorker(configuration));
        verify(pipelineLauncher, never()).launch(any(), any(), any(), any());
        verify(pipelineRunDao, never()).createPipelineRun(any());
    }

    @Test
    public void launchPipelineAsksThePoolsFiltersAboutTheRunItIsAboutToLaunch() {
        doReturn(TEST_USER).when(securityManager).getAuthorizedUser();
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        final NodePool pool = shareablePool();
        doReturn(Optional.of(pool)).when(nodePoolManager).find(ID_2);
        final ArgumentCaptor<PipelineRun> captor = ArgumentCaptor.forClass(PipelineRun.class);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        verify(poolFilterMatcher).findRejectingFilter(eq(pool), captor.capture());
        // the filters read these, so the run they are asked about must already carry them
        final PipelineRun asked = captor.getValue();
        assertThat(asked.getOwner(), is(TEST_USER));
        assertThat(asked.getActualDockerImage(), is(notNullValue()));
        assertThat(runParameterValue(asked, PipelineRun.CP_CAP_POOL_ID), is(String.valueOf(ID_2)));
    }

    @Test
    public void launchPipelineAsksNoFilterAboutARunBoundToNoPool() {
        // the launch unwraps the pool itself, so this is the only place the "no pool, no filters" guarantee can
        // be asserted: checkFilters takes a pool and cannot be asked the question
        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        verify(poolFilterMatcher, never()).findRejectingFilter(any(), any());
    }

    @Test
    public void launchPipelineKeepsTheDefaultPodAssignPolicyWhenThePoolHasNoLaunchConfig() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(poolWithInstanceType(null))).when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertTrue(configuration.getPodAssignPolicy().isMatch(KubernetesConstants.RUN_ID_LABEL));
    }

    @Test
    public void launchPipelineAppliesThePoolsAdditionalParameters() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(poolWithAdditionalParameters(
                Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE))))
                .when(nodePoolManager).find(ID_2);

        final PipelineRun run = launchPipeline(configuration, INSTANCE_TYPE);

        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(POOL_PARAMETER_VALUE));
        assertThat(configuration.getParameters().get(PipelineRun.CP_CAP_POOL_ID).getValue(),
                is(String.valueOf(ID_2)));
        assertThat(runParameterValue(run, POOL_PARAMETER), is(POOL_PARAMETER_VALUE));
    }

    @Test
    public void launchPipelineAppliesThePoolsOwnPodAssignPolicy() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(shareablePool())).when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertTrue(configuration.getPodAssignPolicy()
                .isMatch(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(ID_2)));
    }

    @Test
    public void launchPipelineAppliesBothThePoolsSelectorAndItsAdditionalParameters() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(poolWithLaunchConfig(poolIdSelectorPolicy(ID_2),
                Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE))))
                .when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertTrue(configuration.getPodAssignPolicy()
                .isMatch(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(ID_2)));
        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(POOL_PARAMETER_VALUE));
    }

    @Test
    public void launchPipelineOverridesACallerSuppliedPodAssignPolicyWithThePoolsOwn() {
        configuration.setPodAssignPolicy(RunContainerSpec.builder()
                .selector(RunContainerSpec.PodAssignSelector.builder()
                        .label("custom-label")
                        .value("custom-value")
                        .build())
                .build());
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(shareablePool())).when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertTrue(configuration.getPodAssignPolicy()
                .isMatch(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(ID_2)));
    }

    @Test
    public void launchPipelineKeepsACallerParameterThePoolAlsoDeclares() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        configuration.getParameters().put(POOL_PARAMETER, new PipeConfValueVO(CALLER_PARAMETER_VALUE));
        doReturn(Optional.of(poolWithAdditionalParameters(
                Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE))))
                .when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(CALLER_PARAMETER_VALUE));
    }

    @Test
    public void launchPipelineSkipsAPoolParameterThatCarriesNoValue() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        final Map<String, String> additionalParameters = new HashMap<>();
        additionalParameters.put(POOL_PARAMETER, null);
        additionalParameters.put(EMPTY_POOL_PARAMETER, "");
        doReturn(Optional.of(poolWithAdditionalParameters(additionalParameters)))
                .when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertFalse(configuration.getParameters().containsKey(POOL_PARAMETER));
        assertFalse(configuration.getParameters().containsKey(EMPTY_POOL_PARAMETER));
    }

    @Test
    public void launchPipelineAppliesNoAdditionalParametersWhenThePoolHasNoLaunchConfig() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        configuration.getParameters().put(POOL_PARAMETER, new PipeConfValueVO(CALLER_PARAMETER_VALUE));
        doReturn(Optional.of(poolWithInstanceType(null))).when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(CALLER_PARAMETER_VALUE));
    }

    @Test
    public void launchPipelineLeavesTheParametersAloneWhenThePoolDeclaresNoneOfItsOwn() {
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(poolWithAdditionalParameters(Collections.emptyMap())))
                .when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertThat(configuration.getParameters().keySet(), is(Collections.singleton(PipelineRun.CP_CAP_POOL_ID)));
    }

    @Test
    public void launchPipelineDoesNotMutateTheParameterMapTheRequestGave() {
        configuration.setParameters(Collections.singletonMap(
                PipelineRun.CP_CAP_POOL_ID, new PipeConfValueVO(String.valueOf(ID_2))));
        doReturn(Optional.of(poolWithAdditionalParameters(
                Collections.singletonMap(POOL_PARAMETER, POOL_PARAMETER_VALUE))))
                .when(nodePoolManager).find(ID_2);

        assertNotNull(launchPipeline(configuration, INSTANCE_TYPE));

        assertThat(configuration.getParameters().get(POOL_PARAMETER).getValue(), is(POOL_PARAMETER_VALUE));
    }

    @Test
    public void launchPipelineValidatesACapacityRequestThePoolSuppliesAgainstTheInstanceOffer() {
        final InstanceOffer offer = new InstanceOffer();
        offer.setInstanceType(INSTANCE_TYPE);
        offer.setVCPU(2);
        doReturn(Optional.of(offer)).when(instanceOfferManager).findOffer(anyString(), anyLong());
        setPoolIdParameter(configuration, String.valueOf(ID_2));
        doReturn(Optional.of(poolWithAdditionalParameters(
                Collections.singletonMap(PipelineRunManager.CP_CAP_REQUESTS_CPU, "1000"))))
                .when(nodePoolManager).find(ID_2);

        assertThrows(IllegalArgumentException.class, () -> launchPipeline(configuration, INSTANCE_TYPE));
    }

    private String runParameterValue(final PipelineRun run, final String name) {
        return ListUtils.emptyIfNull(run.getPipelineRunParameters()).stream()
                .filter(parameter -> name.equals(parameter.getName()))
                .map(PipelineRunParameter::getValue)
                .findFirst()
                .orElse(null);
    }

    private void setPoolIdParameter(final PipelineConfiguration configuration, final String value) {
        final Map<String, PipeConfValueVO> parameters = new HashMap<>();
        parameters.put(PipelineRun.CP_CAP_POOL_ID, new PipeConfValueVO(value));
        configuration.setParameters(parameters);
    }

    private NodePool poolWithInstanceType(final String instanceType) {
        final NodePool pool = new NodePool();
        pool.setInstanceDisk(POOL_DISK);
        pool.setId(ID_2);
        pool.setName(POOL_NAME);
        pool.setInstanceType(instanceType);
        return pool;
    }

    /**
     * A pool pointed at a reservation through its launch configuration alone, as an administrator may do by hand.
     */
    private NodePool poolTargetingReservation() {
        final NodePool pool = poolWithInstanceType(INSTANCE_TYPE);
        final AMIConfiguration amiConfiguration = new AMIConfiguration();
        amiConfiguration.setAdditionalSpec(Collections.singletonMap(
                AwsCapacityReservationService.CAPACITY_RESERVATION_SPECIFICATION, Collections.emptyMap()));
        pool.setAmiConfiguration(amiConfiguration);
        return pool;
    }

    private NodePool poolWithAdditionalParameters(final Map<String, String> additionalParameters) {
        return poolWithLaunchConfig(null, additionalParameters);
    }

    private NodePool poolWithLaunchConfig(final RunContainerSpec policy,
                                          final Map<String, String> additionalParameters) {
        final NodePool pool = new NodePool();
        pool.setInstanceDisk(POOL_DISK);
        pool.setId(ID_2);
        pool.setName(POOL_NAME);
        final NodePoolLaunchConfig launchConfig = new NodePoolLaunchConfig();
        launchConfig.setKubeAssignPolicy(policy);
        launchConfig.setAdditionalParameters(additionalParameters);
        pool.setLaunchConfig(launchConfig);
        return pool;
    }

    private NodePool shareablePool() {
        final NodePool pool = poolWithLaunchConfig(poolIdSelectorPolicy(ID_2), null);
        pool.setPoolType(NodePoolType.SHAREABLE_NODE);
        return pool;
    }

    private PoolInstanceFilter poolFilter(final PoolInstanceFilterType type) {
        final PoolInstanceFilter filter = Mockito.mock(PoolInstanceFilter.class);
        doReturn(type).when(filter).getType();
        return filter;
    }

    private RunContainerSpec poolIdSelectorPolicy(final Long poolId) {
        return RunContainerSpec.builder()
                .selector(RunContainerSpec.PodAssignSelector.builder()
                        .label(KubernetesConstants.NODE_POOL_ID_LABEL)
                        .value(String.valueOf(poolId))
                        .build())
                .build();
    }

    @Test
    public void restartRunShouldPreserveFallbackInstanceTypes() {
        final String fallbackType = "fallback.type";
        final PipelineRun run = getRunToRestart();
        run.getInstance().setFallbackInstanceTypes(singletonList(fallbackType));
        mockRestart();

        final PipelineRun restartedRun = pipelineRunManager.restartRun(run);

        assertNotNull(restartedRun.getInstance());
        assertThat(restartedRun.getInstance().getFallbackInstanceTypes(), is(singletonList(fallbackType)));
    }

    @Test
    public void restartRunShouldCopyParametersLoadedFromJson() {
        final PipelineRun run = getRunToRestart();
        run.setParams(null);
        final PipelineRunParameter parameter = new PipelineRunParameter(TEST_NAME, TEST_STRING, STRING_TYPE);
        parameter.setResolvedValue(RESOLVED_VALUE);
        run.setPipelineRunParameters(singletonList(parameter));
        mockRestart();

        final PipelineRun restartedRun = pipelineRunManager.restartRun(run);

        assertThat(restartedRun.getPipelineRunParameters().size(), is(1));
        final PipelineRunParameter restartedParameter = restartedRun.getPipelineRunParameters().get(0);
        assertNotSame(parameter, restartedParameter);
        assertEquals(TEST_NAME, restartedParameter.getName());
        assertEquals(TEST_STRING, restartedParameter.getValue());
        assertEquals(STRING_TYPE, restartedParameter.getType());
        assertEquals(RESOLVED_VALUE, restartedParameter.getResolvedValue());
    }

    @Test
    public void restartRunShouldParseParametersFromString() {
        final PipelineRun run = getRunToRestart();
        run.setPipelineRunParameters(null);
        run.setParams(TEST_NAME + "=" + TEST_STRING);
        mockRestart();

        final PipelineRun restartedRun = pipelineRunManager.restartRun(run);

        assertThat(restartedRun.getPipelineRunParameters().size(), is(1));
        assertEquals(TEST_NAME, restartedRun.getPipelineRunParameters().get(0).getName());
        assertEquals(TEST_STRING, restartedRun.getPipelineRunParameters().get(0).getValue());
    }

    @Test
    public void restartRunShouldKeepDockerImageDigestOfParentRun() {
        final PipelineRun run = getRunToRestart();
        run.setActualDockerImageDigest(DIGEST);
        mockRestart();
        doReturn(Optional.of(ANOTHER_DIGEST)).when(toolManager).resolveImageDigest(eq(IMAGE), any());

        final PipelineRun restartedRun = pipelineRunManager.restartRun(run);

        assertEquals(DIGEST, restartedRun.getActualDockerImageDigest());
        verify(toolManager, never()).resolveImageDigest(anyString(), any());
    }

    @Test
    public void restartRunShouldNotPinDockerImageDigestIfPinningIsDisabled() {
        final PipelineRun run = getRunToRestart();
        run.setActualDockerImageDigest(DIGEST);
        mockRestart();
        doReturn(false).when(preferenceManager).getPreference(LAUNCH_DOCKER_IMAGE_PIN_DIGEST);
        doReturn(Optional.of(ANOTHER_DIGEST)).when(toolManager).resolveImageDigest(eq(IMAGE), any());

        final PipelineRun restartedRun = pipelineRunManager.restartRun(run);

        assertNull(restartedRun.getActualDockerImageDigest());
        verify(toolManager, never()).resolveImageDigest(anyString(), any());
    }

    @Test
    public void restartRunShouldNotPinDockerImageDigestIfParentRunIsNotPinned() {
        final PipelineRun run = getRunToRestart();
        run.setActualDockerImageDigest(null);
        mockRestart();
        doReturn(Optional.of(ANOTHER_DIGEST)).when(toolManager).resolveImageDigest(eq(IMAGE), any());

        final PipelineRun restartedRun = pipelineRunManager.restartRun(run);

        assertNull(restartedRun.getActualDockerImageDigest());
        verify(toolManager, never()).resolveImageDigest(anyString(), any());
    }

    private PipelineRun getRunToRestart() {
        final RunInstance instance = new RunInstance();
        instance.setCloudRegionId(REGION_ID);
        instance.setCloudProvider(CloudProvider.AWS);
        instance.setNodeType(INSTANCE_TYPE);
        instance.setNodeDisk(parseInt(INSTANCE_DISK));
        instance.setEffectiveNodeDisk(parseInt(INSTANCE_DISK));

        final PipelineRun run = getPipelineRun(ID, TEST_USER);
        run.setInstance(instance);
        run.setDockerImage(IMAGE);
        run.setActualDockerImage(IMAGE);
        return run;
    }

    private void mockRestart() {
        doReturn(configuration).when(pipelineConfigurationManager).getConfigurationFromRun(any());
        doReturn(ID_2).when(pipelineRunDao).createRunId();
        doReturn(DEFAULT_COMMAND).when(pipelineLauncher).launch(any(), any(), any(), any());
    }

    private void mock(final InstancePrice price) {
        doReturn(price).when(instanceOfferManager).getInstanceEstimatedPrice(nullable(String.class),
            nullable(Integer.class), nullable(Boolean.class), nullable(Long.class));
    }

    private <T> void mock(final AbstractSystemPreference<T> preference) {
        doReturn(preference.getDefaultValue()).when(preferenceManager).getPreference(eq(preference));
    }

    private void mock(final AwsRegion region, final boolean isInstanceAllowed) {
        Long id = region.getId();
        doReturn(region).when(cloudRegionManager).load(eq(id));
        doReturn(isInstanceAllowed).when(instanceOfferManager).isInstanceAllowed(anyString(), eq(id), anyBoolean());
        doReturn(isInstanceAllowed).when(instanceOfferManager)
                .isToolInstanceAllowed(anyString(), any(), eq(id), anyBoolean());
    }

    private void mockRestricted(final AwsRegion region) {
        mock(region, false);
    }

    private void mock(final AwsRegion region) {
        mock(region, true);
    }

    private void mock(final PipelineConfiguration config) {
        doReturn(config).when(pipelineConfigurationManager).getPipelineConfiguration(any());
        doReturn(config).when(pipelineConfigurationManager).getPipelineConfiguration(any(), any());
        doReturn(new PipelineConfiguration()).when(pipelineConfigurationManager).getConfigurationForTool(any(), any());
    }

    private void mock(final PipelineRun parentRun) {
        doReturn(parentRun).when(pipelineRunDao).loadPipelineRun(eq(PARENT_RUN_ID));
    }

    private void mock(final Tool tool) {
        doReturn(tool).when(toolManager).loadByNameOrId(eq(IMAGE));
        doReturn(tool).when(toolManager).resolveSymlinks(eq(IMAGE));
        doReturn(Optional.empty()).when(toolManager).findToolVersion(eq(tool));
    }

    private Map<Long, List<RunStatus>> getStatusMap() {
        final Map<Long, List<RunStatus>> map = new HashMap<>();
        map.put(ID, asList(TEST_STATUS_1, TEST_STATUS_2));
        map.put(ID_2, singletonList(TEST_STATUS_3));
        return map;
    }

    private PipelineRun launchTool(final PipelineConfiguration configuration, final String instanceType) {
        return launchPipeline(configuration, null, instanceType, null, null);
    }

    private PipelineRun launchPipeline(final PipelineConfiguration configuration, final String instanceType) {
        return launchPipeline(configuration, new Pipeline(), instanceType, null, null);
    }

    /** A worker of a cluster launch, which only the two cluster paths ever start. */
    private PipelineRun launchClusterWorker(final PipelineConfiguration configuration) {
        return pipelineRunManager.launchPipeline(configuration, new Pipeline(), null, INSTANCE_TYPE,
                null, CLUSTER_ID, null, null, null, null, null);
    }

    private PipelineRun launchPipelineWithParentId(final PipelineConfiguration configuration) {
        return launchPipeline(configuration, new Pipeline(), INSTANCE_TYPE, PARENT_RUN_ID, null);
    }

    private PipelineRun launchPipelineWithNotificationRequests(final PipelineConfiguration configuration) {
        return launchPipeline(configuration, new Pipeline(), null, null, NOTIFICATION_REQUESTS);
    }

    private PipelineRun launchPipeline(final PipelineConfiguration configuration, final Pipeline pipeline,
                                       final String instanceType, final Long parentRunId,
                                       final List<PipelineStartNotificationRequest> notificationRequests) {
        return pipelineRunManager.launchPipeline(configuration, pipeline, null, instanceType,
                null, null, parentRunId, null, null, null,
                notificationRequests);
    }
}