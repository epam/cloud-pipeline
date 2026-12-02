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

import './support/registerVscodeStub';
import { strict as assert } from 'node:assert';
import { beforeEach, describe, it } from 'node:test';
import { ApiAuthError } from '../api';
import type { CloudPipelineApi, RegistryToolPayload } from '../api';
import type { LaunchProfile } from '../launchProfiles';
import { runStartNewRunFlow } from '../startNewRun';
import { quickPickAnswers, resetStub, shownMessages, shownQuickPicks } from './support/vscode';

const TOOL: RegistryToolPayload = { id: 5, image: 'library/rstudio', instanceType: 'm5.large', disk: 20 };

const GPU_PROFILE: LaunchProfile = {
  id: 1,
  name: 'GPU',
  payload: { instanceType: 'p3.2xlarge', hddSize: 100, isSpot: false, cloudRegionId: 2 },
};

/** The API of a platform with one tool, `TOOL`, in two regions: the default one, 1, and 2. */
function fakeApi(options: { tool?: RegistryToolPayload; versions?: string[]; profiles?: LaunchProfile[] } = {}) {
  const allowedAsked: unknown[] = [];
  const launched: Record<string, unknown>[] = [];
  const preferences: Record<string, string> = { 'cluster.spot': 'true', 'launch.cmd.template': 'sleep infinity' };
  const api = {
    loadDockerRegistryTree: async () => ({ registries: [{ path: 'cp-docker-registry:31443', tools: [options.tool ?? TOOL] }] }),
    loadToolInfo: async () => ({ versions: (options.versions ?? ['latest']).map((version) => ({ version })) }),
    loadToolVersionSettings: async () => [],
    loadCloudRegions: async () => [{ id: 1, default: true }, { id: 2 }],
    whoami: async () => ({ id: 7, userName: 'U1' }),
    loadUserMetadata: async () =>
      options.profiles
        ? {
            entity: { entityId: 7, entityClass: 'PIPELINE_USER' },
            data: { launch_profiles: { type: 'string', value: JSON.stringify(options.profiles) } },
          }
        : undefined,
    getPreference: async (name: string) => preferences[name],
    getAllowedInstanceAndPriceTypes: async (params: unknown) => {
      allowedAsked.push(params);
      return {
        'cluster.allowed.instance.types.docker': [{ name: 'm5.large' }, { name: 'p3.2xlarge' }],
        'cluster.allowed.price.types': ['spot', 'on_demand'],
      };
    },
    launchRun: async (payload: Record<string, unknown>) => {
      launched.push(payload);
      return { id: 99 };
    },
  };
  return { api: api as unknown as CloudPipelineApi, allowedAsked, launched };
}

describe('runStartNewRunFlow', () => {
  beforeEach(() => {
    resetStub();
  });

  describe('the version picked by default', () => {
    it('is the default version of the tool', async () => {
      const { api } = fakeApi({ tool: { ...TOOL, defaultVersion: '1.2' }, versions: ['1.2', '1.3', 'latest'] });
      quickPickAnswers.push('library/rstudio', undefined);

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.deepEqual(shownQuickPicks[1].labels, ['Default (1.2)', '1.3', 'latest']);
    });

    it('is latest, if the tool has no default version, or does not have it any more', async () => {
      for (const defaultVersion of [undefined, '0.9']) {
        resetStub();
        const { api } = fakeApi({ tool: { ...TOOL, defaultVersion }, versions: ['1.2', 'latest'] });
        quickPickAnswers.push('library/rstudio', undefined);

        await runStartNewRunFlow(api, 'Cloud Pipeline');

        assert.deepEqual(shownQuickPicks[1].labels, ['Default (latest)', '1.2'], String(defaultVersion));
      }
    });

    it('is launched, when the user picks Default', async () => {
      const { api, launched } = fakeApi({ tool: { ...TOOL, defaultVersion: '1.2' }, versions: ['1.2', 'latest'] });
      quickPickAnswers.push('library/rstudio', 'Default (1.2)');

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.equal(launched[0].dockerImage, 'cp-docker-registry:31443/library/rstudio:1.2');
    });
  });

  describe('launch profiles', () => {
    it('are not offered, if the user has none, and the run gets the tool settings', async () => {
      const { api, allowedAsked, launched } = fakeApi();
      quickPickAnswers.push('library/rstudio', 'Default (latest)');

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.equal(shownQuickPicks.length, 2);
      assert.deepEqual(allowedAsked, [{ toolId: 5, regionId: 1, spot: true }]);
      assert.deepEqual(launched, [
        {
          dockerImage: 'cp-docker-registry:31443/library/rstudio:latest',
          instanceType: 'm5.large',
          hddSize: 20,
          timeout: 0,
          cmdTemplate: 'sleep infinity',
          params: undefined,
          isSpot: true,
          nodeCount: undefined,
          cloudRegionId: 1,
        },
      ]);
      assert.deepEqual(shownMessages, [{ kind: 'info', message: 'Cloud Pipeline: Started run 99.', items: [] }]);
    });

    it('are offered after the version, with the tool configuration first', async () => {
      const { api } = fakeApi({ profiles: [GPU_PROFILE, { id: 2, name: 'Small', payload: {} }] });
      quickPickAnswers.push('library/rstudio', 'Default (latest)', undefined);

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.deepEqual(shownQuickPicks[2], {
        placeHolder: 'Choose a launch profile or use tool defaults',
        labels: ['Tool configuration', 'GPU', 'Small'],
      });
    });

    it('override the tool settings, with the instance types allowed in the region and price type of the profile', async () => {
      const { api, allowedAsked, launched } = fakeApi({ profiles: [GPU_PROFILE] });
      quickPickAnswers.push('library/rstudio', 'Default (latest)', 'GPU');

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.deepEqual(allowedAsked, [{ toolId: 5, regionId: 2, spot: false }]);
      assert.equal(launched.length, 1);
      assert.equal(launched[0].dockerImage, 'cp-docker-registry:31443/library/rstudio:latest');
      assert.equal(launched[0].instanceType, 'p3.2xlarge');
      assert.equal(launched[0].hddSize, 100);
      assert.equal(launched[0].isSpot, false);
      assert.equal(launched[0].cloudRegionId, 2);
      assert.equal(launched[0].cmdTemplate, 'sleep infinity');
    });

    it('leave the tool settings as they are, if the user picks the tool configuration', async () => {
      const { api, allowedAsked, launched } = fakeApi({ profiles: [GPU_PROFILE] });
      quickPickAnswers.push('library/rstudio', 'Default (latest)', 'Tool configuration');

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.deepEqual(allowedAsked, [{ toolId: 5, regionId: 1, spot: true }]);
      assert.equal(launched[0].instanceType, 'm5.large');
      assert.equal(launched[0].cloudRegionId, 1);
    });

    it('start no run, if the user closes the profile pick', async () => {
      const { api, launched } = fakeApi({ profiles: [GPU_PROFILE] });
      quickPickAnswers.push('library/rstudio', 'Default (latest)', undefined);

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.deepEqual(launched, []);
    });

    it('are not offered, and do not fail the launch, if they cannot be read', async () => {
      const { api, launched } = fakeApi();
      (api as unknown as { whoami: () => Promise<unknown> }).whoami = async () => undefined;
      quickPickAnswers.push('library/rstudio', 'Default (latest)');

      await runStartNewRunFlow(api, 'Cloud Pipeline');

      assert.equal(shownQuickPicks.length, 2);
      assert.equal(launched.length, 1);
    });

    it('fail the launch, if the token is not accepted', async () => {
      const { api, launched } = fakeApi({ profiles: [GPU_PROFILE] });
      (api as unknown as { whoami: () => Promise<unknown> }).whoami = async () => {
        throw new ApiAuthError(401, 'expired');
      };
      quickPickAnswers.push('library/rstudio', 'Default (latest)');

      await assert.rejects(runStartNewRunFlow(api, 'Cloud Pipeline'), ApiAuthError);
      assert.deepEqual(launched, []);
    });

    it('leave no unhandled failure, if they fail to load and the user closes the version pick', async () => {
      const unhandled: unknown[] = [];
      const onUnhandled = (reason: unknown) => unhandled.push(reason);
      process.on('unhandledRejection', onUnhandled);
      try {
        const { api } = fakeApi();
        (api as unknown as { whoami: () => Promise<unknown> }).whoami = async () => {
          throw new ApiAuthError(401, 'expired');
        };
        quickPickAnswers.push('library/rstudio', undefined);

        await runStartNewRunFlow(api, 'Cloud Pipeline');
        await new Promise((resolve) => setImmediate(resolve));

        assert.deepEqual(unhandled, []);
      } finally {
        process.off('unhandledRejection', onUnhandled);
      }
    });
  });
});
