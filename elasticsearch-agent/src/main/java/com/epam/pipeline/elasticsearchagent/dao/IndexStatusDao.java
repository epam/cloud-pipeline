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

package com.epam.pipeline.elasticsearchagent.dao;

import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.StorageIndexState;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcDaoSupport;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Writes the indexing status of this search service into the tables the API reads.
 * Every write is a single auto-committed statement, outside of the caller's transaction: the indexing cycle runs
 * in one transaction for days, and a status row it locked would block the heartbeat until the cycle ends.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class IndexStatusDao extends NamedParameterJdbcDaoSupport {

    private String upsertServiceQuery;
    private String deleteStalePodsQuery;
    private String startStorageQuery;
    private String finishStorageQuery;
    private String failStorageQuery;
    private String excludeStorageQuery;
    private String updateStorageQuery;
    private String loadReindexRequestedQuery;
    private String loadLastSuccessQuery;
    private String loadLastDocumentsQuery;
    private String loadIndexStateQuery;
    private String saveIndexBuiltQuery;
    private String startPassQuery;
    private String savePositionQuery;
    private String finishPassQuery;
    private String upsertTypeQuery;
    private String upsertFailedEntityQuery;
    private String deleteFailedEntityQuery;
    private String deleteStaleFailedEntitiesQuery;

    @SuppressWarnings("checkstyle:ParameterNumber")
    public void upsertService(final String serviceName, final String podName, final String version,
                              final List<String> synchronizers, final Long schedulerDelay,
                              final LocalDateTime started, final LocalDateTime heartbeat,
                              final LocalDateTime cycleStarted, final LocalDateTime cycleFinished,
                              final String activity, final StorageFilter storageFilter) {
        final StorageFilter filter = Optional.ofNullable(storageFilter).orElse(StorageFilter.ALL);
        final MapSqlParameterSource params = service(serviceName, podName)
                .addValue(Parameters.VERSION.name(), version)
                .addValue(Parameters.SYNCHRONIZERS.name(), String.join(",", synchronizers))
                .addValue(Parameters.SCHEDULER_DELAY.name(), schedulerDelay)
                .addValue(Parameters.STARTED.name(), utc(started))
                .addValue(Parameters.HEARTBEAT.name(), utc(heartbeat))
                .addValue(Parameters.CYCLE_STARTED.name(), utc(cycleStarted))
                .addValue(Parameters.CYCLE_FINISHED.name(), utc(cycleFinished))
                .addValue(Parameters.ACTIVITY.name(), activity)
                .addValue(Parameters.STORAGE_MIN_DOCUMENTS.name(), filter.getMinDocuments())
                .addValue(Parameters.STORAGE_MAX_DOCUMENTS.name(), filter.getMaxDocuments())
                .addValue(Parameters.STORAGE_INCLUDE.name(), Objects.toString(filter.getInclude(), null))
                .addValue(Parameters.STORAGE_EXCLUDE.name(), Objects.toString(filter.getExclude(), null))
                .addValue(Parameters.STORAGE_UNSIZED.name(), filter.isUnsized());
        getNamedParameterJdbcTemplate().update(upsertServiceQuery, params);
    }

    /**
     * Deletes the rows of the other pods of the service that stopped: a restarted pod gets a new name.
     */
    public void deleteStalePods(final String serviceName, final String podName, final LocalDateTime before) {
        getNamedParameterJdbcTemplate().update(deleteStalePodsQuery, service(serviceName, podName)
                .addValue(Parameters.BEFORE.name(), utc(before)));
    }

    public void startStorage(final Long storageId, final String syncType, final String serviceName,
                             final LocalDateTime started) {
        getNamedParameterJdbcTemplate().update(startStorageQuery, storage(storageId, syncType, serviceName)
                .addValue(Parameters.STATUS.name(), IndexSyncStatus.RUNNING.name())
                .addValue(Parameters.LAST_STARTED.name(), utc(started)));
    }

    public void finishStorage(final Long storageId, final String syncType, final String serviceName,
                              final LocalDateTime started, final LocalDateTime finished, final long documents) {
        getNamedParameterJdbcTemplate().update(finishStorageQuery, storage(storageId, syncType, serviceName)
                .addValue(Parameters.STATUS.name(), IndexSyncStatus.SUCCESS.name())
                .addValue(Parameters.LAST_STARTED.name(), utc(started))
                .addValue(Parameters.LAST_FINISHED.name(), utc(finished))
                .addValue(Parameters.DURATION_MS.name(), durationMs(started, finished))
                .addValue(Parameters.DOCUMENTS.name(), documents));
    }

    public void failStorage(final Long storageId, final String syncType, final String serviceName,
                            final LocalDateTime started, final LocalDateTime finished, final String error) {
        getNamedParameterJdbcTemplate().update(failStorageQuery, storage(storageId, syncType, serviceName)
                .addValue(Parameters.STATUS.name(), IndexSyncStatus.FAILED.name())
                .addValue(Parameters.LAST_STARTED.name(), utc(started))
                .addValue(Parameters.LAST_FINISHED.name(), utc(finished))
                .addValue(Parameters.DURATION_MS.name(), durationMs(started, finished))
                .addValue(Parameters.LAST_ERROR.name(), error));
    }

    public void excludeStorage(final Long storageId, final String syncType, final String serviceName,
                               final LocalDateTime finished) {
        getNamedParameterJdbcTemplate().update(excludeStorageQuery, storage(storageId, syncType, serviceName)
                .addValue(Parameters.STATUS.name(), IndexSyncStatus.EXCLUDED.name())
                .addValue(Parameters.LAST_FINISHED.name(), utc(finished)));
    }

    /**
     * Records an incremental update of the storage's index, keeping the status of its last full indexing.
     */
    public void updateStorage(final Long storageId, final String syncType, final String serviceName,
                              final LocalDateTime updated) {
        getNamedParameterJdbcTemplate().update(updateStorageQuery, storage(storageId, syncType, serviceName)
                .addValue(Parameters.LAST_UPDATE.name(), utc(updated)));
    }

    public List<Long> loadReindexRequested() {
        return getJdbcTemplate().queryForList(loadReindexRequestedQuery, Long.class);
    }

    /**
     * @return when each storage was last indexed successfully, in UTC
     */
    public Map<Long, LocalDateTime> loadLastSuccess() {
        final Map<Long, LocalDateTime> lastSuccess = new HashMap<>();
        getJdbcTemplate().query(loadLastSuccessQuery, rs -> {
            lastSuccess.put(rs.getLong(Parameters.DATASTORAGE_ID.name()),
                    rs.getObject(Parameters.LAST_SUCCESS.name(), OffsetDateTime.class)
                            .atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime());
        });
        return lastSuccess;
    }

    /**
     * @return the documents the last successful indexing of each storage recorded
     */
    public Map<Long, Long> loadLastDocuments() {
        final Map<Long, Long> documents = new HashMap<>();
        getJdbcTemplate().query(loadLastDocumentsQuery, rs -> {
            documents.put(rs.getLong(Parameters.DATASTORAGE_ID.name()), rs.getLong(Parameters.DOCUMENTS.name()));
        });
        return documents;
    }

    public Optional<StorageIndexState> loadIndexState(final Long storageId) {
        return getNamedParameterJdbcTemplate().query(loadIndexStateQuery,
                new MapSqlParameterSource(Parameters.DATASTORAGE_ID.name(), storageId),
                (rs, rowNum) -> StorageIndexState.builder()
                        .indexName(rs.getString(Parameters.INDEX_NAME.name()))
                        .mappingHash(rs.getString(Parameters.MAPPING_HASH.name()))
                        .passStarted(Optional.ofNullable(rs.getObject(Parameters.PASS_STARTED.name(),
                                OffsetDateTime.class))
                                .map(time -> time.atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime())
                                .orElse(null))
                        .listingPosition(rs.getString(Parameters.LISTING_POSITION.name()))
                        .build())
                .stream()
                .findFirst();
    }

    /**
     * Records the index a storage was rebuilt into, and the mapping it was built with; clears any pass of the
     * index it replaced.
     */
    public void saveIndexBuilt(final Long storageId, final String syncType, final String serviceName,
                               final String indexName, final String mappingHash) {
        getNamedParameterJdbcTemplate().update(saveIndexBuiltQuery, storage(storageId, syncType, serviceName)
                .addValue(Parameters.INDEX_NAME.name(), indexName)
                .addValue(Parameters.MAPPING_HASH.name(), mappingHash));
    }

    public void startPass(final Long storageId, final LocalDateTime passStarted) {
        getNamedParameterJdbcTemplate().update(startPassQuery, new MapSqlParameterSource()
                .addValue(Parameters.DATASTORAGE_ID.name(), storageId)
                .addValue(Parameters.PASS_STARTED.name(), utc(passStarted)));
    }

    public void savePosition(final Long storageId, final String position) {
        getNamedParameterJdbcTemplate().update(savePositionQuery, new MapSqlParameterSource()
                .addValue(Parameters.DATASTORAGE_ID.name(), storageId)
                .addValue(Parameters.LISTING_POSITION.name(), position));
    }

    public void finishPass(final Long storageId) {
        getNamedParameterJdbcTemplate().update(finishPassQuery,
                new MapSqlParameterSource(Parameters.DATASTORAGE_ID.name(), storageId));
    }

    public void upsertType(final SyncTypeStatus status, final String serviceName) {
        getNamedParameterJdbcTemplate().update(upsertTypeQuery, new MapSqlParameterSource()
                .addValue(Parameters.SYNC_TYPE.name(), status.getSyncType())
                .addValue(Parameters.STATUS.name(), status.getStatus().name())
                .addValue(Parameters.SERVICE_NAME.name(), serviceName)
                .addValue(Parameters.LAST_STARTED.name(), utc(status.getStarted()))
                .addValue(Parameters.LAST_FINISHED.name(), utc(status.getFinished()))
                .addValue(Parameters.DURATION_MS.name(), durationMs(status.getStarted(), status.getFinished()))
                .addValue(Parameters.DOCUMENTS.name(), status.getDocuments())
                .addValue(Parameters.FAILED.name(), status.getFailed())
                .addValue(Parameters.EVENTS_LOADED.name(), status.getEventsLoaded())
                .addValue(Parameters.LAST_ERROR.name(), status.getError()));
    }

    @SuppressWarnings("checkstyle:ParameterNumber")
    public void upsertFailedEntity(final String objectType, final Long objectId, final int attempts,
                                   final LocalDateTime firstFailed, final LocalDateTime lastFailed,
                                   final boolean dropped, final String error, final String serviceName) {
        getNamedParameterJdbcTemplate().update(upsertFailedEntityQuery, entity(objectType, objectId)
                .addValue(Parameters.ATTEMPTS.name(), attempts)
                .addValue(Parameters.FIRST_FAILED.name(), utc(firstFailed))
                .addValue(Parameters.LAST_FAILED.name(), utc(lastFailed))
                .addValue(Parameters.DROPPED.name(), dropped)
                .addValue(Parameters.LAST_ERROR.name(), error)
                .addValue(Parameters.SERVICE_NAME.name(), serviceName));
    }

    public void deleteFailedEntity(final String objectType, final Long objectId) {
        getNamedParameterJdbcTemplate().update(deleteFailedEntityQuery, entity(objectType, objectId));
    }

    /**
     * Deletes the dropped entities that failed before {@code droppedBefore}, and the retried ones that did not
     * fail again since {@code retriedBefore}: a retried entity fails on every pass until it is indexed, and the
     * failures counted in memory are lost on a restart, so such a row would stay forever.
     */
    public void deleteStaleFailedEntities(final LocalDateTime droppedBefore, final LocalDateTime retriedBefore) {
        getNamedParameterJdbcTemplate().update(deleteStaleFailedEntitiesQuery, new MapSqlParameterSource()
                .addValue(Parameters.BEFORE.name(), utc(droppedBefore))
                .addValue(Parameters.RETRIED_BEFORE.name(), utc(retriedBefore)));
    }

    private static MapSqlParameterSource service(final String serviceName, final String podName) {
        return new MapSqlParameterSource()
                .addValue(Parameters.SERVICE_NAME.name(), serviceName)
                .addValue(Parameters.POD_NAME.name(), podName);
    }

    private static MapSqlParameterSource storage(final Long storageId, final String syncType,
                                                 final String serviceName) {
        return new MapSqlParameterSource()
                .addValue(Parameters.DATASTORAGE_ID.name(), storageId)
                .addValue(Parameters.SYNC_TYPE.name(), syncType)
                .addValue(Parameters.SERVICE_NAME.name(), serviceName);
    }

    private static MapSqlParameterSource entity(final String objectType, final Long objectId) {
        return new MapSqlParameterSource()
                .addValue(Parameters.OBJECT_TYPE.name(), objectType)
                .addValue(Parameters.OBJECT_ID.name(), objectId);
    }

    private static OffsetDateTime utc(final LocalDateTime time) {
        return Objects.isNull(time) ? null : OffsetDateTime.of(time, ZoneOffset.UTC);
    }

    private static Long durationMs(final LocalDateTime started, final LocalDateTime finished) {
        if (Objects.isNull(started) || Objects.isNull(finished)) {
            return null;
        }
        return java.time.Duration.between(started, finished).toMillis();
    }

    enum Parameters {
        SERVICE_NAME,
        POD_NAME,
        VERSION,
        SYNCHRONIZERS,
        SCHEDULER_DELAY,
        STARTED,
        HEARTBEAT,
        CYCLE_STARTED,
        CYCLE_FINISHED,
        ACTIVITY,
        STORAGE_MIN_DOCUMENTS,
        STORAGE_MAX_DOCUMENTS,
        STORAGE_INCLUDE,
        STORAGE_EXCLUDE,
        STORAGE_UNSIZED,
        BEFORE,
        RETRIED_BEFORE,
        DATASTORAGE_ID,
        SYNC_TYPE,
        STATUS,
        LAST_STARTED,
        LAST_FINISHED,
        LAST_SUCCESS,
        INDEX_NAME,
        MAPPING_HASH,
        PASS_STARTED,
        LISTING_POSITION,
        DURATION_MS,
        DOCUMENTS,
        FAILED,
        EVENTS_LOADED,
        LAST_ERROR,
        LAST_UPDATE,
        OBJECT_TYPE,
        OBJECT_ID,
        ATTEMPTS,
        FIRST_FAILED,
        LAST_FAILED,
        DROPPED
    }

    public void setUpsertServiceQuery(final String upsertServiceQuery) {
        this.upsertServiceQuery = upsertServiceQuery;
    }

    public void setDeleteStalePodsQuery(final String deleteStalePodsQuery) {
        this.deleteStalePodsQuery = deleteStalePodsQuery;
    }

    public void setStartStorageQuery(final String startStorageQuery) {
        this.startStorageQuery = startStorageQuery;
    }

    public void setFinishStorageQuery(final String finishStorageQuery) {
        this.finishStorageQuery = finishStorageQuery;
    }

    public void setFailStorageQuery(final String failStorageQuery) {
        this.failStorageQuery = failStorageQuery;
    }

    public void setExcludeStorageQuery(final String excludeStorageQuery) {
        this.excludeStorageQuery = excludeStorageQuery;
    }

    public void setUpdateStorageQuery(final String updateStorageQuery) {
        this.updateStorageQuery = updateStorageQuery;
    }

    public void setLoadReindexRequestedQuery(final String loadReindexRequestedQuery) {
        this.loadReindexRequestedQuery = loadReindexRequestedQuery;
    }

    public void setLoadLastSuccessQuery(final String loadLastSuccessQuery) {
        this.loadLastSuccessQuery = loadLastSuccessQuery;
    }

    public void setLoadLastDocumentsQuery(final String loadLastDocumentsQuery) {
        this.loadLastDocumentsQuery = loadLastDocumentsQuery;
    }

    public void setLoadIndexStateQuery(final String loadIndexStateQuery) {
        this.loadIndexStateQuery = loadIndexStateQuery;
    }

    public void setSaveIndexBuiltQuery(final String saveIndexBuiltQuery) {
        this.saveIndexBuiltQuery = saveIndexBuiltQuery;
    }

    public void setStartPassQuery(final String startPassQuery) {
        this.startPassQuery = startPassQuery;
    }

    public void setSavePositionQuery(final String savePositionQuery) {
        this.savePositionQuery = savePositionQuery;
    }

    public void setFinishPassQuery(final String finishPassQuery) {
        this.finishPassQuery = finishPassQuery;
    }

    public void setUpsertTypeQuery(final String upsertTypeQuery) {
        this.upsertTypeQuery = upsertTypeQuery;
    }

    public void setUpsertFailedEntityQuery(final String upsertFailedEntityQuery) {
        this.upsertFailedEntityQuery = upsertFailedEntityQuery;
    }

    public void setDeleteFailedEntityQuery(final String deleteFailedEntityQuery) {
        this.deleteFailedEntityQuery = deleteFailedEntityQuery;
    }

    public void setDeleteStaleFailedEntitiesQuery(final String deleteStaleFailedEntitiesQuery) {
        this.deleteStaleFailedEntitiesQuery = deleteStaleFailedEntitiesQuery;
    }
}
