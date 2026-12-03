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

package com.epam.pipeline.controller.pipeline;

import com.epam.pipeline.entity.docker.ToolVersionDeletionMode;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.manager.pipeline.ToolApiService;
import com.epam.pipeline.test.web.AbstractControllerTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

@WebMvcTest(controllers = ToolController.class)
public class ToolControllerTest extends AbstractControllerTest {

    private static final String TOOL_DELETE_URL = SERVLET_PATH + "/tool/delete";
    private static final String REGISTRY = "registry:443";
    private static final String IMAGE = "library/image";
    private static final String VERSION = "1.0";

    @Autowired
    private ToolApiService mockToolApiService;

    @Test
    @WithMockUser
    public void shouldDeleteToolVersionByDigestByDefault() {
        doReturn(new Tool()).when(mockToolApiService)
                .deleteToolVersion(REGISTRY, IMAGE, VERSION, ToolVersionDeletionMode.DIGEST);

        performRequest(delete(TOOL_DELETE_URL)
                .params(multiValueMapOf("registry", REGISTRY, "image", IMAGE, "version", VERSION)));

        verify(mockToolApiService).deleteToolVersion(REGISTRY, IMAGE, VERSION, ToolVersionDeletionMode.DIGEST);
    }

    @Test
    @WithMockUser
    public void shouldDeleteOnlyToolVersionTagIfRequested() {
        doReturn(new Tool()).when(mockToolApiService)
                .deleteToolVersion(REGISTRY, IMAGE, VERSION, ToolVersionDeletionMode.TAG);

        performRequest(delete(TOOL_DELETE_URL)
                .params(multiValueMapOf("registry", REGISTRY, "image", IMAGE, "version", VERSION,
                        "mode", ToolVersionDeletionMode.TAG.name())));

        verify(mockToolApiService).deleteToolVersion(REGISTRY, IMAGE, VERSION, ToolVersionDeletionMode.TAG);
    }

    @Test
    @WithMockUser
    public void shouldDeleteWholeToolIfVersionIsNotSpecified() {
        doReturn(new Tool()).when(mockToolApiService).delete(REGISTRY, IMAGE, false);

        performRequest(delete(TOOL_DELETE_URL)
                .params(multiValueMapOf("registry", REGISTRY, "image", IMAGE,
                        "mode", ToolVersionDeletionMode.TAG.name())));

        verify(mockToolApiService).delete(REGISTRY, IMAGE, false);
        verify(mockToolApiService, never()).deleteToolVersion(anyString(), anyString(), anyString(),
                any(ToolVersionDeletionMode.class));
    }

    @Test
    public void shouldFailToolDeletionForUnauthorizedUser() {
        performUnauthorizedRequest(delete(TOOL_DELETE_URL));
        verify(mockToolApiService, never()).delete(anyString(), anyString(), anyBoolean());
    }
}
