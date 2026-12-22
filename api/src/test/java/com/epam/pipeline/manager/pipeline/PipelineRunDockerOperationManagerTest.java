/*
 * Copyright 2017-2022 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.dao.pipeline.PipelineRunDao;
import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.pipeline.DockerRegistry;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunLog;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.pipeline.run.RunStatus;
import com.epam.pipeline.entity.pipeline.run.parameter.PipelineRunParameter;
import com.epam.pipeline.entity.utils.ConditionCheck;
import com.epam.pipeline.entity.utils.TwoBoundaryLimit;
import com.epam.pipeline.manager.ObjectCreatorUtils;
import com.epam.pipeline.manager.cloud.aws.capacityreservation.AwsCapacityReservationService;
import com.epam.pipeline.manager.cluster.performancemonitoring.UsageMonitoringManager;
import com.epam.pipeline.manager.cluster.pool.NodePoolManager;
import com.epam.pipeline.manager.docker.DockerContainerOperationManager;
import com.epam.pipeline.manager.docker.DockerRegistryManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.credits.PlatformUsageCreditsLaunchService;
import com.epam.pipeline.manager.quota.RunLimitsService;
import org.apache.commons.lang.time.DateUtils;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static com.epam.pipeline.entity.utils.DateUtils.convertDateToLocalDateTime;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PipelineRunDockerOperationManagerTest {
    private static final Long RUN_ID = 1L;
    private static final String TEST_NAME = "name";
    private static final Long TEST_ID = 3L;
    private static final List<String> TEST_NAMES = Collections.singletonList(TEST_NAME);
    private static final String PAUSE_TASK_NAME = "PausePipelineRun";
    private static final Long POOL_ID = 5L;
    private static final String POOL_NAME = "reserved-pool";
    private static final String RESERVED_NODE_MESSAGE = "run holds a reserved node";
    private static final String CLUSTER_RUN_MESSAGE = "run is a cluster run";
    private static final Long REGISTRY_ID = 7L;
    private static final String REGISTRY_PATH = "registry";
    private static final String IMAGE = "library/tool:latest";
    private static final Date DATE_1 = new Date();
    private static final Date DATE_2 = DateUtils.addMinutes(DATE_1, 1);
    private static final Date DATE_3 = DateUtils.addMinutes(DATE_2, 1);
    private final DockerContainerOperationManager dockerContainerOperationManager =
            mock(DockerContainerOperationManager.class);
    private final PipelineRunManager pipelineRunManager = mock(PipelineRunManager.class);
    private final DockerRegistryManager dockerRegistryManager = mock(DockerRegistryManager.class);
    private final ToolManager toolManager = mock(ToolManager.class);
    private final PipelineRunDao pipelineRunDao = mock(PipelineRunDao.class);
    private final PipelineRunCRUDService runCRUDService = mock(PipelineRunCRUDService.class);
    private final UsageMonitoringManager usageMonitoringManager = mock(UsageMonitoringManager.class);
    private final MessageHelper messageHelper = mock(MessageHelper.class);
    private final PreferenceManager preferenceManager = mock(PreferenceManager.class);
    private final RunLogManager runLogManager = mock(RunLogManager.class);
    private final RunStatusManager runStatusManager = mock(RunStatusManager.class);
    private final RunLimitsService runLimitsService = mock(RunLimitsService.class);
    private final PlatformUsageCreditsLaunchService platformUsageCreditsLaunchService =
            mock(PlatformUsageCreditsLaunchService.class);
    private final NodePoolManager nodePoolManager = mock(NodePoolManager.class);
    private final PipelineRunDockerOperationManager pipelineRunDockerOperationManager =
            new PipelineRunDockerOperationManager(
                    dockerContainerOperationManager,
                    pipelineRunManager,
                    dockerRegistryManager,
                    toolManager,
                    pipelineRunDao,
                    runCRUDService,
                    usageMonitoringManager,
                    runLogManager,
                    runStatusManager,
                    messageHelper,
                    preferenceManager,
                    runLimitsService,
                    platformUsageCreditsLaunchService,
                    nodePoolManager);

    @Test
    public void pauseRunShouldBeRelaunched() {
        final PipelineRun run = pausingRun();

        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.PAUSING)))
                .thenReturn(Collections.singletonList(run));
        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.RESUMING)))
                .thenReturn(Collections.emptyList());
        mockNeedToRerunPauseSituation();

        pipelineRunDockerOperationManager.rerunPauseAndResume();

        verify(dockerContainerOperationManager).pauseRun(run, true);
        verify(dockerContainerOperationManager, never()).resumeRun(any(), any());
    }

    @Test
    public void pauseRunShouldNotBeRelaunched() {
        final PipelineRun run = pausingRun();

        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.PAUSING)))
                .thenReturn(Collections.singletonList(run));
        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.RESUMING)))
                .thenReturn(Collections.emptyList());
        mockNoNeedToRerunPauseSituation();

        pipelineRunDockerOperationManager.rerunPauseAndResume();

        verify(dockerContainerOperationManager, never()).pauseRun(run, true);
    }

    @Test
    public void resumeRunShouldBeRelaunched() {
        final PipelineRun run = pipelineRun();
        run.setDockerImage(TEST_NAME);

        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.PAUSING)))
                .thenReturn(Collections.emptyList());
        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.RESUMING)))
                .thenReturn(Collections.singletonList(run));
        when(toolManager.loadByNameOrId(TEST_NAME)).thenReturn(tool());

        pipelineRunDockerOperationManager.rerunPauseAndResume();

        verify(toolManager).loadByNameOrId(TEST_NAME);
        verify(dockerContainerOperationManager).resumeRun(eq(run), eq(TEST_NAMES));
        verify(dockerContainerOperationManager, never()).pauseRun(any(), anyBoolean());
    }

    @Test
    public void shouldNotFailResumeIfPauseFailed() {
        final PipelineRun runToPause = pausingRun();
        final PipelineRun runToResume = resumingRun();
        runToResume.setId(TEST_ID);
        runToResume.setDockerImage(TEST_NAME);

        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.PAUSING)))
                .thenReturn(Collections.singletonList(runToPause));
        doThrow(new RuntimeException()).when(dockerContainerOperationManager).pauseRun(any(), anyBoolean());
        when(pipelineRunManager.loadRunsByStatuses(Collections.singletonList(TaskStatus.RESUMING)))
                .thenReturn(Collections.singletonList(runToResume));
        when(toolManager.loadByNameOrId(TEST_NAME)).thenReturn(tool());
        mockNeedToRerunPauseSituation();

        pipelineRunDockerOperationManager.rerunPauseAndResume();

        verify(dockerContainerOperationManager).pauseRun(any(), anyBoolean());
        verify(toolManager).loadByNameOrId(TEST_NAME);
        verify(dockerContainerOperationManager).resumeRun(eq(runToResume), eq(TEST_NAMES));
    }

    @Test
    public void shouldNotPauseIfPauseDisabled() {
        final PipelineRun runToPause = pauseDisabledRun();
        runToPause.setId(TEST_ID);
        runToPause.setDockerImage(TEST_NAME);

        when(toolManager.loadByNameOrId(TEST_NAME)).thenReturn(tool());
        when(preferenceManager.findPreference(SystemPreferences.SYSTEM_MAINTENANCE_MODE))
                .thenReturn(Optional.of(false));
        when(pipelineRunDao.loadPipelineRun(TEST_ID))
                .thenReturn(runToPause);
        assertThrows(IllegalStateException.class,
                () -> pipelineRunDockerOperationManager.pauseRun(TEST_ID, false));
    }

    @Test
    public void shouldNotPauseRunOnACapacityReservationPoolNode() {
        final PipelineRun runToPause = pausableRunOnPool();
        mockPause(runToPause);
        when(nodePoolManager.find(POOL_ID)).thenReturn(Optional.of(pool(true)));
        when(messageHelper.getMessage(MessageConstants.ERROR_RUN_CANNOT_BE_PAUSED_RESERVED_NODE, TEST_ID))
                .thenReturn(RESERVED_NODE_MESSAGE);

        final IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> pipelineRunDockerOperationManager.pauseRun(TEST_ID, false));

        assertEquals(RESERVED_NODE_MESSAGE, error.getMessage());
        verify(dockerContainerOperationManager, never()).pauseRun(any(), anyBoolean());
    }

    @Test
    public void shouldPauseRunOnAnOrdinaryPoolNode() {
        final PipelineRun runToPause = pausableRunOnPool();
        mockPause(runToPause);
        when(nodePoolManager.find(POOL_ID)).thenReturn(Optional.of(pool(false)));

        pipelineRunDockerOperationManager.pauseRun(TEST_ID, false);

        verify(dockerContainerOperationManager).pauseRun(runToPause, false);
    }

    @Test
    public void shouldPauseRunOnANodeOfAReservationPoolWhoseReservationHasEnded() {
        final PipelineRun runToPause = pausableRunOnPool();
        mockPause(runToPause);
        when(nodePoolManager.find(POOL_ID)).thenReturn(Optional.of(pool(false, true)));

        pipelineRunDockerOperationManager.pauseRun(TEST_ID, false);

        verify(dockerContainerOperationManager).pauseRun(runToPause, false);
    }

    @Test
    public void shouldReportARunOnACapacityReservationPoolNodeAsHoldingReservedCapacity() {
        final PipelineRun run = pausableRunOnPool();
        when(nodePoolManager.find(POOL_ID)).thenReturn(Optional.of(pool(true)));

        assertTrue(pipelineRunDockerOperationManager.isOnReservedCapacityNode(run));
    }

    @Test
    public void shouldNotReportARunOnAnOrdinaryPoolNodeAsHoldingReservedCapacity() {
        final PipelineRun run = pausableRunOnPool();
        when(nodePoolManager.find(POOL_ID)).thenReturn(Optional.of(pool(false)));

        assertFalse(pipelineRunDockerOperationManager.isOnReservedCapacityNode(run));
    }

    @Test
    public void shouldNotLookUpAnyPoolForRunOnANodeOfNoPool() {
        final PipelineRun runToPause = pausableRunOnPool();
        runToPause.getInstance().setPoolId(0L);
        mockPause(runToPause);

        pipelineRunDockerOperationManager.pauseRun(TEST_ID, false);

        verify(nodePoolManager, never()).find(any());
        verify(dockerContainerOperationManager).pauseRun(runToPause, false);
    }

    @Test
    public void shouldCommitSingleNodeRun() {
        final PipelineRun run = committableRun();
        mockCommit(run);

        pipelineRunDockerOperationManager.commitRun(TEST_ID, REGISTRY_ID, IMAGE, false, false, false);

        verify(dockerContainerOperationManager).commitContainer(eq(run), any(), eq(IMAGE), eq(false), eq(false));
    }

    @Test
    public void shouldNotCommitMasterRunOfStaticCluster() {
        final PipelineRun run = committableRun();
        run.setNodeCount(1);

        assertCommitRejected(run);
    }

    @Test
    public void shouldNotCommitMasterRunOfAutoScaledCluster() {
        final PipelineRun run = committableRun();
        run.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(PipelineRun.GE_AUTOSCALING, "true", "boolean")));

        assertCommitRejected(run);
    }

    @Test
    public void shouldNotCommitWorkerRun() {
        final PipelineRun run = committableRun();
        run.setParentRunId(RUN_ID);

        assertCommitRejected(run);
    }

    private void assertCommitRejected(final PipelineRun run) {
        mockCommit(run);
        when(messageHelper.getMessage(MessageConstants.ERROR_CLUSTER_RUN_CANNOT_BE_COMMITTED, TEST_ID))
                .thenReturn(CLUSTER_RUN_MESSAGE);

        final IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> pipelineRunDockerOperationManager.commitRun(TEST_ID, REGISTRY_ID, IMAGE, false, false, false));

        assertEquals(CLUSTER_RUN_MESSAGE, error.getMessage());
        verify(dockerContainerOperationManager, never()).commitContainer(any(), any(), any(), anyBoolean(),
                anyBoolean());
    }

    private PipelineRun committableRun() {
        final PipelineRun run = pipelineRun();
        run.setId(TEST_ID);
        run.setActualDockerImage(IMAGE);
        return run;
    }

    private void mockCommit(final PipelineRun run) {
        final DockerRegistry registry = new DockerRegistry();
        registry.setId(REGISTRY_ID);
        registry.setPath(REGISTRY_PATH);
        when(preferenceManager.findPreference(SystemPreferences.SYSTEM_MAINTENANCE_MODE))
                .thenReturn(Optional.of(false));
        when(pipelineRunDao.loadPipelineRun(TEST_ID)).thenReturn(run);
        when(dockerRegistryManager.load(REGISTRY_ID)).thenReturn(registry);
    }

    @Test
    public void shouldCorrectlyCalculateContainerSizeAgainstLimits() {
        TwoBoundaryLimit limit = TwoBoundaryLimit.builder().soft(Long.MAX_VALUE / 2).hard(Long.MAX_VALUE).build();
        assertEquals(
                ConditionCheck.Result.OK,
                PipelineRunDockerOperationManager.mapContainerSizeOnLimits(Long.MAX_VALUE / 4, limit).getKey()
        );

        limit = TwoBoundaryLimit.builder().soft(Long.MAX_VALUE / 2).hard(Long.MAX_VALUE).build();
        assertEquals(
                ConditionCheck.Result.WARN,
                PipelineRunDockerOperationManager.mapContainerSizeOnLimits(Long.MAX_VALUE / 2 + 1, limit).getKey()
        );

        limit = TwoBoundaryLimit.builder().soft(Long.MAX_VALUE / 2).hard(Long.MAX_VALUE - 1).build();
        assertEquals(
                ConditionCheck.Result.FAIL,
                PipelineRunDockerOperationManager.mapContainerSizeOnLimits(Long.MAX_VALUE, limit).getKey()
        );

        limit = TwoBoundaryLimit.builder().hard(Long.MAX_VALUE).build();
        assertEquals(
                ConditionCheck.Result.OK,
                PipelineRunDockerOperationManager.mapContainerSizeOnLimits(Long.MAX_VALUE - 1, limit).getKey()
        );

        limit = TwoBoundaryLimit.builder().soft(0L).hard(Long.MAX_VALUE).build();
        assertEquals(
                ConditionCheck.Result.OK,
                PipelineRunDockerOperationManager.mapContainerSizeOnLimits(Long.MAX_VALUE - 1, limit).getKey()
        );

        limit = TwoBoundaryLimit.builder().hard(Long.MAX_VALUE / 2).build();
        assertEquals(
                ConditionCheck.Result.OK,
                PipelineRunDockerOperationManager.mapContainerSizeOnLimits(Long.MAX_VALUE / 4, limit).getKey()
        );

        limit = TwoBoundaryLimit.builder().hard(Long.MAX_VALUE / 2).build();
        assertEquals(
                ConditionCheck.Result.FAIL,
                PipelineRunDockerOperationManager.mapContainerSizeOnLimits(Long.MAX_VALUE / 2 + 1, limit).getKey()
        );
    }

    private PipelineRun pipelineRun() {
        return ObjectCreatorUtils.createPipelineRun(RUN_ID, null, null, TEST_ID);
    }

    private Tool tool() {
        final Tool tool = ObjectCreatorUtils.createTool(TEST_NAME, TEST_ID);
        tool.setEndpoints(TEST_NAMES);
        return tool;
    }

    private PipelineRun pausingRun() {
        final PipelineRun run = pipelineRun();
        run.setStatus(TaskStatus.PAUSING);
        return run;
    }

    private PipelineRun pauseDisabledRun() {
        final PipelineRun run = pipelineRun();
        run.setPauseDisabled(true);
        run.getInstance().setSpot(false);
        return run;
    }

    private PipelineRun pausableRunOnPool() {
        final PipelineRun run = pipelineRun();
        run.setId(TEST_ID);
        run.setDockerImage(TEST_NAME);
        run.setInitialized(true);
        run.getInstance().setSpot(false);
        run.getInstance().setPoolId(POOL_ID);
        return run;
    }

    private void mockPause(final PipelineRun run) {
        when(preferenceManager.findPreference(SystemPreferences.SYSTEM_MAINTENANCE_MODE))
                .thenReturn(Optional.of(false));
        when(pipelineRunDao.loadPipelineRun(TEST_ID)).thenReturn(run);
    }

    private NodePool pool(final boolean targetsReservation) {
        return pool(targetsReservation, false);
    }

    /**
     * A pool launches into a reservation when its launch configuration says so, whatever its reservation mark: a
     * pool whose reservation has ended keeps the mark but has had the specification taken off.
     */
    private NodePool pool(final boolean targetsReservation, final boolean capacityReservationMark) {
        final NodePool pool = new NodePool();
        pool.setId(POOL_ID);
        pool.setName(POOL_NAME);
        pool.setCapacityReservation(capacityReservationMark);
        if (targetsReservation) {
            final AMIConfiguration amiConfiguration = new AMIConfiguration();
            amiConfiguration.setAdditionalSpec(Collections.singletonMap(
                    AwsCapacityReservationService.CAPACITY_RESERVATION_SPECIFICATION, Collections.emptyMap()));
            pool.setAmiConfiguration(amiConfiguration);
        }
        return pool;
    }

    private PipelineRun resumingRun() {
        final PipelineRun run = pipelineRun();
        run.setStatus(TaskStatus.RESUMING);
        return run;
    }

    private RunLog pauseRunLog(final Date date, final TaskStatus status) {
        return RunLog.builder()
                .date(date)
                .status(status)
                .taskName(PAUSE_TASK_NAME)
                .build();
    }

    private RunStatus pausingRunStatus(final LocalDateTime timestamp) {
        return RunStatus.builder()
                .timestamp(timestamp)
                .status(TaskStatus.PAUSING)
                .build();
    }

    private void mockNeedToRerunPauseSituation() {
        when(runStatusManager.loadRunStatus(RUN_ID)).thenReturn(Arrays.asList(
                pausingRunStatus(convertDateToLocalDateTime(DATE_1)),
                pausingRunStatus(convertDateToLocalDateTime(DATE_2))));
        when(runLogManager.loadLogsForTask(RUN_ID, PAUSE_TASK_NAME)).thenReturn(Arrays.asList(
                pauseRunLog(DATE_1, TaskStatus.SUCCESS), pauseRunLog(DATE_3, TaskStatus.SUCCESS)));
    }

    private void mockNoNeedToRerunPauseSituation() {
        when(runStatusManager.loadRunStatus(RUN_ID)).thenReturn(Collections.singletonList(
                pausingRunStatus(convertDateToLocalDateTime(DATE_1))));
        when(runLogManager.loadLogsForTask(RUN_ID, PAUSE_TASK_NAME)).thenReturn(Collections.emptyList());
    }

}
