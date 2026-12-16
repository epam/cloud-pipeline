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

import {stubApi} from '@test';
import capacityBlocks from '../../../../../../models/cluster/capacity-blocks';
import {
  buildLaunchParametersFromReservationParameters,
  correctReservationParameters,
  ensureValidReservationParametersForLaunchPayloads,
  getInstanceResourcesRestrictions,
  readReservationParameters,
  writeReservationParameters
} from './utilities';

const GiB = 1024 ** 3;

// The store is a module-level singleton (like `models/preferences/PreferencesLoad`
// elsewhere), so every test starts it off the same way: as if nothing had been
// fetched yet.
beforeEach(() => {
  capacityBlocks.invalidateCache();
});

const reservedPool = {
  id: 1,
  name: 'reserved-pool',
  instanceType: 'm5.large',
  regionId: 1,
  launchConfig: {
    cpuRequestsEnabled: true,
    gpuRequestsEnabled: true,
    ramRequestsEnabled: true,
    cpuRequestsReserved: 1,
    gpuRequestsReserved: 1,
    ramRequestsReserved: 1,
    ramRequestsUnit: 'GiB',
    kubeAssignPolicy: {selector: {label: 'pool_id', value: '1'}},
    additionalParameters: {CP_CAP_CUSTOM: 'true'}
  }
};

const barePool = {
  id: 2,
  name: 'bare-pool',
  instanceType: 'm5.xlarge',
  regionId: 1
};

describe('buildLaunchParametersFromReservationParameters', () => {
  it('produces the three CP_CAP_REQUESTS_* parameters and CP_CAP_POOL_ID, ' +
    'but neither additionalParameters nor podAssignPolicy, for a pool with a ' +
    'launchConfig', async () => {
    stubApi({'/cluster/pool/filter': [reservedPool]});

    const {parameters, podAssignPolicy} = await buildLaunchParametersFromReservationParameters(
      readReservationParameters({}),
      'm5.large',
      {},
      {regionId: 1, poolId: reservedPool.id}
    );

    expect(parameters.CP_CAP_REQUESTS_CPU).toEqual({value: '1'});
    expect(parameters.CP_CAP_REQUESTS_GPU).toEqual({value: '1'});
    expect(parameters.CP_CAP_REQUESTS_RAM).toEqual({value: String(GiB)});
    expect(parameters.CP_CAP_POOL_ID).toEqual({value: String(reservedPool.id)});
    expect(parameters.CP_CAP_CUSTOM).toBeUndefined();
    expect(podAssignPolicy).toBeUndefined();
  });

  it('produces none of CP_CAP_REQUESTS_*, no CP_CAP_POOL_ID and no ' +
    'podAssignPolicy for a plain type a pool backs', async () => {
    stubApi({'/cluster/pool/filter': [reservedPool]});

    // No poolId: the plain m5.large was picked, not the pool's own entry.
    const {parameters, podAssignPolicy} = await buildLaunchParametersFromReservationParameters(
      readReservationParameters({}),
      'm5.large',
      {},
      {regionId: 1}
    );

    expect(parameters.CP_CAP_REQUESTS_CPU).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_GPU).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_RAM).toBeUndefined();
    expect(parameters.CP_CAP_POOL_ID).toBeUndefined();
    expect(parameters.CP_CAP_CUSTOM).toBeUndefined();
    expect(podAssignPolicy).toBeUndefined();
  });

  it('strips a previously-applied set of reservation parameters, and a ' +
    'previously-applied CP_CAP_POOL_ID, from a plain type launch, such as a ' +
    'relaunch of a run that used a pool', async () => {
    stubApi({'/cluster/pool/filter': [reservedPool]});
    const previouslyApplied = {
      CP_CAP_REQUESTS_CPU: {value: '1'},
      CP_CAP_REQUESTS_GPU: {value: '1'},
      CP_CAP_REQUESTS_RAM: {value: String(GiB)},
      CP_CAP_POOL_ID: {value: String(reservedPool.id)},
      CP_CAP_CUSTOM: {value: 'true'},
      SOME_OTHER_PARAMETER: {value: 'kept'}
    };

    const {parameters, podAssignPolicy} = await buildLaunchParametersFromReservationParameters(
      readReservationParameters(previouslyApplied),
      // the type the pool backs, but no poolId
      'm5.large',
      previouslyApplied,
      {regionId: 1}
    );

    expect(parameters.CP_CAP_REQUESTS_CPU).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_GPU).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_RAM).toBeUndefined();
    expect(parameters.CP_CAP_POOL_ID).toBeUndefined();
    expect(parameters.CP_CAP_CUSTOM).toBeUndefined();
    expect(parameters.SOME_OTHER_PARAMETER).toEqual({value: 'kept'});
    expect(podAssignPolicy).toBeUndefined();
  });
});

describe('RAM requests are bytes', () => {
  const config = reservedPool.launchConfig;
  const instanceType = {name: 'm5.large', vcpu: 2, gpu: 0, memory: 8};

  it('requests at least one GiB, not one byte', () => {
    const {ram: [min, max]} = getInstanceResourcesRestrictions({config, instanceType});
    expect(min).toBe(GiB);
    expect(max).toBe(7 * GiB);
  });

  it('steps by the decimal unit a pool asks for', () => {
    const {ram: [min]} = getInstanceResourcesRestrictions({
      config: {...config, ramRequestsUnit: 'GB'},
      instanceType
    });
    expect(min).toBe(1000 ** 3);
  });

  it('cannot request more than the instance offers above its reserve', () => {
    const {ram} = correctReservationParameters({cpu: 1, gpu: 1, ram: 64 * GiB}, {
      config,
      instanceType
    });
    expect(ram).toBe(7 * GiB);
  });

  it('requests no RAM when the pool reserves all of it', () => {
    const allReserved = {...config, ramRequestsReserved: 8};
    const {ram: [, max]} = getInstanceResourcesRestrictions({config: allReserved, instanceType});
    expect(max).toBe(0);
    expect(correctReservationParameters({cpu: 1, gpu: 1, ram: GiB}, {
      config: allReserved,
      instanceType
    }).ram).toBe(0);
  });

  it('raises a missing or one-byte request to one GiB', () => {
    expect(correctReservationParameters({cpu: 1, gpu: 1, ram: 0}, {config, instanceType}).ram)
      .toBe(GiB);
    expect(correctReservationParameters({cpu: 1, gpu: 1, ram: 1}, {config, instanceType}).ram)
      .toBe(GiB);
    expect(correctReservationParameters({cpu: 1, gpu: 1}, {config, instanceType}).ram)
      .toBe(GiB);
  });

  it('sends a prefilled request in bytes, as a string like CPU and GPU', async () => {
    stubApi({'/cluster/pool/filter': [reservedPool]});
    const prefilled = {CP_CAP_REQUESTS_RAM: {value: String(4 * GiB)}};
    const {parameters} = await buildLaunchParametersFromReservationParameters(
      readReservationParameters(prefilled),
      'm5.large',
      prefilled,
      {regionId: 1, poolId: reservedPool.id}
    );
    expect(parameters.CP_CAP_REQUESTS_RAM).toEqual({value: String(4 * GiB)});
  });
});

describe('buildLaunchParametersFromReservationParameters with an explicit poolId', () => {
  // Two pools backing the same instance type and region - the composite-value
  // scenario phase 1 built the dropdown for: the user chose one specific pool,
  // not "an m5.2xlarge with whichever pool happens to match first".
  const lowerIdPool = {
    id: 10,
    name: 'lower-id-pool',
    instanceType: 'm5.2xlarge',
    regionId: 1,
    launchConfig: {
      cpuRequestsEnabled: true,
      cpuRequestsReserved: 1,
      additionalParameters: {CP_CAP_LOWER: 'true'}
    }
  };
  const higherIdPool = {
    id: 20,
    name: 'higher-id-pool',
    instanceType: 'm5.2xlarge',
    regionId: 1,
    launchConfig: {
      gpuRequestsEnabled: true,
      gpuRequestsReserved: 0,
      additionalParameters: {CP_CAP_HIGHER: 'true'}
    }
  };

  it('uses the explicitly chosen pool\'s own config, not the lowest id ' +
    'sharing its type, and names it with CP_CAP_POOL_ID - but copies ' +
    'neither pool\'s additionalParameters', async () => {
    stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

    const {parameters} = await buildLaunchParametersFromReservationParameters(
      readReservationParameters({}),
      'm5.2xlarge',
      {},
      {regionId: 1, poolId: higherIdPool.id}
    );

    expect(parameters.CP_CAP_POOL_ID).toEqual({value: String(higherIdPool.id)});
    expect(parameters.CP_CAP_REQUESTS_GPU).toEqual({value: '1'});
    expect(parameters.CP_CAP_REQUESTS_CPU).toBeUndefined();
    expect(parameters.CP_CAP_HIGHER).toBeUndefined();
    expect(parameters.CP_CAP_LOWER).toBeUndefined();
  });

  it('applies no pool when no poolId is given, not the lowest id sharing ' +
    'the type', async () => {
    stubApi({'/cluster/pool/filter': [higherIdPool, lowerIdPool]});

    const {parameters} = await buildLaunchParametersFromReservationParameters(
      readReservationParameters({}),
      'm5.2xlarge',
      {},
      {regionId: 1}
    );

    expect(parameters.CP_CAP_POOL_ID).toBeUndefined();
    expect(parameters.CP_CAP_LOWER).toBeUndefined();
    expect(parameters.CP_CAP_HIGHER).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_CPU).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_GPU).toBeUndefined();
  });

  it('yields no CP_CAP_REQUESTS_* and no podAssignPolicy, but still ' +
    'CP_CAP_POOL_ID, for an explicitly chosen pool with no launchConfig',
  async () => {
    stubApi({'/cluster/pool/filter': [barePool]});

    const {parameters, podAssignPolicy} = await buildLaunchParametersFromReservationParameters(
      readReservationParameters({}),
      'm5.xlarge',
      {},
      {regionId: 1, poolId: barePool.id}
    );

    expect(parameters.CP_CAP_REQUESTS_CPU).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_GPU).toBeUndefined();
    expect(parameters.CP_CAP_REQUESTS_RAM).toBeUndefined();
    expect(parameters.CP_CAP_POOL_ID).toEqual({value: String(barePool.id)});
    expect(podAssignPolicy).toBeUndefined();
  });

  it('threads a payload\'s own capacityBlockPoolId through ' +
    'ensureValidReservationParametersForLaunchPayloads, as CP_CAP_POOL_ID - ' +
    'not the pool\'s additionalParameters', async () => {
    stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

    const payloads = [
      {
        instanceType: 'm5.2xlarge',
        params: {},
        cloudRegionId: 1,
        capacityBlockPoolId: higherIdPool.id
      }
    ];

    await ensureValidReservationParametersForLaunchPayloads(payloads);

    expect(payloads[0].params.CP_CAP_POOL_ID).toEqual({value: String(higherIdPool.id)});
    expect(payloads[0].params.CP_CAP_REQUESTS_GPU).toEqual({value: '1'});
    expect(payloads[0].params.CP_CAP_HIGHER).toBeUndefined();
    expect(payloads[0].params.CP_CAP_LOWER).toBeUndefined();
  });

  it('does not overwrite a payload\'s own podAssignPolicy with the pool\'s', async () => {
    stubApi({'/cluster/pool/filter': [reservedPool]});

    const payloads = [
      {
        instanceType: 'm5.large',
        params: {},
        cloudRegionId: 1,
        capacityBlockPoolId: reservedPool.id,
        podAssignPolicy: {selector: {label: 'own', value: 'kept'}}
      }
    ];

    await ensureValidReservationParametersForLaunchPayloads(payloads);

    expect(payloads[0].podAssignPolicy).toEqual({selector: {label: 'own', value: 'kept'}});
  });

  it('deletes capacityBlockPoolId from the payload once consumed - it is not ' +
    'a run API field and must never reach the request body a payload becomes', async () => {
    stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

    const payloads = [
      {
        instanceType: 'm5.2xlarge',
        params: {},
        cloudRegionId: 1,
        capacityBlockPoolId: higherIdPool.id
      }
    ];

    await ensureValidReservationParametersForLaunchPayloads(payloads);

    expect('capacityBlockPoolId' in payloads[0]).toBe(false);
  });

  it('sends an empty fallback list for a run on a pool, and keeps the list of a plain run',
    async () => {
      stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

      const payloads = [
        {
          instanceType: 'm5.2xlarge',
          params: {},
          cloudRegionId: 1,
          capacityBlockPoolId: higherIdPool.id,
          fallbackInstanceTypes: ['m5.xlarge']
        },
        {
          instanceType: 'm5.2xlarge',
          params: {},
          cloudRegionId: 1,
          fallbackInstanceTypes: ['m5.xlarge']
        }
      ];

      await ensureValidReservationParametersForLaunchPayloads(payloads);

      expect(payloads[0].fallbackInstanceTypes).toEqual([]);
      expect(payloads[1].fallbackInstanceTypes).toEqual(['m5.xlarge']);
    });

  it('sends the pool\'s disk for a run on a pool, and keeps the disk of a plain run',
    async () => {
      stubApi({'/cluster/pool/filter': [{...higherIdPool, instanceDisk: 50}]});

      const payloads = [
        {
          instanceType: 'm5.2xlarge',
          params: {},
          cloudRegionId: 1,
          hddSize: 200,
          capacityBlockPoolId: higherIdPool.id
        },
        {
          instanceType: 'm5.2xlarge',
          params: {},
          cloudRegionId: 1,
          hddSize: 200
        }
      ];

      await ensureValidReservationParametersForLaunchPayloads(payloads);

      expect(payloads[0].hddSize).toBe(50);
      expect(payloads[1].hddSize).toBe(200);
    });

  it('turns off rescheduling to another region for a run on a pool only', async () => {
    stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

    const reschedule = {CP_CAP_RESCHEDULE_RUN: {type: 'boolean', value: true}};
    const payloads = [
      {
        instanceType: 'm5.2xlarge',
        params: {...reschedule},
        cloudRegionId: 1,
        capacityBlockPoolId: higherIdPool.id
      },
      {instanceType: 'm5.2xlarge', params: {...reschedule}, cloudRegionId: 1}
    ];

    await ensureValidReservationParametersForLaunchPayloads(payloads);

    expect(payloads[0].params.CP_CAP_RESCHEDULE_RUN).toEqual({type: 'boolean', value: false});
    expect(payloads[1].params.CP_CAP_RESCHEDULE_RUN).toEqual({type: 'boolean', value: true});
  });

  it('drops that empty list once the confirmation dialog replaces the pool with a plain type',
    async () => {
      stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

      const payload = {
        instanceType: 'm5.2xlarge',
        params: {},
        cloudRegionId: 1,
        capacityBlockPoolId: higherIdPool.id
      };

      await ensureValidReservationParametersForLaunchPayloads([payload]);
      // `run.js` reuses the same payload, with the dialog's own choice of no pool.
      payload.capacityBlockPoolId = undefined;
      await ensureValidReservationParametersForLaunchPayloads([payload]);

      expect('fallbackInstanceTypes' in payload).toBe(false);
    });
});

describe('writeReservationParameters', () => {
  it('sets the positive requests and removes the zero ones', () => {
    const parameters = {
      OTHER: {value: 'x'},
      CP_CAP_REQUESTS_GPU: {value: '1'}
    };

    expect(writeReservationParameters(parameters, {cpu: 2, ram: 4, gpu: 0})).toEqual({
      OTHER: {value: 'x'},
      CP_CAP_REQUESTS_CPU: {value: '2'},
      CP_CAP_REQUESTS_RAM: {value: '4'}
    });
    expect(parameters.CP_CAP_REQUESTS_GPU).toEqual({value: '1'});
  });

  it('is read back by readReservationParameters', () => {
    const parameters = writeReservationParameters({}, {cpu: 3, ram: 8, gpu: 1});

    expect(readReservationParameters(parameters)).toEqual({cpu: 3, ram: 8, gpu: 1});
  });
});
