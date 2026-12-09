/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.util;

import com.epam.pipeline.entity.docker.ManifestV2;
import com.epam.pipeline.entity.docker.ToolVersion;
import com.epam.pipeline.entity.pipeline.CommitStatus;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.pipeline.ToolScanStatus;
import com.epam.pipeline.entity.pipeline.run.parameter.RunSid;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.entity.scan.ToolOSVersion;
import com.epam.pipeline.entity.scan.ToolVersionScanResult;
import com.epam.pipeline.entity.scan.Vulnerability;
import com.epam.pipeline.entity.scan.VulnerabilitySeverity;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.manager.docker.DockerClient;
import com.epam.pipeline.manager.docker.DockerClientFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.mockito.Mockito;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * Utility class for testing help methods
 */
public final class TestUtils {
    private static final String TEST_DIGEST = "digest";
    public static final String LATEST_TAG = "latest";
    public static final long DOCKER_SIZE = 123456L;
    public static final String DEFAULT_STORAGE_NAME_PATTERN = "@@-home";
    public static final String TEMPLATE_REPLACE_MARK = "@@";
    private static final long PROJECT_ID = 1L;
    // predefined roles the migrations create but DefaultRoles does not list:
    // ROLE_ADVANCED_USER, ROLE_USER_METADATA_READER and ROLE_USER_READER
    private static final int EXTENDED_DEFAULT_ROLES_NUMBER = 3;
    public static final int EXPECTED_DEFAULT_ROLES_NUMBER =
            DefaultRoles.values().length + EXTENDED_DEFAULT_ROLES_NUMBER;

    private TestUtils() {
        // no op
    }

    /**
     * Helper method for mocking DockerClient functionality
     * @param dockerClientMock a {@link DockerClient} mock object
     * @param dockerClientFactoryMock a {@link DockerClientFactory} mock object
     * @return a mocking ManifestV2
     */
    public static ManifestV2 configureDockerClientMock(DockerClient dockerClientMock,
                                                       DockerClientFactory dockerClientFactoryMock) {
        ManifestV2 mockManifest = new ManifestV2();
        mockManifest.setConfig(new ManifestV2.Config(TEST_DIGEST, null));
        mockManifest.setDigest(TEST_DIGEST);
        mockManifest.setLayers(Collections.singletonList(new ManifestV2.Config(TEST_DIGEST, null)));

        Mockito.doReturn(dockerClientMock).when(dockerClientFactoryMock).getDockerClient(any());
        Mockito.doReturn(dockerClientMock).when(dockerClientFactoryMock).getDockerClient(any(), any());
        Mockito.doReturn(Collections.singletonList(LATEST_TAG)).when(dockerClientMock).getImageTags(any(), anyString());
        Mockito.doReturn(Collections.singletonList(LATEST_TAG)).when(dockerClientMock).findImageTags(any(), anyString());
        Mockito.doReturn(Optional.of(mockManifest)).when(dockerClientMock).deleteImage(any(), any(), any());

        ToolVersion toolVersion = new ToolVersion();
        toolVersion.setDigest("test_digest");
        toolVersion.setSize(DOCKER_SIZE);
        toolVersion.setVersion("test_version");
        Mockito.doReturn(toolVersion).when(dockerClientMock).getVersionAttributes(any(), any(), any());

        return mockManifest;
    }

    public static <T> void checkEquals(T origin, T loaded, ObjectMapper objectMapper) {
        Map<String, Object> originProperties = objectMapper.convertValue(origin, objectMapper.getTypeFactory()
            .constructParametricType(Map.class, String.class, Object.class));

        Map<String, Object> loadedProperties = objectMapper.convertValue(loaded, objectMapper.getTypeFactory()
            .constructParametricType(Map.class, String.class, Object.class));

        originProperties.forEach((key, value) -> Assertions.assertEquals(value, loadedProperties.get(key)));
    }

    public static void generateScanResult(int criticalVulnerabilitiesCount, int highVulnerabilitiesCount,
                                    int mediumVulnerabilitiesCount, ToolVersionScanResult versionScanResult) {
        final HashMap<VulnerabilitySeverity, Integer> count = new HashMap<>();
        count.put(VulnerabilitySeverity.Critical, criticalVulnerabilitiesCount);
        count.put(VulnerabilitySeverity.High, highVulnerabilitiesCount);
        count.put(VulnerabilitySeverity.Medium, mediumVulnerabilitiesCount);
        versionScanResult.setVulnerabilitiesCount(count);
        versionScanResult.setScanDate(new Date());
        versionScanResult.setSuccessScanDate(new Date());
        versionScanResult.setStatus(ToolScanStatus.COMPLETED);
        versionScanResult.setToolOSVersion(null);
    }

    public static void generateScanResult(int criticalVulnerabilitiesCount, int highVulnerabilitiesCount,
                                          int mediumVulnerabilitiesCount, ToolVersionScanResult versionScanResult,
                                          ToolOSVersion osVersion) {
        generateScanResult(criticalVulnerabilitiesCount, highVulnerabilitiesCount, mediumVulnerabilitiesCount,
                versionScanResult);
        versionScanResult.setToolOSVersion(osVersion);
    }

    public static ToolVersionScanResult generateScanResult(int criticalVulnerabilitiesCount,
                                                           int highVulnerabilitiesCount,
                                                           int mediumVulnerabilitiesCount) {
        ToolVersionScanResult result = new ToolVersionScanResult();
        generateScanResult(criticalVulnerabilitiesCount, highVulnerabilitiesCount, mediumVulnerabilitiesCount, result);
        return result;
    }

    public static Vulnerability createVulnerability(VulnerabilitySeverity severity) {
        Vulnerability v = new Vulnerability();
        v.setSeverity(severity);
        return v;
    }

    public static PipelineRun createPipelineRun(Long pipelineId, String params, TaskStatus status, String owner,
                                                Long parentRunId, Long entitiesId, Boolean isSpot, Long configurationId,
                                                List<RunSid> runSids, String podId, Long regionId) {
        PipelineRun run = new PipelineRun();
        run.setPipelineId(pipelineId);
        run.setStartDate(new Date());
        run.setInstanceStartDate(new Date());
        run.setEndDate(new Date());
        run.setStatus(status);
        run.setCommitStatus(CommitStatus.NOT_COMMITTED);
        run.setLastChangeCommitTime(new Date());
        run.setPodId(podId);
        run.setParams(params);
        run.setOwner(owner);
        run.setParentRunId(parentRunId);
        run.setRunSids(runSids);
        run.setProjectId(PROJECT_ID);

        RunInstance instance = new RunInstance();
        instance.setCloudRegionId(regionId);
        instance.setCloudProvider(CloudProvider.AWS);
        instance.setSpot(isSpot);
        instance.setNodeId("1");
        run.setInstance(instance);
        run.setEntitiesIds(Collections.singletonList(entitiesId));
        run.setConfigurationId(configurationId);
        return run;
    }

    public static Folder createFolder(final String name, final String owner) {
        Folder folder = new Folder();
        folder.setName(name);
        folder.setOwner(owner);
        return folder;
    }

    public static Date convertLocalDateTimeToDate(final LocalDateTime dt) {
        if (dt == null) {
            return null;
        } else {
            return Date.from(dt.atZone(ZoneId.systemDefault()).toInstant());
        }
    }
}
