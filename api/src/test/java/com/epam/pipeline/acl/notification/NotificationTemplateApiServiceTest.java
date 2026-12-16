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

import com.epam.pipeline.entity.notification.NotificationTemplate;
import com.epam.pipeline.manager.notification.NotificationTemplateApiService;
import com.epam.pipeline.manager.notification.NotificationTemplateManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.notification.NotificationCreatorUtils.getNotificationTemplate;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ContextConfiguration(classes = NotificationTemplateApiService.class)
public class NotificationTemplateApiServiceTest extends AbstractAclTest {

    private final NotificationTemplate template = getNotificationTemplate();
    private final List<NotificationTemplate> templates = Collections.singletonList(template);

    @Autowired
    private NotificationTemplateApiService notificationTemplateApiService;

    @Autowired
    private NotificationTemplateManager mockNotificationTemplateManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllForSettingsReader() {
        doReturn(templates).when(mockNotificationTemplateManager).loadAll();

        assertThat(notificationTemplateApiService.loadAll()).isEqualTo(templates);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadAllForUser() {
        assertThrows(AccessDeniedException.class, () -> notificationTemplateApiService.loadAll());
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadForSettingsReader() {
        doReturn(template).when(mockNotificationTemplateManager).load(ID);

        assertThat(notificationTemplateApiService.load(ID)).isEqualTo(template);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyCreateForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> notificationTemplateApiService.create(template));
        verify(mockNotificationTemplateManager, never()).create(template);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyDeleteForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> notificationTemplateApiService.delete(ID));
        verify(mockNotificationTemplateManager, never()).delete(ID);
    }
}
