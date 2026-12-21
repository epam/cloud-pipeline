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
package com.epam.pipeline.acl.library;

import com.epam.pipeline.controller.vo.DataStorageVO;
import com.epam.pipeline.controller.vo.data.storage.UpdateDataStorageItemVO;
import com.epam.pipeline.controller.vo.security.EntityWithPermissionVO;
import com.epam.pipeline.entity.SecuredEntityWithAction;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.AbstractDataStorageItem;
import com.epam.pipeline.entity.datastorage.DataStorageListing;
import com.epam.pipeline.entity.datastorage.StorageUsage;
import com.epam.pipeline.entity.datastorage.rules.DataStorageRule;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.manager.datastorage.DataStorageApiService;
import com.epam.pipeline.manager.datastorage.DataStorageManager;
import com.epam.pipeline.manager.datastorage.DataStorageRuleManager;
import com.epam.pipeline.manager.security.GrantPermissionManager;
import com.epam.pipeline.security.UserContext;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.datastorage.DatastorageCreatorUtils;
import com.epam.pipeline.test.creator.pipeline.PipelineCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.util.AopTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_INT;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * ROLE_LIBRARY_ADMIN on the data storage gates. {@link DataStorageApiService} is not scanned into the ACL
 * test context on this branch, hence the extra context class.
 */
@ContextConfiguration(classes = DataStorageApiService.class)
public class LibraryAdminDataStorageApiServiceTest extends AbstractAclTest {

    private static final String ACCESS_POINT_ARN = "arn:aws:s3:us-east-1:123456789012:accesspoint/test-ap";

    private final AbstractDataStorage s3bucket = DatastorageCreatorUtils.getS3bucketDataStorage(ID, OWNER_USER);
    private final DataStorageVO dataStorageVO = DatastorageCreatorUtils.getDataStorageVO();
    private final DataStorageRule dataStorageRule = DatastorageCreatorUtils.getDataStorageRule();
    private final Pipeline pipeline = PipelineCreatorUtils.getPipeline(OWNER_USER);
    private final StorageUsage storageUsage = mock(StorageUsage.class);
    private final UserContext context = new UserContext();
    private final DataStorageListing listing = mock(DataStorageListing.class);
    private final List<AbstractDataStorageItem> items = Collections.emptyList();
    private final List<UpdateDataStorageItemVO> itemVOs = Collections.emptyList();
    private final Map<String, String> tags = Collections.singletonMap(TEST_STRING, TEST_STRING);

    @Autowired
    private DataStorageApiService dataStorageApiService;

    @Autowired
    private DataStorageManager mockDataStorageManager;

    @Autowired
    private DataStorageRuleManager mockDataStorageRuleManager;

    @Autowired
    private GrantPermissionManager grantPermissionManager;


    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldCreateDataStorageAtRootForLibraryAdmin() {
        final SecuredEntityWithAction<AbstractDataStorage> created = new SecuredEntityWithAction<>();
        created.setEntity(s3bucket);
        doReturn(created).when(target()).create(dataStorageVO, true, true, true, false);

        assertThat(dataStorageApiService.create(dataStorageVO, true, false)).isEqualTo(created);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldCreateDataStorageWithAccessPointArnForLibraryAdmin() {
        // as for ROLE_STORAGE_ADMIN, the role may set the access point ARN of a storage it creates
        final SecuredEntityWithAction<AbstractDataStorage> created = new SecuredEntityWithAction<>();
        created.setEntity(s3bucket);
        final DataStorageVO storageVO = withAccessPointArn(ACCESS_POINT_ARN);
        doReturn(created).when(target()).create(storageVO, true, true, true, false);

        assertThat(dataStorageApiService.create(storageVO, true, false)).isEqualTo(created);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldManageADataStorageWithoutPermissionsForLibraryAdmin() {
        // s3bucket is owned by another user and its ACL grants nothing
        initStorage();
        doReturn(s3bucket).when(mockDataStorageManager).load(ID);
        doReturn(s3bucket).when(mockDataStorageManager).loadByNameOrId(TEST_STRING);
        doReturn(storageUsage).when(mockDataStorageManager).getStorageUsage(TEST_STRING, TEST_STRING);
        doReturn(s3bucket).when(mockEntityManager).loadByNameOrId(eq(AclClass.DATA_STORAGE), anyString());
        doReturn(s3bucket).when(target()).update(dataStorageVO);
        doReturn(s3bucket).when(target()).delete(ID, true);

        assertThat(dataStorageApiService.load(ID)).isEqualTo(s3bucket);
        assertThat(dataStorageApiService.loadByNameOrId(TEST_STRING)).isEqualTo(s3bucket);
        assertThat(dataStorageApiService.update(dataStorageVO)).isEqualTo(s3bucket);
        assertThat(dataStorageApiService.getStorageUsage(TEST_STRING, TEST_STRING)).isEqualTo(storageUsage);
        assertThat(dataStorageApiService.delete(ID, true)).isEqualTo(s3bucket);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldUpdateAccessPointArnForLibraryAdmin() {
        final DataStorageVO storageVO = withAccessPointArn(ACCESS_POINT_ARN);
        initStorage();
        doReturn(s3bucket).when(target()).update(storageVO);

        assertThat(dataStorageApiService.update(storageVO)).isEqualTo(s3bucket);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldCreateRuleAndListStoragePermissionsForLibraryAdmin() {
        initAclEntity(pipeline);
        doReturn(dataStorageRule).when(mockDataStorageRuleManager).createRule(dataStorageRule);
        final EntityWithPermissionVO permissions = grantPermissionManager.loadAllEntitiesPermissions(
                AclClass.DATA_STORAGE, TEST_INT, TEST_INT, true, TEST_INT);

        assertThat(dataStorageApiService.createRule(dataStorageRule)).isEqualTo(dataStorageRule);
        assertThat(dataStorageApiService.getStoragePermission(TEST_INT, TEST_INT, TEST_INT)).isEqualTo(permissions);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldReadWriteAndTagStorageItemsWithoutPermissionsForLibraryAdmin() {
        initStorage();
        doReturn(listing).when(mockDataStorageManager)
                .getDataStorageItems(ID, TEST_STRING, true, TEST_INT, TEST_STRING, false);
        doReturn(items).when(mockDataStorageManager).updateDataStorageItems(ID, itemVOs);
        doReturn(tags).when(mockDataStorageManager)
                .updateDataStorageObjectTags(ID, TEST_STRING, tags, TEST_STRING, true);

        assertThat(dataStorageApiService.getDataStorageItems(ID, TEST_STRING, true, TEST_INT, TEST_STRING, false))
                .isEqualTo(listing);
        assertThat(dataStorageApiService.updateDataStorageItems(ID, itemVOs)).isEqualTo(items);
        assertThat(dataStorageApiService.updateDataStorageObjectTags(ID, TEST_STRING, tags, TEST_STRING, true))
                .isEqualTo(tags);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldDenyStorageItemsOfANotSharedStorageForExternalLibraryAdmin() {
        // like ROLE_ADMIN, the role does not lift the sharing restriction for an external user
        final AbstractDataStorage notSharedStorage =
                DatastorageCreatorUtils.getS3bucketDataStorage(ID, OWNER_USER, false);
        final UserContext externalContext = new UserContext();
        externalContext.setExternal(true);
        initAclEntity(notSharedStorage);
        mockAuthUser(SIMPLE_USER);
        doReturn(notSharedStorage).when(mockEntityManager).load(AclClass.DATA_STORAGE, ID);
        doReturn(externalContext).when(mockAuthManager).getUserContext();
        doReturn(listing).when(mockDataStorageManager)
                .getDataStorageItems(ID, TEST_STRING, true, TEST_INT, TEST_STRING, false);
        doReturn(tags).when(mockDataStorageManager)
                .updateDataStorageObjectTags(ID, TEST_STRING, tags, TEST_STRING, true);

        assertThrows(AccessDeniedException.class, () ->
                dataStorageApiService.getDataStorageItems(ID, TEST_STRING, true, TEST_INT, TEST_STRING, false));
        assertThrows(AccessDeniedException.class, () ->
                dataStorageApiService.updateDataStorageObjectTags(ID, TEST_STRING, tags, TEST_STRING, true));
    }

    private void initStorage() {
        initAclEntity(s3bucket);
        mockAuthUser(SIMPLE_USER);
        doReturn(s3bucket).when(mockEntityManager).load(AclClass.DATA_STORAGE, s3bucket.getId());
        doReturn(context).when(mockAuthManager).getUserContext();
    }

    private DataStorageManager target() {
        return AopTestUtils.getUltimateTargetObject(mockDataStorageManager);
    }

    private static DataStorageVO withAccessPointArn(final String accessPointArn) {
        final DataStorageVO storageVO = DatastorageCreatorUtils.getDataStorageVO();
        storageVO.setAccessPointArn(accessPointArn);
        return storageVO;
    }
}
