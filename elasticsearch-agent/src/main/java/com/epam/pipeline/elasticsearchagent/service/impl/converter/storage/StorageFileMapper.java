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

package com.epam.pipeline.elasticsearchagent.service.impl.converter.storage;

import com.epam.pipeline.elasticsearchagent.utils.StorageFileIds;
import com.epam.pipeline.elasticsearchagent.model.PermissionsContainer;
import com.epam.pipeline.elasticsearchagent.utils.ESConstants;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.AbstractDataStorageItem;
import com.epam.pipeline.entity.datastorage.DataStorageFile;
import com.epam.pipeline.entity.search.SearchDocumentType;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.tuple.ImmutablePair;

import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;

import static com.epam.pipeline.elasticsearchagent.service.ElasticsearchSynchronizer.DOC_TYPE_FIELD;

public class StorageFileMapper {

    public static final String STANDARD_TIER = "STANDARD";

    /**
     * @return the id of the file's document: its storage, path and storage class
     */
    public String documentId(final DataStorageFile dataStorageFile, final AbstractDataStorage dataStorage) {
        return StorageFileIds.of(dataStorage.getId(), dataStorageFile.getPath(),
                MapUtils.emptyIfNull(dataStorageFile.getLabels())
                        .getOrDefault(ESConstants.STORAGE_CLASS_LABEL, STANDARD_TIER));
    }

    public Map<String, ?> fileToDocument(final DataStorageFile dataStorageFile,
                                         final AbstractDataStorage dataStorage,
                                         final String region,
                                         final PermissionsContainer permissions,
                                         final SearchDocumentType type) {
        final Map<String, String> labels = MapUtils.emptyIfNull(dataStorageFile.getLabels());
        final Map<String, Object> jsonMap = new HashMap<>();
        jsonMap.put("lastModified", dataStorageFile.getChanged());
        jsonMap.put("size", dataStorageFile.getSize());
        jsonMap.put("path", dataStorageFile.getPath());
        jsonMap.put("id", dataStorageFile.getPath());
        jsonMap.put("name", dataStorageFile.getPath());
        jsonMap.put("parentId", dataStorage.getId());
        jsonMap.put("tags", dataStorageFile.getTags());
        jsonMap.put("storage_id", dataStorage.getId());
        jsonMap.put("storage_name", dataStorage.getName());
        jsonMap.put("storage_region", region);
        jsonMap.put("is_deleted", Boolean.TRUE.equals(dataStorageFile.getDeleteMarker()));
        jsonMap.put("storage_class", labels.getOrDefault(ESConstants.STORAGE_CLASS_LABEL, STANDARD_TIER));
        jsonMap.put(DOC_TYPE_FIELD, type.name());
        jsonMap.put(StorageFileIds.INDEXED_AT_FIELD, System.currentTimeMillis());

        if (MapUtils.isNotEmpty(dataStorageFile.getVersions())) {
            final Map<String, ImmutablePair<Long, Integer>> versionSizesByStorageClass =
                    calculateVersionSizes(dataStorageFile.getVersions());
            for (final Map.Entry<String, ImmutablePair<Long, Integer>> entry
                    : versionSizesByStorageClass.entrySet()) {
                final String storageClassKey = entry.getKey().toLowerCase(Locale.ROOT);
                jsonMap.put(String.format("ov_%s_size", storageClassKey), entry.getValue().getLeft());
                jsonMap.put(String.format("ov_%s_count", storageClassKey), entry.getValue().getRight());
            }
        }

        jsonMap.put("allowed_users", permissions.getAllowedUsers().toArray());
        jsonMap.put("denied_users", permissions.getDeniedUsers().toArray());
        jsonMap.put("allowed_groups", permissions.getAllowedGroups().toArray());
        jsonMap.put("denied_groups", permissions.getDeniedGroups().toArray());
        return jsonMap;
    }

    private Map<String, ImmutablePair<Long, Integer>> calculateVersionSizes(
            final Map<String, AbstractDataStorageItem> versions) {
        final HashMap<String, ImmutablePair<Long, Integer>> result = new HashMap<>();
        for (final AbstractDataStorageItem v : versions.values()) {
            final DataStorageFile version = (DataStorageFile) v;
            final String storageClass = Optional.ofNullable(
                    MapUtils.emptyIfNull(version.getLabels()).get(ESConstants.STORAGE_CLASS_LABEL)
            ).orElse(STANDARD_TIER);
            result.compute(
                storageClass,
                (tier, tierSize) -> {
                    if (tierSize == null) {
                        return ImmutablePair.of(version.getSize(), 1);
                    } else {
                        return ImmutablePair.of(tierSize.getLeft() + version.getSize(), tierSize.getRight() + 1);
                    }
                }
            );
        }
        return result;
    }
}
