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

import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkItemResponseV6;
import com.epam.pipeline.elasticsearchagent.dao.PipelineEventDao;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.rest.RestStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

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
    private static final List<PipelineEvent.ObjectType> RUN =
            Collections.singletonList(PipelineEvent.ObjectType.RUN);
    private static final LocalDateTime SYNC_START = LocalDateTime.now();

    private final PipelineEventDao eventDao = mock(PipelineEventDao.class);
    private final BulkResponsePostProcessorImpl postProcessor =
            new BulkResponsePostProcessorImpl(eventDao, MAX_FAILED_ATTEMPTS);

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
        final BulkResponsePostProcessorImpl retryingPostProcessor = new BulkResponsePostProcessorImpl(eventDao, 0);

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
}
