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
package com.epam.pipeline.acl.library;

import com.epam.pipeline.controller.vo.configuration.RunConfigurationVO;
import com.epam.pipeline.entity.configuration.RunConfiguration;
import com.epam.pipeline.manager.configuration.RunConfigurationApiService;
import com.epam.pipeline.manager.configuration.RunConfigurationManager;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.configuration.ConfigurationCreatorUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ContextConfiguration;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

/**
 * ROLE_LIBRARY_ADMIN on the detached configuration gates.
 * {@link RunConfigurationApiService} is not scanned into the ACL test context on this branch,
 * hence the extra context class.
 */
@ContextConfiguration(classes = RunConfigurationApiService.class)
public class LibraryAdminRunConfigurationApiServiceTest extends AbstractAclTest {

    private final RunConfiguration runConfiguration =
            ConfigurationCreatorUtils.getRunConfiguration(ID, SIMPLE_USER);
    private final RunConfigurationVO runConfigurationVO = ConfigurationCreatorUtils.getRunConfigurationVO(ID, ID);

    @Autowired
    private RunConfigurationApiService runConfigurationApiService;

    @Autowired
    private RunConfigurationManager mockRunConfigurationManager;

    @Test
    @WithMockUser(username = ANOTHER_SIMPLE_USER, roles = LIBRARY_ADMIN_ROLE)
    public void shouldManageARunConfigurationWithoutPermissionsForLibraryAdmin() {
        // the configuration is owned by another user and its ACL grants nothing
        final RunConfigurationVO rootConfigurationVO = ConfigurationCreatorUtils.getRunConfigurationVO(ID, null);
        initAclEntity(runConfiguration);
        doReturn(runConfiguration).when(mockRunConfigurationManager).create(rootConfigurationVO);
        doReturn(runConfiguration).when(mockRunConfigurationManager).update(runConfigurationVO);
        doReturn(runConfiguration).when(mockRunConfigurationManager).delete(ID);
        doReturn(runConfiguration).when(mockRunConfigurationManager).load(ID);
        doReturn(mutableListOf(runConfiguration)).when(mockRunConfigurationManager).loadAll();

        assertThat(runConfigurationApiService.save(rootConfigurationVO)).isEqualTo(runConfiguration);
        assertThat(runConfigurationApiService.update(runConfigurationVO)).isEqualTo(runConfiguration);
        assertThat(runConfigurationApiService.delete(ID)).isEqualTo(runConfiguration);
        assertThat(runConfigurationApiService.load(ID)).isEqualTo(runConfiguration);
        assertThat(runConfigurationApiService.loadAll()).hasSize(1).contains(runConfiguration);
    }
}
