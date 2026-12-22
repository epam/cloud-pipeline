/*
 * Copyright 2017-2025 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.configuration.RunConfiguration;
import com.epam.pipeline.entity.datastorage.aws.AWSOmicsReferenceDataStorage;
import com.epam.pipeline.entity.datastorage.aws.AWSOmicsSequenceDataStorage;
import com.epam.pipeline.entity.datastorage.aws.S3bucketDataStorage;
import com.epam.pipeline.entity.datastorage.azure.AzureBlobStorage;
import com.epam.pipeline.entity.datastorage.gcp.GSBucketStorage;
import com.epam.pipeline.entity.datastorage.nfs.NFSDataStorage;
import com.epam.pipeline.entity.pipeline.DockerRegistry;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.pipeline.ToolGroup;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.user.Role;
import com.epam.pipeline.manager.security.PermissionsService;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.acls.domain.AuditLogger;
import org.springframework.security.acls.domain.GrantedAuthoritySid;
import org.springframework.security.acls.model.AccessControlEntry;
import org.springframework.security.acls.model.Acl;
import org.springframework.security.acls.model.NotFoundException;
import org.springframework.security.acls.model.ObjectIdentity;
import org.springframework.security.acls.model.Permission;
import org.springframework.security.acls.model.PermissionGrantingStrategy;
import org.springframework.security.acls.model.Sid;
import org.springframework.util.Assert;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class PermissionGrantingStrategyImpl implements PermissionGrantingStrategy {

    private static final GrantResult GRANT_RESULT_NOT_FOUND = new GrantResult(false, false);
    private static final Set<String> STORAGE_CLASSES = new HashSet<>(
            Arrays.asList(
                    S3bucketDataStorage.class.getName(),
                    GSBucketStorage.class.getName(),
                    AzureBlobStorage.class.getName(),
                    NFSDataStorage.class.getName())
    );
    private static final Set<String> PIPELINE_CLASSES = new HashSet<>(
            Arrays.asList(Pipeline.class.getName(), RunConfiguration.class.getName()));
    // versioned storages are pipelines as well
    private static final String PIPELINE_CLASS = Pipeline.class.getName();

    private static final Set<String> TOOL_CLASSES = new HashSet<>(
            Arrays.asList(Tool.class.getName(), ToolGroup.class.getName(), DockerRegistry.class.getName()));

    private static final Set<String> USER_CLASSES = new HashSet<>(
            Arrays.asList(PipelineUser.class.getName(), Role.class.getName()));

    // what ROLE_RUN_ADMIN administers - the runs themselves and the node pools they land on
    private static final Set<String> RUN_ADMIN_CLASSES = new HashSet<>(
            Arrays.asList(PipelineRun.class.getName(), NodePool.class.getName()));
    private static final String NODE_POOL_CLASS = NodePool.class.getName();

    // what ROLE_LIBRARY_ADMIN administers - every object of the Library, storages of any type included;
    // metadata entities carry no ACL of their own and inherit their folder's
    private static final Set<String> LIBRARY_CLASSES = Stream.concat(
            Stream.concat(STORAGE_CLASSES.stream(), PIPELINE_CLASSES.stream()),
            Stream.of(Folder.class.getName(),
                    AWSOmicsReferenceDataStorage.class.getName(),
                    AWSOmicsSequenceDataStorage.class.getName()))
            .collect(Collectors.toSet());

    @Autowired
    private PermissionsService permissionsService;
    private final transient AuditLogger auditLogger;

    /**
     * Creates an instance with the logger which will be used to record granting and
     * denial of requested permissions.
     */
    public PermissionGrantingStrategyImpl(AuditLogger auditLogger) {
        Assert.notNull(auditLogger, "auditLogger cannot be null");
        this.auditLogger = auditLogger;
    }

    /**
     * For tests
     */
    protected PermissionGrantingStrategyImpl(AuditLogger auditLogger, PermissionsService permissionsService) {
        Assert.notNull(auditLogger, "auditLogger cannot be null");
        this.permissionsService = permissionsService;
        this.auditLogger = auditLogger;
    }

    /**
     * Determines authorization. The order of the <code>permission</code> and
     * <code>sid</code> arguments is <em>extremely important</em>! The method will iterate
     * through each of the <code>permission</code>s in the order specified. For each
     * iteration, all of the <code>sid</code>s will be considered, order of the sids defined as:
     * PRINCIPAL -> GROUP -> ROLE, which gives possibility to finetune permissions quiet flexible.
     * For each type of the SID the following approach is applied:
     * Method will try to match all SIDs in group and check permissions for them.
     * Then, if any SID match deny result, deny will prevail. If no deny was found, either
     * allow will be returned (if any) as result for the group or empty result will be returned
     * if no match at all, then based on PRINCIPAL -> GROUP -> ROLE order final result will be checked.
     * Finally, if no permissions were found, process will be repeated for the parent, then for its parent and etc.
     * @param permission         the exact permissions to scan for (order is important)
     * @param sids               the exact SIDs to scan for (order is important)
     * @param administrativeMode if <code>true</code> denotes the query is for
     *                           administrative purposes and no auditing will be undertaken
     * @return <code>true</code> if one of the permissions has been granted,
     * <code>false</code> if one of the permissions has been specifically revoked
     * @throws NotFoundException if an exact ACE for one of the permission bit masks and
     *                           SID combination could not be found
     */
    public boolean isGranted(Acl acl, List<Permission> permission, List<Sid> sids,
            boolean administrativeMode) throws NotFoundException {

        final Map<SidType, List<Sid>> sidsByType = AclUtils.groupSidsByType(sids);

        if (sidsByType.get(SidType.PRINCIPAL).stream().anyMatch(sid -> acl.getOwner().equals(sid))) {
            return true;
        }

        if (isScopedAdmin(acl, sidsByType.get(SidType.ROLE))) {
            return true;
        }

        if (isScopedReader(acl, sidsByType.get(SidType.ROLE)) && containsPermission(permission, AclPermission.READ)) {
            return true;
        }

        if (isScopedExecutor(acl, sidsByType.get(SidType.ROLE))
                && containsPermission(permission, AclPermission.EXECUTE)) {
            return true;
        }

        final List<AccessControlEntry> aces = acl.getEntries();

        for (Permission p : permission) {
            final GrantResult grantResult = Stream.of(SidType.PRINCIPAL, SidType.GROUP, SidType.ROLE)
                    .map(sidsByType::get)
                    .map(sidGroup -> calculateGrantingResultForSidGroup(p, sidGroup, aces, administrativeMode))
                    .filter(GrantResult::isFound)
                    .findFirst().orElse(GRANT_RESULT_NOT_FOUND);

            if (grantResult.isFound()) {
                return grantResult.isGrant();
            }
        }

        // No matches have been found so far
        if (acl.isEntriesInheriting() && (acl.getParentAcl() != null)) {
            // We have a parent, so let them try to find a matching ACE
            return acl.getParentAcl().isGranted(permission, sids, false);
        } else {
            // We either have no parent, or we're the uppermost parent
            throw new NotFoundException(
                    "Unable to locate a matching ACE for passed permissions and SIDs");
        }
    }

    private static boolean hasRole(List<Sid> roleSids, DefaultRoles role) {
        return roleSids.contains(new GrantedAuthoritySid(role.getName()));
    }

    private GrantResult calculateGrantingResultForSidGroup(Permission p, List<Sid> sids, List<AccessControlEntry> aces,
                                                           boolean administrativeMode) {
        GrantResult granting = GRANT_RESULT_NOT_FOUND;
        for (Sid sid: sids) {
            GrantResult grantResult = calculateGrantingResultForSid(p, sid, aces, administrativeMode);
            if (grantResult.isFound()) {
                if (!grantResult.isGrant()) {
                    return grantResult;
                } else {
                    // only safe allowing result for now, since we still can find reject,
                    // and it has priority over allow for the same SidType
                    granting = grantResult;
                }
            }
        }
        return granting;
    }

    private GrantResult calculateGrantingResultForSid(Permission p, Sid sid, List<AccessControlEntry> aces,
                                                      boolean administrativeMode) {
        for (AccessControlEntry ace : aces) {
            if (ace.getSid().equals(sid) && permissionsService.containsPermission(ace.getPermission(), p)) {
                // Found a matching ACE, so its authorization decision will
                // prevail
                if (permissionsService.permissionIsNotDenied(ace, ace.getPermission(), p)) {
                    // Success
                    if (!administrativeMode) {
                        auditLogger.logIfNeeded(true, ace);
                    }
                    return new GrantResult(true, true);
                } else {
                    // Failure for this permission, so stop search
                    // We will see if they have a different permission
                    // (this permission is 100% rejected for this SID)
                    if (!administrativeMode) {
                        auditLogger.logIfNeeded(false, ace);
                    }
                    return new GrantResult(true, false);
                }
            }
        }
        return GRANT_RESULT_NOT_FOUND;
    }

    private boolean isScopedAdmin(final Acl acl, final List<Sid> roleSids) {
        final String objectType = Optional.ofNullable(acl).map(Acl::getObjectIdentity)
                .map(ObjectIdentity::getType).orElse(null);

        if (objectType == null) {
            return false;
        }

        if (LIBRARY_CLASSES.contains(objectType) && hasRole(roleSids, DefaultRoles.ROLE_LIBRARY_ADMIN)) {
            return true;
        }

        if (STORAGE_CLASSES.contains(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_STORAGE_ADMIN);
        } else if (PIPELINE_CLASSES.contains(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_PIPELINE_ADMIN);
        } else if (TOOL_CLASSES.contains(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_TOOL_ADMIN);
        } else if (USER_CLASSES.contains(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_USER_ADMIN);
        } else if (RUN_ADMIN_CLASSES.contains(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_RUN_ADMIN);
        }
        return false;
    }

    private boolean isScopedReader(final Acl acl, final List<Sid> roleSids) {
        final String objectType = getObjectType(acl);
        if (STORAGE_CLASSES.contains(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_STORAGE_READER);
        } else if (PIPELINE_CLASS.equals(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_PIPELINE_READER);
        } else if (NODE_POOL_CLASS.equals(objectType)) {
            return hasRole(roleSids, DefaultRoles.ROLE_CLUSTER_READER);
        }
        return false;
    }

    private boolean isScopedExecutor(final Acl acl, final List<Sid> roleSids) {
        return PIPELINE_CLASS.equals(getObjectType(acl)) && hasRole(roleSids, DefaultRoles.ROLE_PIPELINE_EXECUTOR);
    }

    private static String getObjectType(final Acl acl) {
        return Optional.ofNullable(acl).map(Acl::getObjectIdentity).map(ObjectIdentity::getType).orElse(null);
    }

    private static boolean containsPermission(final List<Permission> permissions, final Permission permission) {
        return permissions.stream().anyMatch(p -> p.getMask() == permission.getMask());
    }

    @Getter
    private static final class GrantResult {

        private final boolean found;
        private final boolean grant;

        private GrantResult(boolean found, boolean grant) {
            this.found = found;
            this.grant = grant;
        }
    }



}
