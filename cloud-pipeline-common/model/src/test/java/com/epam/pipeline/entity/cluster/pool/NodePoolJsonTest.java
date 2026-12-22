/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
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

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The model's launch configuration keeps only the selector, so the API's full one has to read into it.
 */
public class NodePoolJsonTest {

    private static final String SHAREABLE_POOL = "{\"id\":7,\"poolType\":\"SHAREABLE_NODE\","
            + "\"launchConfig\":{\"kubeAssignPolicy\":{\"selector\":{\"label\":\"pool_id\",\"value\":\"7\"},"
            + "\"tolerances\":[],\"skipContainerRequests\":false},"
            + "\"cpuRequestsEnabled\":true,\"gpuRequestsEnabled\":false,\"ramRequestsEnabled\":true,"
            + "\"cpuRequestsReserved\":1,\"gpuRequestsReserved\":0,\"ramRequestsReserved\":\"1GiB\","
            + "\"additionalParameters\":{\"CP_CAP_EBS_VOLUMES_MOUNT_DISABLED\":\"true\"}}}";
    private static final String STANDARD_POOL = "{\"id\":8,\"poolType\":\"STANDARD\"}";

    private final ObjectMapper mapper = JsonMapper.builder()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .build();

    @Test
    public void shouldReadLaunchConfigSelectorFromApiJson() throws IOException {
        final NodePool pool = mapper.readValue(SHAREABLE_POOL, NodePool.class);

        assertEquals(NodePoolType.SHAREABLE_NODE, pool.getPoolType());
        final NodePoolLaunchConfig.Selector selector = pool.getLaunchConfig().getKubeAssignPolicy().getSelector();
        assertEquals("pool_id", selector.getLabel());
        assertEquals("7", selector.getValue());
    }

    @Test
    public void shouldReadPoolWithoutLaunchConfig() throws IOException {
        final NodePool pool = mapper.readValue(STANDARD_POOL, NodePool.class);

        assertEquals(NodePoolType.STANDARD, pool.getPoolType());
        assertNull(pool.getLaunchConfig());
    }
}
