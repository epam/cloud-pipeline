/*
 * Copyright 2025 EPAM Systems, Inc. (https://www.epam.com/)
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
package com.epam.pipeline.security.acl;

import com.epam.pipeline.manager.security.PermissionsService;
import com.epam.pipeline.security.acl.redis.AllowAllAuthStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.acls.domain.*;
import org.springframework.security.acls.model.NotFoundException;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PermissionGrantingStrategyImplTest {

    public static final String FOLDER_ENTITY_TYPE = "com.epam.pipeline.entity.pipeline.Folder";
    public static final String PIPELINE_ENTITY_TYPE = "com.epam.pipeline.entity.pipeline.Pipeline";
    public static final String RUN_CONFIGURATION_ENTITY_TYPE =
            "com.epam.pipeline.entity.configuration.RunConfiguration";

    public static final String PIPELINE_RUN_ENTITY_TYPE = "com.epam.pipeline.entity.pipeline.PipelineRun";

    public static final String NODE_POOL_ENTITY_TYPE = "com.epam.pipeline.entity.cluster.pool.NodePool";

    public static final String S3_STORAGE_ENTITY_TYPE = "com.epam.pipeline.entity.datastorage.aws.S3bucketDataStorage";
    public static final String GS_STORAGE_ENTITY_TYPE = "com.epam.pipeline.entity.datastorage.azure.AzureBlobStorage";
    public static final String AZ_STORAGE_ENTITY_TYPE = "com.epam.pipeline.entity.datastorage.gcp.GSBucketStorage";
    public static final String NFS_STORAGE_ENTITY_TYPE = "com.epam.pipeline.entity.datastorage.nfs.NFSDataStorage";
    public static final String OMICS_REFERENCE_STORAGE_ENTITY_TYPE =
            "com.epam.pipeline.entity.datastorage.aws.AWSOmicsReferenceDataStorage";
    public static final String OMICS_SEQUENCE_STORAGE_ENTITY_TYPE =
            "com.epam.pipeline.entity.datastorage.aws.AWSOmicsSequenceDataStorage";

    public static final String USER_ENTITY_TYPE = "com.epam.pipeline.entity.user.PipelineUser";
    public static final String ROLE_ENTITY_TYPE = "com.epam.pipeline.entity.user.Role";

    public static final String TOOL_ENTITY_TYPE = "com.epam.pipeline.entity.pipeline.Tool";
    public static final String TOOL_GROUP_ENTITY_TYPE = "com.epam.pipeline.entity.pipeline.ToolGroup";
    public static final String REGISTRY_ENTITY_TYPE = "com.epam.pipeline.entity.pipeline.DockerRegistry";

    public static final long IDENTIFIER = 1L;
    public static final long IDENTIFIER_2 = 2L;

    PrincipalSid userSid;
    PrincipalSid user2Sid;
    GrantedAuthoritySid groupSid;
    GrantedAuthoritySid roleUserSid;
    GrantedAuthoritySid scopedRunAdminSid;
    GrantedAuthoritySid scopedStorageAdminSid;
    GrantedAuthoritySid scopedStorageReaderSid;
    GrantedAuthoritySid scopedClusterReaderSid;
    GrantedAuthoritySid scopedPipelineReaderSid;
    GrantedAuthoritySid scopedPipelineExecutorSid;
    GrantedAuthoritySid scopedToolAdminSid;
    GrantedAuthoritySid scopedPipelineAdminSid;
    GrantedAuthoritySid scopedUserAdminSid;
    GrantedAuthoritySid scopedLibraryAdminSid;

    PermissionGrantingStrategyImpl permissionGrantingStrategy;

    @BeforeEach
    public void setUp() throws Exception {
        userSid = new PrincipalSid("USER");
        user2Sid = new PrincipalSid("USER2");
        groupSid = new GrantedAuthoritySid("GROUP");
        roleUserSid = new GrantedAuthoritySid("ROLE_USER");
        scopedRunAdminSid = new GrantedAuthoritySid("ROLE_RUN_ADMIN");
        scopedStorageAdminSid = new GrantedAuthoritySid("ROLE_STORAGE_ADMIN");
        scopedStorageReaderSid = new GrantedAuthoritySid("ROLE_STORAGE_READER");
        scopedClusterReaderSid = new GrantedAuthoritySid("ROLE_CLUSTER_READER");
        scopedPipelineReaderSid = new GrantedAuthoritySid("ROLE_PIPELINE_READER");
        scopedPipelineExecutorSid = new GrantedAuthoritySid("ROLE_PIPELINE_EXECUTOR");
        scopedToolAdminSid = new GrantedAuthoritySid("ROLE_TOOL_ADMIN");
        scopedPipelineAdminSid = new GrantedAuthoritySid("ROLE_PIPELINE_ADMIN");
        scopedUserAdminSid = new GrantedAuthoritySid("ROLE_USER_ADMIN");
        scopedLibraryAdminSid = new GrantedAuthoritySid("ROLE_LIBRARY_ADMIN");

        permissionGrantingStrategy = new PermissionGrantingStrategyImpl(
                Mockito.mock(AuditLogger.class), new PermissionsService()
        );
    }

    @Test
    public void permissionShouldBeGrantedIfEntityACLHasRequiredACE() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        folder.insertAce(0, AclPermission.READ, userSid, true);

        assertTrue(
            permissionGrantingStrategy.isGranted(
                    folder, Collections.singletonList(AclPermission.READ),
                    Collections.singletonList(userSid), false
            )
        );
    }

    @Test
    public void permissionShouldBeGrantedIfUserIsOwner() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        folder.insertAce(0, AclPermission.READ, userSid, true);

        assertTrue(
            permissionGrantingStrategy.isGranted(
                folder, Collections.singletonList(AclPermission.READ),
                Collections.singletonList(userSid), false
            )
        );
    }

    @Test
    public void shouldThrowIfEntityACLDoesNotHaveRequiredACE() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                folder, Collections.singletonList(AclPermission.READ),
                Collections.singletonList(user2Sid), false
        ));
    }

    @Test
    public void permissionShouldBeGrantedIfUserHasRoleWhichHasAccess() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        folder.insertAce(0, AclPermission.READ, groupSid, true);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        folder, Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, groupSid), false
                )
        );
    }

    @Test
    public void permissionShouldBeGrantedIfUserHasAccessAndGroupHasDeny() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        folder.insertAce(0, AclPermission.READ, user2Sid, true);
        folder.insertAce(0, AclPermission.NO_READ, groupSid, false);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        folder, Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, groupSid), false
                )
        );
    }

    @Test
    public void permissionShouldNotBeGrantedIfUserHasDenyAndGroupHasAccess() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        folder.insertAce(0, AclPermission.READ, groupSid, true);
        folder.insertAce(0, AclPermission.NO_READ, user2Sid, false);

        assertFalse(
                permissionGrantingStrategy.isGranted(
                        folder, Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, groupSid), false
                )
        );
    }

    @Test
    public void permissionShouldNotBeGrantedIfGroupHasDenyAndRoleHasAccess() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        folder.insertAce(0, AclPermission.READ, roleUserSid, true);
        folder.insertAce(0, AclPermission.NO_READ, groupSid, false);

        assertFalse(
                permissionGrantingStrategy.isGranted(
                        folder, Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, groupSid, roleUserSid), false
                )
        );
    }

    @Test
    public void permissionShouldBeGrantedIfUserHasAccessToEntityButHasDenyForParent() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        AclImpl folder2 = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER_2), IDENTIFIER_2,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, folder,
                null, true, userSid);
        folder.insertAce(0, AclPermission.NO_READ, user2Sid, false);
        folder2.insertAce(0, AclPermission.READ, user2Sid, true);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        folder2, Collections.singletonList(AclPermission.READ),
                        Collections.singletonList(user2Sid), false
                )
        );
    }

    @Test
    public void permissionShouldNotBeGrantedIfUserHasDenyToEntityButHasAllowForParent() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        AclImpl folder2 = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER_2), IDENTIFIER_2,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, folder,
                null, true, userSid);
        folder.insertAce(0, AclPermission.READ, user2Sid, true);
        folder2.insertAce(0, AclPermission.NO_READ, user2Sid, false);

        assertFalse(
                permissionGrantingStrategy.isGranted(
                        folder2, Collections.singletonList(AclPermission.READ),
                        Collections.singletonList(user2Sid), false
                )
        );
    }

    @Test
    public void permissionShouldBeGrantedForPipelineIfUserHasPipelineAdmin() {
        AclImpl pipeline = new AclImpl(new ObjectIdentityImpl(PIPELINE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        pipeline, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedPipelineAdminSid), false
                )
        );

        AclImpl configuration = new AclImpl(new ObjectIdentityImpl(RUN_CONFIGURATION_ENTITY_TYPE, IDENTIFIER),
                IDENTIFIER, new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        configuration, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedPipelineAdminSid), false
                )
        );
    }

    @Test
    public void permissionShouldBeGrantedForUserOrGroupIfUserHasUserAdmin() {
        AclImpl user = new AclImpl(new ObjectIdentityImpl(USER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        user, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedUserAdminSid), false
                )
        );

        AclImpl role = new AclImpl(new ObjectIdentityImpl(ROLE_ENTITY_TYPE, IDENTIFIER),
                IDENTIFIER, new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        role, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedUserAdminSid), false
                )
        );
    }

    @Test
    public void permissionShouldBeGrantedForDatastorageIfUserHasStorageAdmin() {
        AclImpl s3Storage = new AclImpl(new ObjectIdentityImpl(S3_STORAGE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        s3Storage, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedStorageAdminSid), false
                )
        );

        AclImpl gsStorage = new AclImpl(new ObjectIdentityImpl(GS_STORAGE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        gsStorage, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedStorageAdminSid), false
                )
        );

        AclImpl azStorage = new AclImpl(new ObjectIdentityImpl(AZ_STORAGE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        azStorage, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedStorageAdminSid), false
                )
        );

        AclImpl nfsStorage = new AclImpl(new ObjectIdentityImpl(NFS_STORAGE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        nfsStorage, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedStorageAdminSid), false
                )
        );
    }

    @Test
    public void readShouldBeGrantedForDatastorageIfUserHasStorageReader() {
        for (String storageType : Arrays.asList(S3_STORAGE_ENTITY_TYPE, GS_STORAGE_ENTITY_TYPE,
                AZ_STORAGE_ENTITY_TYPE, NFS_STORAGE_ENTITY_TYPE)) {
            AclImpl storage = new AclImpl(new ObjectIdentityImpl(storageType, IDENTIFIER), IDENTIFIER,
                    new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                    null, true, userSid);

            assertTrue(
                    permissionGrantingStrategy.isGranted(
                            storage, Collections.singletonList(AclPermission.READ),
                            Arrays.asList(user2Sid, scopedStorageReaderSid), false
                    )
            );
        }
    }

    @Test
    public void readShouldBeGrantedForDatastorageIfUserHasStorageReaderAndDeny() {
        AclImpl s3Storage = new AclImpl(new ObjectIdentityImpl(S3_STORAGE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        s3Storage.insertAce(0, AclPermission.NO_READ, user2Sid, false);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        s3Storage, Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, scopedStorageReaderSid), false
                )
        );
    }

    @Test
    public void writeShouldNotBeGrantedForDatastorageByStorageReader() {
        AclImpl s3Storage = new AclImpl(new ObjectIdentityImpl(S3_STORAGE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                s3Storage, Collections.singletonList(AclPermission.WRITE),
                Arrays.asList(user2Sid, scopedStorageReaderSid), false
        ));
    }

    @Test
    public void writeShouldBeResolvedByAclForDatastorageIfUserHasStorageReader() {
        AclImpl s3Storage = new AclImpl(new ObjectIdentityImpl(S3_STORAGE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        s3Storage.insertAce(0, AclPermission.WRITE, user2Sid, true);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        s3Storage, Collections.singletonList(AclPermission.WRITE),
                        Arrays.asList(user2Sid, scopedStorageReaderSid), false
                )
        );
    }

    @Test
    public void readShouldNotBeGrantedForNonStorageEntityByStorageReader() {
        AclImpl folder = new AclImpl(new ObjectIdentityImpl(FOLDER_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                folder, Collections.singletonList(AclPermission.READ),
                Arrays.asList(user2Sid, scopedStorageReaderSid), false
        ));
    }

    @Test
    public void readShouldBeGrantedForPipelineIfUserHasPipelineReaderAndDeny() {
        AclImpl pipeline = new AclImpl(new ObjectIdentityImpl(PIPELINE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        pipeline.insertAce(0, AclPermission.NO_READ, user2Sid, false);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        pipeline, Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, scopedPipelineReaderSid), false
                )
        );
    }

    @Test
    public void executeShouldNotBeGrantedForPipelineByPipelineReader() {
        AclImpl pipeline = new AclImpl(new ObjectIdentityImpl(PIPELINE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                pipeline, Collections.singletonList(AclPermission.EXECUTE),
                Arrays.asList(user2Sid, scopedPipelineReaderSid), false
        ));
    }

    @Test
    public void executeShouldBeGrantedForPipelineIfUserHasPipelineExecutorAndDeny() {
        AclImpl pipeline = new AclImpl(new ObjectIdentityImpl(PIPELINE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
        pipeline.insertAce(0, AclPermission.NO_EXECUTE, user2Sid, false);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        pipeline, Collections.singletonList(AclPermission.EXECUTE),
                        Arrays.asList(user2Sid, scopedPipelineExecutorSid), false
                )
        );
    }

    @Test
    public void readShouldNotBeGrantedForPipelineByPipelineExecutor() {
        AclImpl pipeline = new AclImpl(new ObjectIdentityImpl(PIPELINE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                pipeline, Collections.singletonList(AclPermission.READ),
                Arrays.asList(user2Sid, scopedPipelineExecutorSid), false
        ));
    }

    @Test
    public void writeShouldNotBeGrantedForPipelineByPipelineReaderAndExecutor() {
        AclImpl pipeline = new AclImpl(new ObjectIdentityImpl(PIPELINE_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                pipeline, Collections.singletonList(AclPermission.WRITE),
                Arrays.asList(user2Sid, scopedPipelineReaderSid, scopedPipelineExecutorSid), false
        ));
    }

    @Test
    public void permissionShouldNotBeGrantedForRunConfigurationByPipelineReaderAndExecutor() {
        AclImpl configuration = new AclImpl(new ObjectIdentityImpl(RUN_CONFIGURATION_ENTITY_TYPE, IDENTIFIER),
                IDENTIFIER, new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                configuration, Arrays.asList(AclPermission.READ, AclPermission.EXECUTE),
                Arrays.asList(user2Sid, scopedPipelineReaderSid, scopedPipelineExecutorSid), false
        ));
    }

    @Test
    public void permissionShouldBeGrantedForPipelineRunIfUserHasPipelineRunAdmin() {
        AclImpl pipelineRun = new AclImpl(new ObjectIdentityImpl(PIPELINE_RUN_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        pipelineRun, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedRunAdminSid), false
                )
        );
    }

    @Test
    public void permissionShouldBeGrantedForNodePoolIfUserHasRunAdmin() {
        AclImpl nodePool = new AclImpl(new ObjectIdentityImpl(NODE_POOL_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        nodePool, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedRunAdminSid), false
                )
        );
    }

    @Test
    public void readShouldBeGrantedForNodePoolIfUserHasClusterReader() {
        AclImpl nodePool = new AclImpl(new ObjectIdentityImpl(NODE_POOL_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        nodePool, Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, scopedClusterReaderSid), false
                )
        );
    }

    @Test
    public void writeShouldNotBeGrantedForNodePoolByClusterReader() {
        AclImpl nodePool = new AclImpl(new ObjectIdentityImpl(NODE_POOL_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertThrows(NotFoundException.class, () -> permissionGrantingStrategy.isGranted(
                nodePool, Collections.singletonList(AclPermission.WRITE),
                Arrays.asList(user2Sid, scopedClusterReaderSid), false
        ));
    }

    @Test
    public void permissionShouldBeGrantedForToolEntitiesIfUserHasToolAdmin() {
        AclImpl tool = new AclImpl(new ObjectIdentityImpl(TOOL_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        tool, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedToolAdminSid), false
                )
        );

        AclImpl toolGroup = new AclImpl(new ObjectIdentityImpl(TOOL_GROUP_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        toolGroup, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedToolAdminSid), false
                )
        );

        AclImpl registry = new AclImpl(new ObjectIdentityImpl(REGISTRY_ENTITY_TYPE, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        registry, Collections.singletonList(AclPermission.OWNER),
                        Arrays.asList(user2Sid, scopedToolAdminSid), false
                )
        );
    }

    @Test
    public void permissionShouldBeGrantedForEveryLibraryEntityIfUserHasLibraryAdmin() {
        Arrays.asList(FOLDER_ENTITY_TYPE, PIPELINE_ENTITY_TYPE, RUN_CONFIGURATION_ENTITY_TYPE,
                S3_STORAGE_ENTITY_TYPE, GS_STORAGE_ENTITY_TYPE, AZ_STORAGE_ENTITY_TYPE, NFS_STORAGE_ENTITY_TYPE,
                OMICS_REFERENCE_STORAGE_ENTITY_TYPE, OMICS_SEQUENCE_STORAGE_ENTITY_TYPE)
                .forEach(type -> assertTrue(
                        permissionGrantingStrategy.isGranted(
                                ownedByUser(type), Collections.singletonList(AclPermission.OWNER),
                                Arrays.asList(user2Sid, scopedLibraryAdminSid), false
                        ), type));
    }

    @Test
    public void permissionShouldBeGrantedForLibraryEntityIfUserHasLibraryAdminAndDeny() {
        // admin-alike: an explicit deny on the object does not take the object away from the role
        final AclImpl folder = ownedByUser(FOLDER_ENTITY_TYPE);
        folder.insertAce(0, AclPermission.NO_WRITE, user2Sid, false);

        assertTrue(
                permissionGrantingStrategy.isGranted(
                        folder, Collections.singletonList(AclPermission.WRITE),
                        Arrays.asList(user2Sid, scopedLibraryAdminSid), false
                )
        );
    }

    @Test
    public void permissionShouldNotBeGrantedOutsideTheLibraryByLibraryAdmin() {
        Arrays.asList(TOOL_ENTITY_TYPE, TOOL_GROUP_ENTITY_TYPE, REGISTRY_ENTITY_TYPE, PIPELINE_RUN_ENTITY_TYPE,
                NODE_POOL_ENTITY_TYPE, USER_ENTITY_TYPE, ROLE_ENTITY_TYPE)
                .forEach(type -> assertThrows(NotFoundException.class,
                        () -> permissionGrantingStrategy.isGranted(
                                ownedByUser(type), Collections.singletonList(AclPermission.READ),
                                Arrays.asList(user2Sid, scopedLibraryAdminSid), false
                        ), type));
    }

    @Test
    public void permissionShouldNotBeGrantedForFolderByStorageOrPipelineAdmin() {
        assertThrows(NotFoundException.class,
                () -> permissionGrantingStrategy.isGranted(
                        ownedByUser(FOLDER_ENTITY_TYPE), Collections.singletonList(AclPermission.READ),
                        Arrays.asList(user2Sid, scopedStorageAdminSid, scopedPipelineAdminSid), false
                )
        );
    }

    private AclImpl ownedByUser(final String type) {
        return new AclImpl(new ObjectIdentityImpl(type, IDENTIFIER), IDENTIFIER,
                new AllowAllAuthStrategy(), permissionGrantingStrategy, null,
                null, true, userSid);
    }
}
