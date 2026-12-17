/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.acl.cluster.pool;

import com.epam.pipeline.controller.vo.cluster.pool.NodeScheduleVO;
import com.epam.pipeline.entity.cluster.pool.NodeSchedule;
import com.epam.pipeline.manager.cluster.pool.NodeScheduleManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.cluster.pool.NodeScheduleCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.Collections;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;

/**
 * A pool's schedule is written by the pool's own request now, under the pool's own permissions - these endpoints are
 * deprecated. They keep the access they had, which is what this pins: the two administrator roles, and nobody else.
 */
@SuppressWarnings("deprecation")
public class NodeScheduleApiServiceTest extends AbstractAclTest {

    private final NodeSchedule schedule = NodeScheduleCreatorUtils.getWorkDaySchedule();

    @Autowired
    private NodeScheduleApiService nodeScheduleApiService;

    @Autowired
    private NodeScheduleManager mockNodeScheduleManager;

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldWriteAScheduleForAnAdministrator() {
        doReturn(schedule).when(mockNodeScheduleManager).createOrUpdate(any(NodeScheduleVO.class));

        assertThat(nodeScheduleApiService.createOrUpdate(new NodeScheduleVO())).isEqualTo(schedule);
    }

    @Test
    @WithMockUser(roles = RUN_ADMIN_ROLE)
    public void shouldWriteAScheduleForARunAdministrator() {
        doReturn(schedule).when(mockNodeScheduleManager).createOrUpdate(any(NodeScheduleVO.class));

        assertThat(nodeScheduleApiService.createOrUpdate(new NodeScheduleVO())).isEqualTo(schedule);
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReadAndDeleteAScheduleForAnAdministrator() {
        doReturn(schedule).when(mockNodeScheduleManager).load(ID);
        doReturn(Collections.singletonList(schedule)).when(mockNodeScheduleManager).loadAll();
        doReturn(schedule).when(mockNodeScheduleManager).delete(ID);

        assertThat(nodeScheduleApiService.load(ID)).isEqualTo(schedule);
        assertThat(nodeScheduleApiService.loadAll()).containsExactly(schedule);
        assertThat(nodeScheduleApiService.delete(ID)).isEqualTo(schedule);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyEveryOperationToAnOrdinaryUser() {
        mockAuthUser(SIMPLE_USER);

        assertThrows(AccessDeniedException.class,
            () -> nodeScheduleApiService.createOrUpdate(new NodeScheduleVO()));
        assertThrows(AccessDeniedException.class, () -> nodeScheduleApiService.load(ID));
        assertThrows(AccessDeniedException.class, () -> nodeScheduleApiService.loadAll());
        assertThrows(AccessDeniedException.class, () -> nodeScheduleApiService.delete(ID));
    }
}
