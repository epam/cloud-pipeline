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
import type { Socket } from 'node:net';
import { afterEach, describe, it } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import { directConnect, openTunnelSocket, TunnelProxyAuthError } from '../tunnel';
import { FakeEdge, FakeRunPort, startEchoServer, startFakeEdge } from './support/fakeEdge';

function readAtLeast(sock: Socket, length: number): Promise<string> {
  return new Promise((resolve) => {
    let got = '';
    const onData = (chunk: Buffer) => {
      got += chunk.toString('utf8');
      if (got.length >= length) {
        sock.off('data', onData);
        resolve(got);
      }
    };
    sock.on('data', onData);
    // Handed over paused, as a consumer such as ssh2 resumes it.
    sock.resume();
  });
}

describe('openTunnelSocket', () => {
  let edge: FakeEdge | undefined;
  let run: FakeRunPort | undefined;
  const sockets: Socket[] = [];

  afterEach(async () => {
    sockets.forEach((s) => s.destroy());
    sockets.length = 0;
    await edge?.close();
    await run?.close();
    edge = run = undefined;
  });

  it('asks the EDGE to CONNECT to port 22 of the run, with the user and access key', async () => {
    run = await startEchoServer();
    edge = await startFakeEdge({ credentials: 'alice:key-1' });
    const sock = await openTunnelSocket(
      { kind: 'edge', edgeHost: '127.0.0.1', edgePort: edge.port, host: '127.0.0.1', port: run.port },
      { user: 'alice', password: 'key-1' }
    );
    sockets.push(sock);
    sock.write('ping');
    assert.equal(await readAtLeast(sock, 4), 'ping');
    assert.deepEqual(edge.requests, [{ target: `127.0.0.1:${run.port}`, credentials: 'alice:key-1' }]);
  });

  it('keeps what the run sends in the same packet as the CONNECT reply', async () => {
    run = await startEchoServer();
    edge = await startFakeEdge({ credentials: 'alice:key-1', firstBytes: 'SSH-2.0-OpenSSH_9.9\r\n' });
    const sock = await openTunnelSocket(
      { kind: 'edge', edgeHost: '127.0.0.1', edgePort: edge.port, host: '127.0.0.1', port: run.port },
      { user: 'alice', password: 'key-1' }
    );
    sockets.push(sock);
    assert.equal(await readAtLeast(sock, 21), 'SSH-2.0-OpenSSH_9.9\r\n');
  });

  it('fails with TunnelProxyAuthError when the EDGE answers 407', async () => {
    run = await startEchoServer();
    edge = await startFakeEdge({ credentials: 'alice:key-1' });
    await assert.rejects(
      openTunnelSocket(
        { kind: 'edge', edgeHost: '127.0.0.1', edgePort: edge.port, host: '127.0.0.1', port: run.port },
        { user: 'alice', password: 'expired' }
      ),
      (e: unknown) => e instanceof TunnelProxyAuthError && e.statusCode === 407
    );
  });

  it('fails, not as an auth error, when the EDGE answers anything else', async () => {
    edge = await startFakeEdge({ credentials: 'alice:key-1', statusLine: 'HTTP/1.1 502 Bad Gateway' });
    await assert.rejects(
      openTunnelSocket(
        { kind: 'edge', edgeHost: '127.0.0.1', edgePort: edge.port, host: '127.0.0.1', port: 22 },
        { user: 'alice', password: 'key-1' }
      ),
      (e: unknown) => e instanceof Error && !(e instanceof TunnelProxyAuthError) && /502/.test(e.message)
    );
  });

  it('fails with TunnelProxyAuthError, without asking the EDGE, when there are no credentials', async () => {
    edge = await startFakeEdge({ credentials: 'alice:key-1' });
    await assert.rejects(
      openTunnelSocket({ kind: 'edge', edgeHost: '127.0.0.1', edgePort: edge.port, host: '127.0.0.1', port: 22 }, null),
      TunnelProxyAuthError
    );
    assert.equal(edge.requests.length, 0);
  });

  it('connects directly to the run, without credentials, on a direct route', async () => {
    run = await startEchoServer();
    const sock = await openTunnelSocket({ kind: 'direct', host: '127.0.0.1', port: run.port }, null);
    sockets.push(sock);
    sock.write('ping');
    assert.equal(await readAtLeast(sock, 4), 'ping');
  });
});

describe('directConnect', () => {
  it('does not cut a connection that stays idle longer than the connect timeout', async () => {
    const run = await startEchoServer();
    try {
      const sock = await directConnect('127.0.0.1', run.port, 50);
      await sleep(200);
      assert.equal(sock.destroyed, false);
      sock.destroy();
    } finally {
      await run.close();
    }
  });
});
