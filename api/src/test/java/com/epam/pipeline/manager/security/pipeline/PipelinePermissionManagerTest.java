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
package com.epam.pipeline.manager.security.pipeline;

import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.PipelineType;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.manager.EntityManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.folder.FolderCreatorUtils;
import com.epam.pipeline.test.creator.pipeline.PipelineCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

/**
 * Covers the pipeline checks behind the create, manage and copy gates for the roles that administer
 * every pipeline, whatever the pipeline's and its folder's ACL grant.
 */
public class PipelinePermissionManagerTest extends AbstractAclTest {

    private final Folder folder = FolderCreatorUtils.getFolder(ID, ANOTHER_SIMPLE_USER);
    private final Pipeline pipeline = PipelineCreatorUtils.getPipeline(ANOTHER_SIMPLE_USER);
    private final Pipeline versionedStorage = PipelineCreatorUtils.getVersionedStorage(ANOTHER_SIMPLE_USER);

    @Autowired
    private PipelinePermissionManager pipelinePermissionManager;

    @Autowired
    private EntityManager mockEntityManager;

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldAllowEverythingWithoutPermissionsAndManagerRolesForLibraryAdmin() {
        initEntities();

        assertThat(pipelinePermissionManager.hasCreatePermission(PipelineType.PIPELINE, ID)).isTrue();
        assertThat(pipelinePermissionManager.hasCreatePermission(PipelineType.VERSIONED_STORAGE, ID)).isTrue();
        assertThat(pipelinePermissionManager.hasManagePermission(pipeline)).isTrue();
        assertThat(pipelinePermissionManager.hasManagePermission(versionedStorage)).isTrue();
        assertThat(pipelinePermissionManager.hasCopyPermission(pipeline, ID)).isTrue();
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = PIPELINE_ADMIN_ROLE)
    public void shouldAllowManagingWithoutManagerRolesForPipelineAdmin() {
        initEntities();

        assertThat(pipelinePermissionManager.hasManagePermission(pipeline)).isTrue();
        assertThat(pipelinePermissionManager.hasManagePermission(versionedStorage)).isTrue();
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = STORAGE_ADMIN_ROLE)
    public void shouldDenyEverythingWithoutPermissionsForStorageAdmin() {
        initEntities();

        assertThat(pipelinePermissionManager.hasCreatePermission(PipelineType.PIPELINE, ID)).isFalse();
        assertThat(pipelinePermissionManager.hasManagePermission(pipeline)).isFalse();
        assertThat(pipelinePermissionManager.hasCopyPermission(pipeline, ID)).isFalse();
    }

    private void initEntities() {
        initAclEntity(folder);
        initAclEntity(pipeline);
        initAclEntity(versionedStorage);
        doReturn(folder).when(mockEntityManager).load(AclClass.FOLDER, ID);
        mockAuthUser(SIMPLE_USER);
    }
}
