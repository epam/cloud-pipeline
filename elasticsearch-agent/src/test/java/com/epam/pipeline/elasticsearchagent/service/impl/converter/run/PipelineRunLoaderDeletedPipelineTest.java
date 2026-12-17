/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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
package com.epam.pipeline.elasticsearchagent.service.impl.converter.run;

import com.epam.pipeline.elasticsearchagent.exception.EntityLoadException;
import com.epam.pipeline.elasticsearchagent.exception.EntityNotFoundException;
import com.epam.pipeline.elasticsearchagent.model.EntityContainer;
import com.epam.pipeline.elasticsearchagent.model.PermissionsContainer;
import com.epam.pipeline.elasticsearchagent.model.PipelineRunWithLog;
import com.epam.pipeline.elasticsearchagent.service.impl.CloudPipelineAPIClient;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.exception.PipelineResponseApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PipelineRunLoaderDeletedPipelineTest {

    private static final long RUN_ID = 42L;
    private static final long PIPELINE_ID = 1017L;
    private static final String OWNER = "USER1";

    private final CloudPipelineAPIClient apiClient = mock(CloudPipelineAPIClient.class);
    private final PipelineRunLoader loader = new PipelineRunLoader(apiClient);

    @BeforeEach
    void setUp() {
        final PipelineRun run = new PipelineRun();
        run.setId(RUN_ID);
        run.setOwner(OWNER);
        run.setPipelineId(PIPELINE_ID);
        final PipelineRunWithLog runWithLog = new PipelineRunWithLog();
        runWithLog.setPipelineRun(run);
        when(apiClient.loadPipelineRunWithLogs(RUN_ID)).thenReturn(runWithLog);
        when(apiClient.loadPipelineRun(RUN_ID)).thenReturn(run);
        when(apiClient.loadUserByName(OWNER)).thenReturn(new PipelineUser(OWNER));
    }

    @Test
    void shouldIndexRunOfDeletedPipelineForItsOwnerOnly() throws EntityNotFoundException {
        when(apiClient.loadPermissionsForEntity(PIPELINE_ID, AclClass.PIPELINE)).thenThrow(
                new PipelineResponseApiException("Unexpected response api status: ERROR, "
                        + "Error: entity with id '1,017' and class 'PIPELINE' was not found."));

        final EntityContainer<PipelineRunWithLog> container = loader.loadEntity(RUN_ID)
                .orElseThrow(AssertionError::new);

        // the same as for a run without a pipeline
        final PermissionsContainer expected = new PermissionsContainer();
        expected.add(Collections.emptyList(), OWNER);
        assertEquals(expected.getAllowedUsers(), container.getPermissions().getAllowedUsers());
        assertEquals(expected.getAllowedGroups(), container.getPermissions().getAllowedGroups());
        assertEquals(Collections.singleton(OWNER), container.getPermissions().getAllowedUsers());
    }

    @Test
    void shouldFailToLoadRunIfPermissionsOfItsPipelineCannotBeLoadedForAnotherReason() {
        when(apiClient.loadPermissionsForEntity(PIPELINE_ID, AclClass.PIPELINE)).thenThrow(
                new PipelineResponseApiException("Unexpected response api status: ERROR, error.sql"));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(RUN_ID));
    }
}
