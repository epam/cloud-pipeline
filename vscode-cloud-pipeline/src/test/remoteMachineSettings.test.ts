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
import type { Client, SFTPWrapper } from 'ssh2';
import { applyRemoteMachineSettings, mergeMissingSettings } from '../remoteMachineSettings';

const DEFAULTS = {
  'search.followSymlinks': false,
  'search.exclude': { '**/cloud-data/**': true },
  'files.exclude': { '**/cloud-data': true },
};

describe('mergeMissingSettings', () => {
  it('adds every setting to a missing or empty file', () => {
    for (const existing of [undefined, '', '  \n']) {
      const merged = mergeMissingSettings(existing, DEFAULTS);
      assert.equal(merged.changed, true);
      assert.deepEqual(JSON.parse(merged.text), DEFAULTS);
    }
  });

  it('keeps a value the user already set', () => {
    const merged = mergeMissingSettings('{"search.followSymlinks": true}', DEFAULTS);
    assert.equal(merged.changed, true);
    assert.equal(JSON.parse(merged.text)['search.followSymlinks'], true);
    assert.deepEqual(JSON.parse(merged.text)['files.exclude'], { '**/cloud-data': true });
  });

  it('adds only the missing entries to an object setting, and keeps the entries already set', () => {
    const merged = mergeMissingSettings(
      '{"files.exclude": {"**/.git": true, "**/cloud-data": false}, "search.exclude": {"**/node_modules": true}}',
      DEFAULTS
    );
    const parsed = JSON.parse(merged.text);
    assert.deepEqual(parsed['files.exclude'], { '**/.git': true, '**/cloud-data': false });
    assert.deepEqual(parsed['search.exclude'], { '**/node_modules': true, '**/cloud-data/**': true });
  });

  it('changes nothing, if every setting is already there', () => {
    const merged = mergeMissingSettings(JSON.stringify(DEFAULTS), DEFAULTS);
    assert.equal(merged.changed, false);
  });

  it('skips a setting, or an entry of an object setting, set to null', () => {
    const merged = mergeMissingSettings('{}', {
      'search.followSymlinks': null,
      'files.exclude': { '**/cloud-data': null },
      'search.exclude': { '**/cloud-data/**': null, '**/tmp': true },
    });
    assert.deepEqual(JSON.parse(merged.text), { 'search.exclude': { '**/tmp': true } });
  });

  it('changes nothing, if every setting is skipped', () => {
    assert.equal(mergeMissingSettings('{}', { 'search.followSymlinks': null, 'files.exclude': {} }).changed, false);
  });

  it('fails on a file with comments, or that does not hold an object', () => {
    assert.throws(() => mergeMissingSettings('{\n  // a comment\n  "a": 1\n}', DEFAULTS));
    assert.throws(() => mergeMissingSettings('[1, 2]', DEFAULTS), /does not hold a JSON object/);
  });
});

/** An SFTP session over an in-memory file system holding `files` and `dirs`. */
function fakeSftp(files: Map<string, string>, dirs: Set<string>): SFTPWrapper {
  const noSuchFile = () => Object.assign(new Error('No such file'), { code: 2 });
  return {
    readFile(path: string, callback: (err: Error | undefined, buf?: Buffer) => void) {
      const text = files.get(path);
      callback(text === undefined ? noSuchFile() : undefined, text === undefined ? undefined : Buffer.from(text));
    },
    mkdir(path: string, callback: (err?: Error) => void) {
      if (dirs.has(path)) {
        callback(new Error('Failure'));
        return;
      }
      dirs.add(path);
      callback();
    },
    stat(path: string, callback: (err: Error | undefined, stats?: { isDirectory(): boolean }) => void) {
      callback(dirs.has(path) ? undefined : noSuchFile(), { isDirectory: () => dirs.has(path) });
    },
    writeFile(path: string, text: string, callback: (err?: Error) => void) {
      files.set(path, text);
      callback();
    },
    end() {
      return undefined;
    },
  } as unknown as SFTPWrapper;
}

function fakeClient(sftp: SFTPWrapper): Client {
  return {
    sftp(callback: (err: Error | undefined, sftp: SFTPWrapper) => void) {
      callback(undefined, sftp);
    },
  } as unknown as Client;
}

describe('applyRemoteMachineSettings', () => {
  const SETTINGS_PATH = '/home/U1/.vscode-server/data/Machine/settings.json';

  it('creates the machine settings file and its folders under the home folder', async () => {
    const files = new Map<string, string>();
    const dirs = new Set<string>(['/home/U1']);

    const written = await applyRemoteMachineSettings(fakeClient(fakeSftp(files, dirs)), '/home/U1/', {
      serverDirName: '.vscode-server',
      settings: DEFAULTS,
    });

    assert.equal(written, SETTINGS_PATH);
    assert.deepEqual(JSON.parse(files.get(SETTINGS_PATH) ?? ''), DEFAULTS);
    assert.ok(dirs.has('/home/U1/.vscode-server/data/Machine'));
  });

  it('merges into the existing file, in the folders that already exist', async () => {
    const files = new Map([[SETTINGS_PATH, '{"files.exclude": {"**/.git": true}}']]);
    const dirs = new Set([
      '/home/U1',
      '/home/U1/.vscode-server',
      '/home/U1/.vscode-server/data',
      '/home/U1/.vscode-server/data/Machine',
    ]);

    await applyRemoteMachineSettings(fakeClient(fakeSftp(files, dirs)), '/home/U1', {
      serverDirName: '.vscode-server',
      settings: DEFAULTS,
    });

    assert.deepEqual(JSON.parse(files.get(SETTINGS_PATH) ?? '')['files.exclude'], {
      '**/.git': true,
      '**/cloud-data': true,
    });
  });

  it('writes nothing, if no setting is missing', async () => {
    const files = new Map([[SETTINGS_PATH, JSON.stringify(DEFAULTS)]]);

    const written = await applyRemoteMachineSettings(fakeClient(fakeSftp(files, new Set())), '/home/U1', {
      serverDirName: '.vscode-server',
      settings: DEFAULTS,
    });

    assert.equal(written, undefined);
    assert.equal(files.get(SETTINGS_PATH), JSON.stringify(DEFAULTS));
  });

  it('uses the server folder of the editor, e.g. Cursor', async () => {
    const files = new Map<string, string>();

    const written = await applyRemoteMachineSettings(fakeClient(fakeSftp(files, new Set())), '/root', {
      serverDirName: '.cursor-server',
      settings: DEFAULTS,
    });

    assert.equal(written, '/root/.cursor-server/data/Machine/settings.json');
  });
});
