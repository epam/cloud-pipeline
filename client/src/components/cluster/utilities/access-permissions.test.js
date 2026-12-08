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

import {
  isClusterReader,
  isRunAdmin,
  isNodePoolManager,
  canReadNodePools
} from './access-permissions';

const plainUser = {admin: false, roles: []};
const clusterReader = {admin: false, roles: [{name: 'ROLE_CLUSTER_READER'}]};
const nodePoolManager = {admin: false, roles: [{name: 'ROLE_NODE_POOL_MANAGER'}]};
const runAdmin = {admin: false, roles: [{name: 'ROLE_RUN_ADMIN'}]};

describe('isNodePoolManager', () => {
  test('a NODE_POOL_MANAGER is one', () => {
    expect(isNodePoolManager(nodePoolManager)).toBe(true);
  });

  test('a plain user, a cluster reader and an unloaded user are not', () => {
    expect(isNodePoolManager(plainUser)).toBe(false);
    expect(isNodePoolManager(clusterReader)).toBe(false);
    expect(isNodePoolManager(undefined)).toBe(false);
  });
});

describe('isRunAdmin', () => {
  test('a RUN_ADMIN is one, and nobody else is', () => {
    expect(isRunAdmin(runAdmin)).toBe(true);
    expect(isRunAdmin(nodePoolManager)).toBe(false);
    expect(isRunAdmin(plainUser)).toBe(false);
    expect(isRunAdmin(undefined)).toBe(false);
  });
});

describe('canReadNodePools', () => {
  test('every authenticated user may, whatever their roles', () => {
    expect(canReadNodePools({admin: true, roles: []})).toBe(true);
    expect(canReadNodePools(clusterReader)).toBe(true);
    expect(canReadNodePools(nodePoolManager)).toBe(true);
    expect(canReadNodePools(runAdmin)).toBe(true);
    expect(canReadNodePools(plainUser)).toBe(true);
  });

  // A plain user reaching the tab is the point of this gate: the backend's per-pool READ
  // filter, not the client, decides what the list holds.
  test('a plain user may, without being a cluster reader', () => {
    expect(canReadNodePools(plainUser)).toBe(true);
    expect(isClusterReader(plainUser)).toBe(false);
  });

  test('an unloaded user may not', () => {
    expect(canReadNodePools(undefined)).toBe(false);
  });
});
