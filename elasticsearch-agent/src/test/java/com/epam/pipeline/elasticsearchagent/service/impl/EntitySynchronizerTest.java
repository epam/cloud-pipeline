/*
 * Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearchagent.dao.PipelineEventDao;
import com.epam.pipeline.elasticsearchagent.exception.ElasticClientException;
import com.epam.pipeline.elasticsearchagent.model.EventType;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.model.ToolWithDescription;
import com.epam.pipeline.elasticsearchagent.service.EventToRequestConverter;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.EventToRequestConverterImpl;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.tool.ToolLoader;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.tool.ToolMapper;
import com.epam.pipeline.exception.PipelineResponseIOException;
import com.epam.pipeline.elasticsearchagent.utils.EventProcessorUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EntitySynchronizerTest {

    private static final String INDEX = "cp-pipeline-run";
    private static final String MAPPING = "pipeline_run.json";
    private static final int CHUNK_SIZE = 1000;
    private static final int SEND_CHUNK_SIZE = 100;

    @Test
    void testUpdatedObjectMergeEvents() {
        List<PipelineEvent> pipelineEvents = new ArrayList<>();
        PipelineEvent event1 = createEvent(EventType.INSERT, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 1L);
        pipelineEvents.add(event1);
        PipelineEvent event2 = createEvent(EventType.INSERT, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 2L);
        pipelineEvents.add(event2);
        PipelineEvent event3 = createEvent(EventType.UPDATE, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 1L);
        pipelineEvents.add(event3);
        PipelineEvent event4 = createEvent(EventType.UPDATE, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 1L);
        pipelineEvents.add(event4);

        List<PipelineEvent> mergeEvents = EventProcessorUtils.mergeEvents(pipelineEvents);

        assertEquals(2, mergeEvents.size());
    }

    @Test
    void testDeletedObjectMergeEvents() {
        List<PipelineEvent> pipelineEvents = new ArrayList<>();
        PipelineEvent event1 = createEvent(EventType.INSERT, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 1L);
        pipelineEvents.add(event1);
        PipelineEvent event2 = createEvent(EventType.INSERT, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 2L);
        pipelineEvents.add(event2);
        PipelineEvent event3 = createEvent(EventType.UPDATE, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 1L);
        pipelineEvents.add(event3);
        PipelineEvent event4 = createEvent(EventType.DELETE, LocalDateTime.now(), PipelineEvent.ObjectType.RUN, 1L);
        pipelineEvents.add(event4);

        List<PipelineEvent> mergeEvents = EventProcessorUtils.mergeEvents(pipelineEvents);

        assertEquals(2, mergeEvents.size());
    }

    @Test
    void shouldWarnWhenDocumentsAreNotIndexed() throws ElasticClientException {
        assertEquals(Collections.singletonList(
                "Finished RUN synchronization with errors: 1 of 1 documents are not indexed."), synchronize(1));
    }

    @Test
    void shouldNotWarnWhenAllDocumentsAreIndexed() throws ElasticClientException {
        assertEquals(Collections.emptyList(), synchronize(0));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldCountFailedAttemptOfEntityThatCannotBeLoaded() {
        final PipelineEventDao eventDao = mock(PipelineEventDao.class);
        final EventToRequestConverter converter = mock(EventToRequestConverter.class);
        final BulkRequestSender sender = mock(BulkRequestSender.class);
        final LocalDateTime syncStart = LocalDateTime.now();
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.TOOL, syncStart, CHUNK_SIZE))
                .thenReturn(Collections.singletonList(
                        createEvent(EventType.UPDATE, syncStart.minusMinutes(1), PipelineEvent.ObjectType.TOOL, 7L)));
        when(converter.buildIndexName()).thenReturn(INDEX);
        when(converter.convertEventsToRequest(anyList(), eq(INDEX), any())).thenAnswer(invocation -> {
            ((BiConsumer<Long, String>) invocation.getArgument(2)).accept(7L, "ToolLoader cannot load the entity 7");
            return Collections.emptyList();
        });

        new EntitySynchronizer(eventDao, PipelineEvent.ObjectType.TOOL, MAPPING, converter,
                mock(ElasticIndexService.class), sender, CHUNK_SIZE, SEND_CHUNK_SIZE).synchronize(null, syncStart);

        verify(sender).reportLoadFailure(Collections.singletonList(PipelineEvent.ObjectType.TOOL), 7L, syncStart,
                "ToolLoader cannot load the entity 7", false);
        verify(sender, never()).indexDocuments(any(), any(PipelineEvent.ObjectType.class), anyList(), any(),
                anyInt());
    }

    @Test
    void shouldCountFailedAttemptOfToolWhenApiCannotBeReached() {
        final PipelineEventDao eventDao = mock(PipelineEventDao.class);
        final CloudPipelineAPIClient apiClient = mock(CloudPipelineAPIClient.class);
        final BulkRequestSender sender = mock(BulkRequestSender.class);
        final LocalDateTime syncStart = LocalDateTime.now();
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.TOOL, syncStart, CHUNK_SIZE))
                .thenReturn(Collections.singletonList(
                        createEvent(EventType.UPDATE, syncStart.minusMinutes(1), PipelineEvent.ObjectType.TOOL, 7L)));
        when(apiClient.loadTool("7")).thenThrow(new PipelineResponseIOException("Connection refused"));
        final EventToRequestConverterImpl<ToolWithDescription> converter = new EventToRequestConverterImpl<>(
                "cp-", "tool", new ToolLoader(apiClient), new ToolMapper(), ElasticStackVersion.V6);

        new EntitySynchronizer(eventDao, PipelineEvent.ObjectType.TOOL, MAPPING, converter,
                mock(ElasticIndexService.class), sender, CHUNK_SIZE, SEND_CHUNK_SIZE).synchronize(null, syncStart);

        verify(sender).reportLoadFailure(eq(Collections.singletonList(PipelineEvent.ObjectType.TOOL)), eq(7L),
                eq(syncStart), argThat(message -> message.contains("Connection refused")), eq(false));
        verify(sender, never()).indexDocuments(any(), any(PipelineEvent.ObjectType.class), anyList(), any(),
                anyInt());
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldReportEntityWhoseEventsFillTheChunkAsBlockingItsType() {
        final int chunkSize = 2;
        final PipelineEventDao eventDao = mock(PipelineEventDao.class);
        final EventToRequestConverter converter = mock(EventToRequestConverter.class);
        final BulkRequestSender sender = mock(BulkRequestSender.class);
        final LocalDateTime syncStart = LocalDateTime.now();
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.RUN, syncStart, chunkSize))
                .thenReturn(Arrays.asList(
                        createEvent(EventType.UPDATE, syncStart.minusMinutes(2), PipelineEvent.ObjectType.RUN, 7L),
                        createEvent(EventType.UPDATE, syncStart.minusMinutes(1), PipelineEvent.ObjectType.RUN, 7L)));
        when(converter.buildIndexName()).thenReturn(INDEX);
        when(converter.convertEventsToRequest(anyList(), eq(INDEX), any())).thenAnswer(invocation -> {
            ((BiConsumer<Long, String>) invocation.getArgument(2)).accept(7L, "PipelineRunLoader cannot load 7");
            return Collections.emptyList();
        });

        new EntitySynchronizer(eventDao, PipelineEvent.ObjectType.RUN, MAPPING, converter,
                mock(ElasticIndexService.class), sender, chunkSize, SEND_CHUNK_SIZE).synchronize(null, syncStart);

        verify(sender).reportLoadFailure(Collections.singletonList(PipelineEvent.ObjectType.RUN), 7L, syncStart,
                "PipelineRunLoader cannot load 7", true);
    }

    private List<String> synchronize(final int failedDocuments) throws ElasticClientException {
        final PipelineEventDao eventDao = mock(PipelineEventDao.class);
        final EventToRequestConverter converter = mock(EventToRequestConverter.class);
        final ElasticIndexService indexService = mock(ElasticIndexService.class);
        final BulkRequestSender sender = mock(BulkRequestSender.class);
        final LocalDateTime syncStart = LocalDateTime.now();
        final List<PipelineEvent> events = Arrays.asList(
                createEvent(EventType.INSERT, syncStart.minusMinutes(2), PipelineEvent.ObjectType.RUN, 1L),
                createEvent(EventType.UPDATE, syncStart.minusMinutes(1), PipelineEvent.ObjectType.RUN, 1L));
        final List<DocWriteRequest> requests = Collections.singletonList(
                new IndexRequest(INDEX, "_doc", "1", ElasticStackVersion.V6));
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.RUN, syncStart, CHUNK_SIZE))
                .thenReturn(events);
        when(converter.buildIndexName()).thenReturn(INDEX);
        when(converter.convertEventsToRequest(anyList(), eq(INDEX), any())).thenReturn(requests);
        when(sender.indexDocuments(INDEX, PipelineEvent.ObjectType.RUN, requests, syncStart, SEND_CHUNK_SIZE))
                .thenReturn(failedDocuments);
        final Logger logger = (Logger) LogManager.getLogger(EntitySynchronizer.class);
        final WarningAppender appender = new WarningAppender();
        appender.start();
        logger.addAppender(appender);
        try {
            new EntitySynchronizer(eventDao, PipelineEvent.ObjectType.RUN, MAPPING, converter, indexService,
                    sender, CHUNK_SIZE, SEND_CHUNK_SIZE).synchronize(null, syncStart);
        } finally {
            logger.removeAppender(appender);
            appender.stop();
        }

        verify(indexService).createIndexIfNotExist(INDEX, MAPPING);
        verify(converter).convertEventsToRequest(argThat(merged -> merged.size() == 1), eq(INDEX), any());
        verify(sender).indexDocuments(INDEX, PipelineEvent.ObjectType.RUN, requests, syncStart, SEND_CHUNK_SIZE);
        return appender.getWarnings();
    }

    private PipelineEvent createEvent(EventType eventType, LocalDateTime createdDate,
                                      PipelineEvent.ObjectType type, Long objectId) {
        PipelineEvent event = new PipelineEvent();
        event.setEventType(eventType);
        event.setCreatedDate(createdDate);
        event.setObjectType(type);
        event.setObjectId(objectId);

        return event;
    }

    private static final class WarningAppender extends AbstractAppender {

        private final List<String> warnings = new ArrayList<>();

        WarningAppender() {
            super("warnings", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(final LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                warnings.add(event.getMessage().getFormattedMessage());
            }
        }

        List<String> getWarnings() {
            return warnings;
        }
    }
}
