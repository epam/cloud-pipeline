/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.service.BulkResponsePostProcessor;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.utils.SyncTypes;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
 * <p>
 * An entity that cannot be loaded from the API is counted in the same way, but its events are deleted only once it
 * has also failed for at least {@code sync.entity.load.failed.minutes}: the API answers with an error for every
 * entity while its own database, GitLab or a docker registry is down, and such an outage shall lose nothing. The
 * exception is an entity whose own events fill the whole chunk of its type: as long as they stay, no other entity
 * of the type is indexed, so it does not wait for the period.
 * <p>
 * An entity that is indexed is no longer failing under any of its object types: e.g. a pipeline document, indexed
 * for the pipeline and its code, also ends the failures counted for its code alone.
 */
@Component
@Slf4j
public class BulkResponsePostProcessorImpl implements BulkResponsePostProcessor {

    private final PipelineEventDao pipelineEventDao;
    private final int maxFailedAttempts;
    private final Duration loadFailedPeriod;
    private final Clock clock;
    private final Map<FailedEntity, Failures> failures = new ConcurrentHashMap<>();
    private IndexStatusRecorder indexStatusRecorder = IndexStatusRecorder.NOOP;

    @Autowired
    public BulkResponsePostProcessorImpl(
            final PipelineEventDao pipelineEventDao,
            @Value("${sync.entity.max.failed.attempts:3}") final int maxFailedAttempts,
            @Value("${sync.entity.load.failed.minutes:60}") final long loadFailedMinutes) {
        this(pipelineEventDao, maxFailedAttempts, loadFailedMinutes, Clock.systemUTC());
    }

    BulkResponsePostProcessorImpl(final PipelineEventDao pipelineEventDao,
                                  final int maxFailedAttempts,
                                  final long loadFailedMinutes,
                                  final Clock clock) {
        this.pipelineEventDao = pipelineEventDao;
        this.maxFailedAttempts = maxFailedAttempts;
        this.loadFailedPeriod = Duration.ofMinutes(Math.max(0, loadFailedMinutes));
        this.clock = clock;
    }

    @Autowired(required = false)
    public void setIndexStatusRecorder(final IndexStatusRecorder indexStatusRecorder) {
        this.indexStatusRecorder = indexStatusRecorder;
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
        failures.keySet().stream()
                .filter(failed -> failed.getEntityId().equals(entityId)
                        && objectTypes.containsAll(failed.getObjectTypes()))
                .collect(Collectors.toList())
                .forEach(failed -> {
                    failures.remove(failed);
                    indexStatusRecorder.entityRecovered(statusType(failed.getObjectTypes()), entityId);
                });
        deleteEvents(objectTypes, entityId, syncStart);
        return true;
    }

    @Override
    public void postProcessFailure(final List<PipelineEvent.ObjectType> objectTypes,
                                   final Long entityId,
                                   final LocalDateTime syncStart,
                                   final String message) {
        countFailure(objectTypes, entityId, syncStart, message, Duration.ZERO);
    }

    @Override
    public void postProcessLoadFailure(final List<PipelineEvent.ObjectType> objectTypes,
                                       final Long entityId,
                                       final LocalDateTime syncStart,
                                       final String message,
                                       final boolean blocksType) {
        countFailure(objectTypes, entityId, syncStart, message, blocksType ? Duration.ZERO : loadFailedPeriod);
    }

    private void countFailure(final List<PipelineEvent.ObjectType> objectTypes,
                              final Long entityId,
                              final LocalDateTime syncStart,
                              final String message,
                              final Duration minFailedPeriod) {
        final FailedEntity entity = new FailedEntity(objectTypes, entityId);
        final Instant now = clock.instant();
        final Failures counted = failures.merge(entity, new Failures(1, now), Failures::next);
        final Duration failingFor = Duration.between(counted.getFirst(), now);
        final long failedMinutes = failingFor.toMinutes();
        if (maxFailedAttempts <= 0 || counted.getAttempts() < maxFailedAttempts
                || failingFor.compareTo(minFailedPeriod) < 0) {
            log.error("Failed to index {} {} (failed attempt {}, failing for {} min): {}", objectTypes, entityId,
                    counted.getAttempts(), failedMinutes, message);
            recordFailure(objectTypes, entityId, counted, false, message);
            return;
        }
        log.error("Failed to index {} {} (failed attempt {}, failing for {} min): {}. Deleting its pending events: "
                + "it is not indexed until its next change.", objectTypes, entityId, counted.getAttempts(),
                failedMinutes, message);
        failures.remove(entity);
        deleteEvents(objectTypes, entityId, syncStart);
        recordFailure(objectTypes, entityId, counted, true, message);
    }

    private void recordFailure(final List<PipelineEvent.ObjectType> objectTypes, final Long entityId,
                               final Failures counted, final boolean dropped, final String message) {
        indexStatusRecorder.entityFailed(statusType(objectTypes), entityId, counted.getAttempts(),
                LocalDateTime.ofInstant(counted.getFirst(), ZoneOffset.UTC), dropped, message);
    }

    private static String statusType(final List<PipelineEvent.ObjectType> objectTypes) {
        return objectTypes.stream()
                .map(SyncTypes::of)
                .distinct()
                .collect(Collectors.joining(","));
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

    /**
     * The failed attempts in a row of an entity, and when the first of them happened.
     */
    @lombok.Value
    private static final class Failures {
        int attempts;
        Instant first;

        Failures next(final Failures ignored) {
            return new Failures(attempts + 1, first);
        }
    }
}
