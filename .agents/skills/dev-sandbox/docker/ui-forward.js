// node ui-forward.js <port> <to> <origin>: forwards HTTP on <port>, on every address of the
// container, to <to> on 127.0.0.1, where npm run serve listens alone. The server behind puts the
// admin's token on every request it forwards to the API, so this refuses, with 403, a request
// that another page in the browser makes: one whose Host is not <origin>'s, or the same port on
// 127.0.0.1, which a name made to resolve to 127.0.0.1 is not; whose Origin is not one of those
// two; or whose Sec-Fetch-Site is neither same-origin nor none. It drops the CORS headers of
// every answer.
'use strict';
const http = require('http');

const [port, to, origin] = process.argv.slice(2);
const hosts = [new URL(origin).host, `127.0.0.1:${new URL(origin).port}`];
const origins = hosts.map(host => `http://${host}`);

function foreign(headers) {
  const site = headers['sec-fetch-site'];
  return !hosts.includes(headers.host) ||
    (headers.origin !== undefined && !origins.includes(headers.origin)) ||
    (site !== undefined && site !== 'same-origin' && site !== 'none');
}

http.createServer((req, res) => {
  if (foreign(req.headers)) {
    res.writeHead(403, {'content-type': 'text/plain'});
    res.end(`only ${origin} may call this GUI\n`);
    return;
  }
  const upstream = http.request({
    host: '127.0.0.1', port: Number(to), method: req.method, path: req.url, headers: req.headers
  }, answer => {
    const headers = {};
    for (const [key, value] of Object.entries(answer.headers)) {
      if (!key.startsWith('access-control-')) headers[key] = value;
    }
    res.writeHead(answer.statusCode, headers);
    answer.on('aborted', () => res.destroy());
    answer.pipe(res);
  });
  // An answer cut off after its headers is cut off here too, not ended as if whole.
  upstream.on('error', () => {
    if (res.headersSent) {
      res.destroy();
      return;
    }
    res.writeHead(502);
    res.end();
  });
  req.on('aborted', () => upstream.destroy());
  req.pipe(upstream);
}).listen(Number(port), '0.0.0.0');
