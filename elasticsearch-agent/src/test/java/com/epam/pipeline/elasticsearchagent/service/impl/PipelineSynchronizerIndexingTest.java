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
import com.epam.pipeline.elasticsearchagent.exception.EntityLoadException;
import com.epam.pipeline.elasticsearchagent.exception.EntityNotFoundException;
import com.epam.pipeline.elasticsearchagent.model.EntityContainer;
import com.epam.pipeline.elasticsearchagent.model.EventType;
import com.epam.pipeline.elasticsearchagent.model.PipelineDoc;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.service.BulkResponsePostProcessor;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.pipeline.PipelineLoader;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.pipeline.PipelineMapper;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.exception.PipelineResponseApiException;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.common.xcontent.XContentFactory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PipelineSynchronizerIndexingTest {

    private static final long PIPELINE_ID = 7L;
    private static final String PIPELINE_INDEX = "cp-pipeline";

    private final PipelineEventDao eventDao = mock(PipelineEventDao.class);
    private final CloudPipelineAPIClient apiClient = mock(CloudPipelineAPIClient.class);
    private final ElasticsearchServiceClient elasticsearchClient = mock(ElasticsearchServiceClient.class);
    private final PipelineLoader loader = mock(PipelineLoader.class);
    private final PipelineMapper mapper = mock(PipelineMapper.class);
    private final BulkResponsePostProcessor postProcessor = mock(BulkResponsePostProcessor.class);
    private final PipelineCodeHandler codeHandler = mock(PipelineCodeHandler.class);
    private final PipelineSynchronizer synchronizer = new PipelineSynchronizer(eventDao,
            "pipeline.json", "pipeline_code.json", "cp-", "pipeline", "pipeline-code", "src/", 1000,
            10 * 1024 * 1024, apiClient, elasticsearchClient, mock(ElasticIndexService.class), loader, mapper,
            codeHandler, postProcessor);

    private final LocalDateTime syncStart = LocalDateTime.now();

    @Test
    void shouldCountFailedAttemptOfPipelineWhoseDocumentCannotBeSent() throws Exception {
        mockPipelines(PIPELINE_ID);
        when(elasticsearchClient.sendRequests(anyString(), anyList())).thenThrow(
                new ElasticsearchException("Failed to insert Elasticsearch documents: Broken pipe",
                        new IOException("Broken pipe")));
        when(elasticsearchClient.isIndexExists(PIPELINE_INDEX)).thenReturn(true);

        synchronizer.synchronize(null, syncStart);

        verify(postProcessor).postProcessFailure(
                eq(Arrays.asList(PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE)),
                eq(PIPELINE_ID), eq(syncStart), any());
    }

    @Test
    void shouldStopIfElasticsearchIsNotAvailable() throws Exception {
        mockPipelines(PIPELINE_ID, PIPELINE_ID + 1);
        when(elasticsearchClient.sendRequests(anyString(), anyList()))
                .thenThrow(new ElasticsearchException("Connection refused"));
        when(elasticsearchClient.isIndexExists(PIPELINE_INDEX))
                .thenThrow(new ElasticsearchException("Connection refused"));

        synchronizer.synchronize(null, syncStart);

        verify(elasticsearchClient, times(1)).sendRequests(anyString(), anyList());
        verify(postProcessor, never()).postProcessFailure(any(), anyLong(), any(), anyString());
    }

    @Test
    void shouldCountFailedAttemptOfPipelineThatCannotBeLoaded() throws Exception {
        mockPipelines(PIPELINE_ID);
        when(loader.loadEntity(PIPELINE_ID)).thenThrow(new EntityLoadException(
                "PipelineLoader cannot load the entity 7", new IllegalStateException("Access is denied")));

        synchronizer.synchronize(null, syncStart);

        verify(postProcessor).postProcessLoadFailure(
                Arrays.asList(PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE),
                PIPELINE_ID, syncStart, "PipelineLoader cannot load the entity 7", false);
        verify(elasticsearchClient, never()).sendRequests(anyString(), anyList());
    }

    @Test
    void shouldCountFailedAttemptOfPipelineWhoseVersionsCannotBeLoaded() throws Exception {
        mockPipelines(PIPELINE_ID);
        when(apiClient.loadPipelineVersions(PIPELINE_ID)).thenThrow(new PipelineResponseApiException(
                "Unexpected response api status: ERROR, GitLab is not available"));

        synchronizer.synchronize(null, syncStart);

        verify(postProcessor).postProcessLoadFailure(
                eq(Arrays.asList(PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE)),
                eq(PIPELINE_ID), eq(syncStart), argThat(message -> message.contains("GitLab is not available")),
                eq(false));
        verify(elasticsearchClient, never()).sendRequests(anyString(), anyList());
    }

    @Test
    void shouldCountFailedAttemptOfPipelineCodeOnlyAsCode() throws Exception {
        final PipelineEvent codeEvent = new PipelineEvent();
        codeEvent.setEventType(EventType.UPDATE);
        codeEvent.setObjectType(PipelineEvent.ObjectType.PIPELINE_CODE);
        codeEvent.setObjectId(PIPELINE_ID);
        codeEvent.setCreatedDate(syncStart.minusMinutes(1));
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.PIPELINE_CODE, syncStart))
                .thenReturn(Collections.singletonList(codeEvent));
        when(codeHandler.processGitEvents(eq(PIPELINE_ID), anyList())).thenThrow(new EntityLoadException(
                "PipelineLoader cannot load the entity 7", new IllegalStateException("Access is denied")));

        synchronizer.synchronize(null, syncStart);

        verify(postProcessor).postProcessLoadFailure(Collections.singletonList(PipelineEvent.ObjectType.PIPELINE_CODE),
                PIPELINE_ID, syncStart, "PipelineLoader cannot load the entity 7", false);
    }

    private void mockPipelines(final Long... ids) throws EntityNotFoundException {
        final List<PipelineEvent> events = new ArrayList<>();
        for (final Long id : ids) {
            final PipelineEvent event = new PipelineEvent();
            event.setEventType(EventType.UPDATE);
            event.setObjectType(PipelineEvent.ObjectType.PIPELINE);
            event.setObjectId(id);
            event.setCreatedDate(syncStart.minusMinutes(1));
            events.add(event);
            final Pipeline pipeline = new Pipeline();
            pipeline.setId(id);
            final EntityContainer<PipelineDoc> container = EntityContainer.<PipelineDoc>builder()
                    .entity(PipelineDoc.builder().pipeline(pipeline).build())
                    .build();
            when(loader.loadEntity(id)).thenReturn(Optional.of(container));
            when(mapper.map(container)).thenAnswer(invocation -> emptyDocument());
            when(apiClient.loadPipelineVersions(id)).thenReturn(Collections.emptyList());
        }
        when(eventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.PIPELINE, syncStart))
                .thenReturn(events);
    }

    private static Object emptyDocument() throws IOException {
        return XContentFactory.jsonBuilder().startObject().endObject();
    }
}
