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
  getPoolDiskLimitError,
  getPoolOverrides,
  getPoolSelection,
  getPoolSettings
} from './pool-overrides';

const pool = {
  id: 7,
  instanceType: 'm5.xlarge',
  instanceDisk: 50,
  priceType: 'ON_DEMAND',
  regionId: 1
};

const matchingForm = {
  instanceType: 'm5.xlarge',
  disk: '50',
  isSpot: 'false',
  cloudRegionId: '1'
};

describe('getPoolSettings', () => {
  it('maps a pool to the form fields', () => {
    expect(getPoolSettings(pool)).toEqual({
      instanceType: 'm5.xlarge',
      disk: 50,
      isSpot: 'false',
      cloudRegionId: '1'
    });
  });

  it('maps a spot pool to a spot price type, in any case', () => {
    expect(getPoolSettings({...pool, priceType: 'SPOT'}).isSpot).toBe('true');
    expect(getPoolSettings({...pool, priceType: 'spot'}).isSpot).toBe('true');
  });

  it('leaves out what the pool does not carry', () => {
    expect(getPoolSettings({id: 1})).toEqual({});
    expect(getPoolSettings({...pool, instanceDisk: 0}).disk).toBeUndefined();
    expect(getPoolSettings(undefined)).toEqual({});
  });
});

describe('getPoolOverrides', () => {
  it('is empty when the form already holds the pool settings', () => {
    expect(getPoolOverrides(pool, matchingForm)).toEqual([]);
  });

  it('compares the disk as a number', () => {
    expect(getPoolOverrides(pool, {...matchingForm, disk: '50.0'})).toEqual([]);
    expect(getPoolOverrides(pool, {...matchingForm, disk: 50})).toEqual([]);
  });

  it('lists every setting that differs, in a fixed order', () => {
    const form = {
      instanceType: 'c5.large',
      disk: '20',
      isSpot: 'true',
      cloudRegionId: '2'
    };
    expect(getPoolOverrides(pool, form)).toEqual([
      {key: 'instanceType', from: 'c5.large', to: 'm5.xlarge'},
      {key: 'disk', from: '20', to: 50},
      {key: 'isSpot', from: 'true', to: 'false'},
      {key: 'cloudRegionId', from: '2', to: '1'}
    ]);
  });

  it('lists a setting the form has no value for', () => {
    expect(getPoolOverrides(pool, {...matchingForm, disk: ''}))
      .toEqual([{key: 'disk', from: '', to: 50}]);
    expect(getPoolOverrides(pool, {})).toHaveLength(4);
    expect(getPoolOverrides(pool, undefined)).toHaveLength(4);
  });

  it('ignores a setting the pool does not carry', () => {
    const {instanceDisk, ...noDisk} = pool;
    expect(getPoolOverrides(noDisk, {...matchingForm, disk: '20'})).toEqual([]);
  });
});

describe('getPoolDiskLimitError', () => {
  it('accepts a disk up to the pool disk', () => {
    expect(getPoolDiskLimitError('50', pool)).toBeUndefined();
    expect(getPoolDiskLimitError('20', pool)).toBeUndefined();
  });

  it('rejects a disk above the pool disk', () => {
    expect(getPoolDiskLimitError('51', pool))
      .toBe('Maximum value is 50 for the selected pool');
  });

  it('has no limit without a pool, or a pool disk', () => {
    expect(getPoolDiskLimitError('500', undefined)).toBeUndefined();
    expect(getPoolDiskLimitError('500', {...pool, instanceDisk: undefined})).toBeUndefined();
  });

  it('leaves an empty or invalid disk to the other rules', () => {
    expect(getPoolDiskLimitError('', pool)).toBeUndefined();
    expect(getPoolDiskLimitError('abc', pool)).toBeUndefined();
  });
});

describe('getPoolSelection', () => {
  const pools = [pool, {...pool, id: 8, instanceDisk: 100}];

  function formValues (values) {
    return (name) => values[name];
  }

  const options = (getFieldValue = differentForm) => ({pools, getFieldValue});
  const differentForm = formValues({
    'exec.disk': '20',
    'advanced.is_spot': 'true',
    'exec.cloudRegionId': '1',
    'exec.fallbackInstanceTypes': ['m5.large', 'm5.2xlarge']
  });

  it('lists the overrides of a pool, and the field values that apply them', () => {
    const selection = getPoolSelection('pool:7', 'c5.large', options());
    expect(selection.involvesPool).toBe(true);
    expect(selection.overrides.map(({key}) => key)).toEqual(['instanceType', 'disk', 'isSpot']);
    expect(selection.acceptValues).toEqual({'exec.disk': '50', 'advanced.is_spot': 'false'});
  });

  it('restores the previous node type and fallback types on cancel', () => {
    const selection = getPoolSelection('pool:7', 'c5.large', options());
    expect(selection.previousValue).toBe('c5.large');
    expect(selection.cancelValues).toEqual({'exec.type': 'c5.large'});
    expect(selection.restoreValues)
      .toEqual({'exec.fallbackInstanceTypes': ['m5.large', 'm5.2xlarge']});
  });

  it('restores an empty node type', () => {
    const selection = getPoolSelection('pool:7', undefined, options());
    expect(selection.cancelValues).toEqual({'exec.type': undefined});
    expect(selection.overrides[0]).toEqual({key: 'instanceType', from: undefined, to: 'm5.xlarge'});
  });

  it('restores no fallback types where the form has no such field', () => {
    const selection = getPoolSelection('pool:7', 'c5.large', {
      pools,
      getFieldValue: formValues({'exec.disk': '20'})
    });
    expect(selection.restoreValues).toEqual({});
  });

  it('has no overrides for a pool the form already matches', () => {
    const selection = getPoolSelection('pool:7', 'm5.xlarge', {
      pools,
      getFieldValue: formValues({
        'exec.disk': '50',
        'advanced.is_spot': 'false',
        'exec.cloudRegionId': '1'
      })
    });
    expect(selection.involvesPool).toBe(true);
    expect(selection.overrides).toEqual([]);
    expect(selection.acceptValues).toEqual({});
  });

  it('compares one pool with another by their settings', () => {
    const selection = getPoolSelection('pool:8', 'pool:7', {
      pools,
      getFieldValue: formValues({
        'exec.disk': '50',
        'advanced.is_spot': 'false',
        'exec.cloudRegionId': '1'
      })
    });
    expect(selection.overrides).toEqual([{key: 'disk', from: '50', to: 100}]);
  });

  it('involves a pool when leaving one for a plain node type', () => {
    const selection = getPoolSelection('c5.large', 'pool:7', options());
    expect(selection.involvesPool).toBe(true);
    expect(selection.overrides).toEqual([]);
  });

  it('involves no pool between plain node types', () => {
    const selection = getPoolSelection('c5.large', 'm5.large', options());
    expect(selection.involvesPool).toBe(false);
    expect(selection.overrides).toEqual([]);
  });

  it('treats a pool no longer loaded as a plain value', () => {
    const selection = getPoolSelection('pool:99', 'c5.large', options());
    expect(selection.involvesPool).toBe(false);
    expect(selection.overrides).toEqual([]);
  });
});
