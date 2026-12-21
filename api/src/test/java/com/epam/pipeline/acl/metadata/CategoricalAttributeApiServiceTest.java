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

package com.epam.pipeline.acl.metadata;

import com.epam.pipeline.entity.metadata.CategoricalAttribute;
import com.epam.pipeline.manager.metadata.CategoricalAttributeApiService;
import com.epam.pipeline.manager.metadata.CategoricalAttributeManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ContextConfiguration(classes = CategoricalAttributeApiService.class)
public class CategoricalAttributeApiServiceTest extends AbstractAclTest {

    private final CategoricalAttribute attribute = new CategoricalAttribute(TEST_STRING, Collections.emptyList());
    private final List<CategoricalAttribute> attributes = Collections.singletonList(attribute);

    @Autowired
    private CategoricalAttributeApiService categoricalAttributeApiService;

    @Autowired
    private CategoricalAttributeManager mockCategoricalAttributeManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllForSettingsReader() {
        doReturn(attributes).when(mockCategoricalAttributeManager).loadAll();

        assertThat(categoricalAttributeApiService.loadAll()).isEqualTo(attributes);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadAllForUser() {
        assertThrows(AccessDeniedException.class, () -> categoricalAttributeApiService.loadAll());
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllValuesForKeyForSettingsReader() {
        doReturn(attribute).when(mockCategoricalAttributeManager).loadAllValuesForKey(TEST_STRING);

        assertThat(categoricalAttributeApiService.loadAllValuesForKey(TEST_STRING)).isEqualTo(attribute);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyUpdateForSettingsReader() {
        assertThrows(AccessDeniedException.class,
            () -> categoricalAttributeApiService.updateCategoricalAttributes(attributes));
        verify(mockCategoricalAttributeManager, never()).updateCategoricalAttributes(attributes);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyDeleteForSettingsReader() {
        assertThrows(AccessDeniedException.class,
            () -> categoricalAttributeApiService.deleteAttributeValues(TEST_STRING));
        verify(mockCategoricalAttributeManager, never()).deleteAttributeValues(TEST_STRING);
    }

    @Test
    @WithMockUser(roles = LIBRARY_ADMIN_ROLE)
    public void shouldDenyUpdateForLibraryAdmin() {
        // system dictionaries are platform-wide, not Library objects
        assertThrows(AccessDeniedException.class,
            () -> categoricalAttributeApiService.updateCategoricalAttributes(attributes));
        verify(mockCategoricalAttributeManager, never()).updateCategoricalAttributes(attributes);
    }
}
