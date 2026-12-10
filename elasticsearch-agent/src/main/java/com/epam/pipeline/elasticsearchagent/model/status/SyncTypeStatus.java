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

package com.epam.pipeline.elasticsearchagent.model.status;

import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;

/**
 * The outcome of one pass of a synchronizer: an entity type, or all the storages of a file type.
 */
@Value
@Builder
public class SyncTypeStatus {
    String syncType;
    IndexSyncStatus status;
    LocalDateTime started;
    LocalDateTime finished;
    Long documents;
    Long failed;
    Long eventsLoaded;
    String error;
}
