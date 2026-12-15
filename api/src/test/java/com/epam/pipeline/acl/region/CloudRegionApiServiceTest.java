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

package com.epam.pipeline.acl.region;

import com.epam.pipeline.controller.vo.region.AWSRegionDTO;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.region.AwsRegion;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.manager.region.CloudRegionApiService;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.security.acl.AclPermission;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.test.creator.region.RegionCreatorUtils.getDefaultAwsRegionDTO;
import static com.epam.pipeline.test.creator.region.RegionCreatorUtils.getNonDefaultAwsRegion;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ContextConfiguration(classes = CloudRegionApiService.class)
public class CloudRegionApiServiceTest extends AbstractAclTest {

    private final AwsRegion region = getRegion(ID);
    private final AwsRegion anotherRegion = getRegion(ID_2);
    private final AWSRegionDTO regionDTO = getDefaultAwsRegionDTO();
    private final List<String> available = Collections.singletonList(TEST_STRING);

    @Autowired
    private CloudRegionApiService cloudRegionApiService;

    @Autowired
    private CloudRegionManager mockCloudRegionManager;

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllRegionsForSettingsReader() {
        initAclEntity(region);
        initAclEntity(anotherRegion);
        doReturn(mutableListOf(region, anotherRegion)).when(mockCloudRegionManager).loadAll();

        final List<AbstractCloudRegion> regions = new ArrayList<>(cloudRegionApiService.loadAll());

        assertThat(regions).containsExactly(region, anotherRegion);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldLoadOnlyPermittedRegionsForUser() {
        initAclEntity(region, AclPermission.READ);
        initAclEntity(anotherRegion);
        doReturn(mutableListOf(region, anotherRegion)).when(mockCloudRegionManager).loadAll();

        final List<AbstractCloudRegion> regions = new ArrayList<>(cloudRegionApiService.loadAll());

        assertThat(regions).containsExactly(region);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = SETTINGS_READER_ROLE)
    public void shouldLoadRegionForSettingsReader() {
        initAclEntity(region);
        doReturn(region).when(mockCloudRegionManager).load(ID);

        assertThat(cloudRegionApiService.load(ID)).isEqualTo(region);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyLoadRegionForUserWithoutPermission() {
        initAclEntity(region);
        doReturn(region).when(mockCloudRegionManager).load(ID);

        assertThrows(AccessDeniedException.class, () -> cloudRegionApiService.load(ID));
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllAvailableForSettingsReader() {
        doReturn(available).when(mockCloudRegionManager).loadAllAvailable(CloudProvider.AWS);

        assertThat(cloudRegionApiService.loadAllAvailable(CloudProvider.AWS)).isEqualTo(available);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadAllAvailableForUser() {
        assertThrows(AccessDeniedException.class, () -> cloudRegionApiService.loadAllAvailable(CloudProvider.AWS));
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyCreateForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> cloudRegionApiService.create(regionDTO));
        verify(mockCloudRegionManager, never()).create(regionDTO);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyUpdateForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> cloudRegionApiService.update(ID, regionDTO));
        verify(mockCloudRegionManager, never()).update(ID, regionDTO);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyDeleteForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> cloudRegionApiService.delete(ID));
        verify(mockCloudRegionManager, never()).delete(ID);
    }

    private static AwsRegion getRegion(final Long id) {
        final AwsRegion region = getNonDefaultAwsRegion(id);
        region.setOwner(ANOTHER_SIMPLE_USER);
        return region;
    }
}
