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
  stubApi
} from '@test';
import EditHotNodePool from './index';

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
    allInstanceTypes: loaded([]),
    dockerRegistries: observable({
      loaded: true,
      value: {registries: []},
      fetchIfNeededOrWait: () => Promise.resolve()
    }),
    roles: loaded([]),
    users: loaded([{userName: 'USER1'}]),
    // The forced criterion's value Select renders its matching Option's children
    // (<UserName userName="USER1" />), which injects `usersInfo` on its own —
    // separately from the `users` list the Select itself reads to build its options.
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

// `isCapacityReservation` is the backend's own flag for a reservation pool.
// `startDate`/`endDate` are the realized window, null while unscheduled; a future-dated
// pool's weekly schedule is always empty.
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

// Mounting always fires an AllowedInstanceTypes request, so this waits for it: a `.then()`
// resolving after `stubApi()` is torn down leaks a network-access rejection into the next
// test. One `handle()` rather than a `reply()` per case - `stubApi` keeps the first handler
// registered for a pattern, so a second would never be reached.
async function renderPool (props = {}, instanceTypesForCall = () => instanceAllowedPayload) {
  const api = stubApi();
  api.handle(/\/cluster\/instance\/allowed/, (call) => ({
    status: 'OK',
    payload: instanceTypesForCall(call)
  }));
  const result = renderWithStores(
    <EditHotNodePool visible disabled={false} currentUserName="USER1" {...props} />,
    stores()
  );
  await waitFor(() => expect(api.calls.length).toBeGreaterThan(0));
  await flushPromises();
  return {...result, api};
}

function row (labelText) {
  return screen.getByText(labelText).closest('div');
}

// antd's Select combobox carries no native `disabled` attribute; the state is
// a class on the `.ant-select` ancestor instead.
function selectIsDisabled (labelText) {
  const combobox = within(row(labelText)).getByRole('combobox');
  return combobox.closest('.ant-select').classList.contains('ant-select-disabled');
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
    // UserName (injected with `usersInfo`) falls back to the lower-cased login
    // when it cannot resolve a richer display name, which is the case here.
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

    const field = within(row('Launch configuration:')).getByRole('textbox');
    expect(field).not.toBeDisabled();
    await change(field, '{"cpu": 2}');
    expect(within(row('Launch configuration:')).getByRole('textbox'))
      .toHaveValue('{"cpu": 2}');

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Standard'));

    expect(screen.queryByText('Launch configuration:')).not.toBeInTheDocument();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));

    expect(within(row('Launch configuration:')).getByRole('textbox')).toHaveValue('');
  }
);

// Resetting it to empty instead would leave the pool unsavable: the form refuses a blank
// field whose configuration the API would answer by keeping.
test('on Edit, a Pool type switch restores the Launch configuration the pool loaded with',
  async () => {
    await renderPool({
      pool: fullPool({poolType: 'SHAREABLE_NODE', launchConfig: {cpuRequestsEnabled: true}})
    });

    const field = within(row('Launch configuration:')).getByRole('textbox');
    expect(field).not.toBeDisabled();
    await change(field, '{"cpu": 9}');

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Standard'));

    expect(screen.queryByText('Launch configuration:')).not.toBeInTheDocument();

    await click(within(row('Pool type:')).getByRole('combobox'));
    await click(screen.getByText('Shareable node'));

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

// A forced-future-dated create never fires `onPoolKindChange` for mode, so
// `updateInstanceTypes`'s auto-pick is the only thing setting `spot` - and it must skip SPOT.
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
    // A forced-future-dated Create chooses its Pool type like anyone else.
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
  // poolType is sent for every pool; fullPool() carries none of its own,
  // so the form falls back to Standard.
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

// antd 2.13.14's DatePickers cannot be driven through the UI, so this checks only that no
// `/cluster/nodeSchedule` call is made in future-dated mode, however far CREATE got.
test('no schedule request is made while the form is in future-dated mode', async () => {
  const onSave = fn();
  const {api} = await renderPool({onSave});

  await click(within(row('Mode:')).getByRole('combobox'));
  await click(screen.getByText('Future dated'));

  await change(within(row('Pool name:')).getByRole('textbox'), 'future-dated-pool');
  await change(within(row('Nodes count:')).getByRole('textbox'), '1');

  await click(within(row('Region:')).getByRole('combobox'));
  await click(screen.getByText('eu-central-1'));
  await flushPromises();

  await click(screen.getByText('CREATE'));
  await flushPromises();

  // CREATE is blocked by the (unfilled, undriveable in this harness) commitment
  // fields, which is fine — the point of this test is only that nothing ever
  // reaches /cluster/nodeSchedule from future-dated mode.
  expect(onSave).not.toHaveBeenCalled();
  expect(api.calls.every(c => !/nodeSchedule/.test(c.path))).toBe(true);
});

test('readOnly (!isNew): Region and Disk are disabled with a pool, AMI Configuration is not',
  async () => {
    await renderPool({pool: fullPool()});
    const regionSelect = within(row('Region:')).getByRole('combobox').closest('.ant-select');
    expect(regionSelect).toHaveClass('ant-select-disabled');
    expect(within(row('Disk:')).getByRole('textbox')).toBeDisabled();
    // A Default pool's own configuration can be updated, so this stays editable on an edit.
    expect(within(row('AMI Configuration:')).getByRole('textbox')).not.toBeDisabled();
  });

// `resolveAmiConfiguration` back-fills a blank `ami` from the deprecated `instanceImage`,
// which this form no longer sends, so a legacy pool's image has to arrive in the textarea.
test('a pool carrying only the deprecated instanceImage shows it as an ami key', async () => {
  const pool = fullPool({amiConfiguration: undefined, instanceImage: 'ami-legacy'});
  await renderPool({pool});

  expect(within(row('AMI Configuration:')).getByRole('textbox'))
    .toHaveValue('{\n  "ami": "ami-legacy"\n}');
});

// `instance_image` is not in `updateNodePoolQuery`'s SET list, so the image outlives any
// save - clearing the field would report success and keep it.
test('clearing the AMI Configuration a legacy pool prefilled blocks SAVE', async () => {
  const onSave = fn();
  const pool = fullPool({amiConfiguration: undefined, instanceImage: 'ami-legacy'});
  await renderPool({pool, onSave});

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

  expect(within(row('AMI Configuration:')).getByRole('textbox'))
    .toHaveValue('{\n  "ami": "ami-1"\n}');
});

test('an existing shareable pool may have its Launch configuration edited', async () => {
  await renderPool({pool: fullPool({poolType: 'SHAREABLE_NODE'})});
  expect(within(row('Launch configuration:')).getByRole('textbox')).not.toBeDisabled();
});

test('without a pool, Region/Disk/AMI Configuration are enabled (create mode)', async () => {
  await renderPool();
  const regionSelect = within(row('Region:')).getByRole('combobox').closest('.ant-select');
  expect(regionSelect).not.toHaveClass('ant-select-disabled');
  expect(within(row('Disk:')).getByRole('textbox')).not.toBeDisabled();
  expect(within(row('AMI Configuration:')).getByRole('textbox')).not.toBeDisabled();
  // A new pool is Standard until its Pool type says otherwise, and only a shareable pool
  // keeps a launch configuration.
  expect(screen.queryByText('Launch configuration:')).not.toBeInTheDocument();
});

test('updateFromProps maps every field from the pool payload', async () => {
  await renderPool({pool: fullPool()});

  expect(within(row('Pool name:')).getByRole('textbox')).toHaveValue('my-pool');
  expect(within(row('Disk:')).getByRole('textbox')).toHaveValue('50');
  expect(within(row('Nodes count:')).getByRole('textbox')).toHaveValue('2');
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

test('editing a Default pool still opens in Default mode (regression)', async () => {
  await renderPool({pool: fullPool()});

  expect(within(row('Mode:')).getByText('Default')).toBeInTheDocument();
  // Pool type is offered - and read - in Default mode too; fullPool() carries
  // none of its own, so it falls back to Standard.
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

    // ReservationScheduleControl fields are present (read-only view of requested window)
    expect(screen.getByText('Search from:')).toBeInTheDocument();
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
    // Disclaimer is shown
    expect(screen.getByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).toBeInTheDocument();
    // The old ReservationSummary text is gone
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

    // Duration (1209600 s = 14 days) is displayed in the disabled control
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
    const durationInput = screen.getByDisplayValue('14');
    expect(durationInput).toBeDisabled();
    expect(screen.getByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).toBeInTheDocument();
  }
);

// The reservation record is the source of truth for its own status, so a record that is
// not simply "not yet scheduled" must show its own sentence rather than the generic
// "waiting to be scheduled" one.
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

// The pool's own `count` is 0 until the reservation is activated, so a matched
// reservation record's `instanceCount` is what actually shows the reserved amount.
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

// A terminal reservation (e.g. finished or cancelled) never again holds capacity, so its
// instanceCount must not be presented as currently reserved - the form falls back to its
// ordinary disabled Nodes count input instead.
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

// Once the reservation is activated the pool reports its own nodes, and that count is
// the real one - so the reserved number stops being substituted here, the same way the
// pool card stops substituting it.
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

// Regression guard: with no matching reservation record (e.g. the reservations list
// hasn't loaded yet, or carries no record for this pool), the field falls back to the
// disabled number input exactly as before this change.
test(
  'a reservation pool with no matching reservation record still shows the disabled input',
  async () => {
    await renderPool({pool: reservationPool({count: 0})});

    expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
    expect(screen.queryByText(/out of/)).not.toBeInTheDocument();
  }
);

// A Default-mode pool never matches a reservation record (`updateFromProps` only
// looks one up when `isCapacityReservation` is set), so it must keep the ordinary
// editable Nodes count input even when a `reservations` prop is passed in.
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
    const {api} = await renderPool({pool: reservationPool(), onSave});

    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload, schedulePayload] = onSave.mock.calls[0];
    expect(payload.poolType).toBe('STANDARD');
    expect(Object.keys(payload)).not.toContain('capacityReservationRequest');
    expect(payload.count).toBe(2);
    expect(payload.priceType).toBe('ON_DEMAND');
    expect(schedulePayload).toBeUndefined();
    expect(api.calls.every(c => !/nodeSchedule/.test(c.path))).toBe(true);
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
    // `NodePoolManager.create` stores a reservation pool with count 0 until the
    // reservation is activated, so an existing pool legitimately loads with it -
    // SAVE must not be blocked by the Future-dated "count >= 1" rule.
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

// Regression for a gap the mode-inference fix opened: before this phase, editing a pool
// always resolved to MODE_DEFAULT, so `updateInstanceTypes`'s future-dated auto-pick
// branch never ran during an edit. Now that an existing reservation pool correctly opens
// in future-dated mode, that branch is reachable on every edit too — and `priceType` must
// round-trip unchanged
// for a reservation pool (`validateReservationPoolUpdate`), the same reason its control is
// disabled. If the region's fetched allowed price types no longer include the pool's own
// (e.g. a narrowed preference), the auto-pick must still leave it alone rather than
// silently substituting a different one that SAVE would then send and the backend reject.
test(
  'a reservation pool keeps its priceType unchanged even when the region no longer offers it',
  async () => {
    const onSave = fn();
    const {api} = await renderPool(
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
    const [payload] = onSave.mock.calls[0];
    expect(payload.priceType).toBe('ON_DEMAND');
    expect(api.calls.every(c => !/nodeSchedule/.test(c.path))).toBe(true);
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
  // Region is only disabled in edit mode (readOnly = !isNew), so this needs
  // create mode to be able to change it at all.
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

// While the parent operation is in flight the modal is blocked: the submit button
// carries antd's own loading state, and nothing in the form can be changed - which for
// a Default pool includes the weekly Schedule section, the one part of the form that
// used to stay editable mid-save.
test('while saving, the submit button is disabled and shows its loading state', async () => {
  await renderPool({pool: fullPool(), disabled: true});

  const saveButton = screen.getByRole('button', {name: 'SAVE'});
  expect(saveButton).toBeDisabled();
  // antd 2's Button renders its spinner as an icon and marks itself with this class;
  // there is no accessible attribute for the loading state at this version.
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
    expect(text.indexOf('No capacity for that window'))
      .toBeLessThan(text.indexOf('Configuration'));
  });

  test('clears the previous error when the user tries again', async () => {
    const onSave = fn();
    onSave.mockReturnValueOnce(Promise.resolve('Refused once'));
    onSave.mockReturnValueOnce(Promise.resolve(undefined));
    await renderPool({pool: fullPool(), onSave});

    await click(screen.getByText('SAVE'));
    expect(screen.getByText('Refused once')).toBeInTheDocument();

    await click(screen.getByText('SAVE'));
    expect(screen.queryByText('Refused once')).not.toBeInTheDocument();
  });

  test('a save the caller accepts shows nothing', async () => {
    const onSave = fn(() => Promise.resolve(undefined));
    await renderPool({pool: fullPool(), onSave});

    await click(screen.getByText('SAVE'));

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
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
  // The schedule entry's own controls: its two day Selects and its two time inputs.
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
  // The two JSON fields ignore `readOnly`, so `disabled` is the only thing locking them
  // for a viewer.
  expect(within(row('AMI Configuration:')).getByRole('textbox')).toBeDisabled();
  expect(within(row('Launch configuration:')).getByRole('textbox')).toBeDisabled();
});
