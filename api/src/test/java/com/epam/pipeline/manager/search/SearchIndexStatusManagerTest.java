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

package com.epam.pipeline.manager.search;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.dao.search.SearchIndexStatusDao;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.search.index.SearchIndexDisplayStatus;
import com.epam.pipeline.entity.search.index.SearchIndexService;
import com.epam.pipeline.entity.search.index.SearchIndexStatusSummary;
import com.epam.pipeline.entity.search.index.SearchIndexStorageFilter;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.entity.search.index.SearchIndexSyncStatus;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.storage.StoragePermissionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class SearchIndexStatusManagerTest {

    private static final String SERVICE = "cp-search-srv";
    private static final Long ID = 1L;
    private static final String ERROR = "Access Denied";
    private static final int STALE_HOURS = 72;
    private static final int TIMEOUT_SEC = 300;

    private final SearchIndexStatusDao dao = mock(SearchIndexStatusDao.class);
    private final PreferenceManager preferenceManager = mock(PreferenceManager.class);
    private final StoragePermissionManager permissionManager = mock(StoragePermissionManager.class);
    private final AuthManager authManager = mock(AuthManager.class);
    private final MessageHelper messageHelper = mock(MessageHelper.class);
    private final SearchIndexStatusManager manager =
            new SearchIndexStatusManager(dao, preferenceManager, permissionManager, authManager, messageHelper);

    private LocalDateTime now;

    @BeforeEach
    public void setUp() {
        now = DateUtils.nowUTC();
        doReturn(STALE_HOURS).when(preferenceManager)
                .getPreference(SystemPreferences.SEARCH_INDEX_STATUS_STALE_THRESHOLD_HOURS);
        doReturn(TIMEOUT_SEC).when(preferenceManager)
                .getPreference(SystemPreferences.SEARCH_INDEX_STATUS_HEARTBEAT_TIMEOUT_SEC);
        doReturn(Collections.singletonList(SearchIndexService.builder()
                .serviceName(SERVICE)
                .podName("pod")
                .heartbeat(now)
                .synchronizers(Arrays.asList("S3_FILE", "PIPELINE_RUN"))
                .build())).when(dao).loadServices();
        doReturn("message").when(messageHelper).getMessage(any(String.class), any());
    }

    @Test
    public void shouldCountIndexableStoragesPerDisplayStatus() {
        doReturn(Arrays.asList(
                storage(1L, DataStorageType.S3, SearchIndexSyncStatus.SUCCESS, now),
                storage(2L, DataStorageType.S3, SearchIndexSyncStatus.FAILED, now),
                storage(3L, DataStorageType.S3, null, null),
                storage(4L, DataStorageType.AWS_OMICS_REF, null, null),
                storage(5L, DataStorageType.NFS, null, null))).when(dao).loadStorageStatuses();
        doReturn(2L).when(dao).countFailedEntities();

        final SearchIndexStatusSummary summary = manager.getSummary();

        assertThat(summary.getStorageCounts())
                .containsEntry(SearchIndexDisplayStatus.UP_TO_DATE, 1L)
                .containsEntry(SearchIndexDisplayStatus.FAILED, 1L)
                .containsEntry(SearchIndexDisplayStatus.NEVER_INDEXED, 1L)
                .containsEntry(SearchIndexDisplayStatus.NO_SERVICE, 1L)
                .hasSize(4);
        assertThat(summary.getServices()).extracting(SearchIndexService::isAlive).containsExactly(true);
        assertThat(summary.getFailedEntitiesCount()).isEqualTo(2L);
        assertThat(summary.getStaleThresholdHours()).isEqualTo(STALE_HOURS);
        verify(dao).loadFailedEntities(SearchIndexStatusManager.FAILED_ENTITIES_LIMIT);
    }

    @Test
    public void shouldFilterAndPageStorages() {
        final List<SearchIndexStorageStatus> storages = LongStream.rangeClosed(1, 5)
                .mapToObj(id -> storage(id, DataStorageType.S3, id % 2 == 0 ? SearchIndexSyncStatus.FAILED
                        : SearchIndexSyncStatus.SUCCESS, now))
                .collect(Collectors.toList());
        doReturn(storages).when(dao).loadStorageStatuses();

        final PagedResult<List<SearchIndexStorageStatus>> page = manager.filterStorages(
                SearchIndexStorageFilter.builder()
                        .statuses(Collections.singletonList(SearchIndexDisplayStatus.UP_TO_DATE))
                        .page(2)
                        .pageSize(2)
                        .build());

        assertThat(page.getTotalCount()).isEqualTo(3);
        assertThat(page.getElements()).extracting(SearchIndexStorageStatus::getStorageId).containsExactly(5L);
    }

    @Test
    public void shouldFilterStoragesByNameAndType() {
        doReturn(Arrays.asList(
                storage(1L, DataStorageType.S3, null, null).toBuilder().storageName("Project-A").build(),
                storage(2L, DataStorageType.GS, null, null).toBuilder().storageName("project-b").build(),
                storage(3L, DataStorageType.S3, null, null).toBuilder().storageName("other").build()))
                .when(dao).loadStorageStatuses();

        final PagedResult<List<SearchIndexStorageStatus>> page = manager.filterStorages(
                SearchIndexStorageFilter.builder()
                        .name("project")
                        .storageTypes(Collections.singletonList(DataStorageType.S3))
                        .build());

        assertThat(page.getElements()).extracting(SearchIndexStorageStatus::getStorageId).containsExactly(1L);
    }

    @Test
    public void shouldHideErrorFromNotOwner() {
        doReturn(Optional.of(failed())).when(dao).loadStorageStatus(ID);
        doReturn(false).when(authManager).isAdmin();
        doReturn(false).when(permissionManager).hasStoragePermission(ID, "OWNER");

        final SearchIndexStorageStatus status = manager.loadStorageStatus(ID);

        assertThat(status.getDisplayStatus()).isEqualTo(SearchIndexDisplayStatus.FAILED);
        assertThat(status.getLastError()).isNull();
    }

    @Test
    public void shouldShowErrorToOwner() {
        doReturn(Optional.of(failed())).when(dao).loadStorageStatus(ID);
        doReturn(true).when(permissionManager).hasStoragePermission(ID, "OWNER");

        assertThat(manager.loadStorageStatus(ID).getLastError()).isEqualTo(ERROR);
    }

    @Test
    public void shouldFailForMissingOrNotIndexedStorage() {
        doReturn(Optional.empty()).when(dao).loadStorageStatus(ID);
        assertThrows(IllegalArgumentException.class, () -> manager.loadStorageStatus(ID));

        doReturn(Optional.of(storage(ID, DataStorageType.AWS_OMICS_SEQ, null, null))).when(dao).loadStorageStatus(ID);
        assertThrows(IllegalArgumentException.class, () -> manager.requestReindex(ID));
        verify(dao, never()).requestReindex(ID);
    }

    @Test
    public void shouldNotRequestReindexOfStorageNoServiceIndexes() {
        doReturn(Optional.of(storage(ID, DataStorageType.NFS, null, null))).when(dao).loadStorageStatus(ID);
        assertThrows(IllegalArgumentException.class, () -> manager.requestReindex(ID));

        doReturn(Optional.of(storage(ID, DataStorageType.S3, SearchIndexSyncStatus.EXCLUDED, null)))
                .when(dao).loadStorageStatus(ID);
        assertThrows(IllegalArgumentException.class, () -> manager.requestReindex(ID));

        verify(dao, never()).requestReindex(ID);
    }

    @Test
    public void shouldRequestReindexIfPossibleWithoutFailing() {
        doReturn(Optional.of(storage(ID, DataStorageType.NFS, null, null))).when(dao).loadStorageStatus(ID);
        assertThat(manager.requestReindexIfPossible(ID)).isFalse();
        verify(dao, never()).requestReindex(ID);

        doReturn(Optional.of(storage(ID, DataStorageType.S3, null, null))).when(dao).loadStorageStatus(ID);
        assertThat(manager.requestReindexIfPossible(ID)).isTrue();
        verify(dao).requestReindex(ID);
    }

    @Test
    public void shouldRequestReindex() {
        doReturn(Optional.of(storage(ID, DataStorageType.S3, null, null))).when(dao).loadStorageStatus(ID);

        manager.requestReindex(ID);

        verify(dao).requestReindex(ID);
    }

    private SearchIndexStorageStatus failed() {
        return storage(ID, DataStorageType.S3, SearchIndexSyncStatus.FAILED, now).toBuilder()
                .lastError(ERROR)
                .build();
    }

    private static SearchIndexStorageStatus storage(final Long id, final DataStorageType type,
                                                    final SearchIndexSyncStatus status,
                                                    final LocalDateTime lastSuccess) {
        return SearchIndexStorageStatus.builder()
                .storageId(id)
                .storageName("storage-" + id)
                .storageType(type)
                .status(status)
                .serviceName(status == null ? null : SERVICE)
                .lastSuccess(lastSuccess)
                .build();
    }
}
