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

import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import org.mockito.ArgumentCaptor;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.IndexInfo;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import com.epam.pipeline.entity.datastorage.DataStorageWithShareMount;
import com.epam.pipeline.entity.datastorage.NFSDataStorage;
import com.epam.pipeline.entity.datastorage.S3bucketDataStorage;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.exception.PipelineResponseApiException;
import com.epam.pipeline.vo.EntityPermissionVO;
import com.epam.pipeline.vo.EntityVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Collections;

import static com.epam.pipeline.elasticsearchagent.TestConstants.TEST_NAME;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.argThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class NFSSynchronizerTest {

    private static final String EXCLUDE_KEY = "key";
    private static final String EXCLUDE_VALUE = "value";
    private static final Long INCLUDED_STORAGE_ID = 1L;
    private static final Long EXCLUDED_STORAGE_ID = 2L;
    private static final Long S3_STORAGE_ID = 3L;
    private static final Long DELETED_STORAGE_ID = 4L;
    private static final Long EXISTING_STORAGE_ID = 5L;
    private static final long LARGE = 100L;

    private final DataStorageWithShareMount includedStorage = new DataStorageWithShareMount(
            new NFSDataStorage(INCLUDED_STORAGE_ID, "included", "nfs-host:/included"), null);
    private final DataStorageWithShareMount excludedStorage = new DataStorageWithShareMount(
            new NFSDataStorage(EXCLUDED_STORAGE_ID, "excluded", "nfs-host:/excluded"), null);
    private final DataStorageWithShareMount s3Storage = new DataStorageWithShareMount(
            new S3bucketDataStorage(S3_STORAGE_ID, "s3", "s3-bucket"), null);
    private final NFSDataStorage deletedStorage =
            new NFSDataStorage(DELETED_STORAGE_ID, "deleted", "nfs-host:/deleted");
    private final NFSDataStorage existingStorage =
            new NFSDataStorage(EXISTING_STORAGE_ID, "existing", "nfs-host:/existing");

    @Mock
    private CloudPipelineAPIClient cloudPipelineAPIClient;
    @Mock
    private ElasticsearchServiceClient elasticsearchServiceClient;
    @Mock
    private ElasticIndexService elasticIndexService;
    @Mock
    private NFSStorageMounter nfsMounter;

    private NFSSynchronizer nfsSynchronizer;

    @BeforeEach
    public void setUp() {
        nfsSynchronizer = spy(new NFSSynchronizer(TEST_NAME, TEST_NAME, TEST_NAME, TEST_NAME, 1,
                cloudPipelineAPIClient, elasticsearchServiceClient, elasticIndexService, nfsMounter,
                EXCLUDE_KEY, EXCLUDE_VALUE));
    }

    @Test
    public void shouldNotIndexStoragesExcludedByMetadata() {
        mockStoragesWithoutIndexing();
        when(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE, EXCLUDE_KEY, EXCLUDE_VALUE))
                .thenReturn(Collections.singletonList(new EntityVO(EXCLUDED_STORAGE_ID, AclClass.DATA_STORAGE)));

        nfsSynchronizer.synchronize(null, null);

        verify(nfsSynchronizer, times(1)).createIndexAndDocuments(includedStorage);
        verify(nfsSynchronizer, never()).createIndexAndDocuments(excludedStorage);
        verify(nfsSynchronizer, never()).createIndexAndDocuments(s3Storage);
    }

    @Test
    public void shouldIndexAllNfsStoragesIfNoneExcludedByMetadata() {
        mockStoragesWithoutIndexing();
        when(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE, EXCLUDE_KEY, EXCLUDE_VALUE))
                .thenReturn(null);

        nfsSynchronizer.synchronize(null, null);

        verify(nfsSynchronizer, times(1)).createIndexAndDocuments(includedStorage);
        verify(nfsSynchronizer, times(1)).createIndexAndDocuments(excludedStorage);
        verify(nfsSynchronizer, never()).createIndexAndDocuments(s3Storage);
    }

    @Test
    public void shouldIndexRemainingStoragesWhenStorageIsDeletedDuringSync() {
        when(cloudPipelineAPIClient.loadAllDataStoragesWithMounts())
                .thenReturn(Arrays.asList(new DataStorageWithShareMount(deletedStorage, null),
                        new DataStorageWithShareMount(existingStorage, null)));
        doThrow(new PipelineResponseApiException("entity with id '4' and class 'DATA_STORAGE' was not found"))
                .when(cloudPipelineAPIClient).loadPermissionsForEntity(DELETED_STORAGE_ID, AclClass.DATA_STORAGE);
        doReturn(new EntityPermissionVO())
                .when(cloudPipelineAPIClient).loadPermissionsForEntity(EXISTING_STORAGE_ID, AclClass.DATA_STORAGE);

        nfsSynchronizer.synchronize(null, null);

        verify(nfsMounter, never()).tryToMountStorage(eq(deletedStorage), any());
        verify(nfsMounter).tryToMountStorage(eq(existingStorage), any());
    }

    @Test
    public void shouldRecordExcludedStoragesAndFailedPass() {
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        nfsSynchronizer.setIndexStatusRecorder(recorder);
        when(cloudPipelineAPIClient.loadAllDataStoragesWithMounts())
                .thenReturn(Arrays.asList(includedStorage, excludedStorage, s3Storage));
        doReturn(OptionalLong.empty()).when(nfsSynchronizer).createIndexAndDocuments(includedStorage);
        when(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE, EXCLUDE_KEY, EXCLUDE_VALUE))
                .thenReturn(Collections.singletonList(new EntityVO(EXCLUDED_STORAGE_ID, AclClass.DATA_STORAGE)));

        nfsSynchronizer.synchronize(null, null);

        verify(recorder).storageExcluded(Collections.singletonList(EXCLUDED_STORAGE_ID), "NFS_FILE");
        final ArgumentCaptor<SyncTypeStatus> status = ArgumentCaptor.forClass(SyncTypeStatus.class);
        verify(recorder).typeFinished(status.capture());
        assertEquals(IndexSyncStatus.FAILED, status.getValue().getStatus());
        assertEquals(1L, status.getValue().getFailed());
        assertEquals("1 of 1 storages failed", status.getValue().getError());
    }

    @Test
    public void shouldRecordFailureOfStorageDeletedDuringSync() {
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        nfsSynchronizer.setIndexStatusRecorder(recorder);
        doThrow(new PipelineResponseApiException("entity with id '4' and class 'DATA_STORAGE' was not found"))
                .when(cloudPipelineAPIClient).loadPermissionsForEntity(DELETED_STORAGE_ID, AclClass.DATA_STORAGE);

        assertEquals(OptionalLong.empty(),
                nfsSynchronizer.createIndexAndDocuments(new DataStorageWithShareMount(deletedStorage, null)));

        verify(recorder).storageStarted(DELETED_STORAGE_ID, "NFS_FILE");
        verify(recorder).storageFailed(eq(DELETED_STORAGE_ID), eq("NFS_FILE"), any(),
                argThat(error -> error.contains("was not found")));
    }

    @Test
    public void shouldIndexOnlyTheStoragesOfItsRangeAndCleanUpOnlyTheirIndexes() {
        mockStoragesWithoutIndexing();
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(INCLUDED_STORAGE_ID, LARGE);
        documents.put(EXCLUDED_STORAGE_ID, 1L);
        when(recorder.lastDocuments()).thenReturn(Optional.of(documents));
        nfsSynchronizer.setIndexStatusRecorder(recorder);
        nfsSynchronizer.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));
        nfsSynchronizer.setIndexCleanup(true);
        // the existing storage has no mount listed (a sensitive one), the deleted one no longer exists
        when(cloudPipelineAPIClient.loadAllDataStorages()).thenReturn(Arrays.asList(
                includedStorage.getStorage(), excludedStorage.getStorage(), existingStorage));
        final String alias = TEST_NAME + TEST_NAME;
        when(elasticsearchServiceClient.listIndices(anyString())).thenReturn(Arrays.asList(
                build(alias, INCLUDED_STORAGE_ID), build(alias, EXCLUDED_STORAGE_ID),
                build(alias, EXISTING_STORAGE_ID), build(alias, DELETED_STORAGE_ID)));

        nfsSynchronizer.synchronize(null, null);

        verify(nfsSynchronizer).createIndexAndDocuments(excludedStorage);
        verify(nfsSynchronizer, never()).createIndexAndDocuments(includedStorage);
        // the build of the large storage belongs to the service of its range
        verify(elasticsearchServiceClient, never()).deleteIndex(buildName(alias, INCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, EXCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, EXISTING_STORAGE_ID));
        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, DELETED_STORAGE_ID));
    }

    @Test
    public void shouldNotCleanUpTheIndexesOfOthersWithoutTheUnsizedStorages() {
        mockStoragesWithoutIndexing();
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        when(recorder.lastDocuments()).thenReturn(Optional.of(Collections.singletonMap(INCLUDED_STORAGE_ID, LARGE)));
        nfsSynchronizer.setIndexStatusRecorder(recorder);
        nfsSynchronizer.setStorageFilter(StorageFilter.of(LARGE, null, null, null, null));
        nfsSynchronizer.setIndexCleanup(true);
        when(cloudPipelineAPIClient.loadAllDataStorages()).thenReturn(Arrays.asList(
                includedStorage.getStorage(), excludedStorage.getStorage(), existingStorage));
        final String alias = TEST_NAME + TEST_NAME;
        when(elasticsearchServiceClient.listIndices(anyString())).thenReturn(Arrays.asList(
                build(alias, INCLUDED_STORAGE_ID), build(alias, EXCLUDED_STORAGE_ID),
                build(alias, EXISTING_STORAGE_ID), build(alias, DELETED_STORAGE_ID)));

        nfsSynchronizer.synchronize(null, null);

        verify(nfsSynchronizer).createIndexAndDocuments(includedStorage);
        verify(nfsSynchronizer, never()).createIndexAndDocuments(excludedStorage);
        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, INCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient, never()).deleteIndex(buildName(alias, EXCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient, never()).deleteIndex(buildName(alias, EXISTING_STORAGE_ID));
        verify(elasticsearchServiceClient, never()).deleteIndex(buildName(alias, DELETED_STORAGE_ID));
    }

    @Test
    public void shouldNotCleanUpTheBuildOfAStorageThatMovedToAnotherServiceDuringThePass() {
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(INCLUDED_STORAGE_ID, 1L);
        documents.put(EXCLUDED_STORAGE_ID, 1L);
        when(recorder.lastDocuments()).thenReturn(Optional.of(documents));
        nfsSynchronizer.setIndexStatusRecorder(recorder);
        nfsSynchronizer.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));
        nfsSynchronizer.setIndexCleanup(true);
        when(cloudPipelineAPIClient.loadAllDataStoragesWithMounts())
                .thenReturn(Arrays.asList(includedStorage, excludedStorage));
        // the indexing of a storage records it as large: the service of large storages takes it from now on
        doReturn(OptionalLong.of(0)).when(nfsSynchronizer).createIndexAndDocuments(excludedStorage);
        doAnswer(invocation -> {
            documents.put(INCLUDED_STORAGE_ID, LARGE);
            return OptionalLong.of(0);
        }).when(nfsSynchronizer).createIndexAndDocuments(includedStorage);
        when(cloudPipelineAPIClient.loadAllDataStorages()).thenReturn(Arrays.asList(
                includedStorage.getStorage(), excludedStorage.getStorage()));
        final String alias = TEST_NAME + TEST_NAME;
        when(elasticsearchServiceClient.listIndices(anyString())).thenReturn(Arrays.asList(
                build(alias, INCLUDED_STORAGE_ID), build(alias, EXCLUDED_STORAGE_ID)));

        nfsSynchronizer.synchronize(null, null);

        verify(elasticsearchServiceClient, never()).deleteIndex(buildName(alias, INCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, EXCLUDED_STORAGE_ID));
    }

    @Test
    public void shouldDeleteTheIndexesOfTheExcludedStoragesItTakesAndOfTheSensitiveOnesWithTheUnsized() {
        mockStoragesWithoutIndexing();
        nfsSynchronizer.setIndexCleanup(true);
        when(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE, EXCLUDE_KEY, EXCLUDE_VALUE))
                .thenReturn(Arrays.asList(new EntityVO(EXCLUDED_STORAGE_ID, AclClass.DATA_STORAGE),
                        new EntityVO(EXISTING_STORAGE_ID, AclClass.DATA_STORAGE)));
        // the existing storage has no mount listed: a sensitive one
        when(cloudPipelineAPIClient.loadAllDataStorages()).thenReturn(Arrays.asList(
                includedStorage.getStorage(), excludedStorage.getStorage(), existingStorage));
        final String alias = TEST_NAME + TEST_NAME;
        when(elasticsearchServiceClient.listIndices(anyString())).thenReturn(Arrays.asList(
                live(alias, INCLUDED_STORAGE_ID), live(alias, EXCLUDED_STORAGE_ID), live(alias, EXISTING_STORAGE_ID)));

        nfsSynchronizer.synchronize(null, null);

        verify(nfsSynchronizer, never()).createIndexAndDocuments(excludedStorage);
        verify(elasticsearchServiceClient, never()).deleteIndex(buildName(alias, INCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, EXCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, EXISTING_STORAGE_ID));
    }

    @Test
    public void shouldLeaveTheIndexesOfTheSensitiveExcludedStoragesToTheServiceOfTheUnsized() {
        mockStoragesWithoutIndexing();
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(INCLUDED_STORAGE_ID, LARGE);
        documents.put(EXCLUDED_STORAGE_ID, LARGE);
        documents.put(EXISTING_STORAGE_ID, LARGE);
        when(recorder.lastDocuments()).thenReturn(Optional.of(documents));
        nfsSynchronizer.setIndexStatusRecorder(recorder);
        nfsSynchronizer.setStorageFilter(StorageFilter.of(LARGE, null, null, null, null));
        nfsSynchronizer.setIndexCleanup(true);
        when(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE, EXCLUDE_KEY, EXCLUDE_VALUE))
                .thenReturn(Arrays.asList(new EntityVO(EXCLUDED_STORAGE_ID, AclClass.DATA_STORAGE),
                        new EntityVO(EXISTING_STORAGE_ID, AclClass.DATA_STORAGE)));
        when(cloudPipelineAPIClient.loadAllDataStorages()).thenReturn(Arrays.asList(
                includedStorage.getStorage(), excludedStorage.getStorage(), existingStorage));
        final String alias = TEST_NAME + TEST_NAME;
        when(elasticsearchServiceClient.listIndices(anyString())).thenReturn(Arrays.asList(
                live(alias, EXCLUDED_STORAGE_ID), live(alias, EXISTING_STORAGE_ID)));

        nfsSynchronizer.synchronize(null, null);

        verify(elasticsearchServiceClient).deleteIndex(buildName(alias, EXCLUDED_STORAGE_ID));
        verify(elasticsearchServiceClient, never()).deleteIndex(buildName(alias, EXISTING_STORAGE_ID));
    }

    @Test
    public void shouldSkipAStorageThatMovedToAnotherServiceBeforeItsTurn() {
        final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(INCLUDED_STORAGE_ID, 1L);
        documents.put(EXCLUDED_STORAGE_ID, 1L);
        when(recorder.lastDocuments()).thenReturn(Optional.of(documents));
        nfsSynchronizer.setIndexStatusRecorder(recorder);
        nfsSynchronizer.setStorageFilter(StorageFilter.of(0, String.valueOf(LARGE), null, null, null));
        when(cloudPipelineAPIClient.loadAllDataStoragesWithMounts())
                .thenReturn(Arrays.asList(includedStorage, excludedStorage));
        // whichever storage is indexed first moves the other one out of the range: one of the stubs is not used
        lenient().doAnswer(invocation -> {
            documents.put(EXCLUDED_STORAGE_ID, LARGE);
            return OptionalLong.of(0);
        }).when(nfsSynchronizer).createIndexAndDocuments(includedStorage);
        lenient().doAnswer(invocation -> {
            documents.put(INCLUDED_STORAGE_ID, LARGE);
            return OptionalLong.of(0);
        }).when(nfsSynchronizer).createIndexAndDocuments(excludedStorage);

        nfsSynchronizer.synchronize(null, null);

        verify(nfsSynchronizer, times(1)).createIndexAndDocuments(any());
    }

    private static IndexInfo build(final String alias, final Long storageId) {
        // created long before the min age of the cleanup, with no alias: a build left behind
        return new IndexInfo(buildName(alias, storageId), Collections.emptyList(), 1L);
    }

    private static IndexInfo live(final String alias, final Long storageId) {
        // created a moment ago, behind the alias: the index a storage is searched in
        return new IndexInfo(buildName(alias, storageId), Collections.singletonList(alias + "-" + storageId),
                System.currentTimeMillis());
    }

    private static String buildName(final String alias, final Long storageId) {
        return "abcde-" + alias + "-" + storageId;
    }

    private void mockStoragesWithoutIndexing() {
        doReturn(OptionalLong.of(0)).when(nfsSynchronizer).createIndexAndDocuments(any());
        when(cloudPipelineAPIClient.loadAllDataStoragesWithMounts())
                .thenReturn(Arrays.asList(includedStorage, excludedStorage, s3Storage));
    }

}
