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
package com.epam.pipeline.elasticsearchagent.service.impl.converter.configuration;

import com.epam.pipeline.elasticsearchagent.exception.EntityLoadException;
import com.epam.pipeline.elasticsearchagent.exception.EntityNotFoundException;
import com.epam.pipeline.elasticsearchagent.service.impl.CloudPipelineAPIClient;
import com.epam.pipeline.exception.PipelineResponseApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RunConfigurationLoaderNotFoundTest {

    private static final long CONFIGURATION_ID = 7L;

    private final CloudPipelineAPIClient apiClient = mock(CloudPipelineAPIClient.class);
    private final RunConfigurationLoader loader = new RunConfigurationLoader(apiClient);

    @Test
    void shouldReportDeletedRunConfigurationAsNotFound() {
        when(apiClient.loadRunConfiguration(CONFIGURATION_ID)).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Failed to find run configuration by identifier '7'."));

        assertThrows(EntityNotFoundException.class, () -> loader.loadEntity(CONFIGURATION_ID));
    }

    @Test
    void shouldNotTakeDeletedPipelineWithTheSameIdForTheConfiguration() {
        when(apiClient.loadRunConfiguration(CONFIGURATION_ID)).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, Pipeline with requested id: '7' was not found."));

        assertThrows(EntityLoadException.class, () -> loader.loadEntity(CONFIGURATION_ID));
    }
}
