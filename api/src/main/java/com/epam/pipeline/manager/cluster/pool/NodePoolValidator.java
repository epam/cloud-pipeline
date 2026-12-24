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
import com.epam.pipeline.controller.vo.cluster.capacityreservation.CapacityBlockOfferingRequest;
import com.epam.pipeline.controller.vo.cluster.pool.CapacityReservationRequest;
import com.epam.pipeline.controller.vo.cluster.pool.NodePoolVO;
import com.epam.pipeline.dao.cluster.pool.NodePoolDao;
import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.InstanceImage;
import com.epam.pipeline.entity.cluster.InstanceOffer;
import com.epam.pipeline.entity.cluster.PriceType;
import com.epam.pipeline.entity.docker.ToolVersion;
import com.epam.pipeline.entity.docker.ToolVersionAttributes;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockOffering;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservation;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationType;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec.PodAssignSelector;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec.PodAssignTolerance;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cloud.aws.capacityreservation.AwsCapacityReservationService;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.capacityreservation.CapacityReservationCloudFacade;
import com.epam.pipeline.manager.pipeline.ToolManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.pipeline.ToolUtils;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.utils.DoubleUtils;
import com.epam.pipeline.utils.InstanceTypePatternMatcher;
import com.epam.pipeline.vo.CapacitySpecification;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

import java.util.Comparator;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class NodePoolValidator {

    private static final String MAX_SIZE_FIELD = "max size";
    private static final String MIN_SIZE_FIELD = "min size";
    private static final String SCALE_STEP_FIELD = "scale step";
    private static final String UP_THRESHOLD_FIELD = "scale up threshold";
    private static final String DOWN_THRESHOLD_FIELD = "scale down threshold";
    private static final double HUNDRED_PERCENT = 100.0;
    private static final String WINDOWS = "windows";

    private static final int MIN_RESERVATION_LEAD_DAYS = AwsCapacityReservationService.MINIMUM_LEAD_DAYS;
    private static final int MAX_RESERVATION_LEAD_DAYS = 120;
    private static final long MIN_RESERVATION_COMMITMENT_SECONDS = 14 * 24 * 3600L;
    private static final int MIN_RESERVATION_VCPUS = 32;
    private static final long SECONDS_PER_HOUR = 3600L;

    private static final Set<String> SUPPORTED_INSTANCE_PLATFORMS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("Linux/UNIX", "Red Hat Enterprise Linux", "SUSE Linux")));

    private final MessageHelper messageHelper;
    private final CloudRegionManager regionManager;
    private final InstanceOfferManager instanceOfferManager;
    private final ToolManager toolManager;
    private final CloudFacade cloudFacade;
    private final PreferenceManager preferenceManager;
    private final CapacityReservationCloudFacade reservationCloudFacade;
    private final NodePoolDao poolDao;
    private final AuthManager authManager;

    /**
     * Validates a pool, including the reservation it asks for if any. For a {@code CAPACITY_BLOCK} reservation
     * this also corrects it: {@link #applyCapacityBlockOffering} overwrites the {@code CapacityReservationRequest}
     * object {@code vo} carries with what the named offering actually reports, so a caller must expect the
     * request it passed in to come back changed, not just accepted or rejected.
     */
    public void validate(final NodePoolVO vo) {
        Assert.notNull(vo.getRegionId(),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_MISSING_REGION));
        regionManager.load(vo.getRegionId());

        Assert.notNull(vo.getPriceType(),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_MISSING_PRICE_TYPE));
        Assert.isTrue(instanceOfferManager.isPriceTypeAllowed(vo.getPriceType().getLiteral()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_PRICE_TYPE_NOT_ALLOWED,
                        vo.getPriceType()));

        Assert.isTrue(StringUtils.isNotBlank(vo.getInstanceType()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_MISSING_INSTANCE_TYPE));
        Assert.isTrue(instanceOfferManager.isToolInstanceAllowed(vo.getInstanceType(), vo.getRegionId(),
                PriceType.SPOT.equals(vo.getPriceType())),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_INSTANCE_TYPE_NOT_ALLOWED,
                        vo.getInstanceType()));

        Assert.isTrue(vo.getInstanceDisk() > 0,
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_INVALID_DISK_SIZE));

        Assert.notNull(vo.getPoolType(),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_MISSING_POOL_TYPE));

        validateName(vo);

        Assert.isTrue(vo.getCount() >= 0,
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_INVALID_COUNT));

        Optional.ofNullable(vo.getDockerImages())
                .ifPresent(images -> images.forEach(this::validatePoolImage));

        validateInstanceImage(vo.getRegionId(), vo.getInstanceImage());

        if (vo.isAutoscaled()) {
            Assert.isTrue(NodePoolType.SHAREABLE_NODE != vo.getPoolType(), messageHelper.getMessage(
                    MessageConstants.ERROR_NODE_POOL_SHAREABLE_AUTOSCALING_NOT_SUPPORTED));
            validateAutoscalingParams(vo);
        }
        Optional.ofNullable(vo.getCapacityReservationRequest())
                .ifPresent(request -> validateCapacityReservation(vo, request));
    }

    /**
     * A blank or absent name is not checked here - {@link NodePoolManager} normalises it to {@code null} before
     * this runs, and the unique index on {@code node_pool.name} lets any number of pools carry that. A pool may
     * always keep its own name on an update: {@code vo.getId()} is {@code null} during a create and the pool's
     * own id during an update, so the clash this looks for always excludes the pool being saved.
     */
    private void validateName(final NodePoolVO vo) {
        final String name = vo.getName();
        if (name == null) {
            return;
        }
        final Optional<NodePool> clash = poolDao.findByName(name)
                .filter(pool -> !Objects.equals(pool.getId(), vo.getId()));
        Assert.isTrue(!clash.isPresent(), messageHelper.getMessage(
                MessageConstants.ERROR_NODE_POOL_NAME_NOT_UNIQUE,
                name, clash.map(NodePool::getId).orElse(null)));
    }

    /**
     * Refuses a request that chooses the node selector of a shareable pool's launch configuration unless an
     * administrator is making it.
     *
     * <p>Left alone, a pool is given {@code pool_id} with its own id - the label every node of a pool is created
     * with. An administrator may pin something else, which may equally name one of the pool's own
     * {@code kubeLabels}, written onto its nodes beside {@code pool_id}, or a label the pool does not add at all
     * and so place its runs outside the pool. Nothing can distinguish the two, so launching onto a pool with a
     * pinned selector takes the privilege to be placed by a selector the platform did not set
     * ({@code PipelineLauncher}): pinning one narrows the pool to administrators and holders of
     * {@link com.epam.pipeline.entity.user.DefaultRoles#ROLE_ADVANCED_RUN_POLICY_MANAGER} however the pool's own
     * permissions read.
     *
     * <p>That role grants nothing here. It is a launch-time privilege - being placed by an unusual selector - and
     * says nothing about who may configure a pool.
     *
     * <p><b>The pool's tolerations are an administrator's on the same terms.</b> A run on the pool is placed by
     * the pool's whole {@code kubeAssignPolicy}, tolerations included, so whatever is set here lets every run on
     * the pool - whoever launched it, however ordinary their rights - onto nodes tainted against ordinary work.
     * Placing a run by a toleration the platform did not set is the launch-time privilege above, and letting a
     * pool hand that to its users is the configuration-time equivalent.
     *
     * <p>Echoing back what the pool already has is free, which is what the pool form does whenever its
     * launch-configuration field was edited: it sends the whole JSON, selector and tolerations included.
     * <b>Any other change is an administrator's, including removing one</b> - dropping a pinned selector hands
     * the pool back to every user who may launch onto it, so it is as much the administrator's decision as
     * pinning it was. A create, and an update turning a pool into a shareable one, start from the default
     * selector and no tolerations, so naming either there is a change like any other.
     *
     * <p>One selector nobody may pin, administrators included: {@code pool_id} carrying some <b>other</b> pool's
     * id. Downstream that is indistinguishable from the selector the platform writes itself, so
     * {@code PipelineLauncher} accepts it and every user launching onto this pool is placed on that other pool's
     * nodes - with this pool's filters applied and the other pool's never asked. A pool's own id is the only
     * value {@code pool_id} may carry here.
     *
     * @param current the launch configuration the pool already has, or {@code null} on a create and on an update
     *                that turns a pool into a shareable one
     */
    public void validateLaunchConfigPolicy(final NodePoolVO vo, final NodePoolLaunchConfig current) {
        validateAssignPolicyChange(vo.getLaunchConfig(), current, vo.getId());
    }

    /**
     * Refuses a request that drops a pool's launch configuration altogether, taking a pinned selector with it,
     * unless an administrator is making it.
     *
     * <p>A pool leaving {@code SHAREABLE_NODE} loses its launch configuration - no other type has one - so the
     * selector and the tolerations go with it. For a pool on the default selector and no tolerations that costs
     * nothing, the same {@code pool_id} being written again the moment it turns shareable once more; otherwise it
     * is a removal like any other, and must not become a way around {@link #validateLaunchConfigPolicy} by
     * turning a pool standard and straight back.
     *
     * @param poolId of the pool being changed, which the selector it falls back to carries
     */
    public void validateLaunchConfigDropped(final NodePoolLaunchConfig current, final Long poolId) {
        validateAssignPolicyChange(null, current, poolId);
    }

    private void validateAssignPolicyChange(final NodePoolLaunchConfig requested,
                                            final NodePoolLaunchConfig current,
                                            final Long poolId) {
        final PodAssignSelector requestedSelector = effectiveSelector(requested, poolId);
        if (Objects.equals(requestedSelector, effectiveSelector(current, poolId))
                && Objects.equals(tolerancesOf(requested), tolerancesOf(current))) {
            return;
        }
        Assert.isTrue(authManager.isAdmin(),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_ASSIGN_POLICY_NOT_ALLOWED));
        validateNoForeignPoolId(requestedSelector, poolId);
    }

    /**
     * The tolerations a launch configuration will be stored with, an absent list and an empty one counting alike.
     *
     * <p>Unlike the selector these have no default to fall back on - nothing fills them in - so a pool carries
     * exactly what was configured on it, and a pool left alone carries none. They are guarded for the same reason
     * the selector is: a run on the pool is placed by the pool's whole {@code kubeAssignPolicy}, so tolerations
     * set here let every run on the pool, whoever launched it, onto nodes that are tainted against ordinary work.
     */
    private static List<PodAssignTolerance> tolerancesOf(final NodePoolLaunchConfig config) {
        return Optional.ofNullable(config)
                .map(NodePoolLaunchConfig::getKubeAssignPolicy)
                .map(RunContainerSpec::getTolerances)
                .orElseGet(Collections::emptyList);
    }

    /**
     * The selector a launch configuration will end up stored with: its own, or the pool's {@code pool_id} where
     * it names none, since {@link NodePoolLaunchConfigBuilder} fills that in.
     *
     * <p>Comparing the effective selectors, rather than the raw ones, is what makes "has the selector changed?"
     * the question being asked. A request that replaces the launch configuration while naming no selector is not
     * removing anything from a pool on the default {@code pool_id} - the same value is written straight back -
     * but it <b>is</b> removing a pinned one, and only the effective form tells those apart. A {@code null}
     * {@code current} is a create, or a pool turning shareable, where the default is likewise what it starts
     * from.
     */
    private static PodAssignSelector effectiveSelector(final NodePoolLaunchConfig config, final Long poolId) {
        return Optional.ofNullable(selectorOf(config))
                .orElseGet(() -> PodAssignSelector.builder()
                        .label(KubernetesConstants.NODE_POOL_ID_LABEL)
                        .value(String.valueOf(poolId))
                        .build());
    }

    /**
     * A {@code pool_id} selector may only ever carry the id of the pool it belongs to - see
     * {@link #validateLaunchConfigPolicy}. Refused for everyone, an administrator included, because what it
     * builds is not a pool an administrator may configure but a pool whose runs silently go somewhere else.
     */
    private void validateNoForeignPoolId(final PodAssignSelector requested, final Long poolId) {
        if (requested == null || !KubernetesConstants.NODE_POOL_ID_LABEL.equals(requested.getLabel())) {
            return;
        }
        Assert.isTrue(Objects.equals(requested.getValue(), String.valueOf(poolId)), messageHelper.getMessage(
                MessageConstants.ERROR_NODE_POOL_SELECTOR_FOREIGN_POOL,
                KubernetesConstants.NODE_POOL_ID_LABEL, requested.getValue(), poolId));
    }

    /**
     * The selector a launch configuration will actually be stored with, or {@code null} where it names none.
     *
     * <p>A selector whose value is blank counts as none, exactly as {@code NodePoolLaunchConfigBuilder} treats
     * it - it overwrites such a selector with the pool's own {@code pool_id} - so the two agree on what a
     * request has really asked for and no one is refused a change that would not have happened.
     */
    private static PodAssignSelector selectorOf(final NodePoolLaunchConfig config) {
        return Optional.ofNullable(config)
                .map(NodePoolLaunchConfig::getKubeAssignPolicy)
                .map(RunContainerSpec::getSelector)
                .filter(selector -> StringUtils.isNotBlank(selector.getValue()))
                .orElse(null);
    }

    @SuppressWarnings("deprecation")
    public void validateReservationPoolUpdate(final NodePool existing, final NodePoolVO vo) {
        validateUnchanged(existing, "count", existing.getCount(), vo.getCount());
        validateUnchanged(existing, "price type", existing.getPriceType(), vo.getPriceType());
        Assert.isTrue(!vo.isAutoscaled(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_AUTOSCALING_NOT_SUPPORTED));
        validateNoSchedule(vo);
        if (StringUtils.isNotBlank(vo.getInstanceImage())) {
            validateUnchanged(existing, "instance image", existing.getInstanceImage(), vo.getInstanceImage());
        }
        if (vo.getAmiConfiguration() != null) {
            validateUnchanged(existing, "launch configuration", existing.getAmiConfiguration(),
                    vo.getAmiConfiguration());
        }
    }

    /**
     * A pool backed by a capacity reservation follows the reservation's own window, so it takes no schedule.
     */
    private void validateNoSchedule(final NodePoolVO vo) {
        Assert.isNull(vo.getSchedule(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_SCHEDULE_NOT_SUPPORTED));
    }

    private void validateUnchanged(final NodePool pool, final String field, final Object current,
                                   final Object requested) {
        Assert.isTrue(Objects.equals(current, requested),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_POOL_IMMUTABLE,
                        pool.getId(), field));
    }

    private void validateCapacityReservation(final NodePoolVO vo, final CapacityReservationRequest request) {
        final CloudProvider provider = regionManager.load(vo.getRegionId()).getProvider();
        Assert.isTrue(reservationCloudFacade.isSupported(provider),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_PROVIDER_NOT_SUPPORTED,
                        provider));
        Assert.isTrue(!PriceType.SPOT.equals(vo.getPriceType()),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_SPOT_NOT_SUPPORTED));
        Assert.isTrue(!vo.isAutoscaled(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_AUTOSCALING_NOT_SUPPORTED));
        validateNoSchedule(vo);

        final CapacityReservationType type = request.getReservationType();
        Assert.notNull(type,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_TYPE_REQUIRED));

        Assert.isTrue(vo.getCount() >= 1,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_INSTANCE_COUNT_INVALID));

        if (CapacityReservationType.CAPACITY_BLOCK == type) {
            Assert.isTrue(CollectionUtils.isEmpty(request.getFallbackCandidates()),
                    messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_FALLBACK_NOT_SUPPORTED,
                            type));
            // cheap, local checks first: validateCapacityBlockPurchase's offering re-search is a live AWS call
            validateReservationInstance(vo, request);
            validateCapacityBlockPurchase(vo, request);
        } else {
            Assert.isTrue(CapacityReservationType.FUTURE_DATED == type,
                    messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_TYPE_NOT_SUPPORTED, type));
            validateReservationSize(vo);
            validateReservationWindow(request);
            validateReservationInstance(vo, request);
            validateFallbackCandidates(vo, request);
        }
    }

    /**
     * A capacity block names an exact offering, not a window to search - but nothing stops a caller from naming a
     * real offering alongside fabricated dates, since the purchase itself ({@link AwsCapacityReservationService
     * #purchaseCapacityBlock}) takes only the offering id and never checks them. So there is no size or lead-time
     * policy to apply here - those are {@link CapacityReservationType#FUTURE_DATED}'s own - only enough null-safety
     * to search for the offering at all. The named offering is then loaded fresh from the provider in
     * {@link #applyCapacityBlockOffering}, which fails the request if it cannot be found, and otherwise
     * overwrites the claimed window and duration with what that offering actually reports.
     */
    private void validateCapacityBlockPurchase(final NodePoolVO vo, final CapacityReservationRequest request) {
        Assert.isTrue(StringUtils.isNotBlank(request.getCapacityBlockOfferingId()),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_OFFERING_ID_REQUIRED));
        Assert.isTrue(Objects.nonNull(request.getRequestedStartDate())
                        && Objects.nonNull(request.getRequestedEndDate()),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_DATES_REQUIRED,
                        request.getReservationType()));
        Assert.isTrue(Objects.nonNull(request.getCommitmentDuration()),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_DURATION_INVALID));
        applyCapacityBlockOffering(vo, request);
    }

    private void applyCapacityBlockOffering(final NodePoolVO vo, final CapacityReservationRequest request) {
        final Optional<CapacityBlockOffering> found = findOffering(vo, request);
        Assert.isTrue(found.isPresent(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_OFFERING_MISMATCH,
                        request.getCapacityBlockOfferingId(), vo.getCount(), vo.getInstanceType(),
                        request.getRequestedStartDate(), request.getRequestedEndDate()));
        final CapacityBlockOffering offering = found.get();
        Assert.isTrue(request.getCapacityBlockOfferingId().equals(offering.getOfferingId()),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_OFFERING_MISMATCH,
                        request.getCapacityBlockOfferingId(), vo.getCount(), vo.getInstanceType(),
                        request.getRequestedStartDate(), request.getRequestedEndDate()));
        request.setRequestedStartDate(offering.getStartDate());
        request.setRequestedEndDate(offering.getEndDate());
        request.setCommitmentDuration(offering.getCapacityDurationHours() * SECONDS_PER_HOUR);
    }

    private Optional<CapacityBlockOffering> findOffering(final NodePoolVO vo,
                                                         final CapacityReservationRequest request) {
        final int durationHours = Math.toIntExact(
                Duration.ofSeconds(request.getCommitmentDuration()).toHours());
        final AbstractCloudRegion region = regionManager.load(vo.getRegionId());
        final CapacitySpecification candidate = CapacitySpecification.builder()
                .instanceType(vo.getInstanceType())
                .instanceCount(vo.getCount())
                .build();
        final CapacityBlockOfferingRequest search = CapacityBlockOfferingRequest.builder()
                .regionId(vo.getRegionId())
                .candidates(Collections.singletonList(candidate))
                .startDateRange(request.getRequestedStartDate())
                .endDateRange(request.getRequestedEndDate())
                .capacityDurationHours(durationHours)
                .build();
        return reservationCloudFacade.listCapacityBlockOfferings(region, search, candidate).stream()
                .filter(offering -> request.getCapacityBlockOfferingId().equals(offering.getOfferingId()))
                .findAny();
    }

    private void validateReservationSize(final NodePoolVO vo) {
        validateReservationSize(instanceOfferManager.findOffer(vo.getInstanceType(), vo.getRegionId()),
                vo.getInstanceType(), vo.getCount(), vo.getRegionId(), false);
    }

    /**
     * The main instance type tolerates a missing catalogue entry - {@code findOffer} filters to Linux,
     * on-demand, shared tenancy, so a RHEL or SUSE reservation's own entry would never match it even
     * though the instance type is genuinely offered - and simply skips the vCPU floor in that case. A
     * fallback candidate has no such excuse: {@code requireOffer} fails it outright instead, since
     * nothing can size or compare a candidate the catalogue cannot describe at all.
     */
    private void validateReservationSize(final Optional<InstanceOffer> offer, final String instanceType,
                                         final int count, final Long regionId, final boolean requireOffer) {
        Assert.isTrue(!requireOffer || offer.isPresent(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_INSTANCE_TYPE_NOT_FOUND,
                        instanceType, regionId));
        offer.map(InstanceOffer::getVCPU)
                .filter(vcpus -> vcpus > 0)
                .ifPresent(vcpus -> Assert.isTrue((long) vcpus * count >= MIN_RESERVATION_VCPUS,
                        messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_TOO_FEW_VCPUS,
                                count, instanceType, vcpus, MIN_RESERVATION_VCPUS)));
    }

    private void validateReservationInstance(final NodePoolVO vo, final CapacityReservationRequest request) {
        final String platform = StringUtils.defaultIfBlank(request.getInstancePlatform(),
                CapacityReservation.DEFAULT_INSTANCE_PLATFORM);
        Assert.isTrue(SUPPORTED_INSTANCE_PLATFORMS.contains(platform),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_PLATFORM_NOT_SUPPORTED,
                        platform));
        validateInstanceFamily(vo.getInstanceType(), request.getReservationType());
    }

    private void validateInstanceFamily(final String instanceType, final CapacityReservationType type) {
        final String pattern = supportedInstanceTypePattern(type);
        Assert.isTrue(InstanceTypePatternMatcher.matches(instanceType, pattern),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_FAMILY_NOT_SUPPORTED,
                        instanceType, type, pattern));
    }

    private String supportedInstanceTypePattern(final CapacityReservationType type) {
        return preferenceManager.getPreference(SystemPreferences.CLUSTER_CAPACITY_RESERVATION_INSTANCE_FAMILIES)
                .get(type);
    }

    /**
     * Validates each fallback candidate the same way the main one is - family pattern, vCPU floor - and
     * caps the list length. Duplicates are not rejected here; {@code CapacityReservationService#build}
     * merges them silently instead.
     *
     * <p>Unlike the main instance type, a fallback candidate must already have a price catalogue entry:
     * {@link #validateReservationSize} silently skips the vCPU floor when none exists, and
     * {@code CapacityReservationService#buildFallbackCandidates} sorts an uncatalogued candidate last
     * rather than failing - both too lenient for a candidate nobody can size or compare.
     */
    private void validateFallbackCandidates(final NodePoolVO vo, final CapacityReservationRequest request) {
        final List<CapacitySpecification> fallbacks = request.getFallbackCandidates();
        if (CollectionUtils.isEmpty(fallbacks)) {
            return;
        }
        final int maxFallbacks = preferenceManager.getPreference(
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_FALLBACK_CANDIDATES_MAX_COUNT);
        Assert.isTrue(maxFallbacks == -1 || fallbacks.size() <= maxFallbacks,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_FALLBACK_CANDIDATES_EXCEEDS_LIMIT,
                        fallbacks.size(), maxFallbacks));
        fallbacks.forEach(candidate -> {
            Assert.isTrue(StringUtils.isNotBlank(candidate.getInstanceType()),
                    messageHelper.getMessage(
                            MessageConstants.ERROR_CAPACITY_RESERVATION_FALLBACK_INSTANCE_TYPE_REQUIRED));
            Assert.isTrue(candidate.getInstanceCount() != null && candidate.getInstanceCount() >= 1,
                    messageHelper.getMessage(
                            MessageConstants.ERROR_CAPACITY_RESERVATION_FALLBACK_INSTANCE_COUNT_REQUIRED));
            final Optional<InstanceOffer> offer =
                    instanceOfferManager.findOffer(candidate.getInstanceType(), vo.getRegionId());
            validateReservationSize(offer, candidate.getInstanceType(), candidate.getInstanceCount(),
                    vo.getRegionId(), true);
            validateInstanceFamily(candidate.getInstanceType(), request.getReservationType());
        });
    }

    private void validateReservationWindow(final CapacityReservationRequest request) {
        final LocalDateTime start = request.getRequestedStartDate();
        final LocalDateTime end = request.getRequestedEndDate();
        Assert.isTrue(Objects.nonNull(start) && Objects.nonNull(end),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_DATES_REQUIRED,
                        request.getReservationType()));
        Assert.isTrue(start.isAfter(DateUtils.nowUTC()),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_START_DATE_IN_PAST,
                        start));
        Assert.isTrue(end.isAfter(start),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_WINDOW_INVALID,
                        end, start));

        final Long duration = request.getCommitmentDuration();
        Assert.isTrue(Objects.nonNull(duration) && duration > 0,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_DURATION_INVALID));
        Assert.isTrue(!start.plusSeconds(duration).isAfter(end),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_WINDOW_TOO_NARROW,
                        start, end, duration, Duration.ofSeconds(duration).toDays()));

        validateProviderLimits(start, duration);
    }

    private void validateProviderLimits(final LocalDateTime start, final long duration) {
        final long leadDays = Duration.between(DateUtils.nowUTC(), start).toDays();
        Assert.isTrue(leadDays >= MIN_RESERVATION_LEAD_DAYS && leadDays <= MAX_RESERVATION_LEAD_DAYS,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_LEAD_TIME_INVALID,
                        start, MIN_RESERVATION_LEAD_DAYS, MAX_RESERVATION_LEAD_DAYS));

        Assert.isTrue(duration >= MIN_RESERVATION_COMMITMENT_SECONDS,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_RESERVATION_COMMITMENT_TOO_SHORT,
                        duration, Duration.ofSeconds(duration).toDays(), MIN_RESERVATION_COMMITMENT_SECONDS,
                        Duration.ofSeconds(MIN_RESERVATION_COMMITMENT_SECONDS).toDays()));
    }

    private void validateInstanceImage(final Long regionId, final String instanceImage) {
        final boolean isWindowsInstanceImage = Optional.ofNullable(instanceImage)
            .filter(StringUtils::isNotBlank)
            .map(image -> cloudFacade.getInstanceImageDescription(regionId, image))
            .map(InstanceImage::getPlatform)
            .filter(WINDOWS::equalsIgnoreCase)
            .isPresent();
        Assert.isTrue(!isWindowsInstanceImage,
                      messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_WIN_INSTANCES_ARE_NOT_ALLOWED));
    }

    /**
     * A launch configuration given for a pool. Its image has to be one a pool may launch, and on AWS its zone and
     * subnet ones its region's networks configure.
     */
    public void validateAmiConfiguration(final Long regionId, final AMIConfiguration configuration) {
        if (configuration == null) {
            return;
        }
        validateInstanceImage(regionId, configuration.getAmi());
        final AbstractCloudRegion region = regionManager.load(regionId);
        if (CloudProvider.AWS != region.getProvider()) {
            return;
        }
        final String regionCode = region.getRegionCode();
        final Map<String, String> networks = allowedNetworks(regionCode);
        if (networks.isEmpty()) {
            return;
        }
        final String zone = configuration.getAvailabilityZone();
        if (StringUtils.isNotBlank(zone)) {
            Assert.isTrue(networks.containsKey(zone),
                    messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_ZONE_NOT_CONFIGURED,
                            zone, regionCode, networks.keySet()));
        }
        final String subnet = configuration.getSubnet();
        if (StringUtils.isBlank(subnet)) {
            return;
        }
        if (StringUtils.isBlank(zone)) {
            Assert.isTrue(networks.containsValue(subnet),
                    messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_SUBNET_NOT_IN_NETWORKS,
                            subnet, regionCode, networks.values()));
            return;
        }
        Assert.isTrue(subnet.equals(networks.get(zone)),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_SUBNET_NOT_CONFIGURED,
                        subnet, regionCode, zone, networks.get(zone)));
    }

    private void validatePoolImage(final String image) {
        final boolean poolContainsWindowsImages = Optional.of(toolManager.loadByNameOrId(image))
            .map(tool -> toolManager.loadToolVersionAttributes(tool.getId(), ToolUtils.getImageTag(tool.getImage())))
            .map(ToolVersionAttributes::getAttributes)
            .map(ToolVersion::getPlatform)
            .filter(WINDOWS::equalsIgnoreCase)
            .isPresent();
        Assert.isTrue(!poolContainsWindowsImages,
                      messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_WIN_TOOLS_ARE_NOT_ALLOWED));
    }

    private void validateAutoscalingParams(final NodePoolVO vo) {
        validatePositiveInt(vo.getMaxSize(), MAX_SIZE_FIELD);
        validatePositiveInt(vo.getMinSize(), MIN_SIZE_FIELD);
        validatePositiveInt(vo.getScaleStep(), SCALE_STEP_FIELD);
        validateFieldIsLessThanOnOther(Integer::compare, vo.getMinSize(), MIN_SIZE_FIELD,
                vo.getMaxSize(), MAX_SIZE_FIELD);
        validatePercentValue(vo.getScaleDownThreshold(), DOWN_THRESHOLD_FIELD);
        validatePercentValue(vo.getScaleUpThreshold(), UP_THRESHOLD_FIELD);
        validateFieldIsLessThanOnOther(DoubleUtils::compare, vo.getScaleDownThreshold(), DOWN_THRESHOLD_FIELD,
                vo.getScaleUpThreshold(),  UP_THRESHOLD_FIELD);
    }

    private void validatePercentValue(final Double value, final String fieldName) {
        Assert.isTrue(Objects.nonNull(value) && validPercentValue(value),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_INVALID_PERCENT, fieldName, value));
    }

    private <T> void validateFieldIsLessThanOnOther(final Comparator<T> comparator,
                                                    final T low,
                                                    final String lowName,
                                                    final T up,
                                                    final String upName) {
        Assert.isTrue(comparator.compare(low, up) < 0,
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_FIELDS_COMPARE,
                        lowName, upName, low, up));
    }

    private void validatePositiveInt(final Integer value, final String fieldName) {
        Assert.isTrue(Objects.nonNull(value) && value > 0,
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_POSITIVE_INT_REQUIRED,
                        fieldName, value));
    }

    private boolean validPercentValue(double value) {
        return DoubleUtils.between(0.0, HUNDRED_PERCENT, value);
    }

    private Map<String, String> allowedNetworks(final String regionCode) {
        return Optional.ofNullable(preferenceManager.getPreference(SystemPreferences.CLUSTER_NETWORKS_CONFIG))
                .map(configuration -> configuration.allowedNetworks(regionCode))
                .orElseGet(Collections::emptyMap);
    }
}
