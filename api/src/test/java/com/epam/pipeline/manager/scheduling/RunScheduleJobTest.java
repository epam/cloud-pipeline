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

package com.epam.pipeline.manager.scheduling;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.run.RunScheduledAction;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.manager.pipeline.PipelineRunDockerOperationManager;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.user.UserManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class RunScheduleJobTest {

    private static final Long RUN_ID = 1L;
    private static final String TEST_USER = "USER";

    @InjectMocks
    private RunScheduleJob job;

    @Mock
    private PipelineRunManager pipelineRunManager;

    @Mock
    private PipelineRunDockerOperationManager pipelineRunDockerOperationManager;

    @Mock
    @SuppressWarnings("PMD.UnusedPrivateField")
    private MessageHelper messageHelper;

    @Mock
    private UserManager userManager;

    @Mock
    @SuppressWarnings("PMD.UnusedPrivateField")
    private AuthManager authManager;

    @Test
    public void shouldSkipAScheduledPauseOfARunHoldingReservedCapacity() {
        final PipelineRun run = mockRun();
        doReturn(true).when(pipelineRunDockerOperationManager).isOnReservedCapacityNode(run);

        job.execute(pauseContext());

        verify(pipelineRunDockerOperationManager, never()).pauseRun(anyLong(), anyBoolean());
    }

    @Test
    public void shouldPauseAScheduledRunOnOrdinaryCapacity() {
        final PipelineRun run = mockRun();
        doReturn(false).when(pipelineRunDockerOperationManager).isOnReservedCapacityNode(run);

        job.execute(pauseContext());

        verify(pipelineRunDockerOperationManager).pauseRun(RUN_ID, true);
    }

    private PipelineRun mockRun() {
        final PipelineRun run = new PipelineRun();
        run.setId(RUN_ID);
        doReturn(run).when(pipelineRunManager).loadPipelineRun(RUN_ID, false);
        doReturn(new PipelineUser(TEST_USER)).when(userManager).loadUserByName(TEST_USER);
        return run;
    }

    private JobExecutionContext pauseContext() {
        final JobDataMap data = new JobDataMap();
        data.put("SchedulableId", RUN_ID);
        data.put("User", TEST_USER);
        data.put("Action", RunScheduledAction.PAUSE.name());

        final JobDetail detail = org.mockito.Mockito.mock(JobDetail.class);
        doReturn(JobKey.jobKey("test-job")).when(detail).getKey();

        final JobExecutionContext context = org.mockito.Mockito.mock(JobExecutionContext.class);
        doReturn(detail).when(context).getJobDetail();
        doReturn(data).when(context).getMergedJobDataMap();
        return context;
    }
}
