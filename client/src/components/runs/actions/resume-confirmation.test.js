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
import {screen, click, waitFor, stubApi, renderWithStores} from '@test';
import capacityBlocks from '../../../models/cluster/capacity-blocks';
import confirmResume, {
  ConfirmResume,
  resumeFallbackInstanceTypes
} from './resume-confirmation';

const run = {
  id: 1,
  pipelineId: 100,
  instance: {
    cloudRegionId: 1,
    spot: false,
    nodeType: 'm5.2xlarge'
  }
};

const instanceTypes = [
  {name: 'm5.2xlarge', instanceFamily: 'General purpose', vcpu: 8, memory: 32, regionId: 1}
];

const pool = {id: 351, instanceType: 'm5.2xlarge', name: 'pool-351', regionId: 1};

beforeEach(() => {
  capacityBlocks.invalidateCache();
  stubApi({
    '/cluster/instance/allowed?regionId=1&spot=false': {
      'cluster.allowed.instance.types': instanceTypes,
      'cluster.allowed.price.types': ['on_demand']
    },
    '/cluster/pool/filter': [pool],
    '/preferences': []
  });
});

describe('resume-confirmation, capacity blocks', () => {
  it('offers no capacity-block group and no pool tag: a resume is never reserved', async () => {
    // Pre-load the pools, the way `index.test.js` does, so a group or a tag
    // would already be there on the dialog's first render if one were shown.
    await capacityBlocks.load();

    const resultPromise = confirmResume({id: run.id, run});

    await waitFor(() => expect(
      screen.getByRole('button', {name: /RESUME/})
    ).not.toBeDisabled());
    await click(screen.getByRole('combobox'));

    // A resumed run has no field for a pool, so no pool is offered, and the
    // plain type carries no tag: picking it launches without a reservation.
    expect(screen.queryByText('Pools')).toBeNull();
    expect(screen.queryByText('pool-351')).toBeNull();
    await click(screen.getByRole('menuitem', {name: /m5\.2xlarge/}));
    await click(screen.getByText('RESUME'));

    const result = await resultPromise;
    expect(result.instanceType).toBe('m5.2xlarge');
  });
});

// `confirmResume` renders one dialog for the whole module, so these render the dialog itself
// rather than opening that one a second time.
describe('resume-confirmation, fallback node types', () => {
  const fallbackLabel = 'Fallback node types:';

  const allowedInstanceTypes = {
    loaded: true,
    pending: false,
    regionsMerged: false,
    value: {'cluster.allowed.instance.types': instanceTypes}
  };

  let closeCurrentDialog;

  function renderDialog ({instance = {}, maximumFallbackInstanceTypes = 5} = {}) {
    const dialog = (visible) => (
      <ConfirmResume
        visible={visible}
        title="Do you want to resume run #1?"
        run={{...run, instance: {...run.instance, ...instance}}}
        allowedInstanceTypes={allowedInstanceTypes}
        instanceType="m5.2xlarge"
        fallbackInstanceTypes={['m5.2xlarge']}
      />
    );
    const result = renderWithStores(dialog(true), {preferences: {maximumFallbackInstanceTypes}});
    closeCurrentDialog = () => result.rerender(dialog(false));
    return result;
  }

  // antd's Dialog only removes its body-level portal node synchronously when `visible` is
  // already `false` by the time the tree unmounts; left open, it leaks into the next test.
  afterEach(() => {
    if (closeCurrentDialog) {
      closeCurrentDialog();
      closeCurrentDialog = undefined;
    }
  });

  it('offers them for a run on no pool', () => {
    // A run on no pool comes back with `poolId: 0`, not `null`.
    renderDialog({instance: {poolId: 0}});

    expect(screen.queryByText(fallbackLabel)).not.toBeNull();
  });

  it('offers none for a run on a node pool', () => {
    renderDialog({instance: {poolId: pool.id}});

    expect(screen.queryByText(fallbackLabel)).toBeNull();
  });

  it('offers none when the preference disables fallback instance types', () => {
    renderDialog({maximumFallbackInstanceTypes: -1});

    expect(screen.queryByText(fallbackLabel)).toBeNull();
  });
});

describe('resumeFallbackInstanceTypes', () => {
  const runOn = (instance) => ({...run, instance: {...run.instance, ...instance}});

  it('carries the selected types for a run on no pool', () => {
    expect(resumeFallbackInstanceTypes(runOn({poolId: 0}), ['m5.2xlarge'], 5))
      .toEqual(['m5.2xlarge']);
  });

  it('carries the selected types for a run on no pool with resource request parameters', () => {
    const withRequests = {
      ...runOn({poolId: 0}),
      pipelineRunParameters: [{name: 'CP_CAP_REQUESTS_CPU', value: '2'}]
    };
    expect(resumeFallbackInstanceTypes(withRequests, ['m5.2xlarge'], 5)).toEqual(['m5.2xlarge']);
  });

  it('clears the types a run on a node pool still carries', () => {
    expect(resumeFallbackInstanceTypes(runOn({poolId: pool.id}), ['m5.2xlarge'], 5)).toEqual([]);
  });

  it('carries no field at all while the preference disables fallback instance types', () => {
    expect(resumeFallbackInstanceTypes(run, ['m5.2xlarge'], -1)).toBeUndefined();
    expect(resumeFallbackInstanceTypes(run, ['m5.2xlarge'], 0)).toBeUndefined();
  });
});
