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

import {stubApi, spyOn, restoreMocks} from '@test';
import capacityBlocks from '../../../../../models/cluster/capacity-blocks';
import {getReservationParametersConfig} from '../components/reservation-parameters/utilities';
import {
  isEnabledByReservationConfig,
  normalizeCapabilities,
  removeExclusiveCapabilities,
  RUN_CAPABILITIES
} from './run-capabilities';

// The store is a module-level singleton, so every test starts it off as if
// nothing had been fetched yet - the same arrangement
// `reservation-parameters/utilities.test.js` uses.
beforeEach(() => {
  capacityBlocks.invalidateCache();
});

// `RunCapabilities#setReservationConfig` (the component method this bug is
// in) is a thin, untestable-in-isolation wrapper around these two exported,
// pure-enough functions: it resolves a config with `getReservationParametersConfig`
// and feeds it to `isEnabledByReservationConfig`. Mounting the component itself
// would additionally require stubbing `preferences`, `dockerRegistries`,
// `fetchToolOS` and `fetchToolDefaultParameters` for no extra coverage of the
// bug this fixes, so - as with `LaunchPipelineForm.js` and `RunModal.open`'s
// dialog flow elsewhere on this branch - the fix is tested at this seam
// instead of through a render.
const privilegedCapability = {privileged: true};

describe('isEnabledByReservationConfig, fed a pool explicitly chosen among ' +
  'two backing the same instance type and region', () => {
  // Two pools backing one instance type in one region, with opposite
  // `kubeAssignPolicy.securityContext.privileged` settings - exactly the
  // scenario where resolving "the wrong pool" silently shows or hides a
  // privileged capability.
  const lowerIdPool = {
    id: 10,
    name: 'lower-id-pool',
    instanceType: 'm5.2xlarge',
    regionId: 1,
    launchConfig: {
      kubeAssignPolicy: {securityContext: {privileged: false}}
    }
  };
  const higherIdPool = {
    id: 20,
    name: 'higher-id-pool',
    instanceType: 'm5.2xlarge',
    regionId: 1,
    launchConfig: {
      kubeAssignPolicy: {securityContext: {privileged: true}}
    }
  };

  it('gates on the explicitly chosen pool\'s own config, not the lowest id ' +
    'sharing its type and region', async () => {
    stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

    const config = await getReservationParametersConfig(higherIdPool.id);

    expect(isEnabledByReservationConfig(privilegedCapability, config)).toBe(true);
  });

  it('gates on the other explicitly chosen pool just as precisely', async () => {
    stubApi({'/cluster/pool/filter': [lowerIdPool, higherIdPool]});

    const config = await getReservationParametersConfig(lowerIdPool.id);

    expect(isEnabledByReservationConfig(privilegedCapability, config)).toBe(false);
  });

  it('has no reservation config at all when no poolId is given', async () => {
    stubApi({'/cluster/pool/filter': [higherIdPool, lowerIdPool]});

    const config = await getReservationParametersConfig(undefined);

    expect(config).toBeUndefined();
  });
});

// `RunCapabilities#toggleValue` drops, before it adds a capability, the ones it
// cannot be selected with - the same seam as above: the component calls this.
describe('removeExclusiveCapabilities', () => {
  beforeEach(() => {
    spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    restoreMocks();
  });

  it('switches Singularity off when Apptainer is selected', () => {
    const selection = [RUN_CAPABILITIES.dinD, RUN_CAPABILITIES.singularity];

    expect(removeExclusiveCapabilities(selection, RUN_CAPABILITIES.apptainer))
      .toEqual([RUN_CAPABILITIES.dinD]);
  });

  it('switches Apptainer off when Singularity is selected', () => {
    const selection = [RUN_CAPABILITIES.apptainer, RUN_CAPABILITIES.systemD];

    expect(removeExclusiveCapabilities(selection, RUN_CAPABILITIES.singularity))
      .toEqual([RUN_CAPABILITIES.systemD]);
  });

  it('keeps NICE DCV and NoMachine exclusive', () => {
    expect(removeExclusiveCapabilities([RUN_CAPABILITIES.noMachine], RUN_CAPABILITIES.dcv))
      .toEqual([]);
    expect(removeExclusiveCapabilities([RUN_CAPABILITIES.dcv], RUN_CAPABILITIES.noMachine))
      .toEqual([]);
  });

  it('keeps Apptainer together with NICE DCV, and NoMachine with Singularity', () => {
    expect(removeExclusiveCapabilities([RUN_CAPABILITIES.dcv], RUN_CAPABILITIES.apptainer))
      .toEqual([RUN_CAPABILITIES.dcv]);
    expect(removeExclusiveCapabilities([RUN_CAPABILITIES.noMachine], RUN_CAPABILITIES.singularity))
      .toEqual([RUN_CAPABILITIES.noMachine]);
  });

  it('keeps everything for a capability that excludes none', () => {
    const selection = [RUN_CAPABILITIES.singularity, RUN_CAPABILITIES.noMachine, 'CP_CAP_CUSTOM_X'];

    expect(removeExclusiveCapabilities(selection, RUN_CAPABILITIES.dinD)).toEqual(selection);
  });
});

// The parameters of a launch can enable both, e.g. a tool default and a role's
// capabilities: the parameters sent are corrected as for NICE DCV and NoMachine.
describe('normalizeCapabilities', () => {
  beforeEach(() => {
    spyOn(console, 'warn').mockImplementation(() => {});
  });

  afterEach(() => {
    restoreMocks();
  });

  const enabled = {type: 'boolean', value: true};
  const disabled = {type: 'boolean', value: false};

  it('switches Singularity off when Apptainer is enabled too', () => {
    const parameters = normalizeCapabilities({
      CP_CAP_APPTAINER: {...enabled},
      CP_CAP_SINGULARITY: {type: 'boolean', value: 'true'}
    });

    expect(parameters.CP_CAP_APPTAINER).toEqual(enabled);
    expect(parameters.CP_CAP_SINGULARITY).toEqual(disabled);
  });

  // The API fills in a parameter the launch does not send from the tool defaults
  it('sends Singularity switched off with Apptainer alone', () => {
    const parameters = normalizeCapabilities({CP_CAP_APPTAINER: {...enabled}});

    expect(parameters.CP_CAP_APPTAINER).toEqual(enabled);
    expect(parameters.CP_CAP_SINGULARITY).toEqual(disabled);
  });

  it('sends Apptainer switched off with Singularity alone', () => {
    const parameters = normalizeCapabilities({CP_CAP_SINGULARITY: {...enabled}});

    expect(parameters.CP_CAP_SINGULARITY).toEqual(enabled);
    expect(parameters.CP_CAP_APPTAINER).toEqual(disabled);
  });

  it('sends neither of them without Apptainer and Singularity', () => {
    const parameters = normalizeCapabilities({CP_CAP_DIND_CONTAINER: {...enabled}});

    expect(parameters).not.toHaveProperty('CP_CAP_APPTAINER');
    expect(parameters).not.toHaveProperty('CP_CAP_SINGULARITY');
  });

  it('still switches NICE DCV off when NoMachine is enabled too', () => {
    const parameters = normalizeCapabilities({
      CP_CAP_DCV: {...enabled},
      CP_CAP_DESKTOP_NM: {...enabled}
    });

    expect(parameters.CP_CAP_DCV).toEqual(disabled);
    expect(parameters.CP_CAP_DESKTOP_NM).toEqual(enabled);
  });
});
