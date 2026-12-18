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

package com.epam.pipeline.manager.cluster.capacityreservation;

import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservation;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationPolicy;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationPolicyAction;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationStatus;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.user.Role;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.user.UserManager;
import com.epam.pipeline.utils.condition.FieldType;
import com.epam.pipeline.utils.condition.evaluation.BooleanFieldEvaluationStrategy;
import com.epam.pipeline.utils.condition.evaluation.ConditionExpressionEvaluator;
import com.epam.pipeline.utils.condition.evaluation.EntityConditionEvaluationStrategy;
import com.epam.pipeline.utils.condition.evaluation.EnumFieldEvaluationStrategy;
import com.epam.pipeline.utils.condition.evaluation.NumericFieldEvaluationStrategy;
import com.epam.pipeline.utils.condition.evaluation.StringFieldEvaluationStrategy;
import com.epam.pipeline.utils.condition.evaluation.UserAuthoritiesFieldEvaluationStrategy;
import com.epam.pipeline.utils.condition.field.CapacityReservationField;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Decides whether a capacity reservation request may proceed without a human.
 *
 * <p>One request needs no policy at all: one that inherits the approval of the reservation it replaces
 * ({@code originId}). One an administrator makes needs no policy either, once
 * {@code cluster.capacity.reservation.policies.admin.autoapprove} is turned on - off by default, as a
 * defense against an administrator approving a reservation by mistake. Every other request is put to the
 * policies in the {@code cluster.capacity.reservation.policies} preference, each a condition over the
 * request's {@link com.epam.pipeline.utils.condition.field.CapacityReservationField}s:
 * <ul>
 *   <li>{@link CapacityReservationPolicyAction#DENY} matches - the request is refused, and the node pool it would
 *       have backed is not created. A {@code DENY} match wins whatever order the policies are listed in.</li>
 *   <li>{@link CapacityReservationPolicyAction#AUTO_APPROVE} matches and no {@code DENY} does - the request goes
 *       straight to {@link CapacityReservationStatus#APPROVED}.</li>
 *   <li>nothing matches - the request waits for an administrator at
 *       {@link CapacityReservationStatus#REQUIRED_APPROVE}.</li>
 * </ul>
 *
 * <p>A policy's {@code exclude} expression is evaluated after its {@code statement} and takes a request back out of
 * the policy, so "every long commitment, except the ones this group asks for" is one policy rather than two.
 *
 * <p>An approval records why on the reservation - inherited, an administrator's own request, or the policy that
 * granted it - so the notification and the GUI can say what it rests on. A denial records nothing at all: it throws,
 * and neither the reservation nor its pool is created.
 *
 * <p>A {@code FUTURE_DATED} reservation with fallback candidates is decided as all of them together, once, right
 * here - never re-evaluated later when the state machine switches between them.
 */
@Service
@Slf4j
public class CapacityReservationApprovalService {

    private final MessageHelper messageHelper;
    private final ConditionExpressionEvaluator<CapacityReservation> evaluator;
    private final PreferenceManager preferenceManager;
    private final AuthManager authManager;

    @Autowired
    @Lazy
    private CapacityReservationService reservationService;

    @Autowired
    public CapacityReservationApprovalService(final MessageHelper messageHelper,
                                             final PreferenceManager preferenceManager,
                                             final AuthManager authManager,
                                             final UserManager userManager) {
        this.messageHelper = messageHelper;
        this.preferenceManager = preferenceManager;
        this.authManager = authManager;
        this.evaluator = new ConditionExpressionEvaluator<>(buildRegistry(username -> {
            if (username == null) {
                return Collections.emptySet();
            }
            final PipelineUser user = userManager.loadUserByName(username);
            if (user == null) {
                return Collections.emptySet();
            }
            return Stream.concat(
                    Optional.ofNullable(user.getGroups()).map(Collection::stream).orElseGet(Stream::empty),
                    ListUtils.emptyIfNull(user.getRoles()).stream().map(Role::getName)
            ).collect(Collectors.toList());
        }));
    }

    /**
     * Decides whether this request, and every one of its fallback candidates, may proceed without a
     * human. A candidate denied by policy fails the whole reservation; one needing approval but not
     * denied leaves the whole reservation waiting for an admin, even if other candidates would
     * auto-approve on their own.
     *
     * @param reservation the request to decide, including its (not yet persisted) fallback candidates
     * @return {@link CapacityReservationStatus#APPROVED} when every candidate may proceed without a
     *         human, {@link CapacityReservationStatus#REQUIRED_APPROVE} when at least one must wait for
     *         one
     */
    public CapacityReservationStatus evaluate(final CapacityReservation reservation) {
        if (inheritsApproval(reservation)) {
            log.debug("Capacity reservation for node pool {} inherits the approval of reservation {}",
                    reservation.getNodePoolId(), reservation.getOriginId());
            reservation.setStatusReason(messageHelper.getMessage(
                    MessageConstants.INFO_CAPACITY_RESERVATION_APPROVAL_INHERITED, reservation.getOriginId()));
            return CapacityReservationStatus.APPROVED;
        }

        if (authManager.isAdmin() && !needToApplyPoliciesToAdmins()) {
            log.debug("Capacity reservation for node pool {} auto-approved: requester is an administrator",
                    reservation.getNodePoolId());
            reservation.setStatusReason(messageHelper.getMessage(
                    MessageConstants.INFO_CAPACITY_RESERVATION_APPROVED_AS_ADMIN));
            return CapacityReservationStatus.APPROVED;
        }

        final List<CapacityReservationPolicy> policies = ListUtils.emptyIfNull(
                preferenceManager.getPreference(SystemPreferences.CLUSTER_CAPACITY_RESERVATION_POLICIES));
        final List<CapacityReservation> candidates = candidatesOf(reservation);

        final Optional<CapacityReservation> denied = candidates.stream()
                .filter(candidate -> matchesAny(policies, CapacityReservationPolicyAction.DENY, candidate))
                .findFirst();
        if (denied.isPresent()) {
            throw new IllegalArgumentException(messageHelper.getMessage(
                    MessageConstants.ERROR_CAPACITY_RESERVATION_DENIED_BY_POLICY,
                    denied.get().getCandidate().getInstanceCount(), denied.get().getCandidate().getInstanceType()));
        }

        final boolean everyCandidateAutoApproved = candidates.stream()
                .allMatch(candidate -> matchesAny(policies, CapacityReservationPolicyAction.AUTO_APPROVE, candidate));
        if (everyCandidateAutoApproved) {
            reservation.setStatusReason(messageHelper.getMessage(
                    MessageConstants.INFO_CAPACITY_RESERVATION_APPROVED_BY_POLICY));
            return CapacityReservationStatus.APPROVED;
        }
        return CapacityReservationStatus.REQUIRED_APPROVE;
    }

    /**
     * The reservation itself plus one throwaway copy per fallback, with {@code candidate} swapped to that
     * fallback - all a policy ever reads, so no policy needs to change to keep applying to every candidate.
     *
     * @param reservation the request being decided
     * @return the reservation, followed by one copy per fallback candidate
     */
    private List<CapacityReservation> candidatesOf(final CapacityReservation reservation) {
        final List<CapacityReservation> candidates = new ArrayList<>();
        candidates.add(reservation);
        ListUtils.emptyIfNull(reservation.getFallbackCandidates()).forEach(fallback ->
                candidates.add(reservation.toBuilder()
                        .candidate(fallback)
                        .build()));
        return candidates;
    }

    /**
     * Whether this request may reuse the approval of the request it retries: only from a {@code FAILED}
     * original, and only when nothing material changed.
     */
    private boolean inheritsApproval(final CapacityReservation reservation) {
        return Optional.ofNullable(reservation.getOriginId())
                .flatMap(reservationService::find)
                .filter(origin -> CapacityReservationStatus.FAILED == origin.getStatus())
                .filter(origin -> sameEssentials(origin, reservation))
                .isPresent();
    }

    /**
     * Whether an administrator's own request is still put to the policies rather than auto-approved, per
     * {@code cluster.capacity.reservation.policies.admin.autoapprove} - off by default, so this is {@code true}
     * unless that preference has been turned on.
     */
    private boolean needToApplyPoliciesToAdmins() {
        return !Optional.ofNullable(
            preferenceManager.getPreference(SystemPreferences.CLUSTER_CAPACITY_RESERVATION_POLICIES_ADMIN_AUTO_APPROVE)
        ).orElse(false);
    }

    private boolean sameEssentials(final CapacityReservation origin, final CapacityReservation retry) {
        return Objects.equals(origin.getCandidate(), retry.getCandidate())
                && Objects.equals(origin.getFallbackCandidates(), retry.getFallbackCandidates())
                && isNoLongerThanOrigin(origin.getCommitmentDuration(), retry.getCommitmentDuration())
                && Objects.equals(origin.getReservationType(), retry.getReservationType())
                && Objects.equals(origin.getCloudProvider(), retry.getCloudProvider())
                && Objects.equals(origin.getRegionId(), retry.getRegionId())
                && Objects.equals(origin.getOwner(), retry.getOwner());
    }

    /**
     * A retry that asks for no more than the origin was approved for is not a bigger ask, so it may reuse that
     * approval. Only a retry that asks for a longer duration needs a new decision.
     */
    private static boolean isNoLongerThanOrigin(final Long originDuration, final Long retryDuration) {
        return originDuration != null && retryDuration != null && retryDuration <= originDuration;
    }

    private boolean matchesAny(final List<CapacityReservationPolicy> policies,
                               final CapacityReservationPolicyAction action,
                               final CapacityReservation reservation) {
        return policies.stream()
                .filter(policy -> action == policy.getAction())
                .anyMatch(policy -> matches(policy, reservation));
    }

    private boolean matches(final CapacityReservationPolicy policy, final CapacityReservation reservation) {
        final LocalDateTime now = DateUtils.nowUTC();
        if (!evaluator.evaluate(policy.getStatement(), reservation, now)) {
            return false;
        }
        if (Objects.nonNull(policy.getExclude())
                && evaluator.evaluate(policy.getExclude(), reservation, now)) {
            log.debug("Capacity reservation for node pool {} matched a {} policy but was excluded from it",
                    reservation.getNodePoolId(), policy.getAction());
            return false;
        }
        log.debug("Capacity reservation for node pool {} matched a {} policy",
                reservation.getNodePoolId(), policy.getAction());
        return true;
    }

    private static Map<String, EntityConditionEvaluationStrategy<CapacityReservation>> buildRegistry(
            final Function<String, Collection<String>> authoritiesResolver) {
        final Map<String, EntityConditionEvaluationStrategy<CapacityReservation>> registry = new HashMap<>();
        for (final CapacityReservationField field : CapacityReservationField.values()) {
            final EntityConditionEvaluationStrategy<CapacityReservation> strategy =
                    strategyFor(field, authoritiesResolver);
            field.getDisplayNames().forEach(name -> registry.put(name, strategy));
        }
        return registry;
    }

    private static EntityConditionEvaluationStrategy<CapacityReservation> strategyFor(
            final CapacityReservationField field,
            final Function<String, Collection<String>> authoritiesResolver) {
        final FieldType type = field.getType();
        switch (type) {
            case STRING:
                return new StringFieldEvaluationStrategy<>(field);
            case NUMERIC:
                return new NumericFieldEvaluationStrategy<>(field);
            case BOOLEAN:
                return new BooleanFieldEvaluationStrategy<>(field);
            case ENUM:
                return new EnumFieldEvaluationStrategy<>(field);
            case USER_AUTHORITIES:
                return new UserAuthoritiesFieldEvaluationStrategy<>(field, authoritiesResolver);
            default:
                throw new IllegalStateException("Unsupported capacity reservation field type " + type);
        }
    }
}
