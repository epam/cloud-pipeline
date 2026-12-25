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

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.vo.cluster.capacityreservation.CapacityBlockOfferingRequest;
import com.epam.pipeline.controller.vo.cluster.pool.CapacityReservationRequest;
import com.epam.pipeline.controller.vo.cluster.pool.NodePoolVO;
import com.epam.pipeline.controller.vo.cluster.pool.NodeScheduleVO;
import com.epam.pipeline.dao.cluster.pool.NodePoolDao;
import com.epam.pipeline.entity.cluster.InstanceOffer;
import com.epam.pipeline.entity.cluster.PriceType;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockOffering;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationType;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.cluster.capacityreservation.CapacityReservationCloudFacade;
import com.epam.pipeline.manager.pipeline.ToolManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.vo.CapacitySpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class NodePoolValidatorTest {

    private static final Long REGION_ID = 1L;
    private static final Long POOL_ID = 2L;
    private static final String POOL_NAME = "m5.large pool";
    private static final String INSTANCE_TYPE = "m5.large";
    private static final String FALLBACK_TYPE = "m5.xlarge";
    private static final String OUT_OF_FAMILY_TYPE = "c5.large";
    private static final String FAMILY_PATTERN = "m5.*";
    private static final int MAX_FALLBACKS = 5;
    private static final int START_LEAD_DAYS = 10;
    private static final int END_WINDOW_DAYS = 40;
    private static final int COMMITMENT_DAYS = 20;
    private static final long COMMITMENT_DURATION = Duration.ofDays(COMMITMENT_DAYS).getSeconds();
    private static final int INSTANCE_DISK = 100;
    private static final int INSTANCE_COUNT = 2;
    private static final int LOW_VCPU = 2;
    private static final int SUFFICIENT_VCPU = 48;
    private static final int FALLBACK_INSTANCE_COUNT = 1;
    private static final String UNCATALOGUED_FALLBACK_TYPE = "m5.unknown";
    private static final String OFFERING_ID = "cbr-0123456789abcdef0";
    private static final String SHAREABLE_AUTOSCALING_ERROR = "shareable autoscaling";
    private static final int MIN_SIZE = 1;
    private static final int MAX_SIZE = 3;
    private static final int SCALE_STEP = 1;
    private static final double SCALE_DOWN_THRESHOLD = 30.0;
    private static final double SCALE_UP_THRESHOLD = 70.0;

    @Mock
    private MessageHelper messageHelper;

    @Mock
    private CloudRegionManager regionManager;

    @Mock
    private InstanceOfferManager instanceOfferManager;

    @Mock
    private ToolManager toolManager;

    @Mock
    private CloudFacade cloudFacade;

    @Mock
    private PreferenceManager preferenceManager;

    @Mock
    private CapacityReservationCloudFacade reservationCloudFacade;

    @Mock
    private NodePoolDao poolDao;

    @Mock
    private AuthManager authManager;

    private final AwsRegion region = new AwsRegion();

    private NodePoolValidator validator;

    @BeforeEach
    public void setUp() {
        region.setId(REGION_ID);
        when(regionManager.load(REGION_ID)).thenReturn(region);
        when(reservationCloudFacade.isSupported(CloudProvider.AWS)).thenReturn(true);
        when(instanceOfferManager.isPriceTypeAllowed(anyString())).thenReturn(true);
        when(instanceOfferManager.isToolInstanceAllowed(anyString(), anyLong(), anyBoolean())).thenReturn(true);
        when(instanceOfferManager.findOffer(anyString(), anyLong())).thenReturn(Optional.empty());
        when(instanceOfferManager.findOffer(FALLBACK_TYPE, REGION_ID))
                .thenReturn(Optional.of(InstanceOffer.builder().vCPU(SUFFICIENT_VCPU).build()));
        when(instanceOfferManager.findOffer(OUT_OF_FAMILY_TYPE, REGION_ID))
                .thenReturn(Optional.of(InstanceOffer.builder().vCPU(SUFFICIENT_VCPU).build()));
        final Map<CapacityReservationType, String> families = new HashMap<>();
        families.put(CapacityReservationType.FUTURE_DATED, FAMILY_PATTERN);
        families.put(CapacityReservationType.CAPACITY_BLOCK, FAMILY_PATTERN);
        when(preferenceManager.getPreference(SystemPreferences.CLUSTER_CAPACITY_RESERVATION_INSTANCE_FAMILIES))
                .thenReturn(families);
        when(preferenceManager.getPreference(
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_FALLBACK_CANDIDATES_MAX_COUNT))
                .thenReturn(MAX_FALLBACKS);
        when(reservationCloudFacade.listCapacityBlockOfferings(any(), any(), any())).thenAnswer(invocation -> {
            final CapacityBlockOfferingRequest search = invocation.getArgument(1);
            if (search == null) {
                return Collections.emptyList();
            }
            return Collections.singletonList(CapacityBlockOffering.builder()
                    .offeringId(OFFERING_ID)
                    .startDate(search.getStartDateRange())
                    .endDate(search.getEndDateRange())
                    .capacityDurationHours(search.getCapacityDurationHours())
                    .build());
        });
        when(poolDao.findByName(anyString())).thenReturn(Optional.empty());
        validator = new NodePoolValidator(messageHelper, regionManager, instanceOfferManager,
                toolManager, cloudFacade, preferenceManager, reservationCloudFacade, poolDao, authManager);
    }

    @Test
    public void shouldAcceptAFutureDatedRequestWithValidFallbackCandidates() {
        final NodePoolVO vo = futureDatedVO(singleFallback(FALLBACK_TYPE));

        validator.validate(vo);
    }

    @Test
    public void shouldAcceptAFutureDatedRequestWithNoFallbackCandidates() {
        final NodePoolVO vo = futureDatedVO(null);

        validator.validate(vo);
    }

    @Test
    public void shouldAcceptACapacityBlockRequestWithNoFallbackCandidates() {
        final NodePoolVO vo = capacityBlockVO(null);

        validator.validate(vo);
    }

    @Test
    public void shouldRejectFallbackCandidatesOnACapacityBlockRequest() {
        final NodePoolVO vo = capacityBlockVO(singleFallback(FALLBACK_TYPE));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectABlankFallbackInstanceType() {
        final NodePoolVO vo = futureDatedVO(singleFallback(" "));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectAMissingFallbackInstanceCount() {
        final NodePoolVO vo = futureDatedVO(Collections.singletonList(candidate(FALLBACK_TYPE, null)));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectAFallbackInstanceCountBelowOne() {
        final NodePoolVO vo = futureDatedVO(Collections.singletonList(candidate(FALLBACK_TYPE, 0)));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectAFallbackFamilyThePatternDoesNotAllow() {
        final NodePoolVO vo = futureDatedVO(singleFallback(OUT_OF_FAMILY_TYPE));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectAFallbackWithTooFewTotalVcpus() {
        when(instanceOfferManager.findOffer(FALLBACK_TYPE, REGION_ID))
                .thenReturn(Optional.of(InstanceOffer.builder().vCPU(LOW_VCPU).build()));
        final NodePoolVO vo = futureDatedVO(singleFallback(FALLBACK_TYPE));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectAFallbackInstanceTypeWithNoCatalogueEntry() {
        final NodePoolVO vo = futureDatedVO(singleFallback(UNCATALOGUED_FALLBACK_TYPE));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectMoreFallbacksThanThePreferenceAllows() {
        final NodePoolVO vo = futureDatedVO(candidates(MAX_FALLBACKS + 1));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldAcceptExactlyAsManyFallbacksAsThePreferenceAllows() {
        final NodePoolVO vo = futureDatedVO(candidates(MAX_FALLBACKS));

        validator.validate(vo);
    }

    @Test
    public void shouldNotLimitFallbacksWhenThePreferenceIsDisabled() {
        when(preferenceManager.getPreference(
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_FALLBACK_CANDIDATES_MAX_COUNT))
                .thenReturn(-1);
        final NodePoolVO vo = futureDatedVO(candidates(MAX_FALLBACKS + 1));

        validator.validate(vo);
    }

    @Test
    public void shouldRejectAFutureDatedRequestWhoseMainFamilyIsNotAllowed() {
        final NodePoolVO vo = futureDatedVO(null);
        vo.setInstanceType(OUT_OF_FAMILY_TYPE);

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectACapacityBlockRequestWithoutAnOfferingId() {
        final NodePoolVO vo = capacityBlockVO(null);
        vo.getCapacityReservationRequest().setCapacityBlockOfferingId(null);

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectACapacityBlockRequestWithoutRequestedDates() {
        final NodePoolVO vo = capacityBlockVO(null);
        vo.getCapacityReservationRequest().setRequestedStartDate(null);

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectACapacityBlockRequestWithoutACommitmentDuration() {
        final NodePoolVO vo = capacityBlockVO(null);
        vo.getCapacityReservationRequest().setCommitmentDuration(null);

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectACapacityBlockRequestWhoseOfferingIsNotFound() {
        when(reservationCloudFacade.listCapacityBlockOfferings(any(), any(), any()))
                .thenReturn(Collections.emptyList());
        final NodePoolVO vo = capacityBlockVO(null);

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldOverwriteTheCapacityBlockWindowAndDurationFromTheRealOffering() {
        final NodePoolVO vo = capacityBlockVO(null);
        final CapacityReservationRequest request = vo.getCapacityReservationRequest();
        final LocalDateTime claimedStart = request.getRequestedStartDate();
        final long claimedDuration = request.getCommitmentDuration();
        final LocalDateTime realStart = claimedStart.plusDays(1);
        final LocalDateTime realEnd = realStart.plusSeconds(claimedDuration * 2);
        when(reservationCloudFacade.listCapacityBlockOfferings(any(), any(), any())).thenReturn(
                Collections.singletonList(CapacityBlockOffering.builder()
                        .offeringId(OFFERING_ID)
                        .startDate(realStart)
                        .endDate(realEnd)
                        .capacityDurationHours((int) Duration.between(realStart, realEnd).toHours())
                        .build()));

        validator.validate(vo);

        assertThat(request.getRequestedStartDate()).isNotEqualTo(claimedStart).isEqualTo(realStart);
        assertThat(request.getRequestedEndDate()).isEqualTo(realEnd);
        assertThat(request.getCommitmentDuration()).isNotEqualTo(claimedDuration)
                .isEqualTo(Duration.between(realStart, realEnd).getSeconds());
    }

    @Test
    public void shouldRejectACapacityBlockFamilyThePatternDoesNotAllow() {
        final NodePoolVO vo = capacityBlockVO(null);
        vo.setInstanceType(OUT_OF_FAMILY_TYPE);

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectAScheduleCarriedByAReservationRequest() {
        final NodePoolVO vo = futureDatedVO(null);
        vo.setSchedule(new NodeScheduleVO());

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldRejectAScheduleCarriedByAnUpdateOfAReservationPool() {
        final NodePoolVO vo = baseVO();
        vo.setSchedule(new NodeScheduleVO());

        assertThatThrownBy(() -> validator.validateReservationPoolUpdate(reservationPool(), vo))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldAcceptAnUpdateOfAReservationPoolThatCarriesNoSchedule() {
        validator.validateReservationPoolUpdate(reservationPool(), baseVO());
    }

    @Test
    public void shouldAcceptAPoolWithNoName() {
        final NodePoolVO vo = baseVO();
        vo.setName(null);

        validator.validate(vo);

        verify(poolDao, never()).findByName(any());
    }

    @Test
    public void shouldRejectANameAlreadyTakenByAnotherPool() {
        final NodePoolVO vo = baseVO();
        vo.setName(POOL_NAME);
        final NodePool clashing = new NodePool();
        clashing.setId(POOL_ID);
        when(poolDao.findByName(POOL_NAME)).thenReturn(Optional.of(clashing));

        assertThatThrownBy(() -> validator.validate(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void shouldAcceptAPoolKeepingItsOwnNameOnUpdate() {
        final NodePoolVO vo = baseVO();
        vo.setId(POOL_ID);
        vo.setName(POOL_NAME);
        final NodePool unchanged = new NodePool();
        unchanged.setId(POOL_ID);
        when(poolDao.findByName(POOL_NAME)).thenReturn(Optional.of(unchanged));

        validator.validate(vo);
    }

    @Test
    public void shouldRejectAnAutoscaledShareablePool() {
        final NodePoolVO vo = autoscaledVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        when(messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_SHAREABLE_AUTOSCALING_NOT_SUPPORTED))
                .thenReturn(SHAREABLE_AUTOSCALING_ERROR);

        assertThatThrownBy(() -> validator.validate(vo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(SHAREABLE_AUTOSCALING_ERROR);
    }

    @Test
    public void shouldAcceptAShareablePoolOfAFixedSize() {
        final NodePoolVO vo = baseVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);

        validator.validate(vo);
    }

    @Test
    public void shouldAcceptAnAutoscaledStandardPool() {
        validator.validate(autoscaledVO());
    }

    private NodePoolVO autoscaledVO() {
        final NodePoolVO vo = baseVO();
        vo.setAutoscaled(true);
        vo.setMinSize(MIN_SIZE);
        vo.setMaxSize(MAX_SIZE);
        vo.setScaleStep(SCALE_STEP);
        vo.setScaleDownThreshold(SCALE_DOWN_THRESHOLD);
        vo.setScaleUpThreshold(SCALE_UP_THRESHOLD);
        return vo;
    }

    private static NodePool reservationPool() {
        final NodePool pool = new NodePool();
        pool.setId(POOL_ID);
        pool.setCount(INSTANCE_COUNT);
        pool.setPriceType(PriceType.ON_DEMAND);
        pool.setCapacityReservation(true);
        return pool;
    }

    private List<CapacitySpecification> singleFallback(final String instanceType) {
        return Collections.singletonList(candidate(instanceType, FALLBACK_INSTANCE_COUNT));
    }

    private List<CapacitySpecification> candidates(final int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> candidate(FALLBACK_TYPE, FALLBACK_INSTANCE_COUNT))
                .collect(Collectors.toList());
    }

    private static CapacitySpecification candidate(final String instanceType, final Integer count) {
        return CapacitySpecification.builder().instanceType(instanceType).instanceCount(count).build();
    }

    private NodePoolVO futureDatedVO(final List<CapacitySpecification> fallbacks) {
        final NodePoolVO vo = baseVO();
        vo.setCapacityReservationRequest(CapacityReservationRequest.builder()
                .reservationType(CapacityReservationType.FUTURE_DATED)
                .requestedStartDate(DateUtils.nowUTC().plusDays(START_LEAD_DAYS))
                .requestedEndDate(DateUtils.nowUTC().plusDays(END_WINDOW_DAYS))
                .commitmentDuration(COMMITMENT_DURATION)
                .fallbackCandidates(fallbacks)
                .build());
        return vo;
    }

    private NodePoolVO capacityBlockVO(final List<CapacitySpecification> fallbacks) {
        final NodePoolVO vo = baseVO();
        final LocalDateTime start = DateUtils.nowUTC().plusDays(START_LEAD_DAYS);
        vo.setCapacityReservationRequest(CapacityReservationRequest.builder()
                .reservationType(CapacityReservationType.CAPACITY_BLOCK)
                .capacityBlockOfferingId(OFFERING_ID)
                .requestedStartDate(start)
                .requestedEndDate(start.plusSeconds(COMMITMENT_DURATION))
                .commitmentDuration(COMMITMENT_DURATION)
                .fallbackCandidates(fallbacks)
                .build());
        return vo;
    }

    private NodePoolVO baseVO() {
        final NodePoolVO vo = new NodePoolVO();
        vo.setRegionId(REGION_ID);
        vo.setPriceType(PriceType.ON_DEMAND);
        vo.setInstanceType(INSTANCE_TYPE);
        vo.setInstanceDisk(INSTANCE_DISK);
        vo.setPoolType(NodePoolType.STANDARD);
        vo.setCount(INSTANCE_COUNT);
        return vo;
    }
}
