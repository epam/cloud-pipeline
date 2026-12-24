/*
 * Copyright 2017-2021 EPAM Systems, Inc. (https://www.epam.com/)
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.manager.cluster.pool;

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.vo.cluster.pool.CapacityReservationRequest;
import com.epam.pipeline.controller.vo.cluster.pool.NodePoolFilterVO;
import com.epam.pipeline.controller.vo.cluster.pool.NodePoolVO;
import com.epam.pipeline.controller.vo.cluster.pool.NodeScheduleVO;
import com.epam.pipeline.dao.cluster.pool.NodePoolDao;
import com.epam.pipeline.entity.AbstractSecuredEntity;
import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.cluster.pool.NodeSchedule;
import com.epam.pipeline.entity.notification.NotificationType;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.cluster.capacityreservation.CapacityReservationService;
import com.epam.pipeline.manager.notification.NotificationManager;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.SecuredEntityManager;
import com.epam.pipeline.manager.security.acl.AclSync;
import com.epam.pipeline.mapper.cluster.pool.NodePoolMapper;
import com.epam.pipeline.vo.CapacitySpecification;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@AclSync
@Service
public class NodePoolManager implements SecuredEntityManager {

    @Autowired
    private NodePoolDao poolDao;

    @Autowired
    private NodePoolMapper poolMapper;

    @Autowired
    private NodePoolValidator validator;

    @Autowired
    private NotificationManager notificationManager;

    @Autowired
    private MessageHelper messageHelper;

    @Autowired
    private KubernetesPoolService kubernetesPoolService;

    @Autowired
    private AuthManager authManager;

    @Autowired
    private CapacityReservationService reservationService;

    @Autowired
    private NodePoolLaunchConfigBuilder launchConfigBuilder;

    @Autowired
    private NodeScheduleManager scheduleManager;

    public List<NodePool> getActivePools() {
        final LocalDateTime timestamp = DateUtils.nowUTC();
        return ListUtils.emptyIfNull(poolDao.loadAll())
                .stream()
                .filter(pool -> pool.isActive(timestamp))
                .collect(Collectors.toList());
    }


    public List<NodePool> loadAll(final boolean loadStatus) {
        final List<NodePool> allPools = poolDao.loadAll();
        return loadStatus && CollectionUtils.isNotEmpty(allPools)
                ? kubernetesPoolService.attachUsage(allPools)
                : allPools;
    }

    public List<NodePool> filter(final NodePoolFilterVO filter) {
        final LocalDateTime timestamp = DateUtils.nowUTC();
        return ListUtils.emptyIfNull(poolDao.loadAll()).stream()
                .filter(pool -> matches(filter.getInstanceType(), pool.getInstanceType()))
                .filter(pool -> matches(filter.getRegionId(), pool.getRegionId()))
                .filter(pool -> matches(filter.getPriceType(), pool.getPriceType()))
                .filter(pool -> matches(filter.getPoolType(), pool.getPoolType()))
                .filter(pool -> matches(filter.getIsCapacityReservation(), pool.isCapacityReservation()))
                .filter(pool -> filter.getActive() == null
                        || filter.getActive() == pool.isActive(timestamp))
                .collect(Collectors.toList());
    }

    private static boolean matches(final Object requested, final Object actual) {
        return requested == null || requested.equals(actual);
    }

    public Optional<NodePool> find(final Long poolId) {
        return poolDao.find(poolId);
    }

    public NodePool load(final Long poolId) {
        return find(poolId)
                .orElseThrow(() -> notFound(poolId));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public NodePool loadForUpdate(final Long poolId) {
        return poolDao.findForUpdate(poolId)
                .orElseThrow(() -> notFound(poolId));
    }

    private IllegalArgumentException notFound(final Long poolId) {
        return new IllegalArgumentException(
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_NOT_FOUND, poolId));
    }

    @Transactional
    public NodePool applyReservationState(final Long poolId, final Consumer<NodePool> change) {
        final NodePool pool = loadForUpdate(poolId);
        change.accept(pool);
        return poolDao.updateReservationState(pool);
    }

    @Transactional
    public NodePool delete(final Long poolId, final boolean force) {
        final NodePool node = loadForUpdate(poolId);
        reservationService.onPoolDeletion(node, force);
        poolDao.delete(poolId);
        notificationManager.removeNotificationTimestamps(poolId, NotificationType.FULL_NODE_POOL);
        deleteReplacedSchedule(scheduleId(node), null);
        return node;
    }

    /**
     * Creates a pool, and - when the request carries one - the capacity reservation backing it.
     */
    @Transactional
    public NodePool create(final NodePoolVO vo) {
        vo.setName(StringUtils.trimToNull(vo.getName()));
        validator.validate(vo);
        vo.setId(poolDao.createId());
        vo.setAmiConfiguration(resolveAmiConfiguration(vo, null));
        vo.setLaunchConfig(resolveLaunchConfig(vo, vo.getPoolType(), null));

        final NodePool nodePool = poolMapper.toEntity(vo);
        nodePool.setSchedule(resolveSchedule(vo, null));
        nodePool.setCreated(DateUtils.nowUTC());
        nodePool.setOwner(authManager.getAuthorizedUser());
        final CapacityReservationRequest request = vo.getCapacityReservationRequest();
        if (request != null) {
            nodePool.setCapacityReservation(true);
            nodePool.setCount(0);
        }
        final NodePool created = poolDao.create(nodePool);
        if (request != null) {
            reservationService.create(buildReservationRequest(request, created, vo));
        }
        return load(created.getId());
    }

    private CapacityReservationRequest buildReservationRequest(final CapacityReservationRequest request,
                                                               final NodePool pool,
                                                               final NodePoolVO vo) {
        return request.toBuilder()
                .nodePoolId(pool.getId())
                .name(pool.getName())
                .regionId(pool.getRegionId())
                .owner(pool.getOwner())
                .candidate(CapacitySpecification.builder()
                        .instanceType(pool.getInstanceType())
                        .instanceCount(vo.getCount())
                        .build())
                .build();
    }

    @Transactional
    public NodePool update(final Long id, final NodePoolVO vo) {
        final NodePool existing = loadForUpdate(id);
        vo.setId(id);
        vo.setName(StringUtils.trimToNull(vo.getName()));
        validator.validate(vo);
        if (existing.isCapacityReservation()) {
            validator.validateReservationPoolUpdate(existing, vo);
        }
        vo.setAmiConfiguration(resolveAmiConfiguration(vo, existing));
        vo.setLaunchConfig(resolveLaunchConfig(vo, vo.getPoolType(), existing.getLaunchConfig()));

        final NodePool updated = poolMapper.toEntity(vo);
        updated.setSchedule(resolveSchedule(vo, existing));
        updated.setOwner(existing.getOwner());
        updated.setCapacityReservation(existing.isCapacityReservation());
        poolDao.update(updated);
        deleteReplacedSchedule(scheduleId(existing), updated.getSchedule());
        return load(id);
    }

    /**
     * The schedule the pool ends up following: the one the request carries, written as the pool's own, and none
     * where the request carries none. Which schedule that is comes from the pool as it stands, never from the
     * request - the id the request's schedule carries is ignored, and no field names one - so a pool's request
     * rewrites that pool's schedule and reaches no other. The permissions to change a schedule are therefore the
     * permissions to change the pool following it, which is also all a schedule has: it has no owner of its own.
     */
    private NodeSchedule resolveSchedule(final NodePoolVO vo, final NodePool existing) {
        final NodeScheduleVO schedule = vo.getSchedule();
        if (schedule == null) {
            return null;
        }
        schedule.setId(scheduleId(existing));
        return scheduleManager.createOrUpdate(schedule);
    }

    /**
     * Removes the schedule the pool has stopped following. A schedule belongs to one pool - it is written by that
     * pool's request and nothing else refers to it - so one the pool has dropped, or that its deletion leaves
     * behind, has nothing left to describe.
     */
    private void deleteReplacedSchedule(final Long previous, final NodeSchedule current) {
        if (previous != null && !previous.equals(scheduleId(current))) {
            scheduleManager.delete(previous);
        }
    }

    private static Long scheduleId(final NodeSchedule schedule) {
        return Optional.ofNullable(schedule).map(NodeSchedule::getId).orElse(null);
    }

    private static Long scheduleId(final NodePool pool) {
        return scheduleId(Optional.ofNullable(pool).map(NodePool::getSchedule).orElse(null));
    }

    /**
     * The launch configuration a pool gets: the one the request sends, otherwise the pool's current one - none for a
     * new pool, whose nodes then launch as the region's {@code amis} rules say. The deprecated {@code instanceImage} is
     * its image when it names none, and an edit of that field changes the image.
     */
    @SuppressWarnings("deprecation")
    private AMIConfiguration resolveAmiConfiguration(final NodePoolVO vo, final NodePool existing) {
        final AMIConfiguration requested = vo.getAmiConfiguration();
        if (requested == null) {
            return existing == null ? null : withImageEdit(existing, vo.getInstanceImage());
        }
        if (StringUtils.isBlank(requested.getAmi()) && StringUtils.isNotBlank(vo.getInstanceImage())) {
            requested.setAmi(vo.getInstanceImage());
        }
        if (existing != null && requested.equals(existing.getAmiConfiguration())) {
            return requested;
        }
        validator.validateAmiConfiguration(vo.getRegionId(), requested);
        return requested;
    }

    @SuppressWarnings("deprecation")
    private static AMIConfiguration withImageEdit(final NodePool existing, final String instanceImage) {
        final AMIConfiguration configuration = existing.getAmiConfiguration();
        if (configuration != null && StringUtils.isNotBlank(instanceImage)
                && !StringUtils.equals(instanceImage, existing.getInstanceImage())) {
            configuration.setAmi(instanceImage);
        }
        return configuration;
    }

    /**
     * How runs divide a node of a shareable pool: the config the request sends; otherwise the pool's current one, or
     * one derived from its instance type. Other pools have none.
     *
     * <p>Changing the node selector within it is an administrator's act, removing one included - see
     * {@link NodePoolValidator#validateLaunchConfigSelector}. A request echoing the pool's own selector changes
     * nothing and is accepted from anyone who may edit the pool; {@link NodePoolLaunchConfigBuilder} then fills in
     * {@code pool_id} only where no selector value survives, so a pinned one is carried through an edit rather
     * than normalised away.
     */
    private NodePoolLaunchConfig resolveLaunchConfig(final NodePoolVO vo,
                                                     final NodePoolType poolType,
                                                     final NodePoolLaunchConfig current) {
        if (NodePoolType.SHAREABLE_NODE != poolType) {
            validator.validateLaunchConfigDropped(current, vo.getId());
            return null;
        }
        if (vo.getLaunchConfig() == null && current != null) {
            return current;
        }
        validator.validateLaunchConfigSelector(vo, current);
        return launchConfigBuilder.build(vo);
    }

    @Override
    public AclClass getSupportedClass() {
        return AclClass.NODE_POOL;
    }

    @Transactional
    @Override
    public AbstractSecuredEntity changeOwner(final Long id, final String owner) {
        final NodePool pool = loadForUpdate(id);
        pool.setOwner(owner);
        return poolDao.updateOwner(pool);
    }

    @Override
    public NodePool loadByNameOrId(final String identifier) {
        return findByNameOrId(identifier)
                .orElseThrow(() -> new IllegalArgumentException(
                        messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_NOT_FOUND, identifier)));
    }

    @Override
    public Integer loadTotalCount() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Collection<? extends AbstractSecuredEntity> loadAllWithParents(final Integer page,
                                                                          final Integer pageSize) {
        throw new UnsupportedOperationException();
    }

    /**
     * A pool is a root-level secured entity - its parent is always {@code null} - so there is no
     * hierarchy to load and this is {@link #load(Long)}. It is how {@code GET /permissions} reaches
     * a pool, which is why the pool's own grant list is readable at all.
     */
    @Override
    public AbstractSecuredEntity loadWithParents(final Long id) {
        return load(id);
    }

    /**
     * A pool by its id when the identifier is all digits, by its name otherwise. An all-digit name is therefore
     * unreachable here - a caller that means a name only (as opposed to either) has to compare
     * {@link NodePool#getName()} against what it asked for.
     */
    private Optional<NodePool> findByNameOrId(final String identifier) {
        if (NumberUtils.isDigits(identifier)) {
            return find(Long.parseLong(identifier));
        }
        return poolDao.findByName(identifier);
    }
}
