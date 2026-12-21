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

import com.epam.pipeline.entity.datastorage.FileShareMount;
import com.epam.pipeline.manager.datastorage.FileShareMountApiService;
import com.epam.pipeline.manager.datastorage.FileShareMountManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;

/**
 * File share mounts are platform configuration, not Library objects: ROLE_LIBRARY_ADMIN does not manage them.
 * {@link FileShareMountApiService} is not scanned into the ACL test context on this branch, hence the extra
 * context class.
 */
@ContextConfiguration(classes = FileShareMountApiService.class)
public class LibraryAdminFileShareMountApiServiceTest extends AbstractAclTest {

    private final FileShareMount fileShareMount = new FileShareMount();

    @Autowired
    private FileShareMountApiService fileShareMountApiService;

    @Autowired
    private FileShareMountManager mockFileShareMountManager;

    @Test
    @WithMockUser(roles = LIBRARY_ADMIN_ROLE)
    public void shouldDenyFileShareMountManagementForLibraryAdmin() {
        doReturn(fileShareMount).when(mockFileShareMountManager).save(fileShareMount);
        doNothing().when(mockFileShareMountManager).delete(ID);

        assertThrows(AccessDeniedException.class, () -> fileShareMountApiService.save(fileShareMount));
        assertThrows(AccessDeniedException.class, () -> fileShareMountApiService.delete(ID));
    }
}
