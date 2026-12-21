/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package com.epam.pipeline.controller.pipeline;

import com.epam.pipeline.acl.run.RunApiService;
import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.entity.pipeline.run.EngineRunTask;
import com.epam.pipeline.entity.pipeline.run.EngineRunTaskFilter;
import com.epam.pipeline.entity.pipeline.run.EngineRunTaskKeys;
import com.epam.pipeline.entity.pipeline.run.EngineTaskStatus;
import com.epam.pipeline.entity.pipeline.run.EngineType;
import com.epam.pipeline.entity.pipeline.run.runtime.RunRuntimeData;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataType;
import com.epam.pipeline.entity.run.EngineRunTaskGroupStatsEntity;
import com.epam.pipeline.test.web.AbstractControllerTest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The runtime data and engine task endpoints, which the Nextflow view of the run logs form and the
 * nf-weblog-handler of the nextflow tool image call.
 */
@WebMvcTest(controllers = PipelineRunController.class)
public class PipelineRunControllerTest extends AbstractControllerTest {

    private static final long RUN_ID = 42L;
    private static final String RUN_URL = SERVLET_PATH + "/run/" + RUN_ID;
    private static final String RUNTIME_DATA_URL = RUN_URL + "/runtime/data";
    private static final String ENGINE_TASKS_URL = RUN_URL + "/engine/tasks";
    private static final String ENGINE_TASKS_STATS_URL = RUN_URL + "/engine/NEXTFLOW/tasks/stats";
    private static final String ENGINE_TASKS_FILTER_URL = RUN_URL + "/engine/NEXTFLOW/tasks/filter";
    private static final String RUN_INFO_URL = SERVLET_PATH + "/run/engine/NEXTFLOW/tasks/runInfo";
    private static final String TASK_ID = "1";
    private static final String TASK_GROUP = "ALIGN";
    private static final String TASK_KEY = "3f/1a2b";
    private static final int PAGE_SIZE = 20;

    @Autowired
    private RunApiService mockRunApiService;

    @Test
    public void shouldFailRuntimeDataForUnauthorizedUser() {
        performUnauthorizedRequest(post(RUNTIME_DATA_URL));
    }

    @Test
    @WithMockUser
    public void shouldPassTheRuntimeDataTypeAndParameters() throws Exception {
        final Map<String, String> parameters = Collections.singletonMap("hash", TASK_KEY);
        final RunRuntimeData expected = RunRuntimeData.builder()
                .type(RunSyncRuntimeDataType.NF_TASK)
                .data("content")
                .build();
        doReturn(expected).when(mockRunApiService)
                .getPipelineRunRuntimeData(RUN_ID, RunSyncRuntimeDataType.NF_TASK, parameters);

        final MvcResult result = performRequest(post(RUNTIME_DATA_URL)
                .param("type", RunSyncRuntimeDataType.NF_TASK.name())
                .content(stringOf(parameters)));

        verify(mockRunApiService).getPipelineRunRuntimeData(RUN_ID, RunSyncRuntimeDataType.NF_TASK, parameters);
        assertThat(result.getResponse().getContentAsString())
                .contains("\"type\":\"NF_TASK\"")
                .contains("\"data\":\"content\"");
    }

    @Test
    public void shouldFailConsumeEngineTasksForUnauthorizedUser() {
        performUnauthorizedRequest(post(ENGINE_TASKS_URL));
    }

    @Test
    @WithMockUser
    public void shouldConsumeEngineTaskEvents() throws Exception {
        doReturn(1).when(mockRunApiService).consumeRunEngineTaskEvents(eq(RUN_ID), any());

        final MvcResult result = performRequest(post(ENGINE_TASKS_URL)
                .content(stringOf(Collections.singletonList(task()))));

        final ArgumentCaptor<List<EngineRunTask>> captor = listCaptor();
        verify(mockRunApiService).consumeRunEngineTaskEvents(eq(RUN_ID), captor.capture());
        assertThat(captor.getValue()).containsExactly(task());
        assertThat(result.getResponse().getContentAsString()).contains("\"payload\":1");
    }

    @Test
    public void shouldFailResetEngineTasksForUnauthorizedUser() {
        performUnauthorizedRequest(delete(ENGINE_TASKS_URL));
    }

    @Test
    @WithMockUser
    public void shouldResetEngineTaskEvents() {
        performRequest(delete(ENGINE_TASKS_URL));

        verify(mockRunApiService).resetRunEngineTaskEvents(RUN_ID);
    }

    @Test
    public void shouldFailEngineTasksStatsForUnauthorizedUser() {
        performUnauthorizedRequest(get(ENGINE_TASKS_STATS_URL));
    }

    @Test
    @WithMockUser
    public void shouldLoadEngineTasksStatsByEngineType() throws Exception {
        final Map<String, EngineRunTaskGroupStatsEntity> expected = Collections.singletonMap(TASK_GROUP,
                EngineRunTaskGroupStatsEntity.builder()
                        .taskGroup(TASK_GROUP)
                        .statusCounts(Collections.singletonMap(EngineTaskStatus.RUNNING, 2L))
                        .build());
        doReturn(expected).when(mockRunApiService).loadEngineRunTasksStats(RUN_ID, EngineType.NEXTFLOW);

        final MvcResult result = performRequest(get(ENGINE_TASKS_STATS_URL));

        verify(mockRunApiService).loadEngineRunTasksStats(RUN_ID, EngineType.NEXTFLOW);
        assertThat(result.getResponse().getContentAsString()).contains("\"RUNNING\":2");
    }

    @Test
    public void shouldFailFilterEngineTasksForUnauthorizedUser() {
        performUnauthorizedRequest(post(ENGINE_TASKS_FILTER_URL));
    }

    @Test
    @WithMockUser
    public void shouldFilterEngineTasks() throws Exception {
        final EngineRunTaskFilter filter = EngineRunTaskFilter.builder()
                .taskGroup(TASK_GROUP)
                .statuses(Collections.singletonList(EngineTaskStatus.FAILED))
                .page(1)
                .pageSize(PAGE_SIZE)
                .build();
        doReturn(new PagedResult<>(Collections.singletonList(task()), 1))
                .when(mockRunApiService).filterEngineRunTasks(eq(RUN_ID), eq(EngineType.NEXTFLOW), any());

        final MvcResult result = performRequest(post(ENGINE_TASKS_FILTER_URL).content(stringOf(filter)));

        verify(mockRunApiService).filterEngineRunTasks(RUN_ID, EngineType.NEXTFLOW, filter);
        assertThat(result.getResponse().getContentAsString()).contains("\"totalCount\":1");
    }

    @Test
    public void shouldFailRunInfoByEngineTasksForUnauthorizedUser() {
        performUnauthorizedRequest(post(RUN_INFO_URL));
    }

    @Test
    @WithMockUser
    public void shouldLoadRunInfoByEngineTaskKeys() {
        final EngineRunTaskKeys keys = new EngineRunTaskKeys(Collections.singletonList(TASK_KEY));
        doReturn(Collections.emptyList()).when(mockRunApiService)
                .getPipelineRunInfoByEngineTask(eq(EngineType.NEXTFLOW), any());

        performRequest(post(RUN_INFO_URL).content(stringOf(keys)));

        final ArgumentCaptor<EngineRunTaskKeys> captor = ArgumentCaptor.forClass(EngineRunTaskKeys.class);
        verify(mockRunApiService).getPipelineRunInfoByEngineTask(eq(EngineType.NEXTFLOW), captor.capture());
        assertThat(captor.getValue().getEngineTaskKeys()).containsExactly(TASK_KEY);
    }

    private EngineRunTask task() {
        return EngineRunTask.builder()
                .taskId(TASK_ID)
                .taskGroup(TASK_GROUP)
                .taskKey(TASK_KEY)
                .engineType(EngineType.NEXTFLOW)
                .status(EngineTaskStatus.RUNNING)
                .build();
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<EngineRunTask>> listCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }
}
