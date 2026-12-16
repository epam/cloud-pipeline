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

package com.epam.pipeline.acl.notification;

import com.epam.pipeline.entity.notification.NotificationSettings;
import com.epam.pipeline.manager.notification.NotificationSettingsApiService;
import com.epam.pipeline.manager.notification.NotificationSettingsManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.notification.NotificationCreatorUtils.getNotificationSettings;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ContextConfiguration(classes = NotificationSettingsApiService.class)
public class NotificationSettingsApiServiceTest extends AbstractAclTest {

    private final NotificationSettings settings = getNotificationSettings();
    private final List<NotificationSettings> settingsList = Collections.singletonList(settings);

    @Autowired
    private NotificationSettingsApiService notificationSettingsApiService;

    @Autowired
    private NotificationSettingsManager mockNotificationSettingsManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllForSettingsReader() {
        doReturn(settingsList).when(mockNotificationSettingsManager).loadAll();

        assertThat(notificationSettingsApiService.loadAll()).isEqualTo(settingsList);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadAllForUser() {
        assertThrows(AccessDeniedException.class, () -> notificationSettingsApiService.loadAll());
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadForSettingsReader() {
        doReturn(settings).when(mockNotificationSettingsManager).load(ID);

        assertThat(notificationSettingsApiService.load(ID)).isEqualTo(settings);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyCreateOrUpdateForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> notificationSettingsApiService.createOrUpdate(settings));
        verify(mockNotificationSettingsManager, never()).createOrUpdate(settings);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyDeleteForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> notificationSettingsApiService.delete(ID));
        verify(mockNotificationSettingsManager, never()).delete(ID);
    }
}
