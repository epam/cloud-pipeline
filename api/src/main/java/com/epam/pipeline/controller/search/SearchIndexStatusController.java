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

package com.epam.pipeline.controller.search;

import com.epam.pipeline.acl.search.SearchIndexStatusApiService;
import com.epam.pipeline.controller.AbstractRestController;
import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.controller.Result;
import com.epam.pipeline.entity.search.index.SearchIndexStatusSummary;
import com.epam.pipeline.entity.search.index.SearchIndexStorageFilter;
import com.epam.pipeline.entity.search.index.SearchIndexStorageStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@Tag(name = "search-index-status-controller", description = "Search indexing status")
public class SearchIndexStatusController extends AbstractRestController {

    private static final String ID = "id";

    private final SearchIndexStatusApiService searchIndexStatusApiService;

    @GetMapping(value = "/search/index/status")
    @Operation(
            summary = "Returns the search indexing status of the platform.",
            description = "Returns the running search services, which sync types each one handles, the status "
                    + "of the last pass per sync type, the count of storages per index status, and the entities "
                    + "that failed to be indexed. Admins and settings readers only.")
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<SearchIndexStatusSummary> getSearchIndexStatus() {
        return Result.success(searchIndexStatusApiService.getSummary());
    }

    @PostMapping(value = "/search/index/status/storages")
    @Operation(
            summary = "Returns a page of the storages' search index statuses.",
            description = "Filters the storages by index status, storage type, search service and a part "
                    + "of the name, and returns one page of them. Admins and settings readers only.")
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<PagedResult<List<SearchIndexStorageStatus>>> filterStorageIndexStatuses(
            @RequestBody final SearchIndexStorageFilter filter) {
        return Result.success(searchIndexStatusApiService.filterStorages(filter));
    }

    @GetMapping(value = "/datastorage/{id}/index/status")
    @Operation(
            summary = "Returns the search index status of a data storage.",
            description = "Returns when the files of the storage were last indexed for search, and whether "
                    + "the indexing is in progress or failed. The error text is returned to admins and "
                    + "owners only.")
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<SearchIndexStorageStatus> loadStorageIndexStatus(@PathVariable(value = ID) final Long id) {
        return Result.success(searchIndexStatusApiService.loadStorageStatus(id));
    }

    @PostMapping(value = "/datastorage/{id}/index/reindex")
    @Operation(
            summary = "Requests the search indexing of a data storage.",
            description = "The search service that handles the storage type indexes the storage first in its "
                    + "next pass.")
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<SearchIndexStorageStatus> requestStorageReindex(@PathVariable(value = ID) final Long id) {
        return Result.success(searchIndexStatusApiService.requestReindex(id));
    }
}
