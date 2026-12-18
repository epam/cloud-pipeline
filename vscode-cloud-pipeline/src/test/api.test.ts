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
import { createServer, Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { afterEach, beforeEach, describe, it } from 'node:test';
import { ApiAuthError, CloudPipelineApi } from '../api';

interface Request {
  method?: string;
  url?: string;
  authorization?: string;
  body: string;
}

type Reply = { status: number; body: unknown };

describe('CloudPipelineApi', () => {
  /** The API server: answers each request with `reply(request)`, and records the requests. */
  let server: Server;
  let requests: Request[];
  let reply: (request: Request) => Reply;
  let api: CloudPipelineApi;

  beforeEach(async () => {
    requests = [];
    server = createServer((req, res) => {
      const chunks: Buffer[] = [];
      req.on('data', (c: Buffer) => chunks.push(c));
      req.on('end', () => {
        const request = {
          method: req.method,
          url: req.url,
          authorization: req.headers.authorization,
          body: Buffer.concat(chunks).toString('utf8'),
        };
        requests.push(request);
        const { status, body } = reply(request);
        res.writeHead(status, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify(body));
      });
    });
    await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
    api = new CloudPipelineApi(`http://127.0.0.1:${(server.address() as AddressInfo).port}/pipeline/restapi`, 'TOKEN');
  });

  afterEach(async () => {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  });

  const ok = (payload: unknown): Reply => ({ status: 200, body: { status: 'OK', payload } });

  describe('whoami', () => {
    it('returns the current user', async () => {
      reply = () => ok({ id: 7, userName: 'U1' });

      assert.deepEqual(await api.whoami(), { id: 7, userName: 'U1' });
      assert.equal(requests[0].method, 'GET');
      assert.equal(requests[0].url, '/pipeline/restapi/whoami');
      assert.equal(requests[0].authorization, 'Bearer TOKEN');
    });

    it('returns no user, if the request fails', async () => {
      reply = () => ({ status: 500, body: {} });

      assert.equal(await api.whoami(), undefined);
    });

    it('fails, if the token is not accepted', async () => {
      reply = () => ({ status: 401, body: {} });

      await assert.rejects(api.whoami(), ApiAuthError);
    });
  });

  describe('getAppInfo', () => {
    it('returns the platform version and the commits of its components', async () => {
      const info = { version: '0.16.0.1', components: { 'vscode-cloud-pipeline': 'abc' } };
      reply = () => ok(info);

      assert.deepEqual(await api.getAppInfo(), info);
      assert.equal(requests[0].method, 'GET');
      assert.equal(requests[0].url, '/pipeline/restapi/app/info');
    });
  });

  describe('loadUserMetadata', () => {
    const metadata = {
      entity: { entityId: 7, entityClass: 'PIPELINE_USER' },
      data: { launch_profiles: { type: 'string', value: '[]' } },
    };

    it('loads the metadata of the user', async () => {
      reply = () => ok([metadata]);

      assert.deepEqual(await api.loadUserMetadata(7), metadata);
      assert.equal(requests[0].method, 'POST');
      assert.equal(requests[0].url, '/pipeline/restapi/metadata/load');
      assert.deepEqual(JSON.parse(requests[0].body), [{ entityId: 7, entityClass: 'PIPELINE_USER' }]);
    });

    it('returns no metadata, if the user has none, or the request fails', async () => {
      reply = () => ok([]);
      assert.equal(await api.loadUserMetadata(7), undefined);

      reply = () => ({ status: 200, body: { status: 'ERROR', message: 'not found' } });
      assert.equal(await api.loadUserMetadata(7), undefined);
    });

    it('fails, if the token is not accepted', async () => {
      reply = () => ({ status: 403, body: {} });

      await assert.rejects(api.loadUserMetadata(7), ApiAuthError);
    });
  });
});
