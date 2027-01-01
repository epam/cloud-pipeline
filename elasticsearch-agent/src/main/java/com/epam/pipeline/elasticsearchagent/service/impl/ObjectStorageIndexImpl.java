/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.elasticsearchagent.service.impl;

import com.epam.pipeline.elasticsearchagent.model.PermissionsContainer;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.ObjectStorageFileManager;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.service.ObjectStorageIndex;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.storage.StorageFileMapper;
import com.epam.pipeline.elasticsearchagent.utils.ESConstants;
import com.epam.pipeline.elasticsearchagent.utils.IndexStatusUtils;
import com.epam.pipeline.elasticsearchagent.utils.ListingCheckpoint;
import com.epam.pipeline.elasticsearchagent.utils.ListingPosition;
import com.epam.pipeline.elasticsearchagent.utils.BulkRetry;
import com.epam.pipeline.elasticsearchagent.utils.FileIndexSettings;
import com.epam.pipeline.elasticsearchagent.utils.IndexShards;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import com.epam.pipeline.elasticsearchagent.utils.StorageIndexCleanup;
import com.epam.pipeline.elasticsearchagent.utils.StorageSelection;
import com.epam.pipeline.elasticsearchagent.utils.StoragePass;
import com.epam.pipeline.elasticsearchagent.utils.StorageQueue;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.AbstractDataStorageItem;
import com.epam.pipeline.entity.datastorage.DataStorageAction;
import com.epam.pipeline.entity.datastorage.DataStorageFile;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.datastorage.TemporaryCredentials;
import com.epam.pipeline.entity.datastorage.lifecycle.restore.StorageRestoreAction;
import com.epam.pipeline.entity.datastorage.lifecycle.restore.StorageRestorePathType;
import com.epam.pipeline.entity.datastorage.lifecycle.restore.StorageRestoreStatus;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.utils.StreamUtils;
import com.epam.pipeline.entity.search.SearchDocumentType;
import com.epam.pipeline.vo.EntityPermissionVO;
import com.epam.pipeline.vo.EntityVO;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.elasticsearch.action.index.IndexRequest;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.epam.pipeline.elasticsearchagent.utils.ESConstants.DOC_MAPPING_TYPE;

@RequiredArgsConstructor
@Slf4j
public class ObjectStorageIndexImpl implements ObjectStorageIndex {

    private static final String STANDARD_TIER = "STANDARD";
    private static final String ROOT_PATH = "/";
    public static final String RESTORED_POSTFIX = "_restored";

    public static final String DELIMITER = "/";
    private final CloudPipelineAPIClient cloudPipelineAPIClient;
    private final ElasticsearchServiceClient elasticsearchServiceClient;
    private final ElasticIndexService elasticIndexService;
    private final ObjectStorageFileManager fileManager;
    private final String indexPrefix;
    private final String indexMappingFile;
    private final int bulkInsertSize;
    @Getter
    private final DataStorageType storageType;
    @Getter
    private final SearchDocumentType documentType;
    private final boolean includeVersions;
    private final String storageExcludeKey;
    private final String storageExcludeValue;

    private final StorageFileMapper fileMapper = new StorageFileMapper();
    @Setter
    private boolean enableLogging = false;
    /** The storages indexed at once. */
    @Setter
    private int indexThreads = 1;
    /** The bulk requests of a storage sent at once, while its listing goes on. */
    @Setter
    private int bulkConcurrentRequests = 1;
    /** A storage indexed successfully within it is not indexed again, unless requested. */
    @Setter
    private Duration minReindexAge = Duration.ZERO;
    /** Whether the indexes left behind are deleted at the end of a pass. */
    @Setter
    private boolean indexCleanup;
    /** The indexes left behind created more recently are kept: a build may still be running. */
    @Setter
    private Duration indexCleanupMinAge = StorageIndexCleanup.MIN_AGE;
    /** The shards of a new index, from the size of the index it replaces. */
    @Setter
    private IndexShards indexShards = IndexShards.DEFAULT;
    @Setter
    private FileIndexSettings fileIndexSettings = FileIndexSettings.ELASTICSEARCH_DEFAULTS;
    /** The storages of the type the service takes, when several services split them. */
    @Setter
    private StorageFilter storageFilter = StorageFilter.ALL;
    private IndexStatusRecorder indexStatusRecorder = IndexStatusRecorder.NOOP;

    @Autowired(required = false)
    public void setIndexStatusRecorder(final IndexStatusRecorder indexStatusRecorder) {
        this.indexStatusRecorder = indexStatusRecorder;
    }

    @Override
    public String getSyncType() {
        return getDocumentType().name();
    }

    @Override
    public boolean isFileSynchronizer() {
        return true;
    }

    @Override
    public void synchronize(final LocalDateTime lastSyncTime, final LocalDateTime syncStart) {
        log.debug("Started {} files synchronization", getStorageType());
        final LocalDateTime started = IndexStatusUtils.now();
        final Set<Long> excludeStorageIds = loadExcludedStorageIds();
        final List<AbstractDataStorage> allStorages = cloudPipelineAPIClient.loadAllDataStorages()
                .stream()
                .filter(dataStorage -> dataStorage.getType() == getStorageType())
                .collect(Collectors.toList());
        final Optional<Set<Long>> taken = StorageSelection.taken(allStorages, AbstractDataStorage::getId,
                storageFilter, indexStatusRecorder, this::loadStorageIds);
        if (!taken.isPresent()) {
            log.warn("The {} pass is skipped: the documents of the storages cannot be read, they decide which "
                    + "storages this service takes ({})", getSyncType(), storageFilter);
            return;
        }
        final List<AbstractDataStorage> storages = allStorages.stream()
                .filter(dataStorage -> taken.get().contains(dataStorage.getId()))
                .collect(Collectors.toList());
        indexStatusRecorder.storageExcluded(storages.stream()
                .map(AbstractDataStorage::getId)
                .filter(excludeStorageIds::contains)
                .collect(Collectors.toList()), getSyncType());
        final Set<Long> requested = indexStatusRecorder.reindexRequested();
        final Map<Long, LocalDateTime> lastSuccess = indexStatusRecorder.lastSuccess();
        final List<AbstractDataStorage> included = IndexStatusUtils.indexingOrder(storages.stream()
                .filter(dataStorage -> !excludeStorageIds.contains(dataStorage.getId()))
                .collect(Collectors.toList()), requested, lastSuccess, AbstractDataStorage::getId);
        final StorageQueue<AbstractDataStorage> queue = new StorageQueue<>(included,
                IndexStatusUtils.dueForIndexing(included, requested, lastSuccess, minReindexAge,
                        AbstractDataStorage::getId),
                AbstractDataStorage::getId, indexStatusRecorder::reindexRequested);
        final StoragePass.Result result = StoragePass.run(queue, indexThreads, getSyncType(), indexStatusRecorder,
                AbstractDataStorage::getName, this::indexIfStillTaken);
        // the storages taken now: one may have moved to another service during the pass, which may be building it
        final Optional<Set<Long>> takenNow = indexCleanup
                ? StorageSelection.taken(allStorages, AbstractDataStorage::getId, storageFilter, indexStatusRecorder,
                        this::loadStorageIds)
                : Optional.empty();
        if (takenNow.isPresent()) {
            // an excluded storage keeps its documents recorded: the service that takes it deletes its index, and it
            // builds it again once the exclusion is lifted
            StorageIndexCleanup.run(elasticsearchServiceClient, indexPrefix,
                    allStorages.stream().map(AbstractDataStorage::getId).collect(Collectors.toSet()),
                    takenNow.get(), excludedThroughout(excludeStorageIds), storageFilter.isUnsized(),
                    System.currentTimeMillis(), indexCleanupMinAge);
        }
        indexStatusRecorder.typeFinished(SyncTypeStatus.builder()
                .syncType(getSyncType())
                .status(result.getFailed() > 0 ? IndexSyncStatus.FAILED : IndexSyncStatus.SUCCESS)
                .started(started)
                .documents(result.getDocuments())
                .failed((long) result.getFailed())
                .error(result.getFailed() > 0
                        ? String.format("%d of %d storages failed", result.getFailed(), result.getStorages())
                        : null)
                .build());
    }

    OptionalLong indexIfStillTaken(final AbstractDataStorage dataStorage) {
        final Optional<Boolean> taken = StorageSelection.stillTaken(dataStorage.getId(), storageFilter,
                indexStatusRecorder);
        if (!taken.isPresent()) {
            log.warn("Storage {} is not indexed: its documents cannot be read, they decide whether this service "
                    + "takes it", dataStorage.getId());
            return OptionalLong.empty();
        }
        if (!taken.get()) {
            log.info("Storage {} is skipped: its documents moved it to another service since the pass started",
                    dataStorage.getId());
            return OptionalLong.of(0);
        }
        return index(dataStorage);
    }

    private Set<Long> loadStorageIds(final StorageFilter.Attribute attribute) {
        return ListUtils.emptyIfNull(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE,
                        attribute.getKey(), attribute.getValue()))
                .stream()
                .map(EntityVO::getEntityId)
                .collect(Collectors.toSet());
    }

    /**
     * @return the storages excluded when the pass started and still excluded: the pass did not index them, and the
     * exclusion was not lifted meanwhile
     */
    private Set<Long> excludedThroughout(final Set<Long> excludedAtStart) {
        final Set<Long> excludedNow = loadExcludedStorageIds();
        return excludedAtStart.stream()
                .filter(excludedNow::contains)
                .collect(Collectors.toSet());
    }

    private Set<Long> loadExcludedStorageIds() {
        return ListUtils.emptyIfNull(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE,
                        storageExcludeKey, storageExcludeValue))
                .stream()
                .map(EntityVO::getEntityId)
                .collect(Collectors.toSet());
    }

    @Override
    public void indexStorage(final AbstractDataStorage dataStorage) {
        index(dataStorage);
    }

    /**
     * @return the count of the indexed documents, or empty if the storage failed
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    OptionalLong index(final AbstractDataStorage dataStorage) {
        final LocalDateTime started = IndexStatusUtils.now();
        indexStatusRecorder.storageStarted(dataStorage.getId(), getSyncType());
        final String alias = indexPrefix + String.format("-%d", dataStorage.getId());
        try {
            // A storage deleted after the list was loaded fails here, and shall not abort the rest of the cycle
            final EntityPermissionVO entityPermission = cloudPipelineAPIClient
                    .loadPermissionsForEntity(dataStorage.getId(), dataStorage.getAclClass());
            final PermissionsContainer permissionsContainer = new PermissionsContainer();
            permissionsContainer.add(Optional.ofNullable(entityPermission)
                    .map(EntityPermissionVO::getPermissions)
                    .orElse(Collections.emptySet()), dataStorage.getOwner());
            final Supplier<TemporaryCredentials> credentialsSupplier = () -> getTemporaryCredentials(dataStorage);
            final TemporaryCredentials credentials = credentialsSupplier.get();
            final List<StorageRestoreAction> restoreActions = ListUtils.emptyIfNull(
                    cloudPipelineAPIClient.loadDataStorageRestoreHierarchy(
                            dataStorage.getId(), ROOT_PATH, StorageRestorePathType.FOLDER, true));
            final long indexed = new StorageIndexWriter(elasticsearchServiceClient, elasticIndexService,
                    () -> indexStatusRecorder, indexShards, fileIndexSettings)
                    .write(dataStorage.getId(), alias, indexMappingFile, getSyncType(),
                        (indexName, resumeFrom) -> {
                            final IndexRequestContainer requestContainer =
                                    getRequestContainer(indexName, bulkInsertSize);
                            final ListingCheckpoint checkpoint = new ListingCheckpoint(requestContainer,
                                position -> indexStatusRecorder.positionReached(dataStorage.getId(), position));
                            try (requestContainer) {
                                // the versions of a file may span two pages: a versions listing starts again
                                final Stream<DataStorageFile> files =
                                        dataStorage.isVersioningEnabled() && includeVersions
                                                ? loadFileWithVersions(dataStorage, credentialsSupplier)
                                                : loadFiles(dataStorage, credentialsSupplier,
                                                        new ListingPosition(resumeFrom, checkpoint::onPage));
                                files.flatMap(file -> countRestored(restoreActions, file).stream())
                                        .map(file -> createIndexRequest(file, dataStorage, permissionsContainer,
                                                indexName, credentials.getRegion()))
                                        .forEach(requestContainer::add);
                            }
                            return StorageIndexWriter.Written.of(requestContainer);
                        });
            indexStatusRecorder.storageSucceeded(dataStorage.getId(), getSyncType(), started, indexed);
            return OptionalLong.of(indexed);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            indexStatusRecorder.storageFailed(dataStorage.getId(), getSyncType(), started,
                    IndexStatusUtils.errorMessage(e));
            return OptionalLong.empty();
        }
    }

    private List<DataStorageFile> countRestored(final List<StorageRestoreAction> actions, final DataStorageFile file) {
        if (enableLogging) {
            log.debug("Checking restore status for {}", file.getPath());
        }
        final List<DataStorageFile> filesWithRespectToRestoreStatus = new ArrayList<>();
        filesWithRespectToRestoreStatus.add(file);
        actions.stream().filter(action -> {
            final boolean pathsMatches = action.getType() == StorageRestorePathType.FILE
                    ? action.getPath().equals(file.getAbsolutePath())
                    : file.getAbsolutePath().startsWith(action.getPath());
            return pathsMatches && StorageRestoreStatus.SUCCEEDED == action.getStatus();
        }).findAny().ifPresent(action -> {

            // Create second copy of the file with STANDARD_TIER if it's restored,
            // or use original object to hold restored versions
            final DataStorageFile primaryFile;
            if (fileIsCoveredByAction(file, action)) {
                primaryFile = file.copy();
                primaryFile.getLabels().put(ESConstants.STORAGE_CLASS_LABEL, STANDARD_TIER);
                primaryFile.setVersions(new HashMap<>());
                filesWithRespectToRestoreStatus.add(primaryFile);
            } else {
                primaryFile = file;
            }

            // If version were restored too we need to count it twice also, with actual storage class
            // and STANDARD storage class, to count usage and billing appropriately
            if (MapUtils.isNotEmpty(file.getVersions()) && BooleanUtils.isTrue(action.getRestoreVersions())) {
                final Map<String, DataStorageFile> restoredVersions = file.getVersions().entrySet().stream().map(e -> {
                    final DataStorageFile fileVersion = ((DataStorageFile) e.getValue()).copy();
                    if (fileIsCoveredByAction(fileVersion, action)) {
                        fileVersion.getLabels().put(ESConstants.STORAGE_CLASS_LABEL, STANDARD_TIER);
                        return ImmutablePair.of(e.getKey() + RESTORED_POSTFIX, fileVersion);
                    } else {
                        return null;
                    }
                }).filter(Objects::nonNull).collect(Collectors.toMap(Pair::getKey, Pair::getValue));
                primaryFile.getVersions().putAll(restoredVersions);
            }
        });
        return filesWithRespectToRestoreStatus;
    }

    private boolean fileIsCoveredByAction(final DataStorageFile file, final StorageRestoreAction action) {
        return action.getStarted().isAfter(ESConstants.parseFileDate(file.getChanged()))
                && !file.getLabels().getOrDefault(ESConstants.STORAGE_CLASS_LABEL, STANDARD_TIER).equals(STANDARD_TIER);
    }

    private Stream<DataStorageFile> loadFiles(final AbstractDataStorage dataStorage,
                                              final Supplier<TemporaryCredentials> credentialsSupplier,
                                              final ListingPosition position) {
        final String[] chunks = dataStorage.getPath().split(DELIMITER);
        final String root = chunks[0];
        final String path = chunks.length > 1 ?
                StringUtils.join(Arrays.copyOfRange(chunks, 1, chunks.length), DELIMITER) : StringUtils.EMPTY;
        return fileManager.files(root, path, credentialsSupplier, position);
    }

    private Stream<DataStorageFile> loadFileWithVersions(final AbstractDataStorage dataStorage,
                                                         final Supplier<TemporaryCredentials> credentialsSupplier) {
        final String[] chunks = dataStorage.getPath().split(DELIMITER);
        final String root = chunks[0];
        final String path = chunks.length > 1 ?
                StringUtils.join(Arrays.copyOfRange(chunks, 1, chunks.length), DELIMITER) : StringUtils.EMPTY;
        final Stream<DataStorageFile> files = fileManager.versions(root, path, credentialsSupplier, true);
        return StreamUtils.grouped(
                        files,
                        Comparator.comparing(AbstractDataStorageItem::getPath))
                .filter(CollectionUtils::isNotEmpty)
                .map(versions -> {
                    final DataStorageFile file = versions.stream()
                            .filter(DataStorageFile::isLatest)
                            .findFirst()
                            .orElseGet(() -> versions.get(0));
                    file.setVersions(versions
                            .stream()
                            .filter(version -> !StringUtils.equals(file.getVersion(), version.getVersion()))
                            .collect(Collectors.toMap(DataStorageFile::getVersion, v -> v)));
                    if (enableLogging) {
                        log.debug("Processing file {}", file.getPath());
                    }
                    return file;
                });
    }

    IndexRequestContainer getRequestContainer(final String indexName, final int bulkInsertSize) {
        return new IndexRequestContainer(requests -> BulkRetry.send(
            bulk -> elasticsearchServiceClient.sendRequests(indexName, bulk), requests),
                bulkInsertSize, bulkConcurrentRequests);
    }

    private TemporaryCredentials getTemporaryCredentials(final AbstractDataStorage dataStorage) {
        final DataStorageAction action = new DataStorageAction();
        action.setBucketName(dataStorage.getPath());
        action.setId(dataStorage.getId());
        action.setList(true);
        action.setListVersion(true);
        return cloudPipelineAPIClient
                .generateTemporaryCredentials(Collections.singletonList(action));
    }

    private IndexRequest createIndexRequest(final DataStorageFile file,
                                            final AbstractDataStorage dataStorage,
                                            final PermissionsContainer permissionsContainer,
                                            final String indexName,
                                            final String region) {
        return new IndexRequest(indexName, DOC_MAPPING_TYPE, fileMapper.documentId(file, dataStorage))
                .source(fileMapper.fileToDocument(file, dataStorage, region,
                        permissionsContainer, getDocumentType()));
    }
}
