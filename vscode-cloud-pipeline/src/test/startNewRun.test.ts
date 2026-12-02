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
import type { CloudPipelineApi, RegistryToolPayload } from '../api';
import { runStartNewRunFlow } from '../startNewRun';
import { quickPickAnswers, resetStub, shownQuickPicks } from './support/vscode';

const TOOL: RegistryToolPayload = { id: 5, image: 'library/rstudio', instanceType: 'm5.large', disk: 20 };

/** The API of a platform with one tool, `TOOL`, in two regions: the default one, 1, and 2. */
function fakeApi(options: { tool?: RegistryToolPayload; versions?: string[] } = {}) {
  const allowedAsked: unknown[] = [];
  const launched: Record<string, unknown>[] = [];
  const preferences: Record<string, string> = { 'cluster.spot': 'true', 'launch.cmd.template': 'sleep infinity' };
  const api = {
    loadDockerRegistryTree: async () => ({ registries: [{ path: 'cp-docker-registry:31443', tools: [options.tool ?? TOOL] }] }),
    loadToolInfo: async () => ({ versions: (options.versions ?? ['latest']).map((version) => ({ version })) }),
    loadToolVersionSettings: async () => [],
    loadCloudRegions: async () => [{ id: 1, default: true }, { id: 2 }],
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
});
