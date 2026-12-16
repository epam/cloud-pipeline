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

import com.epam.pipeline.controller.vo.SystemNotificationFilterVO;
import com.epam.pipeline.entity.notification.SystemNotification;
import com.epam.pipeline.manager.notification.SystemNotificationApiService;
import com.epam.pipeline.manager.notification.SystemNotificationManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.notification.NotificationCreatorUtils.getSystemNotification;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ContextConfiguration(classes = SystemNotificationApiService.class)
public class SystemNotificationApiServiceTest extends AbstractAclTest {

    private final SystemNotification notification = getSystemNotification();
    private final List<SystemNotification> notifications = Collections.singletonList(notification);
    private final SystemNotificationFilterVO filter = new SystemNotificationFilterVO();

    @Autowired
    private SystemNotificationApiService systemNotificationApiService;

    @Autowired
    private SystemNotificationManager mockSystemNotificationManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllNotificationsForSettingsReader() {
        doReturn(notifications).when(mockSystemNotificationManager).loadAllNotifications();

        assertThat(systemNotificationApiService.loadAllNotifications()).isEqualTo(notifications);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadAllNotificationsForUser() {
        assertThrows(AccessDeniedException.class, () -> systemNotificationApiService.loadAllNotifications());
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadNotificationForSettingsReader() {
        doReturn(notification).when(mockSystemNotificationManager).loadNotification(ID);

        assertThat(systemNotificationApiService.loadNotification(ID)).isEqualTo(notification);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldFilterNotificationsForSettingsReader() {
        doReturn(notifications).when(mockSystemNotificationManager).filterNotifications(filter);

        assertThat(systemNotificationApiService.filterNotifications(filter)).isEqualTo(notifications);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyCreateOrUpdateNotificationForSettingsReader() {
        assertThrows(AccessDeniedException.class,
            () -> systemNotificationApiService.createOrUpdateNotification(notification));
        verify(mockSystemNotificationManager, never()).createOrUpdateNotification(notification);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyDeleteNotificationForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> systemNotificationApiService.deleteNotification(ID));
        verify(mockSystemNotificationManager, never()).deleteNotification(ID);
    }
}
