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

import com.epam.pipeline.elasticsearchagent.exception.ElasticClientException;
import com.epam.pipeline.elasticsearchagent.model.status.StorageIndexState;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.utils.FileIndexSettings;
import com.epam.pipeline.elasticsearchagent.utils.IndexRefresh;
import com.epam.pipeline.elasticsearchagent.utils.IndexShards;
import com.epam.pipeline.elasticsearchagent.utils.IndexStatusUtils;
import com.epam.pipeline.elasticsearchagent.utils.StorageFileIds;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static com.epam.pipeline.utils.PasswordGenerator.generateRandomString;

/**
 * Writes the file index of one storage: in place into the index behind its alias, when the status records that
 * index and the same mapping; otherwise into a new index, which the alias is switched to (a new storage, an index
 * built before the in-place updates, or a changed mapping).
 * In place, the documents get stable ids and overwrite their previous versions; after a complete listing, the
 * documents written before the pass started are the files gone since, and are deleted. A pass that fails deletes
 * nothing: the documents in the index stay valid.
 * A new index gets more shards when the index it replaces is large, see {@link IndexShards}; it gets the
 * {@link FileIndexSettings} too, and an index updated in place gets the ones that can be changed on an open index.
 * An in-place pass disables the refresh of the index until it ends, when the settings say so: the search shows the
 * index as of the pass start until then. The refresh is restored, and the index refreshed, when the pass ends, before
 * the files gone are deleted, and also when it fails; a pass that dies leaves it disabled, and the next pass of the
 * storage restores it.
 */
@Slf4j
@RequiredArgsConstructor
public class StorageIndexWriter {

    /** The documents written this long before a pass started are kept: the clocks of the pods may differ. */
    static final Duration CLOCK_MARGIN = Duration.ofMinutes(1);
    private static final int RANDOM_PREFIX_LENGTH = 5;
    private static final String NUMBER_OF_SHARDS = "number_of_shards";
    private static final Map<String, String> MAPPING_HASHES = new ConcurrentHashMap<>();

    private final ElasticsearchServiceClient client;
    private final ElasticIndexService indexService;
    private final Supplier<IndexStatusRecorder> recorder;
    /** The shards of a new index, from the size of the index it replaces. */
    private final IndexShards indexShards;
    /** How often the writes of the index go to the disk. */
    private final FileIndexSettings fileIndexSettings;

    public StorageIndexWriter(final ElasticsearchServiceClient client, final ElasticIndexService indexService,
                              final Supplier<IndexStatusRecorder> recorder) {
        this(client, indexService, recorder, IndexShards.DEFAULT);
    }

    public StorageIndexWriter(final ElasticsearchServiceClient client, final ElasticIndexService indexService,
                              final Supplier<IndexStatusRecorder> recorder, final IndexShards indexShards) {
        this(client, indexService, recorder, indexShards, FileIndexSettings.ELASTICSEARCH_DEFAULTS);
    }

    /**
     * Writes the documents of a storage, given the index and the listing position to resume from.
     */
    @FunctionalInterface
    public interface Documents {
        /**
         * @param resumeFrom the listing position an interrupted pass got to, or {@code null} to list from the start
         * @return the counts of the documents indexed and failed
         */
        Written write(String indexName, String resumeFrom);
    }

    /**
     * The documents of a storage written by a pass, and the ones Elasticsearch rejected.
     */
    @Value
    public static class Written {
        long indexed;
        long failed;

        public static Written of(final IndexRequestContainer container) {
            return new Written(container.getIndexedCount(), container.getFailedCount());
        }

        public Written plus(final Written other) {
            return new Written(indexed + other.indexed, failed + other.failed);
        }
    }

    /**
     * @return the count of the indexed documents
     */
    public long write(final Long storageId, final String alias, final String mappingFile, final String syncType,
                      final Documents documents) {
        final List<String> currentIndexes = client.getIndexNamesByAlias(alias);
        if (currentIndexes.size() > 1) {
            // left by a switch that did not delete the former index: a rebuild points the alias to one index again
            log.warn("The alias {} points to {} indexes {}: storage {} is indexed into a new index",
                    alias, currentIndexes.size(), currentIndexes, storageId);
        }
        final String currentIndex = currentIndexes.size() == 1 ? currentIndexes.get(0) : null;
        final String mappingHash = mappingHash(mappingFile);
        final Optional<StorageIndexState> state = recorder.get().indexState(storageId)
                .filter(recorded -> StringUtils.isNotBlank(currentIndex)
                        && currentIndex.equals(recorded.getIndexName())
                        && mappingHash.equals(recorded.getMappingHash()));
        return state.isPresent()
                ? inPlace(storageId, currentIndex, state.get(), documents)
                : rebuild(storageId, alias, currentIndexes, mappingFile, mappingHash, syncType, documents);
    }

    private long inPlace(final Long storageId, final String indexName, final StorageIndexState state,
                         final Documents documents) {
        final LocalDateTime passStarted = Optional.ofNullable(state.getPassStarted())
                .orElseGet(IndexStatusUtils::now);
        if (state.getPassStarted() == null) {
            recorder.get().passStarted(storageId, passStarted);
        } else {
            log.info("Resuming the indexing of storage {}, started at {}", storageId, passStarted);
        }
        final boolean refreshDisabled = fileIndexSettings.isInPlaceRefreshDisabled();
        // a refresh a dead pass left disabled is restored first, then disabled for this pass
        applyOpenIndexSettings(storageId, indexName, refreshDisabled);
        if (refreshDisabled) {
            IndexRefresh.disable(client, indexName);
        }
        final Written written = writeInPlace(storageId, indexName, refreshDisabled, () -> documents.write(indexName,
                state.getPassStarted() == null ? null : state.getListingPosition()));
        if (refreshDisabled) {
            // the sweep searches the index: it shall see the documents of this pass, not their former versions
            IndexRefresh.restore(client, indexName, fileIndexSettings.getRefreshInterval());
        }
        if (written.getFailed() > 0) {
            // the documents of the files whose writes failed are older than the pass: a sweep would delete them
            log.warn("Storage {} indexed in place: {} documents written, {} failed; the files gone are deleted "
                    + "by the next pass without failures", storageId, written.getIndexed(), written.getFailed());
        } else {
            deleteFilesGone(storageId, indexName, passStarted, written.getIndexed());
        }
        recorder.get().passFinished(storageId);
        // a resumed pass wrote the documents after its listing position only: the storage has the ones of its index
        return state.getPassStarted() == null ? written.getIndexed()
                : indexDocuments(storageId, indexName, written.getIndexed());
    }

    /**
     * A pass that fails restores the refresh it disabled: the documents it wrote are valid. A failure of the restore
     * is logged, the error of the pass is the one thrown; the next pass restores it.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private Written writeInPlace(final Long storageId, final String indexName, final boolean refreshDisabled,
                                 final Supplier<Written> pass) {
        try {
            return pass.get();
        } catch (RuntimeException e) {
            if (refreshDisabled) {
                try {
                    IndexRefresh.restore(client, indexName, fileIndexSettings.getRefreshInterval());
                } catch (RuntimeException restoreError) {
                    log.warn("Failed to restore the refresh of index {} of storage {} after its pass failed, the "
                            + "next pass restores it: {}", indexName, storageId, restoreError.getMessage());
                    e.addSuppressed(restoreError);
                }
            }
            throw e;
        }
    }

    /**
     * @return the documents of the index, or the given ones when they cannot be counted
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private long indexDocuments(final Long storageId, final String indexName, final long written) {
        try {
            client.refreshIndex(indexName);
            return client.countDocuments(indexName);
        } catch (RuntimeException e) {
            log.warn("Failed to count the documents of index {} of storage {} after a resumed pass, {} recorded: {}",
                    indexName, storageId, written, e.getMessage());
            return written;
        }
    }

    /**
     * A sweep that fails or times out does not fail the storage: its documents are written, and the next pass
     * deletes the documents older than its own start, these ones included.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void deleteFilesGone(final Long storageId, final String indexName, final LocalDateTime passStarted,
                                 final long indexed) {
        try {
            final long deleted = client.deleteDocumentsBefore(indexName, StorageFileIds.INDEXED_AT_FIELD,
                    passStarted.minus(CLOCK_MARGIN).toInstant(ZoneOffset.UTC).toEpochMilli());
            log.info("Storage {} indexed in place: {} documents written, {} of the files gone deleted",
                    storageId, indexed, deleted);
        } catch (RuntimeException e) {
            log.warn("Storage {} indexed in place: {} documents written, the files gone are not deleted: {}",
                    storageId, indexed, e.getMessage());
        }
    }

    @SuppressWarnings({"PMD.AvoidCatchingGenericException", "checkstyle:ParameterNumber"})
    private long rebuild(final Long storageId, final String alias, final List<String> currentIndexes,
                         final String mappingFile, final String mappingHash, final String syncType,
                         final Documents documents) {
        final String indexName = generateRandomString(RANDOM_PREFIX_LENGTH).toLowerCase() + "-" + alias;
        final int shards = indexShards.forDocuments(currentDocuments(storageId, currentIndexes));
        final long indexed;
        try {
            createIndex(indexName, mappingFile, shards);
            IndexRefresh.disable(client, indexName);
            // a pending in-place pass is dropped: its position would be moved by this listing, into another index
            recorder.get().passFinished(storageId);
            indexed = documents.write(indexName, null).getIndexed();
            IndexRefresh.restore(client, indexName, fileIndexSettings.getRefreshInterval());
            // in one request: the alias never points to two indexes, nor to none
            client.moveIndexAlias(alias, indexName, currentIndexes);
        } catch (RuntimeException e) {
            if (client.isIndexExists(indexName)) {
                client.deleteIndex(indexName);
            }
            throw e;
        }
        recorder.get().indexBuilt(storageId, syncType, indexName, mappingHash);
        currentIndexes.forEach(this::deleteFormerIndex);
        log.info("Storage {} indexed into the new index {}: {} documents, {} shards", storageId, indexName, indexed,
                shards);
        return indexed;
    }

    /**
     * The alias points to the new index already: a former index that fails to be deleted is left to the cleanup.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void deleteFormerIndex(final String indexName) {
        try {
            client.deleteIndex(indexName);
        } catch (RuntimeException e) {
            log.warn("Failed to delete the former index {}: {}", indexName, e.getMessage());
        }
    }

    /**
     * @return the documents of the largest index the alias points to, or 0 when it points to none, or they cannot be
     * counted: the new index gets the shards of the mapping then
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private long currentDocuments(final Long storageId, final List<String> currentIndexes) {
        long documents = 0;
        for (String currentIndex : currentIndexes) {
            try {
                documents = Math.max(documents, client.countDocuments(currentIndex));
            } catch (RuntimeException e) {
                log.warn("Failed to count the documents of index {} of storage {}, its new index gets the shards "
                        + "of the mapping: {}", currentIndex, storageId, e.getMessage());
                return 0;
            }
        }
        return documents;
    }

    private void createIndex(final String indexName, final String mappingFile, final int shards) {
        try {
            if (fileIndexSettings.isEmpty()) {
                if (shards > 1 && createIndexWithShards(indexName, mappingFile, shards)) {
                    return;
                }
            } else if (createIndexWithSettings(indexName, mappingFile, shards)) {
                return;
            }
            indexService.createIndexIfNotExist(indexName, mappingFile);
        } catch (ElasticClientException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /**
     * @return false when the settings cannot be set in the mapping, e.g. a custom one that Elasticsearch reads but
     * Jackson does not: the index gets the settings of the mapping then
     */
    private boolean createIndexWithSettings(final String indexName, final String mappingFile, final int shards)
            throws ElasticClientException {
        final Map<String, Object> settings = new LinkedHashMap<>(fileIndexSettings.forNewIndex());
        if (shards > 1) {
            settings.put(NUMBER_OF_SHARDS, shards);
        }
        try {
            indexService.createIndexIfNotExist(indexName, mappingFile, settings);
            return true;
        } catch (IllegalArgumentException e) {
            log.warn("Failed to set the settings {} in the mapping {}, the index {} gets the settings of the mapping: "
                    + "{}", settings, mappingFile, indexName, e.getMessage());
            return false;
        }
    }

    /**
     * An index built before these settings, or by another version, gets them at its next pass. A failure does not
     * fail the storage: its documents are written with the settings it has.
     * A pass that disables the refresh sets it when it ends. A pass that keeps it restores the refresh a dead pass
     * left disabled: to the configured interval, or the default of Elasticsearch when none is configured.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void applyOpenIndexSettings(final Long storageId, final String indexName,
                                        final boolean refreshDisabled) {
        final Map<String, String> wanted = new LinkedHashMap<>(fileIndexSettings.forOpenIndex());
        if (refreshDisabled) {
            wanted.remove(FileIndexSettings.INDEX_REFRESH_INTERVAL);
            if (wanted.isEmpty()) {
                return;
            }
        }
        try {
            final Map<String, String> current = client.getIndexSettings(indexName);
            final Map<String, String> changed = new LinkedHashMap<>();
            wanted.forEach((key, value) -> {
                if (!value.equalsIgnoreCase(current.get(key))) {
                    changed.put(key, value);
                }
            });
            if (!refreshDisabled && fileIndexSettings.getRefreshInterval() == null
                    && IndexRefresh.DISABLED.equals(current.get(FileIndexSettings.INDEX_REFRESH_INTERVAL))) {
                client.updateRefreshInterval(indexName, null);
                log.info("Index {} of storage {} gets the default refresh again, a former pass left it disabled",
                        indexName, storageId);
            }
            if (!changed.isEmpty()) {
                client.updateIndexSettings(indexName, changed);
                log.info("Index {} of storage {} gets the settings {}", indexName, storageId, changed);
            }
        } catch (RuntimeException e) {
            log.warn("Failed to set the settings {} of index {} of storage {}, it is indexed with the ones it has: {}",
                    wanted, indexName, storageId, e.getMessage());
        }
    }

    /**
     * @return false when the shards cannot be set in the mapping, e.g. a custom one that Elasticsearch reads but
     * Jackson does not: the index gets the shards of the mapping then
     */
    private boolean createIndexWithShards(final String indexName, final String mappingFile, final int shards)
            throws ElasticClientException {
        try {
            indexService.createIndexIfNotExist(indexName, mappingFile, shards);
            return true;
        } catch (IllegalArgumentException e) {
            log.warn("Failed to set {} shards in the mapping {}, the index {} gets the shards of the mapping: {}",
                    shards, mappingFile, indexName, e.getMessage());
            return false;
        }
    }

    private String mappingHash(final String mappingFile) {
        return MAPPING_HASHES.computeIfAbsent(mappingFile, file -> {
            try {
                final MessageDigest digest = MessageDigest.getInstance("SHA-256");
                return HexFormat.of().formatHex(digest.digest(
                        Objects.toString(indexService.readMapping(file), "").getBytes(StandardCharsets.UTF_8)));
            } catch (ElasticClientException | NoSuchAlgorithmException e) {
                throw new IllegalStateException("Failed to read the index mapping " + file, e);
            }
        });
    }
}
