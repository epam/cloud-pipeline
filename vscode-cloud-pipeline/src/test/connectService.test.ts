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
import { existsSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, it, mock } from 'node:test';
import { CloudPipelineApi } from '../api';
import { clearPipeAuthInvalidation, isPipeAuthInvalidated } from '../authState';
import { listConnectedRunIds } from '../config';
import {
  claimProxyAuthFailures,
  isRunConnected,
  openRemoteWindow,
  remoteMachineSettingsRequest,
  refreshRunSshConfigs,
  resetProxyAuthNotices,
  sshHostAlias,
  startTunnelMonitors,
  stopTunnelForRun,
  writeRunSshConfig,
} from '../connectService';
import type { KeyProvisionResult } from '../keyProvisioning';
import { posixProxyCommand, ProxyRuntime, ProxyTarget } from '../proxyLaunch';
import type { RemoteRunEnv } from '../remoteWorkspacePath';
import { makeSignedInHome } from './support/fakeEdge';
import { executedCommands, settings, shownMessages, shownWarnings } from './support/vscode';

function keyResult(sshConfigUser: string, runEnv?: RemoteRunEnv): KeyProvisionResult {
  return {
    privateKeyPath: '/keys/vscode-cp-42',
    publicKeyPath: '/keys/vscode-cp-42.pub',
    sshConfigUser,
    hostRsaPubKeyBody: 'ssh-rsa AAAAHOSTKEY',
    runEnv,
  };
}

function openFolderCall(path: string): unknown[] {
  return ['vscode.openFolder', { scheme: 'vscode-remote', authority: 'ssh-remote+cp-run-42', path }, true];
}

describe('openRemoteWindow', () => {
  const runEnv: RemoteRunEnv = {
    owner: 'U1037187',
    ownerHome: '/data/users/U1037187',
    workspaceDir: '',
    workspaceDirUsable: false,
  };

  let warn: ReturnType<typeof mock.method>;

  beforeEach(() => {
    executedCommands.length = 0;
    shownWarnings.length = 0;
    warn = mock.method(console, 'warn', () => undefined);
  });

  afterEach(() => {
    mock.restoreAll();
  });

  it('opens OWNER_HOME of the run owner in a new Remote-SSH window', async () => {
    await openRemoteWindow('cp-run-42', keyResult('U1037187', runEnv), 42);
    assert.deepEqual(executedCommands, [openFolderCall('/data/users/U1037187')]);
    assert.deepEqual(shownWarnings, []);
  });

  it('opens /home/<user>, if OWNER_HOME could not be read', async () => {
    await openRemoteWindow('cp-run-42', keyResult('U1037187'), 42);
    assert.deepEqual(executedCommands, [openFolderCall('/home/U1037187')]);
  });

  it('opens /root for root', async () => {
    await openRemoteWindow('cp-run-42', keyResult('root', runEnv), 42);
    assert.deepEqual(executedCommands, [openFolderCall('/root')]);
  });

  it('opens CP_VSCODE_WORKSPACE_DIR, if the run asks for a folder the SSH user can open', async () => {
    await openRemoteWindow(
      'cp-run-42',
      keyResult('root', { ...runEnv, workspaceDir: '/data/projects/p1', workspaceDirUsable: true }),
      42
    );
    assert.deepEqual(executedCommands, [openFolderCall('/data/projects/p1')]);
    assert.deepEqual(shownWarnings, []);
    assert.equal(warn.mock.callCount(), 0);
  });

  it('opens the home folder, and says why, if the user cannot open CP_VSCODE_WORKSPACE_DIR', async () => {
    await openRemoteWindow(
      'cp-run-42',
      keyResult('U1037187', { ...runEnv, workspaceDir: '/data/private', workspaceDirUsable: false }),
      42
    );
    const message =
      'CP_VSCODE_WORKSPACE_DIR of run 42 (/data/private) is not opened for U1037187: ' +
      'it is not a folder this user can open. The home folder opens.';
    assert.deepEqual(executedCommands, [openFolderCall('/data/users/U1037187')]);
    assert.deepEqual(shownWarnings, [message]);
    assert.equal(warn.mock.callCount(), 1);
    assert.ok(String(warn.mock.calls[0].arguments[0]).endsWith(message));
  });

  it('opens the home folder, and says why, if CP_VSCODE_WORKSPACE_DIR could not be checked on the run', async () => {
    await openRemoteWindow('cp-run-42', keyResult('U1037187'), 42, '/data/projects/p1');
    assert.deepEqual(executedCommands, [openFolderCall('/home/U1037187')]);
    assert.deepEqual(shownWarnings, [
      'CP_VSCODE_WORKSPACE_DIR of run 42 (/data/projects/p1) is not opened for U1037187: ' +
        'it could not be checked on the run. The home folder opens.',
    ]);
  });

  it('shows no warning, if the run does not ask for a folder', async () => {
    await openRemoteWindow('cp-run-42', keyResult('U1037187'), 42);
    await openRemoteWindow('cp-run-42', keyResult('U1037187', runEnv), 42, '');
    assert.deepEqual(shownWarnings, []);
    assert.equal(warn.mock.callCount(), 0);
  });
});

describe('sshHostAlias', () => {
  afterEach(() => {
    delete settings['cloudPipeline.sshHostAliasPrefix'];
  });

  it('is cp-run-<run id> by default, and when the prefix setting is blank', () => {
    assert.equal(sshHostAlias(42), 'cp-run-42');
    settings['cloudPipeline.sshHostAliasPrefix'] = '  ';
    assert.equal(sshHostAlias(42), 'cp-run-42');
  });

  it('takes the prefix setting', () => {
    settings['cloudPipeline.sshHostAliasPrefix'] = 'dev-';
    assert.equal(sshHostAlias(42), 'dev-42');
  });
});

describe('the SSH host entry of a run', () => {
  const savedHome = process.env.HOME;
  let home: string;
  const runtime: ProxyRuntime = { exe: '/opt/code/code', script: '/ext/out/sshProxy.js', electron: true };
  const target: ProxyTarget = { runId: 42, host: '10.0.0.5', port: 22, edgeHost: 'edge.cp.example', edgePort: 443 };

  function configD(name: string): string {
    return join(home, '.ssh', 'config.d', name);
  }

  function write(platform: NodeJS.Platform = 'linux'): void {
    writeRunSshConfig({ runId: 42, hostAlias: 'cp-run-42', target, runtime, keyResult: keyResult('alice'), platform });
  }

  beforeEach(() => {
    home = makeSignedInHome('alice@cp.example');
    process.env.HOME = home;
  });

  afterEach(() => {
    process.env.HOME = savedHome;
    rmSync(home, { recursive: true, force: true });
  });

  it('runs the proxy helper from ProxyCommand, and checks the host key by the host alias', () => {
    write();
    const entry = readFileSync(configD('cloud-pipeline-42.conf'), 'utf8');
    assert.ok(entry.includes(`    ProxyCommand ${posixProxyCommand(runtime, target)}\n`));
    assert.ok(entry.includes('    HostKeyAlias cp-run-42\n'));
    assert.ok(entry.includes('    User alice\n'));
    assert.ok(entry.includes('    IdentityFile /keys/vscode-cp-42\n'));
    assert.equal(readFileSync(join(home, '.ssh', 'known_hosts.cp.42'), 'utf8'), 'cp-run-42 ssh-rsa AAAAHOSTKEY\n');
    assert.match(readFileSync(join(home, '.ssh', 'config'), 'utf8'), /^Include config\.d\/\*\.conf$/m);
    assert.equal(existsSync(configD('cloud-pipeline-42-proxy.cmd')), false);
  });

  it('runs the batch file wrapper from ProxyCommand on Windows', () => {
    write('win32');
    const wrapper = configD('cloud-pipeline-42-proxy.cmd');
    assert.match(readFileSync(wrapper, 'utf8'), /^set ELECTRON_RUN_AS_NODE=1\r$/m);
    assert.ok(readFileSync(configD('cloud-pipeline-42.conf'), 'utf8').includes(`    ProxyCommand "${wrapper}"\n`));
  });

  it('makes the run connected, for every window, until it is stopped', async () => {
    assert.equal(isRunConnected(42), false);
    write();
    assert.equal(isRunConnected(42), true);
    assert.deepEqual(listConnectedRunIds(), [42]);

    assert.equal(await stopTunnelForRun(42), true);
    assert.equal(isRunConnected(42), false);
    assert.deepEqual(listConnectedRunIds(), []);
    assert.equal(existsSync(join(home, '.ssh', 'known_hosts.cp.42')), false);
    assert.equal(await stopTunnelForRun(42), false);
  });

  it('stopping removes the Windows wrapper and an auth failure as well', async () => {
    write('win32');
    writeFileSync(configD('cloud-pipeline-42.auth-failed'), '{"statusCode":407}');
    await stopTunnelForRun(42);
    assert.equal(existsSync(configD('cloud-pipeline-42-proxy.cmd')), false);
    assert.equal(existsSync(configD('cloud-pipeline-42.auth-failed')), false);
  });

  it('clears an auth failure left from before', () => {
    writeFileSync(configD('cloud-pipeline-42.auth-failed'), '{"statusCode":407}');
    write();
    assert.deepEqual(claimProxyAuthFailures(), []);
  });

  describe('refreshRunSshConfigs', () => {
    const moved: ProxyRuntime = { exe: '/opt/code-new/code', script: '/home/a/.pipe/vscode/ssh-proxy-1.js', electron: true };

    it('writes the host entries again for the editor and extension now in use', async () => {
      write();
      assert.deepEqual(refreshRunSshConfigs(moved, 'linux'), [42]);
      const entry = readFileSync(configD('cloud-pipeline-42.conf'), 'utf8');
      assert.ok(entry.includes(`    ProxyCommand ${posixProxyCommand(moved, target)}\n`));
      assert.ok(entry.includes('    User alice\n'));
      assert.deepEqual(refreshRunSshConfigs(moved, 'linux'), []);
    });

    it('writes the Windows wrapper again', async () => {
      write('win32');
      assert.deepEqual(refreshRunSshConfigs(moved, 'win32'), [42]);
      assert.ok(readFileSync(configD('cloud-pipeline-42-proxy.cmd'), 'utf8').includes('"/opt/code-new/code"'));
    });

    it('leaves a host entry of an older version as it is: a window on that version may still use it', async () => {
      const old = 'Host cp-run-41\n    HostName 127.0.0.1\n    Port 40000\n';
      writeFileSync(configD('cloud-pipeline-41.conf'), old);
      write();
      assert.deepEqual(refreshRunSshConfigs(moved, 'linux'), [42]);
      assert.equal(readFileSync(configD('cloud-pipeline-41.conf'), 'utf8'), old);
    });

    it('leaves no temporary file behind', async () => {
      write();
      refreshRunSshConfigs(moved, 'linux');
      assert.deepEqual(readdirSync(configD('')).filter((n) => n.endsWith('.tmp')), []);
    });
  });

  describe('claimProxyAuthFailures', () => {
    it('takes each auth failure once, with its status code', () => {
      writeFileSync(configD('cloud-pipeline-42.auth-failed'), '{"statusCode":407}');
      writeFileSync(configD('cloud-pipeline-43.auth-failed'), 'not json');
      assert.deepEqual(claimProxyAuthFailures(), [
        { runId: 42, statusCode: 407 },
        { runId: 43, statusCode: 401 },
      ]);
      assert.deepEqual(claimProxyAuthFailures(), []);
      assert.equal(existsSync(configD('cloud-pipeline-42.auth-failed')), false);
    });
  });

  describe('startTunnelMonitors', () => {
    let changes: number;
    let monitors: { dispose(): void };

    beforeEach(() => {
      changes = 0;
      shownMessages.length = 0;
      clearPipeAuthInvalidation();
      resetProxyAuthNotices();
      mock.timers.enable({ apis: ['setInterval'] });
      monitors = startTunnelMonitors(() => changes++);
    });

    afterEach(() => {
      monitors.dispose();
      mock.timers.reset();
      mock.restoreAll();
    });

    const shown = (kind: 'info' | 'error') => shownMessages.filter((m) => m.kind === kind).map((m) => m.message);

    async function settle(): Promise<void> {
      for (let i = 0; i < 10; i++) {
        await new Promise((resolve) => setImmediate(resolve));
      }
    }

    it('tells the user to sign in when a helper is rejected by the EDGE, once per run until the next sign-in', () => {
      writeFileSync(configD('cloud-pipeline-42.auth-failed'), '{"statusCode":407}');
      mock.timers.tick(5000);
      assert.equal(shown('error').length, 1);
      assert.match(shown('error')[0], /run 42 — proxy authentication failed \(HTTP 407\).*Sign in again/);
      assert.equal(isPipeAuthInvalidated(), true);
      assert.equal(changes, 1);

      writeFileSync(configD('cloud-pipeline-42.auth-failed'), '{"statusCode":407}');
      mock.timers.tick(5000);
      assert.equal(shown('error').length, 1);

      resetProxyAuthNotices();
      writeFileSync(configD('cloud-pipeline-42.auth-failed'), '{"statusCode":407}');
      mock.timers.tick(5000);
      assert.equal(shown('error').length, 2);
    });

    it('removes the host entries of runs that have ended, and keeps the others', async () => {
      writeRunSshConfig({ runId: 42, hostAlias: 'cp-run-42', target, runtime, keyResult: keyResult('alice') });
      writeRunSshConfig({ runId: 43, hostAlias: 'cp-run-43', target: { ...target, runId: 43 }, runtime, keyResult: keyResult('alice') });
      writeRunSshConfig({ runId: 44, hostAlias: 'cp-run-44', target: { ...target, runId: 44 }, runtime, keyResult: keyResult('alice') });
      const statuses: Record<number, string | Error> = { 42: 'STOPPED', 43: 'PAUSED', 44: new Error('network') };
      mock.method(CloudPipelineApi.prototype, 'getRun', async (runId: number) => {
        const status = statuses[runId];
        if (status instanceof Error) {
          throw status;
        }
        return { id: runId, status };
      });

      mock.timers.tick(60000);
      await settle();

      assert.deepEqual(listConnectedRunIds(), [43, 44]);
      assert.deepEqual(shown('info'), ['Cloud Pipeline: Run 42 has ended (status: STOPPED). SSH tunnel closed.']);
      assert.equal(changes, 1);
    });
  });
});

describe('remoteMachineSettingsRequest', () => {
  const VALUES = { 'search.followSymlinks': false, 'files.exclude': { '**/cloud-data': true } };

  function config(settings: Record<string, unknown>) {
    return { get: <T>(key: string): T | undefined => settings[key] as T | undefined };
  }

  it('asks for the configured values, in the server folder of the editor', () => {
    assert.deepEqual(remoteMachineSettingsRequest(config({ 'remoteMachineSettings.values': VALUES })), {
      serverDirName: '.vscode-server',
      settings: VALUES,
    });
  });

  it('asks for nothing, if it is turned off', () => {
    assert.equal(
      remoteMachineSettingsRequest(
        config({ 'remoteMachineSettings.enabled': false, 'remoteMachineSettings.values': VALUES })
      ),
      undefined
    );
  });

  it('asks for nothing, if there are no values', () => {
    assert.equal(remoteMachineSettingsRequest(config({ 'remoteMachineSettings.values': {} })), undefined);
    assert.equal(remoteMachineSettingsRequest(config({})), undefined);
  });
});
