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
 * Builds the SSH host entry of a run, whose `ProxyCommand` starts the helper in `sshProxy.ts`.
 * The helper is started by the `ssh` of the Remote-SSH window, so the connection does not depend
 * on the window that connected the run.
 */

import { spawn } from 'child_process';
import * as fs from 'fs';
import * as path from 'path';

/** What the helper prints for `--probe`, followed by its own `process.execPath`. */
export const PROBE_MARKER = 'cp-ssh-proxy-ok';

/** Passed by VS Code's own `code` launcher next to `ELECTRON_RUN_AS_NODE=1`; a plain argument to Node. */
export const ELECTRON_RUN_AS_NODE_FLAG = '--ms-enable-electron-run-as-node';

const PROBE_TIMEOUT_MS = 15000;

/** How to start the helper: an editor binary run as Node (`electron`), or a Node binary. */
export interface ProxyRuntime {
  exe: string;
  script: string;
  electron: boolean;
}

/** Where the helper connects: port 22 of the run, through the EDGE when `edgeHost` is set. */
export interface ProxyTarget {
  runId: number;
  host: string;
  port: number;
  edgeHost?: string;
  edgePort?: number;
}

export function helperArgs(target: ProxyTarget): string[] {
  const args = ['--run', String(target.runId), '--host', target.host, '--port', String(target.port)];
  if (target.edgeHost !== undefined && target.edgePort !== undefined) {
    args.push('--edge-host', target.edgeHost, '--edge-port', String(target.edgePort));
  }
  return args;
}

function runtimeArgs(runtime: ProxyRuntime, args: string[]): string[] {
  return [runtime.script, ...(runtime.electron ? [ELECTRON_RUN_AS_NODE_FLAG] : []), ...args];
}

/** `ssh` expands `%` tokens in `ProxyCommand`, `IdentityFile` and `UserKnownHostsFile`. */
export function escapeSshTokens(value: string): string {
  return value.replace(/%/g, '%%');
}

export function posixShellQuote(value: string): string {
  return `'${value.replace(/'/g, `'\\''`)}'`;
}

/** macOS, Linux: `ssh` runs `ProxyCommand` with the user's shell. */
export function posixProxyCommand(runtime: ProxyRuntime, target: ProxyTarget): string {
  const words = [
    ...(runtime.electron ? ['env', 'ELECTRON_RUN_AS_NODE=1'] : []),
    posixShellQuote(runtime.exe),
    ...runtimeArgs(runtime, helperArgs(target)).map(posixShellQuote),
  ];
  return escapeSshTokens(words.join(' '));
}

function cmdQuote(value: string): string {
  if (/["\r\n]/.test(value)) {
    throw new Error(`Cannot be used in a Windows command line: ${value}`);
  }
  return `"${value.replace(/%/g, '%%')}"`;
}

/**
 * Windows: OpenSSH for Windows starts `ProxyCommand` without a shell, so a variable cannot be set
 * in it. This batch file sets `ELECTRON_RUN_AS_NODE` and starts the helper, which inherits the
 * standard streams of `ssh`.
 */
export function windowsProxyWrapper(runtime: ProxyRuntime, target: ProxyTarget): string {
  const command = [cmdQuote(runtime.exe), ...runtimeArgs(runtime, helperArgs(target)).map(cmdQuote)].join(' ');
  const lines = ['@echo off'];
  // cmd.exe reads a batch file in the console code page; this file is UTF-8, e.g. C:\Users\José.
  if (/[^\x00-\x7f]/.test(command)) {
    lines.push('chcp 65001 >nul');
  }
  if (runtime.electron) {
    lines.push('set ELECTRON_RUN_AS_NODE=1');
  }
  lines.push(command);
  return `${lines.join('\r\n')}\r\n`;
}

export function windowsProxyCommand(wrapperPath: string): string {
  if (/["\r\n]/.test(wrapperPath)) {
    throw new Error(`Cannot be used in a Windows command line: ${wrapperPath}`);
  }
  return escapeSshTokens(`"${wrapperPath}"`);
}

/** OpenSSH 8.7 and later take `'` as a quote too; inside `"`, it is a plain character. */
function sshConfigValue(value: string): string {
  if (/["\r\n]/.test(value)) {
    throw new Error(`Cannot be used in an SSH config: ${value}`);
  }
  return /[\s']/.test(value) ? `"${value}"` : value;
}

/** What a host entry is written from, but its `ProxyCommand`, which depends on the editor that writes it. */
export interface SshHostEntryParams {
  hostAlias: string;
  target: ProxyTarget;
  user: string;
  identityFile: string;
  knownHostsFile: string;
}

export interface SshHostEntry extends SshHostEntryParams {
  proxyCommand: string;
}

/** The comment line that keeps {@link SshHostEntryParams} in the host entry, to write it again. */
const PARAMS_COMMENT = '# cloud-pipeline-remote: ';

/**
 * The host key is checked against `HostKeyAlias`, so the line in `knownHostsFile` is
 * {@link knownHostsLine}, not tied to a local port.
 */
export function sshHostEntry(entry: SshHostEntry): string {
  const { proxyCommand, ...params } = entry;
  return [
    `${PARAMS_COMMENT}${JSON.stringify(params)}`,
    `Host ${entry.hostAlias}`,
    `    ProxyCommand ${entry.proxyCommand}`,
    `    HostKeyAlias ${entry.hostAlias}`,
    `    User ${sshConfigValue(entry.user)}`,
    `    IdentityFile ${sshConfigValue(escapeSshTokens(entry.identityFile))}`,
    `    UserKnownHostsFile ${sshConfigValue(escapeSshTokens(entry.knownHostsFile))}`,
    `    StrictHostKeyChecking yes`,
    '',
  ].join('\n');
}

/** The parameters a host entry was written from; undefined for one written by another version. */
export function parseSshHostEntryParams(text: string): SshHostEntryParams | undefined {
  const line = text.split(/\r?\n/).find((l) => l.startsWith(PARAMS_COMMENT));
  if (!line) {
    return undefined;
  }
  try {
    const params = JSON.parse(line.slice(PARAMS_COMMENT.length)) as SshHostEntryParams;
    const { target } = params;
    if (
      typeof params.hostAlias !== 'string' ||
      typeof params.user !== 'string' ||
      typeof params.identityFile !== 'string' ||
      typeof params.knownHostsFile !== 'string' ||
      typeof target?.runId !== 'number' ||
      typeof target.host !== 'string' ||
      typeof target.port !== 'number'
    ) {
      return undefined;
    }
    return params;
  } catch {
    return undefined;
  }
}

export function knownHostsLine(hostAlias: string, hostKeyBody: string): string {
  return `${hostAlias} ${hostKeyBody}\n`;
}

/**
 * The editor binary that runs as Node with `ELECTRON_RUN_AS_NODE`, by a path that stays valid
 * after the editor exits or updates. On macOS the extension host is a helper app, so it is the
 * one file in `Contents/MacOS` (`appRoot` is `Contents/Resources/app`). On Linux, an AppImage is
 * mounted under a new path at each start, so it is the AppImage itself; a Snap is in a folder per
 * revision, so it is the path under the Snap's `current` link.
 * (`env.APPIMAGE` counts only when `execPath` is under `env.APPDIR`.) Elsewhere it is the extension
 * host's own binary.
 */
export function editorBinary(
  platform: NodeJS.Platform,
  execPath: string,
  appRoot: string,
  readdir: (dir: string) => string[] = (dir) => fs.readdirSync(dir),
  env: NodeJS.ProcessEnv = process.env
): string {
  if (platform === 'linux') {
    // A program started from an AppImage inherits APPIMAGE too: it is this editor only if it runs from APPDIR.
    if (env.APPIMAGE && env.APPDIR && execPath.startsWith(`${env.APPDIR}/`)) {
      return env.APPIMAGE;
    }
    if (env.SNAP && env.SNAP_NAME && execPath.startsWith(`${env.SNAP}/`)) {
      return `/snap/${env.SNAP_NAME}/current/${execPath.slice(env.SNAP.length + 1)}`;
    }
    return execPath;
  }
  if (platform !== 'darwin') {
    return execPath;
  }
  const macOsDir = path.join(appRoot, '..', '..', 'MacOS');
  try {
    const entries = readdir(macOsDir).filter((n) => !n.startsWith('.'));
    if (entries.length === 1) {
      return path.join(macOsDir, entries[0]);
    }
  } catch {
    /* not an app bundle */
  }
  return execPath;
}

/**
 * Starts the helper with `--probe`; resolves to the `process.execPath` it reports, or undefined
 * if it does not start, or does not answer in time.
 */
export function probeRuntime(runtime: ProxyRuntime, timeoutMs = PROBE_TIMEOUT_MS): Promise<string | undefined> {
  return new Promise((resolve) => {
    const env = { ...process.env };
    if (runtime.electron) {
      env.ELECTRON_RUN_AS_NODE = '1';
    } else {
      delete env.ELECTRON_RUN_AS_NODE;
    }
    let stdout = '';
    let settled = false;
    const settle = (value: string | undefined) => {
      if (!settled) {
        settled = true;
        clearTimeout(timer);
        resolve(value);
      }
    };
    let child: ReturnType<typeof spawn>;
    try {
      child = spawn(runtime.exe, runtimeArgs(runtime, ['--probe']), {
        env,
        stdio: ['ignore', 'pipe', 'ignore'],
        windowsHide: true,
      });
    } catch {
      resolve(undefined);
      return;
    }
    const timer = setTimeout(() => {
      child.kill();
      settle(undefined);
    }, timeoutMs);
    child.stdout?.on('data', (d: Buffer) => (stdout += d.toString('utf8')));
    child.on('error', () => settle(undefined));
    child.on('close', (code) => {
      const line = stdout.split(/\r?\n/).find((l) => l.startsWith(`${PROBE_MARKER} `));
      settle(code === 0 && line ? line.slice(PROBE_MARKER.length + 1).trim() : undefined);
    });
  });
}

/**
 * The editor binary run as Node, else `node` from PATH (by its absolute path, as the probe
 * reports it). Throws when neither starts the helper.
 */
export async function resolveProxyRuntime(
  editorExe: string,
  script: string,
  probe: (runtime: ProxyRuntime) => Promise<string | undefined> = probeRuntime
): Promise<ProxyRuntime> {
  const editor: ProxyRuntime = { exe: editorExe, script, electron: true };
  if (await probe(editor)) {
    return editor;
  }
  const nodeExe = await probe({ exe: 'node', script, electron: false });
  if (nodeExe) {
    return { exe: nodeExe, script, electron: false };
  }
  throw new Error(
    `Cannot start the SSH proxy helper: neither ${editorExe} with ELECTRON_RUN_AS_NODE=1, nor node from PATH runs it`
  );
}

/**
 * The script `ProxyCommand` runs, at a path that does not change with the version of the
 * extension: it starts the helper of `extensionPath`, the version that wrote it, or, once that is
 * removed by an update, of the newest version in `extensionsDir` (folders `<id>-<version>...`).
 */
export function helperShimSource(extensionPath: string, extensionsDir: string, extensionId: string): string {
  return `'use strict';
// Written by the ${extensionId} extension, and run by the ProxyCommand of its SSH host entries.
const fs = require('fs');
const path = require('path');
const written = ${JSON.stringify(extensionPath)};
const extensionsDir = ${JSON.stringify(extensionsDir)};
const prefix = ${JSON.stringify(`${extensionId.toLowerCase()}-`)};
const helper = (dir) => path.join(dir, 'out', 'sshProxy.js');
function version(name) {
  return name.slice(prefix.length).split(/[.-]/).map((n) => parseInt(n, 10) || 0);
}
function newer(a, b) {
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    if ((a[i] || 0) !== (b[i] || 0)) {
      return (a[i] || 0) > (b[i] || 0);
    }
  }
  return false;
}
let chosen = fs.existsSync(helper(written)) ? written : undefined;
if (!chosen) {
  let best;
  try {
    for (const name of fs.readdirSync(extensionsDir)) {
      const dir = path.join(extensionsDir, name);
      if (name.toLowerCase().startsWith(prefix) && fs.existsSync(helper(dir)) && (!best || newer(version(name), best))) {
        best = version(name);
        chosen = dir;
      }
    }
  } catch (e) {
    /* reported below */
  }
}
if (!chosen) {
  process.stderr.write('The ' + ${JSON.stringify(extensionId)} + ' extension is not installed: reinstall it, and connect the run again.\\n');
  process.exit(1);
}
require(helper(chosen)).main();
`;
}
