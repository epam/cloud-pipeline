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

import com.epam.pipeline.elasticsearchagent.AbstractSpringApplicationTest;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.StorageIndexState;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Not transactional: the DAO writes outside of any caller's transaction, so each test cleans up after itself.
 */
class IndexStatusDaoTest extends AbstractSpringApplicationTest {

    private static final long MIN_DOCUMENTS = 1000L;
    private static final String SERVICE = "cp-search-srv";
    private static final String POD = "pod-1";
    private static final String S3_FILE = "S3_FILE";
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 12, 10, 12, 0, 0);
    private static final long STORAGE_ID = 900_001L;
    private static final long DOCUMENTS = 42L;
    private static final long DELAY = 30_000L;
    private static final long EVENTS = 1000L;
    private static final long TWO_SECONDS_MS = 2000L;

    @Autowired
    private IndexStatusDao indexStatusDao;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.update("INSERT INTO pipeline.datastorage (datastorage_id, datastorage_name, datastorage_type, "
                + "path, created_date, owner) VALUES (?, 'storage', 'S3', 'storage', now(), 'owner')", STORAGE_ID);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM pipeline.search_index_service WHERE service_name = ?", SERVICE);
        jdbcTemplate.update("DELETE FROM pipeline.search_index_type_status WHERE sync_type = 'PIPELINE_RUN'");
        jdbcTemplate.update("DELETE FROM pipeline.search_index_failed_entity WHERE service_name = ?", SERVICE);
        jdbcTemplate.update("DELETE FROM pipeline.datastorage WHERE datastorage_id = ?", STORAGE_ID);
        jdbcTemplate.update("DELETE FROM pipeline.pipeline_event WHERE object_id = ?", STORAGE_ID);
    }

    @Test
    void shouldWriteOutsideOfTheCallersTransaction() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            indexStatusDao.upsertService(SERVICE, POD, "0.16", Collections.emptyList(), DELAY,
                    TIME, TIME, TIME, null, null, StorageFilter.ALL);
            // another connection sees the row before the caller's transaction ends, so the row is not locked
            assertEquals(1, loadServicesFromAnotherConnection());
            transaction.setRollbackOnly();
        });

        assertEquals(1, loadServices().size());
    }

    @Test
    void shouldUpsertServiceAndDeleteStalePods() {
        indexStatusDao.upsertService(SERVICE, POD, "0.16", Arrays.asList("PIPELINE_RUN", S3_FILE), DELAY,
                TIME, TIME, null, null, null, StorageFilter.ALL);
        indexStatusDao.upsertService(SERVICE, POD, "0.16", Collections.singletonList(S3_FILE), DELAY,
                TIME, TIME.plusMinutes(1), TIME, null, "S3_FILE: 1 of 2",
                StorageFilter.of(MIN_DOCUMENTS, "", "tier=large", "", ""));
        indexStatusDao.upsertService(SERVICE, "pod-0", "0.16", Collections.emptyList(), DELAY,
                TIME, TIME.minusHours(1), null, null, null, null);

        final List<Map<String, Object>> rows = loadServices();
        assertEquals(2, rows.size());
        final Map<String, Object> pod = rows.get(1);
        assertEquals(POD, pod.get("pod_name"));
        assertEquals("{S3_FILE}", pod.get("synchronizers"));
        assertEquals("S3_FILE: 1 of 2", pod.get("activity"));
        assertEquals(DELAY, ((Number) pod.get("scheduler_delay")).longValue());
        assertEquals(MIN_DOCUMENTS, ((Number) pod.get("storage_min_documents")).longValue());
        assertNull(pod.get("storage_max_documents"));
        assertEquals("tier=large", pod.get("storage_include"));
        assertNull(pod.get("storage_exclude"));
        assertEquals(Boolean.FALSE, pod.get("storage_unsized"));
        assertEquals(Boolean.TRUE, rows.get(0).get("storage_unsized"));
        assertEquals("{}", rows.get(0).get("synchronizers"));

        indexStatusDao.deleteStalePods(SERVICE, POD, TIME);

        final List<Map<String, Object>> left = loadServices();
        assertEquals(1, left.size());
        assertEquals(POD, left.get(0).get("pod_name"));
    }

    @Test
    void shouldRecordStorageIndexing() {
        jdbcTemplate.update("INSERT INTO pipeline.search_index_storage_status (datastorage_id, reindex_requested) "
                + "VALUES (?, TRUE)", STORAGE_ID);
        assertEquals(Collections.singletonList(STORAGE_ID), indexStatusDao.loadReindexRequested());

        indexStatusDao.startStorage(STORAGE_ID, S3_FILE, SERVICE, TIME);
        Map<String, Object> row = loadStorage();
        assertEquals(IndexSyncStatus.RUNNING.name(), row.get("status"));
        assertFalse((Boolean) row.get("reindex_requested"));
        assertTrue(indexStatusDao.loadReindexRequested().isEmpty());

        indexStatusDao.failStorage(STORAGE_ID, S3_FILE, SERVICE, TIME, TIME.plusSeconds(1), "Expired token");
        indexStatusDao.failStorage(STORAGE_ID, S3_FILE, SERVICE, TIME, TIME.plusSeconds(2), "Expired token");
        row = loadStorage();
        assertEquals(IndexSyncStatus.FAILED.name(), row.get("status"));
        assertEquals(2, ((Number) row.get("consecutive_failures")).intValue());
        assertEquals("Expired token", row.get("last_error"));
        assertEquals(TWO_SECONDS_MS, ((Number) row.get("duration_ms")).longValue());
        assertNull(row.get("last_success"));

        indexStatusDao.finishStorage(STORAGE_ID, S3_FILE, SERVICE, TIME, TIME.plusSeconds(3), DOCUMENTS);
        row = loadStorage();
        assertEquals(IndexSyncStatus.SUCCESS.name(), row.get("status"));
        assertEquals(0, ((Number) row.get("consecutive_failures")).intValue());
        assertNull(row.get("last_error"));
        assertEquals(DOCUMENTS, ((Number) row.get("documents")).longValue());
        assertEquals(row.get("last_finished"), row.get("last_success"));

        indexStatusDao.updateStorage(STORAGE_ID, "NFS_FILE_OBSERVER", SERVICE, TIME.plusHours(1));
        row = loadStorage();
        assertEquals(S3_FILE, row.get("sync_type"));
        assertEquals(IndexSyncStatus.SUCCESS.name(), row.get("status"));
        assertTrue(row.get("last_update") != null);

        indexStatusDao.excludeStorage(STORAGE_ID, S3_FILE, SERVICE, TIME.plusHours(2));
        assertEquals(IndexSyncStatus.EXCLUDED.name(), loadStorage().get("status"));
    }

    @Test
    void shouldLoadLastSuccessOfIndexedStorages() {
        indexStatusDao.startStorage(STORAGE_ID, S3_FILE, SERVICE, TIME);
        assertTrue(indexStatusDao.loadLastSuccess().isEmpty());

        indexStatusDao.finishStorage(STORAGE_ID, S3_FILE, SERVICE, TIME, TIME.plusSeconds(1), DOCUMENTS);

        assertEquals(Collections.singletonMap(STORAGE_ID, TIME.plusSeconds(1)), indexStatusDao.loadLastSuccess());
    }

    @Test
    void shouldKeepTheStateOfAnInPlacePass() {
        assertTrue(indexStatusDao.loadIndexState(STORAGE_ID).isEmpty());
        indexStatusDao.startStorage(STORAGE_ID, S3_FILE, SERVICE, TIME);

        indexStatusDao.saveIndexBuilt(STORAGE_ID, S3_FILE, SERVICE, "abcde-cp-s3-file-1", "hash");
        indexStatusDao.startPass(STORAGE_ID, TIME);
        indexStatusDao.savePosition(STORAGE_ID, "data/k");

        StorageIndexState state = indexStatusDao.loadIndexState(STORAGE_ID).get();
        assertEquals("abcde-cp-s3-file-1", state.getIndexName());
        assertEquals("hash", state.getMappingHash());
        assertEquals(TIME, state.getPassStarted());
        assertEquals("data/k", state.getListingPosition());

        indexStatusDao.finishPass(STORAGE_ID);
        state = indexStatusDao.loadIndexState(STORAGE_ID).get();
        assertNull(state.getPassStarted());
        assertNull(state.getListingPosition());
        indexStatusDao.savePosition(STORAGE_ID, "data/z");
        assertNull(indexStatusDao.loadIndexState(STORAGE_ID).get().getListingPosition());

        indexStatusDao.startPass(STORAGE_ID, TIME);
        indexStatusDao.saveIndexBuilt(STORAGE_ID, S3_FILE, SERVICE, "fghij-cp-s3-file-1", "hash2");
        state = indexStatusDao.loadIndexState(STORAGE_ID).get();
        assertEquals("fghij-cp-s3-file-1", state.getIndexName());
        assertNull(state.getPassStarted());
    }

    @Test
    void shouldUpsertTypeAndKeepLastSuccessOfFailedPass() {
        indexStatusDao.upsertType(type(IndexSyncStatus.SUCCESS, TIME), SERVICE);
        indexStatusDao.upsertType(type(IndexSyncStatus.FAILED, TIME.plusMinutes(1)), SERVICE);

        final Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT * FROM pipeline.search_index_type_status WHERE sync_type = 'PIPELINE_RUN'");
        assertEquals(IndexSyncStatus.FAILED.name(), row.get("status"));
        assertEquals("1 document is not indexed", row.get("last_error"));
        assertEquals(EVENTS, ((Number) row.get("events_loaded")).longValue());
        assertTrue(((java.util.Date) row.get("last_success")).before((java.util.Date) row.get("last_finished")));
    }

    @Test
    void shouldUpsertAndDeleteFailedEntities() {
        indexStatusDao.upsertFailedEntity("RUN", 1L, 1, TIME, TIME, false, "Broken pipe", SERVICE);
        indexStatusDao.upsertFailedEntity("RUN", 1L, 3, TIME, TIME.plusMinutes(2), true, "Broken pipe", SERVICE);
        indexStatusDao.upsertFailedEntity("RUN", 2L, 1, TIME, TIME, false, "Broken pipe", SERVICE);

        final Map<String, Object> dropped = jdbcTemplate.queryForMap(
                "SELECT * FROM pipeline.search_index_failed_entity WHERE object_id = 1");
        assertEquals(3, ((Number) dropped.get("attempts")).intValue());
        assertTrue((Boolean) dropped.get("dropped"));

        indexStatusDao.deleteFailedEntity("RUN", 2L);
        indexStatusDao.upsertFailedEntity("RUN", 3L, 1, TIME, TIME, false, "Broken pipe", SERVICE);
        indexStatusDao.deleteStaleFailedEntities(TIME.plusMinutes(1), TIME);
        assertEquals(2L, countFailedEntities());
        indexStatusDao.deleteStaleFailedEntities(TIME.plusMinutes(1), TIME.plusSeconds(1));
        assertEquals(1L, countFailedEntities());
        indexStatusDao.deleteStaleFailedEntities(TIME.plusMinutes(3), TIME.plusSeconds(1));
        assertEquals(0L, countFailedEntities());
    }

    private SyncTypeStatus type(final IndexSyncStatus status, final LocalDateTime finished) {
        return SyncTypeStatus.builder()
                .syncType("PIPELINE_RUN")
                .status(status)
                .started(finished.minusSeconds(1))
                .finished(finished)
                .documents(DOCUMENTS)
                .failed(status == IndexSyncStatus.FAILED ? 1L : 0L)
                .eventsLoaded(EVENTS)
                .error(status == IndexSyncStatus.FAILED ? "1 document is not indexed" : null)
                .build();
    }

    private List<Map<String, Object>> loadServices() {
        return jdbcTemplate.queryForList("SELECT service_name, pod_name, scheduler_delay, activity, "
                + "synchronizers::text AS synchronizers FROM pipeline.search_index_service ORDER BY pod_name");
    }

    private int loadServicesFromAnotherConnection() {
        try (java.sql.Connection connection = dataSource.getConnection();
             java.sql.PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM pipeline.search_index_service WHERE service_name = ?")) {
            statement.setString(1, SERVICE);
            try (java.sql.ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> loadStorage() {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM pipeline.search_index_storage_status WHERE datastorage_id = ?", STORAGE_ID);
    }

    private long countFailedEntities() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM pipeline.search_index_failed_entity", Long.class);
    }
}
