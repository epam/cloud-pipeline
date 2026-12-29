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
  stubApi
} from '@test';
import EditHotNodePool from './index';
import {getValidationErrors, buildPoolPayload, buildSchedulePayload} from './helpers';
import {COMMITMENT_DATE_ONLY_FORMAT} from './constants';

// The backend's lead-time and duration rules are relative to "now", so fixtures use offsets.
const inDays = (days) => moment().add(days, 'days').format(COMMITMENT_DATE_ONLY_FORMAT);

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

// Matches what `EditHotNodePool`'s own state produces, client-only fields included.
function baseValues (overrides = {}) {
  return {
    disk: 50,
    instanceType: 'm5.xlarge',
    dockerImages: [{id: 1, image: 'library/image:1', removed: false}],
    schedule: [],
    count: 1,
    name: 'pool',
    region: 1,
    filters: undefined,
    autoscaled: false,
    minSize: undefined,
    maxSize: undefined,
    scaleDownThreshold: undefined,
    scaleUpThreshold: undefined,
    scaleStep: undefined,
    labels: [],
    mode: 'DEFAULT',
    poolType: 'STANDARD',
    commitmentStart: undefined,
    commitmentEnd: undefined,
    commitmentDurationDays: undefined,
    ...overrides
  };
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

describe('payload shape is closed (Default mode)', () => {
  it('buildPoolPayload exposes exactly the backend keys, poolType included and ' +
 'instanceImage gone', () => {
    const payload = buildPoolPayload(baseValues({
      mode: 'DEFAULT',
      poolType: 'SHAREABLE_NODE',
      commitmentStart: '2026-01-01 10:00:00.000',
      commitmentDurationDays: 14
    }));
    expect(Object.keys(payload).sort()).toEqual([
      'autoscaled',
      'count',
      'dockerImages',
      'filter',
      'instanceDisk',
      'instanceType',
      'kubeLabels',
      'maxSize',
      'minSize',
      'name',
      'poolType',
      'priceType',
      'regionId',
      'scaleDownThreshold',
      'scaleStep',
      'scaleUpThreshold'
    ].sort());
  });

  it('buildPoolPayload adds exactly two keys in future-dated mode', () => {
    const payload = buildPoolPayload(baseValues({
      mode: 'FUTURE_DATED',
      poolType: 'SHAREABLE_NODE',
      count: 1,
      commitmentStart: inDays(30),
      commitmentEnd: inDays(90),
      commitmentDurationDays: 14
    }));
    expect(Object.keys(payload).sort()).toEqual([
      'autoscaled',
      'capacityReservationRequest',
      'count',
      'dockerImages',
      'filter',
      'instanceDisk',
      'instanceType',
      'kubeLabels',
      'maxSize',
      'minSize',
      'name',
      'poolType',
      'priceType',
      'regionId',
      'scaleDownThreshold',
      'scaleStep',
      'scaleUpThreshold'
    ].sort());
  });

  it(
    'the Default-mode payload shape carries poolType too, and future-dated mode adds ' +
 'exactly capacityReservationRequest on top of that',
    () => {
      const defaultPayload = buildPoolPayload(baseValues({mode: 'DEFAULT'}));
      const futureDatedPayload = buildPoolPayload(baseValues({
        mode: 'FUTURE_DATED',
        poolType: 'STANDARD',
        count: 1,
        commitmentStart: inDays(30),
        commitmentEnd: inDays(90),
        commitmentDurationDays: 14
      }));

      const baseKeys = [
        'autoscaled',
        'count',
        'dockerImages',
        'filter',
        'instanceDisk',
        'instanceType',
        'kubeLabels',
        'maxSize',
        'minSize',
        'name',
        'poolType',
        'priceType',
        'regionId',
        'scaleDownThreshold',
        'scaleStep',
        'scaleUpThreshold'
      ].sort();

      expect(Object.keys(defaultPayload).sort()).toEqual(baseKeys);
      expect(Object.keys(futureDatedPayload).sort()).toEqual(
        [...baseKeys, 'capacityReservationRequest'].sort()
      );
      expect(futureDatedPayload.capacityReservationRequest.reservationType).toBe('FUTURE_DATED');
      ['mode', 'commitmentStart', 'commitmentEnd', 'commitmentDurationDays'].forEach((key) => {
        expect(Object.keys(futureDatedPayload)).not.toContain(key);
      });
    }
  );

  it('the two JSON fields are added only when they hold something', () => {
    const blank = buildPoolPayload(baseValues());
    expect(Object.keys(blank)).not.toContain('amiConfiguration');
    expect(Object.keys(blank)).not.toContain('launchConfig');

    const filled = buildPoolPayload(baseValues({
      poolType: 'SHAREABLE_NODE',
      amiConfiguration: '{"ami": "ami-1"}',
      launchConfig: '{"cpuRequestsEnabled": true}'
    }));
    expect(filled.amiConfiguration).toEqual({ami: 'ami-1'});
    expect(filled.launchConfig).toEqual({cpuRequestsEnabled: true});
  });

  it('buildSchedulePayload exposes exactly scheduleEntries and name', () => {
    const payload = buildSchedulePayload(baseValues({
      schedule: [{from: 'MONDAY', fromTime: '09:00:00', to: 'FRIDAY', toTime: '18:00:00'}],
      mode: 'DEFAULT',
      poolType: 'SHAREABLE_NODE',
      commitmentStart: '2026-01-01 10:00:00.000',
      commitmentDurationDays: 14
    }));
    expect(Object.keys(payload).sort()).toEqual(['name', 'scheduleEntries'].sort());
  });
});

describe('validation key set and result are unchanged in Default mode', () => {
  it('a minimal valid Default-mode values object is valid with every error undefined', () => {
    const {valid, errors} = getValidationErrors(baseValues());
    expect(valid).toBe(true);
    Object.keys(errors).forEach((key) => {
      expect(errors[key]).toBeUndefined();
    });
  });

  it('the new commitment errors are undefined in Default mode, whatever garbage they hold', () => {
    const {valid, errors} = getValidationErrors(baseValues({
      mode: 'DEFAULT',
      commitmentStart: 'tomorrow',
      commitmentDurationDays: -5
    }));
    expect(errors.commitmentStart).toBeUndefined();
    expect(errors.commitmentDurationDays).toBeUndefined();
    expect(valid).toBe(true);
  });

  it('still reports "Name is required"', () => {
    const {errors} = getValidationErrors(baseValues({name: undefined}));
    expect(errors.name).toBe('Name is required');
  });

  it('still reports "Region is required"', () => {
    const {errors} = getValidationErrors(baseValues({region: undefined}));
    expect(errors.region).toBe('Region is required');
  });

  it('still reports "Instance type is required"', () => {
    const {errors} = getValidationErrors(baseValues({instanceType: undefined}));
    expect(errors.instanceType).toBe('Instance type is required');
  });

  it('still reports the disk range message verbatim', () => {
    const {errors} = getValidationErrors(baseValues({disk: 14}));
    expect(errors.disk).toBe('Disk should be a positive integer (15...15360)');
  });

  it('still reports the count message verbatim', () => {
    const {errors} = getValidationErrors(baseValues({count: -1}));
    expect(errors.count).toBe('Count should be a positive value or zero (pool is disabled)');
  });
});

describe('rendered Default-mode control set is unchanged', () => {
  it('shows exactly the pre-existing controls plus the new Mode: and Pool type: rows', async () => {
    await renderPool();

    [
      'Mode:',
      // Pool type applies in every mode, Default included.
      'Pool type:',
      'Pool name:',
      'Autoscaled:',
      'Nodes count:',
      'Region:',
      'Price type:',
      'Instance Type:',
      'Disk:',
      'Add schedule',
      'Condition:',
      'Filters:',
      'Schedule',
      'Configuration',
      'Filters'
    ].forEach((text) => {
      expect(screen.getByText(text)).toBeInTheDocument();
    });
    expect(screen.getByText('CREATE')).toBeInTheDocument();
    expect(screen.getByText('CANCEL')).toBeInTheDocument();

    [
      'Search from:',
      'Duration (days):',
      'Search until:'
    ].forEach((text) => {
      expect(screen.queryByText(text)).not.toBeInTheDocument();
    });
  });
});

describe('edit-mode round trip is byte-identical', () => {
  it('SAVE produces the exact pool payload plus poolType, without the untouched ' +
 'amiConfiguration, and the exact pre-existing schedule payload', async () => {
    const onSave = fn();
    await renderPool({
      pool: fullPool({amiConfiguration: {ami: 'ami-1'}}),
      onSave
    });

    await click(screen.getByText('SAVE'));

    expect(onSave).toHaveBeenCalledTimes(1);
    const [payload, schedulePayload] = onSave.mock.calls[0];
    expect(payload).toEqual({
      count: 2,
      instanceDisk: 50,
      dockerImages: ['registry.com/group/image:1'],
      instanceType: 'm5.xlarge',
      name: 'my-pool',
      // Sent for every pool; `fullPool()` carries none, so the form falls back to Standard.
      poolType: 'STANDARD',
      priceType: 'SPOT',
      regionId: 1,
      // Not sent: the field was not touched, and `resolveAmiConfiguration` keeps the
      // stored value for an absent key.
      filter: {},
      autoscaled: false,
      minSize: undefined,
      maxSize: undefined,
      scaleDownThreshold: undefined,
      scaleUpThreshold: undefined,
      scaleStep: undefined,
      kubeLabels: {env: {value: 'prod', monitored: true}}
    });
    expect(schedulePayload).toEqual({
      scheduleEntries: [
        {from: 'MONDAY', fromTime: '09:00:00', to: 'FRIDAY', toTime: '18:00:00'}
      ],
      name: 'my-pool'
    });
    expect(schedulePayload.scheduleEntries.every(e => !('id' in e))).toBe(true);
  });
});

describe('no new required field in Default mode', () => {
  it('CREATE succeeds once only the pre-existing required fields are filled', async () => {
    const onSave = fn();
    const {api} = await renderPool({onSave});

    await change(within(row('Pool name:')).getByRole('textbox'), 'default-pool');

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
  });
});
