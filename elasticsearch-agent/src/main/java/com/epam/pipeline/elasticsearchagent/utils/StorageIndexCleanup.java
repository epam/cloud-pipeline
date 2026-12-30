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
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;

import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Deletes the storage file indexes left behind: the built ones behind no alias (a build that failed and could not
 * delete its index, an index the alias was moved away from), and the ones of storages that no longer exist.
 * Only the indexes created longer ago than {@code minAge} are deleted, so a build still running is not. Nothing is
 * deleted when the type has no storages: an empty storage list is more likely an error than the truth.
 */
@Slf4j
public final class StorageIndexCleanup {

    public static final Duration MIN_AGE = Duration.ofHours(24);
    public static final String MIN_AGE_HOURS = "${sync.file.index.cleanup.min.age.hours:24}";

    private StorageIndexCleanup() {
        // no-op
    }

    /**
     * @param aliasPrefix the alias of a storage's index without its id, e.g. {@code cp-s3-file}
     * @param storageIds the storages of the type that exist
     * @return the deleted indexes
     */
    public static List<String> run(final ElasticsearchServiceClient client, final String aliasPrefix,
                                   final Collection<Long> storageIds, final long now, final Duration minAge) {
        return run(client, aliasPrefix, storageIds, storageIds, true, now, minAge);
    }

    /**
     * Deletes the indexes left behind of the storages the service takes, and, if {@code deletedStorages}, the indexes
     * of the storages that no longer exist: a service that splits a type with others does not delete a build another
     * one is running.
     * @param storageIds the storages of the type that exist
     * @param ownStorageIds the storages of the type the service takes
     * @param deletedStorages whether the indexes of the storages that no longer exist are deleted
     * @return the deleted indexes
     */
    @SuppressWarnings({"PMD.AvoidCatchingGenericException", "checkstyle:ParameterNumber"})
    public static List<String> run(final ElasticsearchServiceClient client, final String aliasPrefix,
                                   final Collection<Long> storageIds, final Collection<Long> ownStorageIds,
                                   final boolean deletedStorages, final long now, final Duration minAge) {
        final Pattern pattern = Pattern.compile("(?:^|-)" + Pattern.quote(aliasPrefix) + "-(\\d+)$");
        if (CollectionUtils.isEmpty(storageIds)) {
            return Collections.emptyList();
        }
        final List<String> deleted = client.listIndices("*" + aliasPrefix + "-*").stream()
                .filter(index -> index.getCreated() > 0 && now - index.getCreated() > minAge.toMillis())
                .filter(index -> storageId(pattern, index.getName())
                        .map(id -> storageIds.contains(id)
                                ? ownStorageIds.contains(id) && isUnaliasedBuild(index, aliasPrefix + "-" + id)
                                : deletedStorages)
                        .orElse(false))
                .map(IndexInfo::getName)
                .collect(Collectors.toList());
        deleted.forEach(name -> {
            try {
                client.deleteIndex(name);
                log.info("Deleted the storage file index left behind {}", name);
            } catch (RuntimeException e) {
                log.warn("Failed to delete the storage file index left behind {}: {}", name, e.getMessage());
            }
        });
        return deleted;
    }

    /**
     * An index named as the alias itself is not a build: Elasticsearch creates it when the documents of the events
     * are written before the storage's first build, and it is kept.
     */
    private static boolean isUnaliasedBuild(final IndexInfo index, final String alias) {
        return CollectionUtils.isEmpty(index.getAliases()) && !index.getName().equals(alias);
    }

    private static Optional<Long> storageId(final Pattern pattern, final String indexName) {
        final Matcher matcher = pattern.matcher(indexName);
        return matcher.find() ? Optional.of(Long.parseLong(matcher.group(1))) : Optional.empty();
    }
}
