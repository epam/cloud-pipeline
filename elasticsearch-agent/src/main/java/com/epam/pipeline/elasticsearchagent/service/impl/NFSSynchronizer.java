/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.elasticsearchagent.model.PermissionsContainer;
import com.epam.pipeline.elasticsearchagent.model.status.IndexSyncStatus;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchSynchronizer;
import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import com.epam.pipeline.elasticsearchagent.utils.ESConstants;
import com.epam.pipeline.elasticsearchagent.utils.IndexStatusUtils;
import com.epam.pipeline.elasticsearchagent.utils.BulkRetry;
import com.epam.pipeline.elasticsearchagent.utils.StoragePass;
import com.epam.pipeline.elasticsearchagent.utils.StorageFileIds;
import com.epam.pipeline.elasticsearchagent.utils.FileIndexSettings;
import com.epam.pipeline.elasticsearchagent.utils.IndexShards;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import com.epam.pipeline.elasticsearchagent.utils.StorageIndexCleanup;
import com.epam.pipeline.elasticsearchagent.utils.StorageSelection;
import com.epam.pipeline.elasticsearchagent.utils.StorageQueue;
import com.epam.pipeline.entity.datastorage.NFSDataStorage;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.DataStorageFile;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.datastorage.DataStorageWithShareMount;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.search.SearchDocumentType;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.vo.EntityPermissionVO;
import com.epam.pipeline.vo.EntityVO;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.elasticsearch.action.index.IndexRequest;
import org.elasticsearch.common.xcontent.XContentBuilder;
import org.elasticsearch.common.xcontent.XContentFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.epam.pipeline.elasticsearchagent.utils.ESConstants.DOC_MAPPING_TYPE;

@Service
@Slf4j
@ConditionalOnProperty(value = "sync.nfs-file.disable", matchIfMissing = true, havingValue = "false")
@Getter(value = AccessLevel.PROTECTED)
public class NFSSynchronizer implements ElasticsearchSynchronizer {
    private static final String STANDARD_CLASS = "STANDARD";
    private static final Pattern NFS_ROOT_PATTERN = Pattern.compile("(.+:\\/?).*[^\\/]+");
    private static final Pattern NFS_PATTERN_WITH_HOME_DIR = Pattern.compile("(.+:)[^\\/]+");

    private final String indexSettingsPath;
    private final String rootMountPoint;
    private final String indexPrefix;
    private final String indexName;
    private final Integer bulkInsertSize;
    private final CloudPipelineAPIClient cloudPipelineAPIClient;
    private final ElasticsearchServiceClient elasticsearchServiceClient;
    private final ElasticIndexService elasticIndexService;
    private final NFSStorageMounter nfsMounter;
    private final String storageExcludeKey;
    private final String storageExcludeValue;
    protected final Map<Long, AbstractCloudRegion> cloudRegions;
    private IndexStatusRecorder indexStatusRecorder = IndexStatusRecorder.NOOP;
    /** The storages walked at once: the mounts are serialized, the walks are I/O-bound. */
    private int indexThreads = 1;
    /** The bulk requests of a storage sent at once, while its walk goes on. */
    private int bulkConcurrentRequests = 1;
    /** The top-level entries of a storage walked at once. */
    private int walkThreads = 1;
    /** A storage indexed successfully within it is not indexed again, unless requested. */
    private Duration minReindexAge = Duration.ZERO;
    /** Whether the indexes left behind are deleted at the end of a pass. */
    private boolean indexCleanup;
    /** The indexes left behind created more recently are kept: a build may still be running. */
    private Duration indexCleanupMinAge = StorageIndexCleanup.MIN_AGE;
    /** The shards of a new index, from the size of the index it replaces. */
    private IndexShards indexShards = IndexShards.DEFAULT;
    private FileIndexSettings fileIndexSettings = FileIndexSettings.ELASTICSEARCH_DEFAULTS;
    /** The storages of the type the service takes, when several services split them. */
    private StorageFilter storageFilter = StorageFilter.ALL;

    public NFSSynchronizer(@Value("${sync.nfs-file.index.mapping}") String indexSettingsPath,
                           @Value("${sync.nfs-file.root.mount.point}") String rootMountPoint,
                           @Value("${sync.index.common.prefix}") String indexPrefix,
                           @Value("${sync.nfs-file.index.name}") String indexName,
                           @Value("${sync.nfs-file.bulk.insert.size}") Integer bulkInsertSize,
                           CloudPipelineAPIClient cloudPipelineAPIClient,
                           ElasticsearchServiceClient elasticsearchServiceClient,
                           ElasticIndexService elasticIndexService,
                           NFSStorageMounter nfsMounter,
                           @Value("${sync.nfs-file.storage.exclude.metadata.key:Billing status}")
                               String storageExcludeKey,
                           @Value("${sync.nfs-file.storage.exclude.metadata.value:Exclude}")
                               String storageExcludeValue) {
        this.indexSettingsPath = indexSettingsPath;
        this.rootMountPoint = rootMountPoint;
        this.indexPrefix = indexPrefix;
        this.indexName = indexName;
        this.bulkInsertSize = bulkInsertSize;
        this.cloudPipelineAPIClient = cloudPipelineAPIClient;
        this.elasticsearchServiceClient = elasticsearchServiceClient;
        this.elasticIndexService = elasticIndexService;
        this.nfsMounter = nfsMounter;
        this.storageExcludeKey = storageExcludeKey;
        this.storageExcludeValue = storageExcludeValue;
        this.cloudRegions = ListUtils.emptyIfNull(cloudPipelineAPIClient.loadAllRegions()).stream()
                .map(r -> ImmutablePair.of(r.getId(), r))
                .collect(Collectors.toMap(Pair::getKey, Pair::getValue));
    }

    @Override
    public String getSyncType() {
        return SearchDocumentType.NFS_FILE.name();
    }

    @Override
    public boolean isFileSynchronizer() {
        return true;
    }

    @Autowired(required = false)
    public void setIndexStatusRecorder(final IndexStatusRecorder indexStatusRecorder) {
        this.indexStatusRecorder = indexStatusRecorder;
    }

    @Autowired
    public void setIndexThreads(final @Value("${sync.nfs-file.index.threads:2}") int indexThreads) {
        this.indexThreads = indexThreads;
    }

    @Autowired
    public void setIndexCleanup(final @Value("${sync.file.index.cleanup:true}") boolean indexCleanup) {
        this.indexCleanup = indexCleanup;
    }

    @Autowired
    public void setIndexCleanupMinAgeHours(final @Value(StorageIndexCleanup.MIN_AGE_HOURS) long hours) {
        this.indexCleanupMinAge = Duration.ofHours(hours);
    }

    @Autowired(required = false)
    public void setIndexShards(final IndexShards indexShards) {
        this.indexShards = indexShards;
    }

    @Autowired(required = false)
    public void setFileIndexSettings(final FileIndexSettings fileIndexSettings) {
        this.fileIndexSettings = fileIndexSettings;
    }

    @Autowired(required = false)
    public void setStorageFilter(final StorageFilter storageFilter) {
        this.storageFilter = storageFilter;
    }

    @Autowired
    public void setWalkThreads(final @Value("${sync.nfs-file.walk.threads:4}") int walkThreads) {
        this.walkThreads = walkThreads;
    }

    @Autowired
    public void setMinReindexMinutes(final @Value("${sync.file.min.reindex.minutes:60}") long minReindexMinutes) {
        this.minReindexAge = Duration.ofMinutes(minReindexMinutes);
    }

    @Autowired
    public void setBulkConcurrentRequests(
            final @Value("${sync.file.bulk.concurrent.requests:2}") int bulkConcurrentRequests) {
        this.bulkConcurrentRequests = bulkConcurrentRequests;
    }

    @Override
    public void synchronize(final LocalDateTime lastSyncTime, final LocalDateTime syncStart) {
        log.debug("Started NFS synchronization");
        final LocalDateTime started = IndexStatusUtils.now();
        final Set<Long> excludedStorageIds = loadExcludedStorageIds();

        final List<DataStorageWithShareMount> allStorages = cloudPipelineAPIClient.loadAllDataStoragesWithMounts()
                .stream()
                .filter(dataStorage -> dataStorage.getStorage().getType() == DataStorageType.NFS)
                .collect(Collectors.toList());
        final Optional<Set<Long>> taken = StorageSelection.taken(allStorages,
                dataStorage -> dataStorage.getStorage().getId(), storageFilter, indexStatusRecorder,
                this::loadStorageIds);
        if (!taken.isPresent()) {
            log.warn("The {} pass is skipped: the documents of the storages cannot be read, they decide which "
                    + "storages this service takes ({})", getSyncType(), storageFilter);
            return;
        }
        final List<DataStorageWithShareMount> storages = allStorages.stream()
                .filter(dataStorage -> taken.get().contains(dataStorage.getStorage().getId()))
                .collect(Collectors.toList());
        indexStatusRecorder.storageExcluded(storages.stream()
                .map(dataStorage -> dataStorage.getStorage().getId())
                .filter(excludedStorageIds::contains)
                .collect(Collectors.toList()), getSyncType());
        final Set<Long> requested = indexStatusRecorder.reindexRequested();
        final Map<Long, LocalDateTime> lastSuccess = indexStatusRecorder.lastSuccess();
        final Function<DataStorageWithShareMount, Long> getId = dataStorage -> dataStorage.getStorage().getId();
        final List<DataStorageWithShareMount> included = IndexStatusUtils.indexingOrder(storages.stream()
                .filter(dataStorage -> !excludedStorageIds.contains(getId.apply(dataStorage)))
                .collect(Collectors.toList()), requested, lastSuccess, getId);
        final StorageQueue<DataStorageWithShareMount> queue = new StorageQueue<>(included,
                IndexStatusUtils.dueForIndexing(included, requested, lastSuccess, minReindexAge, getId),
                getId, indexStatusRecorder::reindexRequested);
        final StoragePass.Result result = StoragePass.run(queue, indexThreads, getSyncType(), indexStatusRecorder,
                dataStorage -> dataStorage.getStorage().getName(), this::indexIfStillTaken);
        // the storages taken now: one may have moved to another service during the pass, which may be building it
        final Optional<Set<Long>> takenNow = indexCleanup
                ? StorageSelection.taken(allStorages, dataStorage -> dataStorage.getStorage().getId(), storageFilter,
                        indexStatusRecorder, this::loadStorageIds)
                : Optional.empty();
        if (takenNow.isPresent()) {
            // the storages with mounts leave the sensitive ones out, though the observer indexes their events: their
            // indexes are left to the services that take the unsized storages, as the ones of deleted storages.
            // An excluded storage keeps its documents recorded: the service that takes it deletes its index
            final Set<Long> excludedNow = loadExcludedStorageIds();
            final Set<Long> existing = cloudPipelineAPIClient.loadAllDataStorages().stream()
                    .filter(dataStorage -> dataStorage.getType() == DataStorageType.NFS)
                    .map(AbstractDataStorage::getId)
                    .collect(Collectors.toSet());
            final Set<Long> mounted = allStorages.stream()
                    .map(dataStorage -> dataStorage.getStorage().getId())
                    .collect(Collectors.toSet());
            StorageIndexCleanup.run(elasticsearchServiceClient, indexPrefix + indexName, existing,
                    existing.stream()
                            .filter(id -> mounted.contains(id)
                                    ? takenNow.get().contains(id)
                                    : storageFilter.isUnsized())
                            .collect(Collectors.toSet()),
                    excludedStorageIds.stream().filter(excludedNow::contains).collect(Collectors.toSet()),
                    storageFilter.isUnsized(), System.currentTimeMillis(), indexCleanupMinAge);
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

    OptionalLong indexIfStillTaken(final DataStorageWithShareMount dataStorage) {
        final Optional<Boolean> taken = StorageSelection.stillTaken(dataStorage.getStorage().getId(), storageFilter,
                indexStatusRecorder);
        if (!taken.isPresent()) {
            log.warn("Storage {} is not indexed: its documents cannot be read, they decide whether this service "
                    + "takes it", dataStorage.getStorage().getId());
            return OptionalLong.empty();
        }
        if (!taken.get()) {
            log.info("Storage {} is skipped: its documents moved it to another service since the pass started",
                    dataStorage.getStorage().getId());
            return OptionalLong.of(0);
        }
        return createIndexAndDocuments(dataStorage);
    }

    private Set<Long> loadStorageIds(final StorageFilter.Attribute attribute) {
        return ListUtils.emptyIfNull(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE,
                        attribute.getKey(), attribute.getValue()))
                .stream()
                .map(EntityVO::getEntityId)
                .collect(Collectors.toSet());
    }

    protected Set<Long> loadExcludedStorageIds() {
        return ListUtils.emptyIfNull(cloudPipelineAPIClient.searchEntriesByMetadata(AclClass.DATA_STORAGE,
                        storageExcludeKey, storageExcludeValue))
                .stream()
                .map(EntityVO::getEntityId)
                .collect(Collectors.toSet());
    }

    /**
     * @return the count of the indexed documents, or empty if the storage failed
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    OptionalLong createIndexAndDocuments(final DataStorageWithShareMount storageWithShareMount) {
        final AbstractDataStorage dataStorage = storageWithShareMount.getStorage();
        final LocalDateTime started = IndexStatusUtils.now();
        indexStatusRecorder.storageStarted(dataStorage.getId(), getSyncType());
        log.debug("Starting to  process storage: {}, id: {}.", dataStorage.getName(), dataStorage.getId());
        final String regionCode = getRegionCode(storageWithShareMount);
        final String alias = indexPrefix + indexName + String.format("-%d", dataStorage.getId());
        try {
            // A storage deleted after the list was loaded fails here, and shall not abort the rest of the cycle
            final EntityPermissionVO entityPermission = cloudPipelineAPIClient
                    .loadPermissionsForEntity(dataStorage.getId(), dataStorage.getAclClass());
            PermissionsContainer permissionsContainer = new PermissionsContainer();
            if (entityPermission != null) {
                permissionsContainer.add(entityPermission.getPermissions(), dataStorage.getOwner());
            }

            final Path mountFolder = mountStorageToRootIfNecessary(dataStorage);
            if (mountFolder == null) {
                log.warn("Unable to retrieve mount for [{}],  skipping...", dataStorage.getName());
                indexStatusRecorder.storageFailed(dataStorage.getId(), getSyncType(), started,
                        "Unable to mount the storage");
                return OptionalLong.empty();
            }

            final long documents = new StorageIndexWriter(elasticsearchServiceClient, elasticIndexService,
                    () -> indexStatusRecorder, indexShards, fileIndexSettings)
                    .write(dataStorage.getId(), alias, indexSettingsPath, getSyncType(),
                        (index, resumeFrom) -> createDocuments(index, mountFolder, dataStorage, regionCode,
                            permissionsContainer, resumeFrom));
            indexStatusRecorder.storageSucceeded(dataStorage.getId(), getSyncType(), started, documents);
            return OptionalLong.of(documents);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
            indexStatusRecorder.storageFailed(dataStorage.getId(), getSyncType(), started,
                    IndexStatusUtils.errorMessage(e));
            return OptionalLong.empty();
        }
    }

    protected String getRegionCode(DataStorageWithShareMount storageWithShareMount) {
        return Optional.ofNullable(storageWithShareMount.getShareMount())
                .flatMap(mount -> Optional.ofNullable(cloudRegions.get(mount.getRegionId()))
                        .map(AbstractCloudRegion::getRegionCode))
                .orElse(null);
    }

    @SuppressWarnings("checkstyle:ParameterNumber")
    private StorageIndexWriter.Written createDocuments(final String indexName, final Path mountFolder,
                                 final AbstractDataStorage dataStorage,
                                 final String regionCode,
                                 final PermissionsContainer permissionsContainer,
                                 final String resumeFrom) {
        return new NFSStorageWalker(walkThreads).walk(mountFolder, resumeFrom,
            () -> new IndexRequestContainer(requests -> BulkRetry.send(
                    bulk -> elasticsearchServiceClient.sendRequests(indexName, bulk), requests), bulkInsertSize,
                    bulkConcurrentRequests),
            (file, attributes, container) -> {
                final String relativePath = getRelativePath(mountFolder, file);
                container.add(new IndexRequest(indexName, DOC_MAPPING_TYPE,
                        StorageFileIds.of(dataStorage.getId(), relativePath, STANDARD_CLASS))
                        .source(dataStorageToDocument(
                                ESConstants.formatFileDate(attributes.lastModifiedTime().toInstant()),
                                attributes.size(), relativePath, dataStorage.getId(), dataStorage.getName(),
                                permissionsContainer, regionCode)));
            },
            position -> indexStatusRecorder.positionReached(dataStorage.getId(), position));
    }

    protected Path getMountFolder(final AbstractDataStorage dataStorage) {
        if (dataStorage.isMountExactPath()) {
            final String flatStoragePath = dataStorage.getPath()
                    .replace(":", "/").replace("/", "_");
            return Paths.get(getRootMountPoint(), flatStoragePath);
        } else {
            final String storageName = getStorageName(dataStorage.getPath());
            return Paths.get(getRootMountPoint(), getMountDirName(dataStorage.getPath()), storageName);
        }
    }

    protected Path mountStorageToRootIfNecessary(final AbstractDataStorage dataStorage) {
        if (!(dataStorage instanceof NFSDataStorage)) {
            log.warn("An error occurred: storage id={} has type={}", dataStorage.getId(), dataStorage.getType());
            return null;
        }
        final Path mountFolder = getMountFolder(dataStorage);
        if (mountFolder.toFile().exists()) {
            return mountFolder;
        }
        return nfsMounter.tryToMountStorage((NFSDataStorage) dataStorage, mountFolder.toFile())
               ? mountFolder
               : null;
    }

    protected DataStorageFile convertToStorageFile(final Path path, final Path mountFolder) {
        final DataStorageFile file = new DataStorageFile();
        file.setPath(getRelativePath(mountFolder, path));
        file.setName(file.getPath());
        file.setChanged(getLastModified(path));
        file.setSize(getSize(path));
        return file;
    }

    private String getRelativePath(final Path mountFolder, final Path path) {
        return mountFolder.relativize(path).toString();
    }

    private String getLastModified(final Path path) {
        try {
            return ESConstants.formatFileDate(Files.getLastModifiedTime(path).toInstant());
        } catch (IOException e) {
            log.error("Cannot get last modified time for file {}. Error: {}.", path.toAbsolutePath(), e.getMessage());
            return null;
        }
    }

    private Long getSize(final Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            log.error("Cannot get size for file file {}. Error: {}.", path.toAbsolutePath(), e.getMessage());
            return null;
        }
    }

    protected String getStorageName(final String path) {
        return path.replace(getNfsRootPath(path), "");
    }

    protected String getMountDirName(final String nfsPath) {
        String rootPath = getNfsRootPath(nfsPath);
        int index = rootPath.indexOf(':');
        if (index > 0) {
            return rootPath.substring(0, index);
        } else {
            if (index == 0) {
                throw new IllegalArgumentException("Invalid path");
            }
            return rootPath;
        }
    }

    private String getNfsRootPath(final String path) {
        Matcher matcher = NFS_ROOT_PATTERN.matcher(path);
        if (matcher.find()) {
            return matcher.group(1);
        } else {
            Matcher matcherWithHomeDir = NFS_PATTERN_WITH_HOME_DIR.matcher(path);
            if (matcherWithHomeDir.find()) {
                return matcherWithHomeDir.group(1);
            } else {
                throw new IllegalArgumentException("Invalid path");
            }
        }
    }

    private XContentBuilder dataStorageToDocument(final String lastModified, final Long size, final String path,
                                                  final Long storageId, final String storageName,
                                                  final PermissionsContainer permissions,
                                                  final String regionCode) {
        try (XContentBuilder jsonBuilder = XContentFactory.jsonBuilder()) {
            jsonBuilder
                    .startObject()
                    .field("lastModified", lastModified)
                    .field("size", size)
                    .field("path", path)
                    .field(DOC_TYPE_FIELD, SearchDocumentType.NFS_FILE.name())
                    .field("storage_id", storageId)
                    .field("storage_name", storageName)
                    .field("id", path)
                    .field("name", path)
                    .field("storage_region", regionCode)
                    .field("storage_class", STANDARD_CLASS)
                    .field("parentId", storageId)
                    .field(StorageFileIds.INDEXED_AT_FIELD, System.currentTimeMillis());

            jsonBuilder.array("allowed_users", permissions.getAllowedUsers().toArray());
            jsonBuilder.array("denied_users", permissions.getDeniedUsers().toArray());
            jsonBuilder.array("allowed_groups", permissions.getAllowedGroups().toArray());
            jsonBuilder.array("denied_groups", permissions.getDeniedGroups().toArray());

            jsonBuilder.endObject();
            return jsonBuilder;
        } catch (IOException e) {
            throw new IllegalArgumentException("An error occurred while creating document: ", e);
        }
    }
}
