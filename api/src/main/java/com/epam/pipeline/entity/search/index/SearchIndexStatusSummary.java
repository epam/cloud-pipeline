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

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * The indexing state of the whole platform, for admins.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchIndexStatusSummary {
    private LocalDateTime now;
    private int staleThresholdHours;
    private int heartbeatTimeoutSec;
    private List<SearchIndexService> services;
    private List<SearchIndexCoverage> coverage;
    private List<SearchIndexTypeStatus> types;
    private Map<SearchIndexDisplayStatus, Long> storageCounts;
    private List<SearchIndexFailedEntity> failedEntities;
    private long failedEntitiesCount;
}
