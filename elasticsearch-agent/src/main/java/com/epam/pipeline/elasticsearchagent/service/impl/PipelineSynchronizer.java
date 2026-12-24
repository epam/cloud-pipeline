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

import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.utils.IndexStatusUtils;
import com.epam.pipeline.elasticsearchagent.dao.PipelineEventDao;
import com.epam.pipeline.elasticsearchagent.exception.EntityLoadException;
import com.epam.pipeline.elasticsearchagent.exception.EntityNotFoundException;
import com.epam.pipeline.elasticsearchagent.model.EntityContainer;
import com.epam.pipeline.elasticsearchagent.model.EventType;
import com.epam.pipeline.elasticsearchagent.model.PipelineDoc;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.service.BulkResponsePostProcessor;
import com.epam.pipeline.elasticsearch.client.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearch.model.DeleteRequest;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchSynchronizer;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.pipeline.PipelineIdConverter;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.pipeline.PipelineLoader;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.pipeline.PipelineMapper;
import com.epam.pipeline.elasticsearchagent.utils.EventProcessorUtils;
import com.epam.pipeline.elasticsearchagent.utils.SyncTypes;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.Revision;
import com.epam.pipeline.exception.PipelineResponseException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.extern.jackson.Jacksonized;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.ListUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.epam.pipeline.elasticsearchagent.service.EventToRequestConverter.INDEX_TYPE;

@Data
@Slf4j
@Service
@ConditionalOnProperty(value = "sync.pipeline.disable", matchIfMissing = true, havingValue = "false")
public class PipelineSynchronizer implements ElasticsearchSynchronizer {

    private final PipelineEventDao pipelineEventDao;
    private final PipelineLoader loader;
    private final PipelineMapper mapper;
    private final CloudPipelineAPIClient cloudPipelineAPIClient;
    private final ElasticsearchServiceClient elasticsearchClient;
    private final ElasticIndexService indexService;
    private final String indexPrefix;
    private final String pipelineIndexMappingFile;
    private final String pipelineCodeIndexMappingFile;
    private final String pipelineIndexName;
    private final String pipelineCodeIndexName;
    private final List<String> pipelineFileIndexPaths;
    private final PipelineCodeHandler pipelineCodeHandler;
    private final BulkRequestSender requestSender;
    private IndexStatusRecorder indexStatusRecorder = IndexStatusRecorder.NOOP;

    public PipelineSynchronizer(
            final PipelineEventDao pipelineEventDao,
            final @Value("${sync.pipeline.index.mapping}") String pipelineIndexMappingFile,
            final @Value("${sync.pipeline-code.index.mapping}") String pipelineCodeIndexMappingFile,
            final @Value("${sync.index.common.prefix}") String indexPrefix,
            final @Value("${sync.pipeline.index.name}") String pipelineIndexName,
            final @Value("${sync.pipeline-code.index.name}") String pipelineCodeIndexName,
            final @Value("${sync.pipeline-code.index.paths}") String pipelineFileIndexPaths,
            final @Value("${sync.pipeline-code.bulk.insert.size}") Integer bulkInsertSize,
            final @Value("${sync.bulk.request.max.size:10485760}") long bulkRequestMaxSize,
            final CloudPipelineAPIClient cloudPipelineAPIClient,
            final ElasticsearchServiceClient elasticsearchServiceClient,
            final ElasticIndexService indexService,
            final PipelineLoader loader,
            final PipelineMapper mapper,
            final PipelineCodeHandler codeHandler,
            final BulkResponsePostProcessor bulkResponsePostProcessor) {
        this.pipelineEventDao = pipelineEventDao;
        this.loader = loader;
        this.mapper = mapper;
        this.pipelineIndexMappingFile = pipelineIndexMappingFile;
        this.pipelineCodeIndexMappingFile = pipelineCodeIndexMappingFile;
        this.cloudPipelineAPIClient = cloudPipelineAPIClient;
        this.elasticsearchClient = elasticsearchServiceClient;
        this.indexService = indexService;
        this.indexPrefix = indexPrefix;
        this.pipelineIndexName = pipelineIndexName;
        this.pipelineCodeIndexName = pipelineCodeIndexName;
        this.pipelineFileIndexPaths = EventProcessorUtils.splitOnPaths(pipelineFileIndexPaths);
        this.pipelineCodeHandler = codeHandler;
        PipelineIdConverter idConverter = new PipelineIdConverter(indexPrefix + pipelineIndexName,
                indexPrefix + pipelineCodeIndexName);
        this.requestSender = new BulkRequestSender(
                elasticsearchClient, bulkResponsePostProcessor, idConverter, bulkInsertSize, bulkRequestMaxSize);
    }

    @Override
    public String getSyncType() {
        return SyncTypes.of(PipelineEvent.ObjectType.PIPELINE);
    }

    @Autowired(required = false)
    public void setIndexStatusRecorder(final IndexStatusRecorder indexStatusRecorder) {
        this.indexStatusRecorder = indexStatusRecorder;
    }

    @Override
    public void synchronize(final LocalDateTime lastSyncTime, final LocalDateTime syncStart) {
        log.debug("Started pipeline with code synchronization");
        final LocalDateTime started = IndexStatusUtils.now();

        final List<PipelineEvent> pipelineEvents = EventProcessorUtils.mergeEvents(
                pipelineEventDao.loadPipelineEventsByObjectType(PipelineEvent.ObjectType.PIPELINE, syncStart));

        final List<PipelineEvent> pipelineCodeEvents = pipelineEventDao
                .loadPipelineEventsByObjectType(PipelineEvent.ObjectType.PIPELINE_CODE, syncStart);

        if (CollectionUtils.isEmpty(pipelineEvents) && CollectionUtils.isEmpty(pipelineCodeEvents)) {
            log.debug("{} and {} entities for synchronization were not found.",
                    PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE);
            recordPass(started, IndexSyncStatus.SUCCESS, 0, 0, null);
            return;
        }
        final long eventsLoaded = (long) ListUtils.emptyIfNull(pipelineEvents).size()
                + ListUtils.emptyIfNull(pipelineCodeEvents).size();

        final int failed;
        try {
            failed = Stream.of(pipelineEvents, pipelineCodeEvents)
                    .flatMap(Collection::stream)
                    .collect(Collectors.groupingBy(PipelineEvent::getObjectId))
                    .entrySet().stream()
                    .mapToInt(entry -> synchronizePipelineEvents(entry.getKey(), entry.getValue(), syncStart))
                    .sum();
        } catch (BulkRequestSender.ElasticsearchUnavailableException e) {
            log.error("Stopped {} and {} synchronization: {}", PipelineEvent.ObjectType.PIPELINE,
                    PipelineEvent.ObjectType.PIPELINE_CODE, e.getMessage());
            recordPass(started, IndexSyncStatus.FAILED, eventsLoaded, 0, IndexStatusUtils.errorMessage(e));
            return;
        }

        if (failed > 0) {
            log.warn("Finished {} and {} synchronization with {} errors.",
                    PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE, failed);
            recordPass(started, IndexSyncStatus.FAILED, eventsLoaded, failed,
                    String.format("%d documents are not indexed", failed));
            return;
        }
        log.debug("Successfully finished {} and {} synchronization.", PipelineEvent.ObjectType.PIPELINE,
                PipelineEvent.ObjectType.PIPELINE_CODE);
        recordPass(started, IndexSyncStatus.SUCCESS, eventsLoaded, 0, null);
    }

    private void recordPass(final LocalDateTime started, final IndexSyncStatus status, final long eventsLoaded,
                            final long failed, final String error) {
        indexStatusRecorder.typeFinished(SyncTypeStatus.builder()
                .syncType(getSyncType())
                .status(status)
                .started(started)
                .eventsLoaded(eventsLoaded)
                .failed(failed)
                .error(error)
                .build());
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private int synchronizePipelineEvents(final Long pipelineId,
                                          final List<PipelineEvent> events,
                                          final LocalDateTime syncStart) {
        int failed = 0;
        try {
            final String indexNameForPipeline = indexPrefix + pipelineIndexName;
            final String indexNameForPipelineCode = String.format(
                    "%s%s-%d", indexPrefix, pipelineCodeIndexName, pipelineId);

            final PipelineDocRequests pipelineRequests = buildDocRequests(pipelineId, events,
                    indexNameForPipeline, indexNameForPipelineCode);
            indexService.createIndexIfNotExist(indexNameForPipeline, pipelineIndexMappingFile);
            if (CollectionUtils.isNotEmpty(pipelineRequests.getPipelineRequests())) {
                failed += requestSender.indexDocuments(indexNameForPipeline,
                        Arrays.asList(PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE),
                        pipelineRequests.getPipelineRequests(), syncStart);
            }
            if (CollectionUtils.isNotEmpty(pipelineRequests.getCodeRequests())) {
                indexService.createIndexIfNotExist(indexNameForPipelineCode, pipelineCodeIndexMappingFile);
                failed += requestSender.indexDocuments(indexNameForPipelineCode,
                        PipelineEvent.ObjectType.PIPELINE_CODE, pipelineRequests.getCodeRequests(), syncStart);
            }
            return failed;
        } catch (BulkRequestSender.ElasticsearchUnavailableException e) {
            throw e;
        } catch (EntityLoadException | PipelineResponseException e) {
            // the pipeline, or its versions or code, cannot be loaded from the API
            log.error("An error during pipeline {} synchronization: {}", pipelineId, e.getMessage());
            // the pipeline events are loaded without a chunk limit, so a pipeline blocks no other
            requestSender.reportLoadFailure(getObjectTypes(events), pipelineId, syncStart, e.getMessage(), false);
            return failed + 1;
        } catch (Exception e) {
            log.error("An error during pipeline {} synchronization: {}", pipelineId, e.getMessage());
            log.error(e.getMessage(), e);
            return failed + 1;
        }
    }

    /**
     * The object types whose events a pipeline's documents clear: the pipeline document clears both kinds,
     * as it also reindexes the code.
     */
    private static List<PipelineEvent.ObjectType> getObjectTypes(final List<PipelineEvent> events) {
        final boolean pipelineEvents = ListUtils.emptyIfNull(events).stream()
                .anyMatch(event -> event.getObjectType() == PipelineEvent.ObjectType.PIPELINE);
        return pipelineEvents
                ? Arrays.asList(PipelineEvent.ObjectType.PIPELINE, PipelineEvent.ObjectType.PIPELINE_CODE)
                : Collections.singletonList(PipelineEvent.ObjectType.PIPELINE_CODE);
    }

    private PipelineDocRequests buildDocRequests(final Long pipelineId,
                                                 final List<PipelineEvent> events,
                                                 final String pipelineIndex,
                                                 final String codeIndex) {
        PipelineDocRequests.PipelineDocRequestsBuilder requestsBuilder = PipelineDocRequests.builder()
                .pipelineId(pipelineId);
        try {
            log.debug("Processing pipeline {} events {}", pipelineId, events);
            final List<PipelineEvent> pipelineEvents = ListUtils.emptyIfNull(events).stream()
                    .filter(event -> event.getObjectType() == PipelineEvent.ObjectType.PIPELINE)
                    .collect(Collectors.toList());
            // process PIPELINE_CODE only if PIPELINE events are not present,
            // since PIPELINE sync also includes PIPELINE_CODE indexing
            if (CollectionUtils.isEmpty(pipelineEvents)) {
                return requestsBuilder
                        .codeRequests(pipelineCodeHandler.processGitEvents(pipelineId, events))
                        .build();
            } else {
                // according to merge policy we merge all events to one event per entity
                if (pipelineEvents.size() != 1) {
                    log.debug("Ambiguous events: more than one event for pipeline {}", pipelineId);
                }
                return processPipelineEvent(pipelineEvents.get(0), pipelineIndex, codeIndex);
            }
        } catch (EntityNotFoundException e) {
            return cleanCodeIndexAndCreateDeleteRequest(pipelineId, pipelineIndex, codeIndex, requestsBuilder);
        }
    }

    private PipelineDocRequests processPipelineEvent(final PipelineEvent event,
                                                     final String pipelineIndex,
                                                     final String codeIndex) throws EntityNotFoundException {
        PipelineDocRequests.PipelineDocRequestsBuilder requestsBuilder =
                PipelineDocRequests.builder().pipelineId(event.getObjectId());
        if (event.getEventType() == EventType.DELETE) {
            return cleanCodeIndexAndCreateDeleteRequest(event.getObjectId(), pipelineIndex, codeIndex, requestsBuilder);
        }

        loader.loadEntity(event.getObjectId())
                .ifPresent(pipelineEntity -> {
                    createIndexDocuments(event, pipelineIndex, codeIndex, requestsBuilder, pipelineEntity);
                });
        return requestsBuilder.build();
    }

    private void createIndexDocuments(final PipelineEvent event,
                                      final String pipelineIndex,
                                      final String codeIndex,
                                      final PipelineDocRequests.PipelineDocRequestsBuilder requestsBuilder,
                                      final EntityContainer<PipelineDoc> pipelineEntity) {
        requestsBuilder.pipelineRequests(
                Collections.singletonList(new IndexRequest(pipelineIndex, INDEX_TYPE,
                        String.valueOf(event.getObjectId()), elasticsearchClient.getVersion())
                        .source(mapper.map(pipelineEntity)))
        );

        final Pipeline pipeline = pipelineEntity.getEntity().getPipeline();
        final List<Revision> revisions = cloudPipelineAPIClient.loadPipelineVersions(pipeline.getId());
        log.debug("Loaded revisions for pipeline: {}", ListUtils.emptyIfNull(revisions)
                .stream().map(Revision::getName)
                .collect(Collectors.joining(", ")));
        requestsBuilder.codeRequests(revisions.stream()
                .map(revision -> pipelineCodeHandler.createPipelineCodeDocuments(
                        pipeline, pipelineEntity.getPermissions(), revision.getName(),
                        codeIndex, pipelineFileIndexPaths))
                .flatMap(Collection::stream)
                .collect(Collectors.toList()));
        log.debug("Created index and documents for {} pipeline.", pipeline.getName());
    }

    private PipelineDocRequests cleanCodeIndexAndCreateDeleteRequest(
            final Long pipelineId,
            final String pipelineIndex,
            final String codeIndex,
            final PipelineDocRequests.PipelineDocRequestsBuilder requestsBuilder) {
        elasticsearchClient.deleteIndex(codeIndex);
        requestsBuilder.pipelineRequests(Collections.singletonList(
                new DeleteRequest(pipelineIndex, INDEX_TYPE, String.valueOf(pipelineId),
                        elasticsearchClient.getVersion())));
        return requestsBuilder.build();
    }

    @Data
    @Builder
    @Jacksonized
    @AllArgsConstructor
    private static final class PipelineDocRequests {

        private List<DocWriteRequest> pipelineRequests;
        private List<DocWriteRequest> codeRequests;
        private Long pipelineId;
    }

}
