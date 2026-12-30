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

package com.epam.pipeline.elasticsearchagent.service;

import com.epam.pipeline.elasticsearchagent.model.status.StorageIndexState;
import com.epam.pipeline.elasticsearchagent.model.status.SyncTypeStatus;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Records what the synchronizers do, for the search indexing status the API shows.
 * An implementation shall never throw: a failure to record a status shall not stop the indexing.
 * Every method is a no-op by default, which is what {@link #NOOP} uses when the recording is disabled.
 */
public interface IndexStatusRecorder {

    IndexStatusRecorder NOOP = new IndexStatusRecorder() { };

    /**
     * Records the synchronizers of this service and its schedule.
     */
    default void register(List<String> synchronizers, long schedulerDelay) { }

    default void cycleStarted() { }

    default void cycleFinished() { }

    /**
     * Sets what a synchronizer is doing now, e.g. "12 of 3400 storages"; {@code null} clears it.
     */
    default void activity(String syncType, String activity) { }

    default void storageStarted(Long storageId, String syncType) { }

    default void storageSucceeded(Long storageId, String syncType, LocalDateTime started, long documents) { }

    default void storageFailed(Long storageId, String syncType, LocalDateTime started, String error) { }

    default void storageExcluded(Collection<Long> storageIds, String syncType) { }

    /**
     * Records incremental updates (NFS observer events) applied to the storages' indexes.
     */
    default void storagesUpdated(Collection<Long> storageIds, String syncType) { }

    /**
     * @return the storages that an admin or an owner asked to index first
     */
    default Set<Long> reindexRequested() {
        return Collections.emptySet();
    }

    /**
     * @return when each storage was last indexed successfully; a storage never indexed has no entry
     */
    default Map<Long, LocalDateTime> lastSuccess() {
        return Collections.emptyMap();
    }

    /**
     * @return the documents the last successful indexing of each storage recorded; a storage never indexed has no
     * entry; empty if the status cannot be read, or is not recorded at all: a service that splits a type with others
     * cannot tell its storages then
     */
    default Optional<Map<Long, Long>> lastDocuments() {
        return Optional.empty();
    }

    default void typeFinished(SyncTypeStatus status) { }

    /**
     * @return what the service needs to update the storage's index in place; empty if nothing is recorded,
     * or the status cannot be read: the storage is then rebuilt
     */
    default Optional<StorageIndexState> indexState(Long storageId) {
        return Optional.empty();
    }

    default void indexBuilt(Long storageId, String syncType, String indexName, String mappingHash) { }

    default void passStarted(Long storageId, LocalDateTime passStarted) { }

    default void positionReached(Long storageId, String position) { }

    default void passFinished(Long storageId) { }

    default void entityFailed(String objectType, Long objectId, int attempts, LocalDateTime firstFailed,
                              boolean dropped, String error) { }

    default void entityRecovered(String objectType, Long objectId) { }
}
