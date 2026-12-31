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

import com.epam.pipeline.dao.datastorage.DataStorageDao;
import com.epam.pipeline.dao.region.CloudRegionDao;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.datastorage.aws.S3bucketDataStorage;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.search.index.SearchIndexFailedEntity;
import com.epam.pipeline.entity.search.index.SearchIndexService;
import com.epam.pipeline.entity.search.index.SearchIndexServiceStorages;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.entity.search.index.SearchIndexSyncStatus;
import com.epam.pipeline.entity.search.index.SearchIndexTypeStatus;
import com.epam.pipeline.test.creator.region.RegionCreatorUtils;
import com.epam.pipeline.test.jdbc.AbstractJdbcTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
public class SearchIndexStatusDaoTest extends AbstractJdbcTest {

    private static final String OWNER = "owner";
    private static final String SERVICE = "cp-search-srv";
    private static final String POD = "cp-search-srv-1";
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 12, 10, 12, 0, 0);
    private static final long DOCUMENTS = 42L;
    private static final long DURATION = 1000L;
    private static final long DELAY = 30000L;
    private static final long EVENTS = 1000L;

    @Autowired
    private SearchIndexStatusDao searchIndexStatusDao;
    @Autowired
    private DataStorageDao dataStorageDao;
    @Autowired
    private CloudRegionDao cloudRegionDao;
    @Autowired
    private DataSource dataSource;

    private S3bucketDataStorage indexedStorage;
    private S3bucketDataStorage newStorage;
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    public void setUp() {
        final AwsRegion region = RegionCreatorUtils.getDefaultAwsRegion();
        cloudRegionDao.create(region);
        indexedStorage = createStorage(region, "indexed-storage");
        newStorage = createStorage(region, "new-storage");
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Test
    public void shouldLoadStoragesWithAndWithoutStatus() {
        insertStorageStatus(indexedStorage.getId());

        final List<SearchIndexStorageStatus> statuses = searchIndexStatusDao.loadStorageStatuses().stream()
                .filter(status -> Arrays.asList(indexedStorage.getId(), newStorage.getId())
                        .contains(status.getStorageId()))
                .collect(Collectors.toList());

        assertThat(statuses).hasSize(2);
        final SearchIndexStorageStatus indexed = statuses.get(0);
        assertThat(indexed.getStorageName()).isEqualTo("indexed-storage");
        assertThat(indexed.getStorageType()).isEqualTo(DataStorageType.S3);
        assertThat(indexed.getSyncType()).isEqualTo("S3_FILE");
        assertThat(indexed.getStatus()).isEqualTo(SearchIndexSyncStatus.SUCCESS);
        assertThat(indexed.getServiceName()).isEqualTo(SERVICE);
        assertThat(indexed.getLastSuccess()).isEqualTo(TIME);
        assertThat(indexed.getDocuments()).isEqualTo(DOCUMENTS);
        assertThat(indexed.getDurationMs()).isEqualTo(DURATION);
        assertThat(indexed.getConsecutiveFailures()).isZero();
        assertThat(indexed.isReindexRequested()).isFalse();

        final SearchIndexStorageStatus notIndexed = statuses.get(1);
        assertThat(notIndexed.getStorageName()).isEqualTo("new-storage");
        assertThat(notIndexed.getStatus()).isNull();
        assertThat(notIndexed.getLastSuccess()).isNull();
        assertThat(notIndexed.getDocuments()).isNull();
    }

    @Test
    public void shouldRequestReindexForStorageWithAndWithoutStatus() {
        insertStorageStatus(indexedStorage.getId());

        searchIndexStatusDao.requestReindex(indexedStorage.getId());
        searchIndexStatusDao.requestReindex(newStorage.getId());
        searchIndexStatusDao.requestReindex(newStorage.getId());

        final SearchIndexStorageStatus indexed = searchIndexStatusDao.loadStorageStatus(indexedStorage.getId()).get();
        assertThat(indexed.isReindexRequested()).isTrue();
        assertThat(indexed.getStatus()).isEqualTo(SearchIndexSyncStatus.SUCCESS);
        final SearchIndexStorageStatus requested = searchIndexStatusDao.loadStorageStatus(newStorage.getId()).get();
        assertThat(requested.isReindexRequested()).isTrue();
        assertThat(requested.getStatus()).isNull();
    }

    @Test
    public void shouldDeleteStatusWithStorage() {
        insertStorageStatus(indexedStorage.getId());

        dataStorageDao.deleteDataStorage(indexedStorage.getId());

        assertThat(searchIndexStatusDao.loadStorageStatus(indexedStorage.getId())).isEqualTo(Optional.empty());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pipeline.search_index_storage_status WHERE datastorage_id = ?",
                Long.class, indexedStorage.getId())).isZero();
    }

    @Test
    public void shouldLoadServices() {
        jdbcTemplate.update("INSERT INTO pipeline.search_index_service (service_name, pod_name, version, "
                        + "synchronizers, scheduler_delay, started, heartbeat, activity) "
                        + "VALUES (?, ?, ?, ARRAY['S3_FILE', 'PIPELINE_RUN'], ?, ?, ?, ?)",
                SERVICE, POD, "0.16", DELAY, Timestamp.valueOf(TIME), Timestamp.valueOf(TIME), "S3_FILE 1 of 2");

        final List<SearchIndexService> services = searchIndexStatusDao.loadServices();

        assertThat(services).hasSize(1);
        final SearchIndexService service = services.get(0);
        assertThat(service.getServiceName()).isEqualTo(SERVICE);
        assertThat(service.getPodName()).isEqualTo(POD);
        assertThat(service.getSynchronizers()).containsExactly("S3_FILE", "PIPELINE_RUN");
        assertThat(service.getSchedulerDelay()).isEqualTo(DELAY);
        assertThat(service.getHeartbeat()).isEqualTo(TIME);
        assertThat(service.getCycleFinished()).isNull();
        assertThat(service.getActivity()).isEqualTo("S3_FILE 1 of 2");
        // a service that does not record its storage filter takes all storages
        assertThat(service.getStorageFilter()).isNull();
    }

    @Test
    public void shouldLoadTheStorageFilterOfAService() {
        jdbcTemplate.update("INSERT INTO pipeline.search_index_service (service_name, pod_name, synchronizers, "
                        + "storage_min_documents, storage_max_documents, storage_include, storage_exclude, "
                        + "storage_unsized) VALUES (?, ?, ARRAY['S3_FILE'], ?, ?, ?, ?, ?), "
                        + "(?, ?, ARRAY['S3_FILE'], 0, NULL, NULL, NULL, TRUE)",
                SERVICE, POD, 1000L, null, "tier=large", null, false, "cp-search-srv-all", POD);

        final List<SearchIndexService> services = searchIndexStatusDao.loadServices();

        assertThat(services).hasSize(2);
        assertThat(services.get(0).getStorageFilter()).isEqualTo(SearchIndexServiceStorages.builder()
                .minDocuments(1000L).include("tier=large").unsized(false).build());
        assertThat(services.get(1).getStorageFilter()).isNull();
    }

    @Test
    public void shouldLoadTypeStatuses() {
        jdbcTemplate.update("INSERT INTO pipeline.search_index_type_status (sync_type, status, service_name, "
                        + "last_success, documents, failed, events_loaded) VALUES (?, ?, ?, ?, ?, ?, ?)",
                "PIPELINE_RUN", "FAILED", SERVICE, Timestamp.valueOf(TIME), DOCUMENTS, 1L, EVENTS);

        final List<SearchIndexTypeStatus> statuses = searchIndexStatusDao.loadTypeStatuses();

        assertThat(statuses).hasSize(1);
        final SearchIndexTypeStatus status = statuses.get(0);
        assertThat(status.getSyncType()).isEqualTo("PIPELINE_RUN");
        assertThat(status.getStatus()).isEqualTo(SearchIndexSyncStatus.FAILED);
        assertThat(status.getFailed()).isEqualTo(1L);
        assertThat(status.getEventsLoaded()).isEqualTo(EVENTS);
        assertThat(status.getDurationMs()).isNull();
    }

    @Test
    public void shouldLoadLatestFailedEntitiesFirst() {
        insertFailedEntity(1L, TIME.minusHours(1), false);
        insertFailedEntity(2L, TIME, true);

        final List<SearchIndexFailedEntity> failed = searchIndexStatusDao.loadFailedEntities(1);

        assertThat(searchIndexStatusDao.countFailedEntities()).isEqualTo(2L);
        assertThat(failed).hasSize(1);
        assertThat(failed.get(0).getObjectId()).isEqualTo(2L);
        assertThat(failed.get(0).getObjectType()).isEqualTo("run");
        assertThat(failed.get(0).isDropped()).isTrue();
        assertThat(failed.get(0).getAttempts()).isEqualTo(3);
        assertThat(failed.get(0).getLastError()).isEqualTo("Broken pipe");
    }

    private S3bucketDataStorage createStorage(final AwsRegion region, final String name) {
        final S3bucketDataStorage storage = new S3bucketDataStorage(null, name, name);
        storage.setRegionId(region.getId());
        storage.setOwner(OWNER);
        dataStorageDao.createDataStorage(storage);
        return storage;
    }

    private void insertStorageStatus(final Long storageId) {
        jdbcTemplate.update("INSERT INTO pipeline.search_index_storage_status (datastorage_id, sync_type, status, "
                        + "service_name, last_started, last_finished, last_success, duration_ms, documents) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                storageId, "S3_FILE", "SUCCESS", SERVICE, Timestamp.valueOf(TIME), Timestamp.valueOf(TIME),
                Timestamp.valueOf(TIME), DURATION, DOCUMENTS);
    }

    private void insertFailedEntity(final Long id, final LocalDateTime lastFailed, final boolean dropped) {
        jdbcTemplate.update("INSERT INTO pipeline.search_index_failed_entity (object_type, object_id, attempts, "
                        + "first_failed, last_failed, dropped, last_error, service_name) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                "run", id, 3, Timestamp.valueOf(lastFailed), Timestamp.valueOf(lastFailed), dropped,
                "Broken pipe", SERVICE);
    }
}
