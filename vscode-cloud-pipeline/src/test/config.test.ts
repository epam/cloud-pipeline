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
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, it } from 'node:test';
import { writePipeConfigMerged } from '../config';

describe('writePipeConfigMerged', () => {
  const savedHome = process.env.HOME;
  let home: string;

  beforeEach(() => {
    home = mkdtempSync(join(tmpdir(), 'cp-home-'));
    process.env.HOME = home;
  });

  afterEach(() => {
    process.env.HOME = savedHome;
    rmSync(home, { recursive: true, force: true });
  });

  function pipeConfig(): Record<string, unknown> {
    return JSON.parse(readFileSync(join(home, '.pipe', 'config.json'), 'utf8'));
  }

  it('writes a new pipe config with only the settings the extension knows', () => {
    writePipeConfigMerged({ api: 'https://cp.example.com/pipeline/restapi/', access_key: 'TOKEN' });

    assert.deepEqual(pipeConfig(), {
      tz: 'local',
      proxy: '',
      api: 'https://cp.example.com/pipeline/restapi/',
      access_key: 'TOKEN',
    });
  });

  it('keeps the settings of the existing pipe config, e.g. an NTLM proxy, and replaces the patched ones', () => {
    mkdirSync(join(home, '.pipe'));
    const existing = {
      api: 'https://old.example.com/pipeline/restapi/',
      access_key: 'OLD',
      tz: 'utc',
      proxy: 'http://proxy:3128',
      proxy_ntlm: true,
      proxy_ntlm_user: 'U1',
      proxy_ntlm_domain: 'CORP',
      proxy_ntlm_pass: 'secret',
    };
    writeFileSync(join(home, '.pipe', 'config.json'), JSON.stringify(existing));

    writePipeConfigMerged({ access_key: 'TOKEN' });

    assert.deepEqual(pipeConfig(), { ...existing, access_key: 'TOKEN' });
  });
});
