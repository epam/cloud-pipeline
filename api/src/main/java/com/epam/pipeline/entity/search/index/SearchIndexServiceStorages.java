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

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The storages of its file types a search service takes. Several services split the storages of a type with it.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchIndexServiceStorages {
    /** At least this many documents recorded at the last successful indexing. */
    private long minDocuments;
    /** Fewer documents recorded than this, or {@code null} for no upper bound. */
    private Long maxDocuments;
    /** A {@code key=value} attribute the storages must have, or {@code null}. */
    private String include;
    /** A {@code key=value} attribute the storages must not have, or {@code null}. */
    private String exclude;
    /** Whether the storages with no documents recorded yet are taken. */
    private boolean unsized;

    /**
     * @return whether the service takes every storage
     */
    @JsonIgnore
    public boolean isAll() {
        return minDocuments <= 0 && maxDocuments == null && include == null && exclude == null && unsized;
    }
}
