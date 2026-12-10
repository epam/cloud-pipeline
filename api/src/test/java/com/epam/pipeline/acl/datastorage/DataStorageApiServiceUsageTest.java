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

package com.epam.pipeline.acl.datastorage;

import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.nfs.NFSDataStorage;
import com.epam.pipeline.manager.datastorage.DataStorageApiService;
import com.epam.pipeline.manager.datastorage.DataStorageManager;
import com.epam.pipeline.manager.datastorage.StorageEventsService;
import com.epam.pipeline.manager.search.SearchIndexStatusManager;
import com.epam.pipeline.security.UserContext;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.datastorage.DatastorageCreatorUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * The storage size refresh of {@link DataStorageApiService#updateStorageUsage(String)} also requests the search
 * reindex of the storage. {@link DataStorageApiService} is not scanned into the ACL test context on this branch,
 * hence the extra context class.
 */
@ContextConfiguration(classes = DataStorageApiService.class)
public class DataStorageApiServiceUsageTest extends AbstractAclTest {

    private static final Long NFS_ID = 2L;

    private final AbstractDataStorage s3bucket = DatastorageCreatorUtils.getS3bucketDataStorage(ID, OWNER_USER);
    private final NFSDataStorage nfs = new NFSDataStorage(NFS_ID, "nfs", "nfs-host:/nfs");

    @Autowired
    private DataStorageApiService dataStorageApiService;

    @Autowired
    private DataStorageManager mockDataStorageManager;

    @Autowired
    private SearchIndexStatusManager mockSearchIndexStatusManager;

    @MockBean
    private StorageEventsService storageEventsService;

    @BeforeEach
    public void setUp() {
        doReturn(new UserContext()).when(mockAuthManager).getUserContext();
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldRequestSearchReindexWithStorageSizeRefresh() {
        doReturn(s3bucket).when(mockDataStorageManager).loadByNameOrId(String.valueOf(ID));

        dataStorageApiService.updateStorageUsage(String.valueOf(ID));

        verify(storageEventsService).addReindexEvent(String.valueOf(ID));
        verify(mockSearchIndexStatusManager).requestReindexIfPossible(ID);
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldLeaveNfsStorageToTheObserverEventAsBefore() {
        doReturn(nfs).when(mockDataStorageManager).loadByNameOrId(String.valueOf(NFS_ID));

        dataStorageApiService.updateStorageUsage(String.valueOf(NFS_ID));

        verify(storageEventsService).addReindexEvent(String.valueOf(NFS_ID));
        verify(mockSearchIndexStatusManager, never()).requestReindexIfPossible(any());
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldNotFailStorageSizeRefreshWhenSearchReindexRequestFails() {
        doReturn(s3bucket).when(mockDataStorageManager).loadByNameOrId(String.valueOf(ID));
        doThrow(new IllegalStateException("DB is down")).when(mockSearchIndexStatusManager)
                .requestReindexIfPossible(ID);

        dataStorageApiService.updateStorageUsage(String.valueOf(ID));

        verify(storageEventsService).addReindexEvent(String.valueOf(ID));
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldRefreshStorageSizeOfUnknownStorageAsBefore() {
        doThrow(new IllegalArgumentException("not found")).when(mockDataStorageManager).loadByNameOrId("unknown");

        dataStorageApiService.updateStorageUsage("unknown");

        verify(mockSearchIndexStatusManager, never()).requestReindexIfPossible(any());
    }
}
