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

'use strict';

const fs = require('fs');
const os = require('os');
const path = require('path');
const {Writable} = require('stream');
const {
  builtFile,
  createHandler,
  parseServer,
  prefixFromServer,
  upstreamHeaders
} = require('./serve');

// A response that records its status, headers and body
function response () {
  const chunks = [];
  const res = new Writable({
    write (chunk, encoding, callback) {
      chunks.push(chunk);
      callback();
    }
  });
  res.writeHead = (status, headers) => {
    res.status = status;
    res.headers = headers;
    res.headersSent = true;
  };
  res.done = new Promise(resolve => res.on('finish', resolve));
  res.body = () => Buffer.concat(chunks).toString();
  return res;
}

describe('prefixFromServer', () => {
  it('takes the path of SERVER without the trailing slash', () => {
    expect(prefixFromServer(parseServer('https://host/pipeline/'))).toBe('/pipeline');
  });

  it('falls back to /pipeline when SERVER has no path', () => {
    expect(prefixFromServer(parseServer('host.example.com'))).toBe('/pipeline');
  });

  it('fails without SERVER', () => {
    expect(() => parseServer('')).toThrow(/SERVER/);
  });
});

describe('builtFile', () => {
  let buildDir;

  beforeAll(() => {
    buildDir = fs.mkdtempSync(path.join(os.tmpdir(), 'serve-test-'));
    fs.writeFileSync(path.join(buildDir, 'index.html'), '<html></html>');
    fs.mkdirSync(path.join(buildDir, 'static'));
    fs.writeFileSync(path.join(buildDir, 'static', 'main.js'), '');
    fs.writeFileSync(path.join(os.tmpdir(), 'serve-test-outside.txt'), '');
  });

  afterAll(() => {
    fs.rmdirSync(buildDir, {recursive: true});
    fs.unlinkSync(path.join(os.tmpdir(), 'serve-test-outside.txt'));
  });

  it('serves index.html for the prefix root', () => {
    expect(builtFile(buildDir, '/pipeline', '/pipeline/')).toBe(path.join(buildDir, 'index.html'));
  });

  it('serves a built file under the prefix', () => {
    expect(builtFile(buildDir, '/pipeline', '/pipeline/static/main.js'))
      .toBe(path.join(buildDir, 'static', 'main.js'));
  });

  it('leaves the API and missing files to the deployment', () => {
    expect(builtFile(buildDir, '/pipeline', '/pipeline/restapi/whoami')).toBeNull();
    expect(builtFile(buildDir, '/pipeline', '/pipeline/static')).toBeNull();
  });

  it('leaves paths outside the prefix to the deployment', () => {
    expect(builtFile(buildDir, '/pipeline', '/static/main.js')).toBeNull();
    expect(builtFile(buildDir, '/pipeline', '/pipelinex/index.html')).toBeNull();
  });

  it('never serves a file outside the build', () => {
    expect(builtFile(buildDir, '/pipeline', '/pipeline/../serve-test-outside.txt')).toBeNull();
    expect(builtFile(buildDir, '/pipeline', '/pipeline/%2e%2e/serve-test-outside.txt')).toBeNull();
    expect(builtFile(buildDir, '/pipeline', '/pipeline/%E0%A4%A')).toBeNull();
  });
});

describe('upstreamHeaders', () => {
  it('sets the upstream host and keeps the request headers', () => {
    const headers = upstreamHeaders({host: 'localhost:3000', accept: '*/*'}, 'host', {});
    expect(headers).toEqual({host: 'host', accept: '*/*'});
  });

  it('adds the bearer token', () => {
    const headers = upstreamHeaders({}, 'host', {PROXY_BEARER_TOKEN: ' abc '});
    expect(headers.authorization).toBe('Bearer abc');
  });

  it('adds PROXY_COOKIE_* to the request cookies', () => {
    const headers = upstreamHeaders({cookie: 'a=1'}, 'host', {PROXY_COOKIE_SESSION: 'xyz'});
    expect(headers.cookie).toBe('a=1; SESSION=xyz');
  });
});

describe('createHandler', () => {
  let buildDir;
  let forwarded;
  let handle;

  beforeAll(() => {
    buildDir = fs.mkdtempSync(path.join(os.tmpdir(), 'serve-handler-test-'));
    fs.writeFileSync(path.join(buildDir, 'index.html'), '<html></html>');
  });

  afterAll(() => {
    fs.rmdirSync(buildDir, {recursive: true});
  });

  beforeEach(() => {
    forwarded = [];
    handle = createHandler(buildDir, '/pipeline', (req, res) => {
      forwarded.push(req);
      res.end();
    });
  });

  it('redirects the root to the prefix', async () => {
    const res = response();
    handle({method: 'GET', url: '/'}, res);
    await res.done;
    expect(res.status).toBe(302);
    expect(res.headers.Location).toBe('/pipeline/');
  });

  it('serves a built file to a GET', async () => {
    const res = response();
    handle({method: 'GET', url: '/pipeline/?x=1'}, res);
    await res.done;
    expect(res.status).toBe(200);
    expect(res.headers['Content-Type']).toBe('text/html');
    expect(res.body()).toBe('<html></html>');
    expect(forwarded).toHaveLength(0);
  });

  it('forwards a POST to the same path, and the API', async () => {
    const post = {method: 'POST', url: '/pipeline/index.html'};
    const api = {method: 'GET', url: '/pipeline/restapi/whoami'};
    handle(post, response());
    handle(api, response());
    expect(forwarded).toEqual([post, api]);
  });
});
