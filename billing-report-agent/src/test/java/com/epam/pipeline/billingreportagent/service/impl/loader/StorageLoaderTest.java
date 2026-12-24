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

package com.epam.pipeline.billingreportagent.service.impl.loader;

import com.epam.pipeline.billingreportagent.model.EntityContainer;
import com.epam.pipeline.billingreportagent.service.impl.CloudPipelineAPIClient;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.S3bucketDataStorage;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.user.PipelineUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * The API answers an empty list with no payload, which the client returns as null.
 */
public class StorageLoaderTest {

    private static final Long ID = 1L;
    private static final String OWNER = "owner";

    private final CloudPipelineAPIClient apiClient = Mockito.mock(CloudPipelineAPIClient.class);
    private final StorageLoader loader = new StorageLoader(apiClient, null, "Billing status", "Exclude");
    private final PipelineUser user = new PipelineUser(OWNER);
    private final AwsRegion region = new AwsRegion();

    @BeforeEach
    public void setUp() {
        user.setId(ID);
        region.setId(ID);
        Mockito.doReturn(Collections.singletonList(user)).when(apiClient).loadAllUsers();
        Mockito.doReturn(null).when(apiClient).loadMetadataEntry(anyList());
        Mockito.doReturn(Collections.singletonList(region)).when(apiClient).loadAllCloudRegions();
        Mockito.doReturn(null).when(apiClient).searchEntriesByMetadata(any(), anyString(), anyString());
    }

    @Test
    public void shouldLoadStoragesWhenApiReturnsNoMetadataAndNoExcludedStorages() {
        final S3bucketDataStorage storage = new S3bucketDataStorage(ID, "storage", "storage");
        storage.setOwner(OWNER);
        storage.setRegionId(ID);
        Mockito.doReturn(Collections.singletonList(storage)).when(apiClient).loadAllDataStorages();

        final List<EntityContainer<AbstractDataStorage>> storages = loader.loadAllEntities();

        assertEquals(1, storages.size());
        assertEquals(storage, storages.get(0).getEntity());
        assertEquals(user, storages.get(0).getOwner().getEntity());
        assertNull(storages.get(0).getOwner().getMetadata());
        assertEquals(region, storages.get(0).getRegion());
    }

    @Test
    public void shouldLoadNoStoragesWhenApiReturnsNoStorages() {
        Mockito.doReturn(null).when(apiClient).loadAllDataStorages();

        assertTrue(loader.loadAllEntities().isEmpty());
    }
}
