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
package com.epam.pipeline.acl.preprocessing;

import com.epam.pipeline.controller.vo.preprocessing.SampleSheetRegistrationVO;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.manager.preprocessing.NgsPreprocessingManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.folder.FolderCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.mockito.Mockito.verify;

public class NgsPreprocessingApiServiceTest extends AbstractAclTest {

    private final Folder folder = FolderCreatorUtils.getFolder(ID, ID_2, ANOTHER_SIMPLE_USER);

    @Autowired
    private NgsPreprocessingApiService ngsPreprocessingApiService;

    @Autowired
    private NgsPreprocessingManager mockPreprocessingManager;

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldManageSampleSheetsWithoutPermissionsForLibraryAdmin() {
        initAclEntity(folder);
        final SampleSheetRegistrationVO registrationVO = registration();

        ngsPreprocessingApiService.registerSampleSheet(registrationVO);
        ngsPreprocessingApiService.unregisterSampleSheet(ID, ID_2, true);

        verify(mockPreprocessingManager).registerSampleSheet(registrationVO);
        verify(mockPreprocessingManager).unregisterSampleSheet(ID, ID_2, true);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenySampleSheetsWhenPermissionIsNotGranted() {
        initAclEntity(folder);
        final SampleSheetRegistrationVO registrationVO = registration();

        assertThrows(AccessDeniedException.class,
            () -> ngsPreprocessingApiService.registerSampleSheet(registrationVO));
        assertThrows(AccessDeniedException.class,
            () -> ngsPreprocessingApiService.unregisterSampleSheet(ID, ID_2, true));
    }

    private static SampleSheetRegistrationVO registration() {
        final SampleSheetRegistrationVO registrationVO = new SampleSheetRegistrationVO();
        registrationVO.setFolderId(ID);
        registrationVO.setMachineRunId(ID_2);
        return registrationVO;
    }
}
