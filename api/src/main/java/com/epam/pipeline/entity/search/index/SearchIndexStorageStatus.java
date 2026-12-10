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

import com.epam.pipeline.entity.datastorage.DataStorageType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * The file index of one storage. A storage that was never indexed has only its storage fields set.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class SearchIndexStorageStatus {
    private Long storageId;
    private String storageName;
    private DataStorageType storageType;
    private String syncType;
    private SearchIndexSyncStatus status;
    private String serviceName;
    private LocalDateTime lastStarted;
    private LocalDateTime lastFinished;
    private LocalDateTime lastSuccess;
    private Long durationMs;
    private Long documents;
    private String lastError;
    private Integer consecutiveFailures;
    /** The last incremental update (NFS observer event) applied to the index. */
    private LocalDateTime lastUpdate;
    private boolean reindexRequested;
    /** Computed by the API. */
    private SearchIndexDisplayStatus displayStatus;
}
