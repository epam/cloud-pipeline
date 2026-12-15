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

package com.epam.pipeline.manager.cluster.pool;

import com.epam.pipeline.controller.vo.cluster.pool.NodePoolVO;
import com.epam.pipeline.controller.vo.cluster.pool.NodeScheduleVO;
import com.epam.pipeline.dao.cluster.pool.NodePoolDao;
import com.epam.pipeline.dao.cluster.pool.NodeScheduleDao;
import com.epam.pipeline.entity.cluster.PriceType;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.cluster.pool.NodeSchedule;
import com.epam.pipeline.entity.cluster.pool.ScheduleEntry;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.manager.AbstractManagerTest;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.mapper.cluster.pool.NodePoolMapper;
import com.epam.pipeline.test.creator.cluster.pool.NodeScheduleCreatorUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.epam.pipeline.test.creator.cluster.pool.NodeScheduleCreatorUtils.SIX_PM;
import static com.epam.pipeline.test.creator.cluster.pool.NodeScheduleCreatorUtils.TEN_AM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;

/**
 * The schedule a pool follows is written by the pool's own request, and lives and dies with the pool - it has no
 * owner and no other entity refers to it, so the permissions to change the pool are the permissions to change it.
 */
@Transactional
public class NodePoolScheduleTest extends AbstractManagerTest {

    private static final long REGION_ID = 1L;
    private static final String REGION_CODE = "eu-central-1";
    private static final String INSTANCE_TYPE = "m5.large";
    private static final int INSTANCE_DISK = 50;
    private static final String OWNER = "pool-owner";
    private static final String POOL_NAME = "scheduled pool";
    private static final String OTHER_POOL_NAME = "another scheduled pool";
    private static final int RESIZED_COUNT = 3;

    @Autowired
    private NodePoolManager poolManager;

    @Autowired
    private NodePoolDao poolDao;

    @Autowired
    private NodeScheduleDao scheduleDao;

    @Autowired
    private NodePoolMapper poolMapper;

    @MockBean
    private CloudRegionManager regionManager;

    @MockBean
    private InstanceOfferManager instanceOfferManager;

    @BeforeEach
    public void setUp() {
        final AwsRegion region = new AwsRegion();
        region.setId(REGION_ID);
        region.setRegionCode(REGION_CODE);
        when(regionManager.load(any())).thenReturn((AbstractCloudRegion) region);
        when(instanceOfferManager.isPriceTypeAllowed(any())).thenReturn(true);
        when(instanceOfferManager.isToolInstanceAllowed(any(), any(), anyBoolean())).thenReturn(true);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldCreateTheScheduleThePoolRequestCarries() {
        final NodePoolVO vo = pool(POOL_NAME);
        vo.setSchedule(schedule(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));

        final NodePool created = poolManager.create(vo);

        final NodeSchedule schedule = scheduleOf(created.getId());
        assertThat(schedule.getName()).isEqualTo(NodeScheduleCreatorUtils.SCHEDULE_NAME);
        assertThat(schedule.getScheduleEntries())
                .containsExactly(entry(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
        assertThat(scheduleDao.find(schedule.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRewriteThePoolsOwnScheduleInPlace() {
        final NodePool created = createScheduledPool(POOL_NAME);
        final Long scheduleId = scheduleOf(created.getId()).getId();

        final NodePoolVO update = pool(POOL_NAME);
        update.setSchedule(schedule(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY));
        poolManager.update(created.getId(), update);

        final NodeSchedule schedule = scheduleOf(created.getId());
        assertThat(schedule.getId()).isEqualTo(scheduleId);
        assertThat(schedule.getScheduleEntries())
                .containsExactly(entry(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY));
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAddAScheduleToAPoolThatHasNone() {
        final NodePool created = poolManager.create(pool(POOL_NAME));
        assertThat(created.getSchedule()).isNull();

        final NodePoolVO update = pool(POOL_NAME);
        update.setSchedule(schedule(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
        poolManager.update(created.getId(), update);

        assertThat(scheduleOf(created.getId()).getScheduleEntries())
                .containsExactly(entry(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRemoveTheScheduleAPoolStopsFollowing() {
        final NodePool created = createScheduledPool(POOL_NAME);
        final Long scheduleId = scheduleOf(created.getId()).getId();

        poolManager.update(created.getId(), pool(POOL_NAME));

        assertThat(loadPool(created.getId()).getSchedule()).isNull();
        assertThat(scheduleDao.find(scheduleId)).isEmpty();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRemoveTheScheduleOfADeletedPool() {
        final NodePool created = createScheduledPool(POOL_NAME);
        final Long scheduleId = scheduleOf(created.getId()).getId();

        poolManager.delete(created.getId(), false);

        assertThat(poolDao.find(created.getId())).isEmpty();
        assertThat(scheduleDao.find(scheduleId)).isEmpty();
    }

    /**
     * The one thing that keeps a pool's request away from another pool's schedule: which schedule is written
     * comes from the pool as it stands, so an id in the request is ignored rather than followed.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldIgnoreTheScheduleIdTheRequestCarries() {
        final NodePool target = createScheduledPool(POOL_NAME);
        final NodePool other = createScheduledPool(OTHER_POOL_NAME);
        final Long otherScheduleId = scheduleOf(other.getId()).getId();

        final NodePoolVO update = pool(POOL_NAME);
        final NodeScheduleVO schedule = schedule(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY);
        schedule.setId(otherScheduleId);
        update.setSchedule(schedule);
        poolManager.update(target.getId(), update);

        assertThat(scheduleOf(target.getId()).getId()).isNotEqualTo(otherScheduleId);
        assertThat(scheduleOf(other.getId()).getScheduleEntries())
                .containsExactly(entry(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
    }

    /**
     * The resize {@code PoolAutoscaler} performs: a pool is read out through the mapper, its count changed, and
     * saved back. The schedule has to survive that, which is why the mapper carries it.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldKeepTheScheduleOfAPoolReadOutAndSavedBack() {
        final NodePool created = createScheduledPool(POOL_NAME);
        final Long scheduleId = scheduleOf(created.getId()).getId();

        final NodePoolVO resize = poolMapper.toVO(loadPool(created.getId()));
        resize.setCount(RESIZED_COUNT);
        poolManager.update(created.getId(), resize);

        assertThat(loadPool(created.getId()).getCount()).isEqualTo(RESIZED_COUNT);
        assertThat(scheduleOf(created.getId()).getId()).isEqualTo(scheduleId);
        assertThat(scheduleOf(created.getId()).getScheduleEntries())
                .containsExactly(entry(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
        assertThat(scheduleDao.find(scheduleId)).isPresent();
    }

    private NodePool createScheduledPool(final String name) {
        final NodePoolVO vo = pool(name);
        vo.setSchedule(schedule(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
        return poolManager.create(vo);
    }

    private NodeSchedule scheduleOf(final Long poolId) {
        return Optional.ofNullable(loadPool(poolId).getSchedule()).orElseThrow(AssertionError::new);
    }

    private NodePool loadPool(final Long poolId) {
        return poolDao.find(poolId).orElseThrow(AssertionError::new);
    }

    private static NodeScheduleVO schedule(final DayOfWeek from, final DayOfWeek to) {
        final NodeScheduleVO vo = new NodeScheduleVO();
        vo.setName(NodeScheduleCreatorUtils.SCHEDULE_NAME);
        vo.setScheduleEntries(entries(from, to));
        return vo;
    }

    private static List<ScheduleEntry> entries(final DayOfWeek from, final DayOfWeek to) {
        return Collections.singletonList(entry(from, to));
    }

    private static ScheduleEntry entry(final DayOfWeek from, final DayOfWeek to) {
        return NodeScheduleCreatorUtils.createScheduleEntry(from, TEN_AM, to, SIX_PM);
    }

    private static NodePoolVO pool(final String name) {
        final NodePoolVO vo = new NodePoolVO();
        vo.setName(name);
        vo.setRegionId(REGION_ID);
        vo.setInstanceType(INSTANCE_TYPE);
        vo.setInstanceDisk(INSTANCE_DISK);
        vo.setPriceType(PriceType.ON_DEMAND);
        vo.setCount(1);
        vo.setPoolType(NodePoolType.STANDARD);
        return vo;
    }
}
