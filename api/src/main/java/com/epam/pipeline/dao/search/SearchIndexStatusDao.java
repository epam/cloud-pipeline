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

package com.epam.pipeline.dao.search;

import com.epam.pipeline.dao.DaoHelper;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.search.index.SearchIndexFailedEntity;
import com.epam.pipeline.entity.search.index.SearchIndexService;
import com.epam.pipeline.entity.search.index.SearchIndexServiceStorages;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.entity.search.index.SearchIndexSyncStatus;
import com.epam.pipeline.entity.search.index.SearchIndexTypeStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcDaoSupport;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * Reads the indexing status the search services write, and records reindex requests.
 */
public class SearchIndexStatusDao extends NamedParameterJdbcDaoSupport {

    private String loadServicesQuery;
    private String loadTypeStatusesQuery;
    private String loadStorageStatusesQuery;
    private String loadStorageStatusQuery;
    private String loadFailedEntitiesQuery;
    private String countFailedEntitiesQuery;
    private String requestReindexQuery;

    public List<SearchIndexService> loadServices() {
        return getJdbcTemplate().query(loadServicesQuery, Parameters.getServiceRowMapper());
    }

    public List<SearchIndexTypeStatus> loadTypeStatuses() {
        return getJdbcTemplate().query(loadTypeStatusesQuery, Parameters.getTypeRowMapper());
    }

    /**
     * Loads every storage, with its index status where a search service wrote one.
     */
    public List<SearchIndexStorageStatus> loadStorageStatuses() {
        return getJdbcTemplate().query(loadStorageStatusesQuery, Parameters.getStorageRowMapper());
    }

    public Optional<SearchIndexStorageStatus> loadStorageStatus(final Long storageId) {
        return getNamedParameterJdbcTemplate()
                .query(loadStorageStatusQuery,
                        Collections.singletonMap(Parameters.DATASTORAGE_ID.name(), storageId),
                        Parameters.getStorageRowMapper())
                .stream()
                .findFirst();
    }

    public List<SearchIndexFailedEntity> loadFailedEntities(final int limit) {
        return getNamedParameterJdbcTemplate()
                .query(loadFailedEntitiesQuery,
                        Collections.singletonMap(Parameters.LIMIT.name(), limit),
                        Parameters.getFailedEntityRowMapper());
    }

    public long countFailedEntities() {
        final Long count = getJdbcTemplate().queryForObject(countFailedEntitiesQuery, Long.class);
        return count == null ? 0L : count;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requestReindex(final Long storageId) {
        getNamedParameterJdbcTemplate().update(requestReindexQuery,
                new MapSqlParameterSource(Parameters.DATASTORAGE_ID.name(), storageId));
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
        SYNC_TYPE,
        STATUS,
        LAST_STARTED,
        LAST_FINISHED,
        LAST_SUCCESS,
        DURATION_MS,
        DOCUMENTS,
        FAILED,
        EVENTS_LOADED,
        LAST_ERROR,
        DATASTORAGE_ID,
        DATASTORAGE_NAME,
        DATASTORAGE_TYPE,
        CONSECUTIVE_FAILURES,
        LAST_UPDATE,
        REINDEX_REQUESTED,
        OBJECT_TYPE,
        OBJECT_ID,
        ATTEMPTS,
        FIRST_FAILED,
        LAST_FAILED,
        DROPPED,
        LIMIT;

        static RowMapper<SearchIndexService> getServiceRowMapper() {
            return (rs, rowNum) -> SearchIndexService.builder()
                    .serviceName(rs.getString(SERVICE_NAME.name()))
                    .podName(rs.getString(POD_NAME.name()))
                    .version(rs.getString(VERSION.name()))
                    .synchronizers(parseArray(rs, SYNCHRONIZERS.name()))
                    .schedulerDelay(parseLong(rs, SCHEDULER_DELAY.name()))
                    .started(DaoHelper.parseTimestamp(rs, STARTED.name()))
                    .heartbeat(DaoHelper.parseTimestamp(rs, HEARTBEAT.name()))
                    .cycleStarted(DaoHelper.parseTimestamp(rs, CYCLE_STARTED.name()))
                    .cycleFinished(DaoHelper.parseTimestamp(rs, CYCLE_FINISHED.name()))
                    .activity(rs.getString(ACTIVITY.name()))
                    .storageFilter(parseStorageFilter(rs))
                    .build();
        }

        /**
         * @return the filter, or {@code null} for a service that takes all storages, or that does not record it
         */
        private static SearchIndexServiceStorages parseStorageFilter(final ResultSet rs) throws SQLException {
            final Long minDocuments = parseLong(rs, STORAGE_MIN_DOCUMENTS.name());
            if (minDocuments == null) {
                return null;
            }
            final SearchIndexServiceStorages filter = SearchIndexServiceStorages.builder()
                    .minDocuments(minDocuments)
                    .maxDocuments(parseLong(rs, STORAGE_MAX_DOCUMENTS.name()))
                    .include(rs.getString(STORAGE_INCLUDE.name()))
                    .exclude(rs.getString(STORAGE_EXCLUDE.name()))
                    .unsized(!Boolean.FALSE.equals(rs.getObject(STORAGE_UNSIZED.name(), Boolean.class)))
                    .build();
            return filter.isAll() ? null : filter;
        }

        static RowMapper<SearchIndexTypeStatus> getTypeRowMapper() {
            return (rs, rowNum) -> SearchIndexTypeStatus.builder()
                    .syncType(rs.getString(SYNC_TYPE.name()))
                    .status(SearchIndexSyncStatus.parse(rs.getString(STATUS.name())))
                    .serviceName(rs.getString(SERVICE_NAME.name()))
                    .lastStarted(DaoHelper.parseTimestamp(rs, LAST_STARTED.name()))
                    .lastFinished(DaoHelper.parseTimestamp(rs, LAST_FINISHED.name()))
                    .lastSuccess(DaoHelper.parseTimestamp(rs, LAST_SUCCESS.name()))
                    .durationMs(parseLong(rs, DURATION_MS.name()))
                    .documents(parseLong(rs, DOCUMENTS.name()))
                    .failed(parseLong(rs, FAILED.name()))
                    .eventsLoaded(parseLong(rs, EVENTS_LOADED.name()))
                    .lastError(rs.getString(LAST_ERROR.name()))
                    .build();
        }

        static RowMapper<SearchIndexStorageStatus> getStorageRowMapper() {
            return (rs, rowNum) -> SearchIndexStorageStatus.builder()
                    .storageId(rs.getLong(DATASTORAGE_ID.name()))
                    .storageName(rs.getString(DATASTORAGE_NAME.name()))
                    .storageType(DataStorageType.getByName(rs.getString(DATASTORAGE_TYPE.name())))
                    .syncType(rs.getString(SYNC_TYPE.name()))
                    .status(SearchIndexSyncStatus.parse(rs.getString(STATUS.name())))
                    .serviceName(rs.getString(SERVICE_NAME.name()))
                    .lastStarted(DaoHelper.parseTimestamp(rs, LAST_STARTED.name()))
                    .lastFinished(DaoHelper.parseTimestamp(rs, LAST_FINISHED.name()))
                    .lastSuccess(DaoHelper.parseTimestamp(rs, LAST_SUCCESS.name()))
                    .durationMs(parseLong(rs, DURATION_MS.name()))
                    .documents(parseLong(rs, DOCUMENTS.name()))
                    .lastError(rs.getString(LAST_ERROR.name()))
                    .consecutiveFailures(DaoHelper.parseInteger(rs, CONSECUTIVE_FAILURES.name()))
                    .lastUpdate(DaoHelper.parseTimestamp(rs, LAST_UPDATE.name()))
                    .reindexRequested(rs.getBoolean(REINDEX_REQUESTED.name()))
                    .build();
        }

        static RowMapper<SearchIndexFailedEntity> getFailedEntityRowMapper() {
            return (rs, rowNum) -> SearchIndexFailedEntity.builder()
                    .objectType(rs.getString(OBJECT_TYPE.name()))
                    .objectId(rs.getLong(OBJECT_ID.name()))
                    .attempts(DaoHelper.parseInteger(rs, ATTEMPTS.name()))
                    .firstFailed(DaoHelper.parseTimestamp(rs, FIRST_FAILED.name()))
                    .lastFailed(DaoHelper.parseTimestamp(rs, LAST_FAILED.name()))
                    .dropped(rs.getBoolean(DROPPED.name()))
                    .lastError(rs.getString(LAST_ERROR.name()))
                    .serviceName(rs.getString(SERVICE_NAME.name()))
                    .build();
        }

        private static Long parseLong(final ResultSet rs, final String column) throws SQLException {
            final long value = rs.getLong(column);
            return rs.wasNull() ? null : value;
        }

        private static List<String> parseArray(final ResultSet rs, final String column) throws SQLException {
            final Array array = rs.getArray(column);
            if (array == null) {
                return Collections.emptyList();
            }
            return Arrays.asList((String[]) array.getArray());
        }
    }

    public void setLoadServicesQuery(final String loadServicesQuery) {
        this.loadServicesQuery = loadServicesQuery;
    }

    public void setLoadTypeStatusesQuery(final String loadTypeStatusesQuery) {
        this.loadTypeStatusesQuery = loadTypeStatusesQuery;
    }

    public void setLoadStorageStatusesQuery(final String loadStorageStatusesQuery) {
        this.loadStorageStatusesQuery = loadStorageStatusesQuery;
    }

    public void setLoadStorageStatusQuery(final String loadStorageStatusQuery) {
        this.loadStorageStatusQuery = loadStorageStatusQuery;
    }

    public void setLoadFailedEntitiesQuery(final String loadFailedEntitiesQuery) {
        this.loadFailedEntitiesQuery = loadFailedEntitiesQuery;
    }

    public void setCountFailedEntitiesQuery(final String countFailedEntitiesQuery) {
        this.countFailedEntitiesQuery = countFailedEntitiesQuery;
    }

    public void setRequestReindexQuery(final String requestReindexQuery) {
        this.requestReindexQuery = requestReindexQuery;
    }
}
