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

package com.epam.pipeline.billingreportagent.service.impl.loader;

import com.epam.pipeline.billingreportagent.service.impl.CloudPipelineAPIClient;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The API answers an empty list with no payload, which the client returns as null.
 */
public class PipelineRunLoaderTest {

    private static final int LOAD_STEP = 30;

    private final CloudPipelineAPIClient apiClient = Mockito.mock(CloudPipelineAPIClient.class);
    private final PipelineRunLoader loader = new PipelineRunLoader(apiClient, LOAD_STEP, "CP_BILLING_OWNER");

    @Test
    public void shouldPreparePipelinesWhenApiReturnsNoPipelines() {
        Mockito.doReturn(null).when(apiClient).loadAllPipelines();

        assertTrue(loader.preparePipelines(apiClient).isEmpty());
    }
}
