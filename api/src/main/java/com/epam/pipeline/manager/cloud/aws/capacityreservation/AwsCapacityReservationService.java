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

package com.epam.pipeline.manager.cloud.aws.capacityreservation;

import com.epam.pipeline.controller.vo.cluster.capacityreservation.CapacityBlockOfferingRequest;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockInstanceTypeInfo;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockOffering;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockResourceType;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservation;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationStatus;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationType;
import com.epam.pipeline.entity.cluster.capacityreservation.CloudCapacityBlockExtension;
import com.epam.pipeline.entity.cluster.capacityreservation.CloudCapacityReservation;
import com.epam.pipeline.entity.cluster.capacityreservation.CloudCapacityReservationState;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.cluster.capacityreservation.cloud.CapacityReservationCloudService;
import com.epam.pipeline.manager.cluster.capacityreservation.cloud.CapacityReservationSubmissionUncertainException;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.vo.CapacitySpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.ApplyCancellationCharges;
import software.amazon.awssdk.services.ec2.model.CancelCapacityReservationRequest;
import software.amazon.awssdk.services.ec2.model.CapacityReservationCancellationQuote;
import software.amazon.awssdk.services.ec2.model.CapacityReservationCommitmentInfo;
import software.amazon.awssdk.services.ec2.model.CapacityReservationDeliveryPreference;
import software.amazon.awssdk.services.ec2.model.CapacityReservationState;
import software.amazon.awssdk.services.ec2.model.CreateCapacityReservationCancellationQuoteRequest;
import software.amazon.awssdk.services.ec2.model.CreateCapacityReservationRequest;
import software.amazon.awssdk.services.ec2.model.DescribeCapacityBlockExtensionOfferingsRequest;
import software.amazon.awssdk.services.ec2.model.DescribeCapacityBlockOfferingsRequest;
import software.amazon.awssdk.services.ec2.model.DescribeCapacityReservationsRequest;
import software.amazon.awssdk.services.ec2.model.DescribeInstanceTypeOfferingsRequest;
import software.amazon.awssdk.services.ec2.model.DescribeInstanceTypesRequest;
import software.amazon.awssdk.services.ec2.model.Ec2Exception;
import software.amazon.awssdk.services.ec2.model.Filter;
import software.amazon.awssdk.services.ec2.model.GpuDeviceInfo;
import software.amazon.awssdk.services.ec2.model.InstanceMatchCriteria;
import software.amazon.awssdk.services.ec2.model.InstanceTypeInfo;
import software.amazon.awssdk.services.ec2.model.InstanceTypeOffering;
import software.amazon.awssdk.services.ec2.model.LocationType;
import software.amazon.awssdk.services.ec2.model.MemoryInfo;
import software.amazon.awssdk.services.ec2.model.PurchaseCapacityBlockExtensionRequest;
import software.amazon.awssdk.services.ec2.model.PurchaseCapacityBlockRequest;
import software.amazon.awssdk.services.ec2.model.ResourceType;
import software.amazon.awssdk.services.ec2.model.Tag;
import software.amazon.awssdk.services.ec2.model.TagSpecification;
import software.amazon.awssdk.services.ec2.model.VCpuInfo;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * AWS implementation of {@link CapacityReservationCloudService}, over the EC2 future-dated
 * and ML capacity block reservation API.
 *
 * <p>What it does in AWS:
 * <ul>
 *   <li><b>Submits</b> a request as a future-dated reservation - {@code InstanceMatchCriteria=targeted},
 *       {@code DeliveryPreference=incremental}, committed for the duration the request names - under a client token
 *       that makes the call idempotent, and tags it with that token and its own id.</li>
 *   <li><b>Buys</b> a capacity block: the exact offering the reservation names, tagged the same way. AWS takes no
 *       idempotency token for this call, so {@link #findByClientToken} and that tag are the only way to tell what
 *       an attempt with a lost reply bought.</li>
 *   <li><b>Searches</b> the capacity block catalogue: the offerings a region sells now, and the instance types it
 *       sells as capacity blocks at all. Neither call commits to anything.</li>
 *   <li><b>Offers zones</b>: those of the region's configured networks that actually offer the instance type - or
 *       every zone that offers it, where the region configures no networks - so a request is only ever made where
 *       AWS could deliver it.</li>
 *   <li><b>Describes</b> a reservation, mapping the EC2 state onto a {@link CloudCapacityReservationState} the
 *       monitor understands and reading back the commitment AWS granted. A reservation created moments ago may not
 *       be visible yet, so while the request is still being assessed a lookup that cannot find it is retried for a
 *       short grace period before it is believed.</li>
 *   <li><b>Cancels</b>: plainly once nothing is committed any more, and through a cancellation quote while the
 *       reservation is scheduled or still inside its commitment. A reservation AWS no longer knows, or an id it
 *       cannot parse, is nothing to cancel. A capacity block is refused, see {@link #cancel}.</li>
 * </ul>
 *
 * <p>The four calls that can lead to capacity being paid for - the zone lookup, the future-dated submission, the
 * capacity block purchase and the lookup by client token - raise
 * {@link CapacityReservationSubmissionUncertainException} instead of reporting a refusal whenever an error leaves
 * the outcome genuinely unknown: throttling, a server-side failure, a reply that never arrived. The caller then
 * retries the same client token rather than paying for a second reservation. A capacity block purchase is the
 * exception: it has no idempotency token, so the caller must first check with {@link #findByClientToken}, see
 * {@link #purchaseCapacityBlock}. A definitive refusal is passed on as it is, including insufficient capacity,
 * which AWS reports with a server-side status but which refuses this configuration rather than failing the call.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AwsCapacityReservationService implements CapacityReservationCloudService {

    static final String CLIENT_TOKEN_TAG = "cp-capacity-reservation-client-token";

    static final String RESERVATION_ID_TAG = "cp-capacity-reservation-id";

    private static final String NAME_TAG = "Name";
    public static final int MINIMUM_LEAD_DAYS = 5;

    public static final String CAPACITY_RESERVATION_SPECIFICATION = "CapacityReservationSpecification";
    static final String INSTANCE_MARKET_OPTIONS = "InstanceMarketOptions";
    static final String MARKET_TYPE = "MarketType";

    private static final int HTTP_SERVER_ERROR = 500;
    private static final Set<CapacityReservationState> ALREADY_RELEASED = Collections.unmodifiableSet(EnumSet.of(
            CapacityReservationState.CANCELLED, CapacityReservationState.CANCELLING,
            CapacityReservationState.EXPIRED, CapacityReservationState.FAILED,
            CapacityReservationState.PAYMENT_FAILED, CapacityReservationState.UNSUPPORTED));
    private static final Set<String> UNKNOWN_RESERVATION_ERROR_CODES = new HashSet<>(Arrays.asList(
            "InvalidCapacityReservationId.NotFound", "InvalidCapacityReservationId.Malformed"));
    static final Duration UNKNOWN_RESERVATION_GRACE_PERIOD = Duration.ofMinutes(5);
    private static final Set<String> INSUFFICIENT_CAPACITY_ERROR_CODES = new HashSet<>(Arrays.asList(
            "InsufficientCapacity", "InsufficientInstanceCapacity", "InsufficientReservedInstanceCapacity"));
    private static final String UNSUPPORTED_INSTANCE_TYPE_ERROR_CODE = "InvalidParameterValue";
    private static final Pattern UNSUPPORTED_INSTANCE_TYPE_MESSAGE_PATTERN = Pattern.compile(
            "^The instance type '[^']+' is not supported for Capacity Blocks in '[^']+'\\.");
    private static final String UNSUPPORTED_ACTION_ERROR_CODE = "InvalidAction";
    private static final Pattern UNSUPPORTED_CR_OFFERING_ACTION_MESSAGE_PATTERN = Pattern.compile(
            "^The action DescribeCapacityBlockOfferings is not valid for this web service.*");

    private static final String SUPPORTED_USAGE_CLASS_FILTER = "supported-usage-class";
    private static final String CAPACITY_BLOCK_USAGE_CLASS = "capacity-block";
    static final int HOURS_PER_DAY = 24;
    static final int ONE_DAY_STEP_MAX_DAYS = 14;
    private static final int SEVEN_DAY_STEP_DAYS = 7;
    static final int SEVEN_DAY_STEP_MAX_DAYS = 182;
    static final int MAX_CAPACITY_BLOCK_INSTANCE_COUNT = 64;
    static final int MAX_CAPACITY_BLOCK_START_DATE_LEAD_WEEKS = 8;
    static final int MIN_EXTENSION_LEAD_HOURS = 1;
    static final int MAX_EXTENSION_LEAD_DAYS = 57;

    private final CloudRegionManager regionManager;
    private final AWSV2EC2ClientProvider clientProvider;
    private final PreferenceManager preferenceManager;

    @Override
    public CloudProvider getProvider() {
        return CloudProvider.AWS;
    }

    @Override
    public Duration getMinimumLead() {
        return Duration.ofDays(MINIMUM_LEAD_DAYS);
    }

    /**
     * A capacity block is a distinct purchasing option in AWS's own terms, not just a capacity reservation: next to
     * {@value CAPACITY_RESERVATION_SPECIFICATION} targeting it, {@code RunInstances} also requires
     * {@value INSTANCE_MARKET_OPTIONS} naming it, or AWS assumes the on-demand market instead, which the instance
     * types sold only as capacity blocks (e.g. the ML GPU families) refuse with
     * {@code InvalidParameterValue: The market type (purchasing) option is not valid}. A plain (non-block)
     * reservation carries no such requirement, so this is added only for {@link CapacityReservation#isCapacityBlock}.
     */
    @Override
    public Map<String, Object> launchSpecification(final CapacityReservation reservation) {
        final Map<String, Object> specification = new HashMap<>();
        specification.put(CAPACITY_RESERVATION_SPECIFICATION,
                Collections.singletonMap("CapacityReservationTarget",
                        Collections.singletonMap("CapacityReservationId", reservation.getCloudReservationId())));
        if (reservation.isCapacityBlock()) {
            specification.put(INSTANCE_MARKET_OPTIONS,
                    Collections.singletonMap(MARKET_TYPE, CAPACITY_BLOCK_USAGE_CLASS));
        }
        return specification;
    }

    @Override
    public List<String> candidateZones(final CapacityReservation reservation) {
        final AwsRegion region = region(reservation);
        final Map<String, String> networks = allowedNetworks(region.getRegionCode());
        final List<String> offered = uncertainOnTransientFailure(reservation, () -> {
            try (Ec2Client client = clientProvider.client(region)) {
                return ListUtils.emptyIfNull(client.describeInstanceTypeOfferings(
                                DescribeInstanceTypeOfferingsRequest.builder()
                                        .locationType(LocationType.AVAILABILITY_ZONE)
                                        .filters(Filter.builder()
                                                .name("instance-type")
                                                .values(reservation.getCandidate().getInstanceType())
                                                .build())
                                        .build())
                                .instanceTypeOfferings()).stream()
                        .map(InstanceTypeOffering::location)
                        .collect(Collectors.toList());
            }
        });
        return offered.stream()
                .filter(zone -> networks.isEmpty() || networks.containsKey(zone))
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    @Override
    public CloudCapacityReservation createFutureDated(final CapacityReservation reservation) {
        final AwsRegion region = region(reservation);
        final CreateCapacityReservationRequest.Builder request = CreateCapacityReservationRequest.builder()
                .instanceType(reservation.getCandidate().getInstanceType())
                .instancePlatform(reservation.getInstancePlatform())
                .instanceCount(reservation.getCandidate().getInstanceCount())
                .instanceMatchCriteria(InstanceMatchCriteria.TARGETED)
                .deliveryPreference(CapacityReservationDeliveryPreference.INCREMENTAL)
                .startDate(toInstant(reservation.getStartDate()))
                .commitmentDuration(reservation.getCommitmentDuration())
                .clientToken(reservation.getClientToken())
                .tagSpecifications(tags(reservation));

        Optional.ofNullable(reservation.getAvailabilityZone())
                .filter(zone -> !zone.isEmpty())
                .ifPresent(request::availabilityZone);

        log.debug("Submitting future-dated capacity reservation {} to AWS in region {} for {} from {}",
                reservation.getId(), region.getRegionCode(), reservation.getCandidate().getInstanceType(),
                reservation.getStartDate());

        return uncertainOnTransientFailure(reservation, () -> {
            try (Ec2Client client = clientProvider.client(region)) {
                return toCloudReservation(client.createCapacityReservation(request.build()).capacityReservation());
            }
        });
    }

    /**
     * Buys the exact offering named on the reservation. There is no window and no zone to pick, because the
     * offering already fixes both.
     *
     * <p>Unlike {@link #createFutureDated}, this AWS call takes no idempotency token. The tag that
     * {@link #tags(CapacityReservation)} puts on the purchase is the only way to tell a lost reply from a
     * purchase that never happened. So a caller must first check with {@link #findByClientToken}, before it
     * calls this method again for the same reservation.
     */
    @Override
    public CloudCapacityReservation purchaseCapacityBlock(final CapacityReservation reservation) {
        final AwsRegion region = region(reservation);
        final PurchaseCapacityBlockRequest request = PurchaseCapacityBlockRequest.builder()
                .capacityBlockOfferingId(reservation.getCapacityBlockOfferingId())
                .instancePlatform(reservation.getInstancePlatform())
                .tagSpecifications(tags(reservation))
                .build();

        log.debug("Purchasing capacity block {} for node pool, offering {}", reservation.getId(),
                reservation.getCapacityBlockOfferingId());

        return uncertainOnTransientFailure(reservation, () -> {
            try (Ec2Client client = clientProvider.client(region)) {
                return toCloudReservation(client.purchaseCapacityBlock(request).capacityReservation());
            }
        });
    }

    @Override
    public CloudCapacityReservation describe(final CapacityReservation reservation) {
        final AwsRegion region = region(reservation);
        try (Ec2Client client = clientProvider.client(region)) {
            final Optional<software.amazon.awssdk.services.ec2.model.CapacityReservation> current =
                    findById(client, reservation.getCloudReservationId());
            if (current.isPresent()) {
                return toCloudReservation(current.get());
            }
            final boolean shouldBeVisible =
                    CapacityReservationStatus.ASSESSING_BY_CLOUD_PROVIDER != reservation.getStatus()
                    || Optional.ofNullable(reservation.getUpdated())
                        .map(updated -> updated.isBefore(DateUtils.nowUTC().minus(UNKNOWN_RESERVATION_GRACE_PERIOD)))
                        .orElse(true);
            Assert.state(
                    shouldBeVisible,
                    String.format("AWS does not show capacity reservation %s in region %s yet; will ask again",
                    reservation.getCloudReservationId(), region.getRegionCode())
            );
            return CloudCapacityReservation.builder()
                    .cloudReservationId(reservation.getCloudReservationId())
                    .state(CloudCapacityReservationState.FAILED)
                    .stateReason(String.format("AWS does not know capacity reservation %s in region %s",
                            reservation.getCloudReservationId(), region.getRegionCode()))
                    .build();
        }
    }

    /**
     * Ends the reservation at AWS. A capacity block is refused right away, because AWS has no cancel call for
     * one and this method could only fail. A caller that may still reach this method for a capacity block, for
     * example automatic cleanup, must check the type itself and not call the method at all. AWS reclaims the
     * block on its own.
     */
    @Override
    public void cancel(final CapacityReservation reservation) {
        Assert.state(CapacityReservationType.CAPACITY_BLOCK != reservation.getReservationType(),
                String.format("Capacity block %s (%s) cannot be cancelled: the cloud provider gives no way to "
                        + "give a purchased capacity block back.",
                        reservation.getId(), reservation.getCloudReservationId()));
        final AwsRegion region = region(reservation);
        try (Ec2Client client = clientProvider.client(region)) {
            final Optional<software.amazon.awssdk.services.ec2.model.CapacityReservation> current =
                    findById(client, reservation.getCloudReservationId());
            if (current.isPresent()) {
                if (ALREADY_RELEASED.contains(current.get().state())) {
                    log.debug("Capacity reservation {} ({}) is already {} at AWS; nothing to cancel",
                            reservation.getId(), reservation.getCloudReservationId(), current.get().stateAsString());
                    return;
                }
                if (requiresCancellationQuote(current.get())) {
                    cancelWithCommitmentWindDown(client, reservation);
                    return;
                }
            }
            cancelPlainly(client, reservation);
        }
    }

    private void cancelPlainly(final Ec2Client client, final CapacityReservation reservation) {
        log.debug("Cancelling capacity reservation {} ({}) at AWS", reservation.getId(),
                reservation.getCloudReservationId());
        try {
            client.cancelCapacityReservation(CancelCapacityReservationRequest.builder()
                    .capacityReservationId(reservation.getCloudReservationId())
                    .build());
        } catch (Ec2Exception e) {
            if (!isUnknownReservation(e)) {
                throw e;
            }
            log.warn("Capacity reservation {} ({}) is unknown to AWS; nothing to cancel",
                    reservation.getId(), reservation.getCloudReservationId());
        }
    }

    private boolean requiresCancellationQuote(
            final software.amazon.awssdk.services.ec2.model.CapacityReservation awsReservation) {
        if (CapacityReservationState.SCHEDULED == awsReservation.state()) {
            return true;
        }
        if (CapacityReservationState.ACTIVE != awsReservation.state()) {
            return false;
        }
        return Optional.ofNullable(awsReservation.commitmentInfo())
                .map(CapacityReservationCommitmentInfo::commitmentEndDate)
                .filter(end -> end.isAfter(Instant.now()))
                .isPresent();
    }

    private void cancelWithCommitmentWindDown(final Ec2Client client, final CapacityReservation reservation) {
        final CapacityReservationCancellationQuote quote = client.createCapacityReservationCancellationQuote(
                        CreateCapacityReservationCancellationQuoteRequest.builder()
                                .capacityReservationId(reservation.getCloudReservationId())
                                .clientToken(cancellationToken(reservation))
                                .build())
                .capacityReservationCancellationQuote();

        log.warn("Capacity reservation {} ({}) is being cancelled inside its commitment duration; accepting the "
                        + "commitment wind-down charge under quote {}", reservation.getId(),
                reservation.getCloudReservationId(), quote.capacityReservationCancellationQuoteId());

        client.cancelCapacityReservation(CancelCapacityReservationRequest.builder()
                .capacityReservationId(reservation.getCloudReservationId())
                .quoteId(quote.capacityReservationCancellationQuoteId())
                .applyCancellationCharges(ApplyCancellationCharges.COMMITMENT_WIND_DOWN)
                .build());
    }

    static String cancellationToken(final CapacityReservation reservation) {
        return String.format("cp-capacity-reservation-cancel-%d-%d", reservation.getId(), reservation.getAttempt());
    }

    private Optional<software.amazon.awssdk.services.ec2.model.CapacityReservation> findById(
            final Ec2Client client, final String cloudReservationId) {
        try {
            return ListUtils.emptyIfNull(client.describeCapacityReservations(
                            DescribeCapacityReservationsRequest.builder()
                                    .capacityReservationIds(cloudReservationId)
                                    .build())
                            .capacityReservations()).stream()
                    .findFirst();
        } catch (Ec2Exception e) {
            if (isUnknownReservation(e)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    @Override
    public Optional<CloudCapacityReservation> findByClientToken(final CapacityReservation reservation,
                                                               final String clientToken) {
        final AwsRegion region = region(reservation);
        return uncertainOnTransientFailure(reservation, () -> {
            try (Ec2Client client = clientProvider.client(region)) {
                return ListUtils.emptyIfNull(client.describeCapacityReservations(
                                DescribeCapacityReservationsRequest.builder()
                                        .filters(Filter.builder()
                                                .name("tag:" + CLIENT_TOKEN_TAG)
                                                .values(clientToken)
                                                .build())
                                        .build())
                                .capacityReservations()).stream()
                        .findFirst()
                        .map(AwsCapacityReservationService::toCloudReservation);
            }
        });
    }

    /**
     * Searches the capacity block offerings AWS sells now. Nothing is paid for or committed to here, so a failed
     * search is reported as it comes. It is not retried as uncertain, the way {@link #createFutureDated} is. Two
     * AWS errors are answered as no offerings instead of failing the search: {@code candidate}'s instance type
     * rejected as unsupported for capacity blocks at all, and the region not supporting capacity blocks for ML in
     * the first place - see {@link #emptyOnUnsupportedOffering}.
     */
    @Override
    public List<CapacityBlockOffering> listCapacityBlockOfferings(final AbstractCloudRegion region,
                                                                  final CapacityBlockOfferingRequest request,
                                                                  final CapacitySpecification candidate) {
        validateCapacityBlockDuration(request.getCapacityDurationHours());
        validateCapacityBlockInstanceCount(candidate.getInstanceCount());
        validateCapacityBlockStartDateRange(request.getStartDateRange());
        final DescribeCapacityBlockOfferingsRequest.Builder awsRequest = DescribeCapacityBlockOfferingsRequest
                .builder()
                .instanceType(candidate.getInstanceType())
                .instanceCount(candidate.getInstanceCount())
                .capacityDurationHours(request.getCapacityDurationHours())
                .startDateRange(toInstant(request.getStartDateRange()));
        Optional.ofNullable(request.getEndDateRange())
                .ifPresent(end -> awsRequest.endDateRange(toInstant(end)));
        return emptyOnUnsupportedOffering(candidate, region, () -> {
            try (Ec2Client client = clientProvider.client((AwsRegion) region)) {
                return client.describeCapacityBlockOfferingsPaginator(awsRequest.build())
                        .capacityBlockOfferings().stream()
                        .map(AwsCapacityReservationService::toCapacityBlockOffering)
                        .collect(Collectors.toList());
            }
        });
    }

    /**
     * Runs a capacity block search, answering as an empty result - rather than letting it fail the search - the
     * two AWS errors that mean there is nothing to find rather than something wrong with the request: this
     * instance type has no capacity blocks at all, or this region does not support the capacity block action in
     * the first place. Either way, a batch of fallback candidates still returns whatever offerings the other
     * candidates have. AWS reports each of the two through its own error code, and each of those codes is also
     * used for unrelated failures, so the error message is what tells a real match from an unrelated one; if AWS
     * ever rewords either message, that match simply stops firing and the search goes back to failing on it,
     * rather than risking a wrong match that swallows an unrelated error.
     */
    private static List<CapacityBlockOffering> emptyOnUnsupportedOffering(
            final CapacitySpecification candidate,
            final AbstractCloudRegion region,
            final Supplier<List<CapacityBlockOffering>> call) {
        try {
            return call.get();
        } catch (Ec2Exception e) {
            if (isUnsupportedCapacityBlockInstanceType(e)) {
                log.debug("No capacity block offerings: instance type {} is not supported for capacity blocks "
                        + "in {}", candidate.getInstanceType(), region.getRegionCode(), e);
                return Collections.emptyList();
            }
            if (isUnsupportedCapacityBlockAction(e)) {
                log.debug("No capacity block offerings: capacity blocks are not supported in {}",
                        region.getRegionCode(), e);
                return Collections.emptyList();
            }
            throw e;
        }
    }

    /**
     * Lists the instance types a region sells as capacity blocks now. Same as
     * {@code aws ec2 describe-instance-types --filters "Name=supported-usage-class,Values=capacity-block"}.
     */
    @Override
    public List<CapacityBlockInstanceTypeInfo> listCapacityBlockInstanceTypes(final AbstractCloudRegion region) {
        final DescribeInstanceTypesRequest awsRequest = DescribeInstanceTypesRequest.builder()
                .filters(Filter.builder()
                        .name(SUPPORTED_USAGE_CLASS_FILTER)
                        .values(CAPACITY_BLOCK_USAGE_CLASS)
                        .build())
                .build();
        try (Ec2Client client = clientProvider.client((AwsRegion) region)) {
            return client.describeInstanceTypesPaginator(awsRequest)
                    .instanceTypes().stream()
                    .map(AwsCapacityReservationService::toCapacityBlockInstanceTypeInfo)
                    .collect(Collectors.toList());
        }
    }

    /**
     * Searches AWS's current offerings to extend a capacity block already purchased. Nothing here is paid for or
     * committed to - a browse failure is reported as it comes, not retried as uncertain the way
     * {@link #purchaseCapacityBlockExtension} is.
     */
    @Override
    public List<CapacityBlockOffering> listCapacityBlockExtensionOfferings(final CapacityReservation reservation,
                                                                            final int durationHours) {
        validateCapacityBlockDuration(durationHours);
        validateExtensionLeadTime(reservation);
        final AwsRegion region = region(reservation);
        final DescribeCapacityBlockExtensionOfferingsRequest request = DescribeCapacityBlockExtensionOfferingsRequest
                .builder()
                .capacityReservationId(reservation.getCloudReservationId())
                .capacityBlockExtensionDurationHours(durationHours)
                .build();
        log.debug("Searching capacity block extension offerings for capacity reservation {} ({}), extended by {}h",
                reservation.getId(), reservation.getCloudReservationId(), durationHours);
        try (Ec2Client client = clientProvider.client(region)) {
            return client.describeCapacityBlockExtensionOfferingsPaginator(request)
                    .capacityBlockExtensionOfferings().stream()
                    .map(AwsCapacityReservationService::toCapacityBlockExtensionOffering)
                    .collect(Collectors.toList());
        }
    }

    /**
     * Buys the exact extension offering named - no window to pick, since the offering already fixed it. Like
     * {@link #purchaseCapacityBlock}, AWS gives this call no idempotency token of its own; unlike it, nothing in
     * this pass retries an uncertain outcome by checking what AWS actually holds first - that is for a caller to
     * add once it needs to.
     */
    @Override
    public CloudCapacityBlockExtension purchaseCapacityBlockExtension(final CapacityReservation reservation,
                                                                        final String extensionOfferingId) {
        final AwsRegion region = region(reservation);
        final PurchaseCapacityBlockExtensionRequest request = PurchaseCapacityBlockExtensionRequest.builder()
                .capacityBlockExtensionOfferingId(extensionOfferingId)
                .capacityReservationId(reservation.getCloudReservationId())
                .build();
        log.debug("Purchasing capacity block extension {} for capacity reservation {} ({})",
                extensionOfferingId, reservation.getId(), reservation.getCloudReservationId());
        return uncertainOnTransientFailure(reservation, () -> {
            try (Ec2Client client = clientProvider.client(region)) {
                return ListUtils.emptyIfNull(client.purchaseCapacityBlockExtension(request)
                                .capacityBlockExtensions()).stream()
                        .findFirst()
                        .map(AwsCapacityReservationService::toCloudCapacityBlockExtension)
                        .orElseThrow(() -> new IllegalStateException(String.format(
                                "AWS reported no result for purchasing extension offering %s for capacity "
                                        + "reservation %s", extensionOfferingId, reservation.getId())));
            }
        });
    }

    static CapacityBlockInstanceTypeInfo toCapacityBlockInstanceTypeInfo(final InstanceTypeInfo info) {
        final GpuDeviceInfo gpu = Optional.ofNullable(info.gpuInfo())
                .map(gpuInfo -> gpuInfo.gpus().stream().findFirst().orElse(null))
                .orElse(null);
        return CapacityBlockInstanceTypeInfo.builder()
                .instanceType(info.instanceTypeAsString())
                .vCPU(Optional.ofNullable(info.vCpuInfo()).map(VCpuInfo::defaultVCpus).orElse(null))
                .memoryInMiB(Optional.ofNullable(info.memoryInfo()).map(MemoryInfo::sizeInMiB).orElse(null))
                .gpuCount(gpu == null ? null : gpu.count())
                .gpuDeviceName(gpu == null ? null : gpu.name())
                .build();
    }

    /**
     * AWS allows a capacity block extension to be requested from {@value #MIN_EXTENSION_LEAD_HOURS}h up to
     * {@value #MAX_EXTENSION_LEAD_DAYS} days before the block's current expiry. Checked here, before a request is
     * built, rather than left for AWS's own refusal to explain.
     */
    static void validateExtensionLeadTime(final CapacityReservation reservation) {
        final LocalDateTime now = DateUtils.nowUTC();
        Assert.isTrue(reservation.getEndDate() != null
                && !now.isBefore(reservation.getEndDate().minusDays(MAX_EXTENSION_LEAD_DAYS))
                && !now.isAfter(reservation.getEndDate().minusHours(MIN_EXTENSION_LEAD_HOURS)),
                String.format("Capacity reservation %s can only be extended between %dh and %dd before it ends; "
                        + "it ends at %s.", reservation.getId(), MIN_EXTENSION_LEAD_HOURS, MAX_EXTENSION_LEAD_DAYS,
                        reservation.getEndDate()));
    }

    /**
     * AWS sells a capacity block only in 1-day steps up to {@value #ONE_DAY_STEP_MAX_DAYS} days, and after that
     * only in 7-day steps up to {@value #SEVEN_DAY_STEP_MAX_DAYS} days. Any other duration is refused. This is
     * checked here, before the request is built, so the user gets a clear message instead of a bare AWS refusal.
     */
    static void validateCapacityBlockDuration(final Integer hours) {
        Assert.isTrue(hours != null && hours % HOURS_PER_DAY == 0 && isValidCapacityBlockDurationDays(
                hours / HOURS_PER_DAY),
                String.format("Capacity block duration must be a whole number of days, in 1-day steps up to %d "
                        + "days or 7-day steps up to %d days; %s hours is neither.",
                        ONE_DAY_STEP_MAX_DAYS, SEVEN_DAY_STEP_MAX_DAYS, hours));
    }

    private static boolean isValidCapacityBlockDurationDays(final int days) {
        if (days >= 1 && days <= ONE_DAY_STEP_MAX_DAYS) {
            return true;
        }
        return days <= SEVEN_DAY_STEP_MAX_DAYS && days % SEVEN_DAY_STEP_DAYS == 0;
    }

    /**
     * AWS sells at most {@value #MAX_CAPACITY_BLOCK_INSTANCE_COUNT} instances in one capacity block offering.
     * This is checked here, before the request is built, so the user gets a clear message instead of a bare AWS
     * refusal.
     */
    static void validateCapacityBlockInstanceCount(final Integer instanceCount) {
        Assert.isTrue(instanceCount != null && instanceCount >= 1
                        && instanceCount <= MAX_CAPACITY_BLOCK_INSTANCE_COUNT,
                String.format("Capacity block instance count must be an integer between 1 and %d; %s is not.",
                        MAX_CAPACITY_BLOCK_INSTANCE_COUNT, instanceCount));
    }

    /**
     * A search must have a start date to look from. AWS sells a capacity block that starts no more than
     * {@value #MAX_CAPACITY_BLOCK_START_DATE_LEAD_WEEKS} weeks from now.
     */
    static void validateCapacityBlockStartDateRange(final LocalDateTime startDateRange) {
        final LocalDateTime latestStartDate = DateUtils.nowUTC().plusWeeks(MAX_CAPACITY_BLOCK_START_DATE_LEAD_WEEKS);
        Assert.isTrue(startDateRange != null && !startDateRange.isAfter(latestStartDate),
                String.format("Capacity block start date must be set, and no more than %d weeks away; %s is not.",
                        MAX_CAPACITY_BLOCK_START_DATE_LEAD_WEEKS, startDateRange));
    }

    static CapacityBlockOffering toCapacityBlockOffering(
            final software.amazon.awssdk.services.ec2.model.CapacityBlockOffering offering) {
        return CapacityBlockOffering.builder()
                .offeringId(offering.capacityBlockOfferingId())
                .resourceType(StringUtils.isNotBlank(offering.ultraserverType())
                        ? CapacityBlockResourceType.ULTRASERVER
                        : CapacityBlockResourceType.INSTANCE)
                .instanceType(offering.instanceType())
                .availabilityZone(offering.availabilityZone())
                .instanceCount(offering.instanceCount())
                .startDate(toLocalDateTime(offering.startDate()))
                .endDate(toLocalDateTime(offering.endDate()))
                .capacityDurationHours(offering.capacityBlockDurationHours())
                .upfrontFeeAmount(StringUtils.isBlank(offering.upfrontFee()) ? null : new BigDecimal(
                        offering.upfrontFee()))
                .upfrontFeeCurrency(offering.currencyCode())
                .tenancy(offering.tenancyAsString())
                .build();
    }

    /**
     * Separates a failure that leaves the outcome open from a definitive refusal.
     */
    private static <T> T uncertainOnTransientFailure(final CapacityReservation reservation,
                                                     final Supplier<T> call) {
        try {
            return call.get();
        } catch (SdkClientException e) {
            throw uncertain(reservation, e);
        } catch (SdkServiceException e) {
            if (e.isThrottlingException()
                    || e.statusCode() >= HTTP_SERVER_ERROR && !isInsufficientCapacity(e)) {
                throw uncertain(reservation, e);
            }
            throw e;
        }
    }

    private static boolean isInsufficientCapacity(final SdkServiceException e) {
        return e instanceof AwsServiceException
                && Optional.ofNullable(((AwsServiceException) e).awsErrorDetails())
                .map(AwsErrorDetails::errorCode)
                .filter(INSUFFICIENT_CAPACITY_ERROR_CODES::contains)
                .isPresent();
    }

    private static boolean isUnknownReservation(final AwsServiceException e) {
        return Optional.ofNullable(e.awsErrorDetails())
                .map(AwsErrorDetails::errorCode)
                .filter(UNKNOWN_RESERVATION_ERROR_CODES::contains)
                .isPresent();
    }

    private static boolean isUnsupportedCapacityBlockInstanceType(final AwsServiceException e) {
        return isErrorMatches(e, UNSUPPORTED_INSTANCE_TYPE_ERROR_CODE, UNSUPPORTED_INSTANCE_TYPE_MESSAGE_PATTERN);
    }

    /**
     * Whether this is AWS refusing the capacity block action itself as unknown to the endpoint - what a region
     * that has not rolled out capacity blocks for ML yet answers every request with, this one included.
     */
    private static boolean isUnsupportedCapacityBlockAction(final AwsServiceException e) {
        return isErrorMatches(e, UNSUPPORTED_ACTION_ERROR_CODE, UNSUPPORTED_CR_OFFERING_ACTION_MESSAGE_PATTERN);
    }

    /**
     * Both {@code errorCode} alone identifies a family of otherwise unrelated AWS failures, so a match also needs
     * {@code messagePattern} against the one AWS sends for this particular failure - not the whole family.
     */
    private static boolean isErrorMatches(final AwsServiceException e, final String errorCode,
                                          final Pattern messagePattern) {
        return Optional.ofNullable(e.awsErrorDetails())
                .filter(details -> errorCode.equals(details.errorCode()))
                .map(AwsErrorDetails::errorMessage)
                .filter(message -> messagePattern.matcher(message).find())
                .isPresent();
    }

    private static CapacityReservationSubmissionUncertainException uncertain(final CapacityReservation reservation,
                                                                             final RuntimeException cause) {
        return new CapacityReservationSubmissionUncertainException(String.format(
                "AWS did not give a definitive answer for capacity reservation %d, will retry: %s",
                reservation.getId(), cause.getMessage()), cause);
    }

    /**
     * The one AWS-state vocabulary mapping in this class, shared by {@link #toCloudReservation} and
     * {@link #toCloudCapacityBlockExtension} alike, so a provider state is interpreted exactly the same way
     * whichever call it came back from.
     */
    static CloudCapacityReservationState toState(final String awsState) {
        if (awsState == null) {
            return CloudCapacityReservationState.PENDING;
        }
        switch (awsState.toLowerCase()) {
            case "active":
            case "payment-succeeded":
                return CloudCapacityReservationState.ACTIVE;
            case "scheduled":
                return CloudCapacityReservationState.SCHEDULED;
            case "assessing":
            case "pending":
            case "payment-pending":
            case "unavailable":
                return CloudCapacityReservationState.PENDING;
            case "delayed":
                return CloudCapacityReservationState.DELAYED;
            case "unsupported":
                return CloudCapacityReservationState.UNSUPPORTED;
            case "failed":
                return CloudCapacityReservationState.FAILED;
            case "payment-failed":
                return CloudCapacityReservationState.PAYMENT_FAILED;
            case "cancelled":
            case "cancelling":
                return CloudCapacityReservationState.CANCELLED;
            case "expired":
                return CloudCapacityReservationState.EXPIRED;
            default:
                log.warn("Unrecognised AWS capacity reservation state '{}'; treating it as pending so the "
                        + "reservation is polled again rather than failed on a state we do not know", awsState);
                return CloudCapacityReservationState.PENDING;
        }
    }

    static CloudCapacityReservation toCloudReservation(
            final software.amazon.awssdk.services.ec2.model.CapacityReservation reservation) {
        final String awsState = reservation.stateAsString();
        final CloudCapacityReservationState state = toState(awsState);
        return CloudCapacityReservation.builder()
                .cloudReservationId(reservation.capacityReservationId())
                .availabilityZone(reservation.availabilityZone())
                .state(state)
                .startDate(toLocalDateTime(reservation.startDate()))
                .endDate(toLocalDateTime(reservation.endDate()))
                .stateReason(state == CloudCapacityReservationState.ACTIVE
                        || state == CloudCapacityReservationState.SCHEDULED
                        || state == CloudCapacityReservationState.PENDING
                        ? null
                        : String.format("AWS reported the reservation as '%s'", awsState))
                .grantedCommitmentDuration(Optional.ofNullable(reservation.commitmentInfo())
                        .map(CapacityReservationCommitmentInfo::commitmentDuration)
                        .orElse(null))
                .build();
    }

    static CapacityBlockOffering toCapacityBlockExtensionOffering(
            final software.amazon.awssdk.services.ec2.model.CapacityBlockExtensionOffering offering) {
        return CapacityBlockOffering.builder()
                .offeringId(offering.capacityBlockExtensionOfferingId())
                .instanceType(offering.instanceType())
                .availabilityZone(offering.availabilityZone())
                .instanceCount(offering.instanceCount())
                .startDate(toLocalDateTime(offering.capacityBlockExtensionStartDate()))
                .endDate(toLocalDateTime(offering.capacityBlockExtensionEndDate()))
                .capacityDurationHours(offering.capacityBlockExtensionDurationHours())
                .upfrontFeeAmount(StringUtils.isBlank(offering.upfrontFee()) ? null : new BigDecimal(
                        offering.upfrontFee()))
                .upfrontFeeCurrency(offering.currencyCode())
                .tenancy(offering.tenancyAsString())
                .build();
    }

    static CloudCapacityBlockExtension toCloudCapacityBlockExtension(
            final software.amazon.awssdk.services.ec2.model.CapacityBlockExtension extension) {
        final String awsStatus = extension.capacityBlockExtensionStatusAsString();
        final CloudCapacityReservationState state = toState(awsStatus);
        return CloudCapacityBlockExtension.builder()
                .offeringId(extension.capacityBlockExtensionOfferingId())
                .state(state)
                .stateReason(state == CloudCapacityReservationState.ACTIVE
                        || state == CloudCapacityReservationState.PENDING
                        ? null
                        : String.format("AWS reported the extension as '%s'", awsStatus))
                .startDate(toLocalDateTime(extension.capacityBlockExtensionStartDate()))
                .endDate(toLocalDateTime(extension.capacityBlockExtensionEndDate()))
                .build();
    }

    private TagSpecification tags(final CapacityReservation reservation) {
        return TagSpecification.builder()
                .resourceType(ResourceType.CAPACITY_RESERVATION)
                .tags(Tag.builder().key(NAME_TAG).value(reservation.getName()).build(),
                        Tag.builder().key(RESERVATION_ID_TAG)
                                .value(String.valueOf(reservation.getId())).build(),
                        Tag.builder().key(CLIENT_TOKEN_TAG).value(reservation.getClientToken()).build())
                .build();
    }

    static Instant toInstant(final LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
    }

    static LocalDateTime toLocalDateTime(final Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private AwsRegion region(final CapacityReservation reservation) {
        return (AwsRegion) regionManager.load(reservation.getRegionId());
    }

    private Map<String, String> allowedNetworks(final String regionCode) {
        return Optional.ofNullable(preferenceManager.getPreference(SystemPreferences.CLUSTER_NETWORKS_CONFIG))
                .map(configuration -> configuration.allowedNetworks(regionCode))
                .orElseGet(Collections::emptyMap);
    }
}
