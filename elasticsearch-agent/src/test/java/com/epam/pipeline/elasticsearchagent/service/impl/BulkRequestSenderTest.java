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

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.ElasticsearchException;
import com.epam.pipeline.elasticsearch.client.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkResponseV6;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.elasticsearchagent.service.BulkResponsePostProcessor;
import com.epam.pipeline.elasticsearchagent.service.ResponseIdConverter;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.configuration.ConfigurationIdConverter;
import org.apache.commons.lang3.StringUtils;
import org.elasticsearch.ElasticsearchStatusException;
import org.elasticsearch.action.DocWriteRequest.OpType;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.elasticsearch.rest.RestStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class BulkRequestSenderTest {

    private static final String INDEX = "cp-pipeline-run";
    private static final String TYPE = "_doc";
    private static final int BULK_SIZE = 1000;
    private static final long MAX_REQUEST_SIZE = 100;
    private static final int SMALL_DOCUMENT = 10;
    // two fit in a request, three do not
    private static final int MEDIUM_DOCUMENT = 40;
    private static final int LARGE_DOCUMENT = 500;
    private static final int SMALL_BULK_SIZE = 100;
    // a tenth of the bulk size, plus one
    private static final int DOCUMENTS_OVER_PARTITION = SMALL_BULK_SIZE / 10 + 1;
    private static final List<PipelineEvent.ObjectType> OBJECT_TYPES =
            Collections.singletonList(PipelineEvent.ObjectType.RUN);
    private static final LocalDateTime SYNC_START = LocalDateTime.now();

    private final ElasticsearchServiceClient client = mock(ElasticsearchServiceClient.class);
    private final BulkResponsePostProcessor postProcessor = mock(BulkResponsePostProcessor.class);
    private final BulkRequestSender sender = new BulkRequestSender(client, postProcessor,
            new ResponseIdConverter() {}, BULK_SIZE, MAX_REQUEST_SIZE);

    @Test
    void shouldLimitRequestsByMaxRequestSize() {
        when(client.sendRequests(anyString(), anyList())).thenAnswer(invocation -> success(invocation.getArgument(1)));

        final int failed = sender.indexDocuments(INDEX, OBJECT_TYPES,
                Arrays.asList(document(1, MEDIUM_DOCUMENT), document(2, MEDIUM_DOCUMENT),
                        document(3, MEDIUM_DOCUMENT), null), SYNC_START, BULK_SIZE);

        assertEquals(0, failed);
        assertEquals(Arrays.asList(Arrays.asList("1", "2"), Collections.singletonList("3")), sentDocumentIds(2));
    }

    @Test
    void shouldSendDocumentLargerThanMaxRequestSizeAlone() {
        when(client.sendRequests(anyString(), anyList())).thenAnswer(invocation -> success(invocation.getArgument(1)));

        sender.indexDocuments(INDEX, OBJECT_TYPES,
                Arrays.asList(document(1, SMALL_DOCUMENT), document(2, LARGE_DOCUMENT), document(3, SMALL_DOCUMENT)),
                SYNC_START, BULK_SIZE);

        assertEquals(Arrays.asList(Collections.singletonList("1"), Collections.singletonList("2"),
                Collections.singletonList("3")), sentDocumentIds(3));
    }

    @Test
    void shouldLimitRequestsByNumberOfDocuments() {
        final BulkRequestSender unlimitedSizeSender = new BulkRequestSender(client, postProcessor,
                new ResponseIdConverter() {}, SMALL_BULK_SIZE, 0);
        when(client.sendRequests(anyString(), anyList())).thenAnswer(invocation -> success(invocation.getArgument(1)));
        final List<DocWriteRequest> documents = IntStream.rangeClosed(1, DOCUMENTS_OVER_PARTITION)
                .mapToObj(id -> (DocWriteRequest) document(id, LARGE_DOCUMENT))
                .collect(Collectors.toList());

        unlimitedSizeSender.indexDocuments(INDEX, OBJECT_TYPES, documents, SYNC_START, SMALL_BULK_SIZE);

        final List<List<String>> requests = sentDocumentIds(2);
        assertEquals(10, requests.get(0).size());
        assertEquals(1, requests.get(1).size());
    }

    @Test
    void shouldSendDocumentsOneByOneIfRequestFails() {
        when(client.sendRequests(anyString(), anyList())).thenAnswer(invocation -> {
            final List<DocWriteRequest> docs = invocation.getArgument(1);
            if (docs.stream().anyMatch(doc -> "2".equals(doc.id()))) {
                throw brokenPipe();
            }
            return success(docs);
        });
        when(client.isIndexExists(INDEX)).thenReturn(true);

        final int failed = sender.indexDocuments(INDEX, OBJECT_TYPES,
                Arrays.asList(document(1, SMALL_DOCUMENT), document(2, SMALL_DOCUMENT), document(3, SMALL_DOCUMENT)),
                SYNC_START, BULK_SIZE);

        assertEquals(1, failed);
        verify(postProcessor).postProcessFailure(eq(OBJECT_TYPES), eq(2L), eq(SYNC_START),
                argThat(message -> message.contains("Broken pipe")));
        verify(postProcessor).postProcessResponse(anyList(), eq(OBJECT_TYPES), eq(1L), eq(SYNC_START));
        verify(postProcessor).postProcessResponse(anyList(), eq(OBJECT_TYPES), eq(3L), eq(SYNC_START));
    }

    @Test
    void shouldStopAndCountNoFailureIfElasticsearchIsNotAvailable() {
        when(client.sendRequests(anyString(), anyList())).thenThrow(new ElasticsearchException("Connection refused"));
        when(client.isIndexExists(INDEX)).thenThrow(new ElasticsearchException("Connection refused"));

        assertThrows(BulkRequestSender.ElasticsearchUnavailableException.class, () ->
                sender.indexDocuments(INDEX, OBJECT_TYPES,
                        Arrays.asList(document(1, MEDIUM_DOCUMENT), document(2, MEDIUM_DOCUMENT)),
                        SYNC_START, BULK_SIZE));

        verify(client, times(1)).sendRequests(anyString(), anyList());
        verify(postProcessor, never()).postProcessFailure(any(), anyLong(), any(), anyString());
        verify(postProcessor, never()).postProcessResponse(any(), any(), anyLong(), any());
    }

    @Test
    void shouldCountFailedItems() {
        final IndexRequest succeeded = document(1, SMALL_DOCUMENT);
        final IndexRequest failedDocument = document(2, SMALL_DOCUMENT);
        doReturn(new BulkResponseV6(new BulkResponse(new BulkItemResponse[]{successItem(succeeded),
            new BulkItemResponse(1, OpType.INDEX,
                    new BulkItemResponse.Failure(INDEX, TYPE, "2", new IllegalArgumentException("mapping")))}, 1)))
                .when(client).sendRequests(anyString(), anyList());

        final int failed = sender.indexDocuments(INDEX, OBJECT_TYPES, Arrays.asList(succeeded, failedDocument),
                SYNC_START, BULK_SIZE);

        assertEquals(1, failed);
        verify(postProcessor).postProcessResponse(anyList(), eq(OBJECT_TYPES), eq(1L), eq(SYNC_START));
        verify(postProcessor).postProcessResponse(anyList(), eq(OBJECT_TYPES), eq(2L), eq(SYNC_START));
        verify(postProcessor, never()).postProcessFailure(any(), anyLong(), any(), anyString());
    }

    @Test
    void shouldCountNoFailedAttemptIfElasticsearchRejectsRequest() {
        when(client.sendRequests(anyString(), anyList())).thenThrow(
                new ElasticsearchStatusException("rejected", RestStatus.TOO_MANY_REQUESTS));
        when(client.isIndexExists(INDEX)).thenReturn(true);

        final int failed = sender.indexDocuments(INDEX, OBJECT_TYPES,
                Arrays.asList(document(1, SMALL_DOCUMENT), document(2, SMALL_DOCUMENT)), SYNC_START, BULK_SIZE);

        assertEquals(2, failed);
        verify(client, times(1)).sendRequests(anyString(), anyList());
        verify(postProcessor, never()).postProcessFailure(any(), anyLong(), any(), anyString());
        verify(postProcessor, never()).postProcessResponse(any(), any(), anyLong(), any());
    }

    @Test
    void shouldCountOneFailedAttemptPerEntityOfSeveralChunks() {
        final BulkRequestSender configurationSender = new BulkRequestSender(client, postProcessor,
                new ConfigurationIdConverter(), BULK_SIZE, MAX_REQUEST_SIZE);
        when(client.sendRequests(anyString(), anyList())).thenAnswer(invocation -> {
            final List<DocWriteRequest> docs = invocation.getArgument(1);
            if (docs.stream().anyMatch(doc -> "5-c".equals(doc.id()))) {
                throw brokenPipe();
            }
            return success(docs);
        });
        when(client.isIndexExists(INDEX)).thenReturn(true);

        final int failed = configurationSender.indexDocuments(INDEX, OBJECT_TYPES,
                Arrays.asList(document("5-a", MEDIUM_DOCUMENT), document("5-b", MEDIUM_DOCUMENT),
                        document("5-c", MEDIUM_DOCUMENT)), SYNC_START, BULK_SIZE);

        assertEquals(1, failed);
        assertEquals(Arrays.asList(Arrays.asList("5-a", "5-b"), Collections.singletonList("5-c")),
                sentDocumentIds(2));
        verify(postProcessor, times(1)).postProcessFailure(eq(OBJECT_TYPES), eq(5L), eq(SYNC_START), anyString());
        verify(postProcessor, never()).postProcessResponse(any(), any(), anyLong(), any());
    }

    @Test
    void shouldCountOneFailedAttemptPerEntityOfSeveralDocuments() {
        final BulkRequestSender configurationSender = new BulkRequestSender(client, postProcessor,
                new ConfigurationIdConverter(), BULK_SIZE, MAX_REQUEST_SIZE);
        when(client.sendRequests(anyString(), anyList())).thenAnswer(invocation -> {
            final List<DocWriteRequest> docs = invocation.getArgument(1);
            if (docs.stream().anyMatch(doc -> !"5-ok".equals(doc.id()))) {
                throw brokenPipe();
            }
            return success(docs);
        });
        when(client.isIndexExists(INDEX)).thenReturn(true);

        final int failed = configurationSender.indexDocuments(INDEX, OBJECT_TYPES,
                Arrays.asList(document("5-ok"), document("5-a"), document("5-b"), document("6-a")),
                SYNC_START, BULK_SIZE);

        assertEquals(3, failed);
        verify(postProcessor, times(1)).postProcessFailure(eq(OBJECT_TYPES), eq(5L), eq(SYNC_START), anyString());
        verify(postProcessor, times(1)).postProcessFailure(eq(OBJECT_TYPES), eq(6L), eq(SYNC_START), anyString());
        verify(postProcessor, never()).postProcessResponse(any(), any(), anyLong(), any());
    }

    @Test
    void shouldPassAllItemsOfEntityToPostProcessorAtOnce() {
        final BulkRequestSender configurationSender = new BulkRequestSender(client, postProcessor,
                new ConfigurationIdConverter(), BULK_SIZE, MAX_REQUEST_SIZE);
        when(client.sendRequests(anyString(), anyList())).thenAnswer(invocation -> success(invocation.getArgument(1)));

        configurationSender.indexDocuments(INDEX, OBJECT_TYPES,
                Arrays.asList(document("5-a"), document("5-b"), document("6-a")), SYNC_START, BULK_SIZE);

        verify(postProcessor).postProcessResponse(argThat(items -> items.size() == 2), eq(OBJECT_TYPES), eq(5L),
                eq(SYNC_START));
        verify(postProcessor).postProcessResponse(argThat(items -> items.size() == 1), eq(OBJECT_TYPES), eq(6L),
                eq(SYNC_START));
    }

    @Test
    void shouldPassFailureOfEntityWithoutDocumentToPostProcessor() {
        sender.reportLoadFailure(OBJECT_TYPES, 7L, SYNC_START, "ToolLoader cannot load the entity 7", true);

        verify(postProcessor).postProcessLoadFailure(OBJECT_TYPES, 7L, SYNC_START,
                "ToolLoader cannot load the entity 7", true);
        verify(client, never()).sendRequests(anyString(), anyList());
    }

    private List<List<String>> sentDocumentIds(final int requests) {
        final ArgumentCaptor<List<DocWriteRequest>> captor = ArgumentCaptor.forClass(List.class);
        verify(client, times(requests)).sendRequests(eq(INDEX), captor.capture());
        return captor.getAllValues().stream()
                .map(docs -> docs.stream().map(DocWriteRequest::id).collect(Collectors.toList()))
                .collect(Collectors.toList());
    }

    private static IndexRequest document(final long id, final int sourceSize) {
        return document(String.valueOf(id), sourceSize);
    }

    private static IndexRequest document(final String id) {
        return new IndexRequest(INDEX, TYPE, id, ElasticStackVersion.V6).source(Collections.emptyMap());
    }

    private static IndexRequest document(final String id, final int sourceSize) {
        // {"f":""} takes 8 bytes
        return new IndexRequest(INDEX, TYPE, id, ElasticStackVersion.V6)
                .source(Collections.singletonMap("f", StringUtils.repeat('a', sourceSize - 8)));
    }

    private static ElasticsearchException brokenPipe() {
        // as the V6 and V7 clients wrap an I/O error of a request
        return new ElasticsearchException("Failed to insert Elasticsearch documents: Broken pipe",
                new IOException("Broken pipe"));
    }

    private static BulkResponseV6 success(final List<DocWriteRequest> docs) {
        return new BulkResponseV6(new BulkResponse(docs.stream()
                .map(BulkRequestSenderTest::successItem)
                .toArray(BulkItemResponse[]::new), 1));
    }

    private static BulkItemResponse successItem(final DocWriteRequest doc) {
        final ShardId shardId = new ShardId(new Index(INDEX, "uuid"), 1);
        return new BulkItemResponse(1, OpType.INDEX, new IndexResponse(shardId, TYPE, doc.id(), 1, 1, 1, true));
    }
}
