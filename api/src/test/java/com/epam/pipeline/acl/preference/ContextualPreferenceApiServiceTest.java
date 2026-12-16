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

package com.epam.pipeline.acl.preference;

import com.epam.pipeline.controller.vo.ContextualPreferenceVO;
import com.epam.pipeline.entity.contextual.ContextualPreference;
import com.epam.pipeline.entity.contextual.ContextualPreferenceExternalResource;
import com.epam.pipeline.entity.contextual.ContextualPreferenceLevel;
import com.epam.pipeline.entity.preference.PreferenceType;
import com.epam.pipeline.manager.contextual.ContextualPreferenceApiService;
import com.epam.pipeline.manager.contextual.ContextualPreferenceManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ContextConfiguration(classes = ContextualPreferenceApiService.class)
public class ContextualPreferenceApiServiceTest extends AbstractAclTest {

    private final ContextualPreferenceExternalResource resource =
            new ContextualPreferenceExternalResource(ContextualPreferenceLevel.REGION, TEST_STRING);
    private final ContextualPreference preference = new ContextualPreference(TEST_STRING, TEST_STRING, resource);
    private final ContextualPreferenceVO preferenceVO =
            new ContextualPreferenceVO(TEST_STRING, TEST_STRING, PreferenceType.STRING, resource);

    @Autowired
    private ContextualPreferenceApiService contextualPreferenceApiService;

    @Autowired
    private ContextualPreferenceManager mockContextualPreferenceManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadForSettingsReader() {
        doReturn(preference).when(mockContextualPreferenceManager).load(TEST_STRING, resource);

        assertThat(contextualPreferenceApiService.load(TEST_STRING, resource)).isEqualTo(preference);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadForUser() {
        assertThrows(AccessDeniedException.class, () -> contextualPreferenceApiService.load(TEST_STRING, resource));
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyUpsertForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> contextualPreferenceApiService.upsert(preferenceVO));
        verify(mockContextualPreferenceManager, never()).upsert(preferenceVO);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyDeleteForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> contextualPreferenceApiService.delete(TEST_STRING, resource));
        verify(mockContextualPreferenceManager, never()).delete(TEST_STRING, resource);
    }
}
