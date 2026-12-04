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

/**
 * The `ProxyCommand` of a run's SSH host entry: `ssh` starts it for each connection, and it
 * carries the SSH stream between its stdin/stdout and port 22 of the run. It runs outside the
 * editor, so it must not import `vscode`, and it writes nothing but the SSH stream to stdout.
 *
 * `--probe` prints {@link PROBE_MARKER} and the binary it runs on, for the extension to check the
 * launcher before it writes it.
 */

import * as fs from 'fs';
import * as path from 'path';
import type { Readable, Writable } from 'stream';
import { proxyAuthFailedMarkerPath, resolveCredentials, sshConfigFragmentPath } from './config';
import { getBrandName, loadExtensionEnv } from './extensionEnv';
import { PROBE_MARKER } from './proxyLaunch';
import { openTunnelSocket, TunnelProxyAuthError, TunnelRoute } from './tunnel';

/** How often the helper checks that the run's host entry still exists ("Stop SSH Tunnel" removes it). */
export const HOST_ENTRY_CHECK_MS = 2000;

export type HelperCommand = { kind: 'probe' } | { kind: 'tunnel'; runId: number; route: TunnelRoute };

function parsePort(value: string | undefined, name: string): number {
  const port = Number(value);
  if (!Number.isInteger(port) || port <= 0 || port > 65535) {
    throw new Error(`${name} must be a port number, got: ${value}`);
  }
  return port;
}

/** Arguments it does not know, such as the editor's `--ms-enable-electron-run-as-node`, are ignored. */
export function parseHelperArgs(argv: string[]): HelperCommand {
  const values = new Map<string, string>();
  let probe = false;
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--probe') {
      probe = true;
    } else if (['--run', '--host', '--port', '--edge-host', '--edge-port'].includes(arg)) {
      const value = argv[++i];
      if (value === undefined) {
        throw new Error(`${arg} needs a value`);
      }
      values.set(arg, value);
    }
  }
  if (probe) {
    return { kind: 'probe' };
  }
  const runId = Number(values.get('--run'));
  if (!Number.isInteger(runId) || runId <= 0) {
    throw new Error(`--run must be a run id, got: ${values.get('--run')}`);
  }
  const host = values.get('--host');
  if (!host) {
    throw new Error('--host is required');
  }
  const port = parsePort(values.get('--port'), '--port');
  const edgeHost = values.get('--edge-host');
  const route: TunnelRoute = edgeHost
    ? { kind: 'edge', edgeHost, edgePort: parsePort(values.get('--edge-port'), '--edge-port'), host, port }
    : { kind: 'direct', host, port };
  return { kind: 'tunnel', runId, route };
}

function markProxyAuthFailed(runId: number, statusCode: number): void {
  try {
    fs.writeFileSync(
      proxyAuthFailedMarkerPath(runId),
      JSON.stringify({ statusCode, at: new Date().toISOString() }),
      { mode: 0o600 }
    );
  } catch {
    /* the message on stderr is still there, in the Remote-SSH log */
  }
}

export interface HelperIo {
  stdin: Readable;
  stdout: Writable;
  stderr: Writable;
}

/**
 * Connects to the run and carries the stream until either side closes it, or the run's host entry
 * is removed. Resolves to the exit code. The access key is read now, so each connection `ssh`
 * makes, a reconnect included, uses the current one.
 */
export async function runTunnel(
  runId: number,
  route: TunnelRoute,
  io: HelperIo,
  hostEntryCheckMs = HOST_ENTRY_CHECK_MS
): Promise<number> {
  const brand = getBrandName();
  const auth = resolveCredentials();
  const credentials = auth ? { user: auth.proxyUser, password: auth.accessKey } : null;

  let sock: Awaited<ReturnType<typeof openTunnelSocket>>;
  try {
    sock = await openTunnelSocket(route, credentials);
  } catch (e) {
    if (e instanceof TunnelProxyAuthError) {
      markProxyAuthFailed(runId, e.statusCode);
      io.stderr.write(
        `${brand}: the EDGE rejected the credentials for run ${runId} (HTTP ${e.statusCode}). ` +
          `Sign in again in the ${brand} view, then reconnect.\n`
      );
    } else {
      io.stderr.write(`${brand}: cannot connect to run ${runId}: ${e instanceof Error ? e.message : String(e)}\n`);
    }
    return 1;
  }

  const hostEntry = sshConfigFragmentPath(runId);
  return new Promise<number>((resolve) => {
    let finished = false;
    const finish = (code: number) => {
      if (finished) {
        return;
      }
      finished = true;
      clearInterval(timer);
      io.stdin.unpipe(sock);
      sock.destroy();
      resolve(code);
    };
    const timer = setInterval(() => {
      if (!fs.existsSync(hostEntry)) {
        io.stderr.write(`${brand}: the SSH tunnel for run ${runId} was stopped.\n`);
        finish(0);
      }
    }, hostEntryCheckMs);

    sock.on('close', () => finish(0));
    sock.on('error', (e) => {
      io.stderr.write(`${brand}: connection to run ${runId} failed: ${e.message}\n`);
      finish(1);
    });
    // `ssh` has gone: nothing is left to carry.
    io.stdout.on('error', () => finish(0));
    io.stdin.pipe(sock);
    sock.pipe(io.stdout);
  });
}

/** Run by `ssh` directly, or by the shim at a stable path (see `helperShimSource`). */
export async function main(): Promise<void> {
  loadExtensionEnv(path.join(__dirname, '..'));
  let command: HelperCommand;
  try {
    command = parseHelperArgs(process.argv.slice(2));
  } catch (e) {
    process.stderr.write(`${getBrandName()} SSH proxy: ${e instanceof Error ? e.message : String(e)}\n`);
    process.exitCode = 2;
    return;
  }
  if (command.kind === 'probe') {
    process.stdout.write(`${PROBE_MARKER} ${process.execPath}\n`);
    return;
  }
  process.exitCode = await runTunnel(command.runId, command.route, {
    stdin: process.stdin,
    stdout: process.stdout,
    stderr: process.stderr,
  });
  // stdin would keep the process alive after the tunnel is gone.
  process.stdin.destroy();
}

if (require.main === module) {
  void main();
}
