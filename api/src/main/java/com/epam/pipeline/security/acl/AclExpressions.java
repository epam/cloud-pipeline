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

package com.epam.pipeline.security.acl;

public final class AclExpressions {

    public static final String OR = " OR ";
    public static final String AND = " AND ";

    public static final String ADMIN_ONLY = "hasRole('ADMIN')";
    public static final String RUN_ADMIN_ONLY = "hasRole('RUN_ADMIN')";
    public static final String TOOL_ADMIN_ONLY = "hasRole('TOOL_ADMIN')";
    public static final String STORAGE_ADMIN_ONLY = "hasRole('STORAGE_ADMIN')";
    public static final String PIPELINE_ADMIN_ONLY = "hasRole('PIPELINE_ADMIN')";
    public static final String USER_ADMIN_ONLY = "hasRole('USER_ADMIN')";
    /**
     * Admin of every Library object: folders, pipelines, versioned storages, configurations, data storages
     * and metadata entities. Only for gates whose object is always one of these - a gate taking an arbitrary
     * entity class relies on {@code CheckPermissionHelper.isScopedAdmin} instead.
     */
    public static final String LIBRARY_ADMIN_ONLY = "hasRole('LIBRARY_ADMIN')";
    public static final String ADMIN_OR_USER_ADMIN = ADMIN_ONLY + OR + USER_ADMIN_ONLY;

    public static final String OR_USER_READER = OR + "hasRole('USER_READER')";

    public static final String SCOPED_ADMIN_ON_CONTEXTUAL_PREFERENCE =
            "@contextualPreferencePermissionManager.hasScopedAdminPermission(#preference)";

    public static final String SCOPED_ADMIN_ON_CONTEXTUAL_PREFERENCE_RESOURCE =
            "@contextualPreferencePermissionManager.hasScopedAdminPermission(#resource)";

    public static final String USER_READ_FILTER =
            ADMIN_ONLY + OR + USER_ADMIN_ONLY + OR_USER_READER + OR + "hasPermission(filterObject, 'READ')";
    public static final String USER_READ_PERMISSION =
            "hasPermission(#id, 'com.epam.pipeline.entity.user.PipelineUser', 'READ')";

    /**
     * Operations on another user's JWT registry: platform admin, user admin, or ACL write on that user.
     */
    public static final String USER_WRITE_BY_USER_ID =
            "hasPermission(#userId, 'com.epam.pipeline.entity.user.PipelineUser', 'WRITE')";
    public static final String PIPELINE_CREATE = "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') OR " +
            "@pipelinePermissionManager.hasCreatePermission(#pipeline.pipelineType, #pipeline.parentFolderId)";

    public static final String PIPELINE_ID_MANAGE =
            "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') OR hasRole('PIPELINE_ADMIN') " +
                    "OR @pipelinePermissionManager.hasManagePermission(#id)";

    public static final String PIPELINE_ID_READ = "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') " +
                    "OR hasRole('PIPELINE_ADMIN')" +
                    " OR hasPermission(#id, 'com.epam.pipeline.entity.pipeline.Pipeline', 'READ')";
    public static final String PIPELINE_COPY = "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') OR " +
            "(" +
            " hasRole('PIPELINE_ADMIN') " +
            " AND " +
            " hasPermission(#parentFolderId, 'com.epam.pipeline.entity.pipeline.Folder','WRITE')" +
            ") " +
            "OR @pipelinePermissionManager.hasCopyPermission(#id, #parentFolderId)";

    public static final String PIPELINE_ID_WRITE = "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') " +
            "OR hasRole('PIPELINE_ADMIN') " +
            "OR hasPermission(#id, 'com.epam.pipeline.entity.pipeline.Pipeline', 'WRITE')";

    public static final String FOLDER_ID_CREATE = "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') OR "
            + "(#folder.parentId != null AND hasRole('FOLDER_MANAGER') AND "
            + "hasPermission(#folder.parentId, 'com.epam.pipeline.entity.pipeline.Folder','WRITE'))";

    public static final String PIPELINE_OBJECT_WRITE =
            "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') OR hasRole('PIPELINE_ADMIN') " +
                    "OR hasPermission(#pipeline, 'WRITE')";

    public static final String PIPELINE_VO_WRITE = "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') " +
            "OR hasRole('PIPELINE_ADMIN') OR " +
            "hasPermission(#pipeline.id, 'com.epam.pipeline.entity.pipeline.Pipeline', 'WRITE')";

    public static final String RUN_ID_READ =
            "hasRole('ADMIN') OR hasRole('RUN_ADMIN') OR @runPermissionManager.runPermission(#runId, 'READ')";

    public static final String RUN_ID_EXECUTE =
            "hasRole('ADMIN') OR hasRole('RUN_ADMIN') OR @runPermissionManager.runPermission(#runId, 'EXECUTE')";

    public static final String RUN_ID_WRITE =
            "hasRole('ADMIN') OR hasRole('RUN_ADMIN') OR @runPermissionManager.runPermission(#runId, 'WRITE')";

    public static final String RUN_ID_OWNER =
            "hasRole('ADMIN') OR hasRole('RUN_ADMIN') OR @runPermissionManager.runPermission(#runId, 'OWNER')";

    public static final String RUN_ID_SSH =
            "hasRole('ADMIN') OR hasRole('RUN_ADMIN') OR @runPermissionManager.isRunSshAllowed(#runId)";

    public static final String STORAGE_SHARED = "@grantPermissionManager.checkStorageShared(#id)";

    public static final String STORAGE_ID_READ =
            "(" + ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY + OR
                    + "@storagePermissionManager.storagePermissionById(#id, 'READ')" + ")" + AND + STORAGE_SHARED;

    public static final String STORAGE_ID_WRITE =
            "(" + ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY + OR
                    + "@storagePermissionManager.storagePermissionById(#id, 'WRITE')" + ")" + AND + STORAGE_SHARED;

    public static final String STORAGE_ID_OWNER =
            "(" + ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY + OR
                    + "@storagePermissionManager.storagePermissionById(#id, 'OWNER')" + ")" + AND + STORAGE_SHARED;

    public static final String STORAGE_MGMT_UPDATE =
            ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY
                    + OR + "@storagePermissionManager.storageMgmtPermission(#storage.id, 'OWNER')";

    /**
     * An S3 access point ARN widens the temporary credentials issued for a storage,
     * so only admins may set or clear it on an existing storage.
     */
    public static final String STORAGE_MGMT_UPDATE_WITH_ACCESS_POINT =
            "(" + STORAGE_MGMT_UPDATE + ")" + AND
                    + "(#storage.accessPointArn == null" + OR + ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY
                    + OR + STORAGE_ADMIN_ONLY + ")";

    public static final String STORAGE_ID_MGMT_DELETE =
            ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY + OR + "(" + "hasRole('STORAGE_MANAGER')"
                + AND + "@storagePermissionManager.storageMgmtPermission(#id, 'OWNER')" + ")";

    public static final String STORAGE_ID_TAGS_WRITE =
            "(" + ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY
                    + OR + "@storagePermissionManager.storageTagsPermission(#id, #tags, 'WRITE')" + ")"
            + AND + STORAGE_SHARED;

    public static final String STORAGE_ID_TAGS_REQUEST_WRITE =
            "(" + ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY
                    + OR + "@storagePermissionManager.storageTagsPermission(#id, #request, 'WRITE')" + ")"
            + AND + STORAGE_SHARED;

    public static final String ARCHIVED_PERMISSIONS =
            "hasRole('ROLE_STORAGE_ARCHIVE_MANAGER') OR hasRole('ROLE_STORAGE_ARCHIVE_READER')";

    public static final String STORAGE_SHOW_ARCHIVED_PERMISSIONS = "(#showArchived == false"
            + OR + STORAGE_ID_OWNER + OR + ARCHIVED_PERMISSIONS + ")";

    public static final String STORAGE_LIFECYCLE_READER = STORAGE_ID_OWNER + OR + STORAGE_ID_READ + AND
            + ARCHIVED_PERMISSIONS;

    public static final String STORAGE_LIFECYCLE_MANAGER = STORAGE_ID_OWNER + OR + STORAGE_ID_WRITE + AND
            + "hasRole('ROLE_STORAGE_ARCHIVE_MANAGER')";

    public static final String STORAGE_ID_PERMISSIONS =
            "("
                + "hasRole('ADMIN') OR hasRole('LIBRARY_ADMIN') OR hasRole('STORAGE_ADMIN') "
                    + "OR ("
                        + "@storagePermissionManager.storagePermissionById(#id, 'READ') "
                        + "AND @storagePermissionManager.storagePermissions(#id, #permissions) "
                    + ") "
            + ") "
            + AND + STORAGE_SHARED;

    public static final String STORAGE_PATHS_READ = ADMIN_ONLY + OR + LIBRARY_ADMIN_ONLY + OR + STORAGE_ADMIN_ONLY
            + OR + "@grantPermissionManager.hasDataStoragePathsPermission(returnObject, 'READ')";

    public static final String RUN_COMMIT_EXECUTE =
        "hasRole('ADMIN') OR (@runPermissionManager.runPermission(#runId, 'EXECUTE')"
            + " AND hasPermission(#registryId, 'com.epam.pipeline.entity.pipeline.DockerRegistry', 'WRITE'))";

    public static final String METADATA_OWNER = ADMIN_ONLY + OR +
            "@metadataPermissionManager.metadataOwnerPermission(#entityVO)";

    public static final String METADATA_UPDATE = ADMIN_ONLY + OR +
            "@metadataPermissionManager.editMetadataPermission(#metadataVO)";

    public static final String METADATA_UPDATE_KEY = ADMIN_ONLY + OR +
            "@metadataPermissionManager.editMetadataPermission(#entityVO, #key)";

    public static final String METADATA_FILTER = ADMIN_ONLY + OR +
            "@metadataPermissionManager.metadataPermission(" +
            "filterObject.entity.entityId, filterObject.entity.entityClass, 'READ')" +
            OR + "(" +
                "filterObject.entity.entityClass.name() == 'PIPELINE_USER'" +
                OR + "filterObject.entity.entityClass.name() == 'ROLE'" +
            ")" +
            AND + "hasRole('USER_METADATA_READER')";

    public static final String ACL_ENTITY_OWNER =
            "hasRole('ADMIN') or @grantPermissionManager.ownerPermission(#id, #aclClass)";

    public static final String ISSUE_AUTHOR = ADMIN_ONLY + OR +
            "@grantPermissionManager.modifyIssuePermission(#issueId)";

    public static final String COMMENT_AUTHOR = ADMIN_ONLY + OR +
            "@grantPermissionManager.modifyCommentPermission(#issueId, #commentId)";

    public static final String ISSUE_READ = ADMIN_ONLY + OR +
            "(@grantPermissionManager.issuePermission(#issueId, 'READ'))";

    public static final String ENTITY_READ = ADMIN_ONLY + OR +
            "(@metadataPermissionManager.metadataPermission(#entityVO.entityId, #entityVO.entityClass, 'READ'))";

    public static final String ISSUE_CREATE = ADMIN_ONLY + " OR (@metadataPermissionManager.metadataPermission(" +
            "#issueVO.entity.entityId, #issueVO.entity.entityClass, 'READ'))";

    public static final String ADMIN_OR_GENERAL_USER = "hasRole('ADMIN') OR hasRole('ROLE_USER')";

    public static final String NODE_READ = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR +
            "@grantPermissionManager.nodePermission(#name, 'READ')";

    public static final String CLOUD_NODE_READ = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR +
            "@grantPermissionManager.nodePermission(#name, #machineType, 'READ')";

    public static final String NODE_USAGE_READ = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR +
            "@grantPermissionManager.nodeUsagePermission(#name, 'READ')";

    public static final String NODE_READ_FILTER = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR +
            "@grantPermissionManager.nodePermission(filterObject, 'READ')";
    
    public static final String NODE_STOP = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR +
            "@grantPermissionManager.nodeStopPermission(#name, #machineType, 'EXECUTE')";

    public static final String TOOL_READ = ADMIN_ONLY + OR + TOOL_ADMIN_ONLY + OR +
            "hasPermission(#id, 'com.epam.pipeline.entity.pipeline.Tool', 'READ')";

    public static final String TOOL_WRITE = ADMIN_ONLY + OR + TOOL_ADMIN_ONLY + OR +
            "hasPermission(#id, 'com.epam.pipeline.entity.pipeline.Tool', 'WRITE')";

    public static final String OR_HAS_ASSIGNED_USER_OR_ROLE =
            " OR @grantPermissionManager.hasCloudProfilePermissions(#profileId)";

    public static final String DTS_REGISTRY_PERMISSIONS = ADMIN_ONLY + OR + "hasRole('ROLE_DTS_MANAGER')";

    public static final String ADMIN_OR_HAS_READ_ACCESS_ON_ENTITIES_FROM_LIST =
        ADMIN_ONLY + OR + "hasPermission(filterObject, 'READ')";

    public static final String ADMIN_OR_HAS_READ_ACCESS_ON_RETURN_OBJECT =
        ADMIN_ONLY + OR + "hasPermission(returnObject, 'READ')";

    public static final String ADMIN_OR_CLUSTER_READER = ADMIN_ONLY + OR + RUN_ADMIN_ONLY
            + OR + "hasRole('ROLE_CLUSTER_READER')";

    public static final String ADMIN_OR_BILLING_MANAGER = ADMIN_ONLY + OR
            + "hasRole('ROLE_BILLING_MANAGER')";

    public static final String NODE_POOL_MANAGER_ONLY = "hasRole('NODE_POOL_MANAGER')";
    public static final String NODE_POOL_CREATE = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR
            + "(" + NODE_POOL_MANAGER_ONLY + AND + "#vo.capacityReservationRequest != null)";
    public static final String NODE_POOL_ID_WRITE = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR
            + "hasPermission(#id, 'com.epam.pipeline.entity.cluster.pool.NodePool', 'WRITE')";
    public static final String NODE_POOL_ID_OWNER = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR
            + "hasPermission(#id, 'com.epam.pipeline.entity.cluster.pool.NodePool', 'OWNER')";
    public static final String NODE_POOL_READ_FILTER = ADMIN_OR_CLUSTER_READER + OR
            + "hasPermission(filterObject, 'READ')";
    public static final String NODE_POOL_RETURN_OBJECT_READ = ADMIN_OR_CLUSTER_READER + OR
            + "hasPermission(returnObject, 'READ')";

    public static final String CAPACITY_RESERVATION_ID_READ = ADMIN_ONLY + OR
            + "@capacityReservationPermissionManager.reservationPermission(#id, 'READ')";
    public static final String CAPACITY_RESERVATION_ID_OWNER = ADMIN_ONLY + OR
            + "@capacityReservationPermissionManager.reservationOwner(#id)";
    public static final String CAPACITY_BLOCK_OFFERING_READ = ADMIN_ONLY + OR + RUN_ADMIN_ONLY + OR
            + NODE_POOL_MANAGER_ONLY;

    private AclExpressions() {
        // no op
    }
}
