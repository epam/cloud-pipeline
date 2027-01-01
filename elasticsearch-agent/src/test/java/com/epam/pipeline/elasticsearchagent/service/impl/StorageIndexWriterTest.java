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

import com.epam.pipeline.elasticsearchagent.model.status.StorageIndexState;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.utils.FileIndexSettings;
import com.epam.pipeline.elasticsearchagent.utils.IndexShards;
import com.epam.pipeline.elasticsearchagent.utils.StorageFileIds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StorageIndexWriterTest {

    private static final Long STORAGE_ID = 7L;
    private static final String ALIAS = "cp-s3-file-7";
    private static final String CURRENT = "abcde-cp-s3-file-7";
    private static final String MAPPING = "classpath:/templates/storage_file.json";
    private static final String SYNC_TYPE = "S3_FILE";
    private static final long DOCUMENTS = 42L;
    private static final int DOCUMENTS_PER_SHARD = 10;
    private static final int MAX_SHARDS = 5;
    private static final StorageIndexWriter.Written WRITTEN = new StorageIndexWriter.Written(DOCUMENTS, 0);
    private static final FileIndexSettings SETTINGS = FileIndexSettings.of("30s", "async", "30s");
    private static final FileIndexSettings REFRESH_OFF = FileIndexSettings.of("30s", "async", "30s", true);
    private static final String REFRESH_INTERVAL = "index.refresh_interval";

    private final ElasticsearchServiceClient client = mock(ElasticsearchServiceClient.class);
    private final ElasticIndexService indexService = mock(ElasticIndexService.class);
    private final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
    private final StorageIndexWriter writer = new StorageIndexWriter(client, indexService, () -> recorder);
    private String mappingHash;

    @BeforeEach
    void setUp() throws Exception {
        when(indexService.readMapping(MAPPING)).thenReturn("{\"mappings\": {}}");
        when(client.getIndexNamesByAlias(ALIAS)).thenReturn(Collections.singletonList(CURRENT));
        // the hash the writer records for this mapping, read from its first rebuild
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.empty());
        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);
        final ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(recorder).indexBuilt(eq(STORAGE_ID), eq(SYNC_TYPE), anyString(), hash.capture());
        mappingHash = hash.getValue();
        org.mockito.Mockito.clearInvocations(client, indexService, recorder);
    }

    @Test
    void shouldRebuildAStorageWithoutRecordedIndex() {
        final AtomicReference<String> written = new AtomicReference<>();

        final long indexed = writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            written.set(index);
            assertNull(resumeFrom);
            return WRITTEN;
        });

        assertEquals(DOCUMENTS, indexed);
        assertTrue(written.get().endsWith("-" + ALIAS) && !written.get().equals(CURRENT));
        final InOrder order = inOrder(client, recorder);
        order.verify(client).updateRefreshInterval(written.get(), "-1");
        order.verify(client).updateRefreshInterval(written.get(), null);
        order.verify(client).moveIndexAlias(ALIAS, written.get(), Collections.singletonList(CURRENT));
        order.verify(recorder).indexBuilt(STORAGE_ID, SYNC_TYPE, written.get(), mappingHash);
        order.verify(client).deleteIndex(CURRENT);
        verify(client, never()).deleteDocumentsBefore(anyString(), anyString(), anyLong());
    }

    @Test
    void shouldBuildTheNewIndexOfALargeStorageWithMoreShards() throws Exception {
        when(client.countDocuments(CURRENT)).thenReturn(2L * DOCUMENTS_PER_SHARD + 1);
        final AtomicReference<String> written = new AtomicReference<>();

        shardedWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            written.set(index);
            return WRITTEN;
        });

        verify(indexService).createIndexIfNotExist(written.get(), MAPPING, 3);
        verify(indexService, never()).createIndexIfNotExist(anyString(), anyString());
        verify(client).moveIndexAlias(ALIAS, written.get(), Collections.singletonList(CURRENT));
    }

    @Test
    void shouldBuildTheNewIndexOfASmallStorageWithTheShardsOfTheMapping() throws Exception {
        when(client.countDocuments(CURRENT)).thenReturn((long) DOCUMENTS_PER_SHARD);

        shardedWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        verify(indexService).createIndexIfNotExist(anyString(), eq(MAPPING));
        verify(indexService, never()).createIndexIfNotExist(anyString(), anyString(), anyInt());
    }

    @Test
    void shouldGiveTheShardsOfTheLargestIndexWhenTheAliasPointsToSeveral() throws Exception {
        final List<String> indexes = Arrays.asList("aaaaa-" + ALIAS, "bbbbb-" + ALIAS);
        when(client.getIndexNamesByAlias(ALIAS)).thenReturn(indexes);
        when(client.countDocuments(indexes.get(0))).thenReturn(1L);
        when(client.countDocuments(indexes.get(1))).thenReturn(3L * DOCUMENTS_PER_SHARD + 1);

        shardedWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        verify(indexService).createIndexIfNotExist(anyString(), eq(MAPPING), eq(4));
    }

    @Test
    void shouldBuildWithTheShardsOfTheMappingWhenTheCountFails() throws Exception {
        when(client.countDocuments(CURRENT)).thenThrow(new IllegalStateException("timeout"));

        final long indexed = shardedWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> WRITTEN);

        assertEquals(DOCUMENTS, indexed);
        verify(indexService).createIndexIfNotExist(anyString(), eq(MAPPING));
        verify(client).deleteIndex(CURRENT);
    }

    @Test
    void shouldNotCountTheDocumentsOfANewStorageNorOfAnInPlacePass() {
        when(client.getIndexNamesByAlias(ALIAS)).thenReturn(Collections.emptyList());
        shardedWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        when(client.getIndexNamesByAlias(ALIAS)).thenReturn(Collections.singletonList(CURRENT));
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        shardedWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        verify(client, never()).countDocuments(anyString());
    }

    @Test
    void shouldBuildWithTheShardsOfTheMappingWhenTheyCannotBeSetInIt() throws Exception {
        when(client.countDocuments(CURRENT)).thenReturn(2L * DOCUMENTS_PER_SHARD + 1);
        doThrow(new IllegalArgumentException("not JSON")).when(indexService)
                .createIndexIfNotExist(anyString(), anyString(), anyInt());

        final long indexed = shardedWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> WRITTEN);

        assertEquals(DOCUMENTS, indexed);
        verify(indexService).createIndexIfNotExist(anyString(), eq(MAPPING));
    }

    @Test
    void shouldGiveTheDocumentsOfTheIndexAfterAResumedPass() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash,
                LocalDateTime.now(ZoneOffset.UTC).minusHours(1), "a/position")));
        when(client.countDocuments(CURRENT)).thenReturn(DOCUMENTS * DOCUMENTS);

        final long indexed = writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        // the pass wrote the documents after the position only
        assertEquals(DOCUMENTS * DOCUMENTS, indexed);
        verify(client).refreshIndex(CURRENT);
    }

    @Test
    void shouldGiveTheWrittenDocumentsWhenTheIndexCannotBeCountedAfterAResumedPass() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash,
                LocalDateTime.now(ZoneOffset.UTC).minusHours(1), "a/position")));
        when(client.countDocuments(CURRENT)).thenThrow(new IllegalStateException("timeout"));

        assertEquals(DOCUMENTS, writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN));
    }

    @Test
    void shouldNotCountTheIndexAfterAPassFromTheStart() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));

        assertEquals(DOCUMENTS, writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN));
        verify(client, never()).countDocuments(anyString());
    }

    /** One shard per 10 documents, at most 5. */
    private StorageIndexWriter shardedWriter() {
        return new StorageIndexWriter(client, indexService, () -> recorder,
                new IndexShards(DOCUMENTS_PER_SHARD, MAX_SHARDS));
    }

    @Test
    void shouldRebuildWhenTheMappingOrTheIndexChanged() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state("another hash", null, null)));
        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);
        verify(client).deleteIndex(CURRENT);

        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(StorageIndexState.builder()
                .indexName("other-cp-s3-file-7").mappingHash(mappingHash).build()));
        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);
        verify(client, never()).deleteDocumentsBefore(anyString(), anyString(), anyLong());
    }

    @Test
    void shouldUpdateTheRecordedIndexInPlaceAndDeleteTheFilesGone() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        final LocalDateTime before = LocalDateTime.now(ZoneOffset.UTC);

        final long indexed = writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            assertEquals(CURRENT, index);
            assertNull(resumeFrom);
            return WRITTEN;
        });

        assertEquals(DOCUMENTS, indexed);
        final ArgumentCaptor<LocalDateTime> started = ArgumentCaptor.forClass(LocalDateTime.class);
        final ArgumentCaptor<Long> sweptBefore = ArgumentCaptor.forClass(Long.class);
        final InOrder order = inOrder(client, recorder);
        order.verify(recorder).passStarted(eq(STORAGE_ID), started.capture());
        order.verify(client).deleteDocumentsBefore(eq(CURRENT), eq(StorageFileIds.INDEXED_AT_FIELD),
                sweptBefore.capture());
        order.verify(recorder).passFinished(STORAGE_ID);
        assertTrue(!started.getValue().isBefore(before.minusSeconds(1)));
        assertEquals(started.getValue().minus(StorageIndexWriter.CLOCK_MARGIN).toInstant(ZoneOffset.UTC)
                .toEpochMilli(), sweptBefore.getValue());
        verify(client, never()).moveIndexAlias(anyString(), anyString(), any());
        verify(client, never()).deleteIndex(anyString());
    }

    @Test
    void shouldResumeAnInterruptedPassWithItsStartAndPosition() {
        final LocalDateTime started = LocalDateTime.parse("2026-12-10T12:00:00");
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, started, "data/k")));
        final AtomicReference<String> resumedFrom = new AtomicReference<>();

        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            resumedFrom.set(resumeFrom);
            return WRITTEN;
        });

        assertEquals("data/k", resumedFrom.get());
        verify(recorder, never()).passStarted(any(), any());
        verify(client).deleteDocumentsBefore(CURRENT, StorageFileIds.INDEXED_AT_FIELD,
                started.minus(StorageIndexWriter.CLOCK_MARGIN).toInstant(ZoneOffset.UTC).toEpochMilli());
    }

    @Test
    void shouldKeepTheDocumentsAndThePassWhenAnInPlacePassFails() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));

        assertThrows(IllegalStateException.class, () -> writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> {
                throw new IllegalStateException("listing failed");
            }));

        verify(recorder).passStarted(eq(STORAGE_ID), any());
        verify(client, never()).deleteDocumentsBefore(anyString(), anyString(), anyLong());
        verify(recorder, never()).passFinished(any());
        verify(client, never()).deleteIndex(anyString());
    }

    @Test
    void shouldDropAPendingInPlacePassBeforeARebuildLists() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(
                state("another hash", LocalDateTime.parse("2026-12-10T12:00:00"), "data/k")));

        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            verify(recorder).passFinished(STORAGE_ID);
            assertNull(resumeFrom);
            return WRITTEN;
        });

        verify(recorder).indexBuilt(eq(STORAGE_ID), eq(SYNC_TYPE), anyString(), eq(mappingHash));
    }

    @Test
    void shouldNotDeleteTheFilesGoneWhenSomeDocumentsFailed() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));

        final long indexed = writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> new StorageIndexWriter.Written(DOCUMENTS, 1));

        assertEquals(DOCUMENTS, indexed);
        verify(client, never()).deleteDocumentsBefore(anyString(), anyString(), anyLong());
        verify(recorder).passFinished(STORAGE_ID);
    }

    @Test
    void shouldFinishThePassWhenTheDeletionOfTheFilesGoneFails() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        when(client.deleteDocumentsBefore(anyString(), anyString(), anyLong()))
                .thenThrow(new IllegalStateException("timed out"));

        assertEquals(DOCUMENTS, writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN));

        verify(recorder).passFinished(STORAGE_ID);
    }

    @Test
    void shouldRebuildAndMoveTheAliasFromEveryIndexWhenItPointsToSeveral() {
        final List<String> both = Arrays.asList(CURRENT, "fghij-cp-s3-file-7");
        when(client.getIndexNamesByAlias(ALIAS)).thenReturn(both);
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        final AtomicReference<String> written = new AtomicReference<>();

        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            written.set(index);
            return WRITTEN;
        });

        verify(client).moveIndexAlias(ALIAS, written.get(), both);
        verify(client).deleteIndex(CURRENT);
        verify(client).deleteIndex("fghij-cp-s3-file-7");
        verify(client, never()).deleteDocumentsBefore(anyString(), anyString(), anyLong());
    }

    @Test
    void shouldKeepTheNewIndexWhenTheFormerOneFailsToBeDeleted() {
        doThrow(new IllegalStateException("failed")).when(client).deleteIndex(CURRENT);
        doReturn(true).when(client).isIndexExists(anyString());

        assertEquals(DOCUMENTS, writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN));

        verify(client).deleteIndex(anyString());
        verify(recorder).indexBuilt(eq(STORAGE_ID), eq(SYNC_TYPE), anyString(), eq(mappingHash));
    }

    @Test
    void shouldDeleteTheNewIndexWhenARebuildFails() {
        doReturn(true).when(client).isIndexExists(anyString());

        assertThrows(IllegalStateException.class, () -> writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> {
                throw new IllegalStateException("listing failed");
            }));

        final ArgumentCaptor<String> deleted = ArgumentCaptor.forClass(String.class);
        verify(client).deleteIndex(deleted.capture());
        assertTrue(deleted.getValue().endsWith("-" + ALIAS) && !deleted.getValue().equals(CURRENT));
        verify(recorder, never()).indexBuilt(any(), any(), any(), any());
    }

    private static StorageIndexState state(final String hash, final LocalDateTime started, final String position) {
        return StorageIndexState.builder()
                .indexName(CURRENT)
                .mappingHash(hash)
                .passStarted(started)
                .listingPosition(position)
                .build();
    }

    @Test
    void shouldBuildTheNewIndexWithTheFileIndexSettingsAndRestoreTheirRefresh() throws Exception {
        when(client.countDocuments(CURRENT)).thenReturn(2L * DOCUMENTS_PER_SHARD + 1);
        final AtomicReference<String> written = new AtomicReference<>();

        settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            written.set(index);
            return WRITTEN;
        });

        final Map<String, Object> expected = new LinkedHashMap<>(SETTINGS.forNewIndex());
        expected.put("number_of_shards", 3);
        verify(indexService).createIndexIfNotExist(written.get(), MAPPING, expected);
        verify(indexService, never()).createIndexIfNotExist(anyString(), anyString());
        // the refresh of the mapping settings is off while the index is built
        final InOrder order = inOrder(indexService, client);
        order.verify(indexService).createIndexIfNotExist(written.get(), MAPPING, expected);
        order.verify(client).updateRefreshInterval(written.get(), "-1");
        order.verify(client).updateRefreshInterval(written.get(), "30s");
        order.verify(client).moveIndexAlias(ALIAS, written.get(), Collections.singletonList(CURRENT));
    }

    @Test
    void shouldBuildTheNewIndexOfASmallStorageWithTheFileIndexSettingsOnly() throws Exception {
        when(client.countDocuments(CURRENT)).thenReturn((long) DOCUMENTS_PER_SHARD);

        settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        verify(indexService).createIndexIfNotExist(anyString(), eq(MAPPING),
                eq(new LinkedHashMap<String, Object>(SETTINGS.forNewIndex())));
        verify(indexService, never()).createIndexIfNotExist(anyString(), anyString(), anyInt());
    }

    @Test
    void shouldBuildWithTheSettingsOfTheMappingWhenTheFileIndexSettingsCannotBeSetInIt() throws Exception {
        doThrow(new IllegalArgumentException("not JSON")).when(indexService)
                .createIndexIfNotExist(anyString(), anyString(), anyMap());

        assertEquals(DOCUMENTS, settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> WRITTEN));

        verify(indexService).createIndexIfNotExist(anyString(), eq(MAPPING));
    }

    @Test
    void shouldSetTheOpenIndexSettingsThatDifferBeforeAnInPlacePass() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        when(client.getIndexSettings(CURRENT)).thenReturn(Collections.singletonMap(
                "index.translog.durability", "ASYNC"));
        final AtomicReference<Boolean> setBeforeWrites = new AtomicReference<>(false);

        settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            verify(client).updateIndexSettings(CURRENT,
                    Collections.singletonMap("index.refresh_interval", "30s"));
            setBeforeWrites.set(true);
            return WRITTEN;
        });

        assertTrue(setBeforeWrites.get());
        verify(client, never()).updateRefreshInterval(anyString(), any());
    }

    @Test
    void shouldNotUpdateTheSettingsOfAnIndexThatHasThem() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        final Map<String, String> current = new HashMap<>(SETTINGS.forOpenIndex());
        current.put("index.number_of_shards", "1");
        when(client.getIndexSettings(CURRENT)).thenReturn(current);

        settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        verify(client, never()).updateIndexSettings(anyString(), anyMap());
    }

    @Test
    void shouldIndexInPlaceWhenTheSettingsCannotBeRead() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        when(client.getIndexSettings(CURRENT)).thenThrow(new IllegalStateException("timeout"));

        assertEquals(DOCUMENTS, settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> WRITTEN));

        verify(client, never()).updateIndexSettings(anyString(), anyMap());
        verify(recorder).passFinished(STORAGE_ID);
    }

    @Test
    void shouldLeaveTheSettingsOfAnIndexToElasticsearchWithoutFileIndexSettings() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));

        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        verify(client, never()).updateIndexSettings(anyString(), anyMap());
        verify(client, never()).updateRefreshInterval(anyString(), any());
    }

    @Test
    void shouldDisableTheRefreshDuringAnInPlacePassAndRestoreItBeforeTheSweep() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        final AtomicReference<Boolean> disabledDuringWrites = new AtomicReference<>(false);

        final long indexed = refreshOffWriter(REFRESH_OFF).write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> {
                verify(client).updateRefreshInterval(CURRENT, "-1");
                verify(client, never()).updateRefreshInterval(CURRENT, "30s");
                disabledDuringWrites.set(true);
                return WRITTEN;
            });

        assertEquals(DOCUMENTS, indexed);
        assertTrue(disabledDuringWrites.get());
        final InOrder order = inOrder(client, recorder);
        // the settings first, without the refresh the pass sets when it ends
        order.verify(client).updateIndexSettings(CURRENT, Collections.singletonMap("index.translog.durability",
                "async"));
        order.verify(client).updateRefreshInterval(CURRENT, "-1");
        order.verify(client).updateRefreshInterval(CURRENT, "30s");
        order.verify(client).refreshIndex(CURRENT);
        order.verify(client).deleteDocumentsBefore(eq(CURRENT), eq(StorageFileIds.INDEXED_AT_FIELD), anyLong());
        order.verify(recorder).passFinished(STORAGE_ID);
    }

    @Test
    void shouldRestoreTheRefreshWhenAnInPlacePassFails() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));

        assertThrows(IllegalStateException.class, () -> refreshOffWriter(REFRESH_OFF).write(STORAGE_ID, ALIAS,
            MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
                throw new IllegalStateException("listing failed");
            }));

        final InOrder order = inOrder(client);
        order.verify(client).updateRefreshInterval(CURRENT, "-1");
        order.verify(client).updateRefreshInterval(CURRENT, "30s");
        order.verify(client).refreshIndex(CURRENT);
        verify(client, never()).deleteDocumentsBefore(anyString(), anyString(), anyLong());
        verify(recorder, never()).passFinished(any());
    }

    @Test
    void shouldThrowTheErrorOfAFailedPassWhenItsRefreshCannotBeRestored() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        doThrow(new IllegalArgumentException("timeout")).when(client).updateRefreshInterval(CURRENT, "30s");

        final IllegalStateException error = assertThrows(IllegalStateException.class, () ->
            refreshOffWriter(REFRESH_OFF).write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
                throw new IllegalStateException("listing failed");
            }));

        assertEquals("listing failed", error.getMessage());
        assertEquals(1, error.getSuppressed().length);
        verify(recorder, never()).passFinished(any());
    }

    @Test
    void shouldFailAnInPlacePassWhoseRefreshCannotBeRestored() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        doThrow(new IllegalStateException("timeout")).when(client).updateRefreshInterval(CURRENT, "30s");

        assertThrows(IllegalStateException.class, () -> refreshOffWriter(REFRESH_OFF).write(STORAGE_ID, ALIAS,
            MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN));

        // the next pass resumes from the position recorded, and sweeps then
        verify(client, never()).deleteDocumentsBefore(anyString(), anyString(), anyLong());
        verify(recorder, never()).passFinished(any());
    }

    @Test
    void shouldDisableAndRestoreTheRefreshOfAResumedPass() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash,
                LocalDateTime.parse("2026-12-10T12:00:00"), "data/k")));
        // left by the pass that died
        when(client.getIndexSettings(CURRENT)).thenReturn(Collections.singletonMap(REFRESH_INTERVAL, "-1"));
        final AtomicReference<String> resumedFrom = new AtomicReference<>();

        refreshOffWriter(REFRESH_OFF).write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            resumedFrom.set(resumeFrom);
            return WRITTEN;
        });

        assertEquals("data/k", resumedFrom.get());
        final InOrder order = inOrder(client, recorder);
        order.verify(client).updateRefreshInterval(CURRENT, "-1");
        order.verify(client).updateRefreshInterval(CURRENT, "30s");
        order.verify(client).deleteDocumentsBefore(eq(CURRENT), eq(StorageFileIds.INDEXED_AT_FIELD), anyLong());
        order.verify(recorder).passFinished(STORAGE_ID);
        verify(client, never()).updateIndexSettings(CURRENT, Collections.singletonMap(REFRESH_INTERVAL, "30s"));
    }

    @Test
    void shouldRestoreTheDefaultRefreshWhenNoIntervalIsConfigured() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));

        refreshOffWriter(FileIndexSettings.of("", "", "", true)).write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE,
            (index, resumeFrom) -> WRITTEN);

        final InOrder order = inOrder(client);
        order.verify(client).updateRefreshInterval(CURRENT, "-1");
        order.verify(client).updateRefreshInterval(CURRENT, null);
        order.verify(client).deleteDocumentsBefore(eq(CURRENT), anyString(), anyLong());
        verify(client, never()).getIndexSettings(anyString());
    }

    @Test
    void shouldRestoreTheRefreshADeadPassLeftWhenThePassKeepsIt() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        when(client.getIndexSettings(CURRENT)).thenReturn(Collections.singletonMap(REFRESH_INTERVAL, "-1"));

        writer.write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            // the default of Elasticsearch: no interval configured
            verify(client).updateRefreshInterval(CURRENT, null);
            return WRITTEN;
        });
        settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> {
            verify(client).updateIndexSettings(eq(CURRENT), eq(SETTINGS.forOpenIndex()));
            return WRITTEN;
        });

        verify(client, never()).updateRefreshInterval(anyString(), eq("-1"));
    }

    @Test
    void shouldKeepTheRefreshOfAnInPlacePassWhenAsked() {
        when(recorder.indexState(STORAGE_ID)).thenReturn(Optional.of(state(mappingHash, null, null)));
        when(client.getIndexSettings(CURRENT)).thenReturn(SETTINGS.forOpenIndex());

        settingsWriter().write(STORAGE_ID, ALIAS, MAPPING, SYNC_TYPE, (index, resumeFrom) -> WRITTEN);

        verify(client, never()).updateRefreshInterval(anyString(), any());
        verify(client, never()).refreshIndex(anyString());
    }

    private StorageIndexWriter refreshOffWriter(final FileIndexSettings settings) {
        return new StorageIndexWriter(client, indexService, () -> recorder,
                new IndexShards(DOCUMENTS_PER_SHARD, MAX_SHARDS), settings);
    }

    /** One shard per 10 documents, at most 5, and the default file index settings. */
    private StorageIndexWriter settingsWriter() {
        return new StorageIndexWriter(client, indexService, () -> recorder,
                new IndexShards(DOCUMENTS_PER_SHARD, MAX_SHARDS), SETTINGS);
    }
}
