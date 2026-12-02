/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

import roleModel from '../../../utils/roleModel';
import {
  isAdmin,
  isClusterReader,
  isRunAdmin,
  isNodePoolManager
} from '../utilities/access-permissions';

// `isAdmin` hands back the user's own `admin` field rather than a strict boolean, so this
// is coerced to keep every capability below a real boolean.
function hasBlanketManageRights (user) {
  return Boolean(isAdmin(user) || isRunAdmin(user));
}

// `NODE_POOL_CREATE`: ADMIN, RUN_ADMIN, or a NODE_POOL_MANAGER whose request carries a
// capacity reservation - which is why `canCreateAnyMode` forces that caller into future dated.
function canCreatePools (user) {
  return hasBlanketManageRights(user) || isNodePoolManager(user);
}

// `CheckPermissionHelper.isAllowed` grants the owner every permission whatever their roles,
// so ownership is a capability of its own here, not a role's privilege.
function isPoolOwner (pool, user) {
  const {owner} = pool || {};
  const {userName} = user || {};
  if (!owner || !userName) {
    return false;
  }
  return `${owner}`.toLowerCase() === `${userName}`.toLowerCase();
}

function currentUser (authenticatedUserInfo) {
  return authenticatedUserInfo && authenticatedUserInfo.value;
}

// Capabilities that belong to the user rather than to a pool. Creating is one: there is
// no pool to hold a grant yet.
export function getPoolPermissions (authenticatedUserInfo) {
  const loaded = !!authenticatedUserInfo &&
    !!authenticatedUserInfo.loaded &&
    !!authenticatedUserInfo.value;
  if (!loaded) {
    return {
      canManagePools: false,
      canCreateAnyMode: false,
      canCreate: false
    };
  }
  const user = authenticatedUserInfo.value;
  const blanketManager = hasBlanketManageRights(user);
  return {
    canManagePools: blanketManager, // open / edit / remove any pool outright
    canCreateAnyMode: blanketManager, // choose between Default and future-dated on create
    canCreate: canCreatePools(user)
  };
}

// `NODE_POOL_READ_FILTER` has already dropped the unreadable pools, so the mask is read
// only to judge a pool that reached the client from somewhere else.
export function canReadPool (pool, authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return hasBlanketManageRights(user) ||
    isClusterReader(user) ||
    roleModel.readAllowed(pool) ||
    isPoolOwner(pool, user);
}

// `NODE_POOL_ID_WRITE`: ADMIN or RUN_ADMIN outright, or a per-pool WRITE grant.
export function canEditPool (pool, authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return hasBlanketManageRights(user) ||
    roleModel.writeAllowed(pool) ||
    isPoolOwner(pool, user);
}

// `NODE_POOL_ID_OWNER`: ADMIN or RUN_ADMIN outright, or a per-pool OWNER grant. Whether the
// delete needs forcing is `needsForceToDeletePool`'s question, not this one's.
export function canDeletePool (pool, authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return hasBlanketManageRights(user) ||
    roleModel.isOwner(pool) ||
    isPoolOwner(pool, user);
}

// Granting is `hasRole('ADMIN') or ownerPermission(...)`: RUN_ADMIN is not admitted, and the
// backend reads the `owner` field rather than the mask.
export function canChangePoolPermissions (pool, authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return Boolean(isAdmin(user)) || isPoolOwner(pool, user);
}

// The pool card's chart button opens `/cluster/usage`, which reads `POST /report/pools` -
// ADMIN, RUN_ADMIN or ROLE_CLUSTER_READER, with no node-pool-manager exception.
export function canViewPoolUsage (authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return isClusterReader(user) || isRunAdmin(user);
}
