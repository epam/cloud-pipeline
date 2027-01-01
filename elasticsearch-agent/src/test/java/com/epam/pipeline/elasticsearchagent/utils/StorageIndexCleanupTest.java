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

package com.epam.pipeline.elasticsearchagent.utils;

import com.epam.pipeline.elasticsearchagent.model.status.IndexInfo;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StorageIndexCleanupTest {

    private static final String PREFIX = "cp-s3-file";
    private static final long NOW = Duration.ofDays(10).toMillis();
    private static final long OLD = NOW - StorageIndexCleanup.MIN_AGE.plusHours(1).toMillis();
    private static final long RECENT = NOW - Duration.ofHours(1).toMillis();
    private static final List<Long> STORAGES = Arrays.asList(1L, 2L);

    private final ElasticsearchServiceClient client = mock(ElasticsearchServiceClient.class);

    @Test
    void shouldDeleteTheOldUnaliasedBuildsAndTheIndexesOfDeletedStorages() {
        when(client.listIndices("*" + PREFIX + "-*")).thenReturn(Arrays.asList(
                index("abcde-cp-s3-file-1", OLD, "cp-s3-file-1"),
                index("fghij-cp-s3-file-1", OLD),
                index("klmno-cp-s3-file-2", RECENT),
                index("pqrst-cp-s3-file-3", OLD, "cp-s3-file-3"),
                index("cp-s3-file-4", OLD),
                index("cp-s3-file-2", OLD),
                index("uvwxy-cp-s3-file-1-copy", OLD),
                index("abcde-cp-gs3-file-1", OLD)));

        final List<String> deleted = StorageIndexCleanup.run(client, PREFIX, STORAGES, NOW,
                StorageIndexCleanup.MIN_AGE);

        assertThat(deleted).containsExactly("fghij-cp-s3-file-1", "pqrst-cp-s3-file-3", "cp-s3-file-4");
        deleted.forEach(name -> verify(client).deleteIndex(name));
    }

    @Test
    void shouldDeleteTheBuildsOfItsOwnStoragesOnly() {
        when(client.listIndices("*" + PREFIX + "-*")).thenReturn(Arrays.asList(
                index("fghij-cp-s3-file-1", OLD),
                index("klmno-cp-s3-file-2", OLD),
                index("pqrst-cp-s3-file-3", OLD, "cp-s3-file-3")));

        // storage 2 belongs to another service, which may still be building it; 3 was deleted
        final List<String> deleted = StorageIndexCleanup.run(client, PREFIX, STORAGES,
                Collections.singletonList(1L), false, NOW, StorageIndexCleanup.MIN_AGE);

        assertThat(deleted).containsExactly("fghij-cp-s3-file-1");
        verify(client, never()).deleteIndex("klmno-cp-s3-file-2");
        verify(client, never()).deleteIndex("pqrst-cp-s3-file-3");
    }

    @Test
    void shouldDeleteTheIndexesOfDeletedStoragesWhenItTakesTheUnsizedStorages() {
        when(client.listIndices("*" + PREFIX + "-*")).thenReturn(Arrays.asList(
                index("klmno-cp-s3-file-2", OLD),
                index("pqrst-cp-s3-file-3", OLD, "cp-s3-file-3")));

        final List<String> deleted = StorageIndexCleanup.run(client, PREFIX, STORAGES,
                Collections.singletonList(1L), true, NOW, StorageIndexCleanup.MIN_AGE);

        assertThat(deleted).containsExactly("pqrst-cp-s3-file-3");
    }

    @Test
    void shouldDeleteTheLiveIndexesOfTheExcludedStoragesItTakesWhateverTheirAge() {
        when(client.listIndices("*" + PREFIX + "-*")).thenReturn(Arrays.asList(
                index("abcde-cp-s3-file-1", RECENT, "cp-s3-file-1"),
                index("cp-s3-file-1", RECENT),
                index("fghij-cp-s3-file-1", RECENT),
                index("klmno-cp-s3-file-1", OLD),
                index("pqrst-cp-s3-file-2", OLD, "cp-s3-file-2"),
                index("uvwxy-cp-s3-file-3", OLD, "cp-s3-file-3")));

        // storage 1 is excluded and taken by the service; 2 is excluded and taken by another one; 3 is not excluded
        final List<String> deleted = StorageIndexCleanup.run(client, PREFIX, Arrays.asList(1L, 2L, 3L),
                Arrays.asList(1L, 3L), Arrays.asList(1L, 2L), false, NOW, StorageIndexCleanup.MIN_AGE);

        // a build behind no alias created recently may still be running: it waits for the min age
        assertThat(deleted).containsExactly("abcde-cp-s3-file-1", "cp-s3-file-1", "klmno-cp-s3-file-1");
        deleted.forEach(name -> verify(client).deleteIndex(name));
        verify(client, never()).deleteIndex("fghij-cp-s3-file-1");
    }

    @Test
    void shouldDeleteNothingWhenTheTypeHasNoStorages() {
        assertThat(StorageIndexCleanup.run(client, PREFIX, Collections.emptyList(), NOW,
                StorageIndexCleanup.MIN_AGE)).isEmpty();
        verify(client, never()).listIndices(anyString());
    }

    @Test
    void shouldGoOnWhenAnIndexFailsToBeDeleted() {
        when(client.listIndices("*" + PREFIX + "-*")).thenReturn(Arrays.asList(
                index("abcde-cp-s3-file-1", OLD), index("fghij-cp-s3-file-2", OLD)));
        doThrow(new IllegalStateException("failed")).when(client).deleteIndex("abcde-cp-s3-file-1");

        StorageIndexCleanup.run(client, PREFIX, STORAGES, NOW, StorageIndexCleanup.MIN_AGE);

        verify(client).deleteIndex("fghij-cp-s3-file-2");
    }

    private static IndexInfo index(final String name, final long created, final String... aliases) {
        return new IndexInfo(name, Arrays.asList(aliases), created);
    }
}
