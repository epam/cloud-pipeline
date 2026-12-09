/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.dao.tool.ToolVulnerabilityDao;
import com.epam.pipeline.entity.docker.ToolDescription;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.manager.docker.ToolVersionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;

public class ToolScanInfoManagerUnitTest {

    private static final Long TOOL_ID = 1L;
    private static final String IMAGE = "library/image";

    @Mock
    private ToolManager toolManager;
    @Mock
    private ToolVersionManager toolVersionManager;
    @Mock
    private ToolVulnerabilityDao toolVulnerabilityDao;

    @InjectMocks
    private ToolScanInfoManager toolScanInfoManager;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    public void shouldReturnEmptyVersionsForToolWithoutTagsInRegistry() {
        final Tool tool = new Tool();
        tool.setId(TOOL_ID);
        tool.setImage(IMAGE);
        doReturn(tool).when(toolManager).loadExisting(TOOL_ID);
        doReturn(Collections.emptyList()).when(toolManager).loadTags(any(Tool.class));

        final ToolDescription info = toolScanInfoManager.loadToolInfo(TOOL_ID);

        assertEquals(TOOL_ID, info.getToolId());
        assertNotNull(info.getVersions());
        assertTrue(info.getVersions().isEmpty());
        verifyNoInteractions(toolVersionManager, toolVulnerabilityDao);
    }
}
