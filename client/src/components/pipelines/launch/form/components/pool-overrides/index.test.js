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
import {render, screen, click, waitFor, fn} from '@test';
import confirmPoolOverrides, {PoolOverridesList, POOL_OVERRIDES_TITLE} from './index';

const regions = [
  {id: 1, name: 'eu-central-1', provider: 'aws'},
  {id: 2, name: 'eu-west-1', provider: 'aws'}
];

const overrides = [
  {key: 'instanceType', from: 'c5.large', to: 'm5.xlarge'},
  {key: 'disk', from: '20', to: 50},
  {key: 'isSpot', from: 'true', to: 'false'},
  {key: 'cloudRegionId', from: '2', to: '1'}
];

function rowText (label) {
  return screen.getByText(`${label}:`).closest('tr').textContent;
}

describe('PoolOverridesList', () => {
  it('names each parameter with its current and its pool value', () => {
    render(<PoolOverridesList overrides={overrides} regions={regions} provider="aws" />);
    expect(rowText('Node type')).toBe('Node type:c5.largem5.xlarge');
    expect(rowText('Disk')).toBe('Disk:20 Gb50 Gb');
    expect(rowText('Price type')).toBe('Price type:SpotOn-demand');
    expect(rowText('Cloud Region')).toBe('Cloud Region:eu-west-1eu-central-1');
  });

  it('names the pool after its node type, in the faded text colour', () => {
    render(<PoolOverridesList overrides={overrides} pool={{id: 7, name: 'gpu-pool'}} />);
    expect(rowText('Node type')).toBe('Node type:c5.largem5.xlarge(gpu-pool)');
    expect(screen.getByText('(gpu-pool)')).toHaveClass('cp-text-not-important');
  });

  it('names the previous pool when the form had one', () => {
    render(
      <PoolOverridesList
        overrides={[overrides[0]]}
        pool={{id: 7, name: 'new-pool'}}
        previousPool={{id: 6, name: 'old-pool'}}
      />
    );
    expect(rowText('Node type')).toBe('Node type:c5.large(old-pool)m5.xlarge(new-pool)');
  });

  it('titles each pool name with its full name, which a narrow cell truncates', () => {
    render(
      <PoolOverridesList
        overrides={[overrides[0]]}
        pool={{id: 7, name: 'new-pool'}}
        previousPool={{id: 6, name: 'old-pool'}}
      />
    );
    expect(screen.getByText('(new-pool)')).toHaveAttribute('title', 'new-pool');
    expect(screen.getByText('(old-pool)')).toHaveAttribute('title', 'old-pool');
  });

  it('lists only the parameters it is given', () => {
    render(<PoolOverridesList overrides={[overrides[1]]} />);
    expect(screen.getAllByRole('row')).toHaveLength(1);
    expect(screen.queryByText('Node type:')).toBeNull();
  });

  it('says when the form has no value yet', () => {
    render(<PoolOverridesList overrides={[{key: 'disk', from: '', to: 50}]} />);
    expect(rowText('Disk')).toBe('Disk:not set50 Gb');
  });

  it('names the reschedule setting Enabled and Disabled', () => {
    render(<PoolOverridesList overrides={[{key: 'rescheduleRun', from: true, to: false}]} />);
    expect(rowText('Region reschedule')).toBe('Region reschedule:EnabledDisabled');
  });

  it('falls back to the region id for an unknown region', () => {
    render(<PoolOverridesList overrides={[overrides[3]]} regions={[]} />);
    expect(rowText('Cloud Region')).toBe('Cloud Region:21');
  });
});

describe('confirmPoolOverrides', () => {
  afterEach(() => {
    document.body.innerHTML = '';
  });

  it('accepts the pool settings', async () => {
    const onOk = fn();
    const onCancel = fn();
    confirmPoolOverrides({overrides, regions, onOk, onCancel});
    await waitFor(() => expect(screen.getByText(POOL_OVERRIDES_TITLE)).toBeInTheDocument());
    expect(screen.getByText('Disk:')).toBeInTheDocument();
    await click(screen.getByText('Accept').closest('button'));
    expect(onOk).toHaveBeenCalledTimes(1);
    expect(onCancel).not.toHaveBeenCalled();
  });

  it('cancels', async () => {
    const onOk = fn();
    const onCancel = fn();
    confirmPoolOverrides({overrides, regions, onOk, onCancel});
    await waitFor(() => expect(screen.getByText('Cancel')).toBeInTheDocument());
    await click(screen.getByText('Cancel').closest('button'));
    expect(onCancel).toHaveBeenCalledTimes(1);
    expect(onOk).not.toHaveBeenCalled();
  });
});
