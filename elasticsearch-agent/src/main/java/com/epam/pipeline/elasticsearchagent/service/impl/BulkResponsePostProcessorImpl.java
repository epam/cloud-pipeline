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

import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearchagent.dao.PipelineEventDao;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.service.BulkResponsePostProcessor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Deletes the events of an entity once its documents are indexed.
 * <p>
 * An entity whose documents fail is retried in the next cycles, since its events stay. Its consecutive failed
 * attempts that its documents cause (see {@link DocumentFailures}) are counted in memory: after
 * {@code sync.entity.max.failed.attempts} of them, its pending events are deleted, so that it does not hold back
 * the events of the other entities of its type. Such an entity is indexed again at its next change. A value of 0
 * or less never deletes the events of a failing entity. A failure of Elasticsearch itself is not counted.
 */
@Component
@Slf4j
public class BulkResponsePostProcessorImpl implements BulkResponsePostProcessor {

    private final PipelineEventDao pipelineEventDao;
    private final int maxFailedAttempts;
    private final Map<FailedEntity, Integer> failedAttempts = new ConcurrentHashMap<>();

    public BulkResponsePostProcessorImpl(
            final PipelineEventDao pipelineEventDao,
            @Value("${sync.entity.max.failed.attempts:3}") final int maxFailedAttempts) {
        this.pipelineEventDao = pipelineEventDao;
        this.maxFailedAttempts = maxFailedAttempts;
    }

    @Override
    public boolean postProcessResponse(final List<BulkItemResponse> items,
                                       final List<PipelineEvent.ObjectType> objectTypes,
                                       final Long entityId,
                                       final LocalDateTime syncStart) {
        final List<BulkItemResponse> failedItems = items.stream()
                .filter(BulkItemResponse::isFailed)
                .collect(Collectors.toList());
        if (CollectionUtils.isNotEmpty(failedItems)) {
            final String message = failedItems.stream()
                    .map(item -> String.format("item %s: %s", item.getId(), item.getFailureMessage()))
                    .collect(Collectors.joining("; "));
            if (failedItems.stream().allMatch(DocumentFailures::isCausedByDocument)) {
                postProcessFailure(objectTypes, entityId, syncStart, message);
            } else {
                log.error("Failed to index {} {}: {}. Its events are kept for the next cycles.", objectTypes,
                        entityId, message);
            }
            return false;
        }
        failedAttempts.remove(new FailedEntity(objectTypes, entityId));
        deleteEvents(objectTypes, entityId, syncStart);
        return true;
    }

    @Override
    public void postProcessFailure(final List<PipelineEvent.ObjectType> objectTypes,
                                   final Long entityId,
                                   final LocalDateTime syncStart,
                                   final String message) {
        final FailedEntity entity = new FailedEntity(objectTypes, entityId);
        final int attempts = failedAttempts.merge(entity, 1, Integer::sum);
        if (maxFailedAttempts <= 0 || attempts < maxFailedAttempts) {
            log.error("Failed to index {} {} (failed attempt {}): {}", objectTypes, entityId, attempts, message);
            return;
        }
        log.error("Failed to index {} {} (failed attempt {}): {}. Deleting its pending events: "
                + "it is not indexed until its next change.", objectTypes, entityId, attempts, message);
        failedAttempts.remove(entity);
        deleteEvents(objectTypes, entityId, syncStart);
    }

    private void deleteEvents(final List<PipelineEvent.ObjectType> objectTypes,
                              final Long entityId,
                              final LocalDateTime syncStart) {
        objectTypes.forEach(type -> pipelineEventDao.deleteEventByObjectId(entityId, type, syncStart));
    }

    @lombok.Value
    private static class FailedEntity {
        List<PipelineEvent.ObjectType> objectTypes;
        Long entityId;

        FailedEntity(final List<PipelineEvent.ObjectType> objectTypes, final Long entityId) {
            this.objectTypes = List.copyOf(objectTypes);
            this.entityId = entityId;
        }
    }
}
