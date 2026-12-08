/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import React from 'react';
import {observable} from 'mobx';
import {
  renderWithStores,
  screen,
  within,
  click,
  change,
  waitFor,
  flushPromises,
  fn,
  spyOn,
  stubApi
} from '@test';
import HotCluster from './index';
import pools from '../../../models/cluster/HotNodePools';
import clusterNodes from '../../../models/cluster/ClusterNodes';
import reservations from '../../../models/cluster/CapacityReservations';

const loaded = (value) => observable({loaded: true, pending: false, value});

const regionsList = [
  {id: 1, name: 'eu-central-1', provider: 'aws'}
];

function awsRegionsStore (regionsValue = regionsList) {
  return observable({
    loaded: true,
    pending: false,
    value: regionsValue,
    getRegion: (id) => regionsValue.find(r => r.id === id),
    getRegionByUID: (id) => regionsValue.find(r => r.regionId === id)
  });
}

function stores (authenticatedUserInfo) {
  return {
    authenticatedUserInfo,
    awsRegions: awsRegionsStore(),
    // The getter's value as a non-admin sees it: the preference is not visible to them.
    preferences: observable({capacityBlockOfferingCandidatesMaxCount: 5}),
    cloudRegionsInfo: loaded(regionsList),
    allInstanceTypes: loaded([]),
    dockerRegistries: observable({
      loaded: true,
      pending: false,
      value: {registries: []},
      fetchIfNeededOrWait: () => Promise.resolve()
    }),
    roles: loaded([]),
    users: loaded([{userName: 'USER1'}]),
    usersInfo: loaded([]),
    pipelines: loaded([]),
    allConfigurations: loaded([])
  };
}

const myPool = {
  id: 1,
  name: 'my-pool',
  instanceDisk: 50,
  instanceType: 'm5.xlarge',
  dockerImages: [],
  count: 2,
  priceType: 'SPOT',
  regionId: 1,
  autoscaled: false,
  kubeLabels: {}
};

const instanceAllowedPayload = {
  'cluster.allowed.instance.types': [
    {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose'}
  ],
  'cluster.allowed.price.types': ['SPOT', 'ON_DEMAND']
};

const admin = {loaded: true, pending: false, value: {admin: true}};
const nonAdmin = {loaded: true, pending: false, value: {admin: false, roles: []}};
// `NODE_POOL_CREATE` needs ADMIN, RUN_ADMIN or NODE_POOL_MANAGER (see `permissions.js`), so
// a plain non-admin user may not create a pool.
const nodePoolManager = {
  loaded: true,
  pending: false,
  // `userName` matches the `users` fixture, so the seeded Run owner criterion has an
  // option to render.
  value: {admin: false, userName: 'USER1', roles: [{name: 'ROLE_NODE_POOL_MANAGER'}]}
};
// Ownership is what the client can trust, so a plain user owning the pool is its own case.
const plainOwner = {
  loaded: true,
  pending: false,
  value: {admin: false, userName: 'USER1', roles: []}
};
const unloaded = {loaded: false, pending: false, value: undefined};

// These are module singletons `HotCluster` injects by name, so one test's resolved value
// would otherwise leak into the next.
beforeEach(() => {
  pools.invalidateCache();
  clusterNodes.invalidateCache();
  reservations.invalidateCache();
});

function row (labelText) {
  return screen.getByText(labelText).closest('div');
}

// antd's Select has no native `disabled` attribute; the state is a class on `.ant-select`.
function selectIsDisabled (labelText) {
  const combobox = within(row(labelText)).getByRole('combobox');
  return combobox.closest('.ant-select').classList.contains('ant-select-disabled');
}

async function renderCluster (authenticatedUserInfo, props = {}, poolsList = myPool) {
  const api = stubApi();
  api.reply(/^\/cluster\/pool\?/, [poolsList]);
  api.reply(/^\/cluster\/node\/loadAll\?/, []);
  api.reply(/^\/cluster\/capacity-reservation/, []);
  api.handle(/\/cluster\/instance\/allowed/, () => ({
    status: 'OK',
    payload: instanceAllowedPayload
  }));
  const result = renderWithStores(
    <HotCluster router={{push: fn()}} {...props} />,
    stores(authenticatedUserInfo)
  );
  await waitFor(() => expect(screen.getByText('my-pool')).toBeInTheDocument());
  await flushPromises();
  return {...result, api};
}

function editButton () {
  return screen.getByRole('button', {name: 'Edit pool'});
}

// `reservations` is a module singleton that an earlier test may have left loaded, and
// `invalidateCache()` does not clear that. A failed fetch does, so the render below starts
// from "not loaded", with its own request held until the test settles it.
async function renderWithHeldReservations () {
  const api = stubApi();
  let settleReservations;
  let reservationCalls = 0;
  api.reply(/^\/cluster\/pool\?/, [myPool]);
  api.reply(/^\/cluster\/node\/loadAll\?/, []);
  api.handle(/\/cluster\/instance\/allowed/, () => ({
    status: 'OK',
    payload: instanceAllowedPayload
  }));
  api.handle(/^\/cluster\/capacity-reservation/, () => {
    reservationCalls += 1;
    return reservationCalls === 1
      ? {status: 'ERROR', message: 'reset'}
      : new Promise((resolve) => {
        settleReservations = resolve;
      });
  });
  await reservations.fetch();
  expect(reservations.loaded).toBe(false);
  reservations.invalidateCache();
  renderWithStores(<HotCluster router={{push: fn()}} />, stores(admin));
  await waitFor(() => expect(screen.getByText('my-pool')).toBeInTheDocument());
  await waitFor(() => expect(settleReservations).toBeDefined());
  return (body) => settleReservations(body);
}

test('Edit is disabled until the reservations list is fetched', async () => {
  const settle = await renderWithHeldReservations();

  expect(editButton()).toBeDisabled();

  settle({status: 'OK', payload: []});

  await waitFor(() => expect(editButton()).not.toBeDisabled());
});

test('a failed reservations fetch counts as an empty list and enables Edit', async () => {
  const settle = await renderWithHeldReservations();
  expect(editButton()).toBeDisabled();

  settle({status: 'ERROR', message: 'Reservations unavailable'});

  await waitFor(() => expect(editButton()).not.toBeDisabled());
  await click(editButton());
  await waitFor(() => expect(screen.getByText('Pool type:')).toBeInTheDocument());
  await flushPromises();
});

test('admin: Create is present, the pool card shows edit and remove buttons', async () => {
  await renderCluster(admin);

  expect(screen.getByText('Create')).toBeInTheDocument();
  expect(screen.getByText('my-pool').closest('.cp-hot-node-pool').querySelectorAll('button').length)
    .toBeGreaterThanOrEqual(3);
});

test(
  'plain non-admin: no Create button, no edit/remove on the card, but the node list opens',
  async () => {
    const router = {push: fn()};
    await renderCluster(nonAdmin, {router});

    expect(screen.queryByText('Create')).not.toBeInTheDocument();
    const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
    // Only the view (eye) button: this user owns nothing on `myPool`, and the usage
    // (area-chart) button needs ADMIN_OR_CLUSTER_READER besides.
    expect(card.querySelectorAll('.anticon-eye-o').length).toBe(1);
    expect(card.querySelectorAll('button').length).toBe(1);

    await click(card);

    expect(router.push).toHaveBeenCalledWith('/cluster?pool_id=1');
  });

test('a viewer gets the view button, and the form opens disabled', async () => {
  await renderCluster(nonAdmin, {}, myPool);

  const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
  expect(card.querySelectorAll('.anticon-eye-o').length).toBe(1);
  expect(card.querySelectorAll('.anticon-edit').length).toBe(0);
  expect(card.querySelectorAll('.anticon-delete').length).toBe(0);

  await click(card.querySelector('.anticon-eye-o').closest('button'));

  await waitFor(() => expect(screen.getByText('Pool name:')).toBeInTheDocument());
  expect(within(row('Pool name:')).getByRole('textbox')).toBeDisabled();
  expect(screen.queryByText('SAVE')).not.toBeInTheDocument();
  expect(screen.getByText('CLOSE')).toBeInTheDocument();

  await click(screen.getByText('CLOSE'));
});

// `NODE_POOL_ID_WRITE` accepts a per-pool WRITE grant, while `NODE_POOL_ID_OWNER` behind the
// delete does not.
test('a WRITE grant earns the edit button, and an editable form, but no delete', async () => {
  await renderCluster(nonAdmin, {}, {...myPool, owner: 'SOMEONE_ELSE', mask: 2});

  const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
  expect(card.querySelectorAll('.anticon-edit').length).toBe(1);
  expect(card.querySelectorAll('.anticon-eye-o').length).toBe(0);
  expect(card.querySelectorAll('.anticon-delete').length).toBe(0);

  await click(card.querySelector('.anticon-edit').closest('button'));

  await waitFor(() => expect(screen.getByText('Pool name:')).toBeInTheDocument());
  expect(within(row('Pool name:')).getByRole('textbox')).not.toBeDisabled();
  expect(screen.getByText('SAVE')).toBeInTheDocument();

  await click(screen.getByText('CANCEL'));
});

test('a READ grant alone earns the view button only', async () => {
  await renderCluster(nonAdmin, {}, {...myPool, owner: 'SOMEONE_ELSE', mask: 1});

  const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
  expect(card.querySelectorAll('.anticon-eye-o').length).toBe(1);
  expect(card.querySelectorAll('.anticon-edit').length).toBe(0);
  expect(card.querySelectorAll('.anticon-delete').length).toBe(0);
});

test('the pool owner gets the edit and delete buttons, with no mask at all', async () => {
  await renderCluster(plainOwner, {}, {...myPool, owner: 'USER1'});

  const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
  expect(card.querySelectorAll('.anticon-edit').length).toBe(1);
  expect(card.querySelectorAll('.anticon-eye-o').length).toBe(0);
  expect(card.querySelectorAll('.anticon-delete').length).toBe(1);
});

test('unloaded: no Create button', async () => {
  await renderCluster(unloaded);

  expect(screen.queryByText('Create')).not.toBeInTheDocument();
});

test('NODE_POOL_MANAGER: Create is present, view only on a pool it does not own',
  async () => {
    const router = {push: fn()};
    await renderCluster(nodePoolManager, {router});

    expect(screen.getByText('Create')).toBeInTheDocument();
    const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
    // `myPool` carries no owner, so this manager holds nothing on it: the role itself
    // grants no write. The usage button needs ADMIN_OR_CLUSTER_READER besides.
    expect(card.querySelectorAll('.anticon-eye-o').length).toBe(1);
    expect(card.querySelectorAll('button').length).toBe(1);

    await click(card);

    expect(router.push).toHaveBeenCalledWith('/cluster?pool_id=1');
  });

test('NODE_POOL_MANAGER: a pool it owns is editable from the card', async () => {
  const router = {push: fn()};
  await renderCluster(nodePoolManager, {router}, {...myPool, owner: 'USER1'});

  const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
  expect(card.querySelectorAll('.anticon-edit').length).toBe(1);
  // `NODE_POOL_ID_OWNER` reads the same ownership, so remove is offered; usage has no
  // owner exception.
  expect(card.querySelectorAll('.anticon-area-chart').length).toBe(0);
  expect(card.querySelectorAll('.anticon-delete').length).toBe(1);

  await click(card);

  expect(router.push).toHaveBeenCalledWith('/cluster?pool_id=1');
});

test('NODE_POOL_MANAGER: the edit button on an owned pool opens the pool form', async () => {
  await renderCluster(nodePoolManager, {}, {...myPool, owner: 'USER1'});

  const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
  await click(card.querySelector('.anticon-edit').closest('button'));

  await waitFor(() => expect(screen.getByText('Pool type:')).toBeInTheDocument());
});

test(
  'NODE_POOL_MANAGER: editing an owned Default pool shows Mode: as Default, not the raw ' +
  'DEFAULT value - allowedModes offers only the two reservation modes to this user, ' +
  'neither of which is the loaded pool\'s own mode',
  async () => {
    await renderCluster(nodePoolManager, {}, {...myPool, owner: 'USER1'});

    const card = screen.getByText('my-pool').closest('.cp-hot-node-pool');
    await click(card.querySelector('.anticon-edit').closest('button'));

    await waitFor(() => expect(screen.getByText('Mode:')).toBeInTheDocument());
    expect(within(row('Mode:')).getByText('Default')).toBeInTheDocument();
    expect(selectIsDisabled('Mode:')).toBe(true);
  }
);

test(
  'NODE_POOL_MANAGER: Create opens the modal in future-dated mode by default, with a ' +
  'Mode row now offering a choice (Future dated and ML Block, never Default), an enabled ' +
  'Pool type, the seeded Run owner criterion with Filters enabled, and the ' +
  'search-window controls',
  async () => {
    await renderCluster(nodePoolManager);

    await click(screen.getByText('Create'));

    await waitFor(() => expect(screen.getByText('Pool type:')).toBeInTheDocument());
    // Two modes to choose from, so the form's own `modes.length > 1` guard renders the row.
    expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();
    await click(within(row('Mode:')).getByRole('combobox'));
    expect(screen.queryByText('Default')).not.toBeInTheDocument();
    expect(screen.getByText('ML Block')).toBeInTheDocument();
    // A manager's Create does not lock Pool type; it is chosen like anyone else's.
    expect(selectIsDisabled('Pool type:')).toBe(false);
    expect(screen.getByText('Run owner')).toBeInTheDocument();
    expect(screen.getByText('user1')).toBeInTheDocument();
    expect(selectIsDisabled('Condition:')).toBe(false);
    expect(screen.getByRole('button', {name: 'Add filter'})).not.toBeDisabled();
    expect(screen.getByText('Search from:')).toBeInTheDocument();
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();

    // antd's Dialog removes its portal from a CSS transition's `afterClose`, which jsdom
    // never fires, so an open modal leaks its DOM into the next test.
    await click(screen.getByText('CANCEL'));
  });

test(
  'NODE_POOL_MANAGER: switching Create to ML Block mode keeps the Run owner criterion ' +
  'seeded and Filters enabled, same as future-dated mode',
  async () => {
    await renderCluster(nodePoolManager);

    await click(screen.getByText('Create'));
    await waitFor(() => expect(screen.getByText('Pool type:')).toBeInTheDocument());

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('ML Block'));

    expect(within(row('Mode:')).getByText('ML Block')).toBeInTheDocument();
    expect(screen.getByText('Run owner')).toBeInTheDocument();
    expect(screen.getByText('user1')).toBeInTheDocument();
    expect(selectIsDisabled('Condition:')).toBe(false);
    expect(screen.getByRole('button', {name: 'Add filter'})).not.toBeDisabled();

    await click(screen.getByText('CANCEL'));
  });

test('admin: Create opens the modal in Default mode, with the Mode row shown', async () => {
  await renderCluster(admin);

  await click(screen.getByText('Create'));

  await waitFor(() => expect(within(
    screen.getByText('Mode:').closest('div')
  ).getByText('Default')).toBeInTheDocument());
  // Pool type applies to every pool, so it is offered in Default mode too.
  expect(screen.getByText('Pool type:')).toBeInTheDocument();

  await click(screen.getByText('CANCEL'));
});

test('admin: Create offers Default, Future dated and ML Block, the full allowedModes set',
  async () => {
    await renderCluster(admin);

    await click(screen.getByText('Create'));
    await waitFor(() => expect(screen.getByText('Pool type:')).toBeInTheDocument());

    await click(within(row('Mode:')).getByRole('combobox'));
    // Default is the selected value, so it renders twice: the closed-box label and the option.
    expect(screen.getAllByText('Default').length).toBeGreaterThan(0);
    expect(screen.getByText('Future dated')).toBeInTheDocument();
    expect(screen.getByText('ML Block')).toBeInTheDocument();

    await click(screen.getByText('CANCEL'));
  });

test('a Default-mode pool shows no reservation badge', async () => {
  await renderCluster(admin);

  expect(screen.queryByText('Pending approval')).not.toBeInTheDocument();
  expect(screen.queryByText('Approved')).not.toBeInTheDocument();
});

async function renderClusterWithPool (pool, reservationsList = [], authenticatedUserInfo = admin) {
  const api = stubApi();
  api.reply(/^\/cluster\/pool\?/, [pool]);
  api.reply(/^\/cluster\/node\/loadAll\?/, []);
  api.reply(/^\/cluster\/capacity-reservation/, reservationsList);
  api.handle(/\/cluster\/instance\/allowed/, () => ({
    status: 'OK',
    payload: instanceAllowedPayload
  }));
  // No DELETE route here: `stubApi` matches the first-registered handler, so one baked in
  // would always beat whatever the delete-flow tests add later.
  renderWithStores(
    <HotCluster router={{push: fn()}} />,
    stores(authenticatedUserInfo)
  );
  await waitFor(() => expect(screen.getByText(pool.name)).toBeInTheDocument());
  await flushPromises();
  return {api};
}

test('a future-dated reservation pool with no granted window yet shows Pending approval',
  async () => {
    await renderClusterWithPool({
      ...myPool,
      id: 2,
      name: 'gpu-pool-pending',
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    });

    expect(screen.getByText('Pending approval')).toBeInTheDocument();
    expect(screen.queryByText('Approved')).not.toBeInTheDocument();
  });

test('a future-dated reservation pool with a granted window shows Approved', async () => {
  await renderClusterWithPool({
    ...myPool,
    id: 3,
    name: 'gpu-pool-approved',
    isCapacityReservation: true,
    startDate: '2026-03-01 10:00:00.000',
    endDate: '2026-04-01 10:00:00.000'
  });

  expect(screen.getByText('Approved')).toBeInTheDocument();
  expect(screen.queryByText('Pending approval')).not.toBeInTheDocument();
});

test(
  'a future-dated pool with no nodes shows no (disabled) marker, unlike a Default pool',
  async () => {
    await renderClusterWithPool({
      ...myPool,
      id: 4,
      name: 'reservation-pool-no-nodes',
      count: 0,
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    });

    // A future-dated pool legitimately has no nodes until its reservation activates, and
    // the badge already carries the real state.
    expect(screen.getByText('Pending approval')).toBeInTheDocument();
    expect(screen.queryByText('(disabled)')).not.toBeInTheDocument();
    expect(
      screen.getByText('reservation-pool-no-nodes').closest('.cp-hot-node-pool')
    ).not.toHaveClass('cp-disabled');
  }
);

test('a Default-mode pool with no nodes still shows (disabled)', async () => {
  await renderClusterWithPool({
    ...myPool,
    id: 5,
    name: 'default-pool-no-nodes',
    count: 0
  });

  expect(screen.getByText('(disabled)')).toBeInTheDocument();
  expect(
    screen.getByText('default-pool-no-nodes').closest('.cp-hot-node-pool')
  ).toHaveClass('cp-disabled');
});

test(
  'a future-dated pool with a reservation record shows instanceCount as effective total',
  async () => {
    const pool = {
      ...myPool,
      id: 6,
      name: 'reservation-pool-count',
      count: 0,
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    };
    await renderClusterWithPool(pool, [
      {nodePoolId: 6, candidate: {instanceCount: 4}, status: 'PENDING'}
    ]);

    const card = screen.getByText('reservation-pool-count').closest('.cp-hot-node-pool');
    expect(within(card).getByText('4')).toBeInTheDocument();
    expect(screen.queryByText('(disabled)')).not.toBeInTheDocument();
  }
);

test(
  'a FINISHED reservation shows its badge but not its instanceCount as the card total',
  async () => {
    const pool = {
      ...myPool,
      id: 12,
      name: 'reservation-pool-finished',
      count: 0,
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    };
    await renderClusterWithPool(pool, [
      {nodePoolId: 12, candidate: {instanceCount: 4}, status: 'FINISHED'}
    ]);

    const card = screen.getByText('reservation-pool-finished').closest('.cp-hot-node-pool');
    expect(screen.getByText('Finished')).toBeInTheDocument();
    // A finished reservation never again holds capacity, so its `instanceCount` must not
    // be shown as the card's total.
    expect(within(card).queryByText('4')).not.toBeInTheDocument();
  }
);

// The badge shows the record's own status, across the backend's ten-state
// `CapacityReservationStatus` lifecycle.
function statusPool (id, name) {
  return {
    ...myPool,
    id,
    name,
    count: 0,
    isCapacityReservation: true,
    startDate: undefined,
    endDate: undefined
  };
}

test('badge status comes from reservation.status: SCHEDULED shows Scheduled', async () => {
  const pool = statusPool(7, 'status-scheduled');
  await renderClusterWithPool(pool, [
    {nodePoolId: 7, candidate: {instanceCount: 2}, status: 'SCHEDULED'}
  ]);

  expect(screen.getByText('Scheduled')).toBeInTheDocument();
  expect(screen.queryByText('Approved')).not.toBeInTheDocument();
  expect(screen.queryByText('Pending approval')).not.toBeInTheDocument();
});

test('badge status comes from reservation.status: ACTIVE shows Active', async () => {
  const pool = statusPool(8, 'status-active');
  await renderClusterWithPool(pool, [
    {nodePoolId: 8, candidate: {instanceCount: 2}, status: 'ACTIVE'}
  ]);

  expect(screen.getByText('Active')).toBeInTheDocument();
});

test('badge status comes from reservation.status: FAILED shows Failed', async () => {
  const pool = statusPool(9, 'status-failed');
  await renderClusterWithPool(pool, [
    {nodePoolId: 9, candidate: {instanceCount: 2}, status: 'FAILED'}
  ]);

  expect(screen.getByText('Failed')).toBeInTheDocument();
});

test(
  'badge status comes from reservation.status: REQUIRED_APPROVE shows Requires approval',
  async () => {
    const pool = statusPool(10, 'status-required-approve');
    await renderClusterWithPool(pool, [
      {nodePoolId: 10, candidate: {instanceCount: 2}, status: 'REQUIRED_APPROVE'}
    ]);

    expect(screen.getByText('Requires approval')).toBeInTheDocument();
  }
);

test(
  'an unknown reservation status renders a humanised label instead of crashing the card',
  async () => {
    const pool = statusPool(11, 'status-unknown');
    await renderClusterWithPool(pool, [
      {nodePoolId: 11, candidate: {instanceCount: 2}, status: 'SOME_NEW_STATUS'}
    ]);

    expect(screen.getByText('Some new status')).toBeInTheDocument();
  }
);

function deleteCallOf (api) {
  return api.calls.find(c => c.method === 'DELETE');
}

test('admin: deleting a Default pool needs no force', async () => {
  const pool = {...myPool, id: 20, name: 'to-delete-default'};
  const {api} = await renderClusterWithPool(pool);
  api.reply(/^\/cluster\/pool\/\d+\?force=/, pool);

  const card = screen.getByText('to-delete-default').closest('.cp-hot-node-pool');
  await click(card.querySelector('.anticon-delete').closest('button'));

  expect(screen.getByText('Are you sure you want to delete "to-delete-default" pool?'))
    .toBeInTheDocument();
  expect(screen.queryByText('Force deletion')).toBeNull();

  await click(screen.getByText('DELETE').closest('button'));
  await flushPromises();

  expect(deleteCallOf(api).url).toContain(`/cluster/pool/${pool.id}?force=false`);
  await waitFor(() => expect(
    screen.queryByText('Are you sure you want to delete "to-delete-default" pool?')
  ).not.toBeInTheDocument());
});

test(
  'admin: deleting a pool whose reservation is still open needs "Force deletion" checked',
  async () => {
    const pool = {
      ...myPool,
      id: 21,
      name: 'to-delete-active',
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    };
    const {api} = await renderClusterWithPool(pool, [
      {nodePoolId: 21, candidate: {instanceCount: 2}, status: 'ACTIVE'}
    ]);
    api.reply(/^\/cluster\/pool\/\d+\?force=/, pool);

    const card = screen.getByText('to-delete-active').closest('.cp-hot-node-pool');
    await click(card.querySelector('.anticon-delete').closest('button'));

    expect(screen.getByText(/active and has not been given up yet/)).toBeInTheDocument();
    const okButton = screen.getByText('DELETE').closest('button');
    expect(okButton).toBeDisabled();

    await click(screen.getByText('Force deletion'));
    expect(okButton).not.toBeDisabled();

    await click(okButton);
    await flushPromises();

    expect(deleteCallOf(api).url).toContain(`/cluster/pool/${pool.id}?force=true`);
  }
);

test(
  'admin: deleting a pool whose reservation is REQUIRED_APPROVE needs no force',
  async () => {
    const pool = {
      ...myPool,
      id: 22,
      name: 'to-delete-required-approve',
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    };
    const {api} = await renderClusterWithPool(pool, [
      {nodePoolId: 22, candidate: {instanceCount: 2}, status: 'REQUIRED_APPROVE'}
    ]);
    api.reply(/^\/cluster\/pool\/\d+\?force=/, pool);

    const card = screen.getByText('to-delete-required-approve').closest('.cp-hot-node-pool');
    await click(card.querySelector('.anticon-delete').closest('button'));

    expect(screen.queryByText('Force deletion')).toBeNull();
    const okButton = screen.getByText('DELETE').closest('button');
    expect(okButton).not.toBeDisabled();

    await click(okButton);
    await flushPromises();

    expect(deleteCallOf(api).url).toContain(`/cluster/pool/${pool.id}?force=false`);
  }
);

test(
  'NODE_POOL_MANAGER: the disclaimer applies to a pool it owns too, not just to admins',
  async () => {
    const pool = {
      ...myPool,
      id: 23,
      name: 'manager-owned-active',
      owner: 'USER1',
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    };
    await renderClusterWithPool(
      pool,
      [{nodePoolId: 23, candidate: {instanceCount: 2}, status: 'ACTIVE'}],
      nodePoolManager
    );

    const card = screen.getByText('manager-owned-active').closest('.cp-hot-node-pool');
    expect(card.querySelectorAll('.anticon-delete').length).toBe(1);
    await click(card.querySelector('.anticon-delete').closest('button'));

    expect(screen.getByText(/active and has not been given up yet/)).toBeInTheDocument();
    expect(screen.getByText('DELETE').closest('button')).toBeDisabled();

    // Left open, antd's Dialog leaks its portal node into whatever test runs next.
    await click(screen.getByText('CANCEL').closest('button'));
  }
);

test(
  'admin: a failed delete leaves the modal open, re-enables its controls, and reports the error',
  async () => {
    const pool = {...myPool, id: 24, name: 'to-delete-failing'};
    const {api} = await renderClusterWithPool(pool);
    api.fail(/^\/cluster\/pool\/\d+\?force=/, 'Pool is in use');

    const card = screen.getByText('to-delete-failing').closest('.cp-hot-node-pool');
    await click(card.querySelector('.anticon-delete').closest('button'));

    const okButton = screen.getByText('DELETE').closest('button');
    await click(okButton);
    await flushPromises();

    // `closeRemovePoolModal()` is reached only on success, and `operationWrapper`'s
    // `finally` re-enables the button.
    expect(screen.getByText('Are you sure you want to delete "to-delete-failing" pool?'))
      .toBeInTheDocument();
    expect(okButton).not.toBeDisabled();

    await click(screen.getByText('CANCEL').closest('button'));
  }
);

test(
  'admin: a failed schedule delete still reloads the pools and closes the modal',
  async () => {
    const pool = {...myPool, id: 25, name: 'to-delete-scheduled', schedule: {id: 7}};
    const {api} = await renderClusterWithPool(pool);
    api.reply(/^\/cluster\/pool\/\d+\?force=/, pool);
    api.fail('/cluster/nodeSchedule/7', 'Schedule is locked');
    const loads = (pattern) => api.calls.filter(c => pattern.test(c.path)).length;
    const poolLoadsBefore = loads(/^\/cluster\/pool\?/);
    const nodeLoadsBefore = loads(/^\/cluster\/node\/loadAll\?/);

    const card = screen.getByText('to-delete-scheduled').closest('.cp-hot-node-pool');
    await click(card.querySelector('.anticon-delete').closest('button'));
    await click(screen.getByText('DELETE').closest('button'));
    await flushPromises();

    // The pool itself is gone, so a second DELETE would only fail with "not found".
    await waitFor(() => expect(
      screen.queryByText('Are you sure you want to delete "to-delete-scheduled" pool?')
    ).not.toBeInTheDocument());
    expect(loads(/^\/cluster\/pool\?/)).toBeGreaterThan(poolLoadsBefore);
    expect(loads(/^\/cluster\/node\/loadAll\?/)).toBeGreaterThan(nodeLoadsBefore);
    expect(await screen.findByText(/Pool removed, but its schedule was not: Schedule is locked/))
      .toBeInTheDocument();
  }
);

function capacityBlockLoads (api) {
  return api.calls.filter(c => c.method === 'POST' && c.path === '/cluster/pool/filter').length;
}

test('Refresh also reloads the capacity-block pools the node type selectors offer', async () => {
  const pool = {...myPool, id: 26, name: 'refresh-pool'};
  const {api} = await renderClusterWithPool(pool);
  api.reply('/cluster/pool/filter', []);
  const loadsBefore = capacityBlockLoads(api);

  await click(screen.getByText('Refresh'));
  await flushPromises();

  await waitFor(() => expect(capacityBlockLoads(api)).toBeGreaterThan(loadsBefore));
});

test('deleting a pool also reloads the capacity-block pools', async () => {
  const pool = {...myPool, id: 27, name: 'to-delete-refresh'};
  const {api} = await renderClusterWithPool(pool);
  api.reply(/^\/cluster\/pool\/\d+\?force=/, pool);
  api.reply('/cluster/pool/filter', []);
  const loadsBefore = capacityBlockLoads(api);

  const card = screen.getByText('to-delete-refresh').closest('.cp-hot-node-pool');
  await click(card.querySelector('.anticon-delete').closest('button'));
  await click(screen.getByText('DELETE').closest('button'));
  await flushPromises();

  await waitFor(() => expect(capacityBlockLoads(api)).toBeGreaterThan(loadsBefore));
});

// The error comes back to the modal, which keeps it on screen and stays open.
test('admin: a refused SAVE reports the error in the form and keeps the modal open',
  async () => {
    const pool = {...myPool, id: 28, name: 'refused-pool'};
    const {api} = await renderClusterWithPool(pool);
    api.fail('/cluster/pool', 'Pool name is taken');

    const card = screen.getByText('refused-pool').closest('.cp-hot-node-pool');
    await click(card.querySelector('.anticon-edit').closest('button'));
    await waitFor(() => expect(screen.getByText('Pool name:')).toBeInTheDocument());

    await click(screen.getByText('SAVE'));
    await flushPromises();

    // Two channels carry it: the form's own alert, and the toast - the alert sits in the
    // modal's scrollable body and can be out of view when the footer button is clicked.
    expect(await screen.findAllByText('Error updating pool: Pool name is taken'))
      .toHaveLength(2);
    expect(screen.getByText('Pool name:')).toBeInTheDocument();
    // `operationWrapper`'s `finally` still clears `pending`, so the form is usable again.
    expect(screen.getByText('SAVE').closest('button')).not.toBeDisabled();

    await click(screen.getByText('CANCEL'));
  });

test('admin: an accepted SAVE closes the modal', async () => {
  const pool = {...myPool, id: 29, name: 'accepted-pool'};
  const {api} = await renderClusterWithPool(pool);
  api.reply('/cluster/pool', pool);
  api.reply('/cluster/pool/filter', []);

  const card = screen.getByText('accepted-pool').closest('.cp-hot-node-pool');
  await click(card.querySelector('.anticon-edit').closest('button'));
  await waitFor(() => expect(screen.getByText('Pool name:')).toBeInTheDocument());

  await click(screen.getByText('SAVE'));
  await flushPromises();

  await waitFor(() => expect(screen.queryByText('SAVE')).not.toBeInTheDocument());
});

// Fills one weekly schedule entry. rc-time-picker ignores a change to the closed input,
// so each time goes through the panel the input opens.
async function fillScheduleEntry () {
  await click(screen.getByRole('button', {name: 'Add schedule'}));
  const days = within(row('Starts on:')).getAllByRole('combobox');
  await selectOption(days[0], 'Monday');
  await selectOption(days[1], 'Friday');
  for (let i = 0; i < 2; i += 1) {
    const input = document.querySelectorAll('.ant-time-picker-input')[i];
    await click(input);
    // Each picker keeps its own panel in the body once opened, so the one to type into
    // is the panel that is currently not hidden.
    const panels = [...document.querySelectorAll('.ant-time-picker-panel')]
      .filter(panel => !panel.classList.contains('ant-time-picker-panel-hidden'));
    await change(panels[panels.length - 1].querySelector('input'), '09:00');
    await click(input);
  }
}

// A Select that has been opened keeps its dropdown in the body, hidden, so an option
// has to be picked from the dropdown that is open - and by its own node rather than by
// text, since the pool card behind the modal carries the same instance type.
function openDropdownOption (optionText) {
  const items = document.querySelectorAll(
    '.ant-select-dropdown:not(.ant-select-dropdown-hidden) [role="menuitem"]'
  );
  return [...items].find(item => item.textContent.trim() === optionText);
}

async function selectOption (combobox, optionText) {
  await click(combobox);
  await click(openDropdownOption(optionText));
}

async function fillNewPoolForm (api, name) {
  await change(within(row('Pool name:')).getByRole('textbox'), name);
  const allowedCalls = () => api.calls
    .filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
  const before = allowedCalls();
  await selectOption(within(row('Region:')).getByRole('combobox'), 'eu-central-1');
  await waitFor(() => expect(allowedCalls()).toBeGreaterThan(before));
  await flushPromises();
  await selectOption(within(row('Instance Type:')).getByRole('combobox'), 'm5.xlarge');
  await change(within(row('Disk:')).getByRole('textbox'), '50');
  await change(within(row('Nodes count:')).getByRole('textbox'), '1');
  await fillScheduleEntry();
}

// The schedule is created before the pool, so a refused create leaves one behind. With
// the modal now staying open, a retry has to reuse it rather than add another.
test('admin: retrying a refused create updates the schedule it already created',
  async () => {
    const {api} = await renderCluster(admin);
    const scheduleBodies = [];
    api.handle('/cluster/nodeSchedule', (call) => {
      scheduleBodies.push(JSON.parse(call.body));
      return {status: 'OK', payload: {id: 77}};
    });
    api.fail('/cluster/pool', 'Pool name is taken');

    await click(screen.getByText('Create'));
    await waitFor(() => expect(screen.getByText('Pool name:')).toBeInTheDocument());
    await fillNewPoolForm(api, 'new-pool');

    await click(screen.getByText('CREATE'));
    await flushPromises();
    expect(scheduleBodies).toHaveLength(1);
    expect(scheduleBodies[0].id).toBeUndefined();
    expect((await screen.findAllByText('Error creating pool: Pool name is taken')).length)
      .toBeGreaterThan(0);

    await click(screen.getByText('CREATE'));
    await flushPromises();

    expect(scheduleBodies).toHaveLength(2);
    expect(scheduleBodies[1].id).toBe(77);

    api.reply('/cluster/nodeSchedule/77', {id: 77});
    await click(screen.getByText('CANCEL'));
    await flushPromises();
  });

async function refuseCreateWithSchedule (api) {
  api.reply('/cluster/nodeSchedule', {id: 77});
  api.fail('/cluster/pool', 'Pool name is taken');
  await click(screen.getByText('Create'));
  await waitFor(() => expect(screen.getByText('Pool name:')).toBeInTheDocument());
  await fillNewPoolForm(api, 'new-pool');
  await click(screen.getByText('CREATE'));
  await flushPromises();
  expect((await screen.findAllByText('Error creating pool: Pool name is taken')).length)
    .toBeGreaterThan(0);
}

const scheduleDeletes = (api) => api.calls
  .filter(c => c.path === '/cluster/nodeSchedule/77' && c.method === 'DELETE');

test('admin: CANCEL after a refused create removes the schedule that create left',
  async () => {
    const {api} = await renderCluster(admin);
    api.reply('/cluster/nodeSchedule/77', {id: 77});
    await refuseCreateWithSchedule(api);

    await click(screen.getByText('CANCEL'));
    await flushPromises();

    expect(scheduleDeletes(api)).toHaveLength(1);
    await waitFor(() => expect(screen.getByText('Pool name:')).not.toBeVisible());
  });

test('admin: a failed removal of that schedule only warns, and CANCEL still closes',
  async () => {
    const warn = spyOn(console, 'warn').mockImplementation(() => {});
    const {api} = await renderCluster(admin);
    api.fail('/cluster/nodeSchedule/77', 'Schedule is locked');
    await refuseCreateWithSchedule(api);

    await click(screen.getByText('CANCEL'));
    await flushPromises();

    expect(scheduleDeletes(api)).toHaveLength(1);
    await waitFor(() => expect(screen.getByText('Pool name:')).not.toBeVisible());
    expect(warn).toHaveBeenCalledWith(
      expect.stringContaining('Schedule #77'),
      'Schedule is locked'
    );
  });

test('admin: a create accepted on retry keeps the schedule it created', async () => {
  const {api} = await renderCluster(admin);
  api.reply('/cluster/nodeSchedule', {id: 77});
  let attempts = 0;
  api.handle('/cluster/pool', () => {
    attempts += 1;
    return attempts === 1
      ? {status: 'ERROR', message: 'Pool name is taken'}
      : {status: 'OK', payload: {id: 30, name: 'new-pool', scheduleId: 77}};
  });
  api.reply('/cluster/pool/filter', []);
  await click(screen.getByText('Create'));
  await waitFor(() => expect(screen.getByText('Pool name:')).toBeInTheDocument());
  await fillNewPoolForm(api, 'new-pool');

  await click(screen.getByText('CREATE'));
  await flushPromises();
  expect((await screen.findAllByText('Error creating pool: Pool name is taken')).length)
    .toBeGreaterThan(0);
  await click(screen.getByText('CREATE'));
  await flushPromises();

  expect(attempts).toBe(2);
  await waitFor(() => expect(screen.getByText('Pool name:')).not.toBeVisible());
  expect(scheduleDeletes(api)).toHaveLength(0);
});
