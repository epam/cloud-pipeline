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

/**
 * Builds the client and serves the build on one local port, forwarding every request that is not
 * a built file to the deployment named by SERVER. The build gets PUBLIC_URL set to the path of
 * SERVER, so the bundle calls the API on the same origin, through this server.
 *
 * Env, read from the same .env files as npm start: SERVER (required), PORT (default 3000),
 * PROXY_BEARER_TOKEN, PROXY_COOKIE_<NAME>, PROXY_INSECURE=1. Pass --skip-build to serve the
 * existing build/.
 *
 * Node core modules only, so the script runs on branches that have no dev server dependencies.
 */

const fs = require('fs');
const path = require('path');
const http = require('http');
const https = require('https');
const {spawnSync} = require('child_process');

const DEFAULT_PREFIX = '/pipeline';

const CONTENT_TYPES = {
  '.html': 'text/html',
  '.js': 'application/javascript',
  '.css': 'text/css',
  '.json': 'application/json',
  '.map': 'application/json',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.gif': 'image/gif',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.eot': 'application/vnd.ms-fontobject',
  '.wasm': 'application/wasm'
};

function parseServer (server) {
  const value = String(server || '').trim();
  if (!value) {
    throw new Error('Set SERVER to the deployment URL, for example https://your-host/pipeline/');
  }
  return new URL(/^https?:\/\//i.test(value) ? value : `https://${value}`);
}

// The path the deployment serves the GUI and the API under, without a trailing slash
function prefixFromServer (url) {
  return url.pathname.replace(/\/+$/, '') || DEFAULT_PREFIX;
}

// The built file a GET request asks for, or null when the request belongs to the deployment
function builtFile (buildDir, prefix, pathname) {
  if (pathname !== prefix && !pathname.startsWith(`${prefix}/`)) {
    return null;
  }
  let relative;
  try {
    relative = decodeURIComponent(pathname.slice(prefix.length)) || '/';
  } catch (e) {
    return null;
  }
  if (relative.endsWith('/')) {
    relative += 'index.html';
  }
  const root = path.resolve(buildDir);
  const file = path.join(root, path.normalize(relative));
  if (!file.startsWith(root + path.sep)) {
    return null;
  }
  return fs.existsSync(file) && fs.statSync(file).isFile() ? file : null;
}

function upstreamHeaders (headers, host, env) {
  const result = Object.assign({}, headers, {host});
  const cookies = Object.keys(env)
    .filter(key => key.startsWith('PROXY_COOKIE_') && key.length > 'PROXY_COOKIE_'.length)
    .map(key => `${key.slice('PROXY_COOKIE_'.length)}=${env[key]}`);
  if (cookies.length) {
    result.cookie = [headers.cookie, ...cookies].filter(Boolean).join('; ');
  }
  const token = String(env.PROXY_BEARER_TOKEN || '').trim();
  if (token) {
    result.authorization = `Bearer ${token}`;
  }
  return result;
}

// shortcut: no WebSocket upgrade forwarding, add it if a page needs one through this server
function forward (req, res, upstream, env) {
  const client = upstream.protocol === 'https:' ? https : http;
  const request = client.request({
    protocol: upstream.protocol,
    hostname: upstream.hostname,
    port: upstream.port || undefined,
    method: req.method,
    path: req.url,
    headers: upstreamHeaders(req.headers, upstream.host, env),
    rejectUnauthorized: env.PROXY_INSECURE !== '1'
  }, response => {
    res.writeHead(response.statusCode, response.headers);
    response.on('aborted', () => res.destroy());
    response.on('error', () => res.destroy());
    response.pipe(res);
  });
  request.on('error', error => {
    console.error(`[serve] ${req.method} ${req.url}: ${error.message}`);
    if (res.headersSent) {
      res.destroy();
      return;
    }
    res.writeHead(502, {'Content-Type': 'text/plain'});
    res.end('Bad gateway');
  });
  req.on('aborted', () => request.destroy());
  req.pipe(request);
}

function sendFile (res, file) {
  const stream = fs.createReadStream(file);
  stream.on('open', () => {
    res.writeHead(200, {
      'Content-Type': CONTENT_TYPES[path.extname(file)] || 'application/octet-stream'
    });
    stream.pipe(res);
  });
  // the build may be replaced while it is served
  stream.on('error', () => {
    if (res.headersSent) {
      res.destroy();
      return;
    }
    res.writeHead(404, {'Content-Type': 'text/plain'});
    res.end('Not found');
  });
}

function createHandler (buildDir, prefix, forwardRequest) {
  return (req, res) => {
    const {pathname} = new URL(req.url, 'http://localhost');
    if (pathname === '/') {
      res.writeHead(302, {Location: `${prefix}/`});
      res.end();
      return;
    }
    const file = req.method === 'GET' ? builtFile(buildDir, prefix, pathname) : null;
    if (file) {
      sendFile(res, file);
      return;
    }
    forwardRequest(req, res);
  };
}

function build (appPath, prefix, env) {
  console.log(`[serve] Building with PUBLIC_URL=${prefix}`);
  const result = spawnSync('npm', ['run', 'build'], {
    cwd: appPath,
    stdio: 'inherit',
    shell: process.platform === 'win32',
    env: Object.assign({}, env, {PUBLIC_URL: prefix})
  });
  if (result.error) {
    console.error(`[serve] Cannot run npm run build: ${result.error.message}`);
  }
  return result.status === 0;
}

function main () {
  // the build loads the production .env files itself, so it gets the env before ours are loaded
  const buildEnv = Object.assign({}, process.env);
  process.env.BABEL_ENV = 'development';
  // the same .env files as npm start
  process.env.NODE_ENV = 'development';
  require('../config/env');
  const paths = require('../config/paths');

  const upstream = parseServer(process.env.SERVER);
  const prefix = prefixFromServer(upstream);
  const port = Number(process.env.PORT || 3000);
  const server = http.createServer(createHandler(
    paths.appBuild,
    prefix,
    (req, res) => forward(req, res, upstream, process.env)
  ));
  server.on('error', error => {
    console.error(error.code === 'EADDRINUSE'
      ? `[serve] Port ${port} is in use, set PORT to another one`
      : `[serve] ${error.message}`);
    process.exit(1);
  });
  // listen first, so a busy port fails before the build; requests wait until it ends
  server.listen(port, '127.0.0.1', () => {
    if (!process.argv.includes('--skip-build') && !build(paths.appPath, prefix, buildEnv)) {
      process.exit(1);
    }
    console.log(`[serve] http://localhost:${port}${prefix}/ -> ${upstream.origin}`);
  });
}

module.exports = {builtFile, createHandler, parseServer, prefixFromServer, upstreamHeaders};

if (require.main === module) {
  try {
    main();
  } catch (error) {
    console.error(`[serve] ${error.message}`);
    process.exit(1);
  }
}
