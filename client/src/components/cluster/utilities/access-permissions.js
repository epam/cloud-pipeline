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

const ROLE_CLUSTER_READER = 'ROLE_CLUSTER_READER';

export function isAdmin (user) {
  if (user) {
    return user.admin;
  }
  return false;
}

export function isClusterReader (user) {
  if (isAdmin(user)) {
    return true;
  }
  if (user) {
    const {roles = []} = user;
    return roles.some((role) => role.name.toLowerCase() === ROLE_CLUSTER_READER.toLowerCase());
  }
  return false;
}

// `roleModel.userIs.*` returns the matching role object, not a boolean - coerced here.
// Its `userHasRole` mishandles admins and role-less users, so `isAdmin` carries that case.
export function isNodePoolManager (user) {
  return Boolean(roleModel.userIs.nodePoolManager(user));
}

export function isRunAdmin (user) {
  return Boolean(roleModel.userIs.runAdmin(user));
}

// `NodePoolApiService.loadAll` post-filters on a per-pool READ grant, so a user with no
// grant reaches the "Hot Node Pools" tab and finds the list empty.
export function canReadNodePools (user) {
  return !!user;
}
