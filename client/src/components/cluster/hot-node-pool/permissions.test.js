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
  getPoolPermissions,
  canReadPool,
  canEditPool,
  canDeletePool,
  canChangePoolPermissions,
  canEditPoolConfiguration,
  canViewPoolUsage
} from './permissions';

const nodePoolManager = (userName = 'MANAGER') => ({
  admin: false,
  userName,
  roles: [{name: 'ROLE_NODE_POOL_MANAGER'}]
});

const everyCapabilityDenied = {
  canCreateAnyMode: false,
  canCreate: false
};

test('undefined gives every capability false', () => {
  expect(getPoolPermissions(undefined)).toEqual(everyCapabilityDenied);
});

test('{loaded: false} gives every capability false', () => {
  expect(getPoolPermissions({loaded: false})).toEqual(everyCapabilityDenied);
});

test('{loaded: true, value: undefined} gives every capability false', () => {
  expect(getPoolPermissions({loaded: true, value: undefined})).toEqual(everyCapabilityDenied);
});

test('an admin gets every capability', () => {
  const permissions = getPoolPermissions({loaded: true, value: {admin: true}});
  expect(permissions.canCreateAnyMode).toBe(true);
  expect(permissions.canCreate).toBe(true);
});

// `NodePoolApiService.create`'s `NODE_POOL_CREATE` ACL expression is
// `ADMIN OR RUN_ADMIN OR NODE_POOL_MANAGER` - a plain authenticated user with none of
// the three gets a 403 from the backend, so the client must not offer Create either.
test('a plain non-admin, with no role, cannot create or manage anything', () => {
  const permissions = getPoolPermissions({loaded: true, value: {admin: false, roles: []}});
  expect(permissions.canCreate).toBe(false);
  expect(permissions.canCreateAnyMode).toBe(false);
});

test('a cluster reader gains no management rights beyond a plain non-admin', () => {
  const permissions = getPoolPermissions({
    loaded: true,
    value: {admin: false, roles: [{name: 'ROLE_CLUSTER_READER'}]}
  });
  expect(permissions.canCreate).toBe(false);
  expect(permissions.canCreateAnyMode).toBe(false);
});

// The reservation-backed modes are Future dated and ML Block; the API's create expression
// requires such a request from this role, so Default is the mode it may not reach.
test('a NODE_POOL_MANAGER may create a reservation-backed pool only', () => {
  const permissions = getPoolPermissions({
    loaded: true,
    value: {admin: false, roles: [{name: 'ROLE_NODE_POOL_MANAGER'}]}
  });
  expect(permissions.canCreate).toBe(true);
  expect(permissions.canCreateAnyMode).toBe(false);
});

test('a RUN_ADMIN gets every capability, same as an admin', () => {
  const permissions = getPoolPermissions({
    loaded: true,
    value: {admin: false, roles: [{name: 'ROLE_RUN_ADMIN'}]}
  });
  expect(permissions.canCreate).toBe(true);
  expect(permissions.canCreateAnyMode).toBe(true);
});

// Mask bits, as `roleModel` reads them.
const READ = 1;
const WRITE = 2;
const OWNER = 8;

const plainUser = (userName) => ({admin: false, userName, roles: []});

// `NODE_POOL_READ_FILTER` drops the pools the user may not read before the client sees
// them, so a pool in hand is a readable one whatever its mask says.
describe('canReadPool', () => {
  test('any loaded user reads a pool that reached the client', () => {
    expect(canReadPool({mask: 0}, {value: plainUser()})).toBe(true);
    expect(canReadPool({mask: READ}, {value: plainUser()})).toBe(true);
    expect(canReadPool({mask: 0}, {value: {admin: true}})).toBe(true);
  });

  test('no pool, or no loaded user, reads nothing', () => {
    expect(canReadPool(undefined, {value: plainUser()})).toBe(false);
    expect(canReadPool({mask: READ}, undefined)).toBe(false);
    expect(canReadPool({mask: READ}, {value: undefined})).toBe(false);
  });
});

describe('canEditPool', () => {
  test('an admin may edit any pool', () => {
    expect(canEditPool({mask: 0}, {value: {admin: true}})).toBe(true);
  });

  test('a RUN_ADMIN may edit any pool', () => {
    expect(canEditPool({mask: 0}, {value: {admin: false, roles: [{name: 'ROLE_RUN_ADMIN'}]}}))
      .toBe(true);
  });

  test('a WRITE grant earns an edit on a pool owned by somebody else', () => {
    expect(canEditPool({owner: 'SOMEONE_ELSE', mask: WRITE}, {value: plainUser('USER')}))
      .toBe(true);
    expect(canEditPool({owner: 'SOMEONE_ELSE', mask: 15}, {value: plainUser('USER')}))
      .toBe(true);
  });

  test('a READ grant alone, or no mask at all, earns no edit', () => {
    expect(canEditPool({owner: 'SOMEONE_ELSE', mask: READ}, {value: plainUser('USER')}))
      .toBe(false);
    expect(canEditPool({owner: 'SOMEONE_ELSE', mask: 0}, {value: plainUser('USER')}))
      .toBe(false);
    expect(canEditPool({owner: 'SOMEONE_ELSE'}, {value: nodePoolManager()})).toBe(false);
  });

  // `PermissionGrantingStrategyImpl.isGranted` passes the ACL owner's sid whatever the
  // grants say, so the owner needs no role and no grant of their own.
  test('the owner may edit, whatever the mask and whatever their roles', () => {
    expect(canEditPool({owner: 'MANAGER', mask: 0}, {value: nodePoolManager()})).toBe(true);
    expect(canEditPool({owner: 'USER', mask: 0}, {value: plainUser('USER')})).toBe(true);
  });

  test('ownership is matched case-insensitively', () => {
    expect(canEditPool({owner: 'manager', mask: 0}, {value: nodePoolManager('MANAGER')}))
      .toBe(true);
  });

  test('a NODE_POOL_MANAGER may not edit a pool owned by somebody else', () => {
    expect(canEditPool({owner: 'SOMEONE_ELSE', mask: 0}, {value: nodePoolManager()}))
      .toBe(false);
  });

  // `openEditPoolModal` requires `canReadPool`, which needs a loaded user, so a WRITE bit
  // read before the user arrives would render an Edit button that does nothing.
  test('an unloaded user may not edit, whatever the mask', () => {
    expect(canEditPool({mask: WRITE}, undefined)).toBe(false);
    expect(canEditPool({mask: 15}, {loaded: false, value: undefined})).toBe(false);
  });

  test('a pool with neither owner nor mask is editable by nobody but an admin', () => {
    expect(canEditPool({}, {value: nodePoolManager()})).toBe(false);
    expect(canEditPool({}, {value: {admin: true}})).toBe(true);
  });
});

describe('canChangePoolPermissions', () => {
  test('an admin may', () => {
    expect(canChangePoolPermissions({mask: 0}, {value: {admin: true}})).toBe(true);
  });

  test('the owner may', () => {
    expect(canChangePoolPermissions({owner: 'USER', mask: 0}, {value: plainUser('USER')}))
      .toBe(true);
  });

  // The GUI keeps permission changes to an admin and the owner; a WRITE grant is not ownership.
  test('a RUN_ADMIN and a WRITE grant may not', () => {
    expect(canChangePoolPermissions(
      {mask: OWNER},
      {value: {admin: false, roles: [{name: 'ROLE_RUN_ADMIN'}]}}
    )).toBe(false);
    expect(canChangePoolPermissions({mask: WRITE}, {value: plainUser('USER')})).toBe(false);
  });

  test('an unloaded user may not', () => {
    expect(canChangePoolPermissions({owner: 'USER'}, undefined)).toBe(false);
  });
});

describe('canEditPoolConfiguration', () => {
  test('an admin and a RUN_ADMIN may', () => {
    expect(canEditPoolConfiguration({value: {admin: true}})).toBe(true);
    expect(canEditPoolConfiguration({value: {admin: false, roles: [{name: 'ROLE_RUN_ADMIN'}]}}))
      .toBe(true);
  });

  test('a NODE_POOL_MANAGER and a plain user may not', () => {
    expect(canEditPoolConfiguration({value: nodePoolManager()})).toBe(false);
    expect(canEditPoolConfiguration({value: plainUser('USER')})).toBe(false);
  });

  test('an unloaded user may not', () => {
    expect(canEditPoolConfiguration(undefined)).toBe(false);
  });
});

// The chart button leads to `/cluster/usage`, gated on ADMIN_OR_CLUSTER_READER, so the
// NODE_POOL_MANAGER role alone does not earn it.
describe('canViewPoolUsage', () => {
  test('an admin may view pool usage', () => {
    expect(canViewPoolUsage({value: {admin: true}})).toBe(true);
  });

  test('a cluster reader may view pool usage', () => {
    expect(canViewPoolUsage({value: {admin: false, roles: [{name: 'ROLE_CLUSTER_READER'}]}}))
      .toBe(true);
  });

  // `ADMIN_OR_CLUSTER_READER`, the backend's own gate behind `POST /report/pools`, is
  // ADMIN, RUN_ADMIN or ROLE_CLUSTER_READER - `hasBlanketManageRights` already treats
  // RUN_ADMIN as admin's equal for edit/delete, and this must not single it out to lose
  // the chart button that the other two capabilities on the same card keep for it.
  test('a RUN_ADMIN may view pool usage', () => {
    expect(canViewPoolUsage({value: {admin: false, roles: [{name: 'ROLE_RUN_ADMIN'}]}}))
      .toBe(true);
  });

  test('a NODE_POOL_MANAGER may not view pool usage', () => {
    expect(canViewPoolUsage({value: nodePoolManager()})).toBe(false);
  });

  test('a NODE_POOL_MANAGER who is also a cluster reader may view pool usage', () => {
    expect(canViewPoolUsage({
      value: {
        admin: false,
        userName: 'MANAGER',
        roles: [{name: 'ROLE_NODE_POOL_MANAGER'}, {name: 'ROLE_CLUSTER_READER'}]
      }
    })).toBe(true);
  });

  test('an unloaded user may not view pool usage', () => {
    expect(canViewPoolUsage(undefined)).toBe(false);
  });
});

describe('canDeletePool', () => {
  test('an admin may delete any pool', () => {
    expect(canDeletePool({mask: 0}, {value: {admin: true}})).toBe(true);
  });

  // A maskless pool arrives with the all-permissions default, OWNER bit included.
  test('no mask bit earns a delete, OWNER included', () => {
    expect(canDeletePool({mask: OWNER}, {value: plainUser()})).toBe(false);
    expect(canDeletePool({mask: 15}, {value: plainUser()})).toBe(false);
  });

  test('the owner may delete a pool it owns', () => {
    expect(canDeletePool({owner: 'MANAGER', mask: 0}, {value: nodePoolManager()})).toBe(true);
  });

  test('a NODE_POOL_MANAGER may not delete a pool owned by somebody else', () => {
    expect(canDeletePool({owner: 'SOMEONE_ELSE', mask: 0}, {value: nodePoolManager()}))
      .toBe(false);
  });
});
