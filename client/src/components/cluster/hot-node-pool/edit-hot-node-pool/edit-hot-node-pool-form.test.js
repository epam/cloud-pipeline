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

import React from 'react';
import {observable} from 'mobx';
import {renderWithStores, screen, within, click, change, hover, fn} from '@test';
import EditHotNodePoolForm from './edit-hot-node-pool-form';
import {MODE_DEFAULT, MODE_FUTURE_DATED} from './constants';
import {ML_BLOCK_DEVELOPMENT_MODE_ERROR} from '../../../../utils/ml-block-development-guard';

const loaded = (value) => observable({loaded: true, pending: false, value});

// AWSRegionTag reads `getRegion(id)`/`getRegionByUID(id)`, not just `.loaded`/`.value`.
function awsRegionsStore (regionsList) {
  return observable({
    loaded: true,
    pending: false,
    value: regionsList,
    getRegion: (id) => regionsList.find(r => r.id === id),
    getRegionByUID: (id) => regionsList.find(r => r.regionId === id)
  });
}

const regions = [
  {id: 1, name: 'eu-central-1', provider: 'aws'},
  {id: 2, name: 'westeurope', provider: 'azure'}
];

const instanceTypesList = [
  {sku: 's1', name: 'm5.xlarge', instanceFamily: 'General purpose', vcpu: 4, memory: 16},
  {sku: 's2', name: 'c5.xlarge', instanceFamily: 'Compute optimized', vcpu: 4, memory: 8}
];

function groupedInstanceTypes () {
  const families = [...new Set(instanceTypesList.map(i => i.instanceFamily))];
  return families.map(family => ({
    family,
    instances: instanceTypesList.filter(i => i.instanceFamily === family)
  }));
}

function noopOnChange () {
  return fn();
}

function baseValues (overrides = {}) {
  return {
    mode: MODE_DEFAULT,
    poolType: 'STANDARD',
    name: 'my-pool',
    autoscaled: false,
    count: 1,
    minSize: undefined,
    maxSize: undefined,
    scaleUpThreshold: undefined,
    scaleDownThreshold: undefined,
    scaleStep: undefined,
    region: 1,
    spot: 'SPOT',
    instanceType: 'm5.xlarge',
    disk: 50,
    dockerImages: [],
    labels: [],
    schedule: [],
    filters: undefined,
    commitmentEnd: undefined,
    ...overrides
  };
}

const emptyValidation = {};
const emptyTouched = {};

const stores = () => ({
  awsRegions: awsRegionsStore(regions),
  allInstanceTypes: loaded(instanceTypesList),
  dockerRegistries: observable({
    loaded: true,
    pending: false,
    value: {registries: []},
    fetchIfNeededOrWait: () => Promise.resolve()
  }),
  users: loaded([{userName: 'USER1'}]),
  pipelines: loaded([]),
  allConfigurations: loaded([])
});

function renderForm (props = {}) {
  return renderWithStores(
    <EditHotNodePoolForm
      values={baseValues()}
      validation={emptyValidation}
      touched={emptyTouched}
      disabled={false}
      readOnly={false}
      regions={regions}
      instanceTypes={groupedInstanceTypes()}
      allowedInstanceTypes={instanceTypesList}
      allowedInstanceTypesPending={false}
      priceTypes={[true, false]}
      currentProvider="aws"
      roles={{loaded: true, value: []}}
      onChange={noopOnChange()}
      {...props}
    />,
    stores()
  );
}

function row (labelText) {
  // The label's ancestor div is the formRow div, which also holds the control.
  return screen.getByText(labelText).closest('div');
}

// antd's Select has no native `disabled` attribute; the state is a class on `.ant-select`.
function selectIsDisabled (labelText) {
  const combobox = within(row(labelText)).getByRole('combobox');
  return combobox.closest('.ant-select').classList.contains('ant-select-disabled');
}

test('the Mode row renders and follows Pool name', () => {
  renderForm();
  const text = document.body.textContent;
  expect(text.indexOf('Pool name:')).toBeLessThan(text.indexOf('Mode:'));
});

test('readOnly disables the Mode select; readOnly=false does not', () => {
  renderForm({readOnly: true});
  expect(selectIsDisabled('Mode:')).toBe(true);
});

test('readOnly=false leaves the Mode select enabled', () => {
  renderForm({readOnly: false});
  expect(selectIsDisabled('Mode:')).toBe(false);
});

test(
  'allowedModes={["FUTURE_DATED"]} disables the Mode row, future-dated-only rows still ' +
  'render, and Pool type is not disabled by a single mode (regression)',
  () => {
    renderForm({
      allowedModes: ['FUTURE_DATED'],
      values: baseValues({mode: 'FUTURE_DATED'})
    });
    // Named rather than hidden, so the kind of pool is visible, with nothing to choose.
    expect(within(row('Mode:')).getByText('Future dated')).toBeInTheDocument();
    expect(selectIsDisabled('Mode:')).toBe(true);
    expect(screen.getByText('Pool type:')).toBeInTheDocument();
    // A single-mode caller still chooses its own Pool type.
    expect(selectIsDisabled('Pool type:')).toBe(false);
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
  }
);

test('allowedModes={["DEFAULT", "FUTURE_DATED"]} renders the Mode row', () => {
  renderForm({allowedModes: ['DEFAULT', 'FUTURE_DATED']});
  expect(screen.getByText('Mode:')).toBeInTheDocument();
});

test('choosing Future dated calls onChange with (\'mode\', \'FUTURE_DATED\')', async () => {
  const onChange = fn();
  renderForm({onChange});

  await click(within(row('Mode:')).getByRole('combobox'));
  await click(screen.getByText('Future dated'));

  expect(onChange).toHaveBeenCalledWith('mode', 'FUTURE_DATED');
});

test('Pool type row is present in Default mode too, and precedes Mode', () => {
  renderForm({values: baseValues({mode: 'DEFAULT'})});
  const text = document.body.textContent;
  expect(screen.getByText('Pool type:')).toBeInTheDocument();
  expect(text.indexOf('Pool type:')).toBeLessThan(text.indexOf('Mode:'));
});

test('Pool type row is present in future-dated mode, and precedes Mode', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'})});
  const text = document.body.textContent;
  expect(screen.getByText('Pool type:')).toBeInTheDocument();
  expect(text.indexOf('Pool type:')).toBeLessThan(text.indexOf('Mode:'));
});

test('Pool type is enabled with readOnly=false in Default mode', () => {
  renderForm({values: baseValues({mode: 'DEFAULT'}), readOnly: false});
  expect(selectIsDisabled('Pool type:')).toBe(false);
});

test('Pool type stays enabled with readOnly=true in Default mode', () => {
  renderForm({values: baseValues({mode: 'DEFAULT'}), readOnly: true});
  expect(selectIsDisabled('Pool type:')).toBe(false);
});

test('Pool type is enabled with readOnly=false in future-dated mode', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'}), readOnly: false});
  expect(selectIsDisabled('Pool type:')).toBe(false);
});

test('Pool type stays enabled with readOnly=true in future-dated mode', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'}), readOnly: true});
  expect(selectIsDisabled('Pool type:')).toBe(false);
});

test('Pool type is disabled for a viewer who may not write', () => {
  renderForm({values: baseValues({mode: 'DEFAULT'}), disabled: true});
  expect(selectIsDisabled('Pool type:')).toBe(true);
});

test('future-dated + Standard leaves the Filters section enabled', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED', poolType: 'STANDARD'})});
  expect(selectIsDisabled('Condition:')).toBe(false);
  expect(screen.getByRole('button', {name: 'Add filter'})).not.toBeDisabled();
});

test('future-dated + Shareable leaves the Filters section enabled', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED', poolType: 'SHAREABLE_NODE'})});
  expect(selectIsDisabled('Condition:')).toBe(false);
  expect(screen.getByRole('button', {name: 'Add filter'})).not.toBeDisabled();
});

test('DEFAULT mode regression: the Filters section stays enabled', () => {
  renderForm({values: baseValues({mode: 'DEFAULT'})});
  expect(selectIsDisabled('Condition:')).toBe(false);
  expect(screen.getByRole('button', {name: 'Add filter'})).not.toBeDisabled();
});

test('DEFAULT mode shows the weekly schedule UI, not the future-dated commitment window', () => {
  renderForm({values: baseValues({mode: 'DEFAULT'})});
  expect(screen.getByText('Add schedule')).toBeInTheDocument();
  expect(screen.queryByText('Duration (days):')).not.toBeInTheDocument();
});

test('future-dated mode shows the one-time commitment window, not the weekly schedule UI',
  () => {
    renderForm({values: baseValues({mode: 'FUTURE_DATED'})});
    expect(screen.getByText('Search from:')).toBeInTheDocument();
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
    expect(screen.getByText('Search until:')).toBeInTheDocument();
    expect(screen.queryByText('Add schedule')).not.toBeInTheDocument();
  });

test('future-dated mode renders Search from, Search until and Duration as three editable rows',
  () => {
    renderForm({
      values: baseValues({
        mode: 'FUTURE_DATED',
        commitmentStart: '2026-01-01',
        commitmentEnd: '2026-02-01',
        commitmentDurationDays: 14
      })
    });
    expect(screen.getByText('Search from:')).toBeInTheDocument();
    expect(screen.getByText('Search until:')).toBeInTheDocument();
    expect(screen.getByText('Duration (days):')).toBeInTheDocument();
    expect(
      within(row('Search until:')).getByRole('textbox').value
    ).toBe('2026-02-01');
  });

test('future-dated mode shows the commitment start error once touched', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED'}),
    validation: {commitmentStart: 'Search from date is required'},
    touched: {commitmentStart: true}
  });
  expect(screen.getByText('Search from date is required')).toBeInTheDocument();
});

test('future-dated mode shows the commitment end error once touched', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED'}),
    validation: {commitmentEnd: 'Search until date is required'},
    touched: {commitmentEnd: true}
  });
  expect(screen.getByText('Search until date is required')).toBeInTheDocument();
});

test('an existing reservation pool shows the window read-only instead of the editable controls',
  () => {
    renderForm({
      values: baseValues({mode: 'FUTURE_DATED'}),
      readOnly: true,
      isExistingReservation: true,
      reservationStartDate: '2026-03-01 10:00:00.000',
      reservationEndDate: '2026-04-01 10:00:00.000'
    });
    expect(screen.getByText('Reservation window:')).toBeInTheDocument();
    expect(screen.getByText('2026-03-01 10:00:00 – 2026-04-01 10:00:00')).toBeInTheDocument();
    expect(screen.queryByText('Search from:')).not.toBeInTheDocument();
    expect(screen.queryByText('Search until:')).not.toBeInTheDocument();
    expect(screen.queryByText('Duration (days):')).not.toBeInTheDocument();
  });

test('an existing reservation pool disables Nodes count and Price type', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED'}),
    readOnly: true,
    isExistingReservation: true,
    reservationStartDate: '2026-03-01 10:00:00.000',
    reservationEndDate: '2026-04-01 10:00:00.000'
  });
  expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
  expect(selectIsDisabled('Price type:')).toBe(true);
});

describe('disabledStartDate/disabledEndDate wiring (own helpers, not a second copy)', () => {
  test('a new future-dated pool\'s Search from calendar disables a day the validator refuses',
    async () => {
      renderForm({
        values: baseValues({mode: 'FUTURE_DATED'}),
        isExistingReservation: false
      });
      await click(within(row('Search from:')).getByRole('textbox'));
      expect(document.querySelectorAll('.ant-calendar-disabled-cell').length).toBeGreaterThan(0);
    });

  test('a new future-dated pool\'s Search until calendar disables a day the validator refuses',
    async () => {
      renderForm({
        values: baseValues({mode: 'FUTURE_DATED'}),
        isExistingReservation: false
      });
      await click(within(row('Search until:')).getByRole('textbox'));
      expect(document.querySelectorAll('.ant-calendar-disabled-cell').length).toBeGreaterThan(0);
    });

  // The read-only control is hardcoded `disabled`, which stops rc-calendar's own trigger from
  // opening a panel at all - there is nothing left for disabledStartDate/disabledEndDate to
  // apply to, which is why the form passes neither.
  test('an existing reservation\'s read-only window opens no calendar to disable', async () => {
    renderForm({
      values: baseValues({mode: 'FUTURE_DATED'}),
      readOnly: true,
      isExistingReservation: true,
      reservationRequestedStartDate: '2026-03-01 10:00:00.000',
      reservationRequestedEndDate: '2026-04-01 10:00:00.000'
    });
    await click(within(row('Search from:')).getByRole('textbox'));
    expect(document.querySelector('.ant-calendar')).not.toBeInTheDocument();
  });
});

test('a Default-mode edit leaves Nodes count editable (regression)', () => {
  renderForm({
    values: baseValues({mode: 'DEFAULT'}),
    readOnly: true,
    isExistingReservation: false
  });
  expect(within(row('Nodes count:')).getByRole('textbox')).not.toBeDisabled();
});

test('a Default-mode edit leaves Price type editable (regression)', () => {
  renderForm({
    values: baseValues({mode: 'DEFAULT'}),
    readOnly: false,
    isExistingReservation: false
  });
  expect(selectIsDisabled('Price type:')).toBe(false);
});

test('a new future-dated pool still renders the editable window', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED'}),
    isExistingReservation: false
  });
  expect(screen.getByText('Search from:')).toBeInTheDocument();
  expect(screen.getByText('Search until:')).toBeInTheDocument();
  expect(screen.getByText('Duration (days):')).toBeInTheDocument();
  expect(screen.queryByText('Reservation window:')).not.toBeInTheDocument();
});

test('a new future-dated pool disables Nodes count until an instance type is chosen', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED', instanceType: undefined}),
    isExistingReservation: false
  });
  expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
});

test('a new future-dated pool enables Nodes count once an instance type is chosen', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED', instanceType: 'm5.xlarge'}),
    isExistingReservation: false
  });
  expect(within(row('Nodes count:')).getByRole('textbox')).not.toBeDisabled();
});

test('Nodes count keeps the plain floor as its min, so the vCPU floor cannot clamp it', () => {
  // `rc-input-number` clamps its display to a raised `min` without firing `onChange`, which
  // would leave the box disagreeing with `count`. m5.xlarge's own floor would be 8.
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED', instanceType: 'm5.xlarge'}),
    isExistingReservation: false
  });
  expect(within(row('Nodes count:')).getByRole('textbox')).toHaveAttribute('min', '0');
});

test('the vCPU floor error renders in the Nodes count field\'s own error row', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED', instanceType: 'm5.large', count: 2}),
    validation: {count: '2 nodes of m5.large (2 vCPU) reserve 4 vCPU'},
    touched: {count: true}
  });
  expect(
    within(row('Nodes count:').parentNode)
      .getByText('2 nodes of m5.large (2 vCPU) reserve 4 vCPU')
  ).toBeInTheDocument();
});

test('no count error renders no message under Nodes count', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'})});
  expect(screen.queryByText(/reserve.*vCPU/)).not.toBeInTheDocument();
});

test('renders all three section headers', () => {
  renderForm();
  expect(screen.getByText('Schedule')).toBeInTheDocument();
  expect(screen.getByText('Configuration')).toBeInTheDocument();
  expect(screen.getByText('Filters')).toBeInTheDocument();
});

// The order is the whole point of the row group: a later edit to this JSX must not reshuffle it.
function labelPositions (labels) {
  const spans = Array.from(document.querySelectorAll('span'));
  return labels.map(l => spans.findIndex(span => span.textContent === l));
}

test('Configuration runs Autoscaled, Region, Instance Type, Nodes count, Price type', () => {
  renderForm();
  const positions = labelPositions([
    'Autoscaled:', 'Region:', 'Instance Type:', 'Nodes count:', 'Price type:', 'Disk:'
  ]);
  expect(positions).not.toContain(-1);
  expect(positions).toEqual([...positions].sort((a, b) => a - b));
});

test('a future-dated pool keeps that order with Autoscaled gone', () => {
  renderForm({
    allowedModes: ['FUTURE_DATED'],
    values: baseValues({mode: MODE_FUTURE_DATED, spot: 'ON_DEMAND'})
  });
  const positions = labelPositions([
    'Region:', 'Instance Type:', 'Nodes count:', 'Price type:', 'Disk:'
  ]);
  expect(positions).not.toContain(-1);
  expect(positions).toEqual([...positions].sort((a, b) => a - b));
});

test('when not autoscaled, Nodes count shows and the autoscale-only rows are absent', () => {
  renderForm({values: baseValues({autoscaled: false})});
  expect(screen.getByText('Nodes count:')).toBeInTheDocument();
  expect(screen.queryByText('Min Size:')).not.toBeInTheDocument();
  expect(screen.queryByText('Max Size:')).not.toBeInTheDocument();
  expect(screen.queryByText('Scale Up Threshold:')).not.toBeInTheDocument();
  expect(screen.queryByText('Scale Down Threshold:')).not.toBeInTheDocument();
  expect(screen.queryByText('Scale Step:')).not.toBeInTheDocument();
});

test('when autoscaled, the autoscale rows show, indented, in Min/Max/Up/Down/Step order', () => {
  renderForm({
    values: baseValues({
      autoscaled: true,
      minSize: 1,
      maxSize: 5,
      scaleUpThreshold: 80,
      scaleDownThreshold: 20,
      scaleStep: 2
    })
  });
  expect(screen.queryByText('Nodes count:')).not.toBeInTheDocument();

  const labels = [
    'Min Size:', 'Max Size:', 'Scale Up Threshold:', 'Scale Down Threshold:', 'Scale Step:'
  ];
  const positions = labels.map(l => Array.from(document.querySelectorAll('span'))
    .findIndex(span => span.textContent === l));
  expect(positions).toEqual([...positions].sort((a, b) => a - b));

  labels.forEach((label) => {
    const wrapper = screen.getByText(label).closest('div[style]');
    expect(wrapper).toHaveStyle({paddingLeft: '10px'});
  });
});

test('future-dated mode hides Autoscaled and keeps Nodes count', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'})});
  expect(screen.queryByText('Autoscaled:')).not.toBeInTheDocument();
  expect(screen.getByText('Nodes count:')).toBeInTheDocument();
});

test('future-dated mode with an inconsistent autoscaled=true still hides every scaling row',
  () => {
    renderForm({values: baseValues({mode: 'FUTURE_DATED', autoscaled: true})});
    expect(screen.queryByText('Min Size:')).not.toBeInTheDocument();
    expect(screen.queryByText('Max Size:')).not.toBeInTheDocument();
    expect(screen.queryByText('Scale Up Threshold:')).not.toBeInTheDocument();
    expect(screen.queryByText('Scale Down Threshold:')).not.toBeInTheDocument();
    expect(screen.queryByText('Scale Step:')).not.toBeInTheDocument();
  });

test('DEFAULT mode regression: autoscaled=true still shows the checkbox and all five rows', () => {
  renderForm({values: baseValues({mode: 'DEFAULT', autoscaled: true})});
  expect(screen.getByText('Autoscaled:')).toBeInTheDocument();
  expect(screen.getByText('Min Size:')).toBeInTheDocument();
  expect(screen.getByText('Max Size:')).toBeInTheDocument();
  expect(screen.getByText('Scale Up Threshold:')).toBeInTheDocument();
  expect(screen.getByText('Scale Down Threshold:')).toBeInTheDocument();
  expect(screen.getByText('Scale Step:')).toBeInTheDocument();
  expect(screen.queryByText('Nodes count:')).not.toBeInTheDocument();
});

test('readOnly disables Region/Price/Instance Type/Disk, not Pool name/Nodes count',
  () => {
    renderForm({readOnly: true});
    expect(selectIsDisabled('Region:')).toBe(true);
    expect(selectIsDisabled('Price type:')).toBe(true);
    expect(selectIsDisabled('Instance Type:')).toBe(true);
    expect(within(row('Disk:')).getByRole('textbox')).toBeDisabled();
    expect(within(row('Pool name:')).getByRole('textbox')).not.toBeDisabled();
    expect(within(row('Nodes count:')).getByRole('textbox')).not.toBeDisabled();
    expect(screen.queryByText('Add docker image')).not.toBeInTheDocument();
  });

// `disabled` is the parent's "a save is in flight" flag, so it blocks the whole form.
test('disabled disables every field and the docker, labels and schedule Add buttons', () => {
  renderForm({disabled: true});
  expect(within(row('Pool name:')).getByRole('textbox')).toBeDisabled();
  expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
  expect(selectIsDisabled('Region:')).toBe(true);
  expect(screen.getByText('Add node label').closest('button')).toBeDisabled();
  expect(screen.getByText('Add schedule').closest('button')).toBeDisabled();
});

test('allowedInstanceTypesPending disables Instance Type and Price type but not Region', () => {
  renderForm({allowedInstanceTypesPending: true});
  expect(selectIsDisabled('Instance Type:')).toBe(true);
  expect(selectIsDisabled('Price type:')).toBe(true);
  expect(selectIsDisabled('Region:')).toBe(false);
});

test('builds grouped region/instance options and provider-specific price type name', async () => {
  renderForm({
    values: baseValues({region: 2, spot: 'SPOT'}),
    currentProvider: 'azure'
  });

  await click(within(row('Region:')).getByRole('combobox'));
  expect(screen.getByText('eu-central-1')).toBeInTheDocument();
  expect(screen.getAllByText('westeurope').length).toBeGreaterThan(0);

  await click(within(row('Instance Type:')).getByRole('combobox'));
  expect(screen.getByText('General purpose')).toBeInTheDocument();
  expect(screen.getByText('Compute optimized')).toBeInTheDocument();

  await click(within(row('Price type:')).getByRole('combobox'));
  expect(screen.getAllByText('Low priority').length).toBeGreaterThan(0);
});

test('a group\'s instances are sorted by core count, not by catalogue order', async () => {
  const unsortedList = [
    {sku: 's1', name: 'm.large', instanceFamily: 'General purpose', vcpu: 8, memory: 32},
    {sku: 's2', name: 'z.large', instanceFamily: 'General purpose', vcpu: 2, memory: 8},
    {sku: 's3', name: 'a.large', instanceFamily: 'General purpose', vcpu: 4, memory: 16}
  ];
  renderForm({
    instanceTypes: [{family: 'General purpose', instances: unsortedList}],
    allowedInstanceTypes: unsortedList
  });

  await click(within(row('Instance Type:')).getByRole('combobox'));

  // Ascending by vcpu (z: 2, a: 4, m: 8) - neither the catalogue order nor alphabetical.
  const text = document.body.textContent;
  expect(text.indexOf('z.large')).toBeLessThan(text.indexOf('a.large'));
  expect(text.indexOf('a.large')).toBeLessThan(text.indexOf('m.large'));
});

test('future-dated mode locks Price type to On-demand and disables the control', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED', spot: 'ON_DEMAND'})});

  expect(selectIsDisabled('Price type:')).toBe(true);
  // `NodePoolValidator` rejects SPOT outright, so the control is disabled, not just filtered.
  expect(screen.getByText('On-demand')).toBeInTheDocument();
  expect(screen.queryByText('Spot')).not.toBeInTheDocument();
});

test('ML Block mode renders the ML Block section header instead of Schedule', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'})});
  // A heading query, not a text one: the Mode row's selected value also reads "ML Block".
  expect(screen.getByRole('heading', {name: 'ML Block'})).toBeInTheDocument();
  expect(screen.queryByText('Schedule')).not.toBeInTheDocument();
});

test('ML Block mode shows the one-time commitment window, not the weekly schedule UI', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'})});
  expect(screen.getByText('Search from:')).toBeInTheDocument();
  expect(screen.getByText('Duration (days):')).toBeInTheDocument();
  expect(screen.queryByText('Add schedule')).not.toBeInTheDocument();
});

// A capacity block search needs only a start to look from; the end limit finds nothing extra.
test('ML Block mode renders no Search until row', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'})});
  expect(screen.queryByText('Search until:')).not.toBeInTheDocument();
});

async function hoverHint (labelText) {
  await hover(within(row(labelText)).getByLabelText('Hint'));
}

test.each([
  ['Search from:', /no more than 8 weeks/],
  ['Duration (days):', /1 to 14 days, or 7-day steps/]
])('ML Block mode shows its own %s hint', async (label, text) => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'})});
  await hoverHint(label);
  expect(await screen.findByText(text)).toBeInTheDocument();
  expect(screen.queryByText(/Must be between 6 and 121 days/)).not.toBeInTheDocument();
  expect(screen.queryByText(/minimum 14/)).not.toBeInTheDocument();
});

test('Future dated mode keeps its own Search from hint', async () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'})});
  await hoverHint('Search from:');
  expect(await screen.findByText(/Must be between 6 and 121 days/)).toBeInTheDocument();
});

test('the Pool type hint says a Shareable node pool cannot be autoscaled', async () => {
  renderForm();
  await hoverHint('Pool type:');
  expect(await screen.findByText(/Such a pool cannot be autoscaled/)).toBeInTheDocument();
});

test('ML Block mode hides the Autoscaled checkbox', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'})});
  expect(screen.queryByText('Autoscaled:')).not.toBeInTheDocument();
});

test(
  'an existing ML Block reservation keeps Instance Type and Nodes count, disabled and ' +
  'filled from the offering',
  () => {
    renderForm({
      values: baseValues({mode: 'ML_BLOCK'}),
      readOnly: true,
      isExistingReservation: true,
      reservationStartDate: '2026-03-01 10:00:00.000',
      reservationEndDate: '2026-04-01 10:00:00.000'
    });
    expect(selectIsDisabled('Instance Type:')).toBe(true);
    expect(within(row('Nodes count:')).getByRole('textbox')).toBeDisabled();
  }
);

test('ML Block mode renders the candidates control under Duration (days)', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'})});
  const text = document.body.textContent;
  expect(text.indexOf('Duration (days):')).toBeLessThan(text.indexOf('Instance types:'));
  expect(screen.getByRole('button', {name: 'Add instance type'})).toBeInTheDocument();
});

test(
  'ML Block mode renders Search in region under Duration (days) and above the candidates',
  () => {
    renderForm({values: baseValues({mode: 'ML_BLOCK'})});
    const text = document.body.textContent;
    expect(text.indexOf('Duration (days):')).toBeLessThan(text.indexOf('Search in region:'));
    expect(text.indexOf('Search in region:')).toBeLessThan(text.indexOf('Instance types:'));
  }
);

test(
  'a new ML Block pool hides Configuration\'s Region, editable only through Search in region',
  () => {
    renderForm({values: baseValues({mode: 'ML_BLOCK'})});
    expect(screen.queryByText('Region:')).not.toBeInTheDocument();
    expect(selectIsDisabled('Search in region:')).toBe(false);
  }
);

test('changing Search in region calls onChange with (\'region\', value)', async () => {
  const onChange = fn();
  renderForm({onChange, values: baseValues({mode: 'ML_BLOCK', region: 1})});

  await click(within(row('Search in region:')).getByRole('combobox'));
  await click(screen.getByText('westeurope'));

  expect(onChange).toHaveBeenLastCalledWith('region', '2');
});

// SelectInput renders its error line as a sibling of the formRow, under a shared wrapper div.
function selectInputWrapper (labelText) {
  return screen.getByText(labelText).closest('div').parentElement;
}

test(
  'ML Block mode shows a region error once, under Search in region, not under the ' +
  'disabled Configuration Region',
  () => {
    renderForm({
      values: baseValues({mode: 'ML_BLOCK', region: undefined}),
      validation: {region: 'Region is required'},
      touched: {region: true}
    });
    expect(screen.getAllByText('Region is required')).toHaveLength(1);
    expect(within(selectInputWrapper('Search in region:')).getByText('Region is required'))
      .toBeInTheDocument();
  }
);

test('Default mode shows a region error once, under Configuration\'s Region', () => {
  renderForm({
    values: baseValues({mode: MODE_DEFAULT, region: undefined}),
    validation: {region: 'Region is required'},
    touched: {region: true}
  });
  expect(screen.getAllByText('Region is required')).toHaveLength(1);
  expect(within(selectInputWrapper('Region:')).getByText('Region is required'))
    .toBeInTheDocument();
});

test('Default mode has no Search in region and Region stays editable', () => {
  renderForm({values: baseValues({mode: MODE_DEFAULT})});
  expect(screen.queryByText('Search in region:')).not.toBeInTheDocument();
  expect(selectIsDisabled('Region:')).toBe(false);
});

test('Future dated mode has no Search in region and Region stays editable', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'})});
  expect(screen.queryByText('Search in region:')).not.toBeInTheDocument();
  expect(selectIsDisabled('Region:')).toBe(false);
});

// `validation.region` is never set for a loaded pool, so this does not exercise the
// `mlBlock && !isExistingReservation` condition directly.
test('an existing ML Block reservation pool has no Search in region and no region error',
  () => {
    renderForm({
      values: baseValues({mode: 'ML_BLOCK'}),
      readOnly: true,
      isExistingReservation: true,
      reservationStartDate: '2026-03-01 10:00:00.000',
      reservationEndDate: '2026-04-01 10:00:00.000'
    });
    expect(screen.queryByText('Search in region:')).not.toBeInTheDocument();
    expect(selectIsDisabled('Region:')).toBe(true);
    expect(screen.queryByText('Region is required')).not.toBeInTheDocument();
  });

test('an existing ML Block reservation locks Price type to On-demand and hides Spot', () => {
  renderForm({
    values: baseValues({mode: 'ML_BLOCK', spot: 'ON_DEMAND'}),
    readOnly: true,
    isExistingReservation: true,
    reservationStartDate: '2026-03-01 10:00:00.000',
    reservationEndDate: '2026-04-01 10:00:00.000'
  });
  expect(selectIsDisabled('Price type:')).toBe(true);
  expect(screen.getByText('On-demand')).toBeInTheDocument();
  expect(screen.queryByText('Spot')).not.toBeInTheDocument();
});

function configurationFieldLabels () {
  return ['Nodes count:', 'Region:', 'Price type:', 'Instance Type:'];
}

// A new ML Block pool buys an offering that sets all four; an existing one has no offering
// card on screen, so these are its only place to see them.
test('a new ML Block pool hides Nodes count, Region, Price type and Instance Type', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'})});
  configurationFieldLabels().forEach((label) => {
    expect(screen.queryByText(label)).not.toBeInTheDocument();
  });
});

test('Default mode keeps Nodes count, Region, Price type and Instance Type', () => {
  renderForm({values: baseValues({mode: MODE_DEFAULT})});
  configurationFieldLabels().forEach((label) => {
    expect(screen.getByText(label)).toBeInTheDocument();
  });
});

test('Future dated mode keeps Nodes count, Region, Price type and Instance Type', () => {
  renderForm({values: baseValues({mode: 'FUTURE_DATED'})});
  configurationFieldLabels().forEach((label) => {
    expect(screen.getByText(label)).toBeInTheDocument();
  });
});

test('an existing ML Block pool keeps Nodes count, Region, Price type and Instance Type',
  () => {
    renderForm({
      values: baseValues({mode: 'ML_BLOCK'}),
      readOnly: true,
      isExistingReservation: true,
      reservationStartDate: '2026-03-01 10:00:00.000',
      reservationEndDate: '2026-04-01 10:00:00.000'
    });
    configurationFieldLabels().forEach((label) => {
      expect(screen.getByText(label)).toBeInTheDocument();
    });
  });

test('Add instance type calls onChange with an add action for mlBlockCandidates', async () => {
  const onChange = fn();
  renderForm({onChange, values: baseValues({mode: 'ML_BLOCK'})});

  await click(screen.getByRole('button', {name: 'Add instance type'}));

  expect(onChange).toHaveBeenLastCalledWith('mlBlockCandidates', {action: 'add'});
});

test('selecting an offering calls onChange with (\'mlBlockOffering\', offeringId)', async () => {
  const onChange = fn();
  renderForm({
    onChange,
    values: baseValues({
      mode: 'ML_BLOCK',
      mlBlockCandidates: [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 4}]
    }),
    mlBlockOfferingsByCandidate: {
      1: {
        offerings: [{
          offeringId: 'o-1',
          instanceType: 'p5.48xlarge',
          instanceCount: 4,
          availabilityZone: 'eu-central-1a',
          startDate: '2026-12-21 04:14:02.500',
          endDate: '2026-12-31 04:14:02.500'
        }],
        pending: false,
        error: undefined,
        searched: true
      }
    }
  });

  await click(screen.getByRole('button', {name: /p5\.48xlarge/}));

  expect(onChange).toHaveBeenLastCalledWith('mlBlockOffering', 'o-1');
});

test('ML Block mode shows the "Select one of the offerings" error once touched', () => {
  renderForm({
    values: baseValues({mode: 'ML_BLOCK'}),
    validation: {mlBlockOffering: 'Select one of the offerings'},
    touched: {mlBlockOffering: true}
  });
  expect(screen.getByText('Select one of the offerings')).toBeInTheDocument();
});

const mlBlockDurationErrorMessage =
  'Duration must be 1 to 14 days, or a 7-day step up to 182 days.';

test('an invalid ML Block duration shows both suggestion links in the field\'s error row', () => {
  renderForm({
    values: baseValues({mode: 'ML_BLOCK', commitmentDurationDays: 16}),
    validation: {commitmentDurationDays: mlBlockDurationErrorMessage},
    touched: {commitmentDurationDays: true}
  });
  expect(screen.getByText(mlBlockDurationErrorMessage)).toBeInTheDocument();
  expect(screen.getByText('Set it to 14')).toBeInTheDocument();
  expect(screen.getByText('Set it to 21')).toBeInTheDocument();
});

test('clicking the second suggestion link calls onChange with that value', async () => {
  const onChange = fn();
  renderForm({
    onChange,
    values: baseValues({mode: 'ML_BLOCK', commitmentDurationDays: 16}),
    validation: {commitmentDurationDays: mlBlockDurationErrorMessage},
    touched: {commitmentDurationDays: true}
  });

  await click(screen.getByText('Set it to 21'));

  expect(onChange).toHaveBeenLastCalledWith('commitmentDurationDays', 21);
});

test('a valid ML Block duration shows no duration error', () => {
  renderForm({
    values: baseValues({mode: 'ML_BLOCK', commitmentDurationDays: 14}),
    validation: {},
    touched: {commitmentDurationDays: true}
  });
  expect(screen.queryByText(mlBlockDurationErrorMessage)).not.toBeInTheDocument();
});

test('an untouched invalid ML Block duration shows nothing yet', () => {
  renderForm({
    values: baseValues({mode: 'ML_BLOCK', commitmentDurationDays: 16}),
    validation: {commitmentDurationDays: mlBlockDurationErrorMessage}
  });
  expect(screen.queryByText(mlBlockDurationErrorMessage)).not.toBeInTheDocument();
  expect(screen.queryByText('Set it to 21')).not.toBeInTheDocument();
});

test('future-dated mode shows the duration error with no suggestion links', () => {
  renderForm({
    values: baseValues({mode: 'FUTURE_DATED', commitmentDurationDays: 16}),
    validation: {commitmentDurationDays: mlBlockDurationErrorMessage},
    touched: {commitmentDurationDays: true}
  });
  expect(screen.getByText(mlBlockDurationErrorMessage)).toBeInTheDocument();
  expect(screen.queryByText('Set it to 21')).not.toBeInTheDocument();
});

test('ML Block mode shows the development guard alert when creation is disabled', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'}), mlBlockCreationDisabledInDevelopment: true});
  expect(screen.getByText(ML_BLOCK_DEVELOPMENT_MODE_ERROR)).toBeInTheDocument();
});

test('ML Block mode has no development guard alert once creation is enabled', () => {
  renderForm({values: baseValues({mode: 'ML_BLOCK'}), mlBlockCreationDisabledInDevelopment: false});
  expect(screen.queryByText(ML_BLOCK_DEVELOPMENT_MODE_ERROR)).not.toBeInTheDocument();
});

test.each([
  ['Default', MODE_DEFAULT],
  ['Future dated', MODE_FUTURE_DATED]
])('%s mode has no development guard alert, even with creation disabled', (name, mode) => {
  renderForm({values: baseValues({mode}), mlBlockCreationDisabledInDevelopment: true});
  expect(screen.queryByText(ML_BLOCK_DEVELOPMENT_MODE_ERROR)).not.toBeInTheDocument();
});

test('an existing ML Block reservation pool has no development guard alert', () => {
  renderForm({
    values: baseValues({mode: 'ML_BLOCK'}),
    mlBlockCreationDisabledInDevelopment: true,
    isExistingReservation: true,
    reservationStartDate: '2026-03-01 10:00:00.000',
    reservationEndDate: '2026-04-01 10:00:00.000'
  });
  expect(screen.queryByText(ML_BLOCK_DEVELOPMENT_MODE_ERROR)).not.toBeInTheDocument();
});

test('DEFAULT mode still offers both price types', async () => {
  renderForm({values: baseValues({mode: 'DEFAULT', spot: 'ON_DEMAND'})});

  await click(within(row('Price type:')).getByRole('combobox'));

  expect(screen.getByText('Spot')).toBeInTheDocument();
  expect(screen.getAllByText('On-demand').length).toBeGreaterThan(0);
});

test('wires Pool name and Disk to onChange, keyed by field name', async () => {
  const onChange = fn();
  renderForm({onChange});

  await change(within(row('Pool name:')).getByRole('textbox'), 'renamed');
  expect(onChange).toHaveBeenLastCalledWith('name', 'renamed');

  await change(within(row('Disk:')).getByRole('textbox'), '60');
  expect(onChange).toHaveBeenLastCalledWith('disk', 60);
});

test('clicking Autoscaled calls onChange with the plain boolean', async () => {
  const onChange = fn();
  renderForm({onChange});

  await click(within(row('Autoscaled:')).getByRole('checkbox'));

  expect(onChange).toHaveBeenLastCalledWith('autoscaled', true);
});

test('a Shareable node pool disables an unticked Autoscaled', () => {
  renderForm({values: {...baseValues(), poolType: 'SHAREABLE_NODE', autoscaled: false}});

  expect(within(row('Autoscaled:')).getByRole('checkbox')).toBeDisabled();
});

test('a Shareable node pool stored autoscaled keeps the checkbox enabled to untick it', () => {
  renderForm({values: {...baseValues(), poolType: 'SHAREABLE_NODE', autoscaled: true}});

  expect(within(row('Autoscaled:')).getByRole('checkbox')).toBeEnabled();
});

test('Add docker image calls onChange with an add action', async () => {
  const onChange = fn();
  renderForm({onChange});

  await click(screen.getByRole('button', {name: 'Add docker image'}));

  expect(onChange).toHaveBeenLastCalledWith('dockerImages', {action: 'add'});
});

test('removing a docker image calls onChange with a remove action and its id', async () => {
  const onChange = fn();
  renderForm({
    onChange,
    values: baseValues({
      dockerImages: [{id: 7, image: 'registry.com/group/image:1', removed: false}]
    })
  });

  await click(screen.getAllByRole('button', {name: ''})[0]);

  expect(onChange).toHaveBeenLastCalledWith('dockerImages', {action: 'remove', id: 7});
});

test('Add schedule calls onChange with an add action', async () => {
  const onChange = fn();
  renderForm({onChange});

  await click(screen.getByRole('button', {name: 'Add schedule'}));

  expect(onChange).toHaveBeenLastCalledWith('schedule', {action: 'add'});
});

test('removing a schedule entry calls onChange with a remove action and its id', async () => {
  const onChange = fn();
  const entry = {id: 3, from: 'MONDAY', fromTime: '09:00:00', to: 'FRIDAY', toTime: '18:00:00'};
  renderForm({onChange, values: baseValues({schedule: [entry]})});

  await click(screen.getAllByRole('button', {name: ''})[0]);

  expect(onChange).toHaveBeenLastCalledWith('schedule', {action: 'remove', id: 3});
});

test('Add node label calls onChange with an add action', async () => {
  const onChange = fn();
  renderForm({onChange});

  await click(screen.getByText('Add node label'));

  expect(onChange).toHaveBeenLastCalledWith('labels', {action: 'add'});
});

test('removing a label calls onChange with a remove action and its key', async () => {
  const onChange = fn();
  const label = {key: 'a', name: 'env', value: 'prod', monitored: true};
  renderForm({onChange, values: baseValues({labels: [label]})});

  await click(screen.getAllByRole('button', {name: ''})[0]);

  expect(onChange).toHaveBeenLastCalledWith('labels', {action: 'remove', key: 'a'});
});

test('editing a label name calls onChange with an update action for the name field', async () => {
  const onChange = fn();
  const label = {key: 'a', name: 'env', value: 'prod', monitored: true};
  renderForm({onChange, values: baseValues({labels: [label]})});

  const nameInput = screen.getAllByRole('textbox').find(i => i.value === 'env');
  await change(nameInput, 'renamed');

  expect(onChange).toHaveBeenLastCalledWith(
    'labels',
    {action: 'update', key: 'a', field: 'name', value: 'renamed'}
  );
});

test('toggling a label\'s Monitored checkbox calls onChange with an update action', async () => {
  const onChange = fn();
  const label = {key: 'a', name: 'env', value: 'prod', monitored: true};
  renderForm({onChange, values: baseValues({labels: [label]})});

  await click(screen.getByLabelText('Monitored'));

  expect(onChange).toHaveBeenLastCalledWith(
    'labels',
    {action: 'update', key: 'a', field: 'monitored', value: false}
  );
});
