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

import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.search.SearchDocumentType;
import com.epam.pipeline.entity.search.index.SearchIndexCoverage;
import com.epam.pipeline.entity.search.index.SearchIndexDisplayStatus;
import com.epam.pipeline.entity.search.index.SearchIndexService;
import com.epam.pipeline.entity.search.index.SearchIndexServiceStorages;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.entity.search.index.SearchIndexSyncStatus;
import org.apache.commons.collections4.ListUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Combines the status the search services recorded with the services that are running now:
 * which services handle each sync type, and how a storage's index is shown.
 */
public class SearchIndexStatusResolver {

    /** The synchronizer of the NFS observer events: incremental updates of NFS file indexes. */
    public static final String NFS_FILE_OBSERVER = "NFS_FILE_OBSERVER";

    private static final Map<DataStorageType, String> FILE_SYNC_TYPES = new EnumMap<>(DataStorageType.class);

    static {
        FILE_SYNC_TYPES.put(DataStorageType.S3, SearchDocumentType.S3_FILE.name());
        FILE_SYNC_TYPES.put(DataStorageType.AZ, SearchDocumentType.AZ_BLOB_FILE.name());
        FILE_SYNC_TYPES.put(DataStorageType.GS, SearchDocumentType.GS_FILE.name());
        FILE_SYNC_TYPES.put(DataStorageType.NFS, SearchDocumentType.NFS_FILE.name());
    }

    private final List<SearchIndexService> services;
    private final LocalDateTime staleBefore;
    private final Map<String, SearchIndexCoverage> coverage;

    public SearchIndexStatusResolver(final List<SearchIndexService> services, final LocalDateTime now,
                                     final int staleThresholdHours, final int heartbeatTimeoutSec) {
        final LocalDateTime aliveAfter = now.minusSeconds(heartbeatTimeoutSec);
        this.services = ListUtils.emptyIfNull(services).stream()
                .map(service -> service.toBuilder()
                        .alive(Objects.nonNull(service.getHeartbeat()) && service.getHeartbeat().isAfter(aliveAfter))
                        .build())
                .collect(Collectors.toList());
        this.staleBefore = now.minusHours(staleThresholdHours);
        this.coverage = syncTypes().stream()
                .collect(Collectors.toMap(type -> type, this::buildCoverage, (a, b) -> a, LinkedHashMap::new));
    }

    /**
     * @return the file sync type of a storage type, or empty for the types that are not indexed
     */
    public static Optional<String> fileSyncType(final DataStorageType storageType) {
        return Optional.ofNullable(storageType).map(FILE_SYNC_TYPES::get);
    }

    /**
     * @return the services, with {@link SearchIndexService#isAlive()} set
     */
    public List<SearchIndexService> getServices() {
        return services;
    }

    public List<SearchIndexCoverage> getCoverage() {
        return Collections.unmodifiableList(coverage.values().stream().collect(Collectors.toList()));
    }

    public SearchIndexStorageStatus resolve(final SearchIndexStorageStatus status) {
        return status.toBuilder().displayStatus(displayStatus(status)).build();
    }

    SearchIndexDisplayStatus displayStatus(final SearchIndexStorageStatus status) {
        if (status.getStatus() == SearchIndexSyncStatus.EXCLUDED) {
            return SearchIndexDisplayStatus.EXCLUDED;
        }
        final SearchIndexCoverage typeCoverage = fileSyncType(status.getStorageType())
                .map(coverage::get)
                .orElse(null);
        if (typeCoverage == null) {
            return SearchIndexDisplayStatus.NO_SERVICE;
        }
        if (typeCoverage.getServices().isEmpty() && typeCoverage.getIncrementalServices().isEmpty()) {
            return typeCoverage.getDownServices().isEmpty()
                    ? SearchIndexDisplayStatus.NO_SERVICE
                    : SearchIndexDisplayStatus.SERVICE_DOWN;
        }
        if (status.getStatus() == SearchIndexSyncStatus.RUNNING && isIndexing(status)) {
            return SearchIndexDisplayStatus.INDEXING;
        }
        if (status.getStatus() == SearchIndexSyncStatus.FAILED) {
            return SearchIndexDisplayStatus.FAILED;
        }
        if (typeCoverage.getServices().isEmpty()) {
            return SearchIndexDisplayStatus.INCREMENTAL;
        }
        if (status.getLastSuccess() == null) {
            return SearchIndexDisplayStatus.NEVER_INDEXED;
        }
        return status.getLastSuccess().isBefore(staleBefore)
                ? SearchIndexDisplayStatus.OUTDATED
                : SearchIndexDisplayStatus.UP_TO_DATE;
    }

    private SearchIndexCoverage buildCoverage(final String syncType) {
        final Predicate<SearchIndexService> full = service -> handles(service, syncType);
        final Predicate<SearchIndexService> incremental = service ->
                SearchDocumentType.NFS_FILE.name().equals(syncType) && handles(service, NFS_FILE_OBSERVER);
        final List<SearchIndexService> fullPods = services.stream()
                .filter(SearchIndexService::isAlive)
                .filter(full)
                .collect(Collectors.toList());
        final List<String> fullServices = names(fullPods);
        final List<SearchIndexServiceStorages> filters = isFileSyncType(syncType)
                ? fullPods.stream().map(SearchIndexService::getStorageFilter).collect(Collectors.toList())
                : fullPods.stream().map(pod -> (SearchIndexServiceStorages) null).collect(Collectors.toList());
        final StorageFilterCoverage storages = new StorageFilterCoverage(filters);
        final List<String> incrementalServices = names(services.stream()
                .filter(SearchIndexService::isAlive)
                .filter(incremental)
                .collect(Collectors.toList()));
        final Set<String> aliveNames = services.stream()
                .filter(SearchIndexService::isAlive)
                .filter(full.or(incremental))
                .map(SearchIndexService::getServiceName)
                .collect(Collectors.toSet());
        final List<String> downServices = names(services.stream()
                .filter(service -> !service.isAlive())
                .filter(full.or(incremental))
                .filter(service -> !aliveNames.contains(service.getServiceName()))
                .collect(Collectors.toList()));
        return SearchIndexCoverage.builder()
                .syncType(syncType)
                .services(fullServices)
                .incrementalServices(incrementalServices)
                .downServices(downServices)
                .duplicated(storages.isOverlapping())
                .split(filters.stream().anyMatch(Objects::nonNull))
                .uncovered(storages.isUncovered())
                .build();
    }

    /**
     * Whether a running pod of the service that started indexing the storage is still the one indexing it.
     * A pod that started after the storage's indexing did is a restarted one: the indexing was interrupted.
     */
    private boolean isIndexing(final SearchIndexStorageStatus status) {
        return services.stream()
                .filter(SearchIndexService::isAlive)
                .filter(service -> Objects.equals(service.getServiceName(), status.getServiceName()))
                .anyMatch(service -> Objects.isNull(service.getStarted())
                        || Objects.isNull(status.getLastStarted())
                        || !service.getStarted().isAfter(status.getLastStarted()));
    }

    private static boolean isFileSyncType(final String syncType) {
        return FILE_SYNC_TYPES.containsValue(syncType);
    }

    private static boolean handles(final SearchIndexService service, final String syncType) {
        return ListUtils.emptyIfNull(service.getSynchronizers()).contains(syncType);
    }

    private static List<String> names(final List<SearchIndexService> pods) {
        return pods.stream()
                .map(SearchIndexService::getServiceName)
                .distinct()
                .collect(Collectors.toList());
    }

    private static List<String> syncTypes() {
        return Arrays.stream(SearchDocumentType.values())
                .filter(type -> type != SearchDocumentType.PIPELINE_CODE)
                .map(Enum::name)
                .collect(Collectors.toList());
    }
}
