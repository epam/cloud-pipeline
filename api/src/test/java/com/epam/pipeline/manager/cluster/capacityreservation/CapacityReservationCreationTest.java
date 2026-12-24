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

import com.epam.pipeline.controller.vo.cluster.capacityreservation.CapacityBlockOfferingRequest;
import com.epam.pipeline.controller.vo.cluster.pool.CapacityReservationRequest;
import com.epam.pipeline.controller.vo.cluster.pool.NodePoolVO;
import com.epam.pipeline.controller.vo.cluster.pool.NodeScheduleVO;
import com.epam.pipeline.dao.cluster.capacityreservation.CapacityReservationDao;
import com.epam.pipeline.dao.cluster.pool.NodePoolDao;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockOffering;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservation;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationStatus;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityReservationType;
import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.InstanceOffer;
import com.epam.pipeline.entity.cluster.PriceType;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.entity.preference.Preference;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.entity.region.GCPRegion;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.AbstractManagerTest;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.pool.NodePoolManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.mapper.cluster.pool.NodePoolMapper;
import com.epam.pipeline.vo.CapacitySpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;

@Transactional
public class CapacityReservationCreationTest extends AbstractManagerTest {

    private static final String POOL_NAME = "g5 reserved pool";
    private static final String INSTANCE_TYPE = "g5.48xlarge";
    private static final long REGION_ID = 1L;
    private static final int INSTANCE_DISK = 100;
    private static final int INSTANCE_COUNT = 2;
    private static final long COMMITMENT_DURATION = 14 * 24 * 3600L;
    private static final int LEAD_DAYS = 7;
    private static final int WINDOW_DAYS = 30;
    private static final long ONE_DAY_SECONDS = 24 * 3600L;
    private static final long ONE_HOUR_SECONDS = 3600L;
    private static final String APPROVER = "APPROVER";
    private static final String OWNER = "requester";
    private static final String CUSTOM_SELECTOR_LABEL = "cloud-pipeline/gpu";
    private static final String CUSTOM_SELECTOR_VALUE = "true";
    private static final String ADMIN = "ADMIN";
    private static final int CALLER_CPU_RESERVED = 4;
    private static final int OTHER_INSTANCE_COUNT = 5;
    private static final String REGION_CODE = "us-east-1";
    private static final String SUBNET = "subnet-in-zone";
    private static final String RESERVATION_TARGET = "CapacityReservationSpecification";
    private static final String CLOUD_RESERVATION_ID = "cr-0123456789abcdef0";
    private static final String OWN_SPEC_KEY = "IamInstanceProfile";
    private static final String PROVIDER_ANSWER = "the provider had no capacity at that date";
    private static final String OWN_INIT_SCRIPT = "/opt/api/scripts/init_custom.sh";
    private static final int INSTANCE_VCPUS = 192;
    private static final int SMALL_INSTANCE_VCPUS = 8;
    private static final int MIN_VCPUS = 32;
    private static final int AUTOSCALED_MIN_SIZE = 1;
    private static final double SCALE_UP_THRESHOLD = 90.0;
    private static final double SCALE_DOWN_THRESHOLD = 10.0;
    private static final String RENAMED = "renamed pool";
    private static final String ZONE = "us-east-1c";
    private static final long FOREIGN_POOL_ID = 999_999L;
    private static final long FOREIGN_REGION_ID = 999_999L;
    private static final String FOREIGN_OWNER = "intruder";
    private static final String FOREIGN_INSTANCE_TYPE = "p5.48xlarge";
    private static final String OFFERING_ID = "cbr-0123456789abcdef0";

    @Autowired
    private NodePoolManager poolManager;

    @Autowired
    private CapacityReservationDao reservationDao;

    @Autowired
    private NodePoolDao poolDao;

    @Autowired
    private NodePoolMapper poolMapper;

    @Autowired
    private PreferenceManager preferenceManager;

    @Autowired
    private CapacityReservationService reservationService;

    @MockBean
    private CapacityReservationCloudFacade cloudFacade;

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
        when(cloudFacade.launchSpecification(any())).thenAnswer(invocation -> Collections.singletonMap(
                RESERVATION_TARGET, ((CapacityReservation) invocation.getArguments()[0]).getCloudReservationId()));
        when(cloudFacade.isSupported(CloudProvider.AWS)).thenReturn(true);
        when(instanceOfferManager.isPriceTypeAllowed(any())).thenReturn(true);
        when(instanceOfferManager.isToolInstanceAllowed(any(), any(), anyBoolean())).thenReturn(true);
        givenVcpusPerInstance(INSTANCE_VCPUS);
        setPolicies("[]");
        resetInstanceTypePatterns();
        resetAdminAutoApprove();
        givenAMatchingCapacityBlockOffering();
    }

    /**
     * The default answer to a capacity-block re-search: an offering with {@link #OFFERING_ID} and exactly the
     * window the search itself asked for. A test that wants the submitted offering to look bogus re-stubs this
     * with its own answer.
     */
    private void givenAMatchingCapacityBlockOffering() {
        when(cloudFacade.listCapacityBlockOfferings(any(), any(), any())).thenAnswer(invocation -> {
            final CapacityBlockOfferingRequest search = invocation.getArgument(1);
            // re-stubbing this same mock elsewhere replays this answer once, with matcher placeholders
            // (nulls) as the arguments, before the new stub takes over - tolerate that rather than NPE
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
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseAReservationInARegionOfAnUnsupportedProvider() {
        final GCPRegion region = new GCPRegion();
        region.setId(REGION_ID);
        when(regionManager.load(any())).thenReturn((AbstractCloudRegion) region);

        assertThatThrownBy(() -> poolManager.create(reservationPoolVO()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not supported in GCP");
        assertThat(poolDao.loadAll().stream().noneMatch(pool -> POOL_NAME.equals(pool.getName()))).isTrue();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseAReservationBelowTheProvidersVcpuMinimum() {
        givenVcpusPerInstance(SMALL_INSTANCE_VCPUS);

        assertThatThrownBy(() -> poolManager.create(reservationPoolVO()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32");
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAcceptAReservationOfExactlyTheVcpuMinimum() {
        givenVcpusPerInstance(MIN_VCPUS / INSTANCE_COUNT);

        assertThat(poolManager.create(reservationPoolVO()).getId()).isNotNull();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldPersistACapacityBlockReservationRegardlessOfTheProvidersVcpuMinimum() {
        givenVcpusPerInstance(SMALL_INSTANCE_VCPUS);

        final NodePool created = poolManager.create(capacityBlockPoolVO());

        assertThat(created.getId()).isNotNull();
        final CapacityReservation reservation = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        assertThat(reservation.getCapacityBlockOfferingId()).isEqualTo(OFFERING_ID);
        assertThat(reservation.getAvailabilityZone()).isNull();
        assertThat(reservation.getStartDate()).isEqualTo(reservation.getRequestedStartDate());
        assertThat(reservation.getEndDate()).isEqualTo(reservation.getRequestedEndDate());
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldVerifyTheOfferingAgainstAFreshSearchBeforeCreatingACapacityBlockReservation() {
        final NodePool created = poolManager.create(capacityBlockPoolVO());

        assertThat(created.getId()).isNotNull();
        verify(cloudFacade).listCapacityBlockOfferings(any(), any(), any());
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectACapacityBlockReservationWithoutAnOfferingId() {
        final NodePoolVO vo = capacityBlockPoolVO();
        vo.getCapacityReservationRequest().setCapacityBlockOfferingId(null);

        assertThatThrownBy(() -> poolManager.create(vo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offering");
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectACapacityBlockReservationWithoutRequestedDates() {
        final NodePoolVO vo = capacityBlockPoolVO();
        vo.getCapacityReservationRequest().setRequestedStartDate(null);

        assertThatThrownBy(() -> poolManager.create(vo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("date");
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectACapacityBlockReservationWhoseDatesDoNotMatchAnyOffering() {
        when(cloudFacade.listCapacityBlockOfferings(any(), any(), any())).thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> poolManager.create(capacityBlockPoolVO()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(OFFERING_ID);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldOverwriteTheRequestedWindowWithWhatTheRealOfferingReports() {
        final NodePoolVO vo = capacityBlockPoolVO();
        final LocalDateTime claimedStart = vo.getCapacityReservationRequest().getRequestedStartDate();
        final LocalDateTime realStart = claimedStart.plusDays(1);
        final LocalDateTime realEnd = realStart.plusSeconds(COMMITMENT_DURATION);
        when(cloudFacade.listCapacityBlockOfferings(any(), any(), any())).thenReturn(Collections.singletonList(
                CapacityBlockOffering.builder()
                        .offeringId(OFFERING_ID)
                        .startDate(realStart)
                        .endDate(realEnd)
                        .capacityDurationHours((int) (COMMITMENT_DURATION / ONE_HOUR_SECONDS))
                        .build()));

        final NodePool created = poolManager.create(vo);

        final CapacityReservation reservation = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        assertThat(reservation.getRequestedStartDate()).isNotEqualTo(claimedStart).isEqualTo(realStart);
        assertThat(reservation.getRequestedEndDate()).isEqualTo(realEnd);
        assertThat(reservation.getStartDate()).isEqualTo(realStart);
        assertThat(reservation.getEndDate()).isEqualTo(realEnd);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldOverwriteTheRequestedCommitmentDurationWithWhatTheRealOfferingReports() {
        final NodePoolVO vo = capacityBlockPoolVO();
        final CapacityReservationRequest request = vo.getCapacityReservationRequest();
        final LocalDateTime start = request.getRequestedStartDate();
        final LocalDateTime end = request.getRequestedEndDate();
        final long realDurationSeconds = COMMITMENT_DURATION * 2;
        when(cloudFacade.listCapacityBlockOfferings(any(), any(), any())).thenReturn(Collections.singletonList(
                CapacityBlockOffering.builder()
                        .offeringId(OFFERING_ID)
                        .startDate(start)
                        .endDate(end)
                        .capacityDurationHours((int) (realDurationSeconds / ONE_HOUR_SECONDS))
                        .build()));

        final NodePool created = poolManager.create(vo);

        final CapacityReservation reservation = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        assertThat(reservation.getCommitmentDuration())
                .isNotEqualTo(COMMITMENT_DURATION)
                .isEqualTo(realDurationSeconds);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectACapacityBlockReservationWithoutACommitmentDuration() {
        final NodePoolVO vo = capacityBlockPoolVO();
        vo.getCapacityReservationRequest().setCommitmentDuration(null);

        assertThatThrownBy(() -> poolManager.create(vo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duration");
        verify(cloudFacade, never()).listCapacityBlockOfferings(any(), any(), any());
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseAnAutoscaledReservationPool() {
        assertThatThrownBy(() -> poolManager.create(autoscaled(reservationPoolVO())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be autoscaled");
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldLeaveAnInstanceTypeWithoutAnOfferToTheProvider() {
        when(instanceOfferManager.findOffer(any(), any())).thenReturn(Optional.empty());

        assertThat(poolManager.create(reservationPoolVO()).getId()).isNotNull();
    }

    private void givenVcpusPerInstance(final int vcpus) {
        when(instanceOfferManager.findOffer(any(), any()))
                .thenReturn(Optional.of(InstanceOffer.builder().vCPU(vcpus).build()));
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldPersistPoolAndReservationTogether() {
        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(created.getId()).isNotNull();
        assertThat(created.isCapacityReservation()).isTrue();
        assertThat(created.getOwner()).isEqualTo(OWNER);

        final Optional<CapacityReservation> reservation = reservationDao.findByNodePoolId(created.getId());
        assertThat(reservation.isPresent()).isTrue();
        assertThat(reservation.get().getNodePoolId()).isEqualTo(created.getId());
        assertThat(reservation.get().getName()).isEqualTo(POOL_NAME);
        assertThat(reservation.get().getRegionId()).isEqualTo(REGION_ID);
        assertThat(reservation.get().getCandidate().getInstanceType()).isEqualTo(INSTANCE_TYPE);
        assertThat(reservation.get().getCandidate().getInstanceCount()).isEqualTo(INSTANCE_COUNT);
        assertThat(reservation.get().getCommitmentDuration()).isEqualTo(COMMITMENT_DURATION);
        assertThat(reservation.get().getOwner()).isEqualTo(OWNER);
        assertThat(reservation.get().getInstancePlatform())
                .isEqualTo(CapacityReservation.DEFAULT_INSTANCE_PLATFORM);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldTakeThePoolsSideOfTheReservationFromThePoolNotTheRequest() {
        final NodePoolVO vo = reservationPoolVO();
        final CapacityReservationRequest request = vo.getCapacityReservationRequest();
        request.setNodePoolId(FOREIGN_POOL_ID);
        request.setName(RENAMED);
        request.setRegionId(FOREIGN_REGION_ID);
        request.setOwner(FOREIGN_OWNER);
        request.setCandidate(CapacitySpecification.builder()
                .instanceType(FOREIGN_INSTANCE_TYPE)
                .instanceCount(INSTANCE_COUNT + 1)
                .build());

        final NodePool created = poolManager.create(vo);

        final CapacityReservation reservation = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        assertThat(reservation.getNodePoolId()).isEqualTo(created.getId());
        assertThat(reservation.getName()).isEqualTo(POOL_NAME);
        assertThat(reservation.getRegionId()).isEqualTo(REGION_ID);
        assertThat(reservation.getOwner()).isEqualTo(OWNER);
        assertThat(reservation.getCandidate().getInstanceType()).isEqualTo(INSTANCE_TYPE);
        assertThat(reservation.getCandidate().getInstanceCount()).isEqualTo(INSTANCE_COUNT);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldPersistReservationBackedPoolWithZeroCount() {
        final NodePool created = poolManager.create(reservationPoolVO());

        final NodePool loaded = poolDao.find(created.getId()).orElseThrow(AssertionError::new);
        assertThat(loaded.getCount()).isZero();
        assertThat(loaded.isActive(DateUtils.nowUTC())).isFalse();
        assertThat(reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new)
                .getCandidate().getInstanceCount()).isEqualTo(INSTANCE_COUNT);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRequireApprovalWhenNoPolicyMatches() {
        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new)
                .getStatus()).isEqualTo(CapacityReservationStatus.REQUIRED_APPROVE);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldAutoApproveForAdmin() {
        enableAdminAutoApprove();

        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new)
                .getStatus()).isEqualTo(CapacityReservationStatus.APPROVED);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRequireApprovalForAdminWhenAdminAutoApproveIsDisabled() {
        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new)
                .getStatus()).isEqualTo(CapacityReservationStatus.REQUIRED_APPROVE);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldNotCreateReservationForOrdinaryPool() {
        final NodePoolVO vo = basePoolVO();

        final NodePool created = poolManager.create(vo);

        assertThat(created.isCapacityReservation()).isFalse();
        assertThat(created.getCount()).isEqualTo(INSTANCE_COUNT);
        assertThat(reservationDao.findByNodePoolId(created.getId()).isPresent()).isFalse();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldGenerateLaunchConfigForShareablePool() {
        final NodePoolVO vo = reservationPoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);

        final NodePool created = poolManager.create(vo);

        final NodePoolLaunchConfig config = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();

        assertThat(config).isNotNull();
        assertThat(config.isCpuRequestsEnabled()).isTrue();
        assertThat(config.isRamRequestsEnabled()).isTrue();
        assertThat(config.getKubeAssignPolicy().isSkipContainerRequests()).isFalse();
        assertThat(config.getKubeAssignPolicy().getSecurityContext().getPrivileged()).isTrue();
        assertThat(config.getKubeAssignPolicy().getSelector().getLabel())
                .isEqualTo(KubernetesConstants.NODE_POOL_ID_LABEL);
        assertThat(config.getKubeAssignPolicy().getSelector().getValue())
                .isEqualTo(String.valueOf(created.getId()));
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldKeepCallerLaunchConfigAndStillFillTheSelector() {
        final NodePoolLaunchConfig requested = new NodePoolLaunchConfig();
        requested.setCpuRequestsEnabled(true);
        requested.setCpuRequestsReserved(CALLER_CPU_RESERVED);
        final NodePoolVO vo = reservationPoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        vo.setLaunchConfig(requested);

        final NodePool created = poolManager.create(vo);

        final NodePoolLaunchConfig stored = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();

        assertThat(stored.getCpuRequestsReserved()).isEqualTo(CALLER_CPU_RESERVED);
        assertThat(stored.isRamRequestsEnabled()).isFalse();
        assertThat(stored.getKubeAssignPolicy().getSelector().getValue())
                .isEqualTo(String.valueOf(created.getId()));
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldGenerateLaunchConfigForAShareablePoolWithoutAReservation() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);

        final NodePool created = poolManager.create(vo);

        final NodePoolLaunchConfig config = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(config).isNotNull();
        assertThat(config.isCpuRequestsEnabled()).isTrue();
        assertThat(config.getKubeAssignPolicy().getSelector().getValue()).isEqualTo(String.valueOf(created.getId()));
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldReplaceTheLaunchConfigOnlyWhenAnEditSendsOne() {
        final NodePoolVO vo = reservationPoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);
        final NodePoolLaunchConfig generated = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();

        final NodePoolVO unchanged = editOf(created.getId());
        unchanged.setLaunchConfig(null);
        poolManager.update(created.getId(), unchanged);
        assertThat(poolDao.find(created.getId()).orElseThrow(AssertionError::new).getLaunchConfig())
                .isEqualTo(generated);

        final NodePoolLaunchConfig requested = new NodePoolLaunchConfig();
        requested.setCpuRequestsReserved(CALLER_CPU_RESERVED);
        final NodePoolVO edit = editOf(created.getId());
        edit.setLaunchConfig(requested);
        poolManager.update(created.getId(), edit);
        final NodePoolLaunchConfig replaced = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(replaced.getCpuRequestsReserved()).isEqualTo(CALLER_CPU_RESERVED);
        assertThat(replaced.getKubeAssignPolicy().getSelector().getValue())
                .isEqualTo(generated.getKubeAssignPolicy().getSelector().getValue());
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldLetAnAdminPinTheLaunchConfigSelectorOnCreate() {
        final NodePoolLaunchConfig requested = new NodePoolLaunchConfig();
        requested.setKubeAssignPolicy(selectorPolicy(CUSTOM_SELECTOR_LABEL, CUSTOM_SELECTOR_VALUE));
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        vo.setLaunchConfig(requested);

        final NodePool created = poolManager.create(vo);

        final NodePoolLaunchConfig stored = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(stored.getKubeAssignPolicy().getSelector().getLabel()).isEqualTo(CUSTOM_SELECTOR_LABEL);
        assertThat(stored.getKubeAssignPolicy().getSelector().getValue()).isEqualTo(CUSTOM_SELECTOR_VALUE);
    }

    /**
     * Pinning a selector points the pool's runs away from its own nodes, and makes launching onto the pool a
     * privilege - so it is an administrator's act, not something pool WRITE carries.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminPinningTheLaunchConfigSelectorOnCreate() {
        final NodePoolLaunchConfig requested = new NodePoolLaunchConfig();
        requested.setKubeAssignPolicy(selectorPolicy(CUSTOM_SELECTOR_LABEL, CUSTOM_SELECTOR_VALUE));
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        vo.setLaunchConfig(requested);

        assertThatThrownBy(() -> poolManager.create(vo))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The pool form sends the whole launch configuration back whenever it was edited, and what it read includes
     * the selector the platform wrote - so echoing it must be accepted, or no pool could ever be edited.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldAcceptAnUpdateThatEchoesThePoolsOwnSelector() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().setCpuRequestsReserved(CALLER_CPU_RESERVED);
        poolManager.update(created.getId(), edit);

        final NodePoolLaunchConfig stored = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(stored.getCpuRequestsReserved()).isEqualTo(CALLER_CPU_RESERVED);
        assertThat(stored.getKubeAssignPolicy().getSelector().getLabel())
                .isEqualTo(KubernetesConstants.NODE_POOL_ID_LABEL);
        assertThat(stored.getKubeAssignPolicy().getSelector().getValue())
                .isEqualTo(String.valueOf(created.getId()));
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminChangingThePoolsSelectorOnUpdate() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().setKubeAssignPolicy(selectorPolicy(CUSTOM_SELECTOR_LABEL, CUSTOM_SELECTOR_VALUE));

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The one case a pool writer who is not an administrator must not reach: repointing a pool's runs at another
     * pool's nodes, which would hand them that pool's capacity with none of its filters or validation.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminRepointingThePoolsSelectorAtAnotherPool() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().setKubeAssignPolicy(
                selectorPolicy(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(created.getId() + 1)));

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Refused for an administrator too, unlike every other selector. Downstream a {@code pool_id} selector is
     * indistinguishable from the one the platform writes itself, so the launcher would accept it and place the
     * pool's runs on the other pool's nodes - with this pool's filters applied and the other pool's never asked.
     */
    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRefuseEvenAnAdminPointingThePoolsSelectorAtAnotherPool() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().setKubeAssignPolicy(
                selectorPolicy(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(created.getId() + 1)));

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Dropping a pinned selector hands the pool back to everyone who may launch onto it, so it is as much the
     * administrator's decision as pinning it was.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminRemovingAPinnedSelector() {
        final NodePool created = createPoolWithPinnedSelector();

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().setKubeAssignPolicy(null);

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The way round the one-step refusal: a pool leaving {@code SHAREABLE_NODE} loses its launch configuration,
     * so turning the pool standard and straight back would drop a pinned selector without ever asking. Both
     * halves must refuse, since either alone is enough to erase the pin.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminDroppingAPinnedSelectorByChangingThePoolType() {
        final NodePool created = createPoolWithPinnedSelector();

        final NodePoolVO toStandard = editOf(created.getId());
        toStandard.setPoolType(NodePoolType.STANDARD);
        toStandard.setLaunchConfig(null);

        assertThatThrownBy(() -> poolManager.update(created.getId(), toStandard))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The same refusal applies when it is tolerations rather than the selector that would be dropped - either
     * alone narrows who may launch onto the pool, so either alone must survive the type flip.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminDroppingPoolTolerationsByChangingThePoolType() {
        final NodePool created = createPoolWithTolerations();

        final NodePoolVO toStandard = editOf(created.getId());
        toStandard.setPoolType(NodePoolType.STANDARD);
        toStandard.setLaunchConfig(null);

        assertThatThrownBy(() -> poolManager.update(created.getId(), toStandard))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * The same type change on a pool that never had a selector pinned costs nothing - the default
     * {@code pool_id} is written again the moment it turns shareable once more - so it must stay open to anyone
     * who may edit the pool.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldLetANonAdminChangeThePoolTypeWhenNoSelectorWasPinned() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO toStandard = editOf(created.getId());
        toStandard.setPoolType(NodePoolType.STANDARD);
        toStandard.setLaunchConfig(null);
        poolManager.update(created.getId(), toStandard);

        assertThat(poolDao.find(created.getId()).orElseThrow(AssertionError::new).getLaunchConfig()).isNull();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldLetAnAdminRemoveAPinnedSelector() {
        final NodePool created = createPoolWithPinnedSelector();

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().setKubeAssignPolicy(null);
        poolManager.update(created.getId(), edit);

        final NodePoolLaunchConfig stored = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(stored.getKubeAssignPolicy().getSelector().getLabel())
                .isEqualTo(KubernetesConstants.NODE_POOL_ID_LABEL);
        assertThat(stored.getKubeAssignPolicy().getSelector().getValue())
                .isEqualTo(String.valueOf(created.getId()));
    }

    /**
     * Tolerations on a pool apply to every run placed on it, whoever launched it, so they are an administrator's
     * on the same terms as the selector - otherwise a pool editor could let ordinary users' runs onto nodes
     * tainted against ordinary work.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminSettingThePoolsTolerations() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().getKubeAssignPolicy().setTolerances(
                Collections.singletonList(RunContainerSpec.PodAssignTolerance.builder()
                        .label(CUSTOM_SELECTOR_LABEL).value(CUSTOM_SELECTOR_VALUE).build()));

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldLetAnAdminSetThePoolsTolerations() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().getKubeAssignPolicy().setTolerances(
                Collections.singletonList(RunContainerSpec.PodAssignTolerance.builder()
                        .label(CUSTOM_SELECTOR_LABEL).value(CUSTOM_SELECTOR_VALUE).build()));
        poolManager.update(created.getId(), edit);

        final NodePoolLaunchConfig stored = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(stored.getKubeAssignPolicy().getTolerances()).hasSize(1);
    }

    /**
     * Removing them is a change too, by the same argument as removing a pinned selector: it alters what every
     * run on the pool tolerates.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminRemovingThePoolsTolerations() {
        final NodePool created = createPoolWithTolerations();

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().getKubeAssignPolicy().setTolerances(null);

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * A pool already carrying tolerations, written straight through the DAO so they are in place whichever
     * identity the test itself runs as - only an administrator could have put them there through the manager.
     */
    private NodePool createPoolWithTolerations() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);
        final NodePool withTolerations = poolDao.find(created.getId()).orElseThrow(AssertionError::new);
        withTolerations.getLaunchConfig().getKubeAssignPolicy().setTolerances(
                Collections.singletonList(RunContainerSpec.PodAssignTolerance.builder()
                        .label(CUSTOM_SELECTOR_LABEL).value(CUSTOM_SELECTOR_VALUE).build()));
        poolDao.update(withTolerations);
        return created;
    }

    /**
     * A selector with no value is overwritten with the pool's own {@code pool_id} by the builder, so it asks for
     * no change at all and needs no privilege.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldLetANonAdminSendASelectorWithNoValue() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePoolLaunchConfig requested = new NodePoolLaunchConfig();
        requested.setKubeAssignPolicy(selectorPolicy(CUSTOM_SELECTOR_LABEL, null));
        vo.setLaunchConfig(requested);

        final NodePool created = poolManager.create(vo);

        final NodePoolLaunchConfig stored = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(stored.getKubeAssignPolicy().getSelector().getLabel())
                .isEqualTo(KubernetesConstants.NODE_POOL_ID_LABEL);
    }

    /**
     * A pool already carrying a pinned selector, written straight through the DAO so that the pin is in place
     * whichever identity the test itself runs as - only an administrator could have put it there through the
     * manager.
     */
    private NodePool createPoolWithPinnedSelector() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);
        final NodePool pinned = poolDao.find(created.getId()).orElseThrow(AssertionError::new);
        pinned.getLaunchConfig().setKubeAssignPolicy(
                selectorPolicy(CUSTOM_SELECTOR_LABEL, CUSTOM_SELECTOR_VALUE));
        poolDao.update(pinned);
        return created;
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldLetAnAdminChangeThePoolsSelectorOnUpdate() {
        final NodePoolVO vo = basePoolVO();
        vo.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePool created = poolManager.create(vo);

        final NodePoolVO edit = editOf(created.getId());
        edit.getLaunchConfig().setKubeAssignPolicy(selectorPolicy(CUSTOM_SELECTOR_LABEL, CUSTOM_SELECTOR_VALUE));
        poolManager.update(created.getId(), edit);

        final NodePoolLaunchConfig stored = poolDao.find(created.getId())
                .orElseThrow(AssertionError::new)
                .getLaunchConfig();
        assertThat(stored.getKubeAssignPolicy().getSelector().getLabel()).isEqualTo(CUSTOM_SELECTOR_LABEL);
    }

    /**
     * Turning a pool into a shareable one builds its launch configuration from scratch, so there is no selector
     * of its own yet and any the request names is a change.
     */
    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseANonAdminNamingTheSelectorWhenSwitchingToShareable() {
        final NodePool created = poolManager.create(basePoolVO());

        final NodePoolVO edit = editOf(created.getId());
        edit.setPoolType(NodePoolType.SHAREABLE_NODE);
        final NodePoolLaunchConfig requested = new NodePoolLaunchConfig();
        requested.setKubeAssignPolicy(selectorPolicy(CUSTOM_SELECTOR_LABEL, CUSTOM_SELECTOR_VALUE));
        edit.setLaunchConfig(requested);

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static RunContainerSpec selectorPolicy(final String label, final String value) {
        return RunContainerSpec.builder()
                .selector(RunContainerSpec.PodAssignSelector.builder().label(label).value(value).build())
                .build();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldNotGenerateLaunchConfigForStandardPool() {
        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(poolDao.find(created.getId()).orElseThrow(AssertionError::new).getLaunchConfig()).isNull();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectAStartDateTooSoonForTheProvider() {
        final NodePoolVO vo = reservationPoolVO();
        final LocalDateTime start = DateUtils.nowUTC().plusDays(2);
        vo.getCapacityReservationRequest().setRequestedStartDate(start);
        vo.getCapacityReservationRequest().setRequestedEndDate(start.plusDays(WINDOW_DAYS));

        assertThatThrownBy(() -> poolManager.create(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectAStartDateTooFarAheadForTheProvider() {
        final NodePoolVO vo = reservationPoolVO();
        final LocalDateTime start = DateUtils.nowUTC().plusDays(200);
        vo.getCapacityReservationRequest().setRequestedStartDate(start);
        vo.getCapacityReservationRequest().setRequestedEndDate(start.plusDays(WINDOW_DAYS));

        assertThatThrownBy(() -> poolManager.create(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectADurationShorterThanTheProvidersMinimumCommitment() {
        final NodePoolVO vo = reservationPoolVO();
        vo.getCapacityReservationRequest().setCommitmentDuration(ONE_DAY_SECONDS);

        assertThatThrownBy(() -> poolManager.create(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectAnInstanceFamilyTheProviderWillNotReserve() {
        final NodePoolVO vo = reservationPoolVO();
        vo.setInstanceType("p5.48xlarge");

        assertThatThrownBy(() -> poolManager.create(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAllowALongerFamilyNameThatMatchesTheWildcardPrefix() {
        final NodePoolVO vo = reservationPoolVO();
        vo.setInstanceType("trn1.32xlarge");

        final NodePool created = poolManager.create(vo);

        assertThat(reservationDao.findByNodePoolId(created.getId()).isPresent()).isTrue();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAllowAFamilyAnAdministratorHasEnabled() {
        setInstanceTypePattern(CapacityReservationType.FUTURE_DATED, "c*,m*,r*,i*,t*,g*,p*");
        final NodePoolVO vo = reservationPoolVO();
        vo.setInstanceType("p5.48xlarge");

        final NodePool created = poolManager.create(vo);

        assertThat(reservationDao.findByNodePoolId(created.getId()).isPresent()).isTrue();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAllowACapacityBlockForAnInstanceTypeNotCoveredByTheFutureDatedPattern() {
        final NodePoolVO vo = capacityBlockPoolVO();
        vo.setInstanceType(FOREIGN_INSTANCE_TYPE);

        final NodePool created = poolManager.create(vo);

        assertThat(reservationDao.findByNodePoolId(created.getId()).isPresent()).isTrue();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectACapacityBlockThatDoesNotMatchItsOwnConfiguredPattern() {
        setInstanceTypePattern(CapacityReservationType.CAPACITY_BLOCK, "p5.4xlarge");
        final NodePoolVO vo = capacityBlockPoolVO();

        assertThatThrownBy(() -> poolManager.create(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAllowACapacityBlockThatMatchesItsOwnConfiguredPattern() {
        setInstanceTypePattern(CapacityReservationType.CAPACITY_BLOCK, "p5.4xlarge");
        final NodePoolVO vo = capacityBlockPoolVO();
        vo.setInstanceType("p5.4xlarge");

        final NodePool created = poolManager.create(vo);

        assertThat(reservationDao.findByNodePoolId(created.getId()).isPresent()).isTrue();
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRejectAnInstancePlatformTheProviderDoesNotKnow() {
        final NodePoolVO vo = reservationPoolVO();
        vo.getCapacityReservationRequest().setInstancePlatform("Plan 9");

        assertThatThrownBy(() -> poolManager.create(vo)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAutoApproveWhenPolicyMatches() {
        setPolicies("[" + autoApproveOnInstanceType() + "]");

        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(statusOf(created)).isEqualTo(CapacityReservationStatus.APPROVED);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseTheRequestWhenDenyMatchesAlongsideAutoApprove() {
        setPolicies("[" + autoApproveOnInstanceType() + "," + denyOnDuration() + "]");

        // the pool write rolls back with the refused request - not assertable here, since the rollback happens
        // at the boundary of the test's own transaction
        assertThatThrownBy(() -> poolManager.create(reservationPoolVO()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("deny");
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAutoApproveWhenTheDeniedCommitmentIsLongerThanTheRequestedOne() {
        setPolicies("[" + autoApproveOnInstanceType() + "," + denyOnLongerDuration() + "]");

        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(statusOf(created)).isEqualTo(CapacityReservationStatus.APPROVED);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseTheRequestWhenDenyIsListedBeforeAutoApprove() {
        setPolicies("[" + denyOnDuration() + "," + autoApproveOnInstanceType() + "]");

        assertThatThrownBy(() -> poolManager.create(reservationPoolVO()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldAutoApproveWhenDenyDoesNotMatch() {
        setPolicies("[" + autoApproveOnInstanceType() + "," + denyOnNonMatchingInstanceType() + "]");

        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(statusOf(created)).isEqualTo(CapacityReservationStatus.APPROVED);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldPersistTheReservationWindowWhenThePoolIsScheduled() {
        final CapacityReservation reservation = activeReservationOf(poolManager.create(reservationPoolVO()));

        reservationService.schedulePool(reservation);

        final NodePool pool = poolDao.find(reservation.getNodePoolId()).orElseThrow(AssertionError::new);
        final LocalDateTime cutOff = reservation.getEndDate().minusHours(preferenceManager.getPreference(
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_MONITOR_SETTINGS).getFinalizingLeadHours());
        assertThat(pool.getCount()).isZero();
        assertThat(pool.getStartDate()).isEqualTo(reservation.getStartDate());
        assertThat(pool.getEndDate()).isEqualTo(cutOff);
        assertThat(cutOff.isBefore(reservation.getEndDate())).isTrue();
        reservationService.activatePool(reservation);
        final NodePool activated = poolDao.find(reservation.getNodePoolId()).orElseThrow(AssertionError::new);
        assertThat(activated.isActive(cutOff.minusMinutes(1))).isTrue();
        assertThat(activated.isActive(cutOff.plusMinutes(1))).isFalse();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldOnlySwitchThePoolOnWhenItsReservationIsActivated() {
        setNetworks();
        final NodePool created = createWithOwnLaunchSettings();
        final CapacityReservation reservation = activeReservationOf(created);
        reservationService.schedulePool(reservation);
        final NodePool scheduled = poolDao.find(created.getId()).orElseThrow(AssertionError::new);

        reservationService.activatePool(reservation);

        final NodePool activated = poolDao.find(created.getId()).orElseThrow(AssertionError::new);
        assertThat(activated.getCount()).isEqualTo(INSTANCE_COUNT);
        assertThat(activated.getAmiConfiguration()).isEqualTo(scheduled.getAmiConfiguration());
        assertThat(activated.getStartDate()).isEqualTo(scheduled.getStartDate());
        assertThat(activated.getEndDate()).isEqualTo(scheduled.getEndDate());
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldKeepAPoolInertThroughAnEditBeforeItsReservationIsActive() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final NodePoolVO edit = editOf(created.getId());
        edit.setName(RENAMED);

        poolManager.update(created.getId(), edit);

        final NodePool pool = poolDao.find(created.getId()).orElseThrow(AssertionError::new);
        assertThat(pool.getName()).isEqualTo(RENAMED);
        assertThat(pool.getCount()).isZero();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldLetAReservationPoolSwitchTypeWithoutGivingUpItsReservation() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final CapacityReservation reservation = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        final NodePoolVO edit = editOf(created.getId());
        edit.setPoolType(NodePoolType.SHAREABLE_NODE);

        poolManager.update(created.getId(), edit);

        final NodePool pool = poolDao.find(created.getId()).orElseThrow(AssertionError::new);
        assertThat(pool.getPoolType()).isEqualTo(NodePoolType.SHAREABLE_NODE);
        assertThat(pool.isCapacityReservation()).isTrue();
        assertThat(pool.getLaunchConfig()).isNotNull();
        final CapacityReservation stillThere = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        assertThat(stillThere.getId()).isEqualTo(reservation.getId());
        assertThat(stillThere.getStatus()).isEqualTo(reservation.getStatus());
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseResizingAReservationPoolStillAwaitingApproval() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final NodePoolVO edit = editOf(created.getId());
        edit.setCount(OTHER_INSTANCE_COUNT);

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot change the count");
        assertThat(reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new)
                .getCandidate().getInstanceCount()).isEqualTo(INSTANCE_COUNT);
        assertThat(poolDao.find(created.getId()).orElseThrow(AssertionError::new).getCount()).isZero();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRefuseResizingAnActiveReservationPool() {
        final CapacityReservation reservation = activeReservationOf(poolManager.create(reservationPoolVO()));
        scheduleAndActivate(reservation);
        final NodePoolVO edit = editOf(reservation.getNodePoolId());
        edit.setCount(OTHER_INSTANCE_COUNT);

        assertThatThrownBy(() -> poolManager.update(reservation.getNodePoolId(), edit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot change the count");
        assertThat(poolDao.find(reservation.getNodePoolId()).orElseThrow(AssertionError::new).getCount())
                .isEqualTo(INSTANCE_COUNT);
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldRefuseAReservationPoolThatFollowsASchedule() {
        final NodePoolVO vo = reservationPoolVO();
        vo.setSchedule(new NodeScheduleVO());

        assertThatThrownBy(() -> poolManager.create(vo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot follow a schedule");
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRefuseGivingAReservationPoolASchedule() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final NodePoolVO edit = editOf(created.getId());
        edit.setSchedule(new NodeScheduleVO());

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot follow a schedule");
        assertThat(poolOf(created).getSchedule()).isNull();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRefuseAutoscalingAReservationPool() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final NodePoolVO edit = autoscaled(editOf(created.getId()));

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be autoscaled");
        assertThat(poolDao.find(created.getId()).orElseThrow(AssertionError::new).isAutoscaled()).isFalse();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldKeepAPoolInertThroughAnEditAfterItsReservationWasCancelled() {
        final CapacityReservation reservation = activeReservationOf(poolManager.create(reservationPoolVO()));
        scheduleAndActivate(reservation);
        reservationService.cancel(reservation.getId());

        poolManager.update(reservation.getNodePoolId(), editOf(reservation.getNodePoolId()));

        assertThat(poolDao.find(reservation.getNodePoolId()).orElseThrow(AssertionError::new).getCount())
                .isZero();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldDeactivateThePoolWhenAnActiveReservationIsCancelled() {
        final CapacityReservation reservation = activeReservationOf(poolManager.create(reservationPoolVO()));
        scheduleAndActivate(reservation);

        reservationService.cancel(reservation.getId());

        assertThat(poolDao.find(reservation.getNodePoolId()).orElseThrow(AssertionError::new).getCount())
                .isZero();
        assertThat(reservationDao.find(reservation.getId()).orElseThrow(AssertionError::new).getStatus())
                .isEqualTo(CapacityReservationStatus.CANCELLED);
    }

    private NodePoolVO editOf(final Long poolId) {
        return poolMapper.toVO(poolDao.find(poolId).orElseThrow(AssertionError::new));
    }

    private static NodePoolVO autoscaled(final NodePoolVO vo) {
        vo.setAutoscaled(true);
        vo.setMinSize(AUTOSCALED_MIN_SIZE);
        vo.setMaxSize(INSTANCE_COUNT);
        vo.setScaleUpThreshold(SCALE_UP_THRESHOLD);
        vo.setScaleDownThreshold(SCALE_DOWN_THRESHOLD);
        vo.setScaleStep(1);
        return vo;
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldLetARunAskingForNoImageUseAScheduledReservationPool() {
        setNetworks();
        final CapacityReservation reservation = activeReservationOf(poolManager.create(reservationPoolVO()));

        scheduleAndActivate(reservation);

        final NodePool pool = poolDao.find(reservation.getNodePoolId()).orElseThrow(AssertionError::new);
        assertThat(pool.getAmiConfiguration().getAmi()).isNull();
        final RunInstance run = new RunInstance();
        run.setNodeType(INSTANCE_TYPE);
        run.setNodeDisk(INSTANCE_DISK);
        run.setEffectiveNodeDisk(INSTANCE_DISK);
        run.setSpot(false);
        run.setCloudRegionId(REGION_ID);
        assertThat(pool.toRunInstance().requirementsMatch(run, 0)).isTrue();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldWriteTheReservationIntoThePoolsLaunchConfigurationWhenScheduled() {
        setNetworks();
        final NodePool created = createWithOwnLaunchSettings();
        final CapacityReservation reservation = activeReservationOf(created);

        reservationService.schedulePool(reservation);

        assertThat(poolDao.find(created.getId()).orElseThrow(AssertionError::new).getCount()).isZero();
        final AMIConfiguration configuration = launchConfigurationOf(created);
        assertThat(configuration.getAdditionalSpec()).containsEntry(RESERVATION_TARGET, CLOUD_RESERVATION_ID);
        assertThat(configuration.getAvailabilityZone()).isEqualTo(ZONE);
        assertThat(configuration.getSubnet()).isEqualTo(SUBNET);
        assertThat(configuration.getAdditionalSpec()).containsKey(OWN_SPEC_KEY);
        assertThat(configuration.getInitScript()).isEqualTo(OWN_INIT_SCRIPT);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRemoveTheReservationFromThePoolsLaunchConfigurationWhenItEnds() {
        setNetworks();
        final NodePool created = createWithOwnLaunchSettings();
        final CapacityReservation reservation = activeReservationOf(created);
        scheduleAndActivate(reservation);

        reservationService.cancel(reservation.getId());

        final AMIConfiguration configuration = launchConfigurationOf(created);
        assertThat(configuration.getAdditionalSpec()).doesNotContainKey(RESERVATION_TARGET);
        assertThat(configuration.getAvailabilityZone()).isNull();
        assertThat(configuration.getSubnet()).isNull();
        assertThat(configuration.getAdditionalSpec()).containsKey(OWN_SPEC_KEY);
        assertThat(configuration.getInitScript()).isEqualTo(OWN_INIT_SCRIPT);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRejectApprovingARequestThatIsNotWaitingForApproval() {
        setPolicies("[" + autoApproveOnInstanceType() + "]");
        final NodePool created = poolManager.create(reservationPoolVO());
        final CapacityReservation reservation = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        reservation.setStatusReason(PROVIDER_ANSWER);
        reservationDao.update(reservation);

        assertThatThrownBy(() -> reservationService.approve(reservation.getId()))
                .isInstanceOf(IllegalStateException.class);

        final CapacityReservation current = reservationService.load(reservation.getId());
        assertThat(current.getStatus()).isEqualTo(CapacityReservationStatus.APPROVED);
        assertThat(current.getStatusReason()).isEqualTo(PROVIDER_ANSWER);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldTakeThePoolsWindowBackWhenTheReservationIsCancelled() {
        setNetworks();
        final NodePool created = createWithOwnLaunchSettings();
        final CapacityReservation reservation = activeReservationOf(created);
        scheduleAndActivate(reservation);
        assertThat(poolOf(created).getStartDate()).isNotNull();

        reservationService.cancel(reservation.getId());

        final NodePool pool = poolOf(created);
        assertThat(pool.getStartDate()).isNull();
        assertThat(pool.getEndDate()).isNull();
        assertThat(pool.getCount()).isZero();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldLeaveTheLaunchConfigurationAloneThroughAnEdit() {
        setNetworks();
        final NodePool created = createWithOwnLaunchSettings();
        scheduleAndActivate(activeReservationOf(created));
        final AMIConfiguration before = launchConfigurationOf(created);
        final NodePoolVO edit = editOf(created.getId());
        edit.setName(RENAMED);

        poolManager.update(created.getId(), edit);

        final AMIConfiguration configuration = launchConfigurationOf(created);
        assertThat(configuration).isEqualTo(before);
        assertThat(configuration.getAdditionalSpec()).containsEntry(RESERVATION_TARGET, CLOUD_RESERVATION_ID);
        assertThat(configuration.getInitScript()).isEqualTo(OWN_INIT_SCRIPT);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRefuseReplacingTheLaunchConfigurationOfAReservationPool() {
        setNetworks();
        final NodePool created = createWithOwnLaunchSettings();
        scheduleAndActivate(activeReservationOf(created));
        final AMIConfiguration before = launchConfigurationOf(created);
        final NodePoolVO edit = editOf(created.getId());
        final AMIConfiguration replacement = new AMIConfiguration();
        replacement.setInitScript("/opt/api/scripts/init_edited.sh");
        replacement.setAvailabilityZone("us-east-1a");
        edit.setAmiConfiguration(replacement);

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot change the launch configuration");
        assertThat(launchConfigurationOf(created)).isEqualTo(before);
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    @SuppressWarnings("deprecation")
    public void shouldRefuseChangingTheImageOfAReservationPool() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final NodePoolVO edit = editOf(created.getId());
        edit.setInstanceImage("ami-0123456789abcdef0");

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot change the instance image");
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRefuseSwitchingAReservationPoolToSpot() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final NodePoolVO edit = editOf(created.getId());
        edit.setPriceType(PriceType.SPOT);

        assertThatThrownBy(() -> poolManager.update(created.getId(), edit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot change the price type");
    }

    private NodePool createWithOwnLaunchSettings() {
        final AMIConfiguration configuration = new AMIConfiguration();
        configuration.setInitScript(OWN_INIT_SCRIPT);
        configuration.setAdditionalSpec(new HashMap<>(Collections.singletonMap(OWN_SPEC_KEY, "profile")));
        final NodePoolVO vo = reservationPoolVO();
        vo.setAmiConfiguration(configuration);
        return poolManager.create(vo);
    }

    private AMIConfiguration launchConfigurationOf(final NodePool pool) {
        return poolOf(pool).getAmiConfiguration();
    }

    private NodePool poolOf(final NodePool pool) {
        return poolDao.find(pool.getId()).orElseThrow(AssertionError::new);
    }

    private void setNetworks() {
        final Preference preference = SystemPreferences.CLUSTER_NETWORKS_CONFIG.toPreference();
        preference.setValue("{\"regions\": [{\"name\": \"" + REGION_CODE + "\", \"networks\": {\"" + ZONE
                + "\": \"" + SUBNET + "\"}}]}");
        preferenceManager.update(Collections.singletonList(preference));
    }

    private void scheduleAndActivate(final CapacityReservation reservation) {
        reservationService.schedulePool(reservation);
        reservationService.activatePool(reservation);
    }

    private CapacityReservation activeReservationOf(final NodePool pool) {
        final CapacityReservation reservation = reservationDao.findByNodePoolId(pool.getId())
                .orElseThrow(AssertionError::new);
        reservation.setStartDate(reservation.getRequestedStartDate());
        reservation.setEndDate(reservation.getRequestedStartDate().plusSeconds(COMMITMENT_DURATION));
        reservation.setAvailabilityZone(ZONE);
        reservation.setCloudReservationId(CLOUD_RESERVATION_ID);
        return withStatus(reservation, CapacityReservationStatus.ACTIVE);
    }

    private CapacityReservation withStatus(final CapacityReservation reservation,
                                           final CapacityReservationStatus status) {
        reservation.setStatus(status);
        return reservationDao.update(reservation);
    }

    private static String autoApproveOnInstanceType() {
        return policy("AUTO_APPROVE", logical("instance.type", "=", "g5.*"));
    }

    private static String denyOnDuration() {
        return policy("DENY", logical("commitment.duration", ">", String.valueOf(COMMITMENT_DURATION - 1)));
    }

    private static String denyOnLongerDuration() {
        return policy("DENY", logical("commitment.duration", ">", String.valueOf(COMMITMENT_DURATION)));
    }

    private static String denyOnNonMatchingInstanceType() {
        return policy("DENY", logical("instance.type", "=", "m5.*"));
    }

    private static String policy(final String action, final String statement) {
        return "{\"action\": \"" + action + "\", \"statement\": " + statement + "}";
    }

    private static String logical(final String field, final String operand, final String value) {
        return "{\"type\": \"LOGICAL\", \"field\": \"" + field + "\", \"operand\": \"" + operand
                + "\", \"value\": \"" + value + "\"}";
    }

    private void setPolicies(final String json) {
        final Preference preference = SystemPreferences.CLUSTER_CAPACITY_RESERVATION_POLICIES.toPreference();
        preference.setValue(json);
        preferenceManager.update(Collections.singletonList(preference));
    }

    private void enableAdminAutoApprove() {
        final Preference preference =
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_POLICIES_ADMIN_AUTO_APPROVE.toPreference();
        preference.setValue("true");
        preferenceManager.update(Collections.singletonList(preference));
    }

    private void resetAdminAutoApprove() {
        preferenceManager.update(Collections.singletonList(
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_POLICIES_ADMIN_AUTO_APPROVE.toPreference()));
    }

    private void setInstanceTypePattern(final CapacityReservationType type, final String pattern) {
        final Preference preference =
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_INSTANCE_FAMILIES.toPreference();
        preference.setValue("{\"" + type + "\": \"" + pattern + "\"}");
        preferenceManager.update(Collections.singletonList(preference));
    }

    private void resetInstanceTypePatterns() {
        preferenceManager.update(Collections.singletonList(
                SystemPreferences.CLUSTER_CAPACITY_RESERVATION_INSTANCE_FAMILIES.toPreference()));
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldSayWhyAnAdministratorsReservationNeededNoApproval() {
        enableAdminAutoApprove();

        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(statusOf(created)).isEqualTo(CapacityReservationStatus.APPROVED);
        assertThat(reservationOf(created).getStatusReason()).contains("administrator");
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldSayWhyAPolicyApprovedAReservation() {
        setPolicies("[" + autoApproveOnInstanceType() + "]");

        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(statusOf(created)).isEqualTo(CapacityReservationStatus.APPROVED);
        assertThat(reservationOf(created).getStatusReason()).contains("policies");
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldSayNothingAboutAReservationThatWaitsForApproval() {
        final NodePool created = poolManager.create(reservationPoolVO());

        assertThat(statusOf(created)).isEqualTo(CapacityReservationStatus.REQUIRED_APPROVE);
        assertThat(reservationOf(created).getStatusReason()).isNull();
    }

    @Test
    @WithMockUser(username = APPROVER, roles = ADMIN)
    public void shouldSayWhoApprovedAReservationOverTheApi() {
        final NodePool created;
        final CapacityReservation waiting;
        final SecurityContext context = SecurityContextHolder.getContext();
        try {
            SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(OWNER, null, Collections.emptyList()));
            created = poolManager.create(reservationPoolVO());
            waiting = reservationOf(created);
        } finally {
            SecurityContextHolder.setContext(context);
        }
        assertThat(waiting.getStatus()).isEqualTo(CapacityReservationStatus.REQUIRED_APPROVE);

        final CapacityReservation approved = reservationService.approve(waiting.getId());

        assertThat(approved.getStatus()).isEqualTo(CapacityReservationStatus.APPROVED);
        assertThat(approved.getStatusReason()).contains(APPROVER);
    }

    private CapacityReservation reservationOf(final NodePool pool) {
        return reservationDao.findByNodePoolId(pool.getId()).orElseThrow(AssertionError::new);
    }

    private CapacityReservationStatus statusOf(final NodePool pool) {
        return reservationDao.findByNodePoolId(pool.getId())
                .orElseThrow(AssertionError::new)
                .getStatus();
    }

    private NodePoolVO basePoolVO() {
        final NodePoolVO vo = new NodePoolVO();
        vo.setName(POOL_NAME);
        vo.setRegionId(REGION_ID);
        vo.setInstanceType(INSTANCE_TYPE);
        vo.setInstanceDisk(INSTANCE_DISK);
        vo.setPriceType(PriceType.ON_DEMAND);
        vo.setCount(INSTANCE_COUNT);
        vo.setPoolType(NodePoolType.STANDARD);
        return vo;
    }

    @Test
    @WithMockUser(username = OWNER)
    public void shouldDeleteAPoolWhoseReservationIsStillWaitingForApproval() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final CapacityReservation reservation = reservationDao.findByNodePoolId(created.getId())
                .orElseThrow(AssertionError::new);
        assertThat(reservation.getStatus()).isEqualTo(CapacityReservationStatus.REQUIRED_APPROVE);

        poolManager.delete(created.getId(), false);

        assertThat(poolDao.find(created.getId()).isPresent()).isFalse();
        assertThat(reservationDao.find(reservation.getId()).isPresent()).isFalse();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldRefuseToDeleteAPoolWhoseReservationIsApprovedWithoutForce() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final CapacityReservation reservation = withStatus(
                reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new),
                CapacityReservationStatus.APPROVED);

        assertThatThrownBy(() -> poolManager.delete(created.getId(), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("force=true");

        assertThat(poolDao.find(created.getId()).isPresent()).isTrue();
        assertThat(reservationDao.find(reservation.getId()).isPresent()).isTrue();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldGiveUpAnApprovedReservationWhenTheDeletionIsForced() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final CapacityReservation reservation = withStatus(
                reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new),
                CapacityReservationStatus.APPROVED);

        poolManager.delete(created.getId(), true);

        verify(cloudFacade).cancel(any());
        assertThat(poolDao.find(created.getId()).isPresent()).isFalse();
        assertThat(reservationDao.find(reservation.getId()).isPresent()).isFalse();
    }

    @Test
    @WithMockUser(username = OWNER, roles = ADMIN)
    public void shouldDeleteAPoolWhoseReservationHasAlreadyEndedWithoutForce() {
        final NodePool created = poolManager.create(reservationPoolVO());
        final CapacityReservation reservation = withStatus(
                reservationDao.findByNodePoolId(created.getId()).orElseThrow(AssertionError::new),
                CapacityReservationStatus.CANCELLED);

        poolManager.delete(created.getId(), false);

        verify(cloudFacade, never()).cancel(any());
        assertThat(poolDao.find(created.getId()).isPresent()).isFalse();
        assertThat(reservationDao.find(reservation.getId()).isPresent()).isFalse();
    }

    private NodePoolVO reservationPoolVO() {
        final NodePoolVO vo = basePoolVO();
        final CapacityReservationRequest request = new CapacityReservationRequest();
        request.setReservationType(CapacityReservationType.FUTURE_DATED);
        final LocalDateTime start = DateUtils.nowUTC().plusDays(LEAD_DAYS);
        request.setRequestedStartDate(start);
        request.setRequestedEndDate(start.plusDays(WINDOW_DAYS));
        request.setCommitmentDuration(COMMITMENT_DURATION);
        vo.setCapacityReservationRequest(request);
        return vo;
    }

    private NodePoolVO capacityBlockPoolVO() {
        final NodePoolVO vo = basePoolVO();
        final CapacityReservationRequest request = new CapacityReservationRequest();
        request.setReservationType(CapacityReservationType.CAPACITY_BLOCK);
        final LocalDateTime start = DateUtils.nowUTC().plusDays(LEAD_DAYS);
        request.setRequestedStartDate(start);
        request.setRequestedEndDate(start.plusSeconds(COMMITMENT_DURATION));
        request.setCommitmentDuration(COMMITMENT_DURATION);
        request.setCapacityBlockOfferingId(OFFERING_ID);
        vo.setCapacityReservationRequest(request);
        return vo;
    }
}
