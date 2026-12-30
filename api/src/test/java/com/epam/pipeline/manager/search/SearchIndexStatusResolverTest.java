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
import com.epam.pipeline.entity.search.index.SearchIndexCoverage;
import com.epam.pipeline.entity.search.index.SearchIndexDisplayStatus;
import com.epam.pipeline.entity.search.index.SearchIndexService;
import com.epam.pipeline.entity.search.index.SearchIndexServiceStorages;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.entity.search.index.SearchIndexSyncStatus;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class SearchIndexStatusResolverTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 12, 0, 0);
    private static final int STALE_HOURS = 72;
    private static final int TIMEOUT_SEC = 300;
    private static final String MAIN = "cp-search-srv";
    private static final String OBSERVER = "cp-search-srv-nfs-observer-only";
    private static final String NFS_ONLY = "cp-search-srv-nfs-only";

    private final SearchIndexService mainService = service(MAIN, "main-1", NOW.minusSeconds(10),
            "S3_FILE", "AZ_BLOB_FILE", "GS_FILE", "PIPELINE_RUN", "NFS_STORAGE");
    private final SearchIndexService observerService = service(OBSERVER, "observer-1", NOW.minusSeconds(10),
            SearchIndexStatusResolver.NFS_FILE_OBSERVER);

    @Test
    public void shouldMarkServicesAliveByHeartbeat() {
        final SearchIndexService down = service(NFS_ONLY, "nfs-1", NOW.minusSeconds(TIMEOUT_SEC + 1), "NFS_FILE");
        final SearchIndexService never = service(NFS_ONLY, "nfs-2", null, "NFS_FILE");

        final List<SearchIndexService> services = resolver(mainService, down, never).getServices();

        assertThat(services).extracting(SearchIndexService::isAlive).containsExactly(true, false, false);
    }

    @Test
    public void shouldShowIncrementalCoverageOfNfsHandledByObserverOnly() {
        final SearchIndexCoverage nfs = coverage(resolver(mainService, observerService), "NFS_FILE");

        assertThat(nfs.getServices()).isEmpty();
        assertThat(nfs.getIncrementalServices()).containsExactly(OBSERVER);
        assertThat(nfs.getDownServices()).isEmpty();
        assertThat(nfs.isDuplicated()).isFalse();
    }

    @Test
    public void shouldShowDuplicatedCoverageWhenTwoPodsIndexTheSameType() {
        final SearchIndexService secondMain = mainService.toBuilder().podName("main-2").build();

        final SearchIndexCoverage s3 = coverage(resolver(mainService, secondMain), "S3_FILE");

        assertThat(s3.getServices()).containsExactly(MAIN);
        assertThat(s3.isDuplicated()).isTrue();
        assertThat(s3.isSplit()).isFalse();
        assertThat(s3.isUncovered()).isFalse();
    }

    @Test
    public void shouldNotShowDuplicatedCoverageWhenServicesSplitTheStorages() {
        final SearchIndexService large = service("cp-search-srv-large", "large-1", NOW.minusSeconds(10),
                "S3_FILE").toBuilder().storageFilter(filter(1000L, null, false)).build();
        final SearchIndexService small = mainService.toBuilder()
                .storageFilter(filter(0L, 1000L, true)).build();

        final SearchIndexCoverage s3 = coverage(resolver(small, large), "S3_FILE");

        assertThat(s3.getServices()).containsExactly(MAIN, "cp-search-srv-large");
        assertThat(s3.isDuplicated()).isFalse();
        assertThat(s3.isSplit()).isTrue();
        assertThat(s3.isUncovered()).isFalse();
        // the other types of the main service are not split
        assertThat(coverage(resolver(small, large), "PIPELINE_RUN").isSplit()).isFalse();
    }

    @Test
    public void shouldShowOverlappingAndUncoveredSplits() {
        final SearchIndexService large = service("cp-search-srv-large", "large-1", NOW.minusSeconds(10),
                "S3_FILE").toBuilder().storageFilter(filter(500L, null, false)).build();
        final SearchIndexService small = mainService.toBuilder()
                .storageFilter(filter(0L, 1000L, false)).build();

        final SearchIndexCoverage s3 = coverage(resolver(small, large), "S3_FILE");

        assertThat(s3.isDuplicated()).isTrue();
        // no service takes the storages not indexed yet
        assertThat(s3.isUncovered()).isTrue();
    }

    @Test
    public void shouldIgnoreTheSplitOfServicesThatAreDown() {
        final SearchIndexService large = service("cp-search-srv-large", "large-1", NOW.minusDays(1),
                "S3_FILE").toBuilder().storageFilter(filter(1000L, null, false)).build();
        final SearchIndexService small = mainService.toBuilder()
                .storageFilter(filter(0L, 1000L, true)).build();

        assertThat(coverage(resolver(small, large), "S3_FILE").isUncovered()).isTrue();
    }

    @Test
    public void shouldShowDownServicesOnlyWhenNoPodOfTheServiceIsAlive() {
        final SearchIndexService oldMainPod = mainService.toBuilder().podName("main-0")
                .heartbeat(NOW.minusDays(1)).build();
        final SearchIndexService nfsOnly = service(NFS_ONLY, "nfs-1", NOW.minusDays(1), "NFS_FILE");

        final SearchIndexStatusResolver resolver = resolver(mainService, oldMainPod, nfsOnly);

        assertThat(coverage(resolver, "S3_FILE").getDownServices()).isEmpty();
        assertThat(coverage(resolver, "NFS_FILE").getDownServices()).containsExactly(NFS_ONLY);
        assertThat(coverage(resolver, "TOOL").getServices()).isEmpty();
    }

    @Test
    public void shouldNotListPipelineCodeAsSyncType() {
        assertThat(resolver(mainService).getCoverage())
                .extracting(SearchIndexCoverage::getSyncType)
                .contains("S3_FILE", "NFS_FILE", "PIPELINE")
                .doesNotContain("PIPELINE_CODE");
    }

    @Test
    public void shouldResolveUpToDateAndOutdated() {
        final SearchIndexStatusResolver resolver = resolver(mainService);

        assertThat(display(resolver, s3Status(SearchIndexSyncStatus.SUCCESS, NOW.minusHours(STALE_HOURS - 1))))
                .isEqualTo(SearchIndexDisplayStatus.UP_TO_DATE);
        assertThat(display(resolver, s3Status(SearchIndexSyncStatus.SUCCESS, NOW.minusHours(STALE_HOURS + 1))))
                .isEqualTo(SearchIndexDisplayStatus.OUTDATED);
    }

    @Test
    public void shouldResolveNeverIndexed() {
        assertThat(display(resolver(mainService), s3Status(null, null)))
                .isEqualTo(SearchIndexDisplayStatus.NEVER_INDEXED);
    }

    @Test
    public void shouldResolveFailedAndExcluded() {
        final SearchIndexStatusResolver resolver = resolver(mainService);

        assertThat(display(resolver, s3Status(SearchIndexSyncStatus.FAILED, NOW)))
                .isEqualTo(SearchIndexDisplayStatus.FAILED);
        assertThat(display(resolver, s3Status(SearchIndexSyncStatus.EXCLUDED, null)))
                .isEqualTo(SearchIndexDisplayStatus.EXCLUDED);
    }

    @Test
    public void shouldResolveIndexingOnlyWhileTheWritingServiceIsAlive() {
        final SearchIndexStorageStatus running = s3Status(SearchIndexSyncStatus.RUNNING, NOW.minusHours(1));

        assertThat(display(resolver(mainService), running)).isEqualTo(SearchIndexDisplayStatus.INDEXING);
        assertThat(display(resolver(mainService), running.toBuilder().serviceName(NFS_ONLY).build()))
                .isEqualTo(SearchIndexDisplayStatus.UP_TO_DATE);
    }

    @Test
    public void shouldNotResolveIndexingInterruptedByPodRestart() {
        final SearchIndexService restarted = mainService.toBuilder().started(NOW.minusMinutes(5)).build();
        final SearchIndexStorageStatus running = s3Status(SearchIndexSyncStatus.RUNNING, NOW.minusHours(1))
                .toBuilder()
                .lastStarted(NOW.minusMinutes(10))
                .build();

        assertThat(display(resolver(restarted), running)).isEqualTo(SearchIndexDisplayStatus.UP_TO_DATE);
        assertThat(display(resolver(restarted), running.toBuilder().lastStarted(NOW.minusMinutes(1)).build()))
                .isEqualTo(SearchIndexDisplayStatus.INDEXING);
    }

    @Test
    public void shouldResolveNoServiceAndServiceDown() {
        final SearchIndexStorageStatus nfs = SearchIndexStorageStatus.builder()
                .storageType(DataStorageType.NFS)
                .status(SearchIndexSyncStatus.SUCCESS)
                .lastSuccess(NOW)
                .build();
        final SearchIndexService nfsOnlyDown = service(NFS_ONLY, "nfs-1", NOW.minusDays(1), "NFS_FILE");

        assertThat(display(resolver(mainService), nfs)).isEqualTo(SearchIndexDisplayStatus.NO_SERVICE);
        assertThat(display(resolver(mainService, nfsOnlyDown), nfs)).isEqualTo(SearchIndexDisplayStatus.SERVICE_DOWN);
        assertThat(display(resolver(mainService, observerService), nfs))
                .isEqualTo(SearchIndexDisplayStatus.INCREMENTAL);
    }

    @Test
    public void shouldResolveNotIndexedStorageTypesAsNoService() {
        final SearchIndexStorageStatus omics = SearchIndexStorageStatus.builder()
                .storageType(DataStorageType.AWS_OMICS_SEQ)
                .build();

        assertThat(SearchIndexStatusResolver.fileSyncType(DataStorageType.AWS_OMICS_SEQ)).isEmpty();
        assertThat(SearchIndexStatusResolver.fileSyncType(DataStorageType.AZ)).hasValue("AZ_BLOB_FILE");
        assertThat(display(resolver(mainService), omics)).isEqualTo(SearchIndexDisplayStatus.NO_SERVICE);
    }

    private SearchIndexStatusResolver resolver(final SearchIndexService... services) {
        return new SearchIndexStatusResolver(Arrays.asList(services), NOW, STALE_HOURS, TIMEOUT_SEC);
    }

    private static SearchIndexCoverage coverage(final SearchIndexStatusResolver resolver, final String syncType) {
        return resolver.getCoverage().stream()
                .filter(coverage -> coverage.getSyncType().equals(syncType))
                .findFirst()
                .orElseThrow(IllegalStateException::new);
    }

    private static SearchIndexDisplayStatus display(final SearchIndexStatusResolver resolver,
                                                    final SearchIndexStorageStatus status) {
        return resolver.resolve(status).getDisplayStatus();
    }

    private static SearchIndexStorageStatus s3Status(final SearchIndexSyncStatus status,
                                                     final LocalDateTime lastSuccess) {
        return SearchIndexStorageStatus.builder()
                .storageType(DataStorageType.S3)
                .status(status)
                .serviceName(MAIN)
                .lastSuccess(lastSuccess)
                .build();
    }

    private static SearchIndexServiceStorages filter(final long min, final Long max, final boolean unsized) {
        return SearchIndexServiceStorages.builder().minDocuments(min).maxDocuments(max).unsized(unsized).build();
    }

    private static SearchIndexService service(final String name, final String pod, final LocalDateTime heartbeat,
                                              final String... synchronizers) {
        return SearchIndexService.builder()
                .serviceName(name)
                .podName(pod)
                .heartbeat(heartbeat)
                .synchronizers(synchronizers.length == 0 ? Collections.emptyList() : Arrays.asList(synchronizers))
                .build();
    }
}
