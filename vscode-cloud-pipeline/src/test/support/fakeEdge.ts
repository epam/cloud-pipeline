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

/** Plays the EDGE (an HTTP CONNECT proxy), a run's port 22, and a signed-in `~/.pipe/config.json`. */

import { mkdirSync, mkdtempSync, writeFileSync } from 'node:fs';
import * as net from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

export interface FakeEdge {
  port: number;
  /** The `CONNECT` target and the decoded `user:password` of each request. */
  requests: { target: string; credentials: string }[];
  close(): Promise<void>;
}

export interface FakeEdgeOptions {
  /** `user:password` it accepts; any other gets 407. */
  credentials: string;
  /** Status line it answers with, instead of a real tunnel. */
  statusLine?: string;
  /** Sent in the same write as the `200` reply, as a server that speaks first does. */
  firstBytes?: string;
}

function closeServer(server: net.Server, sockets: Set<net.Socket>): Promise<void> {
  sockets.forEach((s) => s.destroy());
  return new Promise((resolve) => server.close(() => resolve()));
}

export async function startFakeEdge(options: FakeEdgeOptions): Promise<FakeEdge> {
  const requests: FakeEdge['requests'] = [];
  const sockets = new Set<net.Socket>();
  const server = net.createServer((client) => {
    sockets.add(client);
    client.on('close', () => sockets.delete(client));
    client.on('error', () => undefined);
    let head = '';
    const onData = (chunk: Buffer) => {
      head += chunk.toString('latin1');
      const end = head.indexOf('\r\n\r\n');
      if (end < 0) {
        return;
      }
      client.off('data', onData);
      const target = /^CONNECT (\S+) /.exec(head)?.[1] ?? '';
      const basic = /Proxy-Authorization: Basic (\S+)/i.exec(head)?.[1] ?? '';
      const credentials = Buffer.from(basic, 'base64').toString('utf8');
      requests.push({ target, credentials });
      if (options.statusLine) {
        client.end(`${options.statusLine}\r\n\r\n`);
        return;
      }
      if (credentials !== options.credentials) {
        client.end('HTTP/1.1 407 Proxy Authentication Required\r\n\r\n');
        return;
      }
      const [host, port] = target.split(':');
      const upstream = net.createConnection({ host, port: Number(port) }, () => {
        client.write(`HTTP/1.1 200 Connection Established\r\n\r\n${options.firstBytes ?? ''}`);
        client.pipe(upstream);
        upstream.pipe(client);
      });
      sockets.add(upstream);
      upstream.on('close', () => client.destroy());
      upstream.on('error', () => client.destroy());
      client.on('close', () => upstream.destroy());
    };
    client.on('data', onData);
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  return { port: (server.address() as net.AddressInfo).port, requests, close: () => closeServer(server, sockets) };
}

export interface FakeRunPort {
  port: number;
  /** How many connections it has had. */
  connections(): number;
  close(): Promise<void>;
}

/** Echoes back what it gets, after `greeting` (an SSH server speaks first). */
export async function startEchoServer(greeting = ''): Promise<FakeRunPort> {
  const sockets = new Set<net.Socket>();
  let count = 0;
  const server = net.createServer((s) => {
    count++;
    sockets.add(s);
    s.on('close', () => sockets.delete(s));
    s.on('error', () => undefined);
    if (greeting) {
      s.write(greeting);
    }
    s.pipe(s);
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  return {
    port: (server.address() as net.AddressInfo).port,
    connections: () => count,
    close: () => closeServer(server, sockets),
  };
}

function base64Url(value: object): string {
  return Buffer.from(JSON.stringify(value)).toString('base64url');
}

/** An unsigned JWT: the extension only decodes it. */
export function fakeAccessKey(sub: string, expiresInSec = 3600): string {
  const exp = Math.floor(Date.now() / 1000) + expiresInSec;
  return `${base64Url({ alg: 'none' })}.${base64Url({ sub, exp })}.sig`;
}

/** A home folder with `~/.pipe/config.json` signed in as `sub`, and an empty `~/.ssh/config.d`. */
export function makeSignedInHome(sub: string, accessKey = fakeAccessKey(sub)): string {
  const home = mkdtempSync(join(tmpdir(), 'cp-home-'));
  mkdirSync(join(home, '.pipe'));
  writeFileSync(join(home, '.pipe', 'config.json'), JSON.stringify({ api: 'https://cp.example/restapi', access_key: accessKey }));
  mkdirSync(join(home, '.ssh', 'config.d'), { recursive: true });
  return home;
}
