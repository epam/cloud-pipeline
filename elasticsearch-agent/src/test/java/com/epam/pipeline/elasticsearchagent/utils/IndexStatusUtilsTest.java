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
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Collections;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IndexStatusUtilsTest {

    @Test
    void shouldOrderRequestedThenNeverIndexedThenOldestIndex() {
        final LocalDateTime now = LocalDateTime.parse("2026-12-10T12:00:00");
        final Map<Long, LocalDateTime> lastSuccess = new HashMap<>();
        lastSuccess.put(1L, now.minusHours(1));
        lastSuccess.put(2L, now.minusDays(2));
        lastSuccess.put(4L, now);

        assertEquals(Arrays.asList(4L, 3L, 5L, 2L, 1L), IndexStatusUtils.indexingOrder(
                Arrays.asList(1L, 2L, 3L, 4L, 5L), Collections.singleton(4L), lastSuccess, Function.identity()));
        assertEquals(Arrays.asList(1L, 2L), IndexStatusUtils.indexingOrder(
                Arrays.asList(1L, 2L), Collections.emptySet(), Collections.emptyMap(), Function.identity()));
    }

    @Test
    void shouldSkipStoragesIndexedRecentlyUnlessRequested() {
        final LocalDateTime now = IndexStatusUtils.now();
        final Map<Long, LocalDateTime> lastSuccess = new HashMap<>();
        lastSuccess.put(1L, now.minusMinutes(10));
        lastSuccess.put(2L, now.minusMinutes(10));
        lastSuccess.put(3L, now.minusHours(2));

        assertEquals(Arrays.asList(2L, 3L, 4L), IndexStatusUtils.dueForIndexing(Arrays.asList(1L, 2L, 3L, 4L),
                Collections.singleton(2L), lastSuccess, Duration.ofHours(1), Function.identity()));
        assertEquals(Arrays.asList(1L, 2L, 3L, 4L), IndexStatusUtils.dueForIndexing(Arrays.asList(1L, 2L, 3L, 4L),
                Collections.emptySet(), lastSuccess, Duration.ZERO, Function.identity()));
    }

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
