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

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.vo.cluster.capacityreservation.CapacityBlockOfferingRequest;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockInstanceTypeInfo;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockOffering;
import com.epam.pipeline.entity.cluster.capacityreservation.CapacityBlockResourceType;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.vo.CapacitySpecification;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Lets a user search the capacity blocks AWS has for sale. It works before any node pool or reservation request
 * exists.
 *
 * <p>{@link #listOfferings} takes a concrete search - a list of candidate instance types, each with its own
 * count, a duration and the date to start looking from. Candidates equal in instance type and count are merged
 * into one before anything else happens, so the max-candidates preference and the AWS calls that follow both see
 * the distinct list rather than whatever duplicates the caller sent. Each distinct candidate is one AWS search; a
 * candidate whose instance type AWS does not sell as a capacity block at all answers with no offerings rather than
 * failing the whole search, but any other failure on a candidate still fails the whole search rather than
 * answering with a partial result. The offerings of every candidate that did come back are merged into a single
 * list, sorted by
 * {@link CapacityBlockOffering#getStartDate()} ascending - the nearest offering first, regardless of which
 * candidate it came from. {@link #listInstanceTypes} answers the first question such a search needs: which
 * instance types a region sells as capacity blocks at all. Most instance types never are.
 *
 * <p>Only {@link CapacityBlockResourceType#INSTANCE} is accepted. {@link CapacityBlockResourceType#ULTRASERVER} is
 * rejected here, before the request reaches a provider.
 */
@Service
@RequiredArgsConstructor
public class CapacityBlockOfferingService {

    private final CloudRegionManager regionManager;
    private final CapacityReservationCloudFacade cloudFacade;
    private final MessageHelper messageHelper;
    private final PreferenceManager preferenceManager;

    public List<CapacityBlockOffering> listOfferings(final CapacityBlockOfferingRequest request) {
        final List<CapacitySpecification> candidates = distinctCandidates(request.getCandidates());
        validate(request, candidates);
        final AbstractCloudRegion region = regionManager.load(request.getRegionId());
        return candidates.stream()
                .flatMap(candidate -> cloudFacade.listCapacityBlockOfferings(region, request, candidate).stream())
                .sorted(Comparator.comparing(CapacityBlockOffering::getStartDate))
                .collect(Collectors.toList());
    }

    private static List<CapacitySpecification> distinctCandidates(final List<CapacitySpecification> candidates) {
        return candidates == null ? null : candidates.stream().distinct().collect(Collectors.toList());
    }

    public List<CapacityBlockInstanceTypeInfo> listInstanceTypes(final Long regionId) {
        Assert.notNull(regionId,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_REGION_REQUIRED));
        final AbstractCloudRegion region = regionManager.load(regionId);
        return cloudFacade.listCapacityBlockInstanceTypes(region);
    }

    private void validate(final CapacityBlockOfferingRequest request, final List<CapacitySpecification> candidates) {
        Assert.notNull(request.getRegionId(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_REGION_REQUIRED));
        Assert.isTrue(CollectionUtils.isNotEmpty(candidates),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_CANDIDATES_REQUIRED));
        final int maxCandidates = preferenceManager.getPreference(
                SystemPreferences.CLUSTER_CAPACITY_BLOCK_OFFERING_CANDIDATES_MAX_COUNT);
        Assert.isTrue(maxCandidates == -1 || candidates.size() <= maxCandidates,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_CANDIDATES_EXCEEDS_LIMIT,
                        candidates.size(), maxCandidates));
        candidates.forEach(this::validateCandidate);
        Assert.notNull(request.getCapacityDurationHours(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_DURATION_REQUIRED));
        Assert.notNull(request.getStartDateRange(),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_START_DATE_REQUIRED));

        final CapacityBlockResourceType resourceType = request.getResourceType();
        Assert.isTrue(resourceType == null || CapacityBlockResourceType.INSTANCE == resourceType,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_RESOURCE_TYPE_NOT_SUPPORTED,
                        resourceType));
    }

    private void validateCandidate(final CapacitySpecification candidate) {
        Assert.isTrue(StringUtils.isNotBlank(candidate.getInstanceType()),
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_INSTANCE_TYPE_REQUIRED));
        Assert.isTrue(candidate.getInstanceCount() != null && candidate.getInstanceCount() >= 1,
                messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_BLOCK_OFFERING_INSTANCE_COUNT_REQUIRED));
    }
}
