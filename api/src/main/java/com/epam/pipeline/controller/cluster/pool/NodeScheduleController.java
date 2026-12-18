/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.controller.cluster.pool;

import com.epam.pipeline.acl.cluster.pool.NodeScheduleApiService;
import com.epam.pipeline.controller.AbstractRestController;
import com.epam.pipeline.controller.Result;
import com.epam.pipeline.controller.vo.cluster.pool.NodeScheduleVO;
import com.epam.pipeline.entity.cluster.pool.NodeSchedule;


import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Node schedules as entities of their own, which nothing in the platform calls any more: a pool's schedule is
 * written by the pool's own request, as its {@code schedule}, and read from the pool it belongs to.
 *
 * <p>Two of these operations now lead nowhere. A schedule created here can be attached to no pool, since a pool's
 * request no longer names one by id, and one a pool follows cannot be deleted here at all - the foreign key on
 * {@code node_pool.schedule_id} refuses it - so a delete only ever removes a schedule left over. Rewriting a
 * schedule a pool follows does still work here, by id, which is the other reason to prefer the pool's own request:
 * that one is checked against the permissions of the pool whose schedule it changes.
 *
 * @deprecated use {@code POST /cluster/pool} with the pool's {@code schedule}, and read a schedule from its pool.
 */
@Deprecated
@Controller
@Tag(name = "node-schedule-controller", description = "Node Schedule Management (deprecated)")
@RequiredArgsConstructor
@RequestMapping("/cluster/nodeSchedule")
@ResponseBody
public class NodeScheduleController extends AbstractRestController {

    private final NodeScheduleApiService apiService;

    @GetMapping
    @Operation(summary = "Returns all registered node schedules", deprecated = true)
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<List<NodeSchedule>> loadAll() {
        return Result.success(apiService.loadAll());
    }

    @GetMapping("{id}")
    @Operation(summary = "Returns a node schedule by id", deprecated = true)
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<NodeSchedule> load(final @PathVariable long id) {
        return Result.success(apiService.load(id));
    }

    @PostMapping
    @Operation(summary = "Creates or updates a node schedule", deprecated = true)
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<NodeSchedule> createOrUpdate(final @RequestBody NodeScheduleVO vo) {
        return Result.success(apiService.createOrUpdate(vo));
    }

    @DeleteMapping("{id}")
    @Operation(summary = "Deletes a node schedule by id", deprecated = true)
    @ApiResponses(value = {@ApiResponse(description = API_STATUS_DESCRIPTION)})
    public Result<NodeSchedule> delete(final @PathVariable long id) {
        return Result.success(apiService.delete(id));
    }

}
