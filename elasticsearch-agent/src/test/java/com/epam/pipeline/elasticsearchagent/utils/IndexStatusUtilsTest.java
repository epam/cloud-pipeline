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

package com.epam.pipeline.elasticsearchagent.utils;

import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IndexStatusUtilsTest {

    @Test
    void shouldDescribeErrorWithRootCause() {
        assertEquals("IllegalStateException: failed", IndexStatusUtils.errorMessage(
                new IllegalStateException("failed")));
        assertEquals("IllegalArgumentException: walk failed (IOException: Permission denied)",
                IndexStatusUtils.errorMessage(new IllegalArgumentException("walk failed",
                        new IOException("Permission denied"))));
    }

    @Test
    void shouldNameEntitySyncTypesAfterSearchDocumentTypes() {
        assertEquals("PIPELINE_RUN", SyncTypes.of(PipelineEvent.ObjectType.RUN));
        assertEquals("AZ_BLOB_STORAGE", SyncTypes.of(PipelineEvent.ObjectType.AZ));
        assertEquals("TOOL", SyncTypes.of(PipelineEvent.ObjectType.TOOL));
    }
}
