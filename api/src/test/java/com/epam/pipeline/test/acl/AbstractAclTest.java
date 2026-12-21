/*
 * Copyright 2017-2021 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.test.acl;

import com.epam.pipeline.entity.AbstractSecuredEntity;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.manager.EntityManager;
import com.epam.pipeline.manager.quota.QuotaService;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.user.UserManager;
import com.epam.pipeline.security.UserContext;
import com.epam.pipeline.security.acl.JdbcMutableAclServiceImpl;
import lombok.AllArgsConstructor;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.acls.domain.AclAuthorizationStrategy;
import org.springframework.security.acls.domain.AclImpl;
import org.springframework.security.acls.domain.GrantedAuthoritySid;
import org.springframework.security.acls.domain.ObjectIdentityImpl;
import org.springframework.security.acls.domain.PermissionFactory;
import org.springframework.security.acls.domain.PrincipalSid;

import org.springframework.security.acls.model.Acl;
import org.springframework.security.acls.model.ObjectIdentity;
import org.springframework.security.acls.model.Permission;
import org.springframework.security.acls.model.PermissionGrantingStrategy;
import org.springframework.security.acls.model.Sid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;


import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;

/**
 * Superclass for all ACL layer tests
 */
@ExtendWith(SpringExtension.class)
@AclTestConfiguration
public abstract class AbstractAclTest {

    protected static final String ADMIN_ROLE = "ADMIN";
    protected static final String PIPELINE_ADMIN_ROLE = "PIPELINE_ADMIN";
    protected static final String TOOL_ADMIN_ROLE = "TOOL_ADMIN";
    protected static final String RUN_ADMIN_ROLE = "RUN_ADMIN";
    protected static final String USER_ADMIN_ROLE = "USER_ADMIN";
    protected static final String CONFIGURATION_MANAGER_ROLE = "CONFIGURATION_MANAGER";
    protected static final String ENTITIES_MANAGER_ROLE = "ENTITIES_MANAGER";
    protected static final String PIPELINE_MANAGER_ROLE = "PIPELINE_MANAGER";
    protected static final String VERSIONED_STORAGE_MANAGER = "VERSIONED_STORAGE_MANAGER";
    protected static final String OWNER_USER = "OWNER";
    protected static final String GENERAL_USER_ROLE = "USER";
    protected static final String USER_READER_ROLE = "USER_READER";
    protected static final String SETTINGS_READER_ROLE = "SETTINGS_READER";
    protected static final String SIMPLE_USER_ROLE = "SIMPLE_USER";
    protected static final String STORAGE_MANAGER_ROLE = "STORAGE_MANAGER";
    protected static final String STORAGE_ADMIN_ROLE = "STORAGE_ADMIN";
    protected static final String LIBRARY_ADMIN_ROLE = "LIBRARY_ADMIN";
    protected static final String STORAGE_READER_ROLE = "STORAGE_READER";
    protected static final String PIPELINE_READER_ROLE = "PIPELINE_READER";
    protected static final String PIPELINE_EXECUTOR_ROLE = "PIPELINE_EXECUTOR";
    protected static final String SIMPLE_USER = "SIMPLE_USER";
    protected static final String ANOTHER_SIMPLE_USER = "ANOTHER_SIMPLE_USER";
    protected static final String TEST_NAME = "TEST_NAME";
    protected static final String TEST_NAME_2 = "TEST_NAME_2";
    protected static final String TEST_PATH = "TEST_PATH";
    protected static final String TEST_PATH_2 = "TEST_PATH_2";
    protected static final String PERMISSION_EXECUTE = "EXECUTE";

    @Autowired
    protected PermissionGrantingStrategy grantingStrategy;

    @Autowired
    protected JdbcMutableAclServiceImpl aclService;

    @Autowired
    protected AclAuthorizationStrategy aclAuthorizationStrategy;

    @Autowired
    protected PermissionFactory permissionFactory;

    @Autowired
    protected AuthManager mockAuthManager;

    @Autowired
    protected UserManager mockUserManager;

    @Autowired
    protected EntityManager mockEntityManager;

    @Autowired
    protected QuotaService mockQuotaService;

    protected void initAclEntity(AbstractSecuredEntity entity, Permission permission) {
        initAclEntity(entity,
                Collections.singletonList(new UserPermission(SIMPLE_USER, permission.getMask())));
    }

    protected void initAclEntity(AbstractSecuredEntity entity) {
        initAclEntity(entity, Collections.emptyList());
    }

    protected void initAclEntity(AbstractSecuredEntity entity, AbstractGrantPermission permission) {
        initAclEntity(entity, Collections.singletonList(permission));
    }

    protected void initAclEntity(List<Pair<AbstractSecuredEntity, List<AbstractGrantPermission>>> pairs) {
        final Map<ObjectIdentity, Acl> acls = pairs.stream()
                .map(p -> initAclEntity(p.getLeft(), p.getRight()))
                .collect(Collectors.toMap(AclImpl::getObjectIdentity, Function.identity()));
        doReturn(acls).when(aclService).getObjectIdentities(anySet());
    }

    protected void initAclEntity(AbstractSecuredEntity entity, String role, Permission permission) {
        initAclEntity(entity,
                Collections.singletonList(new AuthorityPermission(permission.getMask(), role)));
    }

    protected AclImpl initAclEntity(AbstractSecuredEntity entity, List<AbstractGrantPermission> permissions) {
        ObjectIdentityImpl objectIdentity = new ObjectIdentityImpl(entity);
        AclImpl acl = new AclImpl(objectIdentity, entity.getId(), aclAuthorizationStrategy,
                grantingStrategy, null, null, true, new PrincipalSid(entity.getOwner()));
        if (CollectionUtils.isNotEmpty(permissions)) {
            IntStream
                    .range(0, permissions.size())
                    .forEach(i -> {
                        AbstractGrantPermission permission = permissions.get(i);
                        acl.insertAce(i, permissionFactory.buildFromMask(permission.mask), permission.toSid(), true);
                    });
        }
        doReturn(acl).when(aclService).readAclById(eq(objectIdentity), anyList());
        doReturn(acl).when(aclService).getAcl(eq(entity));
        doReturn(acl).when(aclService).getOrCreateObjectIdentity(eq(entity));
        doReturn(acl).when(aclService).getOrCreateObjectIdentity(eq(entity), eq(true));
        doReturn(acl).when(aclService).createAcl(eq(entity));
        doReturn(acl).when(aclService).updateAcl(acl);
        doReturn(Collections.singletonMap(objectIdentity, acl)).when(aclService).getObjectIdentities(anySet());
        doReturn(entity).when(mockEntityManager).load(entity.getAclClass(), entity.getId());
        doReturn(Optional.empty()).when(mockQuotaService).findActiveActionForUser(any(), any(), any());
        return acl;
    }

    protected AclImpl initAclEntity(AbstractSecuredEntity entity, List<AbstractGrantPermission> permissions,
                                    Acl parentAcl) {
        ObjectIdentityImpl objectIdentity = new ObjectIdentityImpl(entity);
        AclImpl acl = new AclImpl(objectIdentity, entity.getId(), aclAuthorizationStrategy,
                grantingStrategy, parentAcl, null, true, new PrincipalSid(entity.getOwner()));
        if (CollectionUtils.isNotEmpty(permissions)) {
            IntStream
                    .range(0, permissions.size())
                    .forEach(i -> {
                        AbstractGrantPermission permission = permissions.get(i);
                        acl.insertAce(i, permissionFactory.buildFromMask(permission.mask), permission.toSid(), true);
                    });
        }
        doReturn(acl).when(aclService).readAclById(eq(objectIdentity), anyList());
        doReturn(acl).when(aclService).getAcl(eq(entity));
        doReturn(acl).when(aclService).getOrCreateObjectIdentity(eq(entity));
        doReturn(acl).when(aclService).getOrCreateObjectIdentity(eq(entity), eq(true));
        doReturn(acl).when(aclService).createAcl(eq(entity));
        doReturn(acl).when(aclService).updateAcl(acl);
        doReturn(Collections.singletonMap(objectIdentity, acl)).when(aclService).getObjectIdentities(anySet());
        doReturn(entity).when(mockEntityManager).load(entity.getAclClass(), entity.getId());
        doReturn(Optional.empty()).when(mockQuotaService).findActiveActionForUser(any(), any(), any());
        return acl;
    }

    @AllArgsConstructor
    protected abstract static class AbstractGrantPermission {
        private int mask;

        public abstract Sid toSid();
    }

    protected static class UserPermission extends AbstractGrantPermission {
        private String userName;

        public UserPermission(String userName, int mask) {
            super(mask);
            this.userName = userName;
        }

        @Override
        public Sid toSid() {
            return new PrincipalSid(userName);
        }
    }

    protected static class AuthorityPermission extends AbstractGrantPermission {
        private String authorityName;

        public AuthorityPermission(int mask, String authorityName) {
            super(mask);
            this.authorityName = authorityName;
        }

        @Override
        public Sid toSid() {
            return new GrantedAuthoritySid(authorityName);
        }

    }

    @SafeVarargs
    protected final <T> List<T> mutableListOf(T... objects) {
        final List<T> list = new ArrayList<>();
        Collections.addAll(list, objects);
        return list;
    }

    protected void mockAuthUser(final String user) {
        mockSecurityContext();
        doReturn(user).when(mockAuthManager).getAuthorizedUser();
    }

    protected void mockSecurityContext() {
        doReturn(SecurityContextHolder.getContext().getAuthentication()).when(mockAuthManager).getAuthentication();
    }

    protected void mockUser(final String username) {
        doReturn(username).when(mockAuthManager).getAuthorizedUser();
    }

    protected void mockUserContext(final UserContext userContext) {
        doReturn(userContext).when(mockUserManager).loadUserContext(any());
    }

    protected void mockUser(final PipelineUser user) {
        doReturn(user).when(mockUserManager).loadByNameOrId(eq(user.getUserName()));
    }
}
