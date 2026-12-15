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

package com.epam.pipeline.acl.log;

import com.epam.pipeline.entity.log.LogFilter;
import com.epam.pipeline.entity.log.LogPagination;
import com.epam.pipeline.entity.log.LogRequest;
import com.epam.pipeline.manager.log.LogManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

public class LogApiServiceTest extends AbstractAclTest {

    private final LogFilter filter = new LogFilter();
    private final LogPagination pagination = LogPagination.builder().build();

    @Autowired
    private LogApiService logApiService;

    @Autowired
    private LogManager mockLogManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldFilterForSettingsReader() {
        doReturn(pagination).when(mockLogManager).filter(filter);

        assertThat(logApiService.filter(filter)).isEqualTo(pagination);
    }

    @Test
    @WithMockUser
    public void shouldDenyFilterForUser() {
        assertThrows(AccessDeniedException.class, () -> logApiService.filter(filter));
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldGetFiltersForSettingsReader() {
        doReturn(filter).when(mockLogManager).getFilters();

        assertThat(logApiService.getFilters()).isEqualTo(filter);
    }

    @Test
    @WithMockUser
    public void shouldDenyGetFiltersForUser() {
        assertThrows(AccessDeniedException.class, () -> logApiService.getFilters());
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyGroupForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> logApiService.group(new LogRequest()));
    }
}
