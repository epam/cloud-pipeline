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

import com.epam.pipeline.elasticsearchagent.utils.SyncTypes;
import com.epam.pipeline.elasticsearchagent.dao.PipelineEventDao;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchSynchronizer;
import com.epam.pipeline.elasticsearchagent.service.EventToRequestConverter;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.utils.EventProcessorUtils;
import com.epam.pipeline.elasticsearchagent.utils.IndexStatusUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

@RequiredArgsConstructor
@Slf4j
public class EntitySynchronizer implements ElasticsearchSynchronizer {

    private final PipelineEventDao pipelineEventDao;
    private final PipelineEvent.ObjectType objectType;
    private final String indexMappingFile;
    private final EventToRequestConverter converter;
    private final ElasticIndexService indexService;
    private final BulkRequestSender bulkRequestSender;
    private final int chunkSize;
    private final int sendRequestChunkSize;
    private IndexStatusRecorder indexStatusRecorder = IndexStatusRecorder.NOOP;

    public EntitySynchronizer(final PipelineEventDao pipelineEventDao, final PipelineEvent.ObjectType objectType,
                              final String indexMappingFile, final EventToRequestConverter converter,
                              final ElasticIndexService indexService, final BulkRequestSender bulkRequestSender,
                              final int chunkSize) {
        this(pipelineEventDao, objectType, indexMappingFile, converter, indexService, bulkRequestSender,
                chunkSize, chunkSize);
    }

    @Override
    public String getSyncType() {
        return SyncTypes.of(objectType);
    }

    @Autowired(required = false)
    public void setIndexStatusRecorder(final IndexStatusRecorder indexStatusRecorder) {
        this.indexStatusRecorder = indexStatusRecorder;
    }

    @Override
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void synchronize(final LocalDateTime lastSyncTime, final LocalDateTime syncStart) {
        final LocalDateTime started = IndexStatusUtils.now();
        long eventsLoaded = 0;
        try {
            log.debug("Starting to synchronize {} entities", objectType);
            final List<PipelineEvent> pipelineEvents = pipelineEventDao
                .loadPipelineEventsByObjectType(objectType, syncStart, chunkSize);
            eventsLoaded = pipelineEvents.size();
            log.debug("Loaded {} events for {}", pipelineEvents.size(), objectType);
            final List<PipelineEvent> mergeEvents = EventProcessorUtils.mergeEvents(pipelineEvents);
            if (mergeEvents.isEmpty()) {
                log.debug("{} entities for synchronization were not found.", objectType);
                recordPass(started, IndexSyncStatus.SUCCESS, eventsLoaded, 0, 0, null);
                return;
            }

            log.debug("Merged {} events for {}", mergeEvents.size(), objectType);

            final String indexName = converter.buildIndexName();
            indexService.createIndexIfNotExist(indexName, indexMappingFile);

            final List<DocWriteRequest> documentRequests = converter.convertEventsToRequest(mergeEvents, indexName,
                (id, error) -> bulkRequestSender.reportLoadFailure(Collections.singletonList(objectType), id, syncStart,
                        error, fillsChunk(pipelineEvents, id)));
            if (CollectionUtils.isEmpty(documentRequests)) {
                log.debug("No index requests created for {}", objectType);
                recordPass(started, IndexSyncStatus.SUCCESS, eventsLoaded, 0, 0, null);
                return;
            }
            log.debug("Creating {} requests for {} entity.", documentRequests.size(), objectType);
            final int failed = bulkRequestSender.indexDocuments(indexName, objectType, documentRequests, syncStart,
                    sendRequestChunkSize);
            if (failed > 0) {
                log.warn("Finished {} synchronization with errors: {} of {} documents are not indexed.",
                        objectType, failed, documentRequests.size());
                recordPass(started, IndexSyncStatus.FAILED, eventsLoaded, documentRequests.size() - failed, failed,
                        String.format("%d of %d documents are not indexed", failed, documentRequests.size()));
                return;
            }
            log.debug("Successfully finished {} synchronization.", objectType);
            recordPass(started, IndexSyncStatus.SUCCESS, eventsLoaded, documentRequests.size(), 0, null);
        } catch (Exception e) {
            log.error("An error during {} synchronization: {}", objectType, e.getMessage());
            log.error(e.getMessage(), e);
            recordPass(started, IndexSyncStatus.FAILED, eventsLoaded, 0, 0, IndexStatusUtils.errorMessage(e));
        }
    }

    private void recordPass(final LocalDateTime started, final IndexSyncStatus status, final long eventsLoaded,
                            final long documents, final long failed, final String error) {
        indexStatusRecorder.typeFinished(SyncTypeStatus.builder()
                .syncType(getSyncType())
                .status(status)
                .started(started)
                .eventsLoaded(eventsLoaded)
                .documents(documents)
                .failed(failed)
                .error(error)
                .build());
    }

    /**
     * Whether the events of an entity fill the whole chunk: then no other entity of the type is loaded while they
     * stay.
     */
    private boolean fillsChunk(final List<PipelineEvent> events, final Long entityId) {
        return chunkSize > 0 && events.size() >= chunkSize
                && events.stream().allMatch(event -> entityId.equals(event.getObjectId()));
    }
}
