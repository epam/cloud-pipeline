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

import java.util.List;

/**
 * Which search services handle one sync type.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchIndexCoverage {
    private String syncType;
    /** The running services that index the type in full. */
    private List<String> services;
    /** The running services that apply incremental updates of the type (NFS observer). */
    private List<String> incrementalServices;
    /** The services that handle the type, but whose heartbeat stopped. */
    private List<String> downServices;
    /** More than one running pod takes some storages of the type: the work is done twice. */
    private boolean duplicated;
    /** The running services split the storages of the type by their storage filters. */
    private boolean split;
    /** The storage filters of the running services leave some storages of the type to none of them. */
    private boolean uncovered;
}
