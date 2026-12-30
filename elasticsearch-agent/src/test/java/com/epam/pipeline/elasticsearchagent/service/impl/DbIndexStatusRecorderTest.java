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

package com.epam.pipeline.elasticsearchagent.service.impl;

import com.epam.pipeline.elasticsearchagent.dao.IndexStatusDao;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DbIndexStatusRecorderTest {

    private static final String SERVICE = "cp-search-srv";
    private static final String POD = "pod-1";
    private static final String VERSION = "0.16";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 12, 0, 0);
    private static final long DELAY = 30_000L;
    private static final long STORAGE_ID = 1L;
    private static final long STALE_POD_MINUTES = 10L;
    private static final long DROPPED_DAYS = 7L;
    private static final long RETRIED_MINUTES = 60L;

    private final IndexStatusDao dao = mock(IndexStatusDao.class);
    private final DbIndexStatusRecorder recorder = new DbIndexStatusRecorder(dao, SERVICE, POD, VERSION,
            STALE_POD_MINUTES, DROPPED_DAYS, RETRIED_MINUTES,
            Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));

    @Test
    void shouldRecordTheStorageFilter() {
        final StorageFilter filter = StorageFilter.of(0L, "1000", "", "", "");
        recorder.setStorageFilter(filter);

        recorder.register(Collections.singletonList("S3_FILE"), DELAY);

        verify(dao).upsertService(SERVICE, POD, VERSION, Collections.singletonList("S3_FILE"), DELAY,
                NOW, NOW, null, null, null, filter);
    }

    @Test
    void shouldRegisterSortedSynchronizers() {
        recorder.register(Arrays.asList("S3_FILE", "PIPELINE_RUN"), DELAY);

        verify(dao).upsertService(SERVICE, POD, VERSION, Arrays.asList("PIPELINE_RUN", "S3_FILE"), DELAY,
                NOW, NOW, null, null, null, StorageFilter.ALL);
    }

    @Test
    void shouldWriteHeartbeatWithActivitiesAndCleanUp() {
        recorder.register(Collections.singletonList("S3_FILE"), DELAY);
        recorder.cycleStarted();
        recorder.activity("S3_FILE", "1 of 2 storages");
        recorder.activity("PIPELINE_RUN", "loading events");
        recorder.activity("TOOL", "x");
        recorder.activity("TOOL", null);

        recorder.heartbeat();

        verify(dao).upsertService(SERVICE, POD, VERSION, Collections.singletonList("S3_FILE"), DELAY,
                NOW, NOW, NOW, null, "PIPELINE_RUN: loading events; S3_FILE: 1 of 2 storages",
                StorageFilter.ALL);
        verify(dao).deleteStalePods(SERVICE, POD, NOW.minusMinutes(STALE_POD_MINUTES));
        verify(dao).deleteStaleFailedEntities(NOW.minusDays(DROPPED_DAYS), NOW.minusMinutes(RETRIED_MINUTES));
    }

    @Test
    void shouldNotThrowWhenWritesFail() {
        doThrow(new IllegalStateException("DB is down")).when(dao)
                .upsertService(anyString(), anyString(), any(), any(), any(), any(), any(), any(), any(), any(),
                        any());
        doThrow(new IllegalStateException("DB is down")).when(dao).startStorage(anyLong(), any(), any(), any());
        when(dao.loadReindexRequested()).thenThrow(new IllegalStateException("DB is down"));

        recorder.heartbeat();
        recorder.storageStarted(STORAGE_ID, "S3_FILE");

        assertTrue(recorder.reindexRequested().isEmpty());
        verify(dao).deleteStalePods(eq(SERVICE), eq(POD), any());
    }

    @Test
    void shouldLoadLastSuccessAndNotFailWhenTheDatabaseFails() {
        when(dao.loadLastSuccess())
                .thenReturn(Collections.singletonMap(STORAGE_ID, NOW))
                .thenThrow(new IllegalStateException("DB is down"));

        assertEquals(Collections.singletonMap(STORAGE_ID, NOW), recorder.lastSuccess());
        assertTrue(recorder.lastSuccess().isEmpty());
    }

    @Test
    void shouldReadRequestsAgainAfterTheDatabaseFailed() {
        when(dao.loadReindexRequested())
                .thenThrow(new IllegalStateException("DB is down"))
                .thenThrow(new IllegalStateException("DB is down"))
                .thenReturn(Collections.singletonList(STORAGE_ID));

        assertTrue(recorder.reindexRequested().isEmpty());
        assertTrue(recorder.reindexRequested().isEmpty());
        assertEquals(Collections.singleton(STORAGE_ID), recorder.reindexRequested());
    }

    @Test
    void shouldRecordStorageOutcomesWithTruncatedError() {
        final String longError = StringUtils.repeat('e', DbIndexStatusRecorder.MAX_ERROR_LENGTH * 2);

        recorder.storageStarted(STORAGE_ID, "S3_FILE");
        recorder.storageSucceeded(STORAGE_ID, "S3_FILE", NOW.minusMinutes(1), 5L);
        recorder.storageFailed(STORAGE_ID, "S3_FILE", NOW.minusMinutes(1), longError);
        recorder.storageExcluded(Arrays.asList(2L, 3L), "S3_FILE");
        recorder.storagesUpdated(Arrays.asList(4L, 4L), "NFS_FILE_OBSERVER");

        verify(dao).startStorage(STORAGE_ID, "S3_FILE", SERVICE, NOW);
        verify(dao).finishStorage(STORAGE_ID, "S3_FILE", SERVICE, NOW.minusMinutes(1), NOW, 5L);
        final ArgumentCaptor<String> error = ArgumentCaptor.forClass(String.class);
        verify(dao).failStorage(eq(STORAGE_ID), eq("S3_FILE"), eq(SERVICE), eq(NOW.minusMinutes(1)), eq(NOW),
                error.capture());
        assertEquals(DbIndexStatusRecorder.MAX_ERROR_LENGTH, error.getValue().length());
        verify(dao).excludeStorage(2L, "S3_FILE", SERVICE, NOW);
        verify(dao).excludeStorage(3L, "S3_FILE", SERVICE, NOW);
        verify(dao, times(1)).updateStorage(4L, "NFS_FILE_OBSERVER", SERVICE, NOW);
    }

    @Test
    void shouldSetFinishTimeOfTypeStatus() {
        recorder.typeFinished(SyncTypeStatus.builder()
                .syncType("PIPELINE_RUN")
                .status(IndexSyncStatus.SUCCESS)
                .started(NOW.minusSeconds(1))
                .eventsLoaded(3L)
                .build());

        final ArgumentCaptor<SyncTypeStatus> status = ArgumentCaptor.forClass(SyncTypeStatus.class);
        verify(dao).upsertType(status.capture(), eq(SERVICE));
        assertEquals(NOW, status.getValue().getFinished());
        assertEquals(3L, status.getValue().getEventsLoaded());
    }

    @Test
    void shouldRecordFailedAndRecoveredEntities() {
        recorder.entityFailed("RUN", 1L, 3, NOW.minusHours(1), true, "Broken pipe");
        recorder.entityRecovered("RUN", 2L);

        verify(dao).upsertFailedEntity("RUN", 1L, 3, NOW.minusHours(1), NOW, true, "Broken pipe", SERVICE);
        verify(dao).deleteFailedEntity("RUN", 2L);
    }

    @Test
    void shouldReadVersionFromManifestWhenNotSet() {
        final DbIndexStatusRecorder withoutVersion = new DbIndexStatusRecorder(dao, SERVICE, POD, "",
                STALE_POD_MINUTES, DROPPED_DAYS, RETRIED_MINUTES,
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

        withoutVersion.register(Collections.emptyList(), DELAY);

        verify(dao).upsertService(eq(SERVICE), eq(POD), isNull(), eq(Collections.emptyList()), eq(DELAY),
                any(), any(), isNull(), isNull(), isNull(), eq(StorageFilter.ALL));
    }
}
