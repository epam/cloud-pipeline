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

package com.epam.pipeline.entity.cluster.pool;

import com.epam.pipeline.entity.pipeline.RunInstance;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.util.Map;


@Data
@NoArgsConstructor
public class InstanceRequest {
    private RunInstance instance;
    private Map<String, String> runtimeParameters;
    private String requestedImage;
    private Map<String, String> tags;

    /**
     * The node pool this request is bound to via {@code CP_CAP_POOL_ID}, if any. Unlike
     * {@link RunInstance#getPoolId()} on {@link #instance}, which records the pool a node actually
     * came from once assigned, this is the pool the request itself may only ever be satisfied from.
     */
    private Long requiredPoolId;
}
