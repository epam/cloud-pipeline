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

import com.epam.pipeline.elasticsearchagent.model.status.IndexInfo;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.service.ObjectStorageFileManager;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.DataStorageFile;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.datastorage.S3bucketDataStorage;
import com.epam.pipeline.entity.datastorage.StoragePolicy;
import com.epam.pipeline.entity.datastorage.TemporaryCredentials;
import com.epam.pipeline.entity.search.SearchDocumentType;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.exception.PipelineResponseApiException;
import com.epam.pipeline.vo.EntityPermissionVO;
import com.epam.pipeline.vo.EntityVO;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.Map;
import java.util.HashMap;
import java.util.OptionalLong;
import java.util.stream.Stream;

import static com.epam.pipeline.elasticsearchagent.TestConstants.TEST_NAME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class ObjectStorageIndexStatusTest {

    private static final String S3_FILE = SearchDocumentType.S3_FILE.name();
    private static final String EXCLUDE_KEY = "key";
    private static final String EXCLUDE_VALUE = "value";
    private static final long DOCUMENTS = 5L;
    private static final long LARGE = 100L;
    private static final int BULK_SIZE = 1000;

    private final CloudPipelineAPIClient apiClient = mock(CloudPipelineAPIClient.class);
    private final ElasticsearchServiceClient elasticsearchClient = mock(ElasticsearchServiceClient.class);
    private final ElasticIndexService elasticIndexService = mock(ElasticIndexService.class);
    private final ObjectStorageFileManager fileManager = mock(ObjectStorageFileManager.class);
    private final IndexRequestContainer requestContainer = mock(IndexRequestContainer.class);
    private final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);

    private final AbstractDataStorage first = storage(1L);
    private final AbstractDataStorage requested = storage(2L);
    private final AbstractDataStorage excluded = storage(3L);

    private ObjectStorageIndexImpl index;

    @BeforeEach
    void setUp() {
        index = spy(new ObjectStorageIndexImpl(apiClient, elasticsearchClient, elasticIndexService, fileManager,
                TEST_NAME, TEST_NAME, BULK_SIZE, DataStorageType.S3, SearchDocumentType.S3_FILE, false,
                EXCLUDE_KEY, EXCLUDE_VALUE));
        index.setIndexStatusRecorder(recorder);
        doReturn(Arrays.asList(first, requested, excluded)).when(apiClient).loadAllDataStorages();
        doReturn(Collections.singletonList(new EntityVO(excluded.getId(), AclClass.DATA_STORAGE)))
                .when(apiClient).searchEntriesByMetadata(AclClass.DATA_STORAGE, EXCLUDE_KEY, EXCLUDE_VALUE);
        doReturn(Collections.singleton(requested.getId())).when(recorder).reindexRequested();
    }

    @Test
    void shouldRecordExcludedStoragesAndIndexRequestedFirst() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(any());

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        final InOrder order = inOrder(index);
        order.verify(index).index(requested);
        order.verify(index).index(first);
        verify(index, never()).index(excluded);
        verify(recorder).storageExcluded(Collections.singletonList(excluded.getId()), S3_FILE);
        final SyncTypeStatus status = typeStatus();
        assertEquals(IndexSyncStatus.SUCCESS, status.getStatus());
        assertEquals(DOCUMENTS * 2, status.getDocuments());
        assertEquals(0L, status.getFailed());
        assertNull(status.getError());
        verify(recorder).activity(S3_FILE, null);
    }

    @Test
    void shouldIndexOnlyTheStoragesOfItsRange() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(any());
        // the first storage is large: another service indexes it; the excluded one was never indexed
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(first.getId(), LARGE);
        documents.put(requested.getId(), DOCUMENTS);
        doReturn(Optional.of(documents)).when(recorder).lastDocuments();
        index.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(index).index(requested);
        verify(index, never()).index(first);
        verify(recorder).storageExcluded(Collections.singletonList(excluded.getId()), S3_FILE);
        assertEquals(DOCUMENTS, typeStatus().getDocuments());
    }

    @Test
    void shouldSkipAStorageThatMovedToAnotherServiceDuringThePass() {
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(first.getId(), DOCUMENTS);
        documents.put(requested.getId(), DOCUMENTS);
        doReturn(Optional.of(documents)).when(recorder).lastDocuments();
        index.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));
        // while the requested storage is indexed, another pass records the first one as large
        doAnswer(invocation -> {
            documents.put(first.getId(), LARGE);
            return OptionalLong.of(DOCUMENTS);
        }).when(index).index(requested);

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(index).index(requested);
        verify(index, never()).index(first);
        assertEquals(0L, typeStatus().getFailed());
    }

    @Test
    void shouldFailAStorageWhoseDocumentsCannotBeReadRightBeforeItIsIndexed() {
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(first.getId(), DOCUMENTS);
        documents.put(requested.getId(), DOCUMENTS);
        // the pass reads them, the check before the requested storage too, then the database is gone
        doReturn(Optional.of(documents), Optional.of(documents), Optional.empty()).when(recorder).lastDocuments();
        index.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(requested);

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(index).index(requested);
        verify(index, never()).index(first);
        final SyncTypeStatus status = typeStatus();
        assertEquals(IndexSyncStatus.FAILED, status.getStatus());
        assertEquals(1L, status.getFailed());
    }

    @Test
    void shouldSkipThePassWhenTheDocumentsOfTheStoragesCannotBeRead() {
        doReturn(Optional.empty()).when(recorder).lastDocuments();
        index.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(index, never()).index(any());
        verify(recorder, never()).typeFinished(any());
    }

    @Test
    void shouldIndexAgainStorageRequestedAfterItsTurnInThePass() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(any());
        // the first read orders the pass, the next ones come before each storage
        doReturn(Collections.emptySet(), Collections.emptySet(), Collections.emptySet(),
                Collections.singleton(first.getId()), Collections.emptySet()).when(recorder).reindexRequested();

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        final InOrder order = inOrder(index);
        order.verify(index).index(first);
        order.verify(index).index(requested);
        order.verify(index).index(first);
        assertEquals(DOCUMENTS * 3, typeStatus().getDocuments());
    }

    @Test
    void shouldRecordFailedPassWhenStorageFails() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(first);
        doReturn(OptionalLong.empty()).when(index).index(requested);

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        final SyncTypeStatus status = typeStatus();
        assertEquals(IndexSyncStatus.FAILED, status.getStatus());
        assertEquals(DOCUMENTS, status.getDocuments());
        assertEquals(1L, status.getFailed());
        assertEquals("1 of 2 storages failed", status.getError());
    }

    @Test
    void shouldRecordIndexedDocumentsOfStorage() {
        doReturn(requestContainer).when(index).getRequestContainer(anyString(), anyInt());
        doReturn(TemporaryCredentials.builder().region("").build())
                .when(apiClient).generateTemporaryCredentials(any());
        doReturn(new EntityPermissionVO()).when(apiClient).loadPermissionsForEntity(any(), any());
        doReturn(Stream.of(new DataStorageFile())).when(fileManager).files(any(), any(), any(), any());
        doReturn(DOCUMENTS).when(requestContainer).getIndexedCount();

        index.indexStorage(first);

        verify(recorder).storageStarted(first.getId(), S3_FILE);
        verify(recorder).storageSucceeded(eq(first.getId()), eq(S3_FILE), any(), eq(DOCUMENTS));
        final InOrder order = inOrder(elasticsearchClient);
        order.verify(elasticsearchClient).updateRefreshInterval(anyString(), eq("-1"));
        order.verify(elasticsearchClient).updateRefreshInterval(anyString(), isNull());
        order.verify(elasticsearchClient).refreshIndex(anyString());
        order.verify(elasticsearchClient).moveIndexAlias(anyString(), anyString(), any());
    }

    @Test
    void shouldRecordStorageFailureWithError() {
        doThrow(new PipelineResponseApiException("entity with id '1' was not found"))
                .when(apiClient).loadPermissionsForEntity(first.getId(), AclClass.DATA_STORAGE);

        assertEquals(OptionalLong.empty(), index.index(first));

        final ArgumentCaptor<String> error = ArgumentCaptor.forClass(String.class);
        verify(recorder).storageFailed(eq(first.getId()), eq(S3_FILE), any(), error.capture());
        assertTrue(error.getValue().contains("entity with id '1' was not found"), error.getValue());
        verify(recorder, never()).storageSucceeded(any(), any(), any(), anyLong());
    }

    @Test
    void shouldDeleteTheIndexOfAnExcludedStorageItTakesAtTheEndOfThePass() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(any());
        index.setIndexCleanup(true);
        // built a moment ago, behind the alias: the index the storage had before it was excluded
        doReturn(Arrays.asList(live(first), live(excluded))).when(elasticsearchClient).listIndices(anyString());

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(elasticsearchClient).deleteIndex(liveName(excluded));
        verify(elasticsearchClient, never()).deleteIndex(liveName(first));
    }

    @Test
    void shouldNotDeleteTheIndexOfAnExcludedStorageAnotherServiceTakes() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(any());
        index.setIndexCleanup(true);
        // the excluded storage was large when it was last indexed: the service of the large storages takes it
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(first.getId(), DOCUMENTS);
        documents.put(excluded.getId(), LARGE);
        doReturn(Optional.of(documents)).when(recorder).lastDocuments();
        index.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));
        doReturn(Arrays.asList(live(first), live(excluded))).when(elasticsearchClient).listIndices(anyString());

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(recorder, never()).storageExcluded(Collections.singletonList(excluded.getId()), S3_FILE);
        verify(elasticsearchClient, never()).deleteIndex(anyString());
    }

    @Test
    void shouldNotDeleteTheIndexOfAStorageWhoseExclusionIsLiftedDuringThePass() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(any());
        index.setIndexCleanup(true);
        doReturn(Collections.singletonList(new EntityVO(excluded.getId(), AclClass.DATA_STORAGE)),
                Collections.emptyList())
                .when(apiClient).searchEntriesByMetadata(AclClass.DATA_STORAGE, EXCLUDE_KEY, EXCLUDE_VALUE);
        doReturn(Collections.singletonList(live(excluded))).when(elasticsearchClient).listIndices(anyString());

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(elasticsearchClient, never()).deleteIndex(anyString());
    }

    @Test
    void shouldKeepTheIndexOfAnExcludedStorageWithoutTheCleanup() {
        doReturn(OptionalLong.of(DOCUMENTS)).when(index).index(any());
        doReturn(Collections.singletonList(live(excluded))).when(elasticsearchClient).listIndices(anyString());

        index.synchronize(LocalDateTime.now(), LocalDateTime.now());

        verify(elasticsearchClient, never()).listIndices(anyString());
        verify(elasticsearchClient, never()).deleteIndex(anyString());
    }

    private static IndexInfo live(final AbstractDataStorage storage) {
        return new IndexInfo(liveName(storage), Collections.singletonList(TEST_NAME + "-" + storage.getId()),
                System.currentTimeMillis());
    }

    private static String liveName(final AbstractDataStorage storage) {
        return "abcde-" + TEST_NAME + "-" + storage.getId();
    }

    private SyncTypeStatus typeStatus() {
        final ArgumentCaptor<SyncTypeStatus> status = ArgumentCaptor.forClass(SyncTypeStatus.class);
        verify(recorder).typeFinished(status.capture());
        assertEquals(S3_FILE, status.getValue().getSyncType());
        return status.getValue();
    }

    private static AbstractDataStorage storage(final Long id) {
        return new S3bucketDataStorage(id, "storage-" + id, "storage-" + id, new StoragePolicy(), null);
    }
}
