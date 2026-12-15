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

package com.epam.pipeline.acl.search;

import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.entity.search.index.SearchIndexStatusSummary;
import com.epam.pipeline.entity.search.index.SearchIndexStorageFilter;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import com.epam.pipeline.manager.search.SearchIndexStatusManager;
import com.epam.pipeline.security.acl.AclExpressions;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SearchIndexStatusApiService {

    private final SearchIndexStatusManager searchIndexStatusManager;

    @PreAuthorize(AclExpressions.ADMIN_OR_SETTINGS_READER)
    public SearchIndexStatusSummary getSummary() {
        return searchIndexStatusManager.getSummary();
    }

    @PreAuthorize(AclExpressions.ADMIN_OR_SETTINGS_READER)
    public PagedResult<List<SearchIndexStorageStatus>> filterStorages(final SearchIndexStorageFilter filter) {
        return searchIndexStatusManager.filterStorages(filter);
    }

    @PreAuthorize(AclExpressions.STORAGE_ID_READ)
    public SearchIndexStorageStatus loadStorageStatus(final Long id) {
        return searchIndexStatusManager.loadStorageStatus(id);
    }

    @PreAuthorize(AclExpressions.STORAGE_ID_WRITE)
    public SearchIndexStorageStatus requestReindex(final Long id) {
        return searchIndexStatusManager.requestReindex(id);
    }

    @PreAuthorize(AclExpressions.STORAGE_ID_WRITE)
    public boolean requestReindexIfPossible(final Long id) {
        return searchIndexStatusManager.requestReindexIfPossible(id);
    }
}
