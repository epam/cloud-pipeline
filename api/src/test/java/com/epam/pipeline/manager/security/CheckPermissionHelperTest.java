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

import com.epam.pipeline.entity.AbstractSecuredEntity;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.configuration.RunConfiguration;
import com.epam.pipeline.entity.datastorage.aws.AWSOmicsReferenceDataStorage;
import com.epam.pipeline.entity.datastorage.aws.AWSOmicsSequenceDataStorage;
import com.epam.pipeline.entity.datastorage.aws.S3bucketDataStorage;
import com.epam.pipeline.entity.datastorage.azure.AzureBlobStorage;
import com.epam.pipeline.entity.datastorage.gcp.GSBucketStorage;
import com.epam.pipeline.entity.datastorage.nfs.NFSDataStorage;
import com.epam.pipeline.entity.metadata.MetadataEntity;
import com.epam.pipeline.entity.pipeline.DockerRegistry;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.PipelineType;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.pipeline.ToolGroup;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.user.Role;
import com.epam.pipeline.manager.user.UserManager;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.PermissionEvaluator;
import org.springframework.security.acls.domain.GrantedAuthoritySid;
import org.springframework.security.acls.model.Sid;
import org.springframework.security.acls.model.SidRetrievalStrategy;

import java.util.Arrays;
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
    private static final List<Sid> LIBRARY_ADMIN = roleSids(DefaultRoles.ROLE_LIBRARY_ADMIN);
    private static final List<Sid> STORAGE_ADMIN = roleSids(DefaultRoles.ROLE_STORAGE_ADMIN);
    private static final List<Sid> PIPELINE_ADMIN = roleSids(DefaultRoles.ROLE_PIPELINE_ADMIN);
    private static final Long ID = 1L;
    private static final String NAME = "library-object";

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

    @Test
    public void shouldTreatALibraryAdministratorAsAScopedAdminOfEveryLibraryEntity() {
        final Pipeline versionedStorage = new Pipeline();
        versionedStorage.setPipelineType(PipelineType.VERSIONED_STORAGE);
        final List<AbstractSecuredEntity> libraryEntities = Arrays.asList(
                new Folder(), new Pipeline(), versionedStorage, new RunConfiguration(), new MetadataEntity(),
                new S3bucketDataStorage(ID, NAME, NAME), new AzureBlobStorage(), new GSBucketStorage(),
                new NFSDataStorage(ID, NAME, NAME), new AWSOmicsReferenceDataStorage(ID, NAME, NAME),
                new AWSOmicsSequenceDataStorage(ID, NAME, NAME));

        libraryEntities.forEach(entity -> assertTrue(permissionHelper.isScopedAdmin(entity, LIBRARY_ADMIN),
                entity.getClass().getSimpleName()));
    }

    @Test
    public void shouldTreatALibraryAdministratorAsAScopedAdminOfEveryLibraryAclClass() {
        Arrays.asList(AclClass.FOLDER, AclClass.PIPELINE, AclClass.CONFIGURATION, AclClass.DATA_STORAGE,
                AclClass.METADATA_ENTITY)
                .forEach(aclClass -> assertTrue(permissionHelper.isScopedAdmin(aclClass, LIBRARY_ADMIN),
                        aclClass.name()));
    }

    @Test
    public void shouldNotTreatALibraryAdministratorAsAScopedAdminOutsideTheLibrary() {
        Arrays.asList(new Tool(), new ToolGroup(), new DockerRegistry(), new PipelineRun(), new NodePool(),
                new PipelineUser(), new Role())
                .forEach(entity -> assertFalse(permissionHelper.isScopedAdmin(entity, LIBRARY_ADMIN),
                        entity.getClass().getSimpleName()));
        Arrays.asList(AclClass.TOOL, AclClass.TOOL_GROUP, AclClass.DOCKER_REGISTRY, AclClass.NODE_POOL,
                AclClass.PIPELINE_USER, AclClass.ROLE, AclClass.CLOUD_REGION, AclClass.ATTACHMENT)
                .forEach(aclClass -> assertFalse(permissionHelper.isScopedAdmin(aclClass, LIBRARY_ADMIN),
                        aclClass.name()));
    }

    @Test
    public void shouldNotTreatALibraryAdministratorAsAScopedReader() {
        // the role administers, so it never needs the read-only grant - and must not change what it means
        assertFalse(permissionHelper.isScopedReader(new Pipeline(), LIBRARY_ADMIN));
        assertFalse(permissionHelper.isScopedReader(AclClass.DATA_STORAGE, LIBRARY_ADMIN));
    }

    @Test
    public void shouldKeepTheNarrowerAdministratorsWithinTheirOwnTypes() {
        assertFalse(permissionHelper.isScopedAdmin(new Folder(), STORAGE_ADMIN));
        assertFalse(permissionHelper.isScopedAdmin(new Folder(), PIPELINE_ADMIN));
        assertFalse(permissionHelper.isScopedAdmin(AclClass.FOLDER, STORAGE_ADMIN));
        assertFalse(permissionHelper.isScopedAdmin(AclClass.FOLDER, PIPELINE_ADMIN));
        assertTrue(permissionHelper.isScopedAdmin(new NFSDataStorage(ID, NAME, NAME), STORAGE_ADMIN));
        assertTrue(permissionHelper.isScopedAdmin(new RunConfiguration(), PIPELINE_ADMIN));
    }

    private static List<Sid> roleSids(final DefaultRoles role) {
        return Collections.singletonList(new GrantedAuthoritySid(role.getName()));
    }
}
