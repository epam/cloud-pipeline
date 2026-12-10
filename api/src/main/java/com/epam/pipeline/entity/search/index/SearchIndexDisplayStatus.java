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

package com.epam.pipeline.entity.search.index;

/**
 * The index state of a storage, as shown to users: the recorded status combined with the running services.
 */
public enum SearchIndexDisplayStatus {
    /** The last full indexing succeeded within the stale threshold. */
    UP_TO_DATE,
    /** The last full indexing succeeded, but longer ago than the stale threshold. */
    OUTDATED,
    /** A service is indexing the storage now. */
    INDEXING,
    /** The last indexing of the storage failed. */
    FAILED,
    /** The storage is excluded from the indexing by its metadata. */
    EXCLUDED,
    /** A service handles the storage type, but the storage was never indexed. */
    NEVER_INDEXED,
    /** Only incremental updates (NFS observer) handle the storage type, no full indexing. */
    INCREMENTAL,
    /** The services that handle the storage type stopped sending heartbeats. */
    SERVICE_DOWN,
    /** No running search service handles the storage type. */
    NO_SERVICE
}
