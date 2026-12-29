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
import moment from 'moment-timezone';
import {
  renderWithStores,
  screen,
  within,
  click,
  change,
  waitFor,
  flushPromises,
  fn,
  stubApi,
  act,
  spyOn,
  restoreMocks
} from '@test';
import EditHotNodePool from './index';
import {buildCapacityBlockOfferingRequest, formatCapacityBlockInstanceType} from './helpers';
import {COMMITMENT_DATE_ONLY_FORMAT, ML_BLOCK_OFFERINGS_FETCH_DELAY_MS} from './constants';
import CapacityBlockInstanceTypes from '../../../../models/cluster/CapacityBlockInstanceTypes';
import styles from '../edit-hot-node-pool.css';

// ML Block mode accepts a start day from tomorrow up to 8 weeks ahead.
const inDays = (days) => moment().add(days, 'days').format(COMMITMENT_DATE_ONLY_FORMAT);
const SEARCH_FROM = inDays(7);
const LATER_SEARCH_FROM = inDays(8);

// The catalogue cache is a module-level singleton, so one test's fetch would otherwise be
// served from another's cache.
beforeEach(() => {
  CapacityBlockInstanceTypes.clearCache();
});

const loaded = (value) => observable({loaded: true, pending: false, value});

const regionsList = [
  {id: 1, name: 'eu-central-1', provider: 'aws'},
  {id: 2, name: 'westeurope', provider: 'azure'}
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

const instanceAllowedPayload = {
  'cluster.allowed.instance.types': [
    {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose'}
  ],
  'cluster.allowed.price.types': ['SPOT', 'ON_DEMAND']
};

function stores () {
  return {
    // PermissionsForm, on the modal's Permissions tab, reads this store directly.
    authenticatedUserInfo: loaded({admin: true, userName: 'USER1'}),
    awsRegions: awsRegionsStore(),
    // The getter's value as a non-admin sees it: the preference is not visible to them.
    preferences: observable({capacityBlockOfferingCandidatesMaxCount: 5}),
    allInstanceTypes: loaded([]),
    dockerRegistries: observable({
      loaded: true,
      value: {registries: []},
      fetchIfNeededOrWait: () => Promise.resolve()
    }),
    roles: loaded([]),
    users: loaded([{userName: 'USER1'}]),
    // The criterion's Option renders a `<UserName/>`, which injects `usersInfo` separately
    // from the `users` list the options are built from.
    usersInfo: loaded([]),
    pipelines: loaded([]),
    allConfigurations: loaded([])
  };
}

function fullPool (overrides = {}) {
  return {
    instanceDisk: 50,
    instanceType: 'm5.xlarge',
    dockerImages: ['registry.com/group/image:1'],
    schedule: {
      scheduleEntries: [
        {from: 'MONDAY', fromTime: '09:00:00', to: 'FRIDAY', toTime: '18:00:00'}
      ]
    },
    count: 2,
    priceType: 'SPOT',
    amiConfiguration: {ami: 'ami-1'},
    name: 'my-pool',
    regionId: 1,
    filter: undefined,
    autoscaled: false,
    minSize: undefined,
    maxSize: undefined,
    scaleDownThreshold: undefined,
    scaleUpThreshold: undefined,
    scaleStep: undefined,
    kubeLabels: {
      env: {value: 'prod', monitored: true}
    },
    ...overrides
  };
}

// `isCapacityReservation` is the backend's own flag for a reservation pool. `startDate`/
// `endDate` are the realized window, null while unscheduled, and `schedule` is always empty.
function reservationPool (overrides = {}) {
  return fullPool({
    isCapacityReservation: true,
    poolType: 'STANDARD',
    priceType: 'ON_DEMAND',
    schedule: undefined,
    startDate: '2026-03-01 10:00:00.000',
    endDate: '2026-04-01 10:00:00.000',
    ...overrides
  });
}

// Waits for the mount's AllowedInstanceTypes request: a `.then()` resolving after `stubApi()`
// is torn down leaks a network-access rejection into the next test.
async function renderPool (props = {}, instanceTypesForCall = () => instanceAllowedPayload) {
  const api = stubApi();
  // `stubApi` matches only the first-registered handler for a pattern, so a second `reply()`
  // here would be shadowed.
  api.handle(/\/cluster\/instance\/allowed/, (call) => ({
    status: 'OK',
    payload: instanceTypesForCall(call)
  }));
  const result = renderWithStores(
    <EditHotNodePool
      visible
      disabled={false}
      currentUserName="USER1"
      canEditConfiguration
      {...props}
    />,
    stores()
  );
  // Mounting always fires this request; awaiting it stops its `.then()` from rejecting after
  // `stubApi` tears down.
  await waitFor(() => expect(api.calls.length).toBeGreaterThan(0));
  await flushPromises();
  return {...result, api};
}

function row (labelText) {
  return screen.getByText(labelText).closest('div');
}

// The candidate row is a sibling of the "Instance types:" label, not its descendant, so it
// is reached through the "Add instance type" button's own row.
function mlBlockCandidateRow () {
  return screen.getByRole('button', {name: 'Add instance type'})
    .closest('div').previousElementSibling;
}

// antd's Select has no native `disabled` attribute; the state is a class on `.ant-select`.
function selectIsDisabled (labelText) {
  const combobox = within(row(labelText)).getByRole('combobox');
  return combobox.closest('.ant-select').classList.contains('ant-select-disabled');
}

// A TabPane never shown yet renders nothing - the click is what mounts its field.
async function openLaunchConfigurationTab () {
  await click(screen.getByText('Launch configuration'));
}

async function openAmiConfigurationTab () {
  await click(screen.getByText('AMI Configuration'));
}

// rc-tabs keeps a pane mounted once visited, marking only the active one `aria-hidden="false"`.
function tabIsActive (fieldLabelText) {
  const pane = screen.getByText(fieldLabelText).closest('[role="tabpanel"]');
  return pane.getAttribute('aria-hidden') === 'false';
}

test('shows "Create" chrome with no pool and "Edit" chrome with one', async () => {
  await renderPool();
  expect(screen.getByText('Create hot node pool')).toBeInTheDocument();
  expect(screen.getByText('CREATE')).toBeInTheDocument();
});

test('shows "Edit" chrome and SAVE when a pool is given', async () => {
  await renderPool({pool: fullPool()});
  expect(screen.getByText('Edit hot node pool')).toBeInTheDocument();
  expect(screen.getByText('SAVE')).toBeInTheDocument();
});

test('create mode: Mode is enabled and shows Default', async () => {
  await renderPool();
  const combobox = within(row('Mode:')).getByRole('combobox');
  expect(combobox.closest('.ant-select')).not.toHaveClass('ant-select-disabled');
  expect(screen.getByText('Default')).toBeInTheDocument();
});

test('edit mode: Mode is disabled and still shows Default', async () => {
  await renderPool({pool: fullPool()});
  const combobox = within(row('Mode:')).getByRole('combobox');
  expect(combobox.closest('.ant-select')).toHaveClass('ant-select-disabled');
  expect(screen.getByText('Default')).toBeInTheDocument();
});

test('create mode, selecting future-dated leaves the Mode select showing Future dated',
  async () => {
    await renderPool();

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Future dated'));

    expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();
  });

test(
  'entering future-dated mode seeds an editable Run owner filter; a Pool type switch ' +
 'leaves it untouched; leaving future-dated mode clears it',
  async () => {
    await renderPool();

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Future dated'));

    expect(within(row('Pool type:')).getByText('Standard')).toBeInTheDocument();
    expect(screen.getByText('Run owner')).toBeInTheDocument();
    // UserName falls back to the lower-cased login when it resolves no richer display name.
    expect(screen.getByText('user1')).toBeInTheDocument();
    expect(selectIsDisabled('Condition:')).toBe(false);
    expect(screen.getByRole('button', {name: 'Add filter'})).not.toBeDisabled();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));

    expect(screen.getByText('Run owner')).toBeInTheDocument();
    expect(screen.getByText('user1')).toBeInTheDocument();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Standard'));

    expect(screen.getByText('Run owner')).toBeInTheDocument();
    expect(screen.getByText('user1')).toBeInTheDocument();

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Default'));

    expect(screen.queryByText('Run owner')).not.toBeInTheDocument();
  }
);

// `resolveLaunchConfig` keeps one for SHAREABLE_NODE alone, so the field belongs to that
// type, and text left behind by a type switch would be sent and silently discarded.
test('on Create, a Pool type switch shows the Launch configuration and empties it again',
  async () => {
    await renderPool();

    expect(screen.queryByText('Launch configuration:')).not.toBeInTheDocument();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));
    await openLaunchConfigurationTab();

    const field = within(row('Launch configuration:')).getByRole('textbox');
    expect(field).not.toBeDisabled();
    await change(field, '{"cpu": 2}');
    expect(within(row('Launch configuration:')).getByRole('textbox'))
      .toHaveValue('{"cpu": 2}');

    // Pool type lives on Info; `getByRole` excludes an `aria-hidden` tab's own controls.
    await click(screen.getByText('Info'));
    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Standard'));

    expect(screen.queryByText('Launch configuration:')).not.toBeInTheDocument();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));
    await openLaunchConfigurationTab();

    expect(within(row('Launch configuration:')).getByRole('textbox')).toHaveValue('');
  }
);

// The form refuses a blank field whose configuration the API would answer by keeping, so
// the reset restores the loaded text rather than emptying it.
test('on Edit, a Pool type switch restores the Launch configuration the pool loaded with',
  async () => {
    await renderPool({
      pool: fullPool({poolType: 'SHAREABLE_NODE', launchConfig: {cpuRequestsEnabled: true}})
    });
    await openLaunchConfigurationTab();

    const field = within(row('Launch configuration:')).getByRole('textbox');
    expect(field).not.toBeDisabled();
    await change(field, '{"cpu": 9}');

    // Pool type lives on Info; `getByRole` excludes an `aria-hidden` tab's own controls.
    await click(screen.getByText('Info'));
    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Standard'));

    expect(screen.queryByText('Launch configuration:')).not.toBeInTheDocument();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));
    await openLaunchConfigurationTab();

    expect(within(row('Launch configuration:')).getByRole('textbox'))
      .toHaveValue('{\n  "cpuRequestsEnabled": true\n}');
    expect(screen.getByText('SAVE')).toBeInTheDocument();
  }
);

test('currentUserName omitted: entering future-dated mode seeds no filter, panel stays enabled',
  async () => {
    await renderPool({currentUserName: undefined});

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Future dated'));

    expect(screen.queryByText('Run owner')).not.toBeInTheDocument();
    expect(selectIsDisabled('Condition:')).toBe(false);
    expect(screen.queryByText('Some conditions are invalid')).not.toBeInTheDocument();
  });

test('Default mode: selecting Shareable node and clicking CREATE sends poolType SHAREABLE_NODE',
  async () => {
    const onSave = fn();
    const {api} = await renderPool({onSave});

    await change(within(row('Pool name:')).getByRole('textbox'), 'default-pool');

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));

    const callsBeforeRegion = api.calls
      .filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
    await click(within(row('Region:')).getByRole('combobox'));
    await click(screen.getByText('eu-central-1'));
    await waitFor(() => {
      const callsAfterRegion = api.calls
        .filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
      expect(callsAfterRegion).toBeGreaterThan(callsBeforeRegion);
    });
    await flushPromises();
    await waitFor(() => {
      const select = within(row('Instance Type:')).getByRole('combobox').closest('.ant-select');
      expect(select).not.toHaveClass('ant-select-disabled');
    });

    await click(within(row('Instance Type:')).getByRole('combobox'));
    await click(screen.getByText('m5.xlarge'));

    await change(within(row('Disk:')).getByRole('textbox'), '50');
    await change(within(row('Nodes count:')).getByRole('textbox'), '1');

    await click(screen.getByText('CREATE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload] = onSave.mock.calls[0];
    expect(payload.poolType).toBe('SHAREABLE_NODE');
  });

test(
  'switching to future-dated mode removes Autoscaled and its rows; switching back leaves it ' +
 'unchecked',
  async () => {
    await renderPool();

    await click(within(row('Autoscaled:')).getByRole('checkbox'));
    expect(within(row('Min Size:')).getByRole('textbox')).toBeInTheDocument();

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Future dated'));

    expect(screen.queryByText('Autoscaled:')).not.toBeInTheDocument();
    expect(screen.queryByText('Min Size:')).not.toBeInTheDocument();
    expect(screen.queryByText('Max Size:')).not.toBeInTheDocument();
    expect(screen.queryByText('Scale Up Threshold:')).not.toBeInTheDocument();
    expect(screen.queryByText('Scale Down Threshold:')).not.toBeInTheDocument();
    expect(screen.queryByText('Scale Step:')).not.toBeInTheDocument();
    expect(screen.getByText('Nodes count:')).toBeInTheDocument();

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Default'));

    expect(within(row('Autoscaled:')).getByRole('checkbox')).not.toBeChecked();
  }
);

test('switching to future-dated mode resets a Spot price type to On-demand', async () => {
  await renderPool();

  await click(within(row('Mode:')).getByRole('combobox'));
  await click(screen.getByText('Future dated'));
  await flushPromises();

  await waitFor(() => {
    expect(within(row('Price type:')).getByText('On-demand')).toBeInTheDocument();
  });
});

test('Default-mode regression: Price type stays Spot and stays enabled', async () => {
  await renderPool({pool: fullPool()});

  expect(within(row('Price type:')).getByText('Spot')).toBeInTheDocument();
});

describe('picking an instance type sets the future-dated count to its floor', () => {
  // c5.large's 2 vCPU puts the floor at ceil(32 / 2) = 16; c5.9xlarge clears 32 on one node.
  // westeurope sells neither, so moving to it clears the type the count was set for.
  const withVcpu = (call) => (/regionId=2/.test(call.path)
    ? {
      'cluster.allowed.instance.types': [
        {sku: 's3', name: 'm5.xlarge', instanceFamily: 'General purpose', vcpu: 4}
      ],
      'cluster.allowed.price.types': ['ON_DEMAND']
    }
    : {
      'cluster.allowed.instance.types': [
        {sku: 's1', name: 'c5.large', instanceFamily: 'Compute optimized', vcpu: 2},
        {sku: 's2', name: 'c5.9xlarge', instanceFamily: 'Compute optimized', vcpu: 36}
      ],
      'cluster.allowed.price.types': ['ON_DEMAND']
    });

  const nodesCount = () => within(row('Nodes count:')).getByRole('textbox');

  async function selectRegion (api, name) {
    const callsBefore = api.calls
      .filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
    await click(within(row('Region:')).getByRole('combobox'));
    await click(screen.getByText(name));
    await waitFor(() => {
      const callsAfter = api.calls
        .filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
      expect(callsAfter).toBeGreaterThan(callsBefore);
    });
    await flushPromises();
    await waitFor(() => {
      const select = within(row('Instance Type:')).getByRole('combobox').closest('.ant-select');
      expect(select).not.toHaveClass('ant-select-disabled');
    });
  }

  async function selectInstanceType (name) {
    await click(within(row('Instance Type:')).getByRole('combobox'));
    await click(screen.getByText(name));
  }

  it('sets it to the chosen type\'s floor', async () => {
    const {api} = await renderPool({allowedModes: ['FUTURE_DATED']}, withVcpu);
    await selectRegion(api, 'eu-central-1');

    await selectInstanceType('c5.large');

    expect(nodesCount()).toHaveValue('16');
  });

  it('sets 1 where one node of the type already clears the floor', async () => {
    const {api} = await renderPool({allowedModes: ['FUTURE_DATED']}, withVcpu);
    await selectRegion(api, 'eu-central-1');

    await selectInstanceType('c5.9xlarge');

    expect(nodesCount()).toHaveValue('1');
  });

  it('resets it on a later type change, rather than carrying the first floor over', async () => {
    const {api} = await renderPool({allowedModes: ['FUTURE_DATED']}, withVcpu);
    await selectRegion(api, 'eu-central-1');

    await selectInstanceType('c5.9xlarge');
    await selectInstanceType('c5.large');

    expect(nodesCount()).toHaveValue('16');
  });

  it('lowers it again where the new type needs fewer nodes', async () => {
    const {api} = await renderPool({allowedModes: ['FUTURE_DATED']}, withVcpu);
    await selectRegion(api, 'eu-central-1');

    await selectInstanceType('c5.large');
    await selectInstanceType('c5.9xlarge');

    // 16 nodes of a 36-vCPU type clears the floor, so nothing would have reported it.
    expect(nodesCount()).toHaveValue('1');
  });

  it('replaces a count the user typed, since it was worked out for the previous type',
    async () => {
      const {api} = await renderPool({allowedModes: ['FUTURE_DATED']}, withVcpu);
      await selectRegion(api, 'eu-central-1');
      await selectInstanceType('c5.9xlarge');

      await change(nodesCount(), '4');
      await selectInstanceType('c5.large');

      expect(nodesCount()).toHaveValue('16');
    });

  it('keeps a short count the user typed until the type changes, and reports it', async () => {
    const {api} = await renderPool({allowedModes: ['FUTURE_DATED']}, withVcpu);
    await selectRegion(api, 'eu-central-1');
    await selectInstanceType('c5.large');

    await change(nodesCount(), '4');

    expect(nodesCount()).toHaveValue('4');
    expect(screen.getByText(
      '4 nodes of c5.large (2 vCPU) reserve 8 vCPU; at least 32 are required. ' +
      'Minimum node count is 16.'
    )).toBeInTheDocument();
  });

  it('sets it again after a region change drops the type it was set for', async () => {
    const {api} = await renderPool({allowedModes: ['FUTURE_DATED']}, withVcpu);
    await selectRegion(api, 'eu-central-1');
    await selectInstanceType('c5.large');

    await selectRegion(api, 'westeurope');
    // m5.xlarge's 4 vCPU puts the floor at 8, where the dropped c5.large left 16.
    await selectInstanceType('m5.xlarge');

    expect(nodesCount()).toHaveValue('8');
  });

  it('leaves the count alone in Default mode, which has no floor', async () => {
    const {api} = await renderPool({allowedModes: ['DEFAULT']}, withVcpu);
    await selectRegion(api, 'eu-central-1');

    await selectInstanceType('c5.large');

    expect(nodesCount()).toHaveValue('');
  });
});

// A forced-mode create never fires `onPoolKindChange` for mode, so `updateInstanceTypes`'s
// auto-pick is the only thing setting `spot` - and it must skip SPOT.
test('a forced-future-dated create never auto-selects the Spot price type', async () => {
  await renderPool({allowedModes: ['FUTURE_DATED']});

  await waitFor(() => {
    expect(within(row('Price type:')).getByText('On-demand')).toBeInTheDocument();
  });
});

test(
  'allowedModes=["FUTURE_DATED"]: opens forced into future-dated mode, with the Mode row ' +
 'disabled, the Run owner criterion already seeded and the Filters panel enabled',
  async () => {
    await renderPool({allowedModes: ['FUTURE_DATED']});

    // Shown, so the user can see which kind of pool they are creating, with nothing to pick.
    expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();
    expect(selectIsDisabled('Mode:')).toBe(true);
    expect(within(row('Pool type:')).getByText('Standard')).toBeInTheDocument();
    // A single-mode caller does not lock Pool type; it is chosen like anyone else's.
    expect(selectIsDisabled('Pool type:')).toBe(false);
    expect(screen.queryByText('Autoscaled:')).not.toBeInTheDocument();
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
    expect(screen.getByText('Run owner')).toBeInTheDocument();
    expect(screen.getByText('user1')).toBeInTheDocument();
    expect(selectIsDisabled('Condition:')).toBe(false);
    expect(screen.getByRole('button', {name: 'Add filter'})).not.toBeDisabled();
  });

test('allowedModes omitted: still opens in Default mode (admin default unchanged)', async () => {
  await renderPool();

  expect(within(row('Mode:')).getByText('Default')).toBeInTheDocument();
  // Pool type applies to every pool, so it is offered in Default mode too.
  expect(within(row('Pool type:')).getByText('Standard')).toBeInTheDocument();
  expect(screen.getByText('Autoscaled:')).toBeInTheDocument();
});

test('SAVE payload never carries mode', async () => {
  const onSave = fn();
  await renderPool({pool: fullPool(), onSave});

  await click(screen.getByText('SAVE'));

  expect(Object.keys(onSave.mock.calls[0][0])).not.toContain('mode');
});

test('create mode, future-dated with a duration but no start: CREATE is blocked', async () => {
  const onSave = fn();
  await renderPool({onSave});

  await click(within(row('Mode:')).getByRole('combobox'));
  await click(screen.getByText('Future dated'));

  await change(within(row('Duration (days):')).getByRole('textbox'), '14');

  await click(screen.getByText('CREATE'));

  expect(onSave).not.toHaveBeenCalled();
  expect(screen.getByText('Search from date is required')).toBeInTheDocument();
  expect(screen.getByText('Search until date is required')).toBeInTheDocument();
});

test('create mode, future-dated with nothing filled: all three commitment errors show',
  async () => {
    const onSave = fn();
    await renderPool({onSave});

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Future dated'));

    await click(screen.getByText('CREATE'));

    expect(screen.getByText('Search from date is required')).toBeInTheDocument();
    expect(screen.getByText('Search until date is required')).toBeInTheDocument();
    expect(screen.getByText('Duration should be a positive number of days'))
      .toBeInTheDocument();
    expect(onSave).not.toHaveBeenCalled();
  });

test('create mode, future-dated with a duration of 7: CREATE is blocked on the 14-day minimum',
  async () => {
    const onSave = fn();
    await renderPool({onSave});

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Future dated'));

    await change(within(row('Duration (days):')).getByRole('textbox'), '7');

    await click(screen.getByText('CREATE'));

    expect(onSave).not.toHaveBeenCalled();
    expect(screen.getByText('Duration should be at least 14 days')).toBeInTheDocument();
  });

test('Default-mode regression: SAVE still works and never shows a commitment error', async () => {
  const onSave = fn();
  await renderPool({pool: fullPool(), onSave});

  await click(screen.getByText('SAVE'));

  expect(onSave).toHaveBeenCalledTimes(1);
  expect(screen.queryByText('Search from date is required')).not.toBeInTheDocument();
  expect(screen.queryByText('Duration should be a positive number of days'))
    .not.toBeInTheDocument();
});

test('Default-mode edit: payload carries poolType but never mode/commitment*/' +
 'capacityReservationRequest', async () => {
  const onSave = fn();
  await renderPool({pool: fullPool(), onSave});

  await click(screen.getByText('SAVE'));

  const [payload, schedulePayload] = onSave.mock.calls[0];
  // Sent for every pool; `fullPool()` carries none, so the form falls back to Standard.
  expect(payload.poolType).toBe('STANDARD');
  [
    'mode',
    'capacityReservationRequest',
    'commitmentStart',
    'commitmentEnd',
    'commitmentDurationDays'
  ].forEach((key) => {
    expect(Object.keys(payload)).not.toContain(key);
  });
  expect(schedulePayload.name).toBe('my-pool');
  expect(schedulePayload.scheduleEntries).toEqual([
    {from: 'MONDAY', fromTime: '09:00:00', to: 'FRIDAY', toTime: '18:00:00'}
  ]);
});

// antd 2.13.14's DatePickers cannot be driven through the UI, so CREATE stays blocked here and
// this checks only that. That future-dated mode hands no schedule over is `buildSchedulePayload`'s
// own, in helpers.test.js.
test('future-dated CREATE stays blocked while its dates cannot be filled', async () => {
  const onSave = fn();
  await renderPool({onSave});

  await click(within(row('Mode:')).getByRole('combobox'));
  await click(screen.getByText('Future dated'));

  await change(within(row('Pool name:')).getByRole('textbox'), 'future-dated-pool');
  await change(within(row('Nodes count:')).getByRole('textbox'), '1');

  await click(within(row('Region:')).getByRole('combobox'));
  await click(screen.getByText('eu-central-1'));
  await flushPromises();

  await click(screen.getByText('CREATE'));
  await flushPromises();

  // CREATE being blocked by those fields is fine; the point is that future-dated mode never
  // gets as far as handing a schedule to `onSave`.
  expect(onSave).not.toHaveBeenCalled();
});

test('readOnly (!isNew): Region and Disk are disabled with a pool, AMI Configuration is not',
  async () => {
    await renderPool({pool: fullPool()});
    const regionSelect = within(row('Region:')).getByRole('combobox').closest('.ant-select');
    expect(regionSelect).toHaveClass('ant-select-disabled');
    expect(within(row('Disk:')).getByRole('textbox')).toBeDisabled();
    await openAmiConfigurationTab();
    // A Default pool's own configuration can be updated, so this stays editable on an edit.
    expect(within(row('AMI Configuration:')).getByRole('textbox')).not.toBeDisabled();
  });

// `resolveAmiConfiguration` back-fills a blank `ami` from the deprecated `instanceImage`,
// which this form no longer sends, so a legacy pool's image has to arrive in the textarea.
test('a pool carrying only the deprecated instanceImage shows it as an ami key', async () => {
  const pool = fullPool({amiConfiguration: undefined, instanceImage: 'ami-legacy'});
  await renderPool({pool});
  await openAmiConfigurationTab();

  expect(within(row('AMI Configuration:')).getByRole('textbox'))
    .toHaveValue('{\n  "ami": "ami-legacy"\n}');
});

// `instance_image` is not in `updateNodePoolQuery`'s SET list, so the image outlives any
// save - clearing the field would report success and keep it.
test('clearing the AMI Configuration a legacy pool prefilled blocks SAVE', async () => {
  const onSave = fn();
  const pool = fullPool({amiConfiguration: undefined, instanceImage: 'ami-legacy'});
  await renderPool({pool, onSave});
  await openAmiConfigurationTab();

  await change(within(row('AMI Configuration:')).getByRole('textbox'), '');
  await click(screen.getByText('SAVE'));

  expect(onSave).not.toHaveBeenCalled();
  expect(screen.getByText(
    'Cannot be emptied - the stored configuration would be kept. Replace it instead'
  )).toBeInTheDocument();
});

test('a stored amiConfiguration wins over the deprecated instanceImage', async () => {
  const pool = fullPool({instanceImage: 'ami-legacy'});
  await renderPool({pool});
  await openAmiConfigurationTab();

  expect(within(row('AMI Configuration:')).getByRole('textbox'))
    .toHaveValue('{\n  "ami": "ami-1"\n}');
});

test('an existing shareable pool may have its Launch configuration edited', async () => {
  await renderPool({pool: fullPool({poolType: 'SHAREABLE_NODE'})});
  await openLaunchConfigurationTab();
  expect(within(row('Launch configuration:')).getByRole('textbox')).not.toBeDisabled();
});

test('without a pool, Region/Disk/AMI Configuration are enabled (create mode)', async () => {
  await renderPool();
  const regionSelect = within(row('Region:')).getByRole('combobox').closest('.ant-select');
  expect(regionSelect).not.toHaveClass('ant-select-disabled');
  expect(within(row('Disk:')).getByRole('textbox')).not.toBeDisabled();
  await openAmiConfigurationTab();
  expect(within(row('AMI Configuration:')).getByRole('textbox')).not.toBeDisabled();
  // A new pool is Standard until its Pool type says otherwise, and only a shareable pool
  // keeps a launch configuration.
  expect(screen.queryByText('Launch configuration')).not.toBeInTheDocument();
});

test('updateFromProps maps every field from the pool payload', async () => {
  await renderPool({pool: fullPool()});

  expect(within(row('Pool name:')).getByRole('textbox')).toHaveValue('my-pool');
  expect(within(row('Disk:')).getByRole('textbox')).toHaveValue('50');
  expect(within(row('Nodes count:')).getByRole('textbox')).toHaveValue('2');
  await openAmiConfigurationTab();
  expect(within(row('AMI Configuration:')).getByRole('textbox'))
    .toHaveValue('{\n  "ami": "ami-1"\n}');
  expect(screen.getByText('env:')).toBeInTheDocument();
  expect(screen.getByText('prod')).toBeInTheDocument();
  expect(screen.getByText('Starts on:')).toBeInTheDocument();
});

// A NODE_POOL_MANAGER is offered future-dated alone, yet edits the Default pools it owns:
// without an option of its own the Select would show the raw `DEFAULT` instead.
test('a Default pool edited by a future-dated-only caller still reads "Default"', async () => {
  await renderPool({pool: fullPool(), allowedModes: ['FUTURE_DATED']});

  expect(within(row('Mode:')).getByText('Default')).toBeInTheDocument();
  expect(selectIsDisabled('Mode:')).toBe(true);
});

test(
  'editing a reservation pool opens in future-dated mode, its Mode alone disabled',
  async () => {
    await renderPool({pool: reservationPool()});

    expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();
    expect(selectIsDisabled('Mode:')).toBe(true);
    expect(within(row('Pool type:')).getByText('Standard')).toBeInTheDocument();
    // `validateReservationPoolUpdate` does not freeze `poolType`, unlike the count and the
    // price type of the same pool.
    expect(selectIsDisabled('Pool type:')).toBe(false);
  }
);

test('a SHAREABLE_NODE reservation pool opens showing Shareable node, editable', async () => {
  await renderPool({pool: reservationPool({poolType: 'SHAREABLE_NODE'})});

  expect(within(row('Pool type:')).getByText('Shareable node')).toBeInTheDocument();
  expect(selectIsDisabled('Pool type:')).toBe(false);
});

test(
  'editing a reservation pool whose matched record is CAPACITY_BLOCK opens in ML Block ' +
  'mode, disabled, with no candidates control',
  async () => {
    // The decoy record for another pool id proves the match is by id, not just by presence.
    const {api} = await renderPool({
      pool: reservationPool({id: 54}),
      allowedModes: ['DEFAULT', 'FUTURE_DATED', 'ML_BLOCK'],
      reservations: [
        {nodePoolId: 999, reservationType: 'FUTURE_DATED', instanceCount: 2, status: 'SCHEDULED'},
        {nodePoolId: 54, reservationType: 'CAPACITY_BLOCK', instanceCount: 2, status: 'SCHEDULED'}
      ]
    });

    expect(within(row('Mode:')).getByText('ML Block')).toBeInTheDocument();
    expect(selectIsDisabled('Mode:')).toBe(true);
    // Nothing about a purchased block is editable, so the granted window shows as a
    // future-dated pool's does.
    expect(screen.getByText('Reservation window:')).toBeInTheDocument();
    expect(screen.queryByText('Instance types:')).not.toBeInTheDocument();
    // With no candidates control on screen, nothing could consume either response.
    expect(api.calls.some(c => /capacity-reservation\/instance-types/.test(c.path)))
      .toBe(false);
    expect(offeringsCalls(api)).toHaveLength(0);
  }
);

test(
  'editing a reservation pool whose matched record is FUTURE_DATED stays in future-dated ' +
  'mode, not ML Block',
  async () => {
    await renderPool({
      pool: reservationPool({id: 55}),
      reservations: [
        {nodePoolId: 999, reservationType: 'CAPACITY_BLOCK', instanceCount: 2, status: 'SCHEDULED'},
        {nodePoolId: 55, reservationType: 'FUTURE_DATED', instanceCount: 2, status: 'SCHEDULED'}
      ]
    });

    expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();
    expect(selectIsDisabled('Mode:')).toBe(true);
  }
);

test(
  'editing a reservation pool with a reservations list that matches no record keeps ' +
  'future-dated as the fallback - there is nothing to read a reservationType from',
  async () => {
    await renderPool({
      pool: reservationPool({id: 56}),
      reservations: [
        {nodePoolId: 999, reservationType: 'CAPACITY_BLOCK', instanceCount: 2, status: 'SCHEDULED'}
      ]
    });

    expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();
  }
);

test('editing a Default pool still opens in Default mode (regression)', async () => {
  await renderPool({pool: fullPool()});

  expect(within(row('Mode:')).getByText('Default')).toBeInTheDocument();
  // Pool type is offered in Default mode too; `fullPool()` carries none, so it is Standard.
  expect(within(row('Pool type:')).getByText('Standard')).toBeInTheDocument();
  expect(screen.getByText('Autoscaled:')).toBeInTheDocument();
});

test('editing a Default pool loaded with poolType SHAREABLE_NODE shows Shareable node, editable',
  async () => {
    await renderPool({pool: fullPool({poolType: 'SHAREABLE_NODE'})});

    expect(within(row('Mode:')).getByText('Default')).toBeInTheDocument();
    expect(within(row('Pool type:')).getByText('Shareable node')).toBeInTheDocument();
    expect(selectIsDisabled('Pool type:')).toBe(false);
  });

test('a reservation pool shows its window read-only', async () => {
  await renderPool({pool: reservationPool()});

  expect(screen.getByText('Reservation window:')).toBeInTheDocument();
  expect(screen.getByText('2026-03-01 10:00:00 – 2026-04-01 10:00:00')).toBeInTheDocument();
  expect(screen.queryByText('Duration (days):')).not.toBeInTheDocument();
});

test(
  'an unscheduled reservation (no startDate/endDate) shows the requested-window controls ' +
  'disabled and a disclaimer, not the ReservationSummary text',
  async () => {
    await renderPool({pool: reservationPool({startDate: undefined, endDate: undefined})});

    expect(screen.getByText('Search from:')).toBeInTheDocument();
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
    expect(screen.getByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).toBeInTheDocument();
    expect(screen.queryByText('Pending approval (not yet scheduled)')).not.toBeInTheDocument();
    expect(screen.queryByText('Reservation window:')).not.toBeInTheDocument();
  }
);

test(
  'an unscheduled reservation (end missing) also shows the disclaimer',
  async () => {
    await renderPool({pool: reservationPool({endDate: undefined})});

    expect(screen.getByText('Search from:')).toBeInTheDocument();
    expect(screen.getByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).toBeInTheDocument();
    expect(screen.queryByText('Pending approval (not yet scheduled)')).not.toBeInTheDocument();
  }
);

test(
  'an unscheduled reservation with reservation data shows the requested dates read-only',
  async () => {
    await renderPool({
      pool: reservationPool({startDate: undefined, endDate: undefined}),
      reservations: [{
        nodePoolId: reservationPool().id,
        requestedStartDate: '2026-12-27 12:49:19.968',
        requestedEndDate: '2027-01-10 12:49:23.291',
        commitmentDuration: 1209600,
        status: 'PENDING'
      }]
    });

    // 1209600 seconds of `commitmentDuration` is 14 days.
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
    const durationInput = screen.getByDisplayValue('14');
    expect(durationInput).toBeDisabled();
    expect(screen.getByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).toBeInTheDocument();
  }
);

// The record is the source of truth for its own status, so its own sentence wins.
test(
  'an unscheduled reservation whose record is CANCELLED shows the cancelled sentence, ' +
  'not the "waiting to be scheduled" one',
  async () => {
    await renderPool({
      pool: reservationPool({startDate: undefined, endDate: undefined}),
      reservations: [{
        nodePoolId: reservationPool().id,
        requestedStartDate: '2026-12-27 12:49:19.968',
        requestedEndDate: '2027-01-10 12:49:23.291',
        commitmentDuration: 1209600,
        status: 'CANCELLED'
      }]
    });

    expect(screen.getByText('This reservation was cancelled.')).toBeInTheDocument();
    expect(screen.queryByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).not.toBeInTheDocument();
  }
);

test(
  'an unscheduled reservation whose record is REQUIRED_APPROVE shows the approval sentence',
  async () => {
    await renderPool({
      pool: reservationPool({startDate: undefined, endDate: undefined}),
      reservations: [{
        nodePoolId: reservationPool().id,
        requestedStartDate: '2026-12-27 12:49:19.968',
        requestedEndDate: '2027-01-10 12:49:23.291',
        commitmentDuration: 1209600,
        status: 'REQUIRED_APPROVE'
      }]
    });

    expect(
      screen.getByText('This reservation is waiting for an administrator\'s approval.')
    ).toBeInTheDocument();
    expect(screen.queryByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).not.toBeInTheDocument();
  }
);

test('a reservation pool disables Count and Price type; a Default pool does not', async () => {
  await renderPool({pool: reservationPool()});
  expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
});

test('a Default pool regression: Count stays enabled', async () => {
  await renderPool({pool: fullPool()});
  expect(within(row('Nodes count:')).getByRole('textbox')).not.toBeDisabled();
});

// The pool's own `count` is 0 until activation, so the matched record's `instanceCount` is
// what shows the reserved amount.
test(
  'a reservation pool with count 0 and a matched reservation shows "0 out of 4", no input',
  async () => {
    await renderPool({
      pool: reservationPool({count: 0}),
      reservations: [{
        nodePoolId: reservationPool().id,
        candidate: {instanceCount: 4},
        status: 'PENDING'
      }]
    });

    expect(within(row('Nodes count:')).getByText('0 out of 4')).toBeInTheDocument();
    expect(within(row('Nodes count:')).queryByRole('textbox')).not.toBeInTheDocument();
  }
);

// A terminal reservation never again holds capacity, so its `instanceCount` must not read
// as currently reserved.
test(
  'a reservation pool whose record is FINISHED shows the disabled input, not "out of"',
  async () => {
    await renderPool({
      pool: reservationPool({count: 0}),
      reservations: [{
        nodePoolId: reservationPool().id,
        candidate: {instanceCount: 4},
        status: 'FINISHED'
      }]
    });

    expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
    expect(screen.queryByText(/out of/)).not.toBeInTheDocument();
  }
);

// Once activated the pool reports its own real count, so nothing is substituted.
test(
  'an activated reservation pool shows its own count, not "out of"',
  async () => {
    await renderPool({
      pool: reservationPool({count: 4}),
      reservations: [{
        nodePoolId: reservationPool().id,
        candidate: {instanceCount: 4},
        status: 'ACTIVE'
      }]
    });

    const input = within(row('Nodes count:')).getByRole('textbox');
    expect(input).toBeDisabled();
    expect(input).toHaveValue('4');
    expect(screen.queryByText(/out of/)).not.toBeInTheDocument();
  }
);

// No matching record means no `instanceCount` to substitute - not loaded yet, or none at all.
test(
  'a reservation pool with no matching reservation record still shows the disabled input',
  async () => {
    await renderPool({pool: reservationPool({count: 0})});

    expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
    expect(screen.queryByText(/out of/)).not.toBeInTheDocument();
  }
);

// `updateFromProps` looks a record up only when `isCapacityReservation` is set, so a
// Default-mode pool never matches one.
test('a Default-mode pool keeps the editable Nodes count input regardless of reservations',
  async () => {
    await renderPool({
      pool: fullPool(),
      reservations: [{nodePoolId: fullPool().id, candidate: {instanceCount: 4}, status: 'PENDING'}]
    });

    expect(within(row('Nodes count:')).getByRole('textbox')).not.toBeDisabled();
    expect(screen.queryByText(/out of/)).not.toBeInTheDocument();
  });

test(
  'SAVE on a reservation pool sends poolType but no capacityReservationRequest, ' +
 'with count and priceType unchanged',
  async () => {
    const onSave = fn();
    await renderPool({pool: reservationPool(), onSave});

    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload, schedulePayload] = onSave.mock.calls[0];
    expect(payload.poolType).toBe('STANDARD');
    expect(Object.keys(payload)).not.toContain('capacityReservationRequest');
    expect(payload.count).toBe(2);
    expect(payload.priceType).toBe('ON_DEMAND');
    expect(schedulePayload).toBeUndefined();
  }
);

// `validateReservationPoolUpdate` refuses an `amiConfiguration` differing from the pool's
// own, and a legacy pool stores none - so sending the prefilled image would make every
// SAVE on such a pool fail.
test(
  'SAVE on a reservation pool holding only the deprecated instanceImage sends no ' +
 'amiConfiguration',
  async () => {
    const onSave = fn();
    const pool = reservationPool({amiConfiguration: undefined, instanceImage: 'ami-legacy'});
    await renderPool({pool, onSave});
    await openAmiConfigurationTab();

    expect(within(row('AMI Configuration:')).getByRole('textbox'))
      .toHaveValue('{\n  "ami": "ami-legacy"\n}');

    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload] = onSave.mock.calls[0];
    expect(Object.keys(payload)).not.toContain('amiConfiguration');
  }
);

test(
  'SAVE on a reservation pool with no nodes yet sends count 0, with no count error shown',
  async () => {
    // `NodePoolManager.create` stores a reservation pool with count 0 until it is activated.
    const onSave = fn();
    await renderPool({pool: reservationPool({count: 0}), onSave});

    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload] = onSave.mock.calls[0];
    expect(payload.count).toBe(0);
    expect(screen.queryByText('Count should be at least 1 for a Future dated pool'))
      .not.toBeInTheDocument();
  }
);

test('editing a Standard reservation pool keeps the persisted filter owner', async () => {
  const onSave = fn();
  await renderPool({
    pool: reservationPool({
      filter: {
        operator: 'AND',
        filters: [{type: 'RUN_OWNER', operator: 'EQUAL', value: 'OTHER_USER'}]
      }
    }),
    currentUserName: 'USER1',
    onSave
  });

  await click(screen.getByText('SAVE'));

  const [payload] = onSave.mock.calls[0];
  expect(JSON.stringify(payload.filter)).toContain('OTHER_USER');
  expect(JSON.stringify(payload.filter)).not.toContain('USER1');
});

// `updateInstanceTypes`'s auto-pick branch also runs on an edit, so it must leave
// `priceType` alone even when the allowed list no longer carries it.
test(
  'a reservation pool keeps its priceType unchanged even when the region no longer offers it',
  async () => {
    const onSave = fn();
    await renderPool(
      {pool: reservationPool(), onSave},
      () => ({
        'cluster.allowed.instance.types': [
          {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose'}
        ],
        'cluster.allowed.price.types': ['SPOT']
      })
    );
    await flushPromises();

    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload, schedulePayload] = onSave.mock.calls[0];
    expect(payload.priceType).toBe('ON_DEMAND');
    expect(schedulePayload).toBeUndefined();
  }
);

test('validation hides until CREATE, then shows required fields and skips the save', async () => {
  const onSave = fn();
  await renderPool({onSave});

  expect(screen.queryByText('Name is required')).not.toBeInTheDocument();

  await click(screen.getByText('CREATE'));

  expect(screen.getByText('Name is required')).toBeInTheDocument();
  expect(screen.getByText('Instance type is required')).toBeInTheDocument();
  expect(screen.getByText('Region is required')).toBeInTheDocument();
  expect(onSave).not.toHaveBeenCalled();
});

test('onSave payload: non-autoscaled omits scaling fields, flattens docker images', async () => {
  const onSave = fn();
  await renderPool({pool: fullPool(), onSave});

  await click(screen.getByText('SAVE'));

  expect(onSave).toHaveBeenCalledTimes(1);
  const [payload, schedulePayload] = onSave.mock.calls[0];
  expect(payload.count).toBe(2);
  expect(payload.minSize).toBeUndefined();
  expect(payload.maxSize).toBeUndefined();
  expect(payload.scaleStep).toBeUndefined();
  expect(payload.dockerImages).toEqual(['registry.com/group/image:1']);
  expect(payload.kubeLabels).toEqual({env: {value: 'prod', monitored: true}});
  expect(schedulePayload.name).toBe('my-pool');
  expect(schedulePayload.scheduleEntries).toEqual([
    {from: 'MONDAY', fromTime: '09:00:00', to: 'FRIDAY', toTime: '18:00:00'}
  ]);
  expect(schedulePayload.scheduleEntries.every(e => !('id' in e))).toBe(true);
});

test('onSave payload: autoscaled uses minSize as count, includes scaling fields', async () => {
  const onSave = fn();
  await renderPool({
    pool: fullPool({
      autoscaled: true,
      minSize: 2,
      maxSize: 5,
      scaleDownThreshold: 20,
      scaleUpThreshold: 80,
      scaleStep: 2
    }),
    onSave
  });

  await click(screen.getByText('SAVE'));

  const [payload] = onSave.mock.calls[0];
  expect(payload.count).toBe(2);
  expect(payload.minSize).toBe(2);
  expect(payload.maxSize).toBe(5);
  expect(payload.scaleDownThreshold).toBe(20);
  expect(payload.scaleUpThreshold).toBe(80);
  expect(payload.scaleStep).toBe(2);
});

test('onSave with no schedule entries passes undefined as the second argument', async () => {
  const onSave = fn();
  await renderPool({pool: fullPool({schedule: {scheduleEntries: []}}), onSave});

  await click(screen.getByText('SAVE'));

  expect(onSave.mock.calls[0][1]).toBeUndefined();
});

test('ticking Autoscaled seeds Min Size from the current count, default thresholds', async () => {
  await renderPool({pool: fullPool({count: 5})});

  await click(within(row('Autoscaled:')).getByRole('checkbox'));

  expect(within(row('Min Size:')).getByRole('textbox')).toHaveValue('5');
  expect(within(row('Scale Down Threshold:')).getByRole('textbox')).toHaveValue('20');
  expect(within(row('Scale Up Threshold:')).getByRole('textbox')).toHaveValue('80');
  expect(within(row('Scale Step:')).getByRole('textbox')).toHaveValue('2');
});

test('retoggling Autoscaled off then on keeps saved zero thresholds', async () => {
  await renderPool({
    pool: fullPool({
      autoscaled: true,
      scaleDownThreshold: 0,
      scaleUpThreshold: 0,
      scaleStep: 0
    })
  });

  const checkbox = within(row('Autoscaled:')).getByRole('checkbox');
  await click(checkbox);
  await click(checkbox);

  expect(within(row('Scale Down Threshold:')).getByRole('textbox')).toHaveValue('0');
  expect(within(row('Scale Up Threshold:')).getByRole('textbox')).toHaveValue('0');
  expect(within(row('Scale Step:')).getByRole('textbox')).toHaveValue('0');
});

test('changing region refetches instance types, resets what is no longer offered', async () => {
  // Region is disabled in edit mode (`readOnly = !isNew`), so this needs create mode.
  const {api} = await renderPool({}, (call) => (/regionId=2/.test(call.path) ? {
    'cluster.allowed.instance.types': [
      {sku: 's2', name: 'c5.xlarge', instanceFamily: 'Compute optimized'}
    ],
    'cluster.allowed.price.types': ['ON_DEMAND']
  } : instanceAllowedPayload));
  const callsBefore = api.calls.filter(c => /cluster\/instance\/allowed/.test(c.path)).length;

  await click(within(row('Region:')).getByRole('combobox'));
  await click(screen.getByText('westeurope'));

  await waitFor(() => {
    const callsAfter = api.calls.filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
    expect(callsAfter).toBeGreaterThan(callsBefore);
  });
  await flushPromises();
  await waitFor(() => {
    const select = within(row('Instance Type:')).getByRole('combobox').closest('.ant-select');
    expect(select).not.toHaveClass('ant-select-disabled');
  });

  await click(within(row('Instance Type:')).getByRole('combobox'));
  expect(screen.getByText('c5.xlarge')).toBeInTheDocument();
  await click(within(row('Price type:')).getByRole('combobox'));
  expect(screen.getAllByText('On-demand').length).toBeGreaterThan(0);
});

test('disabled disables CANCEL and SAVE; CANCEL calls onCancel', async () => {
  const onCancel = fn();
  await renderPool({disabled: true, onCancel});
  expect(screen.getByText('CANCEL').closest('button')).toBeDisabled();
  expect(screen.getByText('CREATE').closest('button')).toBeDisabled();
});

test('CANCEL calls onCancel', async () => {
  const onCancel = fn();
  await renderPool({onCancel});
  await click(screen.getByText('CANCEL'));
  expect(onCancel).toHaveBeenCalledTimes(1);
});

test('a visible false->true transition re-reads the pool prop and fetches roles', async () => {
  const api = stubApi();
  api.handle(/\/cluster\/instance\/allowed/, () => (
    {status: 'OK', payload: instanceAllowedPayload}
  ));
  api.reply('/role/loadAll', []);
  const {rerender} = renderWithStores(
    <EditHotNodePool visible={false} disabled={false} />,
    stores()
  );

  rerender(<EditHotNodePool visible disabled={false} pool={fullPool({name: 'reloaded-pool'})} />);

  await waitFor(() => {
    expect(within(row('Pool name:')).getByRole('textbox')).toHaveValue('reloaded-pool');
  });
  await waitFor(() => {
    expect(api.calls.some(c => c.path === '/role/loadAll')).toBe(true);
  });
  await flushPromises();
});

// While the parent operation is in flight, the whole form is blocked.
test('while saving, the submit button is disabled and shows its loading state', async () => {
  await renderPool({pool: fullPool(), disabled: true});

  const saveButton = screen.getByRole('button', {name: 'SAVE'});
  expect(saveButton).toBeDisabled();
  // Rule 6 exception: antd 2 has no accessible attribute for a Button's loading state.
  expect(saveButton).toHaveClass('ant-btn-loading');
});

test('while creating, the CREATE button is disabled and shows its loading state', async () => {
  await renderPool({disabled: true});

  const createButton = screen.getByRole('button', {name: 'CREATE'});
  expect(createButton).toBeDisabled();
  expect(createButton).toHaveClass('ant-btn-loading');
});

// The caller answers with the API's refusal rather than closing the modal, so what the
// user typed is still there to correct.
describe('a refused save', () => {
  test('a refused CREATE reports the error and keeps the form as the user left it',
    async () => {
      const onSave = fn(() => Promise.resolve('Error creating pool: name is taken'));
      const {api} = await renderPool({onSave});

      await change(within(row('Pool name:')).getByRole('textbox'), 'my-pool');
      const callsBeforeRegion = api.calls
        .filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
      await click(within(row('Region:')).getByRole('combobox'));
      await click(screen.getByText('eu-central-1'));
      await waitFor(() => {
        const callsAfterRegion = api.calls
          .filter(c => /cluster\/instance\/allowed/.test(c.path)).length;
        expect(callsAfterRegion).toBeGreaterThan(callsBeforeRegion);
      });
      await flushPromises();
      await click(within(row('Instance Type:')).getByRole('combobox'));
      await click(screen.getByText('m5.xlarge'));
      await change(within(row('Disk:')).getByRole('textbox'), '50');
      await change(within(row('Nodes count:')).getByRole('textbox'), '1');

      await click(screen.getByText('CREATE'));

      expect(onSave).toHaveBeenCalledTimes(1);
      expect(screen.getByText('Error creating pool: name is taken')).toBeInTheDocument();
      expect(screen.getByText('CREATE')).toBeInTheDocument();
      expect(within(row('Pool name:')).getByRole('textbox')).toHaveValue('my-pool');
      expect(within(row('Disk:')).getByRole('textbox')).toHaveValue('50');
    });

  test('puts the error at the foot of the Schedule section', async () => {
    const onSave = fn(() => Promise.resolve('No capacity for that window'));
    await renderPool({pool: fullPool(), onSave});

    await click(screen.getByText('SAVE'));

    // Scoped to the modal holding the alert: an earlier case's antd portal is still in
    // the body, so `document.body.textContent` would mix the two forms together.
    const text = screen.getByText('No capacity for that window')
      .closest('.ant-modal-body').textContent;
    expect(text.indexOf('Add schedule'))
      .toBeLessThan(text.indexOf('No capacity for that window'));
    // `lastIndexOf`: the "AMI Configuration" tab title also contains the word, and the
    // tab bar precedes the Info pane's own content in the DOM.
    expect(text.indexOf('No capacity for that window'))
      .toBeLessThan(text.lastIndexOf('Configuration'));
  });

  test('an accepted retry clears the error the previous attempt left', async () => {
    const onSave = fn();
    onSave.mockReturnValueOnce(Promise.resolve('Refused once'));
    onSave.mockReturnValueOnce(Promise.resolve(undefined));
    await renderPool({pool: fullPool(), onSave});

    await click(screen.getByText('SAVE'));
    expect(screen.getByText('Refused once')).toBeInTheDocument();

    await click(screen.getByText('SAVE'));
    expect(screen.queryByText('Refused once')).not.toBeInTheDocument();
  });
});

test('the submit button carries no loading state when no operation is running', async () => {
  await renderPool({pool: fullPool()});

  const saveButton = screen.getByRole('button', {name: 'SAVE'});
  expect(saveButton).not.toBeDisabled();
  expect(saveButton).not.toHaveClass('ant-btn-loading');
});

test('while saving, the Schedule section of a Default pool is blocked', async () => {
  await renderPool({pool: fullPool(), disabled: true});

  expect(screen.getByRole('button', {name: 'Add schedule'})).toBeDisabled();
  within(row('Starts on:')).getAllByRole('combobox').forEach(combobox => {
    expect(combobox.closest('.ant-select')).toHaveClass('ant-select-disabled');
  });
  within(row('Starts on:')).getAllByRole('textbox').forEach(input => {
    expect(input).toBeDisabled();
  });
});

test('the Schedule section of a Default pool is editable when nothing is saving', async () => {
  await renderPool({pool: fullPool()});

  expect(screen.getByRole('button', {name: 'Add schedule'})).not.toBeDisabled();
  within(row('Starts on:')).getAllByRole('combobox').forEach(combobox => {
    expect(combobox.closest('.ant-select')).not.toHaveClass('ant-select-disabled');
  });
  within(row('Starts on:')).getAllByRole('textbox').forEach(input => {
    expect(input).not.toBeDisabled();
  });
});

describe('the modal\'s tabs', () => {
  test('render in order: Info, AMI Configuration, Launch configuration, Permissions',
    async () => {
      await renderPool({
        pool: fullPool({id: 42, poolType: 'SHAREABLE_NODE'}),
        canEditPermissions: true
      });

      const text = document.body.textContent;
      expect(text.indexOf('Info')).toBeLessThan(text.indexOf('AMI Configuration'));
      expect(text.indexOf('AMI Configuration')).toBeLessThan(text.indexOf('Launch configuration'));
      expect(text.indexOf('Launch configuration')).toBeLessThan(text.indexOf('Permissions'));
    });

  // The class is the hook the stylesheet scrolls each pane by, leaving the tab bar in place.
  // jsdom computes no layout, so the geometry itself is untested.
  test('carry the class the pane-scrolling rule is written against', async () => {
    await renderPool();

    expect(screen.getByText('Pool name:').closest(`.${styles.tabs}`)).not.toBeNull();
  });

  test('Launch configuration appears for a Shareable pool and disappears for a Standard one',
    async () => {
      await renderPool();
      expect(screen.queryByText('Launch configuration')).not.toBeInTheDocument();

      await click(within(row('Pool type:')).getByRole('combobox'));
      await click(screen.getByText('Shareable node'));
      expect(screen.getByText('Launch configuration')).toBeInTheDocument();

      await click(within(row('Pool type:')).getByRole('combobox'));
      await click(screen.getByText('Standard'));
      expect(screen.queryByText('Launch configuration')).not.toBeInTheDocument();
    });

  // antd 2 shows an empty body for an activeKey whose pane is gone.
  test('the active tab falls back to Info once the Launch configuration tab it was on ' +
   'disappears', async () => {
    await renderPool();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));
    await openLaunchConfigurationTab();
    expect(tabIsActive('Launch configuration:')).toBe(true);

    // Info's own pane is `aria-hidden` while Launch configuration is active, so this needs
    // `hidden: true` - the point of the case is that the Pool type control still works then.
    await click(within(row('Pool type:')).getByRole('combobox', {hidden: true}));
    await click(screen.getByText('Standard'));
    expect(tabIsActive('Pool name:')).toBe(true);
  });

  // A validation error renders inside its own tab's pane, hidden until that tab is active.
  test('an invalid save switches to the AMI Configuration tab when only it holds an error',
    async () => {
      const onSave = fn();
      await renderPool({onSave});

      await change(within(row('Pool name:')).getByRole('textbox'), 'default-pool');
      await click(within(row('Region:')).getByRole('combobox'));
      await click(screen.getByText('eu-central-1'));
      await waitFor(() => {
        const select = within(row('Instance Type:')).getByRole('combobox')
          .closest('.ant-select');
        expect(select).not.toHaveClass('ant-select-disabled');
      });
      await click(within(row('Instance Type:')).getByRole('combobox'));
      await click(screen.getByText('m5.xlarge'));
      await change(within(row('Disk:')).getByRole('textbox'), '50');
      await change(within(row('Nodes count:')).getByRole('textbox'), '1');

      await openAmiConfigurationTab();
      await change(within(row('AMI Configuration:')).getByRole('textbox'), '{');
      await click(screen.getByText('Info'));

      await click(screen.getByText('CREATE'));

      expect(onSave).not.toHaveBeenCalled();
      expect(tabIsActive('AMI Configuration:')).toBe(true);
    });

  test('an invalid save prefers the AMI Configuration tab over Launch configuration when ' +
   'both hold an error', async () => {
    const onSave = fn();
    await renderPool({onSave});

    await change(within(row('Pool name:')).getByRole('textbox'), 'default-pool');
    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));
    await click(within(row('Region:')).getByRole('combobox'));
    await click(screen.getByText('eu-central-1'));
    await waitFor(() => {
      const select = within(row('Instance Type:')).getByRole('combobox').closest('.ant-select');
      expect(select).not.toHaveClass('ant-select-disabled');
    });
    await click(within(row('Instance Type:')).getByRole('combobox'));
    await click(screen.getByText('m5.xlarge'));
    await change(within(row('Disk:')).getByRole('textbox'), '50');
    await change(within(row('Nodes count:')).getByRole('textbox'), '1');

    await openAmiConfigurationTab();
    await change(within(row('AMI Configuration:')).getByRole('textbox'), '{');
    await openLaunchConfigurationTab();
    await change(within(row('Launch configuration:')).getByRole('textbox'), '{');
    await click(screen.getByText('Info'));

    await click(screen.getByText('CREATE'));

    expect(onSave).not.toHaveBeenCalled();
    expect(tabIsActive('AMI Configuration:')).toBe(true);
    expect(tabIsActive('Launch configuration:')).toBe(false);
  });

  // A refused validation raises no notification of its own.
  test('an invalid save switches back to Info when an Info field holds the error',
    async () => {
      const onSave = fn();
      await renderPool({onSave});

      await openAmiConfigurationTab();
      await change(within(row('AMI Configuration:')).getByRole('textbox'), '{"a": 1}');

      await click(screen.getByText('CREATE'));

      expect(onSave).not.toHaveBeenCalled();
      expect(tabIsActive('Pool name:')).toBe(true);
      expect(screen.getByText('Name is required')).toBeInTheDocument();
    });

  test('both tabs stay available on a future-dated reservation pool', async () => {
    await renderPool({pool: reservationPool({poolType: 'SHAREABLE_NODE'})});

    expect(screen.getByText('AMI Configuration')).toBeInTheDocument();
    expect(screen.getByText('Launch configuration')).toBeInTheDocument();
  });

  // `validateReservationPoolUpdate` rejects a changed `amiConfiguration` on a reservation
  // pool, and says nothing about `launchConfig`.
  test('an existing reservation pool locks AMI Configuration and leaves Launch configuration ' +
   'open', async () => {
    await renderPool({pool: reservationPool({poolType: 'SHAREABLE_NODE'})});

    await openAmiConfigurationTab();
    expect(within(row('AMI Configuration:')).getByRole('textbox')).toBeDisabled();

    await openLaunchConfigurationTab();
    expect(within(row('Launch configuration:')).getByRole('textbox')).not.toBeDisabled();
  });

  test('the old plain AMI field is gone', async () => {
    await renderPool();
    expect(screen.queryByText('AMI:')).not.toBeInTheDocument();
  });
});

describe('without canEditConfiguration', () => {
  test('neither AMI Configuration nor Launch configuration is shown', async () => {
    await renderPool({
      pool: fullPool({id: 42, poolType: 'SHAREABLE_NODE'}),
      canEditConfiguration: false
    });

    expect(screen.getByText('Info')).toBeInTheDocument();
    expect(screen.queryByText('AMI Configuration')).not.toBeInTheDocument();
    expect(screen.queryByText('Launch configuration')).not.toBeInTheDocument();
  });

  test('SAVE sends neither configuration', async () => {
    const onSave = fn();
    await renderPool({
      pool: fullPool({
        id: 42,
        poolType: 'SHAREABLE_NODE',
        launchConfig: {cpuRequestsEnabled: true}
      }),
      canEditConfiguration: false,
      onSave
    });

    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload] = onSave.mock.calls[0];
    expect(payload.amiConfiguration).toBeUndefined();
    expect(payload.launchConfig).toBeUndefined();
  });
});

describe('Autoscaled on a Shareable node pool', () => {
  async function selectPoolType (name) {
    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText(name));
  }

  test('selecting Shareable node unticks and disables Autoscaled', async () => {
    await renderPool({pool: fullPool({autoscaled: true, minSize: 1, maxSize: 3})});
    expect(screen.getByText('Min Size:')).toBeInTheDocument();

    await selectPoolType('Shareable node');

    const checkbox = within(row('Autoscaled:')).getByRole('checkbox');
    expect(checkbox).not.toBeChecked();
    expect(checkbox).toBeDisabled();
    expect(screen.queryByText('Min Size:')).not.toBeInTheDocument();
  });

  test('switching back to Standard enables Autoscaled again', async () => {
    await renderPool();

    await selectPoolType('Shareable node');
    await selectPoolType('Standard');

    expect(within(row('Autoscaled:')).getByRole('checkbox')).toBeEnabled();
  });

  test('SAVE of a pool switched to Shareable node sends autoscaled false', async () => {
    const onSave = fn();
    await renderPool({pool: fullPool({autoscaled: true, minSize: 1, maxSize: 3}), onSave});

    await selectPoolType('Shareable node');
    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload] = onSave.mock.calls[0];
    expect(payload.poolType).toBe('SHAREABLE_NODE');
    expect(payload.autoscaled).toBe(false);
  });

  test('a pool stored shareable and autoscaled can be unticked, and then stays off',
    async () => {
      await renderPool({
        pool: fullPool({poolType: 'SHAREABLE_NODE', autoscaled: true, minSize: 1, maxSize: 3})
      });

      const checkbox = within(row('Autoscaled:')).getByRole('checkbox');
      expect(checkbox).toBeEnabled();
      await click(checkbox);

      const after = within(row('Autoscaled:')).getByRole('checkbox');
      expect(after).not.toBeChecked();
      expect(after).toBeDisabled();
    });
});

// A pool's permissions live on the backend's generic ACL endpoints, so the tab is only
// meaningful once the pool has an id to grant on.
describe('the Permissions tab', () => {
  async function renderWithPermissions (props = {}) {
    const result = await renderPool({
      pool: fullPool({id: 42}),
      canEditPermissions: true,
      ...props
    });
    result.api.reply(/^\/grant\?/, {entity: {id: 42, owner: 'USER1'}, permissions: []});
    await click(screen.getByText('Permissions'));
    await flushPromises();
    return result;
  }

  // Each case renders its own modal: antd's Dialog keeps its body-level portal around
  // until a transition jsdom never fires, so two renders in one test see each other.
  test('is absent on Create', async () => {
    await renderPool({canEditPermissions: true});
    expect(screen.queryByText('Permissions')).not.toBeInTheDocument();
  });

  test('is present on a Default pool, beside Info', async () => {
    await renderPool({pool: fullPool({id: 42}), canEditPermissions: true});
    expect(screen.getByText('Permissions')).toBeInTheDocument();
    expect(screen.getByText('Info')).toBeInTheDocument();
  });

  test('is present on a future-dated pool, beside Info', async () => {
    await renderPool({pool: reservationPool({id: 42}), canEditPermissions: true});
    expect(screen.getByText('Permissions')).toBeInTheDocument();
    expect(screen.getByText('Info')).toBeInTheDocument();
  });

  // Grants live on the platform's generic ACL endpoints, which know nothing of a pool's
  // mode, so an ML Block pool earns the tab exactly as the other two modes do.
  test('is present on an ML Block pool, beside Info', async () => {
    await renderPool({
      pool: reservationPool({id: 42}),
      canEditPermissions: true,
      allowedModes: ['DEFAULT', 'FUTURE_DATED', 'ML_BLOCK'],
      reservations: [
        {nodePoolId: 42, reservationType: 'CAPACITY_BLOCK', instanceCount: 2, status: 'SCHEDULED'}
      ]
    });
    expect(within(row('Mode:')).getByText('ML Block')).toBeInTheDocument();
    expect(screen.getByText('Permissions')).toBeInTheDocument();
    expect(screen.getByText('Info')).toBeInTheDocument();
  });

  test('is absent for a viewer who may not grant on the pool', async () => {
    await renderPool({pool: fullPool({id: 42}), canEditPermissions: false});
    expect(screen.queryByText('Permissions')).not.toBeInTheDocument();
  });

  test('replaces SAVE with CLOSE, since PermissionsForm applies its own changes',
    async () => {
      await renderWithPermissions();

      expect(screen.queryByText('SAVE')).not.toBeInTheDocument();
      expect(screen.getByText('CLOSE')).toBeInTheDocument();
    });

  test('offers APPLY to a user who may grant', async () => {
    await renderWithPermissions();
    expect(screen.getByText('APPLY')).toBeInTheDocument();
  });

  test('wraps the form in the Permissions tab\'s padded container', async () => {
    await renderWithPermissions();
    expect(screen.getByText('APPLY').closest(`.${styles.permissionsTab}`)).not.toBeNull();
  });

  test('asks the backend for the pool\'s own grants', async () => {
    const {api} = await renderWithPermissions();

    const grantCall = api.calls.find(call => /^\/grant\?/.test(call.path));
    expect(grantCall.url).toContain('id=42');
    expect(grantCall.url).toContain('aclClass=NODE_POOL');
  });
});

test('a read-only viewer gets no SAVE and a disabled form', async () => {
  await renderPool({pool: fullPool({poolType: 'SHAREABLE_NODE'}), viewOnly: true});

  expect(screen.queryByText('SAVE')).not.toBeInTheDocument();
  expect(screen.getByText('CLOSE')).toBeInTheDocument();
  expect(within(row('Pool name:')).getByRole('textbox')).toBeDisabled();
  expect(screen.getByRole('button', {name: 'Add schedule'})).toBeDisabled();
  // The two JSON fields ignore `readOnly`, so `disabled`/`viewOnly` are the only things
  // locking them for a viewer.
  await openAmiConfigurationTab();
  expect(within(row('AMI Configuration:')).getByRole('textbox')).toBeDisabled();
  await openLaunchConfigurationTab();
  expect(within(row('Launch configuration:')).getByRole('textbox')).toBeDisabled();
});

const mlBlockReservation = (nodePoolId) => ([
  {nodePoolId, reservationType: 'CAPACITY_BLOCK', instanceCount: 2, status: 'SCHEDULED'}
]);

test('a read-only viewer of an ML Block pool gets no SAVE and a disabled form', async () => {
  await renderPool({
    pool: reservationPool({id: 56}),
    viewOnly: true,
    allowedModes: ['DEFAULT', 'FUTURE_DATED', 'ML_BLOCK'],
    reservations: mlBlockReservation(56)
  });

  expect(within(row('Mode:')).getByText('ML Block')).toBeInTheDocument();
  expect(screen.queryByText('SAVE')).not.toBeInTheDocument();
  expect(screen.getByText('CLOSE')).toBeInTheDocument();
  expect(within(row('Pool name:')).getByRole('textbox')).toBeDisabled();
  await openAmiConfigurationTab();
  expect(within(row('AMI Configuration:')).getByRole('textbox')).toBeDisabled();
});

// The same save path as the other two modes, and the mode a refusal is likeliest in: a
// capacity block the provider can no longer honour.
test('a refused save on an ML Block pool keeps the dialog and reports the error', async () => {
  const onSave = fn(() => Promise.resolve('That capacity block is no longer available'));
  await renderPool({
    pool: reservationPool({id: 57}),
    onSave,
    allowedModes: ['DEFAULT', 'FUTURE_DATED', 'ML_BLOCK'],
    reservations: mlBlockReservation(57)
  });

  await click(screen.getByText('SAVE'));

  expect(onSave).toHaveBeenCalledTimes(1);
  expect(screen.getByText('That capacity block is no longer available')).toBeInTheDocument();
  expect(screen.getByText('SAVE')).toBeInTheDocument();
  expect(within(row('Mode:')).getByText('ML Block')).toBeInTheDocument();
});

// ML Block comes from a real caller's `allowedModes`; `EditHotNodePool`'s default omits it.

// Real timers throughout this section: antd 2's `Modal` leave animation leaks across a
// fake-timer teardown.
const mlBlockInstanceTypeInfo = {
  instanceType: 'p5.48xlarge', vCPU: 192, memoryInMiB: 2097152, gpuCount: 8, gpuDeviceName: 'H100'
};
const ML_BLOCK_SEARCH_TIMEOUT = ML_BLOCK_OFFERINGS_FETCH_DELAY_MS * 4;

function mlBlockOffering (overrides = {}) {
  return {
    offeringId: 'offering-1',
    instanceType: 'p5.48xlarge',
    instanceCount: 2,
    availabilityZone: 'us-east-1a',
    startDate: '2026-12-21 04:14:02.500',
    endDate: '2026-12-31 04:14:02.500',
    capacityDurationHours: 24,
    upfrontFeeAmount: 100,
    upfrontFeeCurrency: 'USD',
    ...overrides
  };
}

// Returns the `EditHotNodePool` instance via `wrappedInstance`, the only handle onto
// `commitmentStart`/`commitmentEnd` - no test drives the antd DatePicker.
async function renderMlBlockPool (props = {}, instanceTypesForCall, extraStores = {}) {
  const api = stubApi();
  const defaultInstanceTypesForCall = () => ({
    status: 'OK',
    payload: {
      'cluster.allowed.instance.types': [
        {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose'},
        {sku: 's2', name: 'p5.48xlarge', instanceFamily: 'GPU'}
      ],
      'cluster.allowed.instance.types.docker': [
        {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose'},
        {sku: 's2', name: 'p5.48xlarge', instanceFamily: 'GPU'},
        {sku: 's3', name: 'p4d.24xlarge', instanceFamily: 'GPU'}
      ],
      'cluster.allowed.price.types': ['SPOT', 'ON_DEMAND']
    }
  });
  // Replaces the default handler entirely: `stubApi` matches only the first-registered one.
  api.handle(/\/cluster\/instance\/allowed/, instanceTypesForCall || defaultInstanceTypesForCall);
  let wrapper;
  const {rerender} = renderWithStores(
    <EditHotNodePool
      ref={(r) => { wrapper = r; }}
      visible
      disabled={false}
      currentUserName="USER1"
      allowedModes={['DEFAULT', 'ML_BLOCK']}
      {...props}
    />,
    {...stores(), ...extraStores}
  );
  await waitFor(() => expect(api.calls.length).toBeGreaterThan(0));
  await flushPromises();
  // antd's Modal may still be clearing a previous test's portal node on a real timer.
  await waitFor(() => expect(screen.getAllByText('Mode:')).toHaveLength(1));
  return {api, instance: () => wrapper.wrappedInstance, rerender};
}

// Toggling `visible` false then true with no `pool` is a reopen, which
// `componentDidUpdate`'s visible-transition branch resets mode and region on.
async function reopenMlBlockDialog (rerender) {
  const closed = (
    <EditHotNodePool
      visible={false}
      disabled={false}
      currentUserName="USER1"
      allowedModes={['DEFAULT', 'ML_BLOCK']}
    />
  );
  const reopened = (
    <EditHotNodePool
      visible
      disabled={false}
      currentUserName="USER1"
      allowedModes={['DEFAULT', 'ML_BLOCK']}
    />
  );
  rerender(closed);
  rerender(reopened);
  await flushPromises();
  await waitFor(() => expect(screen.getAllByText('Mode:')).toHaveLength(1));
}

async function enterMlBlockMode () {
  await click(within(row('Mode:')).getByRole('combobox'));
  await click(screen.getByText('ML Block'));
}

// "Search in region" is the only editable region control in ML Block mode; `flushPromises`
// keeps the catalogue refetch it triggers from leaking past the test.
async function selectRegion (name) {
  await click(within(row('Search in region:')).getByRole('combobox'));
  await click(screen.getByText(name));
  await flushPromises();
}

function offeringsCalls (api) {
  return api.calls.filter(c => c.path === '/cluster/capacity-reservation/offerings');
}

test('entering ML Block mode fetches the capacity block catalogue for the selected region',
  async () => {
    const {api} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');

    await waitFor(() => expect(api.calls.some(c =>
      /capacity-reservation\/instance-types/.test(c.path) && /regionId=1/.test(c.path)
    )).toBe(true));
    // Settles the region change's own allowed-instance-types refetch.
    await flushPromises();
  });

test('the catalogue is requested once across two opens of the dialog, for the same region',
  async () => {
    const {api, rerender} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/role/loadAll', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    const catalogueCalls = () => api.calls.filter(c =>
      /capacity-reservation\/instance-types/.test(c.path) && /regionId=1/.test(c.path));
    await waitFor(() => expect(catalogueCalls()).toHaveLength(1));

    await reopenMlBlockDialog(rerender);
    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await flushPromises();

    expect(catalogueCalls()).toHaveLength(1);
  });

test('a failed catalogue fetch is retried on the next open, unlike a settled one',
  async () => {
    const {api, rerender} = await renderMlBlockPool();
    api.fail(/\/cluster\/capacity-reservation\/instance-types/, 'Region not supported');
    api.reply('/role/loadAll', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(screen.getByText('Region not supported')).toBeInTheDocument());
    const catalogueCalls = () => api.calls.filter(c =>
      /capacity-reservation\/instance-types/.test(c.path) && /regionId=1/.test(c.path));
    expect(catalogueCalls()).toHaveLength(1);

    await reopenMlBlockDialog(rerender);
    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(catalogueCalls()).toHaveLength(2));
  });

test('Retry fetches a failed catalogue again without leaving ML Block mode', async () => {
  const {api} = await renderMlBlockPool();
  let attempts = 0;
  api.handle(/\/cluster\/capacity-reservation\/instance-types/, () => {
    attempts += 1;
    return attempts === 1
      ? {status: 'ERROR', message: 'Temporary failure'}
      : {status: 'OK', payload: [mlBlockInstanceTypeInfo]};
  });

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await waitFor(() => expect(screen.getByText('Temporary failure')).toBeInTheDocument());
  expect(screen.getByRole('button', {name: 'Add instance type'})).toBeDisabled();

  await click(screen.getByRole('button', {name: 'Retry'}));

  await waitFor(() => expect(attempts).toBe(2));
  await waitFor(() => expect(screen.getByRole('button', {name: 'Add instance type'}))
    .not.toBeDisabled());
  expect(screen.queryByText('Temporary failure')).not.toBeInTheDocument();
});

test('a capacity block type missing from the allowed docker list is not offered', async () => {
  const {api} = await renderMlBlockPool();
  const notAllowed = {...mlBlockInstanceTypeInfo, instanceType: 'trn1.32xlarge'};
  api.reply(
    /\/cluster\/capacity-reservation\/instance-types/,
    [mlBlockInstanceTypeInfo, notAllowed]
  );

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await waitFor(() => expect(
    screen.getByRole('button', {name: 'Add instance type'})
  ).not.toBeDisabled());
  await click(screen.getByRole('button', {name: 'Add instance type'}));
  await click(within(mlBlockCandidateRow()).getByRole('combobox'));

  expect(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)))
    .toBeInTheDocument();
  expect(screen.queryByText(formatCapacityBlockInstanceType(notAllowed))).not.toBeInTheDocument();
});

test('an empty allowed docker list leaves nothing to add, and says so', async () => {
  const {api} = await renderMlBlockPool({}, () => ({
    status: 'OK',
    payload: {
      'cluster.allowed.instance.types': [],
      'cluster.allowed.instance.types.docker': [],
      'cluster.allowed.price.types': ['ON_DEMAND']
    }
  }));
  api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);

  await enterMlBlockMode();
  await selectRegion('eu-central-1');

  await waitFor(() => expect(
    screen.getByText('No capacity block instance type in this region is allowed for you')
  ).toBeInTheDocument());
  expect(screen.getByRole('button', {name: 'Add instance type'})).toBeDisabled();
});

test('a failed allowed-types request leaves the catalogue unfiltered for CREATE to check',
  async () => {
    const {api} = await renderMlBlockPool({}, () => ({status: 'ERROR', message: 'Timed out'}));
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());
    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));

    expect(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)))
      .toBeInTheDocument();
    expect(screen.queryByText('No capacity block instance type in this region is allowed for you'))
      .not.toBeInTheDocument();
  });

test('a limit that drops after rows were added is reported without another edit', async () => {
  const preferences = observable({capacityBlockOfferingCandidatesMaxCount: 5});
  const {api} = await renderMlBlockPool({}, undefined, {preferences});
  api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await waitFor(() => expect(
    screen.getByRole('button', {name: 'Add instance type'})
  ).not.toBeDisabled());
  await click(screen.getByRole('button', {name: 'Add instance type'}));
  await click(screen.getByRole('button', {name: 'Add instance type'}));

  await act(() => { preferences.capacityBlockOfferingCandidatesMaxCount = 1; });

  await waitFor(() => expect(screen.getByText('Specify at most 1 instance type'))
    .toBeInTheDocument());
  expect(screen.getByRole('button', {name: 'Add instance type'})).toBeDisabled();
});

test('Add instance type stops at the limit the preferences store reports', async () => {
  const {api} = await renderMlBlockPool({}, undefined, {
    preferences: observable({capacityBlockOfferingCandidatesMaxCount: 1})
  });
  api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await waitFor(() => expect(
    screen.getByRole('button', {name: 'Add instance type'})
  ).not.toBeDisabled());
  await click(screen.getByRole('button', {name: 'Add instance type'}));

  expect(screen.getByRole('button', {name: 'Add instance type'})).toBeDisabled();
});

test('a freshly added candidate row defaults its nodes count to 1', async () => {
  const {api} = await renderMlBlockPool();
  api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await waitFor(() => expect(
    screen.getByRole('button', {name: 'Add instance type'})
  ).not.toBeDisabled());

  await click(screen.getByRole('button', {name: 'Add instance type'}));

  expect(within(mlBlockCandidateRow()).getByRole('textbox')).toHaveValue('1');
});

// A freshly added row carries the default count, so it is one field - the instance type -
// short of complete, and picking a type alone is enough to search.
test('picking a type for a freshly added row searches with its default count of 1',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });
    const body = JSON.parse(offeringsCalls(api)[0].body);
    expect(body.candidates).toEqual([{instanceType: 'p5.48xlarge', instanceCount: 1}]);
  });

test(
  'adding a candidate and setting its count issues one search after the debounce, ' +
 'with the body helpers.js builds',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    const body = JSON.parse(offeringsCalls(api)[0].body);
    const expectedBody = buildCapacityBlockOfferingRequest({
      region: '1',
      commitmentStart: SEARCH_FROM,
      commitmentEnd: undefined,
      commitmentDurationDays: '1',
      mlBlockCandidates: [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 2}]
    });
    expect(body).toEqual(expectedBody);
  }
);

test('a second edit shortly after the first still issues one search, for its latest value',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    // Two edits back to back, well inside the debounce delay: each resets it, so only
    // the second is ever still pending when it finally elapses.
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '3');

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });
    const body = JSON.parse(offeringsCalls(api)[0].body);
    expect(body.candidates).toEqual([{instanceType: 'p5.48xlarge', instanceCount: 3}]);
  });

// Builds an ML Block pool through to a settled, selected offering.

// `api.handle()` with a mutable closure, not `api.reply()`, so a later test can swap the
// response via `setOfferingsResponse` - `stubApi` only ever matches the first handler.
async function renderMlBlockPoolWithOffering (props = {}) {
  const offering = mlBlockOffering();
  let offeringsResponse = [offering];
  const {api, instance} = await renderMlBlockPool(props);
  api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
  api.handle('/cluster/capacity-reservation/offerings', () => (
    {status: 'OK', payload: offeringsResponse}
  ));

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await waitFor(() => expect(
    screen.getByRole('button', {name: 'Add instance type'})
  ).not.toBeDisabled());

  await click(screen.getByRole('button', {name: 'Add instance type'}));
  await click(within(mlBlockCandidateRow()).getByRole('combobox'));
  await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
  await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');
  await change(within(row('Duration (days):')).getByRole('textbox'), '1');
  await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

  await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
    timeout: ML_BLOCK_SEARCH_TIMEOUT
  });
  await click(screen.getByText(new RegExp(offering.availabilityZone)));

  return {
    api,
    instance,
    offering,
    setOfferingsResponse: (value) => { offeringsResponse = value; }
  };
}

test('selecting an offering fills instanceType and count, enables CREATE',
  async () => {
    const offering = mlBlockOffering();
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', [offering]);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());
    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    expect(screen.getByRole('button', {name: 'CREATE'})).toBeDisabled();

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });
    await click(screen.getByText(new RegExp(offering.availabilityZone)));

    // The Configuration section's own Instance Type/Nodes count are hidden for a new ML Block
    // pool, so the offering's fill-in is read from state - `buildPoolPayload` reads it too.
    expect(instance().state.instanceType).toBe('p5.48xlarge');
    expect(instance().state.count).toBe(2);
    expect(screen.getByRole('button', {name: 'CREATE'})).not.toBeDisabled();
  });

test('a region change clears the candidates, the offerings and the selected instanceType/count',
  async () => {
    const {api, instance} = await renderMlBlockPoolWithOffering();
    const catalogueCallsBefore = api.calls
      .filter(c => /capacity-reservation\/instance-types/.test(c.path)).length;

    await selectRegion('westeurope');

    // The region's own catalogue refetch (regionId=2) is waited out so it cannot resolve
    // after the test unmounts.
    await waitFor(() => expect(
      api.calls.filter(c => /capacity-reservation\/instance-types/.test(c.path)).length
    ).toBeGreaterThan(catalogueCallsBefore));
    await flushPromises();

    expect(instance().state.mlBlockCandidates).toEqual([]);
    expect(instance().state.instanceType).toBeUndefined();
    expect(instance().state.count).toBeUndefined();
    expect(screen.getByRole('button', {name: 'CREATE'})).toBeDisabled();
    expect(instance().state.mlBlockOfferingId).toBeUndefined();
  });

// A value typed while Future dated must not survive into an ML Block payload: the control
// itself no longer offers "Search until" in this mode.
test('switching to ML Block clears a typed Search until', async () => {
  const {instance} = await renderMlBlockPool({allowedModes: ['FUTURE_DATED', 'ML_BLOCK']});
  expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();

  await act(() => instance().onChangeField('commitmentEnd', '2026-12-31'));
  expect(instance().state.commitmentEnd).toBe('2026-12-31');
  expect(instance().state.touched.commitmentEnd).toBe(true);

  await enterMlBlockMode();

  expect(instance().state.commitmentEnd).toBeUndefined();
  expect(instance().state.touched.commitmentEnd).toBe(false);
});

test(
  'a search that no longer contains the selected offering drops the selection and ' +
 'disables CREATE again',
  async () => {
    const {api, instance, setOfferingsResponse} = await renderMlBlockPoolWithOffering();
    expect(screen.getByRole('button', {name: 'CREATE'})).not.toBeDisabled();

    // The next search (the count edit below) finds nothing matching the offering
    // already picked.
    setOfferingsResponse([]);
    const callsBefore = offeringsCalls(api).length;
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '3');

    await waitFor(() => expect(offeringsCalls(api).length).toBeGreaterThan(callsBefore), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    expect(instance().state.instanceType).toBeUndefined();
    expect(instance().state.count).toBeUndefined();
    expect(screen.getByRole('button', {name: 'CREATE'})).toBeDisabled();
  }
);

test('a failed search shows its error and keeps the rest of the form usable', async () => {
  const {api, instance} = await renderMlBlockPool();
  api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
  api.fail('/cluster/capacity-reservation/offerings', 'The offering search failed');

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await waitFor(() => expect(
    screen.getByRole('button', {name: 'Add instance type'})
  ).not.toBeDisabled());
  await click(screen.getByRole('button', {name: 'Add instance type'}));
  await click(within(mlBlockCandidateRow()).getByRole('combobox'));
  await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
  await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');
  await change(within(row('Duration (days):')).getByRole('textbox'), '1');
  await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

  await waitFor(() => expect(
    screen.getByText('The offering search failed')
  ).toBeInTheDocument(), {timeout: ML_BLOCK_SEARCH_TIMEOUT});

  // The rest of the form stays usable: Pool name is still an ordinary, enabled input.
  await change(within(row('Pool name:')).getByRole('textbox'), 'still-usable');
  expect(within(row('Pool name:')).getByRole('textbox')).toHaveValue('still-usable');
  expect(screen.getByRole('button', {name: 'CREATE'})).toBeDisabled();
});

test('CREATE on a complete ML Block pool sends the capacity-block payload helpers.js builds',
  async () => {
    const offering = mlBlockOffering();
    const onSave = fn();
    const {api, instance} = await renderMlBlockPool({onSave});
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', [offering]);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await change(within(row('Pool name:')).getByRole('textbox'), 'ml-block-pool');
    await change(within(row('Disk:')).getByRole('textbox'), '50');
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });
    await click(screen.getByText(new RegExp(offering.availabilityZone)));

    await click(screen.getByRole('button', {name: 'CREATE'}));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload] = onSave.mock.calls[0];
    expect(payload.capacityReservationRequest).toEqual({
      reservationType: 'CAPACITY_BLOCK',
      capacityBlockOfferingId: offering.offeringId,
      availabilityZone: offering.availabilityZone,
      requestedStartDate: offering.startDate,
      requestedEndDate: offering.endDate,
      commitmentDuration: offering.capacityDurationHours * 3600
    });
    expect(payload.instanceType).toBe(offering.instanceType);
    expect(payload.count).toBe(offering.instanceCount);
  });

// `updateInstanceTypes`'s SPOT auto-correction must cover ML Block too: a response landing
// after a switch into it would otherwise pick SPOT, which the form cannot then fix.
test(
  'switching to ML Block before the allowed-types response settles never auto-selects Spot',
  async () => {
    const api = stubApi();
    let resolveAllowed;
    api.handle(/\/cluster\/instance\/allowed/, () => new Promise((resolve) => {
      resolveAllowed = () => resolve({status: 'OK', payload: instanceAllowedPayload});
    }));
    let wrapper;
    renderWithStores(
      <EditHotNodePool
        ref={(r) => { wrapper = r; }}
        visible
        disabled={false}
        currentUserName="USER1"
        allowedModes={['DEFAULT', 'ML_BLOCK']}
      />,
      stores()
    );
    await waitFor(() => expect(api.calls.length).toBeGreaterThan(0));
    // antd's Modal may still be clearing a previous test's portal node on a real timer.
    await waitFor(() => expect(screen.getAllByText('Mode:')).toHaveLength(1));

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('ML Block'));

    resolveAllowed();
    await flushPromises();

    expect(wrapper.wrappedInstance.state.spot).not.toBe('SPOT');
  }
);

// With no non-spot type to fall back to, the auto-correction falls back to
// `priceTypes[0]`, which here is SPOT itself.
test(
  'ML Block mode never auto-selects Spot even when the region offers nothing else',
  async () => {
    const api = stubApi();
    let resolveAllowed;
    api.handle(/\/cluster\/instance\/allowed/, () => new Promise((resolve) => {
      resolveAllowed = () => resolve({
        status: 'OK',
        payload: {
          'cluster.allowed.instance.types': [
            {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose'}
          ],
          'cluster.allowed.price.types': ['SPOT']
        }
      });
    }));
    let wrapper;
    renderWithStores(
      <EditHotNodePool
        ref={(r) => { wrapper = r; }}
        visible
        disabled={false}
        currentUserName="USER1"
        allowedModes={['DEFAULT', 'ML_BLOCK']}
      />,
      stores()
    );
    await waitFor(() => expect(api.calls.length).toBeGreaterThan(0));
    await waitFor(() => expect(screen.getAllByText('Mode:')).toHaveLength(1));

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('ML Block'));

    resolveAllowed();
    await flushPromises();

    expect(wrapper.wrappedInstance.state.spot).not.toBe('SPOT');
  }
);

// An allowed-types response can land after a selected offering already filled
// `instanceType`; the general allowed list must not blank that field.
test(
  'a late allowed-types response does not blank the instance type a selected offering filled',
  async () => {
    let holdNext = false;
    let resolveHeld;
    // The general list lacks the offering's type; the docker list, which ML Block filters by,
    // has it.
    const limitedAllowedPayload = {
      status: 'OK',
      payload: {
        'cluster.allowed.instance.types': [
          {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose'}
        ],
        'cluster.allowed.instance.types.docker': [
          {sku: 's2', name: 'p5.48xlarge', instanceFamily: 'GPU'}
        ],
        'cluster.allowed.price.types': ['SPOT', 'ON_DEMAND']
      }
    };
    const {api, instance} = await renderMlBlockPool({}, () => {
      if (holdNext) {
        return new Promise((resolve) => {
          resolveHeld = () => resolve(limitedAllowedPayload);
        });
      }
      return limitedAllowedPayload;
    });
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    const offering = mlBlockOffering();
    api.reply('/cluster/capacity-reservation/offerings', [offering]);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    // Fills the rest of the form, so `valid` below is answered by this field alone.
    await change(within(row('Pool name:')).getByRole('textbox'), 'ml-block-pool');
    await change(within(row('Disk:')).getByRole('textbox'), '50');

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });
    await click(screen.getByText(new RegExp(offering.availabilityZone)));
    expect(instance().state.instanceType).toBe('p5.48xlarge');

    // No user action refetches after a card click today; this guards the handler if one does.
    holdNext = true;
    await act(() => instance().setState({prevSpot: -1}));
    await waitFor(() => expect(resolveHeld).toBeDefined());
    resolveHeld();
    await flushPromises();

    expect(instance().state.mlBlockOfferingId).toBe(offering.offeringId);
    expect(instance().state.instanceType).toBe('p5.48xlarge');
    expect(instance().state.count).toBe(2);
    expect(instance().state.valid).toBe(true);
  }
);

// Scheduling a per-candidate search does not disarm an already-armed full refetch, so a row
// going incomplete inside that debounce could still be dispatched.
test(
  'clearing the only candidate inside a full refetch\'s debounce sends no empty search and ' +
  'does not settle that now-incomplete row',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    const {id} = instance().state.mlBlockCandidates[0];
    // Both land inside the same 500ms debounce: the duration change arms a full refetch
    // of this (still complete) row, then the very next edit clears its type.
    await act(() => instance().onChangeField('commitmentDurationDays', '2'));
    await act(() => instance().onChangeField(
      'mlBlockCandidates', {action: 'update', id, field: 'instanceType', value: undefined}
    ));

    await new Promise((resolve) => setTimeout(resolve, ML_BLOCK_OFFERINGS_FETCH_DELAY_MS * 4));

    expect(instance().state.mlBlockOfferingsByCandidate[id].searched).toBe(false);
    expect(offeringsCalls(api).every(c => JSON.parse(c.body).candidates.length > 0)).toBe(true);
  }
);

// React 15 does not batch a `setState` from a promise callback, so two separate calls would
// land a frame apart and draw per-row spinners during a full refetch.
test(
  'a full refetch settles its pending flag and the row data in the same update, not a ' +
  'frame apart',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    const setStateSpy = spyOn(instance(), 'setState');
    // The duration change re-arms a full refetch of the one existing candidate.
    await act(() => instance().onChangeField('commitmentDurationDays', '2'));
    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });
    await flushPromises();

    // A call that clears the flag but carries no row data is the extra frame to avoid.
    const flagOnlyUpdate = setStateSpy.mock.calls
      .map(([update]) => update)
      .find(update => update && update.mlBlockOfferingsFullRefetchPending === false &&
        !('mlBlockOfferingsByCandidate' in update));
    expect(flagOnlyUpdate).toBeUndefined();
    restoreMocks();
  }
);

// A complete candidate is not enough: without a searchable window and duration, the request
// body would carry a literal "Invalid date".
test(
  'clearing Search from with a complete candidate searches for nothing and leaves the ' +
  'row unsearched',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    const {id} = instance().state.mlBlockCandidates[0];
    const callsBefore = offeringsCalls(api).length;
    await act(() => instance().onChangeField('commitmentStart', undefined));

    await new Promise((resolve) => setTimeout(resolve, ML_BLOCK_SEARCH_TIMEOUT));

    expect(offeringsCalls(api).length).toBe(callsBefore);
    // Cleared to the unsearched state (no entry), not left errored or stuck pending.
    expect(instance().state.mlBlockOfferingsByCandidate[id]).toBeUndefined();
  }
);

test(
  'emptying Duration (days) with a complete candidate searches for nothing and leaves the ' +
  'row unsearched',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    const {id} = instance().state.mlBlockCandidates[0];
    const callsBefore = offeringsCalls(api).length;
    await change(within(row('Duration (days):')).getByRole('textbox'), '');

    await new Promise((resolve) => setTimeout(resolve, ML_BLOCK_SEARCH_TIMEOUT));

    expect(offeringsCalls(api).length).toBe(callsBefore);
    expect(instance().state.mlBlockOfferingsByCandidate[id]).toBeUndefined();
  }
);

test(
  'a window field cleared then given a valid value again searches once more',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    api.reply('/cluster/capacity-reservation/offerings', []);

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    await act(() => instance().onChangeField('commitmentStart', undefined));
    await new Promise((resolve) => setTimeout(resolve, ML_BLOCK_SEARCH_TIMEOUT));
    expect(offeringsCalls(api)).toHaveLength(1);

    await act(() => instance().onChangeField('commitmentStart', LATER_SEARCH_FROM));
    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    const {id} = instance().state.mlBlockCandidates[0];
    expect(instance().state.mlBlockOfferingsByCandidate[id].searched).toBe(true);
  }
);

// The selection must go at once: held until the next response, a debounce later, it leaves
// long enough for CREATE to buy an offering whose row was already deleted.
test(
  'deleting the row an offering was selected from clears the selection immediately, not ' +
 'only once the next search settles',
  async () => {
    const onSave = fn();
    const {instance} = await renderMlBlockPoolWithOffering({onSave});
    const [selectedCandidate] = instance().state.mlBlockCandidates;
    expect(instance().state.mlBlockOfferingId).toBeDefined();

    // A second, independently complete row, so removing the first still leaves a search
    // worth making rather than the empty-candidates branch.
    await act(() => instance().onChangeField('mlBlockCandidates', {action: 'add'}));
    const addedId = instance().state.mlBlockCandidates
      .find(c => c.id !== selectedCandidate.id).id;
    await act(() => instance().onChangeField(
      'mlBlockCandidates',
      {action: 'update', id: addedId, field: 'instanceType', value: 'p4d.24xlarge'}
    ));
    await act(() => instance().onChangeField(
      'mlBlockCandidates', {action: 'update', id: addedId, field: 'instanceCount', value: 1}
    ));

    await act(() => instance().onChangeField(
      'mlBlockCandidates', {action: 'remove', id: selectedCandidate.id}
    ));

    expect(instance().state.mlBlockOfferingId).toBeUndefined();
    expect(instance().state.instanceType).toBeUndefined();
    expect(instance().state.count).toBeUndefined();

    await click(screen.getByRole('button', {name: 'CREATE'}));
    expect(onSave).not.toHaveBeenCalled();
  }
);

// An `update` that leaves the complete candidates unchanged - a still-incomplete row staying
// incomplete - must not schedule a search.
test(
  'an edit that leaves the complete candidates unchanged does not fire a duplicate search',
  async () => {
    const {api, instance} = await renderMlBlockPoolWithOffering();
    const callsBefore = offeringsCalls(api).length;
    const selectedBefore = instance().state.mlBlockOfferingId;

    await act(() => instance().onChangeField('mlBlockCandidates', {action: 'add'}));
    const added = instance().state.mlBlockCandidates.find(c => c.instanceType === undefined);
    await act(() => instance().onChangeField(
      'mlBlockCandidates', {action: 'update', id: added.id, field: 'instanceCount', value: 3}
    ));

    await new Promise((resolve) => setTimeout(resolve, ML_BLOCK_SEARCH_TIMEOUT));

    expect(offeringsCalls(api).length).toBe(callsBefore);
    expect(instance().state.mlBlockOfferingId).toBe(selectedBefore);
  }
);

test('switching ML Block back to Default leaves a working Default form', async () => {
  const {api, instance} = await renderMlBlockPool();
  api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);

  await enterMlBlockMode();
  await selectRegion('eu-central-1');
  await click(within(row('Mode:')).getByRole('combobox'));
  await click(screen.getByText('Default'));
  await flushPromises();

  expect(screen.queryByText('Instance types:')).not.toBeInTheDocument();
  expect(screen.getByText('Autoscaled:')).toBeInTheDocument();
  expect(instance().state.mlBlockCandidates).toEqual([]);
  expect(instance().state.mlBlockOfferingId).toBeUndefined();
});

test(
  'leaving ML Block mode while a search is still in flight does not let its late ' +
 'response overwrite what Default mode filled in afterwards',
  async () => {
    const {api, instance} = await renderMlBlockPool();
    api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
    let resolveOfferings;
    // Held open rather than answered immediately, so the mode switch below genuinely
    // happens while the request is in flight, not already settled.
    api.handle('/cluster/capacity-reservation/offerings', () => new Promise((resolve) => {
      resolveOfferings = () => resolve({status: 'OK', payload: [mlBlockOffering()]});
    }));

    await enterMlBlockMode();
    await selectRegion('eu-central-1');
    await waitFor(() => expect(
      screen.getByRole('button', {name: 'Add instance type'})
    ).not.toBeDisabled());

    await click(screen.getByRole('button', {name: 'Add instance type'}));
    await click(within(mlBlockCandidateRow()).getByRole('combobox'));
    await click(screen.getByText(formatCapacityBlockInstanceType(mlBlockInstanceTypeInfo)));
    await change(within(mlBlockCandidateRow()).getByRole('textbox'), '2');
    await change(within(row('Duration (days):')).getByRole('textbox'), '1');
    await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

    await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
      timeout: ML_BLOCK_SEARCH_TIMEOUT
    });

    await click(within(row('Mode:')).getByRole('combobox'));
    await click(screen.getByText('Default'));
    await click(within(row('Instance Type:')).getByRole('combobox'));
    await click(screen.getByText('m5.xlarge'));
    await change(within(row('Nodes count:')).getByRole('textbox'), '3');

    resolveOfferings();
    await flushPromises();

    expect(within(row('Instance Type:')).getByText('m5.xlarge')).toBeInTheDocument();
    expect(within(row('Nodes count:')).getByRole('textbox')).toHaveValue('3');
  }
);

// Per-candidate fetching: the two staleness dimensions and the selection's safety rules,
// with candidates built through `onChangeField` directly.
describe('per-candidate offering search', () => {
  // Waits on nothing; callers wait for the request count they expect afterwards.
  async function addMlBlockCandidate (instance, instanceType, instanceCount) {
    const before = instance().state.mlBlockCandidates.map(c => c.id);
    await act(() => instance().onChangeField('mlBlockCandidates', {action: 'add'}));
    const {id} = instance().state.mlBlockCandidates.find(c => !before.includes(c.id));
    await act(() => instance().onChangeField(
      'mlBlockCandidates', {action: 'update', id, field: 'instanceType', value: instanceType}
    ));
    await act(() => instance().onChangeField(
      'mlBlockCandidates', {action: 'update', id, field: 'instanceCount', value: instanceCount}
    ));
    return id;
  }

  test(
    'a candidate that becomes incomplete does not hide "No offerings" for another, ' +
    'already-settled one',
    async () => {
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      api.reply('/cluster/capacity-reservation/offerings', []);

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      await waitFor(() => expect(screen.getByText('No offerings')).toBeInTheDocument());

      // Completed, then emptied back out, so its entry reads `searched: false` with no new
      // search run.
      const secondId = await addMlBlockCandidate(instance, 'p4d.24xlarge', 1);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      await act(() => instance().onChangeField(
        'mlBlockCandidates',
        {action: 'update', id: secondId, field: 'instanceType', value: undefined}
      ));

      expect(screen.getByText('No offerings')).toBeInTheDocument();
    }
  );

  test('editing one candidate searches only that candidate, carrying just its own type',
    async () => {
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      api.reply('/cluster/capacity-reservation/offerings', []);

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      const firstId = await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      await addMlBlockCandidate(instance, 'p4d.24xlarge', 1);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });

      await act(() => instance().onChangeField(
        'mlBlockCandidates', {action: 'update', id: firstId, field: 'instanceCount', value: 5}
      ));

      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(3), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      const body = JSON.parse(offeringsCalls(api)[2].body);
      expect(body.candidates).toEqual([{instanceType: 'p5.48xlarge', instanceCount: 5}]);
    });

  test('removing a candidate drops its entry without firing a new search', async () => {
    const {api, instance} = await renderMlBlockPoolWithOffering();
    const callsBefore = offeringsCalls(api).length;
    const [candidate] = instance().state.mlBlockCandidates;

    await act(() => instance().onChangeField(
      'mlBlockCandidates', {action: 'remove', id: candidate.id}
    ));

    await new Promise((resolve) => setTimeout(resolve, ML_BLOCK_SEARCH_TIMEOUT));

    expect(offeringsCalls(api).length).toBe(callsBefore);
    expect(instance().state.mlBlockCandidates).toEqual([]);
  });

  // Candidate ids are assigned `Math.max(...ids, 0) + 1`, so removing the only row and
  // adding a new one hands it back the same numeric id.
  test(
    'a stale response for a removed candidate cannot apply to a new one that reuses its id',
    async () => {
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      const resolvers = [];
      api.handle('/cluster/capacity-reservation/offerings', () => new Promise((resolve) => {
        resolvers.push(resolve);
      }));

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      const oldId = await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });

      // Removed before its own request resolves.
      await act(() => instance().onChangeField(
        'mlBlockCandidates', {action: 'remove', id: oldId}
      ));

      // The same instance type, deliberately: only the id-reuse guard, not `instanceType`
      // attribution, can keep the stale response out.
      const newId = await addMlBlockCandidate(instance, 'p5.48xlarge', 1);
      expect(newId).toBe(oldId);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      resolvers[0]({
        status: 'OK',
        payload: [mlBlockOffering({offeringId: 'stale', instanceType: 'p5.48xlarge'})]
      });
      await flushPromises();
      const entryFor = (id) => instance().state.mlBlockOfferingsByCandidate[id] || {};
      // Rejected: the new row's entry is still its own pending search's placeholder.
      expect(entryFor(newId).searched).toBe(false);
      expect(entryFor(newId).pending).toBe(true);
      expect((entryFor(newId).offerings || []).map(o => o.offeringId)).toEqual([]);

      // The new row's own response then lands and applies normally.
      resolvers[1]({
        status: 'OK',
        payload: [mlBlockOffering({offeringId: 'real', instanceType: 'p5.48xlarge'})]
      });
      await flushPromises();

      expect(entryFor(newId).offerings.map(o => o.offeringId)).toEqual(['real']);
    }
  );

  test('a window or duration change refetches every complete candidate in one request',
    async () => {
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      api.reply('/cluster/capacity-reservation/offerings', []);

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      await addMlBlockCandidate(instance, 'p4d.24xlarge', 1);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });

      await act(() => instance().onChangeField('commitmentDurationDays', '2'));

      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(3), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      const refetchBody = JSON.parse(offeringsCalls(api)[2].body);
      expect(refetchBody.candidates.map(c => c.instanceType).sort())
        .toEqual(['p4d.24xlarge', 'p5.48xlarge']);
    });

  test(
    'a response stamped with a since-superseded generation is dropped once the window moves on',
    async () => {
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      let resolveFirst;
      let requestCount = 0;
      // The first request is held open; every later one (the window-move's own refetch)
      // settles immediately, so it can resolve before the held-open first one does.
      api.handle('/cluster/capacity-reservation/offerings', () => {
        requestCount += 1;
        if (requestCount === 1) {
          return new Promise((resolve) => { resolveFirst = resolve; });
        }
        return {status: 'OK', payload: [mlBlockOffering({offeringId: 'after-window-move'})]};
      });

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      // The first search's request goes out and is held open.
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      const generationBefore = instance().mlBlockOfferingsGeneration;

      // The window moves on before that request resolves - a later search for the same
      // candidate is dispatched under the new generation, and it settles first.
      await act(() => instance().onChangeField('commitmentStart', LATER_SEARCH_FROM));
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      expect(instance().mlBlockOfferingsGeneration).toBeGreaterThan(generationBefore);

      const candidateId = instance().state.mlBlockCandidates[0].id;
      await waitFor(() => expect(
        instance().state.mlBlockOfferingsByCandidate[candidateId].offerings.map(o => o.offeringId)
      ).toEqual(['after-window-move']));

      // The stale first response, stamped with the generation from before the window
      // moved, lands last and must not overwrite what the later one already applied.
      resolveFirst({status: 'OK', payload: [mlBlockOffering({offeringId: 'before-window-move'})]});
      await flushPromises();

      expect(
        instance().state.mlBlockOfferingsByCandidate[candidateId].offerings.map(o => o.offeringId)
      ).toEqual(['after-window-move']);
    }
  );

  test(
    'a selection on one candidate survives a search on another, but not one on its own',
    async () => {
      const offeringA = mlBlockOffering({offeringId: 'offering-a', instanceType: 'p5.48xlarge'});
      const offeringB = mlBlockOffering({offeringId: 'offering-b', instanceType: 'p4d.24xlarge'});
      let offeringsResponse = [offeringA];
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      api.handle('/cluster/capacity-reservation/offerings', () => (
        {status: 'OK', payload: offeringsResponse}
      ));

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      const candidateAId = await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      await act(() => instance().onChangeField('mlBlockOffering', offeringA.offeringId));
      expect(instance().state.mlBlockOfferingId).toBe(offeringA.offeringId);

      // A second, independent candidate - its own search must not touch A's selection.
      offeringsResponse = [offeringB];
      await addMlBlockCandidate(instance, 'p4d.24xlarge', 1);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      expect(instance().state.mlBlockOfferingId).toBe(offeringA.offeringId);

      // A new search for the candidate that owns the selection clears it immediately,
      // not once that search's own response lands.
      await act(() => instance().onChangeField(
        'mlBlockCandidates', {action: 'update', id: candidateAId, field: 'instanceCount', value: 5}
      ));
      expect(instance().state.mlBlockOfferingId).toBeUndefined();
    }
  );

  test(
    'an individual edit to a row already covered by an in-flight full refetch wins ' +
    'over that refetch\'s own, now-stale data for the row - the full refetch still ' +
    'resolves normally for every other row',
    async () => {
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      const resolvers = [];
      api.handle('/cluster/capacity-reservation/offerings', () => new Promise((resolve) => {
        resolvers.push(resolve);
      }));

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      // Two candidates, each already settled.
      const firstId = await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      resolvers[0]({status: 'OK', payload: []});
      await flushPromises();
      const secondId = await addMlBlockCandidate(instance, 'p4d.24xlarge', 1);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      resolvers[1]({status: 'OK', payload: []});
      await flushPromises();

      // A duration change starts a full refetch of both, in one request, held open.
      await act(() => instance().onChangeField('commitmentDurationDays', '2'));
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(3), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      expect(instance().state.mlBlockOfferingsFullRefetchPending).toBe(true);

      // The first candidate is edited again before that refetch's response lands -
      // its own, later request is dispatched and resolves first.
      await act(() => instance().onChangeField(
        'mlBlockCandidates', {action: 'update', id: firstId, field: 'instanceCount', value: 9}
      ));
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(4), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      resolvers[3]({status: 'OK', payload: [mlBlockOffering({offeringId: 'fresh'})]});
      await flushPromises();
      const offeringIdsFor = (id) => instance().state.mlBlockOfferingsByCandidate[id]
        .offerings.map(o => o.offeringId);
      expect(offeringIdsFor(firstId)).toEqual(['fresh']);

      // The full refetch's own response lands last, carrying the first candidate's
      // now-superseded, stale data and the second's own, still-current data.
      resolvers[2]({
        status: 'OK',
        payload: [
          mlBlockOffering({offeringId: 'stale-for-first', instanceType: 'p5.48xlarge'}),
          mlBlockOffering({offeringId: 'still-current-for-second', instanceType: 'p4d.24xlarge'})
        ]
      });
      await flushPromises();

      // The first candidate keeps its own, more recent response - the full refetch's
      // stale one for it is dropped, not merged.
      expect(offeringIdsFor(firstId)).toEqual(['fresh']);
      // The second candidate was never superseded, so the full refetch's own data for
      // it applies normally.
      expect(offeringIdsFor(secondId)).toEqual(['still-current-for-second']);
      expect(instance().state.mlBlockOfferingsFullRefetchPending).toBe(false);
    }
  );

  // Changing a row's type mid-flight must drop that response, not mis-attribute it to the
  // new type or merely clear the pending flag.
  test(
    'changing a row\'s type while its own previous search is still in flight drops that ' +
    'search entirely, rather than settling the row under the new type',
    async () => {
      const {api, instance} = await renderMlBlockPool();
      api.reply(/\/cluster\/capacity-reservation\/instance-types/, [mlBlockInstanceTypeInfo]);
      const resolvers = [];
      api.handle('/cluster/capacity-reservation/offerings', () => new Promise((resolve) => {
        resolvers.push(resolve);
      }));

      await enterMlBlockMode();
      await selectRegion('eu-central-1');
      await waitFor(() => expect(
        screen.getByRole('button', {name: 'Add instance type'})
      ).not.toBeDisabled());
      await change(within(row('Duration (days):')).getByRole('textbox'), '1');
      await act(() => instance().onChangeField('commitmentStart', SEARCH_FROM));

      const id = await addMlBlockCandidate(instance, 'p5.48xlarge', 2);
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(1), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });

      // The type changes before that first search (for p5.48xlarge) resolves.
      await act(() => instance().onChangeField(
        'mlBlockCandidates', {action: 'update', id, field: 'instanceType', value: 'p4d.24xlarge'}
      ));
      await waitFor(() => expect(offeringsCalls(api)).toHaveLength(2), {
        timeout: ML_BLOCK_SEARCH_TIMEOUT
      });
      const secondBody = JSON.parse(offeringsCalls(api)[1].body);
      expect(secondBody.candidates).toEqual([{instanceType: 'p4d.24xlarge', instanceCount: 2}]);

      // The first search's response, for the type this row no longer holds, lands.
      resolvers[0]({
        status: 'OK',
        payload: [mlBlockOffering({offeringId: 'stale', instanceType: 'p5.48xlarge'})]
      });
      await flushPromises();
      const entry = () => instance().state.mlBlockOfferingsByCandidate[id];
      expect(entry().searched).toBe(false);
      expect(entry().pending).toBe(true);
      expect(entry().offerings).toEqual([]);

      // The second search's own response, for the type the row now holds, settles it.
      resolvers[1]({
        status: 'OK',
        payload: [mlBlockOffering({offeringId: 'real', instanceType: 'p4d.24xlarge'})]
      });
      await flushPromises();
      expect(entry().offerings.map(o => o.offeringId)).toEqual(['real']);
    }
  );
});
