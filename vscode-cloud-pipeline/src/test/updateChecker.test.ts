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
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { createServer, Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { afterEach, beforeEach, describe, it, mock } from 'node:test';
import type * as vscodeTypes from 'vscode';
import type { ResolvedAuth } from '../config';
import { loadExtensionEnv } from '../extensionEnv';
import {
  checkForUpdate,
  checkForUpdatesNow,
  downloadFile,
  isUpdateAvailable,
  startUpdateChecker,
  UpdateCheckState,
} from '../updateChecker';
import { COMPONENT_VERSION } from '../version';
import { commands, executedCommands, messageAnswers, resetStub, shownMessages, window } from './support/vscode';

const SERVER_COMMIT = '1111111111111111111111111111111111111111';
const VSIX = 'PK fake vsix';

describe('isUpdateAvailable', () => {
  it('is, if the platform has a build of another commit', () => {
    assert.equal(isUpdateAvailable({ components: { 'vscode-cloud-pipeline': SERVER_COMMIT } }, 'abc'), true);
  });

  it('is not, if the platform has the build of this commit', () => {
    assert.equal(isUpdateAvailable({ components: { 'vscode-cloud-pipeline': COMPONENT_VERSION } }), false);
  });

  it('is not, if the platform does not tell the commit of the extension', () => {
    assert.equal(isUpdateAvailable({ components: { 'pipe-cli': SERVER_COMMIT } }, 'abc'), false);
    assert.equal(isUpdateAvailable({}, 'abc'), false);
  });
});

/** The platform: `app/info` with the extension built from `commit`, and the extension file. */
describe('checking the platform for an update', () => {
  let server: Server;
  let base: string;
  let commit: string | undefined;
  let vsixStatus: number;
  /** The status `app/info` answers with, or `hang` to never answer. */
  let infoStatus: number | 'hang';
  let requests: string[];
  let installed: string[];
  let state: UpdateCheckState;

  beforeEach(async () => {
    resetStub();
    commit = SERVER_COMMIT;
    vsixStatus = 200;
    requests = [];
    installed = [];
    infoStatus = 200;
    state = { notified: false, offering: false };
    server = createServer((req, res) => {
      requests.push(req.url ?? '');
      const status = infoStatus;
      if (req.url === '/pipeline/restapi/app/info' && status === 'hang') {
        return;
      } else if (req.url === '/pipeline/restapi/app/info' && status !== 200) {
        res.writeHead(status as number);
        res.end('{"status":"ERROR","message":"Access is denied"}');
      } else if (req.url === '/pipeline/restapi/app/info') {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ status: 'OK', payload: { components: commit ? { 'vscode-cloud-pipeline': commit } : {} } }));
      } else if (req.url === '/pipeline/cloud-pipeline-remote.vsix') {
        res.writeHead(vsixStatus);
        res.end(vsixStatus === 200 ? VSIX : 'not here');
      } else {
        res.writeHead(404);
        res.end();
      }
    });
    await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
    base = `http://127.0.0.1:${(server.address() as AddressInfo).port}/pipeline`;
    // Reads the file the editor is asked to install, before the checker deletes it.
    const record = commands.executeCommand;
    mock.method(commands, 'executeCommand', async (...args: unknown[]) => {
      if (args[0] === 'workbench.extensions.installExtension') {
        const file = (args[1] as { path: string }).path;
        installed.push(readFileSync(file, 'utf8'));
      }
      return record(...args);
    });
  });

  afterEach(async () => {
    mock.restoreAll();
    server.closeAllConnections();
    await new Promise<void>((resolve) => server.close(() => resolve()));
  });

  function auth(): ResolvedAuth {
    return { apiUrl: `${base}/restapi`, accessKey: 'TOKEN', proxyUser: '' };
  }

  function vsixUrl(): string {
    return `${base}/cloud-pipeline-remote.vsix`;
  }

  describe('checkForUpdate, every 10 minutes', () => {
    it('offers the update, then downloads and installs it, and offers to reload the window', async () => {
      messageAnswers.push('Update', 'Reload');

      await checkForUpdate(vsixUrl(), auth(), state);

      assert.deepEqual(shownMessages, [
        {
          kind: 'info',
          message: 'A new version of the Cloud Pipeline extension is available (installed: 0.0.0.00000000).',
          items: ['Update', 'Later'],
        },
        { kind: 'info', message: 'Cloud Pipeline extension updated. Reload window to apply.', items: ['Reload'] },
      ]);
      assert.deepEqual(installed, [VSIX]);
      assert.equal(executedCommands[0][0], 'workbench.extensions.installExtension');
      assert.deepEqual(executedCommands[1], ['workbench.action.reloadWindow']);
      const downloaded = (executedCommands[0][1] as { path: string }).path;
      assert.equal(existsSync(dirname(downloaded)), false, 'the download folder is removed');
    });

    it('installs nothing, and does not offer again, if the user picks Later', async () => {
      messageAnswers.push('Later');

      await checkForUpdate(vsixUrl(), auth(), state);
      await checkForUpdate(vsixUrl(), auth(), state);

      assert.equal(shownMessages.length, 1);
      assert.deepEqual(executedCommands, []);
      assert.deepEqual(requests, ['/pipeline/restapi/app/info']);
    });

    it('offers nothing, if the platform has this build, or does not tell its commit', async () => {
      for (const serverCommit of [COMPONENT_VERSION, undefined]) {
        commit = serverCommit;

        await checkForUpdate(vsixUrl(), auth(), state);
      }

      assert.deepEqual(shownMessages, []);
      assert.equal(state.notified, false);
    });

    it('asks nothing of the platform, if the user is not signed in', async () => {
      await checkForUpdate(vsixUrl(), null, state);

      assert.deepEqual(requests, []);
    });

    it('says why, and installs nothing, if the update cannot be downloaded', async () => {
      vsixStatus = 401;
      messageAnswers.push('Update');

      await checkForUpdate(vsixUrl(), auth(), state);

      assert.deepEqual(shownMessages[1], {
        kind: 'error',
        message: 'Cloud Pipeline: Failed to download update: HTTP 401',
        items: [],
      });
      assert.deepEqual(executedCommands, []);
    });

    it('is silent, if the platform cannot be reached', async () => {
      await checkForUpdate(vsixUrl(), { ...auth(), apiUrl: 'http://127.0.0.1:1/pipeline/restapi' }, state);

      assert.deepEqual(shownMessages, []);
    });
  });

  describe('checkForUpdatesNow, the Check for Updates command', () => {
    it('offers the update, and installs it', async () => {
      messageAnswers.push('Update', 'Reload');

      await checkForUpdatesNow(vsixUrl(), auth(), state);

      assert.equal(shownMessages[0].message, 'A new version of the Cloud Pipeline extension is available (installed: 0.0.0.00000000).');
      assert.deepEqual(installed, [VSIX]);
    });

    it('offers the update again, after the user picked Later, and then the check every 10 minutes does not', async () => {
      messageAnswers.push('Later', 'Later');

      await checkForUpdate(vsixUrl(), auth(), state);
      await checkForUpdatesNow(vsixUrl(), auth(), state);
      await checkForUpdate(vsixUrl(), auth(), state);

      assert.deepEqual(
        shownMessages.map((m) => m.items),
        [
          ['Update', 'Later'],
          ['Update', 'Later'],
        ]
      );
    });

    it('says the extension is up to date, if the platform has this build', async () => {
      commit = COMPONENT_VERSION;

      await checkForUpdatesNow(vsixUrl(), auth(), state);

      assert.deepEqual(shownMessages, [
        { kind: 'info', message: 'Cloud Pipeline: The extension is up to date (0.0.0.00000000).', items: [] },
      ]);
    });

    it('says it cannot check, if the platform does not tell the build of the extension', async () => {
      commit = undefined;

      await checkForUpdatesNow(vsixUrl(), auth(), state);

      assert.match(shownMessages[0].message, /does not tell which build of the extension it has/);
      assert.deepEqual(executedCommands, []);
    });

    it('says why, if the platform cannot be reached', async () => {
      await checkForUpdatesNow(vsixUrl(), { ...auth(), apiUrl: 'http://127.0.0.1:1/pipeline/restapi' }, state);

      assert.equal(shownMessages.length, 1);
      assert.equal(shownMessages[0].kind, 'error');
      assert.match(shownMessages[0].message, /^Cloud Pipeline: Could not check for updates: /);
    });

    it('offers to sign in, if the user is not signed in', async () => {
      messageAnswers.push('Sign in');

      await checkForUpdatesNow(vsixUrl(), null, state);

      assert.deepEqual(shownMessages, [
        { kind: 'info', message: 'Cloud Pipeline: Sign in to check for updates.', items: ['Sign in'] },
      ]);
      assert.deepEqual(executedCommands, [['cloudPipeline.signIn']]);
      assert.deepEqual(requests, []);
    });

    it('says the extension gets no updates, if it has no update URL', async () => {
      await checkForUpdatesNow(undefined, auth(), state);

      assert.deepEqual(shownMessages, [
        {
          kind: 'info',
          message: 'Cloud Pipeline: This extension does not get updates. Install it from the platform to get them.',
          items: [],
        },
      ]);
      assert.deepEqual(requests, []);
    });

    it('offers to sign in again, if the platform does not accept the token', async () => {
      infoStatus = 401;
      messageAnswers.push('Sign in');

      await checkForUpdatesNow(vsixUrl(), auth(), state);

      assert.deepEqual(shownMessages, [
        {
          kind: 'info',
          message: 'Cloud Pipeline session expired or forbidden. Sign in again to check for updates.',
          items: ['Sign in'],
        },
      ]);
      assert.deepEqual(executedCommands, [['cloudPipeline.signIn']]);
    });

    it('says why, and stops waiting, if the platform does not answer', async () => {
      infoStatus = 'hang';

      await checkForUpdatesNow(vsixUrl(), auth(), state, 50);

      assert.deepEqual(shownMessages, [
        { kind: 'error', message: 'Cloud Pipeline: Could not check for updates: the platform does not answer', items: [] },
      ]);
    });

    it('shows no second offer, while the user has not answered the first one', async () => {
      let answer: (value: string | undefined) => void = () => undefined;
      const record = window.showInformationMessage;
      mock.method(window, 'showInformationMessage', (message: string, ...items: string[]) =>
        items.includes('Update')
          ? (record(message, ...items), new Promise<string | undefined>((resolve) => (answer = resolve)))
          : record(message, ...items)
      );

      const automatic = checkForUpdate(vsixUrl(), auth(), state);
      while (!state.offering) {
        await new Promise((resolve) => setImmediate(resolve));
      }
      await checkForUpdatesNow(vsixUrl(), auth(), state);
      answer('Later');
      await automatic;

      assert.equal(shownMessages.length, 1);
      assert.equal(state.offering, false);
    });

    it('shows one offer, if the check every 10 minutes and the command wait for the platform at once', async () => {
      const answers: ((value: string | undefined) => void)[] = [];
      const record = window.showInformationMessage;
      mock.method(window, 'showInformationMessage', (message: string, ...items: string[]) =>
        items.includes('Update')
          ? (record(message, ...items), new Promise<string | undefined>((resolve) => answers.push(resolve)))
          : record(message, ...items)
      );

      const both = Promise.all([checkForUpdate(vsixUrl(), auth(), state), checkForUpdatesNow(vsixUrl(), auth(), state)]);
      while (requests.length < 2 || !state.offering) {
        await new Promise((resolve) => setImmediate(resolve));
      }
      await new Promise((resolve) => setTimeout(resolve, 50));
      answers.forEach((answer) => answer('Later'));
      await both;

      assert.equal(shownMessages.filter((m) => m.items.includes('Update')).length, 1);
      assert.equal(state.offering, false);
    });
  });
});

describe('downloadFile', () => {
  let dir: string;

  beforeEach(() => {
    dir = mkdtempSync(join(tmpdir(), 'cp-download-'));
  });

  afterEach(() => {
    rmSync(dir, { recursive: true, force: true });
  });

  it('leaves no file, if the address cannot be reached', async () => {
    const dest = join(dir, 'update.vsix');

    await assert.rejects(downloadFile('http://127.0.0.1:1/cloud-pipeline-remote.vsix', dest));

    assert.equal(existsSync(dest), false);
  });
});

describe('startUpdateChecker', () => {
  function context(): vscodeTypes.ExtensionContext {
    return { subscriptions: [] } as unknown as vscodeTypes.ExtensionContext;
  }

  // The extension .env is read once per process: the test without it goes first.
  it('does not check, if the extension has no update URL', () => {
    const ctx = context();

    startUpdateChecker(ctx);

    assert.equal(ctx.subscriptions.length, 0);
  });

  it('checks, until the extension is deactivated, if the extension has an update URL', () => {
    const root = mkdtempSync(join(tmpdir(), 'cp-extension-'));
    try {
      writeFileSync(join(root, '.env'), 'CLOUD_PIPELINE_VSIX_UPDATE_URL=https://cp.example.com/pipeline/cloud-pipeline-remote.vsix\n');
      loadExtensionEnv(root);
      const ctx = context();

      startUpdateChecker(ctx);

      assert.equal(ctx.subscriptions.length, 1);
      // Stops both timers: this test process could not exit otherwise.
      ctx.subscriptions[0].dispose();
    } finally {
      rmSync(root, { recursive: true, force: true });
    }
  });
});

describe('the update commands', () => {
  // The deploy rebrands a command title by replacing "Cloud Pipeline" in package.json.
  it('are titled "Cloud Pipeline: ...", so a branded extension names them after its brand', () => {
    const manifest = JSON.parse(readFileSync(join(__dirname, '..', '..', 'package.json'), 'utf8')) as {
      contributes: { commands: { command: string; title: string }[] };
      activationEvents: string[];
    };
    const titles = Object.fromEntries(manifest.contributes.commands.map((c) => [c.command, c.title]));

    assert.equal(titles['cloudPipeline.checkForUpdates'], 'Cloud Pipeline: Check for Updates');
    assert.equal(titles['cloudPipeline.showVersion'], 'Cloud Pipeline: Show Version');
    assert.ok(manifest.activationEvents.includes('onCommand:cloudPipeline.checkForUpdates'));
  });
});
