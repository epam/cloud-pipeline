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
import { spawnSync } from 'node:child_process';
import { EventEmitter } from 'node:events';
import { chmodSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import type { AddressInfo } from 'node:net';
import { tmpdir, userInfo } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, it, mock } from 'node:test';
import { Server, utils } from 'ssh2';
import type { Client, Connection, SFTPWrapper } from 'ssh2';
import { authorizeKeyScript, provisionPasswordlessKey, readRunEnv } from '../keyProvisioning';
import type { MachineSettingsRequest } from '../remoteMachineSettings';
import { RUN_ENV_PROBE_COMMAND } from '../remoteWorkspacePath';
import { openTunnelSocket } from '../tunnel';
import { startFakeEdge } from './support/fakeEdge';

class FakeStream extends EventEmitter {
  readonly stderr = new EventEmitter();
}

type ExecResult = { code: number; stdout?: string; stderr?: string } | Error;

/** An ssh2 client whose `exec` records the command and answers with `result`. */
function fakeClient(result: ExecResult, commands: string[]): Client {
  return {
    exec(cmd: string, callback: (err: Error | undefined, stream?: FakeStream) => void) {
      commands.push(cmd);
      if (result instanceof Error) {
        callback(result);
        return;
      }
      const stream = new FakeStream();
      callback(undefined, stream);
      setImmediate(() => {
        if (result.stdout) {
          stream.emit('data', Buffer.from(result.stdout));
        }
        if (result.stderr) {
          stream.stderr.emit('data', Buffer.from(result.stderr));
        }
        stream.emit('close', result.code);
      });
    },
  } as unknown as Client;
}

describe('readRunEnv', () => {
  let warn: ReturnType<typeof mock.method>;

  beforeEach(() => {
    warn = mock.method(console, 'warn', () => undefined);
  });

  afterEach(() => {
    mock.restoreAll();
  });

  it('reads OWNER, OWNER_HOME and CP_VSCODE_WORKSPACE_DIR with the probe command', async () => {
    const commands: string[] = [];
    const client = fakeClient(
      {
        code: 0,
        stdout:
          'CP_OWNER=U1037187\nCP_OWNER_HOME=/data/users/U1037187\n' +
          'CP_PROBE_WORKSPACE_DIR=/data/projects/p1\nCP_PROBE_WORKSPACE_DIR_USABLE=1\n',
      },
      commands
    );

    assert.deepEqual(await readRunEnv(client, 42), {
      owner: 'U1037187',
      ownerHome: '/data/users/U1037187',
      workspaceDir: '/data/projects/p1',
      workspaceDirUsable: true,
    });
    assert.deepEqual(commands, [RUN_ENV_PROBE_COMMAND]);
    assert.equal(warn.mock.callCount(), 0);
  });

  it('has no result, and warns, if the probe does not answer in time', async () => {
    const hanging = { exec: (_cmd: string, _callback: unknown) => undefined } as unknown as Client;

    assert.equal(await readRunEnv(hanging, 42, 20), undefined);
    assert.equal(warn.mock.callCount(), 1);
    assert.match(String(warn.mock.calls[0].arguments[0]), /run 42.*no answer in 20 ms/);
  });

  it('has no result, and warns, if the command fails', async () => {
    const client = fakeClient({ code: 1, stderr: 'sh: printf: not found' }, []);

    assert.equal(await readRunEnv(client, 42), undefined);
    assert.equal(warn.mock.callCount(), 1);
    assert.match(String(warn.mock.calls[0].arguments[0]), /run 42.*exit 1: sh: printf: not found/);
  });

  it('has no result, and warns, if the command cannot be run', async () => {
    const client = fakeClient(new Error('channel open failure'), []);

    assert.equal(await readRunEnv(client, 42), undefined);
    assert.equal(warn.mock.callCount(), 1);
    assert.match(String(warn.mock.calls[0].arguments[0]), /channel open failure/);
  });
});

const RUN_USER = 'U1037187';
const RUN_PASSWORD = 'U1037187';
const RUN_HOME = '/home/U1037187';
const { OPEN_MODE, STATUS_CODE } = utils.sftp;

/** What the fake run answers to the probe of OWNER and OWNER_HOME. */
type ProbeReply = { code: number; stdout?: string };

interface FakeRun {
  port: number;
  commands: string[];
  /** The files key provisioning wrote over SFTP, by path. */
  written: Map<string, string>;
  close(): Promise<void>;
}

/** The files key provisioning reads from the run over SFTP. */
function runFile(filename: string): string | undefined {
  if (filename === '/etc/ssh/ssh_host_rsa_key.pub') {
    return 'ssh-rsa AAAAHOSTKEY root@run\n';
  }
  if (filename.startsWith(`${RUN_HOME}/.pipe/.keys/`)) {
    return filename.endsWith('.pub') ? 'ssh-rsa AAAAUSERKEY\n' : 'PRIVATE KEY\n';
  }
  return undefined;
}

/** Serves the run files, and keeps what is written to `written`, and the folders made, in the home folder. */
function serveRunFiles(sftp: SFTPWrapper, written: Map<string, string>): void {
  const opened = new Map<string, Buffer>();
  const writing = new Map<string, { filename: string; chunks: Buffer[] }>();
  const dirs = new Set<string>([RUN_HOME]);
  let nextHandle = 0;
  sftp.on('OPEN', (reqId, filename, flags) => {
    if (flags & OPEN_MODE.WRITE) {
      const handle = Buffer.from(String(nextHandle++));
      writing.set(handle.toString(), { filename, chunks: [] });
      sftp.handle(reqId, handle);
      return;
    }
    const text = written.get(filename) ?? runFile(filename);
    if (text === undefined) {
      sftp.status(reqId, STATUS_CODE.NO_SUCH_FILE);
      return;
    }
    const handle = Buffer.from(String(nextHandle++));
    opened.set(handle.toString(), Buffer.from(text));
    sftp.handle(reqId, handle);
  });
  sftp.on('FSTAT', (reqId, handle) => {
    const data = opened.get(handle.toString());
    if (data === undefined) {
      sftp.status(reqId, STATUS_CODE.FAILURE);
      return;
    }
    sftp.attrs(reqId, { mode: 0o100600, uid: 0, gid: 0, size: data.length, atime: 0, mtime: 0 });
  });
  sftp.on('READ', (reqId, handle, offset, len) => {
    const data = opened.get(handle.toString());
    if (data === undefined || offset >= data.length) {
      sftp.status(reqId, STATUS_CODE.EOF);
      return;
    }
    sftp.data(reqId, data.subarray(offset, offset + len));
  });
  sftp.on('WRITE', (reqId, handle, _offset, data) => {
    writing.get(handle.toString())?.chunks.push(Buffer.from(data));
    sftp.status(reqId, STATUS_CODE.OK);
  });
  sftp.on('MKDIR', (reqId, path) => {
    if (dirs.has(path)) {
      sftp.status(reqId, STATUS_CODE.FAILURE);
      return;
    }
    dirs.add(path);
    sftp.status(reqId, STATUS_CODE.OK);
  });
  sftp.on('STAT', (reqId, path) => {
    if (!dirs.has(path)) {
      sftp.status(reqId, STATUS_CODE.NO_SUCH_FILE);
      return;
    }
    sftp.attrs(reqId, { mode: 0o040755, uid: 0, gid: 0, size: 0, atime: 0, mtime: 0 });
  });
  sftp.on('CLOSE', (reqId, handle) => {
    const file = writing.get(handle.toString());
    if (file) {
      written.set(file.filename, Buffer.concat(file.chunks).toString('utf8'));
      writing.delete(handle.toString());
    }
    opened.delete(handle.toString());
    sftp.status(reqId, STATUS_CODE.OK);
  });
}

function execReply(command: string, probe: ProbeReply): ProbeReply {
  if (command.startsWith('getent passwd')) {
    return { code: 0, stdout: `${RUN_HOME}\n` };
  }
  if (command === RUN_ENV_PROBE_COMMAND) {
    return probe;
  }
  return command.includes('ssh-keygen') ? { code: 0 } : { code: 127 };
}

/** An SSH server on 127.0.0.1 that plays a run: it answers the commands and SFTP reads of key provisioning. */
async function startFakeRun(probe: ProbeReply): Promise<FakeRun> {
  const commands: string[] = [];
  const written = new Map<string, string>();
  const connections: Connection[] = [];
  const server = new Server({ hostKeys: [utils.generateKeyPairSync('ed25519').private] }, (connection) => {
    connections.push(connection);
    connection.on('authentication', (ctx) => {
      if (ctx.method === 'password' && ctx.username === RUN_USER && ctx.password === RUN_PASSWORD) {
        ctx.accept();
      } else {
        ctx.reject(['password']);
      }
    });
    connection.on('ready', () => {
      connection.on('session', (acceptSession) => {
        const session = acceptSession();
        session.on('exec', (acceptExec, _reject, info) => {
          commands.push(info.command);
          const reply = execReply(info.command, probe);
          const stream = acceptExec();
          if (reply.stdout) {
            stream.write(reply.stdout);
          }
          stream.exit(reply.code);
          stream.end();
        });
        session.on('sftp', (acceptSftp) => serveRunFiles(acceptSftp(), written));
      });
    });
    connection.on('error', () => undefined);
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  return {
    port: (server.address() as AddressInfo).port,
    commands,
    written,
    close: () =>
      new Promise<void>((resolve) => {
        connections.forEach((c) => c.end());
        server.close(() => resolve());
      }),
  };
}

describe('provisionPasswordlessKey', () => {
  let keysDir: string;
  let warn: ReturnType<typeof mock.method>;

  beforeEach(() => {
    keysDir = mkdtempSync(join(tmpdir(), 'cp-keys-'));
    warn = mock.method(console, 'warn', () => undefined);
  });

  afterEach(() => {
    mock.restoreAll();
    rmSync(keysDir, { recursive: true, force: true });
  });

  async function provision(probe: ProbeReply, machineSettings?: MachineSettingsRequest) {
    const run = await startFakeRun(probe);
    try {
      const result = await provisionPasswordlessKey(
        { host: '127.0.0.1', port: run.port, username: RUN_USER, password: RUN_PASSWORD, readyTimeout: 10000 },
        42,
        keysDir,
        [RUN_USER],
        RUN_USER,
        machineSettings
      );
      return { result, commands: run.commands, written: run.written };
    } finally {
      await run.close();
    }
  }

  it('returns OWNER, OWNER_HOME and CP_VSCODE_WORKSPACE_DIR, read in the SSH session of the key provisioning', async () => {
    const { result, commands } = await provision({
      code: 0,
      stdout:
        'CP_OWNER=U1037187\nCP_OWNER_HOME=/data/users/U1037187\n' +
        'CP_PROBE_WORKSPACE_DIR=/data/projects/p1\nCP_PROBE_WORKSPACE_DIR_USABLE=1\n',
    });

    assert.deepEqual(result.runEnv, {
      owner: 'U1037187',
      ownerHome: '/data/users/U1037187',
      workspaceDir: '/data/projects/p1',
      workspaceDirUsable: true,
    });
    assert.ok(commands.includes(RUN_ENV_PROBE_COMMAND));
    assert.equal(result.sshConfigUser, RUN_USER);
    assert.equal(result.hostRsaPubKeyBody, 'ssh-rsa AAAAHOSTKEY');
    assert.equal(readFileSync(result.privateKeyPath, 'utf8'), 'PRIVATE KEY\n');
    assert.equal(warn.mock.callCount(), 0);
  });

  it('still provisions the key, with no OWNER_HOME, if the probe fails', async () => {
    const { result } = await provision({ code: 1 });

    assert.equal(result.runEnv, undefined);
    assert.equal(result.hostRsaPubKeyBody, 'ssh-rsa AAAAHOSTKEY');
    assert.equal(readFileSync(result.privateKeyPath, 'utf8'), 'PRIVATE KEY\n');
    assert.equal(warn.mock.callCount(), 1);
  });

  it('provisions the key over a stream opened through the EDGE, with no local port', async () => {
    const run = await startFakeRun({ code: 1 });
    const edge = await startFakeEdge({ credentials: 'alice:key-1' });
    try {
      const sock = await openTunnelSocket(
        { kind: 'edge', edgeHost: '127.0.0.1', edgePort: edge.port, host: '127.0.0.1', port: run.port },
        { user: 'alice', password: 'key-1' }
      );
      const result = await provisionPasswordlessKey(
        { sock, username: RUN_USER, password: RUN_PASSWORD, readyTimeout: 10000 },
        42,
        keysDir,
        [RUN_USER],
        RUN_USER
      );
      sock.destroy();
      assert.equal(result.hostRsaPubKeyBody, 'ssh-rsa AAAAHOSTKEY');
      assert.equal(readFileSync(result.privateKeyPath, 'utf8'), 'PRIVATE KEY\n');
      assert.deepEqual(edge.requests, [{ target: `127.0.0.1:${run.port}`, credentials: 'alice:key-1' }]);
    } finally {
      await edge.close();
      await run.close();
    }
  });

  it('adds the machine settings to the editor server folder in the home folder of the SSH user', async () => {
    const settings = { 'search.followSymlinks': false, 'files.exclude': { '**/cloud-data': true } };

    const { result, written } = await provision({ code: 1 }, { serverDirName: '.vscode-server', settings });

    assert.deepEqual(JSON.parse(written.get(`${RUN_HOME}/.vscode-server/data/Machine/settings.json`) ?? ''), settings);
    assert.equal(result.hostRsaPubKeyBody, 'ssh-rsa AAAAHOSTKEY');
  });

  it('writes no machine settings, if none are asked for', async () => {
    const { written } = await provision({ code: 1 });

    assert.deepEqual([...written.keys()], []);
  });
});

describe('authorizeKeyScript', () => {
  // The script chowns ~/.ssh to the user when it runs as root, so the users are this process's own.
  const USER = userInfo().username;
  const OTHER_USER = 'cp-test-other-user';
  let root: string;

  beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), 'cp-authorize-'));
    mkdirSync(join(root, 'bin'));
    // ssh-keygen and getent of the run: the key pair is generated at -f, and a user's home is <root>/home/<user>.
    writeFileSync(
      join(root, 'bin', 'ssh-keygen'),
      '#!/bin/sh\nwhile [ "$1" != "-f" ]; do shift; done\n' +
        '[ -n "$CP_TEST_KEYGEN_FAILS" ] && exit 1\n' +
        'echo "PRIVATE KEY" > "$2"\necho "ssh-rsa AAAAUSERKEY" > "$2.pub"\n'
    );
    writeFileSync(join(root, 'bin', 'getent'), `#!/bin/sh\necho "$2:x:0:0::${root}/home/$2:/bin/sh"\n`);
    chmodSync(join(root, 'bin', 'ssh-keygen'), 0o755);
    chmodSync(join(root, 'bin', 'getent'), 0o755);
    mkdirSync(join(root, 'home'));
    mkdirSync(join(root, 'cp_auth_keys'));
  });

  afterEach(() => {
    rmSync(root, { recursive: true, force: true });
  });

  /** Runs the script for `users`, with the key pair in the home folder of the first one. */
  function run(users: string[], env: Record<string, string> = {}) {
    const keyPath = join(root, 'home', users[0], '.pipe', '.keys', 'vscode-cp-42');
    const script = authorizeKeyScript(keyPath, `${keyPath}.pub`, users, join(root, 'cp_auth_keys'));
    return spawnSync('bash', ['-c', script], {
      encoding: 'utf8',
      env: { ...process.env, PATH: `${join(root, 'bin')}:${process.env.PATH}`, ...env },
    });
  }

  function localStore(user: string): string {
    return join(root, 'cp_auth_keys', user, 'authorized_keys');
  }

  function homeAuthorizedKeys(user: string): string {
    return join(root, 'home', user, '.ssh', 'authorized_keys');
  }

  it('adds the key to the local store of the run and to ~/.ssh/authorized_keys', () => {
    mkdirSync(join(root, 'cp_auth_keys', USER));

    const result = run([USER]);

    assert.equal(result.status, 0, result.stderr);
    assert.equal(readFileSync(localStore(USER), 'utf8'), 'ssh-rsa AAAAUSERKEY\n');
    assert.equal(readFileSync(homeAuthorizedKeys(USER), 'utf8'), 'ssh-rsa AAAAUSERKEY\n');
  });

  it('adds the key to ~/.ssh/authorized_keys only, if the run has no local store for the user', () => {
    const result = run([USER]);

    assert.equal(result.status, 0, result.stderr);
    assert.equal(existsSync(join(root, 'cp_auth_keys', USER)), false);
    assert.equal(readFileSync(homeAuthorizedKeys(USER), 'utf8'), 'ssh-rsa AAAAUSERKEY\n');
  });

  it('adds the key to the local store, and does not fail, if ~/.ssh cannot be written', () => {
    mkdirSync(join(root, 'cp_auth_keys', USER));
    mkdirSync(join(root, 'home', USER));
    // A file in place of ~/.ssh: no user, root included, can make the folder, as on a root-squashed NFS home.
    writeFileSync(join(root, 'home', USER, '.ssh'), '');

    const result = run([USER]);

    assert.equal(result.status, 0, result.stderr);
    assert.equal(readFileSync(localStore(USER), 'utf8'), 'ssh-rsa AAAAUSERKEY\n');
  });

  it('still authorizes the other users, if one of them cannot be authorized', () => {
    mkdirSync(join(root, 'home', OTHER_USER));
    writeFileSync(join(root, 'home', OTHER_USER, '.ssh'), '');
    mkdirSync(join(root, 'cp_auth_keys', USER));

    const result = run([OTHER_USER, USER]);

    assert.equal(result.status, 0, result.stderr);
    assert.equal(readFileSync(localStore(USER), 'utf8'), 'ssh-rsa AAAAUSERKEY\n');
    assert.equal(readFileSync(homeAuthorizedKeys(USER), 'utf8'), 'ssh-rsa AAAAUSERKEY\n');
  });

  it('fails, if the key cannot be generated', () => {
    const result = run([USER], { CP_TEST_KEYGEN_FAILS: '1' });

    assert.notEqual(result.status, 0);
  });
});
