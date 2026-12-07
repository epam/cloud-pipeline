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

import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.service.BulkResponsePostProcessor;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.ResponseIdConverter;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.common.bytes.BytesReference;
import org.springframework.util.ObjectUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Sends documents to Elasticsearch in bulk requests, and passes the response of each entity to
 * {@link BulkResponsePostProcessor}.
 * <p>
 * A request holds at most a tenth of the bulk size of documents (10 to 200), and at most {@code maxRequestSize}
 * bytes of document sources: a document larger than that goes in a request of its own. If a request of several
 * documents fails while Elasticsearch is available, its documents are sent one by one, so that the failure is
 * attributed to the entity whose document causes it; a failure of Elasticsearch itself is not split. An entity is
 * passed to the post processor once per call, and only a failure that its document causes (see
 * {@link DocumentFailures}) counts as a failed attempt. If Elasticsearch is not available, the sending stops, and
 * nothing is post processed: all the events are kept.
 */
@Slf4j
public class BulkRequestSender {

    private static final long DEFAULT_MAX_REQUEST_SIZE = 10L * 1024 * 1024;
    public static final int DEFAULT_BULK_SIZE = 1000;
    private static final int MAX_PARTITION_SIZE = 200;
    private static final int MIN_PARTITION_SIZE = 10;
    private final ElasticsearchServiceClient elasticsearchClient;
    private final BulkResponsePostProcessor responsePostProcessor;
    private final ResponseIdConverter idConverter;
    private final int currentBulkSize;
    private final long maxRequestSize;

    public BulkRequestSender(final ElasticsearchServiceClient elasticsearchClient,
                             final BulkResponsePostProcessor responsePostProcessor) {
        this(elasticsearchClient, responsePostProcessor, new ResponseIdConverter() {}, DEFAULT_BULK_SIZE,
                DEFAULT_MAX_REQUEST_SIZE);
    }

    public BulkRequestSender(final ElasticsearchServiceClient elasticsearchClient,
                             final BulkResponsePostProcessor responsePostProcessor,
                             final ResponseIdConverter idConverter,
                             final int currentBulkSize,
                             final long maxRequestSize) {
        this.elasticsearchClient = elasticsearchClient;
        this.responsePostProcessor = responsePostProcessor;
        this.idConverter = idConverter;
        this.currentBulkSize = currentBulkSize;
        this.maxRequestSize = maxRequestSize;
    }

    public int indexDocuments(final String indexName,
                              final PipelineEvent.ObjectType objectType,
                              final List<DocWriteRequest> documentRequests,
                              final LocalDateTime syncStart) {
        return indexDocuments(indexName, objectType, documentRequests, syncStart, currentBulkSize);
    }

    public int indexDocuments(final String indexName,
                              final PipelineEvent.ObjectType objectType,
                              final List<DocWriteRequest> documentRequests,
                              final LocalDateTime syncStart,
                              final int bulkSize) {
        return indexDocuments(indexName, Collections.singletonList(objectType), documentRequests, syncStart,
                bulkSize);
    }

    public int indexDocuments(final String indexName,
                              final List<PipelineEvent.ObjectType> objectTypes,
                              final List<DocWriteRequest> documentRequests,
                              final LocalDateTime syncStart) {
        return indexDocuments(indexName, objectTypes, documentRequests, syncStart, currentBulkSize);
    }

    /**
     * @return the number of documents that are not indexed
     * @throws ElasticsearchUnavailableException if a request fails and Elasticsearch does not answer either
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public int indexDocuments(final String indexName,
                              final List<PipelineEvent.ObjectType> objectTypes,
                              final List<DocWriteRequest> documentRequests,
                              final LocalDateTime syncStart,
                              final int bulkSize) {
        final int partitionSize = Integer.min(MAX_PARTITION_SIZE,
                                              Integer.max(MIN_PARTITION_SIZE, bulkSize / 10));
        final Map<Long, EntityResult> results = new LinkedHashMap<>();
        int failed = 0;
        for (final List<DocWriteRequest> chunk : partition(documentRequests, partitionSize)) {
            try {
                failed += send(indexName, chunk, objectTypes, results);
            } catch (ElasticsearchUnavailableException e) {
                throw e;
            } catch (Exception e) {
                log.error("Partial error during {} index sync: {}.", indexName, e.getMessage());
                addFailures(chunk, results, e.getMessage(), false);
                failed += chunk.size();
            }
        }
        results.forEach((id, result) -> postProcess(id, result, objectTypes, syncStart));
        return failed;
    }

    /**
     * Counts a failed attempt for an entity that cannot be loaded, so that no document could be built for it: see
     * {@link BulkResponsePostProcessor#postProcessLoadFailure}.
     */
    public void reportLoadFailure(final List<PipelineEvent.ObjectType> objectTypes,
                                  final Long entityId,
                                  final LocalDateTime syncStart,
                                  final String message,
                                  final boolean blocksType) {
        responsePostProcessor.postProcessLoadFailure(objectTypes, entityId, syncStart, message, blocksType);
    }

    List<List<DocWriteRequest>> partition(final List<DocWriteRequest> documentRequests, final int partitionSize) {
        final List<List<DocWriteRequest>> chunks = new ArrayList<>();
        List<DocWriteRequest> chunk = new ArrayList<>();
        long chunkSize = 0;
        for (final DocWriteRequest request : ListUtils.emptyIfNull(documentRequests)) {
            if (Objects.isNull(request)) {
                continue;
            }
            final long requestSize = getSourceSize(request);
            if (!chunk.isEmpty() && (chunk.size() >= partitionSize
                    || maxRequestSize > 0 && chunkSize + requestSize > maxRequestSize)) {
                chunks.add(chunk);
                chunk = new ArrayList<>();
                chunkSize = 0;
            }
            chunk.add(request);
            chunkSize += requestSize;
        }
        if (!chunk.isEmpty()) {
            chunks.add(chunk);
        }
        return chunks;
    }

    private long getSourceSize(final DocWriteRequest request) {
        if (request instanceof IndexRequest) {
            final BytesReference source = ((IndexRequest) request).source();
            return source == null ? 0 : source.length();
        }
        return 0;
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private int send(final String indexName,
                     final List<DocWriteRequest> docs,
                     final List<PipelineEvent.ObjectType> objectTypes,
                     final Map<Long, EntityResult> results) {
        log.debug("Inserting {} documents for {}", docs.size(), objectTypes);
        final BulkResponse response;
        try {
            response = elasticsearchClient.sendRequests(indexName, docs);
        } catch (Exception e) {
            return handleRequestFailure(indexName, docs, objectTypes, results, e);
        }

        if (ObjectUtils.isEmpty(response)) {
            log.error("Elasticsearch documents for {} were not created.", objectTypes);
            addFailures(docs, results, "no response", false);
            return docs.size();
        }
        Arrays.stream(response.getItems()).forEach(item -> getResult(results, idConverter.getId(item))
                .getItems().add(item));
        return (int) Arrays.stream(response.getItems())
                .filter(BulkItemResponse::isFailed)
                .count();
    }

    private int handleRequestFailure(final String indexName,
                                     final List<DocWriteRequest> docs,
                                     final List<PipelineEvent.ObjectType> objectTypes,
                                     final Map<Long, EntityResult> results,
                                     final Exception error) {
        log.error("Failed to send {} documents of {} to {}: {}", docs.size(), objectTypes, indexName,
                error.getMessage());
        checkAvailability(indexName, error);
        final boolean causedByDocument = DocumentFailures.isCausedByDocument(error);
        if (causedByDocument && docs.size() > 1) {
            log.debug("Sending the {} documents of {} to {} one by one", docs.size(), objectTypes, indexName);
            return docs.stream()
                    .mapToInt(doc -> send(indexName, Collections.singletonList(doc), objectTypes, results))
                    .sum();
        }
        addFailures(docs, results, error.getMessage(), causedByDocument);
        return docs.size();
    }

    private void addFailures(final List<DocWriteRequest> docs,
                             final Map<Long, EntityResult> results,
                             final String error,
                             final boolean causedByDocument) {
        for (final DocWriteRequest doc : docs) {
            final String message = String.format("document %s of %s (%d bytes): %s", doc.id(), doc.index(),
                    getSourceSize(doc), error);
            final Long entityId;
            try {
                entityId = idConverter.getId(doc.index(), doc.id());
            } catch (IllegalArgumentException e) {
                log.error("Failed to index {}, and cannot resolve its entity: {}", message, e.getMessage());
                continue;
            }
            final EntityResult result = getResult(results, entityId);
            if (causedByDocument) {
                result.getDocumentFailures().add(message);
            } else {
                result.getOtherFailures().add(message);
            }
        }
    }

    /**
     * Passes the result of an entity to the post processor once per call of indexDocuments, whatever the number
     * of its documents, chunks and requests. A failure of Elasticsearch keeps the events of the entity without
     * counting a failed attempt.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void postProcess(final Long entityId,
                             final EntityResult result,
                             final List<PipelineEvent.ObjectType> objectTypes,
                             final LocalDateTime syncStart) {
        try {
            doPostProcess(entityId, result, objectTypes, syncStart);
        } catch (Exception e) {
            log.error("Failed to post process {} {}: {}", objectTypes, entityId, e.getMessage());
        }
    }

    private void doPostProcess(final Long entityId,
                               final EntityResult result,
                               final List<PipelineEvent.ObjectType> objectTypes,
                               final LocalDateTime syncStart) {
        if (!result.getOtherFailures().isEmpty()) {
            log.error("Failed to index {} {}: {}. Its events are kept for the next cycles.", objectTypes, entityId,
                    String.join("; ", result.getOtherFailures()));
            return;
        }
        if (!result.getDocumentFailures().isEmpty()) {
            responsePostProcessor.postProcessFailure(objectTypes, entityId, syncStart,
                    String.join("; ", result.getDocumentFailures()));
            return;
        }
        responsePostProcessor.postProcessResponse(result.getItems(), objectTypes, entityId, syncStart);
    }

    private static EntityResult getResult(final Map<Long, EntityResult> results, final Long entityId) {
        return results.computeIfAbsent(entityId, id -> new EntityResult());
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void checkAvailability(final String indexName, final Exception requestError) {
        try {
            elasticsearchClient.isIndexExists(indexName);
        } catch (Exception e) {
            final ElasticsearchUnavailableException unavailable = new ElasticsearchUnavailableException(
                    String.format("Elasticsearch is not available: %s", e.getMessage()), requestError);
            unavailable.addSuppressed(e);
            throw unavailable;
        }
    }

    @Getter
    private static final class EntityResult {
        private final List<BulkItemResponse> items = new ArrayList<>();
        private final List<String> documentFailures = new ArrayList<>();
        private final List<String> otherFailures = new ArrayList<>();
    }

    /**
     * Thrown when a request fails and Elasticsearch does not answer, so the failure is not attributed to the
     * entities of the request.
     */
    public static class ElasticsearchUnavailableException extends RuntimeException {

        public ElasticsearchUnavailableException(final String message, final Throwable cause) {
            super(message, cause);
        }
    }
}
