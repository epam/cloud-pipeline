// node ui-forward-test.js: runs docker/ui-forward.js in front of a server that answers with CORS
// headers, and checks what it lets through, what it refuses and what it drops. Exits 1 on a
// failed check.
'use strict';
const http = require('http');
const path = require('path');
const {fork} = require('child_process');

const PORT = 39100;
const TO = 39101;
const ORIGIN = 'http://localhost:3100';
let failed = 0;
let hits = [];

function check(name, actual, expected) {
  if (actual === expected) {
    console.log(`ok      ${name}`);
  } else {
    failed = 1;
    console.log(`FAIL    ${name}: expected '${expected}', got '${actual}'`);
  }
}

function request(method, headers = {}) {
  return new Promise((resolve, reject) => {
    const req = http.request({
      host: '127.0.0.1', port: PORT, method, path: '/pipeline/restapi/x',
      headers: Object.assign({host: 'localhost:3100'}, headers)
    }, res => {
      let body = '';
      res.on('data', chunk => { body += chunk; });
      res.on('end', () => resolve({status: res.statusCode, headers: res.headers, body}));
    });
    req.on('error', reject);
    req.end(method === 'POST' ? '{"a":1}' : undefined);
  });
}

async function listening() {
  for (let i = 0; i < 50; i++) {
    try {
      return await request('GET');
    } catch (e) {
      await new Promise(resolve => setTimeout(resolve, 100));
    }
  }
  throw new Error('ui-forward.js did not listen');
}

async function main() {
  const forwarder = fork(path.join(__dirname, '../../docker/ui-forward.js'),
    [String(PORT), String(TO), ORIGIN]);
  try {
    check('with nothing behind it, a request gets 502', (await listening()).status, 502);
    const server = http.createServer((req, res) => {
      let body = '';
      req.on('data', chunk => { body += chunk; });
      req.on('end', () => {
        hits.push(`${req.method} ${req.url} ${body}`);
        res.writeHead(200, {'access-control-allow-origin': '*', 'x-kept': 'yes'});
        res.end('answer');
      });
    }).listen(TO, '127.0.0.1');
    await new Promise(resolve => server.on('listening', resolve));

    let answer = await request('GET');
    check('a request with no Origin goes through', `${answer.status} ${answer.body}`, '200 answer');
    check('the CORS headers of the answer are dropped',
      String(answer.headers['access-control-allow-origin']), 'undefined');
    check('the other headers stay', answer.headers['x-kept'], 'yes');
    answer = await request('POST', {origin: ORIGIN, 'sec-fetch-site': 'same-origin'});
    check('one from the GUI\'s origin, with its body', `${answer.status} ${hits.pop()}`,
      '200 POST /pipeline/restapi/x {"a":1}');
    answer = await request('GET', {'sec-fetch-site': 'none'});
    check('one the person typed', answer.status, 200);
    answer = await request('POST', {host: '127.0.0.1:3100', origin: 'http://127.0.0.1:3100'});
    check('one from the GUI opened at 127.0.0.1', answer.status, 200);

    hits = [];
    for (const [name, method, headers] of [
      ['another origin', 'POST', {origin: 'https://example.com'}],
      ['another origin\'s preflight', 'OPTIONS', {origin: 'https://example.com'}],
      ['another port of localhost', 'GET', {origin: 'http://localhost:3200'}],
      ['a cross-site request with no Origin', 'GET', {'sec-fetch-site': 'cross-site'}],
      ['a same-site one', 'GET', {'sec-fetch-site': 'same-site'}],
      ['one to another name, made to resolve to 127.0.0.1', 'GET',
        {host: 'rebind.example:3100', 'sec-fetch-site': 'same-origin'}],
      ['a null Origin', 'POST', {origin: 'null'}]
    ]) {
      check(`${name} gets 403`, (await request(method, headers)).status, 403);
    }
    check('and none of those reached the server', hits.length, 0);
    server.close();
  } finally {
    forwarder.kill();
  }
  process.exit(failed);
}

main().catch(error => {
  console.log(`FAIL    ${error.message}`);
  process.exit(1);
});
