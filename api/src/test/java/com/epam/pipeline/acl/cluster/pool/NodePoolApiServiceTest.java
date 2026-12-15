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

import com.epam.pipeline.controller.vo.cluster.pool.CapacityReservationRequest;
import com.epam.pipeline.controller.vo.cluster.pool.NodePoolFilterVO;
import com.epam.pipeline.controller.vo.cluster.pool.NodePoolVO;
import com.epam.pipeline.controller.vo.cluster.pool.NodeScheduleVO;
import com.epam.pipeline.entity.AbstractSecuredEntity;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationType;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.manager.cluster.pool.NodePoolManager;
import com.epam.pipeline.security.acl.AclPermission;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.cluster.pool.NodePoolCreatorUtils;
import com.epam.pipeline.test.creator.cluster.pool.NodeScheduleCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.time.DayOfWeek;
import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;

public class NodePoolApiServiceTest extends AbstractAclTest {

    private static final String NODE_POOL_MANAGER_ROLE = "NODE_POOL_MANAGER";
    private static final String CLUSTER_READER_ROLE = "CLUSTER_READER";
    private static final int READ_MASK = 1;
    private static final int WRITE_MASK = 2;

    private final NodePool pool = NodePoolCreatorUtils.getPoolWithoutSchedule();

    @Autowired
    private NodePoolApiService nodePoolApiService;

    @Autowired
    private NodePoolManager mockNodePoolManager;

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldCreateAnyPoolForAnAdministrator() {
        doReturn(pool).when(mockNodePoolManager).create(any(NodePoolVO.class));

        assertThat(nodePoolApiService.create(new NodePoolVO())).isEqualTo(pool);
    }

    @Test
    @WithMockUser(roles = RUN_ADMIN_ROLE)
    public void shouldCreateAnyPoolForARunAdministrator() {
        doReturn(pool).when(mockNodePoolManager).create(any(NodePoolVO.class));

        assertThat(nodePoolApiService.create(new NodePoolVO())).isEqualTo(pool);
    }

    @Test
    @WithMockUser(roles = NODE_POOL_MANAGER_ROLE)
    public void shouldCreateAReservationBackedPoolForANodePoolManager() {
        doReturn(pool).when(mockNodePoolManager).create(any(NodePoolVO.class));

        assertThat(nodePoolApiService.create(reservationPoolVO(CapacityReservationType.FUTURE_DATED)))
                .isEqualTo(pool);
    }

    @Test
    @WithMockUser(roles = NODE_POOL_MANAGER_ROLE)
    public void shouldCreateACapacityBlockBackedPoolForANodePoolManager() {
        doReturn(pool).when(mockNodePoolManager).create(any(NodePoolVO.class));

        assertThat(nodePoolApiService.create(reservationPoolVO(CapacityReservationType.CAPACITY_BLOCK)))
                .isEqualTo(pool);
    }

    @Test
    @WithMockUser(roles = NODE_POOL_MANAGER_ROLE)
    public void shouldDenyANodePoolManagerAPoolThatNoReservationBacks() {
        assertThrows(AccessDeniedException.class, () -> nodePoolApiService.create(new NodePoolVO()));
    }

    @Test
    @WithMockUser
    public void shouldDenyAnOrdinaryUserAReservationBackedPool() {
        assertThrows(AccessDeniedException.class,
            () -> nodePoolApiService.create(reservationPoolVO(CapacityReservationType.FUTURE_DATED)));
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldMaskALoadedPoolWithTheGrantOfTheCaller() {
        final NodePool granted = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(granted, AclPermission.READ);
        mockAuthUser(SIMPLE_USER);
        doReturn(granted).when(mockNodePoolManager).load(ID);

        assertThat(nodePoolApiService.load(ID).getMask()).isEqualTo(READ_MASK);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldMaskEveryListedPoolWithTheGrantOfTheCaller() {
        final NodePool granted = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        final NodePool denied = poolOwnedBy(ID_2, ANOTHER_SIMPLE_USER);
        initAclEntity(granted, AclPermission.READ);
        initAclEntity(denied);
        mockAuthUser(SIMPLE_USER);
        doReturn(mutableListOf(granted, denied)).when(mockNodePoolManager).loadAll(false);

        final List<NodePool> pools = nodePoolApiService.loadAll(false);

        assertThat(pools).containsExactly(granted);
        assertThat(pools.get(0).getMask()).isEqualTo(READ_MASK);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldMaskEveryFilteredPoolWithTheGrantOfTheCaller() {
        final NodePool granted = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(granted, AclPermission.READ);
        mockAuthUser(SIMPLE_USER);
        doReturn(mutableListOf(granted)).when(mockNodePoolManager).filter(any(NodePoolFilterVO.class));

        final List<NodePool> pools = nodePoolApiService.filter(new NodePoolFilterVO());

        assertThat(pools).containsExactly(granted);
        assertThat(pools.get(0).getMask()).isEqualTo(READ_MASK);
    }

    /**
     * The update a schedule travels in, as the GUI sends it: a WRITE grant is the whole check for both, since the
     * schedule has no permissions of its own to ask about.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldMaskAnUpdatedPoolWithTheGrantOfTheCaller() {
        final NodePool granted = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(granted, AclPermission.WRITE);
        mockAuthUser(SIMPLE_USER);
        doReturn(granted).when(mockNodePoolManager).update(anyLong(), any(NodePoolVO.class));

        assertThat(nodePoolApiService.update(ID, scheduledPoolVO()).getMask()).isEqualTo(WRITE_MASK);
    }

    /**
     * A pool's schedule travels in the pool's own request, so WRITE on the pool is the whole check for it - and
     * a caller without WRITE cannot update the pool at all, schedule or not.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyAnUpdateToACallerWhoMayOnlyReadThePool() {
        final NodePool granted = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(granted, AclPermission.READ);
        mockAuthUser(SIMPLE_USER);

        assertThrows(AccessDeniedException.class, () -> nodePoolApiService.update(ID, scheduledPoolVO()));
    }

    @Test
    @WithMockUser(roles = RUN_ADMIN_ROLE)
    public void shouldMaskAPoolWithEveryPermissionForARunAdministrator() {
        final NodePool unshared = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(unshared);
        doReturn(unshared).when(mockNodePoolManager).load(ID);

        assertThat(nodePoolApiService.load(ID).getMask())
                .isEqualTo(AbstractSecuredEntity.ALL_PERMISSIONS_MASK);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = CLUSTER_READER_ROLE)
    public void shouldMaskAPoolWithReadAloneForAClusterReader() {
        final NodePool unshared = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(unshared);
        mockAuthUser(SIMPLE_USER);
        doReturn(unshared).when(mockNodePoolManager).load(ID);

        assertThat(nodePoolApiService.load(ID).getMask()).isEqualTo(READ_MASK);
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldFindAnyPoolByNameOrIdForAnAdministrator() {
        doReturn(pool).when(mockNodePoolManager).loadByNameOrId(pool.getName());

        assertThat(nodePoolApiService.findByNameOrId(pool.getName())).isEqualTo(pool);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldMaskAPoolFoundByNameOrIdWithTheGrantOfTheCaller() {
        final NodePool granted = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(granted, AclPermission.READ);
        mockAuthUser(SIMPLE_USER);
        doReturn(granted).when(mockNodePoolManager).loadByNameOrId(granted.getName());

        assertThat(nodePoolApiService.findByNameOrId(granted.getName()).getMask()).isEqualTo(READ_MASK);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyFindByNameOrIdToACallerWithNoPermissionOnThePool() {
        final NodePool unshared = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(unshared);
        mockAuthUser(SIMPLE_USER);
        doReturn(unshared).when(mockNodePoolManager).loadByNameOrId(unshared.getName());

        assertThrows(AccessDeniedException.class, () -> nodePoolApiService.findByNameOrId(unshared.getName()));
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = CLUSTER_READER_ROLE)
    public void shouldFindAPoolByNameOrIdWithReadAloneForAClusterReader() {
        final NodePool unshared = poolOwnedBy(ID, ANOTHER_SIMPLE_USER);
        initAclEntity(unshared);
        mockAuthUser(SIMPLE_USER);
        doReturn(unshared).when(mockNodePoolManager).loadByNameOrId(unshared.getName());

        assertThat(nodePoolApiService.findByNameOrId(unshared.getName()).getMask()).isEqualTo(READ_MASK);
    }

    private static NodePool poolOwnedBy(final Long id, final String owner) {
        final NodePool pool = NodePoolCreatorUtils.getPoolWithoutSchedule(id);
        pool.setOwner(owner);
        return pool;
    }

    private static NodePoolVO scheduledPoolVO() {
        final NodePoolVO vo = new NodePoolVO();
        final NodeScheduleVO schedule = new NodeScheduleVO();
        schedule.setScheduleEntries(Collections.singletonList(NodeScheduleCreatorUtils.createScheduleEntry(
                DayOfWeek.MONDAY, NodeScheduleCreatorUtils.TEN_AM,
                DayOfWeek.FRIDAY, NodeScheduleCreatorUtils.SIX_PM)));
        vo.setSchedule(schedule);
        return vo;
    }

    private static NodePoolVO reservationPoolVO(final CapacityReservationType type) {
        final NodePoolVO vo = new NodePoolVO();
        final CapacityReservationRequest request = new CapacityReservationRequest();
        request.setReservationType(type);
        vo.setCapacityReservationRequest(request);
        return vo;
    }
}
