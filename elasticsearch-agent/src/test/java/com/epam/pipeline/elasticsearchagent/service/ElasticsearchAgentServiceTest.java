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

package com.epam.pipeline.elasticsearchagent.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ElasticsearchAgentServiceTest {

    private static final long ENTITY_DELAY = 30_000L;
    private static final long FILE_DELAY = 60_000L;

    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final ElasticsearchSynchronizer runs = synchronizer("PIPELINE_RUN", false);
    private final ElasticsearchSynchronizer observer = synchronizer("NFS_FILE_OBSERVER", false);
    private final ElasticsearchSynchronizer s3Files = synchronizer("S3_FILE", true);
    private final ElasticsearchSynchronizer nfsFiles = synchronizer("NFS_FILE", true);
    private final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
    private final ElasticsearchAgentService service = new ElasticsearchAgentService(pool,
            Optional.of(new HashSet<>(Arrays.asList(runs, observer, s3Files, nfsFiles))), Optional.of(recorder),
            ENTITY_DELAY, FILE_DELAY);

    @AfterEach
    void tearDown() {
        service.destroy();
        pool.shutdownNow();
    }

    @Test
    void shouldScheduleEntityCycleAndOneLoopPerFileSynchronizer() {
        final ScheduledTaskRegistrar registrar = new ScheduledTaskRegistrar();

        service.configureTasks(registrar);

        final List<IntervalTask> tasks = registrar.getFixedDelayTaskList();
        assertEquals(3, tasks.size());
        assertEquals(1, tasks.stream().filter(task -> task.getIntervalDuration()
                .equals(Duration.ofMillis(ENTITY_DELAY))).count());
        assertEquals(2, tasks.stream().filter(task -> task.getIntervalDuration()
                .equals(Duration.ofMillis(FILE_DELAY))).count());
    }

    @Test
    void shouldRunOnlyEntitySynchronizersInEntityCycle() {
        service.synchronizeEntities();

        verify(runs).synchronize(any(), any());
        verify(observer).synchronize(any(), any());
        verify(s3Files, never()).synchronize(any(), any());
        verify(nfsFiles, never()).synchronize(any(), any());
        final InOrder order = inOrder(recorder);
        order.verify(recorder).cycleStarted();
        order.verify(recorder).cycleFinished();
    }

    @Test
    void shouldRunFileSynchronizerOnItsOwnAndSurviveItsFailure() {
        doThrow(new IllegalStateException("listing failed")).when(s3Files).synchronize(any(), any());

        service.synchronizeFiles(s3Files);

        verify(s3Files).synchronize(any(), any());
        verify(runs, never()).synchronize(any(), any());
        verify(recorder, never()).cycleStarted();
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldRegisterAllSynchronizersWithTheEntityDelay() {
        final ArgumentCaptor<List<String>> names = ArgumentCaptor.forClass(List.class);

        service.registerSynchronizers();

        verify(recorder).register(names.capture(), eq(ENTITY_DELAY));
        assertEquals(new HashSet<>(Arrays.asList("NFS_FILE", "NFS_FILE_OBSERVER", "PIPELINE_RUN", "S3_FILE")),
                new HashSet<>(names.getValue()));
    }

    private static ElasticsearchSynchronizer synchronizer(final String type, final boolean files) {
        final ElasticsearchSynchronizer synchronizer = mock(ElasticsearchSynchronizer.class);
        when(synchronizer.getSyncType()).thenReturn(type);
        when(synchronizer.isFileSynchronizer()).thenReturn(files);
        return synchronizer;
    }
}
