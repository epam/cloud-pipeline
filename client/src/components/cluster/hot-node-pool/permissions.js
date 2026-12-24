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

// `isAdmin` returns the user's raw `admin` field, not a strict boolean.
function hasBlanketManageRights (user) {
  return Boolean(isAdmin(user) || isRunAdmin(user));
}

// `NODE_POOL_CREATE`: ADMIN, RUN_ADMIN, or a NODE_POOL_MANAGER whose request carries a capacity
// reservation (`#vo.capacityReservationRequest != null`) - hence `canCreateAnyMode` below.
function canCreatePools (user) {
  return hasBlanketManageRights(user) || isNodePoolManager(user);
}

// `PermissionGrantingStrategyImpl.isGranted` passes any permission whose ACL owner sid is the
// caller, so ownership is a capability of its own here, not a role's privilege.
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
      canCreateAnyMode: false,
      canCreate: false
    };
  }
  const user = authenticatedUserInfo.value;
  return {
    // Without it, only the reservation-backed modes: the API requires a reservation in a
    // NODE_POOL_MANAGER's create request.
    canCreateAnyMode: hasBlanketManageRights(user),
    canCreate: canCreatePools(user)
  };
}

// `NODE_POOL_READ_FILTER` has already dropped the pools the user may not read, so reaching
// the client is itself the READ answer.
export function canReadPool (pool, authenticatedUserInfo) {
  return !!pool && !!currentUser(authenticatedUserInfo);
}

// `NODE_POOL_ID_WRITE`. A pool with no ACL row answers only through `owner`.
export function canEditPool (pool, authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  if (!user) {
    return false;
  }
  return hasBlanketManageRights(user) ||
    roleModel.writeAllowed(pool) ||
    isPoolOwner(pool, user);
}

// `NODE_POOL_ID_OWNER`, read through `owner` rather than the mask's OWNER bit: the
// all-permissions default a maskless pool arrives with sets that bit too.
export function canDeletePool (pool, authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return hasBlanketManageRights(user) || isPoolOwner(pool, user);
}

// The GUI offers permission changes to an admin and the pool's owner only, read through
// `owner` rather than the mask.
export function canChangePoolPermissions (pool, authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return Boolean(isAdmin(user)) || isPoolOwner(pool, user);
}

// Gates the AMI and launch configuration tabs - a GUI restriction, not an API one.
export function canEditPoolConfiguration (authenticatedUserInfo) {
  return hasBlanketManageRights(currentUser(authenticatedUserInfo));
}

// The pool card's chart button opens `/cluster/usage`, which reads `POST /report/pools` -
// ADMIN, RUN_ADMIN or ROLE_CLUSTER_READER, with no node-pool-manager exception.
export function canViewPoolUsage (authenticatedUserInfo) {
  const user = currentUser(authenticatedUserInfo);
  return isClusterReader(user) || isRunAdmin(user);
}
