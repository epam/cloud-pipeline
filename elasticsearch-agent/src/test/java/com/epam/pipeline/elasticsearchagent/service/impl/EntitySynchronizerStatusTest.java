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

import com.epam.pipeline.elasticsearchagent.dao.PipelineEventDao;
import com.epam.pipeline.elasticsearchagent.model.EventType;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.service.EventToRequestConverter;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EntitySynchronizerStatusTest {

    private static final String INDEX = "cp-pipeline-run";
    private static final int CHUNK_SIZE = 1000;
    private static final int SEND_CHUNK_SIZE = 100;

    private final PipelineEventDao eventDao = mock(PipelineEventDao.class);
    private final EventToRequestConverter converter = mock(EventToRequestConverter.class);
    private final BulkRequestSender sender = mock(BulkRequestSender.class);
    private final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
    private final LocalDateTime syncStart = LocalDateTime.now();

    @Test
    void shouldNameSyncTypeAfterSearchDocumentType() {
        assertEquals("PIPELINE_RUN", synchronizer().getSyncType());
        assertEquals("S3_STORAGE", new EntitySynchronizer(eventDao, PipelineEvent.ObjectType.S3, "", converter,
                mock(ElasticIndexService.class), sender, CHUNK_SIZE).getSyncType());
    }

    @Test
    void shouldRecordSuccessfulPassWithoutEvents() {
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.RUN, syncStart, CHUNK_SIZE))
                .thenReturn(Collections.emptyList());

        synchronizer().synchronize(null, syncStart);

        final SyncTypeStatus status = recorded();
        assertEquals(IndexSyncStatus.SUCCESS, status.getStatus());
        assertEquals(0L, status.getEventsLoaded());
    }

    @Test
    void shouldRecordFailedDocuments() {
        final List<DocWriteRequest> requests = mockEventsAndRequests();
        when(sender.indexDocuments(INDEX, PipelineEvent.ObjectType.RUN, requests, syncStart, SEND_CHUNK_SIZE))
                .thenReturn(1);

        synchronizer().synchronize(null, syncStart);

        final SyncTypeStatus status = recorded();
        assertEquals(IndexSyncStatus.FAILED, status.getStatus());
        assertEquals(2L, status.getEventsLoaded());
        assertEquals(1L, status.getDocuments());
        assertEquals(1L, status.getFailed());
        assertEquals("1 of 2 documents are not indexed", status.getError());
    }

    @Test
    void shouldRecordIndexedDocuments() {
        final List<DocWriteRequest> requests = mockEventsAndRequests();
        when(sender.indexDocuments(INDEX, PipelineEvent.ObjectType.RUN, requests, syncStart, SEND_CHUNK_SIZE))
                .thenReturn(0);

        synchronizer().synchronize(null, syncStart);

        final SyncTypeStatus status = recorded();
        assertEquals(IndexSyncStatus.SUCCESS, status.getStatus());
        assertEquals(2L, status.getDocuments());
        assertNull(status.getError());
        assertNotNull(status.getStarted());
    }

    @Test
    void shouldRecordFailureOfPass() {
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.RUN, syncStart, CHUNK_SIZE))
                .thenThrow(new IllegalStateException("DB is down"));

        synchronizer().synchronize(null, syncStart);

        final SyncTypeStatus status = recorded();
        assertEquals(IndexSyncStatus.FAILED, status.getStatus());
        assertTrue(status.getError().contains("DB is down"), status.getError());
    }

    private List<DocWriteRequest> mockEventsAndRequests() {
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.RUN, syncStart, CHUNK_SIZE))
                .thenReturn(Arrays.asList(
                        createEvent(EventType.INSERT, syncStart.minusMinutes(1), PipelineEvent.ObjectType.RUN, 1L),
                        createEvent(EventType.INSERT, syncStart.minusMinutes(1), PipelineEvent.ObjectType.RUN, 2L)));
        final List<DocWriteRequest> requests = Arrays.asList(
                new IndexRequest(INDEX, "_doc", "1", ElasticStackVersion.V6),
                new IndexRequest(INDEX, "_doc", "2", ElasticStackVersion.V6));
        when(converter.buildIndexName()).thenReturn(INDEX);
        when(converter.convertEventsToRequest(anyList(), eq(INDEX), any())).thenReturn(requests);
        return requests;
    }

    private EntitySynchronizer synchronizer() {
        final EntitySynchronizer synchronizer = new EntitySynchronizer(eventDao, PipelineEvent.ObjectType.RUN,
                "pipeline_run.json", converter, mock(ElasticIndexService.class), sender, CHUNK_SIZE,
                SEND_CHUNK_SIZE);
        synchronizer.setIndexStatusRecorder(recorder);
        return synchronizer;
    }

    private static PipelineEvent createEvent(final EventType eventType, final LocalDateTime createdDate,
                                             final PipelineEvent.ObjectType objectType, final Long id) {
        final PipelineEvent event = new PipelineEvent();
        event.setEventType(eventType);
        event.setCreatedDate(createdDate);
        event.setObjectType(objectType);
        event.setObjectId(id);
        return event;
    }

    private SyncTypeStatus recorded() {
        final ArgumentCaptor<SyncTypeStatus> status = ArgumentCaptor.forClass(SyncTypeStatus.class);
        verify(recorder).typeFinished(status.capture());
        assertEquals("PIPELINE_RUN", status.getValue().getSyncType());
        return status.getValue();
    }
}
