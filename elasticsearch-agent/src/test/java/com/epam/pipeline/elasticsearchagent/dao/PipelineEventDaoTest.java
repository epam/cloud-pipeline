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
package com.epam.pipeline.elasticsearchagent.dao;

import com.epam.pipeline.elasticsearchagent.AbstractSpringApplicationTest;
import com.epam.pipeline.elasticsearchagent.model.EventType;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Transactional
class PipelineEventDaoTest extends AbstractSpringApplicationTest {

    @Autowired
    private PipelineEventDao pipelineEventDao;

    private PipelineEvent expectedPipelineEvent;

    @BeforeEach
    void setup() {
        expectedPipelineEvent = new PipelineEvent();
        expectedPipelineEvent.setEventType(EventType.INSERT);
        expectedPipelineEvent.setObjectType(PipelineEvent.ObjectType.PIPELINE);
        expectedPipelineEvent.setObjectId(1L);
        expectedPipelineEvent.setCreatedDate(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
        expectedPipelineEvent.setData("{\"tag\": {\"type\": \"string\", \"value\": \"admin\"}}");
    }

    @Test
    void shouldCreatePipelineEventTest() {
        pipelineEventDao.createPipelineEvent(expectedPipelineEvent);
        List<PipelineEvent> pipelineEvents =
                pipelineEventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.PIPELINE, LocalDateTime.now());
        assertEquals(1, pipelineEvents.size());
        PipelineEvent actualPipelineEvent = pipelineEvents.get(0);
        assertAll("actualPipelineEvent",
            () -> assertEquals(expectedPipelineEvent.getObjectId(), actualPipelineEvent.getObjectId()),
            () -> assertEquals(expectedPipelineEvent.getEventType(), actualPipelineEvent.getEventType()),
            () -> assertEquals(expectedPipelineEvent.getCreatedDate(), actualPipelineEvent.getCreatedDate()),
            () -> assertEquals(expectedPipelineEvent.getData(), actualPipelineEvent.getData()));
    }

    @Test
    void shouldDeleteEventByObjectIdTest() {
        pipelineEventDao.createPipelineEvent(expectedPipelineEvent);
        List<PipelineEvent> pipelineEvents =
                pipelineEventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.PIPELINE, LocalDateTime.now());
        assertEquals(1, pipelineEvents.size());
        pipelineEventDao.deleteEventByObjectId(1L, PipelineEvent.ObjectType.PIPELINE, LocalDateTime.now());
        List<PipelineEvent> actualEvents =
                pipelineEventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.PIPELINE, LocalDateTime.now());
        assertEquals(0, actualEvents.size());
    }

    @Test
    void shouldLoadOldestEventsFirstTest() {
        final LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        createEvent(3L, now.minusMinutes(1));
        createEvent(1L, now.minusMinutes(3));
        createEvent(4L, now);
        createEvent(2L, now.minusMinutes(2));

        final List<PipelineEvent> pipelineEvents = pipelineEventDao.loadPipelineEventsByObjectType(
                PipelineEvent.ObjectType.PIPELINE, now.plusMinutes(1), 3);

        assertEquals(Arrays.asList(1L, 2L, 3L), pipelineEvents.stream()
                .map(PipelineEvent::getObjectId)
                .collect(Collectors.toList()));
    }

    private void createEvent(final Long objectId, final LocalDateTime createdDate) {
        final PipelineEvent event = new PipelineEvent();
        event.setEventType(EventType.UPDATE);
        event.setObjectType(PipelineEvent.ObjectType.PIPELINE);
        event.setObjectId(objectId);
        event.setCreatedDate(createdDate);
        pipelineEventDao.createPipelineEvent(event);
    }
}
