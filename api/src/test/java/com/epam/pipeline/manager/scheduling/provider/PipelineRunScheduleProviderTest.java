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

package com.epam.pipeline.manager.scheduling.provider;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.manager.pipeline.PipelineRunDockerOperationManager;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class PipelineRunScheduleProviderTest {

    private static final Long RUN_ID = 1L;

    @InjectMocks
    private PipelineRunScheduleProvider provider;

    @Mock
    @SuppressWarnings("PMD.UnusedPrivateField")
    private MessageHelper messageHelper;

    @Mock
    private PipelineRunManager pipelineRunManager;

    @Mock
    private PipelineRunDockerOperationManager pipelineRunDockerOperationManager;

    @Test
    public void shouldRejectAScheduleForARunHoldingReservedCapacity() {
        final PipelineRun run = schedulableRun();
        doReturn(run).when(pipelineRunManager).loadPipelineRun(RUN_ID, false);
        doReturn(true).when(pipelineRunDockerOperationManager).isOnReservedCapacityNode(run);

        assertThrows(IllegalArgumentException.class, () -> provider.verifySchedulable(RUN_ID));
    }

    @Test
    public void shouldAcceptAScheduleForARunOnOrdinaryCapacity() {
        final PipelineRun run = schedulableRun();
        doReturn(run).when(pipelineRunManager).loadPipelineRun(RUN_ID, false);
        doReturn(false).when(pipelineRunDockerOperationManager).isOnReservedCapacityNode(run);

        provider.verifySchedulable(RUN_ID);
    }

    private PipelineRun schedulableRun() {
        final PipelineRun run = new PipelineRun();
        run.setId(RUN_ID);
        run.setStatus(TaskStatus.RUNNING);
        final RunInstance instance = new RunInstance();
        instance.setSpot(false);
        run.setInstance(instance);
        return run;
    }
}
