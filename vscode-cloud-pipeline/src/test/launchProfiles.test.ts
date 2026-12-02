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

import { strict as assert } from 'node:assert';
import { describe, it } from 'node:test';
import type { MetadataEntityPayload, WhoamiPayload } from '../api';
import { applyProfileOverlay, fetchLaunchProfiles, LaunchProfile, parseLaunchProfiles } from '../launchProfiles';

const GPU_PROFILE: LaunchProfile = {
  id: 1,
  name: 'GPU',
  payload: { instanceType: 'p3.2xlarge', hddSize: 100, isSpot: false },
};

describe('parseLaunchProfiles', () => {
  it('reads the profiles, as the GUI saves them', () => {
    assert.deepEqual(parseLaunchProfiles(JSON.stringify([GPU_PROFILE, { id: 2, name: 'Small', payload: {} }])), [
      GPU_PROFILE,
      { id: 2, name: 'Small', payload: {} },
    ]);
  });

  it('skips an entry with no name or no payload', () => {
    const raw = JSON.stringify([{ id: 2, payload: {} }, { id: 3, name: 'No payload', payload: null }, GPU_PROFILE, 7]);
    assert.deepEqual(parseLaunchProfiles(raw), [GPU_PROFILE]);
  });

  it('has no profiles, if the value is empty, is not a JSON array, or holds none', () => {
    for (const raw of [undefined, '', '[]', '{"name": "GPU"}', 'not json', '[{"id": 2}]']) {
      assert.equal(parseLaunchProfiles(raw), undefined, String(raw));
    }
  });
});

describe('fetchLaunchProfiles', () => {
  function api(user: WhoamiPayload | undefined, metadata: MetadataEntityPayload | undefined) {
    const loaded: number[] = [];
    return {
      loaded,
      whoami: async () => user,
      loadUserMetadata: async (id: number) => {
        loaded.push(id);
        return metadata;
      },
    };
  }

  function metadata(data: MetadataEntityPayload['data']): MetadataEntityPayload {
    return { entity: { entityId: 7, entityClass: 'PIPELINE_USER' }, data };
  }

  it('reads the launch_profiles attribute of the current user', async () => {
    const fake = api(
      { id: 7, userName: 'U1' },
      metadata({ launch_profiles: { type: 'string', value: JSON.stringify([GPU_PROFILE]) } })
    );

    assert.deepEqual(await fetchLaunchProfiles(fake), [GPU_PROFILE]);
    assert.deepEqual(fake.loaded, [7]);
  });

  it('has no profiles, if the user has no such attribute or no metadata', async () => {
    assert.equal(await fetchLaunchProfiles(api({ id: 7 }, metadata({ other: { type: 'string', value: 'x' } }))), undefined);
    assert.equal(await fetchLaunchProfiles(api({ id: 7 }, undefined)), undefined);
  });

  it('does not load the metadata, if the current user is not known', async () => {
    const fake = api(undefined, undefined);

    assert.equal(await fetchLaunchProfiles(fake), undefined);
    assert.deepEqual(fake.loaded, []);
  });
});

describe('applyProfileOverlay', () => {
  it('overrides the tool settings with the values the profile sets', () => {
    const payload: Record<string, unknown> = { instanceType: 'm5.large', hddSize: 20, isSpot: true, timeout: 60 };

    applyProfileOverlay(payload, GPU_PROFILE);

    assert.deepEqual(payload, { instanceType: 'p3.2xlarge', hddSize: 100, isSpot: false, timeout: 60 });
  });

  it('keeps the docker image of the tool the user picked', () => {
    const payload: Record<string, unknown> = { dockerImage: 'library/rstudio:latest' };

    applyProfileOverlay(payload, { id: 1, name: 'Other', payload: { dockerImage: 'library/ubuntu:20.04' } });

    assert.equal(payload.dockerImage, 'library/rstudio:latest');
  });

  it('keeps a tool setting the profile leaves empty', () => {
    const payload: Record<string, unknown> = { instanceType: 'm5.large', hddSize: 20 };

    applyProfileOverlay(payload, { id: 1, name: 'Partial', payload: { instanceType: undefined, hddSize: null as unknown as number } });

    assert.deepEqual(payload, { instanceType: 'm5.large', hddSize: 20 });
  });

  it('adds the profile parameters to the tool parameters, replacing those of the same name', () => {
    const payload: Record<string, unknown> = {
      params: { CP_A: { type: 'string', value: 'tool' }, CP_B: { type: 'string', value: 'tool' } },
    };

    applyProfileOverlay(payload, {
      id: 1,
      name: 'Params',
      payload: { params: { CP_B: { type: 'string', value: 'profile' }, CP_C: { type: 'boolean', value: true } } },
    });

    assert.deepEqual(payload.params, {
      CP_A: { type: 'string', value: 'tool' },
      CP_B: { type: 'string', value: 'profile' },
      CP_C: { type: 'boolean', value: true },
    });
  });
});
