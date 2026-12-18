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

package com.epam.pipeline.manager.security;

import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.manager.user.UserManager;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.PermissionEvaluator;
import org.springframework.security.acls.domain.GrantedAuthoritySid;
import org.springframework.security.acls.model.Sid;
import org.springframework.security.acls.model.SidRetrievalStrategy;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Covers the roles that grant access to every entity of a type, regardless of that entity's ACL.
 */
public class CheckPermissionHelperTest {

    private static final List<Sid> RUN_ADMIN = roleSids(DefaultRoles.ROLE_RUN_ADMIN);
    private static final List<Sid> CLUSTER_READER = roleSids(DefaultRoles.ROLE_CLUSTER_READER);

    private final CheckPermissionHelper permissionHelper = new CheckPermissionHelper(
            mock(PermissionEvaluator.class), mock(AuthManager.class),
            mock(SidRetrievalStrategy.class), mock(UserManager.class));

    @Test
    public void shouldTreatARunAdministratorAsAScopedAdminOfANodePool() {
        assertTrue(permissionHelper.isScopedAdmin(new NodePool(), RUN_ADMIN));
        assertTrue(permissionHelper.isScopedAdmin(AclClass.NODE_POOL, RUN_ADMIN));
    }

    @Test
    public void shouldTreatAClusterReaderAsAScopedReaderOfANodePool() {
        assertTrue(permissionHelper.isScopedReader(new NodePool(), CLUSTER_READER));
        assertTrue(permissionHelper.isScopedReader(AclClass.NODE_POOL, CLUSTER_READER));
    }

    @Test
    public void shouldNotTreatAClusterReaderAsAScopedAdminOfANodePool() {
        assertFalse(permissionHelper.isScopedAdmin(new NodePool(), CLUSTER_READER));
        assertFalse(permissionHelper.isScopedAdmin(AclClass.NODE_POOL, CLUSTER_READER));
    }

    @Test
    public void shouldNotTreatARunAdministratorAsAScopedReaderOfANodePool() {
        assertFalse(permissionHelper.isScopedReader(new NodePool(), RUN_ADMIN));
        assertFalse(permissionHelper.isScopedReader(AclClass.NODE_POOL, RUN_ADMIN));
    }

    private static List<Sid> roleSids(final DefaultRoles role) {
        return Collections.singletonList(new GrantedAuthoritySid(role.getName()));
    }
}
