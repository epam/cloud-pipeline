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

import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.dao.PipelineEventDao;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkItemResponseV6;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.rest.RestStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class BulkResponsePostProcessorImplTest {

    private static final String INDEX = "cp-pipeline-run";
    private static final String TYPE = "_doc";
    private static final long ID = 1L;
    private static final int MAX_FAILED_ATTEMPTS = 3;
    private static final long LOAD_FAILED_MINUTES = 60;
    private static final List<PipelineEvent.ObjectType> RUN =
            Collections.singletonList(PipelineEvent.ObjectType.RUN);
    private static final LocalDateTime SYNC_START = LocalDateTime.now();

    private final PipelineEventDao eventDao = mock(PipelineEventDao.class);
    private final MutableClock clock = new MutableClock();
    private final BulkResponsePostProcessorImpl postProcessor =
            new BulkResponsePostProcessorImpl(eventDao, MAX_FAILED_ATTEMPTS, LOAD_FAILED_MINUTES, clock);

    @Test
    void shouldDeleteEventsOfIndexedEntity() {
        assertTrue(postProcessor.postProcessResponse(Collections.singletonList(successItem()), RUN, ID,
                SYNC_START));

        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldDeleteEventsOfEachObjectType() {
        postProcessor.postProcessResponse(Collections.singletonList(successItem()),
                Arrays.asList(PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE), ID,
                SYNC_START);

        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.PIPELINE, SYNC_START);
        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.PIPELINE_CODE, SYNC_START);
    }

    @Test
    void shouldKeepEventsOfFailedEntityUntilMaxFailedAttempts() {
        for (int attempt = 1; attempt < MAX_FAILED_ATTEMPTS; attempt++) {
            assertFalse(postProcessor.postProcessResponse(Arrays.asList(successItem(), failedItem()), RUN, ID,
                    SYNC_START));
        }
        verify(eventDao, never()).deleteEventByObjectId(anyLong(), any(), any());

        postProcessor.postProcessFailure(RUN, ID, SYNC_START, "Broken pipe");

        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldCountFailedAttemptsAgainAfterEventsAreDeleted() {
        failTimes(MAX_FAILED_ATTEMPTS);
        failTimes(MAX_FAILED_ATTEMPTS - 1);

        verify(eventDao, times(1)).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldResetFailedAttemptsWhenEntityIsIndexed() {
        failTimes(MAX_FAILED_ATTEMPTS - 1);
        postProcessor.postProcessResponse(Collections.singletonList(successItem()), RUN, ID, SYNC_START);
        failTimes(MAX_FAILED_ATTEMPTS - 1);

        verify(eventDao, times(1)).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldCountFailedAttemptsPerEntityAndObjectTypes() {
        failTimes(MAX_FAILED_ATTEMPTS - 1);
        postProcessor.postProcessFailure(RUN, ID + 1, SYNC_START, "Broken pipe");
        postProcessor.postProcessFailure(Collections.singletonList(PipelineEvent.ObjectType.TOOL), ID, SYNC_START,
                "Broken pipe");

        verify(eventDao, never()).deleteEventByObjectId(anyLong(), any(), any());
    }

    @Test
    void shouldNeverDeleteEventsOfFailedEntityIfMaxFailedAttemptsIsNotPositive() {
        final BulkResponsePostProcessorImpl retryingPostProcessor = new BulkResponsePostProcessorImpl(eventDao, 0,
                LOAD_FAILED_MINUTES, clock);

        for (int attempt = 0; attempt < MAX_FAILED_ATTEMPTS * 2; attempt++) {
            retryingPostProcessor.postProcessFailure(RUN, ID, SYNC_START, "Broken pipe");
        }

        verify(eventDao, never()).deleteEventByObjectId(anyLong(), any(), any());
    }

    @Test
    void shouldNotCountItemsThatElasticsearchFailsItself() {
        for (int attempt = 0; attempt < MAX_FAILED_ATTEMPTS * 2; attempt++) {
            assertFalse(postProcessor.postProcessResponse(Collections.singletonList(
                    failedItem(new ElasticsearchStatusException("rejected", RestStatus.TOO_MANY_REQUESTS))),
                    RUN, ID, SYNC_START));
            postProcessor.postProcessResponse(Collections.singletonList(
                    failedItem(new ElasticsearchStatusException("blocked", RestStatus.FORBIDDEN))),
                    RUN, ID, SYNC_START);
        }

        verify(eventDao, never()).deleteEventByObjectId(anyLong(), any(), any());
    }

    @Test
    void shouldKeepEventsOfEntityThatCannotBeLoadedUntilItFailedForThePeriod() {
        // a failure every 5 minutes, i.e. in a row, until just before the period
        for (long minutes = 0; minutes < LOAD_FAILED_MINUTES; minutes += 5) {
            postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", false);
            clock.forward(Duration.ofMinutes(5));
        }
        verify(eventDao, never()).deleteEventByObjectId(anyLong(), any(), any());

        postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", false);

        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldKeepEventsOfEntityThatCannotBeLoadedUntilMaxFailedAttempts() {
        postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", false);
        clock.forward(Duration.ofMinutes(LOAD_FAILED_MINUTES));
        postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", false);
        verify(eventDao, never()).deleteEventByObjectId(anyLong(), any(), any());

        postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", false);

        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldStartPeriodAgainWhenEntityIsIndexed() {
        postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", false);
        clock.forward(Duration.ofMinutes(LOAD_FAILED_MINUTES * 2));
        postProcessor.postProcessResponse(Collections.singletonList(successItem()), RUN, ID, SYNC_START);
        for (int attempt = 0; attempt < MAX_FAILED_ATTEMPTS; attempt++) {
            postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", false);
        }

        verify(eventDao, times(1)).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldNotWaitForThePeriodForDocumentFailures() {
        failTimes(MAX_FAILED_ATTEMPTS);

        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldNotWaitForThePeriodForEntityThatBlocksItsType() {
        for (int attempt = 0; attempt < MAX_FAILED_ATTEMPTS; attempt++) {
            postProcessor.postProcessLoadFailure(RUN, ID, SYNC_START, "Access is denied", true);
        }

        verify(eventDao).deleteEventByObjectId(ID, PipelineEvent.ObjectType.RUN, SYNC_START);
    }

    @Test
    void shouldEndFailuresOfCodeAloneWhenPipelineIsIndexed() {
        final List<PipelineEvent.ObjectType> code = Collections.singletonList(PipelineEvent.ObjectType.PIPELINE_CODE);
        final List<PipelineEvent.ObjectType> pipeline =
                Arrays.asList(PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE);
        for (int attempt = 1; attempt < MAX_FAILED_ATTEMPTS; attempt++) {
            postProcessor.postProcessFailure(code, ID, SYNC_START, "Broken pipe");
        }
        postProcessor.postProcessResponse(Collections.singletonList(successItem()), pipeline, ID, SYNC_START);

        postProcessor.postProcessFailure(code, ID, SYNC_START, "Broken pipe");

        verify(eventDao, times(1)).deleteEventByObjectId(ID, PipelineEvent.ObjectType.PIPELINE_CODE, SYNC_START);
    }

    @Test
    void shouldRecordFailedDroppedAndRecoveredEntities() {
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        postProcessor.setIndexStatusRecorder(recorder);

        failTimes(MAX_FAILED_ATTEMPTS - 1);
        verify(recorder).entityFailed(eq("PIPELINE_RUN"), eq(ID), eq(1), any(), eq(false), eq("Broken pipe"));
        verify(recorder).entityFailed(eq("PIPELINE_RUN"), eq(ID), eq(2), any(), eq(false), eq("Broken pipe"));

        postProcessor.postProcessResponse(Collections.singletonList(successItem()), RUN, ID, SYNC_START);
        verify(recorder).entityRecovered("PIPELINE_RUN", ID);

        failTimes(MAX_FAILED_ATTEMPTS);
        verify(recorder).entityFailed(eq("PIPELINE_RUN"), eq(ID), eq(MAX_FAILED_ATTEMPTS), any(), eq(true),
                eq("Broken pipe"));
    }

    @Test
    void shouldNotRecordRecoveryOfEntityThatNeverFailed() {
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        postProcessor.setIndexStatusRecorder(recorder);

        postProcessor.postProcessResponse(Collections.singletonList(successItem()), RUN, ID, SYNC_START);

        verify(recorder, never()).entityRecovered(any(), any());
    }

    private void failTimes(final int times) {
        for (int attempt = 0; attempt < times; attempt++) {
            postProcessor.postProcessFailure(RUN, ID, SYNC_START, "Broken pipe");
        }
    }

    private static BulkItemResponse successItem() {
        final ShardId shardId = new ShardId(new Index(INDEX, "uuid"), 1);
        return new BulkItemResponseV6(new org.elasticsearch.action.bulk.BulkItemResponse(1,
                DocWriteRequest.OpType.INDEX, new IndexResponse(shardId, TYPE, String.valueOf(ID), 1, 1, 1, true)));
    }

    private static BulkItemResponse failedItem() {
        // a mapping error: 400
        return failedItem(new IllegalArgumentException("mapping"));
    }

    private static BulkItemResponse failedItem(final Exception cause) {
        return new BulkItemResponseV6(new org.elasticsearch.action.bulk.BulkItemResponse(2,
                DocWriteRequest.OpType.INDEX,
                new org.elasticsearch.action.bulk.BulkItemResponse.Failure(INDEX, TYPE, String.valueOf(ID), cause)));
    }

    private static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-12-07T20:00:00Z");

        void forward(final Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
