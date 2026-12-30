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

package com.epam.pipeline.elasticsearchagent.service.impl;

import com.epam.pipeline.elasticsearchagent.dao.IndexStatusDao;
import com.epam.pipeline.elasticsearchagent.model.status.StorageIndexState;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Writes the indexing status of this search service into the database the API reads.
 * Every write failure is logged and swallowed, so the indexing goes on without the status.
 */
@Slf4j
@Component
@ConditionalOnProperty(value = "sync.status.disable", matchIfMissing = true, havingValue = "false")
@SuppressWarnings("PMD.AvoidCatchingGenericException")
public class DbIndexStatusRecorder implements IndexStatusRecorder {

    static final int MAX_ERROR_LENGTH = 4000;
    private static final String ACTIVITY_SEPARATOR = "; ";

    private final IndexStatusDao indexStatusDao;
    private final String serviceName;
    private final String podName;
    private final String version;
    private final long stalePodMinutes;
    private final long droppedEntityDays;
    private final long retriedEntityMinutes;
    private final Clock clock;
    private final LocalDateTime started;
    private final Map<String, String> activities = Collections.synchronizedMap(new TreeMap<>());

    private volatile List<String> synchronizers = Collections.emptyList();
    /** The storages of its file types the service takes: the API tells a split of a type from a duplicate. */
    private volatile StorageFilter storageFilter = StorageFilter.ALL;
    private volatile Long schedulerDelay;
    private volatile LocalDateTime cycleStarted;
    private volatile LocalDateTime cycleFinished;
    /** The requests are read before each storage: a failure is logged once, until a read succeeds again. */
    private volatile boolean reindexRequestedReadFails;

    @Autowired
    public DbIndexStatusRecorder(final IndexStatusDao indexStatusDao,
                                 final @Value("${sync.status.service.name:cp-search-srv}") String serviceName,
                                 final @Value("${sync.status.pod.name:localhost}") String podName,
                                 final @Value("${sync.status.service.version:}") String version,
                                 final @Value("${sync.status.stale.pod.minutes:10}") long stalePodMinutes,
                                 final @Value("${sync.status.dropped.entity.days:7}") long droppedEntityDays,
                                 final @Value("${sync.status.retried.entity.minutes:60}")
                                     long retriedEntityMinutes) {
        this(indexStatusDao, serviceName, podName, version, stalePodMinutes, droppedEntityDays,
                retriedEntityMinutes, Clock.systemUTC());
    }

    @SuppressWarnings("checkstyle:ParameterNumber")
    DbIndexStatusRecorder(final IndexStatusDao indexStatusDao, final String serviceName, final String podName,
                          final String version, final long stalePodMinutes, final long droppedEntityDays,
                          final long retriedEntityMinutes, final Clock clock) {
        this.indexStatusDao = indexStatusDao;
        this.serviceName = serviceName;
        this.podName = podName;
        this.version = StringUtils.isNotBlank(version)
                ? version
                : Optional.ofNullable(getClass().getPackage().getImplementationVersion()).orElse(null);
        this.stalePodMinutes = stalePodMinutes;
        this.droppedEntityDays = droppedEntityDays;
        this.retriedEntityMinutes = retriedEntityMinutes;
        this.clock = clock;
        this.started = now();
    }

    @Autowired(required = false)
    public void setStorageFilter(final StorageFilter storageFilter) {
        this.storageFilter = storageFilter;
    }

    @Override
    public void register(final List<String> synchronizers, final long schedulerDelay) {
        this.synchronizers = synchronizers.stream().sorted().collect(Collectors.toList());
        this.schedulerDelay = schedulerDelay;
        log.info("Search service {} (pod {}) records the indexing status of: {}", serviceName, podName,
                this.synchronizers);
        writeService();
    }

    /**
     * Runs on its own schedule, since one indexing cycle can take days.
     */
    @Scheduled(fixedDelayString = "${sync.status.heartbeat.delay:30000}")
    public void heartbeat() {
        writeService();
        safely("stale pods cleanup", () -> indexStatusDao.deleteStalePods(serviceName, podName,
                now().minusMinutes(stalePodMinutes)));
        safely("failed entities cleanup", () -> indexStatusDao.deleteStaleFailedEntities(
                now().minusDays(droppedEntityDays), now().minusMinutes(retriedEntityMinutes)));
    }

    @Override
    public void cycleStarted() {
        cycleStarted = now();
        writeService();
    }

    @Override
    public void cycleFinished() {
        cycleFinished = now();
        writeService();
    }

    @Override
    public void activity(final String syncType, final String activity) {
        if (StringUtils.isBlank(activity)) {
            activities.remove(syncType);
        } else {
            activities.put(syncType, activity);
        }
    }

    @Override
    public void storageStarted(final Long storageId, final String syncType) {
        safely("storage start", () -> indexStatusDao.startStorage(storageId, syncType, serviceName, now()));
    }

    @Override
    public void storageSucceeded(final Long storageId, final String syncType, final LocalDateTime started,
                                 final long documents) {
        safely("storage success", () -> indexStatusDao.finishStorage(storageId, syncType, serviceName,
                started, now(), documents));
    }

    @Override
    public void storageFailed(final Long storageId, final String syncType, final LocalDateTime started,
                              final String error) {
        safely("storage failure", () -> indexStatusDao.failStorage(storageId, syncType, serviceName,
                started, now(), truncate(error)));
    }

    @Override
    public void storageExcluded(final Collection<Long> storageIds, final String syncType) {
        final LocalDateTime now = now();
        storageIds.forEach(storageId -> safely("storage exclusion",
            () -> indexStatusDao.excludeStorage(storageId, syncType, serviceName, now)));
    }

    @Override
    public void storagesUpdated(final Collection<Long> storageIds, final String syncType) {
        final LocalDateTime now = now();
        new HashSet<>(storageIds).forEach(storageId -> safely("storage update",
            () -> indexStatusDao.updateStorage(storageId, syncType, serviceName, now)));
    }

    @Override
    public Set<Long> reindexRequested() {
        try {
            final Set<Long> requested = new HashSet<>(indexStatusDao.loadReindexRequested());
            reindexRequestedReadFails = false;
            return requested;
        } catch (RuntimeException e) {
            if (!reindexRequestedReadFails) {
                log.warn("Failed to load the storages requested for reindexing: {}", e.getMessage());
            }
            reindexRequestedReadFails = true;
            return Collections.emptySet();
        }
    }

    @Override
    public Map<Long, LocalDateTime> lastSuccess() {
        try {
            return indexStatusDao.loadLastSuccess();
        } catch (RuntimeException e) {
            log.warn("Failed to load when the storages were last indexed: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    @Override
    public Optional<Map<Long, Long>> lastDocuments() {
        try {
            return Optional.of(indexStatusDao.loadLastDocuments());
        } catch (RuntimeException e) {
            log.warn("Failed to load the documents of the storages: {}", e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void typeFinished(final SyncTypeStatus status) {
        safely("sync type status", () -> indexStatusDao.upsertType(SyncTypeStatus.builder()
                .syncType(status.getSyncType())
                .status(status.getStatus())
                .started(status.getStarted())
                .finished(Optional.ofNullable(status.getFinished()).orElseGet(this::now))
                .documents(status.getDocuments())
                .failed(status.getFailed())
                .eventsLoaded(status.getEventsLoaded())
                .error(truncate(status.getError()))
                .build(), serviceName));
    }

    @Override
    public Optional<StorageIndexState> indexState(final Long storageId) {
        try {
            return indexStatusDao.loadIndexState(storageId);
        } catch (RuntimeException e) {
            log.warn("Failed to load the index state of storage {}: {}", storageId, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void indexBuilt(final Long storageId, final String syncType, final String indexName,
                           final String mappingHash) {
        safely("index built", () -> indexStatusDao.saveIndexBuilt(storageId, syncType, serviceName, indexName,
                mappingHash));
    }

    @Override
    public void passStarted(final Long storageId, final LocalDateTime passStarted) {
        safely("pass start", () -> indexStatusDao.startPass(storageId, passStarted));
    }

    @Override
    public void positionReached(final Long storageId, final String position) {
        safely("listing position", () -> indexStatusDao.savePosition(storageId, position));
    }

    @Override
    public void passFinished(final Long storageId) {
        safely("pass finish", () -> indexStatusDao.finishPass(storageId));
    }

    @Override
    public void entityFailed(final String objectType, final Long objectId, final int attempts,
                             final LocalDateTime firstFailed, final boolean dropped, final String error) {
        safely("failed entity", () -> indexStatusDao.upsertFailedEntity(objectType, objectId, attempts,
                firstFailed, now(), dropped, truncate(error), serviceName));
    }

    @Override
    public void entityRecovered(final String objectType, final Long objectId) {
        safely("recovered entity", () -> indexStatusDao.deleteFailedEntity(objectType, objectId));
    }

    private void writeService() {
        safely("service heartbeat", () -> indexStatusDao.upsertService(serviceName, podName, version,
                synchronizers, schedulerDelay, started, now(), cycleStarted, cycleFinished, activity(),
                storageFilter));
    }

    private String activity() {
        synchronized (activities) {
            if (activities.isEmpty()) {
                return null;
            }
            return activities.entrySet().stream()
                    .map(entry -> entry.getKey() + ": " + entry.getValue())
                    .collect(Collectors.joining(ACTIVITY_SEPARATOR));
        }
    }

    private void safely(final String action, final Runnable write) {
        try {
            write.run();
        } catch (RuntimeException e) {
            log.warn("Failed to record the search index status ({}): {}", action, e.getMessage());
            log.debug(e.getMessage(), e);
        }
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    static String truncate(final String error) {
        return StringUtils.abbreviate(error, MAX_ERROR_LENGTH);
    }
}
