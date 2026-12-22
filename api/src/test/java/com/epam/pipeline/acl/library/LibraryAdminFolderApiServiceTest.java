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

import com.epam.pipeline.entity.metadata.FolderWithMetadata;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.manager.pipeline.FolderApiService;
import com.epam.pipeline.manager.pipeline.FolderManager;
import com.epam.pipeline.security.acl.AclPermission;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.folder.FolderCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

/**
 * ROLE_LIBRARY_ADMIN on the folder gates: admin-alike on folders it holds no permission on.
 * {@link FolderApiService} is not scanned into the ACL test context on this branch, hence the extra context class.
 */
@ContextConfiguration(classes = FolderApiService.class)
public class LibraryAdminFolderApiServiceTest extends AbstractAclTest {

    private static final long ID_3 = 3L;
    private final Folder folder = FolderCreatorUtils.getFolder(ID, ID_3, ANOTHER_SIMPLE_USER);
    private final Folder anotherFolder = FolderCreatorUtils.getFolder(ID_3, ID_2, ANOTHER_SIMPLE_USER);
    private final FolderWithMetadata folderWithMetadata =
            FolderCreatorUtils.getFolderWithMetadata(ID, ID_2, ANOTHER_SIMPLE_USER);

    @Autowired
    private FolderApiService folderApiService;

    @Autowired
    private FolderManager mockFolderManager;


    @Test
    @WithMockUser(roles = LIBRARY_ADMIN_ROLE, username = SIMPLE_USER)
    public void shouldCreateAtRootForLibraryAdmin() {
        final Folder rootFolder = FolderCreatorUtils.getFolder(ID, null, ANOTHER_SIMPLE_USER);
        doReturn(rootFolder).when(mockFolderManager).create(rootFolder);
        doReturn(rootFolder).when(mockFolderManager).createFromTemplate(rootFolder, TEST_STRING);

        assertThat(folderApiService.create(rootFolder)).isEqualTo(rootFolder);
        assertThat(folderApiService.createFromTemplate(rootFolder, TEST_STRING)).isEqualTo(rootFolder);
    }

    @Test
    @WithMockUser(roles = LIBRARY_ADMIN_ROLE, username = SIMPLE_USER)
    public void shouldManageAFolderWithoutPermissionsForLibraryAdmin() {
        initAclEntity(folder);
        initAclEntity(anotherFolder);
        mockAuthUser(SIMPLE_USER);
        doReturn(folder).when(mockFolderManager).update(folder);
        doReturn(folder).when(mockFolderManager).loadByNameOrId(TEST_STRING);
        doReturn(folder).when(mockFolderManager).delete(ID);
        doReturn(folder).when(mockFolderManager).deleteForce(ID);
        doReturn(folder).when(mockFolderManager).cloneFolder(ID, ID_2, TEST_STRING);
        doReturn(folder).when(mockFolderManager).lockFolder(ID);
        doReturn(folder).when(mockFolderManager).unlockFolder(ID);

        assertThat(folderApiService.update(folder)).isEqualTo(folder);
        assertThat(folderApiService.loadByIdOrPath(TEST_STRING)).isEqualTo(folder);
        assertThat(folderApiService.delete(ID)).isEqualTo(folder);
        assertThat(folderApiService.deleteForce(ID)).isEqualTo(folder);
        assertThat(folderApiService.cloneFolder(ID, ID_2, TEST_STRING)).isEqualTo(folder);
        assertThat(folderApiService.lockFolder(ID)).isEqualTo(folder);
        assertThat(folderApiService.unlockFolder(ID)).isEqualTo(folder);
    }

    @Test
    @WithMockUser(roles = LIBRARY_ADMIN_ROLE, username = SIMPLE_USER)
    public void shouldGetProjectWithoutPermissionsForLibraryAdmin() {
        // the gate takes any entity class, so the role reaches it through the scoped admin check
        initAclEntity(folderWithMetadata);
        mockAuthUser(SIMPLE_USER);
        doReturn(folderWithMetadata).when(mockFolderManager).getProject(ID, AclClass.FOLDER);
        doReturn(folderWithMetadata).when(mockEntityManager).load(AclClass.FOLDER, ID);

        assertThat(folderApiService.getProject(ID, AclClass.FOLDER)).isEqualTo(folderWithMetadata);
    }

    @Test
    @WithMockUser(roles = STORAGE_ADMIN_ROLE, username = SIMPLE_USER)
    public void shouldDenyRootFolderCreationForStorageAdmin() {
        final Folder rootFolder = FolderCreatorUtils.getFolder(ID, null, ANOTHER_SIMPLE_USER);
        doReturn(rootFolder).when(mockFolderManager).create(rootFolder);

        assertThrows(AccessDeniedException.class, () -> folderApiService.create(rootFolder));
    }

    @Test
    @WithMockUser(roles = LIBRARY_ADMIN_ROLE, username = SIMPLE_USER)
    public void shouldGiveTheLibraryRootAllPermissionsForLibraryAdmin() {
        // the GUI offers "+ Create" at the root of the Library only where the root's mask allows writing
        final Folder root = new Folder();
        doReturn(root).when(mockFolderManager).loadTree();
        mockAuthUser(SIMPLE_USER);

        final Folder tree = folderApiService.loadTree();

        assertThat(tree.getMask() & AclPermission.READ.getMask()).isEqualTo(AclPermission.READ.getMask());
        assertThat(tree.getMask() & AclPermission.WRITE.getMask()).isEqualTo(AclPermission.WRITE.getMask());
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldGiveTheLibraryRootNoPermissionsForUser() {
        final Folder root = new Folder();
        doReturn(root).when(mockFolderManager).loadTree();
        mockAuthUser(SIMPLE_USER);

        assertThat(folderApiService.loadTree().getMask()).isZero();
    }

    @Test
    @WithMockUser(roles = STORAGE_ADMIN_ROLE, username = SIMPLE_USER)
    public void shouldGiveTheLibraryRootNoPermissionsForStorageAdmin() {
        final Folder root = new Folder();
        doReturn(root).when(mockFolderManager).loadTree();
        mockAuthUser(SIMPLE_USER);

        assertThat(folderApiService.loadTree().getMask()).isZero();
    }
}
