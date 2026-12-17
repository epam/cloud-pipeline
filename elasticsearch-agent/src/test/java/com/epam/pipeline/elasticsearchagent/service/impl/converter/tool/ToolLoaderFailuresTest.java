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
package com.epam.pipeline.elasticsearchagent.service.impl.converter.tool;

import com.epam.pipeline.elasticsearchagent.exception.EntityLoadException;
import com.epam.pipeline.elasticsearchagent.exception.EntityNotFoundException;
import com.epam.pipeline.elasticsearchagent.model.EntityContainer;
import com.epam.pipeline.elasticsearchagent.model.ToolWithDescription;
import com.epam.pipeline.elasticsearchagent.service.impl.CloudPipelineAPIClient;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.exception.PipelineResponseApiException;
import com.epam.pipeline.exception.PipelineResponseHttpException;
import com.epam.pipeline.exception.PipelineResponseIOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The failures of {@link com.epam.pipeline.elasticsearchagent.service.impl.converter.AbstractCloudPipelineEntityLoader}
 * and {@link ToolLoader}, through a tool.
 */
class ToolLoaderFailuresTest {

    private static final long TOOL_ID = 243L;
    private static final String OWNER = "RBACTESTUSER4589878807752202904";

    private final CloudPipelineAPIClient apiClient = mock(CloudPipelineAPIClient.class);
    private final ToolLoader loader = new ToolLoader(apiClient);
    private final Tool tool = new Tool();

    @BeforeEach
    void setUp() {
        tool.setId(TOOL_ID);
        tool.setOwner(OWNER);
        tool.setImage("library/jupyter-notebook");
        when(apiClient.loadTool(String.valueOf(TOOL_ID))).thenReturn(tool);
    }

    @Test
    void shouldIndexEntityWithOwnerNameOnlyIfOwnerCannotBeLoaded() throws EntityNotFoundException {
        when(apiClient.loadUserByName(OWNER)).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, User with identifier not found: " + OWNER));

        final EntityContainer<ToolWithDescription> container = loader.loadEntity(TOOL_ID)
                .orElseThrow(AssertionError::new);

        final PipelineUser owner = container.getOwner();
        assertEquals(OWNER, owner.getUserName());
        assertNull(owner.getId());
    }

    @Test
    void shouldIndexToolWithoutVersionsIfVersionsCannotBeLoaded() throws EntityNotFoundException {
        when(apiClient.loadUserByName(OWNER)).thenReturn(new PipelineUser(OWNER));
        when(apiClient.loadToolDescription(TOOL_ID)).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Failed to connect to docker registry: '404 Not Found'"));

        final EntityContainer<ToolWithDescription> container = loader.loadEntity(TOOL_ID)
                .orElseThrow(AssertionError::new);

        assertEquals(tool, container.getEntity().getTool());
        assertEquals(TOOL_ID, (long) container.getEntity().getToolDescription().getToolId());
        assertNull(container.getEntity().getToolDescription().getVersions());
    }

    @Test
    void shouldFailToLoadEntityIfApiAnswersWithAnotherError() {
        when(apiClient.loadTool(String.valueOf(TOOL_ID))).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Access is denied"));

        final EntityLoadException error = assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
        assertTrue(error.getMessage().contains(String.valueOf(TOOL_ID)), error.getMessage());
        assertTrue(error.getMessage().contains("Access is denied"), error.getMessage());
    }

    @Test
    void shouldReportEntityAsNotFoundIfApiSaysSo() {
        when(apiClient.loadTool(String.valueOf(TOOL_ID))).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Tool with requested id: '" + TOOL_ID + "' was not found."));

        assertThrows(EntityNotFoundException.class, () -> loader.loadEntity(TOOL_ID));
    }

    @Test
    void shouldIndexEntityWithOwnerNameOnlyIfOwnerNameIsReadAsId() throws EntityNotFoundException {
        tool.setOwner("50082197");
        when(apiClient.loadUserByName("50082197")).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Failed to find user by id '50,082,197'."));

        final EntityContainer<ToolWithDescription> container = loader.loadEntity(TOOL_ID)
                .orElseThrow(AssertionError::new);

        assertEquals("50082197", container.getOwner().getUserName());
    }

    @Test
    void shouldFailToLoadEntityIfOwnerCannotBeLoadedForAnotherReason() {
        when(apiClient.loadUserByName(OWNER)).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, error.sql"));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
    }

    @Test
    void shouldFailToLoadToolIfItsRegistryCannotBeReached() {
        when(apiClient.loadUserByName(OWNER)).thenReturn(new PipelineUser(OWNER));
        when(apiClient.loadToolDescription(TOOL_ID)).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Failed to connect to docker registry: 'I/O error: "
                        + "Connection refused'"));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
    }

    @Test
    void shouldFailToLoadEntityIfApiCannotBeReached() {
        when(apiClient.loadTool(anyString())).thenThrow(new PipelineResponseIOException("Connection refused"));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
    }

    @Test
    void shouldFailToLoadEntityIfApiAnswersWithUnexpectedStatus() {
        when(apiClient.loadTool(anyString())).thenThrow(new PipelineResponseHttpException("Unexpected response "
                + "http code: 502"));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
    }

    @Test
    void shouldFailToLoadEntityIfOwnerCannotBeReached() {
        when(apiClient.loadUserByName(OWNER)).thenThrow(new PipelineResponseIOException("Connection refused"));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
    }

    @Test
    void shouldReportEntityAsNotFoundIfApiSaysSoWithGroupedId() {
        final long id = 1243L;
        when(apiClient.loadTool(String.valueOf(id))).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Tool with requested id: '1,243' was not found."));

        assertThrows(EntityNotFoundException.class, () -> loader.loadEntity(id));
    }

    @Test
    void shouldNotTakeAnotherTypeThatWasNotFoundForThisOne() {
        // e.g. the pipeline 243 that the tool 243 refers to
        when(apiClient.loadTool(String.valueOf(TOOL_ID))).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Pipeline with requested id: '243' was not found."));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
    }

    @Test
    void shouldNotTakeAnotherEntityThatWasNotFoundForThisOne() {
        // e.g. a tool linked to a deleted tool 1243: "id 1243 was not found" is not "id 243 was not found"
        when(apiClient.loadTool(String.valueOf(TOOL_ID))).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Tool with requested id: '1,243' was not found."));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(TOOL_ID));
    }
}
