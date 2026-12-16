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

import com.epam.pipeline.entity.preference.Preference;
import com.epam.pipeline.entity.preference.PreferenceType;
import com.epam.pipeline.manager.preference.PreferenceApiService;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ContextConfiguration(classes = PreferenceApiService.class)
public class PreferenceApiServiceTest extends AbstractAclTest {

    private final Preference hidden = new Preference(TEST_STRING, TEST_STRING, TEST_STRING, TEST_STRING,
            PreferenceType.STRING, false);
    private final Preference visible = new Preference(TEST_STRING, TEST_STRING, TEST_STRING, TEST_STRING,
            PreferenceType.STRING, true);
    private final List<Preference> preferences = Collections.singletonList(hidden);

    @Autowired
    private PreferenceApiService preferenceApiService;

    @Autowired
    private PreferenceManager mockPreferenceManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadHiddenPreferenceForSettingsReader() {
        doReturn(Optional.of(hidden)).when(mockPreferenceManager).load(TEST_STRING);

        assertThat(preferenceApiService.load(TEST_STRING)).isEqualTo(hidden);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadHiddenPreferenceForUser() {
        doReturn(Optional.of(hidden)).when(mockPreferenceManager).load(TEST_STRING);

        assertThrows(AccessDeniedException.class, () -> preferenceApiService.load(TEST_STRING));
    }

    @Test
    @WithMockUser
    public void shouldLoadVisiblePreferenceForUser() {
        doReturn(Optional.of(visible)).when(mockPreferenceManager).load(TEST_STRING);

        assertThat(preferenceApiService.load(TEST_STRING)).isEqualTo(visible);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyUpdateForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> preferenceApiService.update(preferences));
        verify(mockPreferenceManager, never()).update(preferences);
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldUpdateForAdmin() {
        doReturn(preferences).when(mockPreferenceManager).update(preferences);

        assertThat(preferenceApiService.update(preferences)).isEqualTo(preferences);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyDeleteForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> preferenceApiService.delete(TEST_STRING));
        verify(mockPreferenceManager, never()).delete(TEST_STRING);
    }
}
