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
package com.epam.pipeline.acl.resource;

import com.epam.pipeline.entity.datastorage.DataStorageStreamingContent;
import com.epam.pipeline.manager.resource.StaticResourcesService;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class StaticResourceApiServiceTest extends AbstractAclTest {

    private final DataStorageStreamingContent content = mock(DataStorageStreamingContent.class);

    @Autowired
    private StaticResourceApiService staticResourceApiService;

    @Autowired
    private StaticResourcesService mockStaticResourcesService;

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldGetContentForLibraryAdmin() {
        doReturn(content).when(mockStaticResourcesService).getContent(TEST_STRING);

        assertThat(staticResourceApiService.getContent(TEST_STRING)).isEqualTo(content);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyGetContentWhenStorageIsNotFound() {
        doReturn(content).when(mockStaticResourcesService).getContent(TEST_STRING);

        assertThrows(AccessDeniedException.class, () -> staticResourceApiService.getContent(TEST_STRING));
    }
}
