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
package com.epam.pipeline.elasticsearchagent.service.impl.converter;

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.client.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearch.model.DeleteRequest;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearchagent.exception.EntityLoadException;
import com.epam.pipeline.elasticsearchagent.model.EventType;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.service.EntityLoader;
import com.epam.pipeline.elasticsearchagent.service.EntityMapper;
import com.epam.pipeline.elasticsearchagent.service.impl.ElasticIndexService;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.configuration.RunConfigurationDocumentBuilder;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.configuration.RunConfigurationEventConverter;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.configuration.RunConfigurationLoader;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class EventToRequestConverterLoadFailureTest {

    private static final String INDEX = "cp-tool";
    private static final long FAILING_ID = 243L;
    private static final long DELETED_ID = 12L;
    private static final String ERROR = "ToolLoader cannot load the entity 243: Access is denied";

    @Test
    void shouldReportEntityThatCannotBeLoadedAndConvertTheOthers() throws Exception {
        final EntityLoader<Object> loader = mock(EntityLoader.class);
        when(loader.loadEntity(FAILING_ID)).thenThrow(new EntityLoadException(ERROR, new IllegalStateException()));
        final EventToRequestConverterImpl<Object> converter = new EventToRequestConverterImpl<>(
                "cp-", "tool", loader, mock(EntityMapper.class), ElasticStackVersion.V6);
        final Map<Long, String> failures = new HashMap<>();

        final List<DocWriteRequest> requests = converter.convertEventsToRequest(
                Arrays.asList(event(FAILING_ID, EventType.UPDATE), event(DELETED_ID, EventType.DELETE)), INDEX,
                failures::put);

        assertEquals(Collections.singletonMap(FAILING_ID, ERROR), failures);
        assertEquals(1, requests.size());
        assertEquals(String.valueOf(DELETED_ID), requests.get(0).id());
        assertTrue(requests.get(0) instanceof DeleteRequest);
    }

    @Test
    void shouldSkipEntityThatCannotBeLoadedWithoutHandler() throws Exception {
        final EntityLoader<Object> loader = mock(EntityLoader.class);
        when(loader.loadEntity(FAILING_ID)).thenThrow(new EntityLoadException(ERROR, new IllegalStateException()));
        final EventToRequestConverterImpl<Object> converter = new EventToRequestConverterImpl<>(
                "cp-", "tool", loader, mock(EntityMapper.class), ElasticStackVersion.V6);

        assertTrue(converter.convertEventsToRequest(
                Collections.singletonList(event(FAILING_ID, EventType.UPDATE)), INDEX).isEmpty());
    }

    @Test
    void shouldReportRunConfigurationThatCannotBeLoaded() throws Exception {
        final RunConfigurationLoader loader = mock(RunConfigurationLoader.class);
        final ElasticIndexService indexService = mock(ElasticIndexService.class);
        when(loader.loadEntity(FAILING_ID)).thenThrow(new EntityLoadException(ERROR, new IllegalStateException()));
        when(indexService.getDeleteRequests(anyString(), anyString())).thenReturn(Collections.emptyList());
        final RunConfigurationEventConverter converter = new RunConfigurationEventConverter("cp-",
                "run-configuration", loader, mock(RunConfigurationDocumentBuilder.class),
                mock(ElasticsearchServiceClient.class), indexService);
        final Map<Long, String> failures = new HashMap<>();

        final List<DocWriteRequest> requests = converter.convertEventsToRequest(
                Collections.singletonList(event(FAILING_ID, EventType.UPDATE)), "cp-run-configuration",
                failures::put);

        assertEquals(Collections.singletonMap(FAILING_ID, ERROR), failures);
        assertTrue(requests.isEmpty());
    }

    private static PipelineEvent event(final long id, final EventType type) {
        final PipelineEvent event = new PipelineEvent();
        event.setObjectId(id);
        event.setEventType(type);
        event.setObjectType(PipelineEvent.ObjectType.TOOL);
        event.setCreatedDate(LocalDateTime.now());
        return event;
    }
}
