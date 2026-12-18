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
package com.epam.pipeline.entity.cluster;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The services that use these classes only read them from the API's answers, so what has to hold is that
 * a node in the API's JSON reads back whole.
 */
@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
public class NodeInstanceJsonTest {

    private static final String NODE_UID = "8f1b5c2e-2c3a-4d3e-9a51-1f0c2b7d6e40";
    private static final String POD_UID = "0c7e2a91-5b6d-4f2e-8d3c-7a9b1e4f6d20";
    private static final String NODE = "{\"uid\":\"" + NODE_UID + "\",\"name\":\"ip-10-0-0-5.ec2.internal\","
            + "\"creationTimestamp\":\"2026-12-15T13:51:52Z\","
            + "\"addresses\":[{\"address\":\"10.0.0.5\",\"type\":\"InternalIP\"}],"
            + "\"labels\":{\"runid\":\"42\"},"
            + "\"allocatable\":{\"cpu\":\"2\",\"memory\":\"3829384Ki\"},"
            + "\"capacity\":{\"cpu\":\"2\",\"memory\":\"3931784Ki\"},"
            + "\"systemInfo\":{\"kubeletVersion\":\"v1.15.4\",\"osImage\":\"Amazon Linux 2023\"},"
            + "\"runId\":\"42\","
            + "\"pods\":[{\"uid\":\"" + POD_UID + "\",\"name\":\"42\",\"namespace\":\"default\","
            + "\"nodeName\":\"ip-10-0-0-5.ec2.internal\",\"phase\":\"Running\","
            + "\"containers\":[{\"name\":\"pipeline\",\"requests\":{\"cpu\":\"1\"},\"limits\":{\"memory\":\"2Gi\"},"
            + "\"status\":{\"status\":\"Running\",\"timestamp\":\"2026-12-15T14:00:00Z\"}}]}]}";

    private final ObjectMapper mapper = JsonMapper.builder()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .build();

    @Test
    public void shouldReadNodeFromApiJson() throws IOException {
        final NodeInstance node = mapper.readValue(NODE, NodeInstance.class);

        assertEquals(UUID.fromString(NODE_UID), node.getUid());
        assertEquals("42", node.getRunId());
        assertEquals("10.0.0.5", node.getAddresses().get(0).getAddress());
        assertEquals("3829384Ki", node.getAllocatable().get("memory"));
        assertEquals("3931784Ki", node.getCapacity().get("memory"));
        assertEquals("v1.15.4", node.getSystemInfo().getKubeletVersion());

        final PodInstance pod = node.getPods().get(0);
        assertEquals(UUID.fromString(POD_UID), pod.getUid());
        assertEquals("Running", pod.getPhase());

        final ContainerInstance container = pod.getContainers().get(0);
        assertEquals("2Gi", container.getLimits().get("memory"));
        assertTrue(container.isRunning());
    }
}
