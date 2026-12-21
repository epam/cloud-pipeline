/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.acl.run;

import com.epam.pipeline.app.AclTestConfiguration;
import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.controller.vo.PagingRunFilterVO;
import com.epam.pipeline.entity.contextual.ContextualPreference;
import com.epam.pipeline.entity.datastorage.aws.S3bucketDataStorage;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.pipeline.run.EngineRunTask;
import com.epam.pipeline.entity.pipeline.run.EngineRunTaskFilter;
import com.epam.pipeline.entity.pipeline.run.EngineRunTaskKeys;
import com.epam.pipeline.entity.pipeline.run.EngineType;
import com.epam.pipeline.entity.pipeline.run.PipeRunCmdStartVO;
import com.epam.pipeline.entity.pipeline.run.PipelineStart;
import com.epam.pipeline.entity.pipeline.run.RunVisibilityPolicy;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataType;
import com.epam.pipeline.entity.preference.PreferenceType;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.manager.EntityManager;
import com.epam.pipeline.manager.contextual.ContextualPreferenceManager;
import com.epam.pipeline.manager.pipeline.EngineRunTaskService;
import com.epam.pipeline.manager.pipeline.PipelineManager;
import com.epam.pipeline.manager.pipeline.PipelineRunCRUDService;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.pipeline.PipelineRunRuntimeDataManager;
import com.epam.pipeline.manager.pipeline.ToolManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.security.UserContext;
import com.epam.pipeline.manager.security.GrantPermissionManager;
import com.epam.pipeline.manager.user.UserManager;
import com.epam.pipeline.security.acl.AclPermission;
import com.epam.pipeline.security.acl.JdbcMutableAclServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.acls.model.AclCache;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static com.epam.pipeline.acl.run.PipelineAclFactory.TEST_PIPELINE_ID;
import static com.epam.pipeline.acl.run.RunAclFactory.TEST_RUN_ID;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = AclTestConfiguration.class)
@TestPropertySource(value = {"classpath:test-application.properties"})
@Transactional
@DirtiesContext
public class RunApiServiceTest {

    private static final String TEST_OWNER = "OWNER";
    private static final String TEST_USER1 = "USER_1";
    private static final String TEST_USER2 = "USER_2";
    private static final String TEST_ADMIN_NAME = "ADMIN";
    private static final String TEST_ADMIN_ROLE = "ADMIN";
    private static final String TEST_PIPELINE_READER_ROLE = "PIPELINE_READER";
    private static final String TEST_PIPELINE_EXECUTOR_ROLE = "PIPELINE_EXECUTOR";
    private static final String VISIBILITY_PREFERENCE_KEY = SystemPreferences.RUN_VISIBILITY_POLICY.getKey();
    private static final String TEST_PIPE_RUN_CMD = "pipe run";
    private static final Long TEST_STORAGE_ID = 7L;

    @Autowired
    private RunApiService runApiService;

    @Autowired
    private AclCache aclCache;

    @Autowired
    private PipelineRunManager mockRunManager;

    @Autowired
    private PipelineManager mockPipelineManager;

    @Autowired
    private ContextualPreferenceManager mockPreferenceManager;

    @Autowired
    private PreferenceManager mockSystemPreferenceManager;

    @Autowired
    private EntityManager mockEntityManager;
    @Autowired
    private PipelineRunRuntimeDataManager mockRunRuntimeDataManager;
    @Autowired
    private EngineRunTaskService mockEngineRunTaskService;
    // The storage check of the runtime data reads the user context, which a mock user has not
    @SpyBean
    private AuthManager spyAuthManager;

    private RunAclFactory runAclFactory;
    private PipelineAclFactory pipelineAclFactory;
    private ToolAclFactory toolAclFactory;

    @Autowired
    public void setRunAclFactory(final AuthManager authManager,
                                 final PipelineRunManager mockRunManager,
                                 final PipelineRunCRUDService mockRunCRUDService) {
        this.runAclFactory = new RunAclFactory(authManager, mockRunManager, mockRunCRUDService);
    }

    @Autowired
    public void setPipelineAclFactory(final AuthManager authManager,
                                      final GrantPermissionManager grantPermissionManager,
                                      final JdbcMutableAclServiceImpl aclService,
                                      final UserManager mockUserManager,
                                      final PipelineManager mockPipelineManager,
                                      final EntityManager mockEntityManager) {
        this.pipelineAclFactory = new PipelineAclFactory(authManager,
                grantPermissionManager, aclService, mockUserManager,
                mockPipelineManager, mockEntityManager);
    }

    @Autowired
    public void setToolAclFactory(final AuthManager authManager, final ToolManager mockToolManager) {
        this.toolAclFactory = new ToolAclFactory(authManager, mockToolManager);
    }

    @AfterEach
    public void tearDown() {
        aclCache.clearCache();
    }

    @Test
    @WithMockUser(username = TEST_OWNER)
    public void loadToolRunShouldBeAllowedForOwner() {
        runAclFactory.initToolPipelineRunForCurrentUser();
        assertThat(runApiService.loadPipelineRun(TEST_RUN_ID).getId(), equalTo(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void loadToolRunShouldBeDeniedForNonOwner() {
        runAclFactory.initToolPipelineRunForOwner(TEST_OWNER);
        assertThrows(AccessDeniedException.class, () -> runApiService.loadPipelineRun(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_ADMIN_NAME, roles = {TEST_ADMIN_ROLE})
    public void loadToolRunShouldBeAllowedForAdmin() {
        runAclFactory.initToolPipelineRunForOwner(TEST_OWNER);
        assertThat(runApiService.loadPipelineRun(TEST_RUN_ID).getId(), equalTo(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void loadPipelineRunShouldBeAllowedForOwner() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForCurrentUser();
        runAclFactory.initPipelineRunForCurrentUser(pipeline);
        assertThat(runApiService.loadPipelineRun(TEST_RUN_ID).getId(), equalTo(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void loadPipelineRunShouldBeDeniedForNonOwner() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        assertThrows(AccessDeniedException.class, () -> runApiService.loadPipelineRun(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void loadPipelineRunShouldBeAllowedWhenUserIsOwnerOfPipeline() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForCurrentUser();
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        assertThat(runApiService.loadPipelineRun(TEST_RUN_ID).getId(), equalTo(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void loadPipelineRunShouldBeAllowedWhenUserHasReadPermissionOnPipeline() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwnerWithPermissions(TEST_OWNER, TEST_USER1,
                AclPermission.READ.getMask());
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        assertThat(runApiService.loadPipelineRun(TEST_RUN_ID).getId(), equalTo(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void loadPipelineRunShouldNotInheritPermissionsWithOwnerVisibilityEnabled() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwnerWithPermissions(TEST_OWNER, TEST_USER1,
                AclPermission.READ.getMask());
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        enableVisibilityPolicy(RunVisibilityPolicy.OWNER);
        assertThrows(AccessDeniedException.class, () -> runApiService.loadPipelineRun(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_ADMIN_NAME, roles = {TEST_ADMIN_ROLE})
    public void loadPipelineRunShouldBeAllowedForAdmin() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        assertThat(runApiService.loadPipelineRun(TEST_RUN_ID).getId(), equalTo(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_READER_ROLE})
    public void loadPipelineRunShouldBeAllowedForPipelineReaderWithOwnerVisibilityEnabled() {
        enableVisibilityPolicy(RunVisibilityPolicy.OWNER);
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        pipeline.setVisibility(RunVisibilityPolicy.OWNER);
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        assertThat(runApiService.loadPipelineRun(TEST_RUN_ID).getId(), equalTo(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_READER_ROLE})
    public void prolongIdleRunShouldBeDeniedForPipelineReader() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        assertThrows(AccessDeniedException.class, () -> runApiService.prolongIdleRun(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_EXECUTOR_ROLE})
    public void prolongIdleRunShouldBeDeniedForPipelineExecutor() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        assertThrows(AccessDeniedException.class, () -> runApiService.prolongIdleRun(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_EXECUTOR_ROLE})
    public void prolongIdleRunShouldBeAllowedForPipelineExecutorIfExecuteIsGrantedOnPipeline() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwnerWithPermissions(TEST_OWNER, TEST_USER1,
                AclPermission.EXECUTE.getMask());
        runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        runApiService.prolongIdleRun(TEST_RUN_ID);
        verify(mockRunManager).prolongIdleRun(TEST_RUN_ID);
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void generateRunCmdShouldGenerateCmdIfUserHasPermissionOnPipeline() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForCurrentUser();
        final PipeRunCmdStartVO pipeRunCmdStartVO = initPipeRunCmdStartVO(pipeline, null);

        doReturn(pipeline).when(mockEntityManager).load(AclClass.PIPELINE, pipeline.getId());
        doReturn(TEST_PIPE_RUN_CMD).when(mockRunManager).generateLaunchCommand(pipeRunCmdStartVO);

        assertThat(runApiService.generateLaunchCommand(pipeRunCmdStartVO), equalTo(TEST_PIPE_RUN_CMD));
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_EXECUTOR_ROLE})
    public void generateRunCmdShouldGenerateCmdIfUserHasPipelineExecutorRole() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        final PipeRunCmdStartVO pipeRunCmdStartVO = initPipeRunCmdStartVO(pipeline, null);

        doReturn(pipeline).when(mockEntityManager).load(AclClass.PIPELINE, pipeline.getId());
        doReturn(TEST_PIPE_RUN_CMD).when(mockRunManager).generateLaunchCommand(pipeRunCmdStartVO);

        assertThat(runApiService.generateLaunchCommand(pipeRunCmdStartVO), equalTo(TEST_PIPE_RUN_CMD));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void generateRunCmdShouldGenerateCmdIfUserHasPermissionOnTool() {
        final Tool tool = toolAclFactory.initToolForCurrentUser();
        final PipeRunCmdStartVO pipeRunCmdStartVO = initPipeRunCmdStartVO(null, tool);

        doReturn(TEST_PIPE_RUN_CMD).when(mockRunManager).generateLaunchCommand(pipeRunCmdStartVO);

        assertThat(runApiService.generateLaunchCommand(pipeRunCmdStartVO), equalTo(TEST_PIPE_RUN_CMD));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void generateRunCmdShouldFailIfUserHasNoPermissionOnPipeline() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        final PipeRunCmdStartVO pipeRunCmdStartVO = initPipeRunCmdStartVO(pipeline, null);

        doReturn(pipeline).when(mockEntityManager).load(AclClass.PIPELINE, pipeline.getId());

        assertThrows(AccessDeniedException.class, () -> runApiService.generateLaunchCommand(pipeRunCmdStartVO));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void generateRunCmdShouldFailIfUserHasNoPermissionOnTool() {
        final Tool tool = toolAclFactory.initToolForOwner(TEST_OWNER);
        final PipeRunCmdStartVO pipeRunCmdStartVO = initPipeRunCmdStartVO(null, tool);

        assertThrows(AccessDeniedException.class, () -> runApiService.generateLaunchCommand(pipeRunCmdStartVO));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void generateRunCmdShouldFailIfNoPipelineOrToolSpecified() {
        final PipeRunCmdStartVO pipeRunCmdStartVO = initPipeRunCmdStartVO(null, null);

        assertThrows(IllegalArgumentException.class, () -> runApiService.generateLaunchCommand(pipeRunCmdStartVO));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void filterShallIncludeOwnerAndPipelinesWithInheritedVisibility() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForCurrentUser();
        final PipelineRun run = runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        //we need a mutable list for ACL @PostFilter annotation
        doReturn(new ArrayList<>(Collections.singletonList(pipeline)))
                .when(mockPipelineManager)
                .loadAllPipelines(eq(false));

        final PagingRunFilterVO filter = new PagingRunFilterVO();
        doReturn(new PagedResult<>(Collections.singletonList(run), 1))
                .when(mockRunManager)
                .searchPipelineRuns(eq(filter), eq(false));
        final PagedResult<List<PipelineRun>> result = runApiService.searchPipelineRuns(filter, false);

        assertThat(filter.getOwnershipFilter(), equalToIgnoringCase(TEST_USER1));
        assertThat(filter.getAllowedPipelines(), contains(TEST_PIPELINE_ID));
        assertThat(result.getTotalCount(), equalTo(1));
        assertThat(result.getElements(), contains(run));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void shouldNotIncludePipelinesWhenPipelineOwnerVisibilityAndGlobalInherit() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForCurrentUser();
        pipeline.setVisibility(RunVisibilityPolicy.OWNER);
        final PipelineRun pipelineRun = runAclFactory.initPipelineRunForOwner(pipeline, TEST_USER1);
        doReturn(mutableListOf(pipeline)).when(mockPipelineManager).loadAllPipelines(eq(false));

        final PagingRunFilterVO filter = new PagingRunFilterVO();
        doReturn(new PagedResult<>(Collections.singletonList(pipelineRun), 1))
                .when(mockRunManager).searchPipelineRuns(eq(filter), eq(false));
        runApiService.searchPipelineRuns(filter, false);

        assertThat(filter.getOwnershipFilter(), equalToIgnoringCase(TEST_USER1));
        assertThat(filter.getAllowedPipelines(), empty());
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_READER_ROLE})
    public void shouldIncludePipelinesForPipelineReaderWhenPipelineOwnerVisibilityAndGlobalOwner() {
        enableVisibilityPolicy(RunVisibilityPolicy.OWNER);
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        pipeline.setVisibility(RunVisibilityPolicy.OWNER);
        final PipelineRun pipelineRun = runAclFactory.initPipelineRunForOwner(pipeline, TEST_OWNER);
        doReturn(mutableListOf(pipeline)).when(mockPipelineManager).loadAllPipelines(eq(false));

        final PagingRunFilterVO filter = new PagingRunFilterVO();
        doReturn(new PagedResult<>(Collections.singletonList(pipelineRun), 1))
                .when(mockRunManager).searchPipelineRuns(eq(filter), eq(false));
        runApiService.searchPipelineRuns(filter, false);

        assertThat(filter.getOwnershipFilter(), equalToIgnoringCase(TEST_USER1));
        assertThat(filter.getAllowedPipelines(), contains(pipeline.getId()));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void shouldIncludePipelinesWhenPipelineInheritVisibilityAndGlobalOwner() {
        enableVisibilityPolicy(RunVisibilityPolicy.OWNER);
        final Pipeline pipeline = pipelineAclFactory.initPipelineForCurrentUser();
        final PipelineRun pipelineRun = runAclFactory.initPipelineRunForOwner(pipeline, TEST_USER1);
        pipeline.setVisibility(RunVisibilityPolicy.INHERIT);
        doReturn(mutableListOf(pipeline)).when(mockPipelineManager).loadAllPipelines(eq(false));
        final PagingRunFilterVO filter = new PagingRunFilterVO();
        doReturn(new PagedResult<>(Collections.singletonList(pipelineRun), 1))
                .when(mockRunManager).searchPipelineRuns(eq(filter), eq(false));
        runApiService.searchPipelineRuns(filter, false);

        assertThat(filter.getOwnershipFilter(), equalToIgnoringCase(TEST_USER1));
        assertThat(filter.getAllowedPipelines(), contains(pipeline.getId()));
    }

    @Test
    @WithMockUser(username = TEST_USER2)
    public void shouldNotInheritPermissionsLoadPipelineRunWithOwnerVisibilityEnabled() {
        enableVisibilityPolicy(RunVisibilityPolicy.OWNER);
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_USER1);
        final PipelineRun pipelineRun = runAclFactory.initPipelineRunForOwner(pipeline, TEST_USER1);
        doReturn(pipeline).when(mockRunManager).loadRunParent(pipelineRun);
        assertThrows(AccessDeniedException.class, () -> runApiService.loadPipelineRun(pipelineRun.getId()));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void shouldLoadPipelineRunWithPipelineInheritVisibilityEnabled() {
        enableVisibilityPolicy(RunVisibilityPolicy.OWNER);

        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_USER1);
        final PipelineRun pipelineRun = runAclFactory.initPipelineRunForOwner(pipeline, TEST_USER1);
        pipeline.setVisibility(RunVisibilityPolicy.INHERIT);
        doReturn(pipelineRun).when(mockRunManager).loadPipelineRun(pipelineRun.getId());
        doReturn(pipeline).when(mockRunManager).loadRunParent(pipelineRun);
        assertThat(runApiService.loadPipelineRun(pipelineRun.getId()), equalTo(pipelineRun));
    }

    @Test
    @WithMockUser(username = TEST_USER2)
    public void shouldNotInheritPermissionsLoadPipelineRunWithPipelineOwnerVisibilityEnabled() {
        enableVisibilityPolicy(RunVisibilityPolicy.INHERIT);

        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_USER2);
        final PipelineRun pipelineRun = runAclFactory.initPipelineRunForOwner(pipeline, TEST_USER1);
        pipeline.setVisibility(RunVisibilityPolicy.OWNER);
        doReturn(pipeline).when(mockRunManager).loadRunParent(pipelineRun);

        assertThrows(AccessDeniedException.class, () -> runApiService.loadPipelineRun(pipelineRun.getId()));
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_EXECUTOR_ROLE})
    public void runPipelineShouldBeAllowedForPipelineExecutor() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        final PipelineRun pipelineRun = runAclFactory.initPipelineRunForCurrentUser(pipeline);
        final PipelineStart pipelineStart = initPipelineStart(pipeline);
        disableBillingQuotas();
        doReturn(pipelineRun).when(mockRunManager).runPipeline(pipelineStart);

        assertThat(runApiService.runPipeline(pipelineStart), equalTo(pipelineRun));
    }

    @Test
    @WithMockUser(username = TEST_USER1, roles = {TEST_PIPELINE_READER_ROLE})
    public void runPipelineShouldBeDeniedForPipelineReader() {
        final Pipeline pipeline = pipelineAclFactory.initPipelineForOwner(TEST_OWNER);
        final PipelineStart pipelineStart = initPipelineStart(pipeline);
        disableBillingQuotas();

        assertThrows(AccessDeniedException.class, () -> runApiService.runPipeline(pipelineStart));
    }

    private PipelineStart initPipelineStart(final Pipeline pipeline) {
        final PipelineStart pipelineStart = new PipelineStart();
        pipelineStart.setPipelineId(pipeline.getId());
        return pipelineStart;
    }

    private void disableBillingQuotas() {
        doReturn(false).when(mockSystemPreferenceManager).getPreference(SystemPreferences.BILLING_QUOTAS_ENABLED);
    }

    private PipeRunCmdStartVO initPipeRunCmdStartVO(final Pipeline pipeline, final Tool tool) {
        final PipelineStart pipelineStart = new PipelineStart();
        final PipeRunCmdStartVO pipeRunCmdStartVO = new PipeRunCmdStartVO();

        if (Objects.nonNull(pipeline)) {
            pipelineStart.setPipelineId(pipeline.getId());
        }

        if (Objects.nonNull(tool)) {
            pipelineStart.setDockerImage(tool.getImage());
        }

        pipeRunCmdStartVO.setPipelineStart(pipelineStart);
        return pipeRunCmdStartVO;
    }

    @Test
    @WithMockUser(username = TEST_OWNER)
    public void getPipelineRunRuntimeDataShouldBeAllowedForOwner() {
        runAclFactory.initToolPipelineRunForCurrentUser();
        final PipelineRunRuntimeDataManager.RuntimeDataLocation location = runtimeDataLocation(false, TEST_USER2);

        runApiService.getPipelineRunRuntimeData(TEST_RUN_ID, RunSyncRuntimeDataType.NF_TASK, null);

        verify(mockRunRuntimeDataManager).readPipelineRunRuntimeData(location);
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void getPipelineRunRuntimeDataShouldBeDeniedForNonOwner() {
        runAclFactory.initToolPipelineRunForOwner(TEST_OWNER);
        assertThrows(AccessDeniedException.class, () ->
                runApiService.getPipelineRunRuntimeData(TEST_RUN_ID, RunSyncRuntimeDataType.NF_TASK, null));
    }

    @Test
    @WithMockUser(username = TEST_OWNER)
    public void getPipelineRunRuntimeDataOfRequestedWorkdirShouldBeAllowedWithStorageAccess() {
        runAclFactory.initToolPipelineRunForCurrentUser();
        final PipelineRunRuntimeDataManager.RuntimeDataLocation location = runtimeDataLocation(true, TEST_OWNER);

        runApiService.getPipelineRunRuntimeData(TEST_RUN_ID, RunSyncRuntimeDataType.NF_TASK, null);

        verify(mockRunRuntimeDataManager).readPipelineRunRuntimeData(location);
    }

    @Test
    @WithMockUser(username = TEST_OWNER)
    public void getPipelineRunRuntimeDataOfRequestedWorkdirShouldBeDeniedWithoutStorageAccess() {
        // A reader of the run may not read any path of any storage by naming it as the work directory of a task
        runAclFactory.initToolPipelineRunForCurrentUser();
        runtimeDataLocation(true, TEST_USER2);

        assertThrows(AccessDeniedException.class, () ->
                runApiService.getPipelineRunRuntimeData(TEST_RUN_ID, RunSyncRuntimeDataType.NF_TASK, null));
        verify(mockRunRuntimeDataManager, never()).readPipelineRunRuntimeData(any());
    }

    @Test
    @WithMockUser(username = TEST_OWNER)
    public void consumeRunEngineTaskEventsShouldBeAllowedForOwner() {
        runAclFactory.initToolPipelineRunForCurrentUser();
        final List<EngineRunTask> tasks = Collections.singletonList(EngineRunTask.builder().taskId("1").build());
        runApiService.consumeRunEngineTaskEvents(TEST_RUN_ID, tasks);
        verify(mockEngineRunTaskService).upsertTasks(TEST_RUN_ID, tasks);
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void consumeRunEngineTaskEventsShouldBeDeniedForNonOwner() {
        runAclFactory.initToolPipelineRunForOwner(TEST_OWNER);
        assertThrows(AccessDeniedException.class, () ->
                runApiService.consumeRunEngineTaskEvents(TEST_RUN_ID, Collections.emptyList()));
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void resetRunEngineTaskEventsShouldBeDeniedForNonOwner() {
        runAclFactory.initToolPipelineRunForOwner(TEST_OWNER);
        assertThrows(AccessDeniedException.class, () -> runApiService.resetRunEngineTaskEvents(TEST_RUN_ID));
    }

    @Test
    @WithMockUser(username = TEST_OWNER)
    public void loadEngineRunTasksShouldBeAllowedForOwner() {
        runAclFactory.initToolPipelineRunForCurrentUser();
        final EngineRunTaskFilter filter = EngineRunTaskFilter.builder().page(1).pageSize(10).build();
        runApiService.loadEngineRunTasksStats(TEST_RUN_ID, EngineType.NEXTFLOW);
        runApiService.filterEngineRunTasks(TEST_RUN_ID, EngineType.NEXTFLOW, filter);
        verify(mockEngineRunTaskService).loadTasksStats(TEST_RUN_ID, EngineType.NEXTFLOW);
        verify(mockEngineRunTaskService).loadTasks(TEST_RUN_ID, EngineType.NEXTFLOW, filter);
    }

    @Test
    @WithMockUser(username = TEST_USER1)
    public void loadEngineRunTasksShouldBeDeniedForNonOwner() {
        runAclFactory.initToolPipelineRunForOwner(TEST_OWNER);
        assertThrows(AccessDeniedException.class, () ->
                runApiService.loadEngineRunTasksStats(TEST_RUN_ID, EngineType.NEXTFLOW));
        assertThrows(AccessDeniedException.class, () ->
                runApiService.filterEngineRunTasks(TEST_RUN_ID, EngineType.NEXTFLOW,
                        EngineRunTaskFilter.builder().page(1).pageSize(10).build()));
    }

    @Test
    @WithMockUser(username = TEST_ADMIN_NAME, roles = {TEST_ADMIN_ROLE})
    public void getPipelineRunInfoByEngineTaskShouldBeAllowedForAdmin() {
        final EngineRunTaskKeys keys = new EngineRunTaskKeys(Collections.singletonList("key"));
        runApiService.getPipelineRunInfoByEngineTask(EngineType.NEXTFLOW, keys);
        verify(mockEngineRunTaskService).loadRunInfoByTasks(EngineType.NEXTFLOW, keys.getEngineTaskKeys());
    }

    @Test
    @WithMockUser(username = TEST_OWNER)
    public void getPipelineRunInfoByEngineTaskShouldBeDeniedForUser() {
        runAclFactory.initToolPipelineRunForCurrentUser();
        assertThrows(AccessDeniedException.class, () -> runApiService.getPipelineRunInfoByEngineTask(
                EngineType.NEXTFLOW, new EngineRunTaskKeys(Collections.singletonList("key"))));
    }

    private PipelineRunRuntimeDataManager.RuntimeDataLocation runtimeDataLocation(final boolean requestedPath,
                                                                                    final String storageOwner) {
        doReturn(new UserContext()).when(spyAuthManager).getUserContext();
        final S3bucketDataStorage storage = new S3bucketDataStorage(TEST_STORAGE_ID, "storage", "storage");
        storage.setOwner(storageOwner);
        doReturn(storage).when(mockEntityManager).load(AclClass.DATA_STORAGE, TEST_STORAGE_ID);
        final PipelineRunRuntimeDataManager.RuntimeDataLocation location =
                new PipelineRunRuntimeDataManager.RuntimeDataLocation(storage, "work/3f/1a2b/.command.out",
                        requestedPath, null, null);
        doReturn(location).when(mockRunRuntimeDataManager)
                .resolvePipelineRunRuntimeData(TEST_RUN_ID, RunSyncRuntimeDataType.NF_TASK, null);
        return location;
    }

    private void enableVisibilityPolicy(final RunVisibilityPolicy policy) {
        final ContextualPreference preference = new ContextualPreference(VISIBILITY_PREFERENCE_KEY,
                policy.name(), PreferenceType.OBJECT);
        doReturn(preference)
                .when(mockPreferenceManager)
                .search(eq(Collections.singletonList(VISIBILITY_PREFERENCE_KEY)));
    }

    private <T> ArrayList<T> mutableListOf(final T item) {
        ArrayList<T> list = new ArrayList<>();
        list.add(item);
        return list;
    }
}