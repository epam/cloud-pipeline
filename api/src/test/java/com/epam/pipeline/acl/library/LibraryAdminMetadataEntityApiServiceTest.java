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

import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.controller.vo.metadata.MetadataEntityVO;
import com.epam.pipeline.entity.metadata.MetadataClass;
import com.epam.pipeline.entity.metadata.MetadataEntity;
import com.epam.pipeline.entity.metadata.MetadataFilter;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.manager.metadata.MetadataEntityApiService;
import com.epam.pipeline.manager.metadata.MetadataEntityManager;
import com.epam.pipeline.manager.metadata.MetadataUploadManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.folder.FolderCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

/**
 * ROLE_LIBRARY_ADMIN on the metadata entity gates of a project.
 * {@link MetadataEntityApiService} is not scanned into the ACL test context on this branch,
 * hence the extra context class.
 */
@ContextConfiguration(classes = MetadataEntityApiService.class)
public class LibraryAdminMetadataEntityApiServiceTest extends AbstractAclTest {

    private final Folder folder = FolderCreatorUtils.getFolder(ID, ID_2, ANOTHER_SIMPLE_USER);
    private final MetadataEntity metadataEntity = entity();
    private final MetadataEntityVO metadataEntityVO = entityVO();
    private final MetadataFilter metadataFilter = filter();
    private final MetadataClass metadataClass = new MetadataClass(ID, TEST_STRING);
    private final List<MetadataEntity> metadataEntities = Collections.singletonList(metadataEntity);
    private final PagedResult<List<MetadataEntity>> pagedResult =
            new PagedResult<>(metadataEntities, 1);
    private final MultipartFile file = new MockMultipartFile(TEST_STRING, TEST_STRING.getBytes());

    @Autowired
    private MetadataEntityApiService entityApiService;

    @Autowired
    private MetadataEntityManager mockMetadataEntityManager;

    @Autowired
    private MetadataUploadManager mockMetadataUploadManager;

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldManageMetadataEntitiesWithoutPermissionsForLibraryAdmin() {
        // the folder is owned by another user and its ACL grants nothing
        initAclEntity(folder);
        doReturn(metadataEntity).when(mockMetadataEntityManager).updateMetadataEntity(metadataEntityVO);
        doReturn(metadataEntity).when(mockMetadataEntityManager).load(ID);
        doReturn(metadataEntity).when(mockMetadataEntityManager).deleteMetadataEntity(ID);
        doReturn(pagedResult).when(mockMetadataEntityManager).filterMetadata(metadataFilter);
        doReturn(metadataEntities).when(mockMetadataUploadManager).uploadFromFile(ID, file);

        assertThat(entityApiService.updateMetadataEntity(metadataEntityVO)).isEqualTo(metadataEntity);
        assertThat(entityApiService.createMetadataEntity(metadataEntityVO)).isEqualTo(metadataEntity);
        assertThat(entityApiService.loadMetadataEntity(ID)).isEqualTo(metadataEntity);
        assertThat(entityApiService.deleteMetadataEntity(ID)).isEqualTo(metadataEntity);
        assertThat(entityApiService.filterMetadata(metadataFilter)).isEqualTo(pagedResult);
        assertThat(entityApiService.uploadMetadataFromFile(ID, file)).isEqualTo(metadataEntities);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldDenyMetadataClassManagementForLibraryAdmin() {
        // entity classes are shared by every project of the platform, so they stay with the platform admin
        doReturn(metadataClass).when(mockMetadataEntityManager).createMetadataClass(TEST_STRING);
        doReturn(metadataClass).when(mockMetadataEntityManager).deleteMetadataClass(ID);

        assertThrows(AccessDeniedException.class, () -> entityApiService.createMetadataClass(TEST_STRING));
        assertThrows(AccessDeniedException.class, () -> entityApiService.deleteMetadataClass(ID));
    }

    private MetadataEntity entity() {
        final MetadataEntity entity = new MetadataEntity();
        entity.setId(ID);
        entity.setParent(folder);
        return entity;
    }

    private static MetadataEntityVO entityVO() {
        final MetadataEntityVO entityVO = new MetadataEntityVO();
        entityVO.setEntityId(ID);
        entityVO.setParentId(ID);
        entityVO.setClassName(TEST_STRING);
        return entityVO;
    }

    private static MetadataFilter filter() {
        final MetadataFilter metadataFilter = new MetadataFilter();
        metadataFilter.setFolderId(ID);
        return metadataFilter;
    }
}
