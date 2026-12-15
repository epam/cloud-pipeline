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

package com.epam.pipeline.acl.security;

import com.epam.pipeline.entity.datastorage.aws.S3bucketDataStorage;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.security.acl.AclPermissionEntry;
import com.epam.pipeline.entity.security.acl.AclSecuredEntry;
import com.epam.pipeline.manager.security.AclPermissionApiService;
import com.epam.pipeline.manager.security.GrantPermissionManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.Collections;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.datastorage.DatastorageCreatorUtils.getS3bucketDataStorage;
import static com.epam.pipeline.test.creator.region.RegionCreatorUtils.getNonDefaultAwsRegion;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

public class AclPermissionApiServiceSettingsReaderTest extends AbstractAclTest {

    private final AclSecuredEntry aclSecuredEntry = getAclSecuredEntry();
    private final AwsRegion region = getRegion();
    private final S3bucketDataStorage anotherS3bucket = getS3bucketDataStorage(ID, ANOTHER_SIMPLE_USER);

    @Autowired
    private GrantPermissionManager spyPermissionManager;

    @Autowired
    private AclPermissionApiService aclPermissionApiService;

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = SETTINGS_READER_ROLE)
    public void shouldGetCloudRegionPermissionsForSettingsReader() {
        initAclEntity(region);
        doReturn(region).when(mockEntityManager).load(AclClass.CLOUD_REGION, ID);
        mockSecurityContext();
        mockUser(SIMPLE_USER);
        doReturn(aclSecuredEntry).when(spyPermissionManager).getPermissions(ID, AclClass.CLOUD_REGION);

        assertThat(aclPermissionApiService.getPermissions(ID, AclClass.CLOUD_REGION)).isEqualTo(aclSecuredEntry);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyCloudRegionPermissionsForUser() {
        initAclEntity(region);
        doReturn(region).when(mockEntityManager).load(AclClass.CLOUD_REGION, ID);
        mockSecurityContext();
        mockUser(SIMPLE_USER);
        doReturn(aclSecuredEntry).when(spyPermissionManager).getPermissions(ID, AclClass.CLOUD_REGION);

        assertThrows(AccessDeniedException.class,
            () -> aclPermissionApiService.getPermissions(ID, AclClass.CLOUD_REGION));
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = SETTINGS_READER_ROLE)
    public void shouldDenyStoragePermissionsForSettingsReader() {
        initAclEntity(anotherS3bucket);
        doReturn(anotherS3bucket).when(mockEntityManager).load(AclClass.DATA_STORAGE, ID);
        mockSecurityContext();
        mockUser(SIMPLE_USER);
        doReturn(aclSecuredEntry).when(spyPermissionManager).getPermissions(ID, AclClass.DATA_STORAGE);

        assertThrows(AccessDeniedException.class,
            () -> aclPermissionApiService.getPermissions(ID, AclClass.DATA_STORAGE));
    }

    private static AwsRegion getRegion() {
        final AwsRegion region = getNonDefaultAwsRegion(ID);
        region.setOwner(ANOTHER_SIMPLE_USER);
        return region;
    }

    private static AclSecuredEntry getAclSecuredEntry() {
        final AclSecuredEntry entry = new AclSecuredEntry();
        entry.setPermissions(Collections.singletonList(new AclPermissionEntry()));
        return entry;
    }
}
