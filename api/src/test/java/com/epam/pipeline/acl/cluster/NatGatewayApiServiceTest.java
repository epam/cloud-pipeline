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

package com.epam.pipeline.acl.cluster;

import com.epam.pipeline.entity.cluster.nat.NatRoute;
import com.epam.pipeline.entity.cluster.nat.NatRoutingRulesRequest;
import com.epam.pipeline.manager.cluster.NatGatewayManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class NatGatewayApiServiceTest extends AbstractAclTest {

    private final List<NatRoute> routes = Collections.singletonList(NatRoute.builder().build());
    private final NatRoutingRulesRequest request = new NatRoutingRulesRequest(Collections.emptyList());

    @Autowired
    private NatGatewayApiService natGatewayApiService;

    @Autowired
    private NatGatewayManager natGatewayManager;

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldLoadAllRoutesForSettingsReader() {
        doReturn(routes).when(natGatewayManager).loadAllRoutes();

        assertThat(natGatewayApiService.loadAllRoutes()).isEqualTo(routes);
    }

    @Test
    @WithMockUser
    public void shouldDenyLoadAllRoutesForUser() {
        assertThrows(AccessDeniedException.class, () -> natGatewayApiService.loadAllRoutes());
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyRoutesCreationForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> natGatewayApiService.registerRoutingRulesCreation(request));
        verify(natGatewayManager, never()).registerRoutingRulesCreation(request);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyRoutesRemovalForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> natGatewayApiService.registerRoutingRulesRemoval(request));
        verify(natGatewayManager, never()).registerRoutingRulesRemoval(request);
    }

    @Test
    @WithMockUser(roles = SETTINGS_READER_ROLE)
    public void shouldDenyResolveAddressForSettingsReader() {
        assertThrows(AccessDeniedException.class, () -> natGatewayApiService.resolveAddress(TEST_STRING, null));
    }
}
