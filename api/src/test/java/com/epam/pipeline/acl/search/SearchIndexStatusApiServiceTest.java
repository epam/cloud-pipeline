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

package com.epam.pipeline.acl.search;

import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.search.index.SearchIndexStatusSummary;
import com.epam.pipeline.entity.search.index.SearchIndexStorageFilter;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.manager.search.SearchIndexStatusManager;
import com.epam.pipeline.security.UserContext;
import com.epam.pipeline.security.acl.AclPermission;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.datastorage.DatastorageCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

public class SearchIndexStatusApiServiceTest extends AbstractAclTest {

    private final AbstractDataStorage s3bucket = DatastorageCreatorUtils.getS3bucketDataStorage(ID, OWNER_USER);
    private final SearchIndexStatusSummary summary = new SearchIndexStatusSummary();
    private final SearchIndexStorageFilter filter = new SearchIndexStorageFilter();
    private final PagedResult<List<SearchIndexStorageStatus>> page =
            new PagedResult<>(Collections.emptyList(), 0);
    private final SearchIndexStorageStatus storageStatus =
            SearchIndexStorageStatus.builder().storageId(ID).build();

    @Autowired
    private SearchIndexStatusApiService searchIndexStatusApiService;

    @Autowired
    private SearchIndexStatusManager mockSearchIndexStatusManager;

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnSummaryForAdmin() {
        doReturn(summary).when(mockSearchIndexStatusManager).getSummary();

        assertThat(searchIndexStatusApiService.getSummary()).isEqualTo(summary);
    }

    @Test
    @WithMockUser
    public void shouldDenySummaryForNotAdmin() {
        doReturn(summary).when(mockSearchIndexStatusManager).getSummary();

        assertThrows(AccessDeniedException.class, () -> searchIndexStatusApiService.getSummary());
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldFilterStoragesForAdmin() {
        doReturn(page).when(mockSearchIndexStatusManager).filterStorages(filter);

        assertThat(searchIndexStatusApiService.filterStorages(filter)).isEqualTo(page);
    }

    @Test
    @WithMockUser(roles = STORAGE_ADMIN_ROLE)
    public void shouldDenyFilterStoragesForNotAdmin() {
        doReturn(page).when(mockSearchIndexStatusManager).filterStorages(filter);

        assertThrows(AccessDeniedException.class, () -> searchIndexStatusApiService.filterStorages(filter));
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldReturnSummaryForSettingsReader() {
        doReturn(summary).when(mockSearchIndexStatusManager).getSummary();

        assertThat(searchIndexStatusApiService.getSummary()).isEqualTo(summary);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldFilterStoragesForSettingsReader() {
        doReturn(page).when(mockSearchIndexStatusManager).filterStorages(filter);

        assertThat(searchIndexStatusApiService.filterStorages(filter)).isEqualTo(page);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = SETTINGS_READER_ROLE)
    public void shouldDenyRequestReindexForSettingsReader() {
        initAclEntity(s3bucket);
        mockStorageUser(SIMPLE_USER);
        doReturn(storageStatus).when(mockSearchIndexStatusManager).requestReindex(ID);

        assertThrows(AccessDeniedException.class, () -> searchIndexStatusApiService.requestReindex(ID));
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldLoadStorageStatusForAdmin() {
        initAclEntity(s3bucket);
        mockStorageUser(SIMPLE_USER);
        doReturn(storageStatus).when(mockSearchIndexStatusManager).loadStorageStatus(ID);

        assertThat(searchIndexStatusApiService.loadStorageStatus(ID)).isEqualTo(storageStatus);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldLoadStorageStatusWhenReadPermissionIsGranted() {
        initAclEntity(s3bucket, AclPermission.READ);
        mockStorageUser(SIMPLE_USER);
        doReturn(storageStatus).when(mockSearchIndexStatusManager).loadStorageStatus(ID);

        assertThat(searchIndexStatusApiService.loadStorageStatus(ID)).isEqualTo(storageStatus);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyLoadStorageStatusWhenReadPermissionIsNotGranted() {
        initAclEntity(s3bucket);
        mockStorageUser(SIMPLE_USER);
        doReturn(storageStatus).when(mockSearchIndexStatusManager).loadStorageStatus(ID);

        assertThrows(AccessDeniedException.class, () -> searchIndexStatusApiService.loadStorageStatus(ID));
    }

    @Test
    @WithMockUser(username = OWNER_USER)
    public void shouldRequestReindexForOwner() {
        initAclEntity(s3bucket);
        mockStorageUser(OWNER_USER);
        doReturn(storageStatus).when(mockSearchIndexStatusManager).requestReindex(ID);

        assertThat(searchIndexStatusApiService.requestReindex(ID)).isEqualTo(storageStatus);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldRequestReindexForWriter() {
        initAclEntity(s3bucket, AclPermission.WRITE);
        mockStorageUser(SIMPLE_USER);
        doReturn(storageStatus).when(mockSearchIndexStatusManager).requestReindex(ID);

        assertThat(searchIndexStatusApiService.requestReindex(ID)).isEqualTo(storageStatus);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyRequestReindexForReader() {
        initAclEntity(s3bucket, AclPermission.READ);
        mockStorageUser(SIMPLE_USER);
        doReturn(storageStatus).when(mockSearchIndexStatusManager).requestReindex(ID);

        assertThrows(AccessDeniedException.class, () -> searchIndexStatusApiService.requestReindex(ID));
    }

    private void mockStorageUser(final String user) {
        mockAuthUser(user);
        doReturn(s3bucket).when(mockEntityManager).load(AclClass.DATA_STORAGE, ID);
        doReturn(new UserContext()).when(mockAuthManager).getUserContext();
    }
}
