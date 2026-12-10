/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.search;

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.dao.search.SearchIndexStatusDao;
import com.epam.pipeline.entity.search.index.SearchIndexDisplayStatus;
import com.epam.pipeline.entity.search.index.SearchIndexStatusSummary;
import com.epam.pipeline.entity.search.index.SearchIndexStorageFilter;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.storage.StoragePermissionManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The search indexing status: what the search services recorded, combined with the services running now.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchIndexStatusManager {

    static final int FAILED_ENTITIES_LIMIT = 100;
    static final int DEFAULT_PAGE_SIZE = 50;
    static final int MAX_PAGE_SIZE = 1000;
    private static final String OWNER = "OWNER";
    /** No running search service would serve a reindex request of a storage with these statuses. */
    private static final Set<SearchIndexDisplayStatus> NOT_REINDEXABLE = EnumSet.of(
            SearchIndexDisplayStatus.EXCLUDED, SearchIndexDisplayStatus.NO_SERVICE,
            SearchIndexDisplayStatus.SERVICE_DOWN);

    private final SearchIndexStatusDao searchIndexStatusDao;
    private final PreferenceManager preferenceManager;
    private final StoragePermissionManager storagePermissionManager;
    private final AuthManager authManager;
    private final MessageHelper messageHelper;

    public SearchIndexStatusSummary getSummary() {
        final LocalDateTime now = DateUtils.nowUTC();
        final SearchIndexStatusResolver resolver = resolver(now);
        final Map<SearchIndexDisplayStatus, Long> counts = new EnumMap<>(SearchIndexDisplayStatus.class);
        loadIndexableStorages(resolver)
                .forEach(storage -> counts.merge(storage.getDisplayStatus(), 1L, Long::sum));
        return SearchIndexStatusSummary.builder()
                .now(now)
                .staleThresholdHours(staleThresholdHours())
                .heartbeatTimeoutSec(heartbeatTimeoutSec())
                .services(resolver.getServices())
                .coverage(resolver.getCoverage())
                .types(searchIndexStatusDao.loadTypeStatuses())
                .storageCounts(counts)
                .failedEntities(searchIndexStatusDao.loadFailedEntities(FAILED_ENTITIES_LIMIT))
                .failedEntitiesCount(searchIndexStatusDao.countFailedEntities())
                .build();
    }

    public PagedResult<List<SearchIndexStorageStatus>> filterStorages(final SearchIndexStorageFilter filter) {
        final SearchIndexStorageFilter actual = Objects.isNull(filter) ? new SearchIndexStorageFilter() : filter;
        final List<SearchIndexStorageStatus> matching = loadIndexableStorages(resolver(DateUtils.nowUTC()))
                .stream()
                .filter(matches(actual))
                .collect(Collectors.toList());
        final int pageSize = Math.min(Math.max(Objects.isNull(actual.getPageSize())
                ? DEFAULT_PAGE_SIZE : actual.getPageSize(), 1), MAX_PAGE_SIZE);
        final int page = Math.max(Objects.isNull(actual.getPage()) ? 1 : actual.getPage(), 1);
        final List<SearchIndexStorageStatus> elements = matching.stream()
                .skip((long) (page - 1) * pageSize)
                .limit(pageSize)
                .collect(Collectors.toList());
        return new PagedResult<>(elements, matching.size());
    }

    /**
     * Loads the index status of one storage. The error text of a failed indexing is shown
     * only to admins and the storage's owners.
     */
    public SearchIndexStorageStatus loadStorageStatus(final Long storageId) {
        final SearchIndexStorageStatus status = resolver(DateUtils.nowUTC()).resolve(loadIndexableStorage(storageId));
        if (StringUtils.isNotBlank(status.getLastError()) && !canSeeErrors(storageId)) {
            status.setLastError(null);
        }
        return status;
    }

    /**
     * Asks the search service that handles the storage type to index the storage first in its next pass.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public SearchIndexStorageStatus requestReindex(final Long storageId) {
        checkReindexable(storageId);
        searchIndexStatusDao.requestReindex(storageId);
        return loadStorageStatus(storageId);
    }

    /**
     * Requests the search indexing of a storage where a running search service would serve it, and does not fail
     * when none would: the storage size refresh calls it, and keeps working as before without it.
     *
     * @return whether the request was recorded
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public boolean requestReindexIfPossible(final Long storageId) {
        try {
            checkReindexable(storageId);
        } catch (IllegalArgumentException e) {
            log.debug("Search reindex of storage {} is not requested: {}", storageId, e.getMessage());
            return false;
        }
        searchIndexStatusDao.requestReindex(storageId);
        return true;
    }

    private void checkReindexable(final Long storageId) {
        final SearchIndexStorageStatus status = resolver(DateUtils.nowUTC()).resolve(loadIndexableStorage(storageId));
        if (NOT_REINDEXABLE.contains(status.getDisplayStatus())) {
            throw new IllegalArgumentException(messageHelper.getMessage(
                    MessageConstants.ERROR_SEARCH_INDEX_STORAGE_NOT_REINDEXABLE,
                    status.getStorageName(), status.getDisplayStatus()));
        }
    }

    private SearchIndexStorageStatus loadIndexableStorage(final Long storageId) {
        final SearchIndexStorageStatus status = searchIndexStatusDao.loadStorageStatus(storageId)
                .orElseThrow(() -> new IllegalArgumentException(
                        messageHelper.getMessage(MessageConstants.ERROR_DATASTORAGE_NOT_FOUND, storageId)));
        if (!SearchIndexStatusResolver.fileSyncType(status.getStorageType()).isPresent()) {
            throw new IllegalArgumentException(messageHelper.getMessage(
                    MessageConstants.ERROR_SEARCH_INDEX_STORAGE_TYPE_NOT_SUPPORTED,
                    status.getStorageName(), status.getStorageType()));
        }
        return status;
    }

    private List<SearchIndexStorageStatus> loadIndexableStorages(final SearchIndexStatusResolver resolver) {
        return searchIndexStatusDao.loadStorageStatuses().stream()
                .filter(status -> SearchIndexStatusResolver.fileSyncType(status.getStorageType()).isPresent())
                .map(resolver::resolve)
                .collect(Collectors.toList());
    }

    private Predicate<SearchIndexStorageStatus> matches(final SearchIndexStorageFilter filter) {
        return status -> (CollectionUtils.isEmpty(filter.getStatuses())
                    || filter.getStatuses().contains(status.getDisplayStatus()))
                && (CollectionUtils.isEmpty(filter.getStorageTypes())
                    || filter.getStorageTypes().contains(status.getStorageType()))
                && (StringUtils.isBlank(filter.getServiceName())
                    || filter.getServiceName().equals(status.getServiceName()))
                && (StringUtils.isBlank(filter.getName())
                    || StringUtils.containsIgnoreCase(status.getStorageName(), filter.getName()));
    }

    private boolean canSeeErrors(final Long storageId) {
        return authManager.isAdmin() || storagePermissionManager.hasStoragePermission(storageId, OWNER);
    }

    private SearchIndexStatusResolver resolver(final LocalDateTime now) {
        return new SearchIndexStatusResolver(searchIndexStatusDao.loadServices(), now,
                staleThresholdHours(), heartbeatTimeoutSec());
    }

    private int staleThresholdHours() {
        return preferenceManager.getPreference(SystemPreferences.SEARCH_INDEX_STATUS_STALE_THRESHOLD_HOURS);
    }

    private int heartbeatTimeoutSec() {
        return preferenceManager.getPreference(SystemPreferences.SEARCH_INDEX_STATUS_HEARTBEAT_TIMEOUT_SEC);
    }
}
