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
import { spawn } from 'node:child_process';
import { existsSync, readFileSync, rmSync, unlinkSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { PassThrough } from 'node:stream';
import { afterEach, beforeEach, describe, it } from 'node:test';
import { posixProxyCommand } from '../proxyLaunch';
import { parseHelperArgs, runTunnel } from '../sshProxy';
import { TunnelRoute } from '../tunnel';
import { fakeAccessKey, FakeEdge, FakeRunPort, makeSignedInHome, startEchoServer, startFakeEdge } from './support/fakeEdge';

const HELPER_SCRIPT = join(__dirname, '..', 'sshProxy.js');
const GREETING = 'SSH-2.0-OpenSSH_9.9\r\n';

describe('parseHelperArgs', () => {
  it('reads an EDGE route, and ignores the editor flag', () => {
    assert.deepEqual(
      parseHelperArgs([
        '--ms-enable-electron-run-as-node', '--run', '42', '--host', '10.0.0.5', '--port', '22',
        '--edge-host', 'edge.cp.example', '--edge-port', '443',
      ]),
      { kind: 'tunnel', runId: 42, route: { kind: 'edge', edgeHost: 'edge.cp.example', edgePort: 443, host: '10.0.0.5', port: 22 } }
    );
  });

  it('reads a direct route when there is no EDGE', () => {
    assert.deepEqual(parseHelperArgs(['--run', '42', '--host', '10.0.0.5', '--port', '22']), {
      kind: 'tunnel',
      runId: 42,
      route: { kind: 'direct', host: '10.0.0.5', port: 22 },
    });
  });

  it('reads --probe', () => {
    assert.deepEqual(parseHelperArgs(['--ms-enable-electron-run-as-node', '--probe']), { kind: 'probe' });
  });

  it('refuses a missing run, host or value, and a bad port', () => {
    assert.throws(() => parseHelperArgs(['--host', 'h', '--port', '22']), /--run/);
    assert.throws(() => parseHelperArgs(['--run', '42', '--port', '22']), /--host/);
    assert.throws(() => parseHelperArgs(['--run', '42', '--host', 'h', '--port', '0']), /--port/);
    assert.throws(() => parseHelperArgs(['--run', '42', '--host', 'h', '--port', '22', '--edge-host', 'e']), /--edge-port/);
    assert.throws(() => parseHelperArgs(['--run', '42', '--host']), /needs a value/);
  });
});

/** Collects what is written to a stream, and resolves once it holds `expected`. */
function collector() {
  const stream = new PassThrough();
  let text = '';
  const waiters: { expected: string; resolve: () => void }[] = [];
  stream.on('data', (d: Buffer) => {
    text += d.toString('utf8');
    waiters.filter((w) => text.includes(w.expected)).forEach((w) => w.resolve());
  });
  return {
    stream,
    text: () => text,
    waitFor: (expected: string) =>
      new Promise<void>((resolve) => (text.includes(expected) ? resolve() : waiters.push({ expected, resolve }))),
  };
}

describe('runTunnel', () => {
  const savedHome = process.env.HOME;
  let home: string;
  let edge: FakeEdge;
  let run: FakeRunPort;
  let route: TunnelRoute;

  function hostEntry(): string {
    return join(home, '.ssh', 'config.d', 'cloud-pipeline-42.conf');
  }

  function authFailedMarker(): string {
    return join(home, '.ssh', 'config.d', 'cloud-pipeline-42.auth-failed');
  }

  beforeEach(async () => {
    home = makeSignedInHome('alice@cp.example');
    process.env.HOME = home;
    writeFileSync(hostEntry(), 'Host cp-run-42\n');
    run = await startEchoServer(GREETING);
    edge = await startFakeEdge({ credentials: `alice:${JSON.parse(readFileSync(join(home, '.pipe', 'config.json'), 'utf8')).access_key}` });
    route = { kind: 'edge', edgeHost: '127.0.0.1', edgePort: edge.port, host: '127.0.0.1', port: run.port };
  });

  afterEach(async () => {
    process.env.HOME = savedHome;
    await edge.close();
    await run.close();
    rmSync(home, { recursive: true, force: true });
  });

  it('carries the stream through the EDGE, with the access key from ~/.pipe/config.json, until ssh closes it', async () => {
    const stdin = new PassThrough();
    const stdout = collector();
    const stderr = collector();
    const exit = runTunnel(42, route, { stdin, stdout: stdout.stream, stderr: stderr.stream });

    await stdout.waitFor(GREETING);
    stdin.write('ping');
    await stdout.waitFor('ping');
    stdin.end();

    assert.equal(await exit, 0);
    assert.equal(stdout.text(), `${GREETING}ping`);
    assert.equal(edge.requests.length, 1);
    assert.equal(edge.requests[0].credentials.startsWith('alice:'), true);
  });

  it('reads the access key again on each connection', async () => {
    const rotated = fakeAccessKey('alice@cp.example', 7200);
    writeFileSync(join(home, '.pipe', 'config.json'), JSON.stringify({ api: 'https://cp.example/restapi', access_key: rotated }));
    const stdin = new PassThrough();
    const exit = runTunnel(42, route, { stdin, stdout: collector().stream, stderr: collector().stream });
    stdin.end();
    await exit;
    assert.equal(edge.requests[0].credentials, `alice:${rotated}`);
  });

  it('leaves the auth-failed marker, and says to sign in, when the EDGE answers 407', async () => {
    writeFileSync(
      join(home, '.pipe', 'config.json'),
      JSON.stringify({ api: 'https://cp.example/restapi', access_key: fakeAccessKey('alice@cp.example', 600) })
    );
    const stderr = collector();
    const code = await runTunnel(42, route, { stdin: new PassThrough(), stdout: collector().stream, stderr: stderr.stream });
    assert.equal(code, 1);
    assert.equal(JSON.parse(readFileSync(authFailedMarker(), 'utf8')).statusCode, 407);
    assert.match(stderr.text(), /HTTP 407.*Sign in again/);
  });

  it('leaves the auth-failed marker, without asking the EDGE, when the session has expired', async () => {
    writeFileSync(
      join(home, '.pipe', 'config.json'),
      JSON.stringify({ api: 'https://cp.example/restapi', access_key: fakeAccessKey('alice@cp.example', -60) })
    );
    const code = await runTunnel(42, route, { stdin: new PassThrough(), stdout: collector().stream, stderr: collector().stream });
    assert.equal(code, 1);
    assert.equal(JSON.parse(readFileSync(authFailedMarker(), 'utf8')).statusCode, 401);
    assert.equal(edge.requests.length, 0);
  });

  it('fails, with no marker, when the run cannot be reached', async () => {
    const stderr = collector();
    const closedPort: TunnelRoute = { kind: 'direct', host: '127.0.0.1', port: 1 };
    const code = await runTunnel(42, closedPort, { stdin: new PassThrough(), stdout: collector().stream, stderr: stderr.stream });
    assert.equal(code, 1);
    assert.equal(existsSync(authFailedMarker()), false);
    assert.match(stderr.text(), /cannot connect to run 42/);
  });

  it('stops when the host entry of the run is removed', async () => {
    const stdout = collector();
    const stderr = collector();
    const exit = runTunnel(42, route, { stdin: new PassThrough(), stdout: stdout.stream, stderr: stderr.stream }, 50);
    await stdout.waitFor(GREETING);
    unlinkSync(hostEntry());
    assert.equal(await exit, 0);
    assert.match(stderr.text(), /was stopped/);
  });

  it('connects directly, with no credentials needed, on a direct route', async () => {
    rmSync(join(home, '.pipe', 'config.json'));
    const stdin = new PassThrough();
    const stdout = collector();
    const exit = runTunnel(42, { kind: 'direct', host: '127.0.0.1', port: run.port }, {
      stdin,
      stdout: stdout.stream,
      stderr: collector().stream,
    });
    await stdout.waitFor(GREETING);
    stdin.end();
    assert.equal(await exit, 0);
    assert.equal(edge.requests.length, 0);
  });

  it('runs as the ProxyCommand ssh starts with the shell, writing only the stream to stdout', { skip: process.platform === 'win32' }, async () => {
    const command = posixProxyCommand(
      { exe: process.execPath, script: HELPER_SCRIPT, electron: true },
      { runId: 42, host: '127.0.0.1', port: run.port, edgeHost: '127.0.0.1', edgePort: edge.port }
    ).replace(/%%/g, '%');
    // As ssh does: `exec` in front, run by the user's shell.
    const child = spawn('/bin/sh', ['-c', `exec ${command}`], { env: { ...process.env, HOME: home }, stdio: 'pipe' });
    let stdout = '';
    const echoed = new Promise<void>((resolve) =>
      child.stdout.on('data', (d: Buffer) => {
        stdout += d.toString('utf8');
        if (stdout.includes('ping')) {
          resolve();
        }
      })
    );
    child.stdin.write('ping');
    await echoed;
    child.stdin.end();
    const code = await new Promise<number | null>((resolve) => child.on('close', (c) => resolve(c)));
    assert.equal(code, 0);
    assert.equal(stdout, `${GREETING}ping`);
  });
});
