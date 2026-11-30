# Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#    http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

# Covers the move of cp-edge to OpenResty 1.31.x (issue #4990). The HTTP CONNECT forward proxy stays on
# ngx_http_proxy_connect_module, whose nginx core patch is picked by the bundled nginx version. It shall
# keep serving the clients as before: HTTP/1.0 CONNECT without a "Host" header, answered with
# "200 Connection Established" ("pipe ssh" and the "pipe" storage proxies), and the proxy authentication
# checked against the target of the request line.
#
# The static checks run anywhere. The runtime checks need an OpenResty build of nginx: they use
# $CP_EDGE_NGINX_BIN, or /usr/local/openresty/nginx/sbin/nginx (so they run inside the cp-edge image),
# and are skipped when neither exists. They render the real nginx.conf into a temporary prefix, with
# the listen ports moved to free ones, start it and send CONNECT requests through it.
#
# Python 3 only. Run with `python3 -m unittest test_nginx_connect_proxy` (or under pytest) from inside
# deploy/docker/cp-edge/tests.

import base64
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
import os
import re
import shutil
import socket
import subprocess
import tempfile
import threading
import time
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
CP_EDGE_DIR = os.path.dirname(THIS_DIR)
DOCKERFILE = os.path.join(CP_EDGE_DIR, 'Dockerfile')
NGINX_CONF = os.path.join(CP_EDGE_DIR, 'nginx.conf')

MIN_NGINX_VERSION = (1, 29, 5)
# The nginx versions each core patch of the module was checked with
PROXY_CONNECT_PATCHES = {
    'proxy_connect_rewrite_103100.patch': ((1, 31, 0), (1, 31, 9)),
}
EDGE_PORTS = (8080, 8181, 8282, 8383, 8888, 445)
# The proxy authentication lets a CONNECT through when its target host is whitelisted, or when the
# API names a running run with that pod IP. Both addresses are on the loopback network
WHITELISTED_HOST = '127.0.0.1'
RUN_POD_IP = '127.0.0.2'
RUN_ID = 4990


def _read(path):
    with open(path) as f:
        return f.read()


def _strip_comments(conf):
    return '\n'.join(line.split('#', 1)[0] for line in conf.splitlines())


def _nginx_bin():
    for candidate in (os.environ.get('CP_EDGE_NGINX_BIN'), '/usr/local/openresty/nginx/sbin/nginx'):
        if candidate and os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


def _free_port():
    s = socket.socket()
    s.bind(('127.0.0.1', 0))
    port = s.getsockname()[1]
    s.close()
    return port


def _dockerfile_arg(name):
    match = re.search(r'^ARG %s="([^"]+)"' % name, _read(DOCKERFILE), re.M)
    return match.group(1) if match else None


class StaticTest(unittest.TestCase):

    def _nginx_version(self):
        openresty_version = _dockerfile_arg('CP_OPENRESTY_VERSION')
        self.assertIsNotNone(openresty_version, 'CP_OPENRESTY_VERSION is not declared in the Dockerfile')
        self.assertIsNotNone(re.match(r'^\d+\.\d+\.\d+\.\d+$', openresty_version), openresty_version)
        # OpenResty X.Y.Z.N bundles nginx X.Y.Z
        return tuple(int(v) for v in openresty_version.split('.')[:3])

    def test_openresty_bundles_nginx_with_the_fixes(self):
        self.assertGreaterEqual(self._nginx_version(), MIN_NGINX_VERSION)

    def test_proxy_connect_patch_matches_nginx_version(self):
        patch = _dockerfile_arg('CP_PROXY_CONNECT_MODULE_PATCH')
        self.assertIn(patch, PROXY_CONNECT_PATCHES, 'the patch %s was not checked with cp-edge' % patch)
        lowest, highest = PROXY_CONNECT_PATCHES[patch]
        self.assertTrue(lowest <= self._nginx_version() <= highest,
                        '%s was checked with nginx %s ~ %s only' % (patch, lowest, highest))

    def test_proxy_connect_module_is_pinned(self):
        commit = _dockerfile_arg('CP_PROXY_CONNECT_MODULE_COMMIT')
        self.assertIsNotNone(commit)
        self.assertIsNotNone(re.match(r'^[0-9a-f]{40}$', commit), commit)
        self.assertIn('git checkout ${CP_PROXY_CONNECT_MODULE_COMMIT}', _read(DOCKERFILE))

    def test_forward_proxy_uses_proxy_connect_module(self):
        conf = _strip_comments(_read(NGINX_CONF))
        self.assertIsNotNone(re.search(r'^\s*proxy_connect\s*;', conf, re.M))
        self.assertIsNone(re.search(r'^\s*tunnel_pass\b', conf, re.M))


class _Backend(object):
    """A plain TCP server answering every connection with a fixed HTTP response."""

    def __init__(self, host, body):
        self.host = host
        self.body = body
        self.sock = socket.socket()
        self.sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.sock.bind((host, 0))
        self.sock.listen(16)
        self.port = self.sock.getsockname()[1]
        self.thread = threading.Thread(target=self._serve)
        self.thread.daemon = True
        self.thread.start()

    def _serve(self):
        while True:
            try:
                conn, _ = self.sock.accept()
            except (OSError, socket.error):
                return
            try:
                conn.recv(4096)
                conn.sendall(b'HTTP/1.0 200 OK\r\nContent-Length: %d\r\n\r\n' % len(self.body) + self.body)
            finally:
                conn.close()

    def close(self):
        self.sock.close()

    def target(self, host=None):
        return '%s:%d' % (host or self.host, self.port)


class _FakeApi(object):
    """The part of the API validate_proxy_auth.lua calls: run/search, services and run/<id>."""

    def __init__(self):
        self.searched_ips = []
        api = self

        class Handler(BaseHTTPRequestHandler):

            def _reply(self, payload):
                body = json.dumps({'status': 'OK', 'payload': payload}).encode()
                self.send_response(200)
                self.send_header('Content-Type', 'application/json')
                self.send_header('Content-Length', str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def do_POST(self):
                request = json.loads(self.rfile.read(int(self.headers['Content-Length'])).decode())
                if self.path == '/run/search':
                    pod_ip = [e['value'] for e in request['filterExpression']['expressions']
                              if e['field'] == 'pod.ip'][0].strip("'")
                    api.searched_ips.append(pod_ip)
                    self._reply({'elements': [{'id': RUN_ID}] if pod_ip == RUN_POD_IP else []})
                else:
                    self._reply({'elements': []})

            def do_GET(self):
                self._reply({'id': RUN_ID, 'sshPassword': 'secret'} if self.path == '/run/%d' % RUN_ID else {})

            def log_message(self, *args):
                pass

        self.server = HTTPServer(('127.0.0.1', 0), Handler)
        self.url = 'http://127.0.0.1:%d/' % self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever)
        self.thread.daemon = True
        self.thread.start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class _EdgeProxy(object):
    """Starts the real nginx.conf with or without the proxy authentication (AUTH)."""

    AUTH = True

    @classmethod
    def setUpClass(cls):
        cls.nginx = _nginx_bin()
        cls.prefix = tempfile.mkdtemp(prefix='cp-edge-nginx-')
        # nginx workers run as an unprivileged user ("user root" is dropped from the config)
        os.chmod(cls.prefix, 0o755)
        cls.backend = _Backend(WHITELISTED_HOST, b'whitelisted-host')
        cls.run_backend = _Backend(RUN_POD_IP, b'run-pod')
        cls.api = _FakeApi()
        cls.ports = dict((port, _free_port()) for port in EDGE_PORTS)
        cls.key_path, cls.pub_path = cls._make_keys()
        cls._render()
        env = dict(os.environ)
        env['JWT_PUB_KEY'] = cls.pub_path
        env['CP_EDGE_CONNECT_PROXY_AUTHENTICATION_WHITELIST'] = WHITELISTED_HOST
        env['API'] = cls.api.url
        subprocess.check_call([cls.nginx, '-p', cls.prefix, '-c', cls.conf, '-t'], env=env)
        subprocess.check_call([cls.nginx, '-p', cls.prefix, '-c', cls.conf], env=env)
        cls._wait_for(cls.ports[8282])

    @classmethod
    def tearDownClass(cls):
        try:
            subprocess.call([cls.nginx, '-p', cls.prefix, '-c', cls.conf, '-s', 'stop'])
        finally:
            cls.backend.close()
            cls.run_backend.close()
            cls.api.close()
            shutil.rmtree(cls.prefix, ignore_errors=True)

    @classmethod
    def _make_keys(cls):
        key = os.path.join(cls.prefix, 'jwt-key.pem')
        pub = os.path.join(cls.prefix, 'jwt-public-key.pem')
        subprocess.check_call(['openssl', 'genrsa', '-out', key, '2048'], stderr=subprocess.DEVNULL)
        subprocess.check_call(['openssl', 'rsa', '-in', key, '-pubout', '-out', pub], stderr=subprocess.DEVNULL)
        return key, pub

    @classmethod
    def _render(cls):
        etc = os.path.join(cls.prefix, 'etc')
        pki = os.path.join(cls.prefix, 'pki')
        for path in (etc, pki, os.path.join(etc, 'logs'), os.path.join(cls.prefix, 'logs')):
            if not os.path.isdir(path):
                os.makedirs(path)
        shutil.copytree(os.path.join(CP_EDGE_DIR, 'endpoints-config'), os.path.join(etc, 'endpoints-config'))
        shutil.copy(os.path.join(CP_EDGE_DIR, 'mime.types'), etc)
        for name in os.listdir(CP_EDGE_DIR):
            if name.endswith('.lua'):
                shutil.copy(os.path.join(CP_EDGE_DIR, name), etc)
        subprocess.check_call(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-subj', '/CN=edge',
                               '-days', '1', '-keyout', os.path.join(pki, 'ssl-private-key.pem'),
                               '-out', os.path.join(pki, 'ssl-public-cert.pem')], stderr=subprocess.DEVNULL)

        common = os.path.join(etc, 'endpoints-config', 'server.common.conf')
        with open(common) as f:
            text = f.read().replace('$CP_EDGE_SSL_PROTOCOLS', 'TLSv1.2').replace('$CP_EDGE_SSL_CIPHERS', 'HIGH')
        with open(common, 'w') as f:
            f.write(text)

        conf = _read(NGINX_CONF)
        values = {
            'CP_EDGE_CLUSTER_RESOLVER': '127.0.0.1',
            'CP_EDGE_CLUSTER_RESOLVER_TIMEOUT_SEC': '30',
            'CP_DAV_INTERNAL_HOST': '127.0.0.1',
            'CP_EDGE_ROOT_PROXY_PASS_DESTINATION': '$proxy_type',
            # see CP_EDGE_CONNECT_PROXY_AUTHENTICATION_ENABLED in "init"
            'CP_EDGE_CONNECT_PROXY_AUTHENTICATION':
                'access_by_lua_file %s;' % os.path.join(etc, 'validate_proxy_auth.lua') if cls.AUTH else '',
        }
        conf = re.sub(r'\$\{([A-Z0-9_]+)\}', lambda m: values.get(m.group(1), 'x'), conf)
        conf = conf.replace('$CP_EDGE_WEB_CLIENT_MAX_SIZE', '100m')
        conf = conf.replace('/etc/edge/pki', pki).replace('/etc/nginx', etc)
        conf = conf.replace('/usr/local/openresty/nginx/logs', os.path.join(cls.prefix, 'logs'))
        conf = re.sub(r'(?m)^user\s.*$', '', conf)

        def move_port(match):
            return match.group(1) + str(cls.ports[int(match.group(2))])
        ports = '|'.join(str(port) for port in EDGE_PORTS)
        conf = re.sub(r'(?m)(^\s*listen\s+)(%s)\b' % ports, move_port, conf)
        conf = re.sub(r'(?m)(^\s*server\s+127\.0\.0\.1:)(%s)\b' % ports, move_port, conf)

        cls.conf = os.path.join(cls.prefix, 'nginx.conf')
        with open(cls.conf, 'w') as f:
            f.write(conf)

    @staticmethod
    def _wait_for(port):
        deadline = time.time() + 10
        while time.time() < deadline:
            try:
                socket.create_connection(('127.0.0.1', port), timeout=1).close()
                return
            except (OSError, socket.error):
                time.sleep(0.2)
        raise AssertionError('nginx does not listen on %d' % port)

    def _token(self, sub='edge-test-user', exp_in=600):
        def b64(data):
            return base64.urlsafe_b64encode(data).rstrip(b'=').decode()
        header = b64(json.dumps({'typ': 'JWT', 'alg': 'RS256'}).encode())
        payload = b64(json.dumps({'sub': sub, 'exp': int(time.time()) + exp_in}).encode())
        signing_input = ('%s.%s' % (header, payload)).encode()
        signature = subprocess.check_output(['openssl', 'dgst', '-sha256', '-sign', self.key_path],
                                            input=signing_input)
        return '%s.%s.%s' % (header, payload, b64(signature))

    def _connect(self, port, target, host_header=None, token=None, version='HTTP/1.1'):
        """Sends CONNECT, then a GET through the tunnel. Returns (status line, tunnelled response).

        The "Host" header is the target unless host_header is given; an empty host_header omits it.
        """
        lines = ['CONNECT %s %s' % (target, version)]
        if host_header != '':
            lines.append('Host: %s' % (host_header or target))
        if token:
            basic = base64.b64encode(('user:%s' % token).encode()).decode()
            lines.append('Proxy-Authorization: Basic %s' % basic)
        sock = socket.create_connection(('127.0.0.1', port), timeout=5)
        try:
            sock.sendall(('\r\n'.join(lines) + '\r\n\r\n').encode())
            head = b''
            while b'\r\n\r\n' not in head:
                chunk = sock.recv(4096)
                if not chunk:
                    break
                head += chunk
            status = head.split(b'\r\n', 1)[0].decode()
            if ' 200 ' not in status + ' ':
                return status, b''
            sock.sendall(b'GET / HTTP/1.0\r\n\r\n')
            body = b''
            while True:
                chunk = sock.recv(4096)
                if not chunk:
                    break
                body += chunk
            return status, body
        finally:
            sock.close()

    def _pipe_ssh_connect(self, target, token=None):
        # "pipe ssh" (pipe-cli/src/utilities/ssh_operations.py) sends HTTP/1.0 with no "Host" header,
        # and requires "200 connection established" in the reply
        status, body = self._connect(self.ports[8282], target, host_header='', token=token, version='HTTP/1.0')
        self.assertIn('200 connection established', status.lower())
        return body


@unittest.skipIf(_nginx_bin() is None, 'no OpenResty nginx binary: set CP_EDGE_NGINX_BIN')
class ProxyTest(_EdgeProxy, unittest.TestCase):
    """CONNECT with the proxy authentication disabled - the default."""

    AUTH = False

    def test_http_1_0_connect_without_host_is_tunnelled(self):
        self.assertTrue(self._pipe_ssh_connect(self.backend.target()).endswith(self.backend.body))

    def test_http_1_1_connect_is_tunnelled(self):
        status, body = self._connect(self.ports[8282], self.backend.target())
        self.assertIn(' 200', status)
        self.assertTrue(body.endswith(self.backend.body), body)

    def test_plain_traffic_on_8080_reaches_forward_proxy(self):
        status, body = self._connect(self.ports[8080], self.backend.target(), version='HTTP/1.0')
        self.assertIn(' 200', status)
        self.assertTrue(body.endswith(self.backend.body), body)

    def test_tunnel_goes_to_request_line_target_not_host_header(self):
        status, body = self._connect(self.ports[8282], self.run_backend.target(), host_header=self.backend.target())
        self.assertIn(' 200', status)
        self.assertTrue(body.endswith(self.run_backend.body), body)

    def test_non_connect_method_is_not_proxied(self):
        target = self.backend.target()
        sock = socket.create_connection(('127.0.0.1', self.ports[8282]), timeout=5)
        try:
            sock.sendall(('GET http://%s/ HTTP/1.1\r\nHost: %s\r\n\r\n' % (target, target)).encode())
            response = sock.recv(4096)
        finally:
            sock.close()
        self.assertNotIn(b' 200 ', response.split(b'\r\n', 1)[0])
        self.assertNotIn(self.backend.body, response)


@unittest.skipIf(_nginx_bin() is None, 'no OpenResty nginx binary: set CP_EDGE_NGINX_BIN')
class AuthenticatedProxyTest(_EdgeProxy, unittest.TestCase):
    """CONNECT with CP_EDGE_CONNECT_PROXY_AUTHENTICATION_ENABLED=true (validate_proxy_auth.lua)."""

    AUTH = True

    def test_unauthenticated_connect_is_rejected(self):
        status, _ = self._connect(self.ports[8282], self.backend.target())
        self.assertIn(' 407', status)

    def test_invalid_token_is_rejected(self):
        status, _ = self._connect(self.ports[8282], self.backend.target(), token='not.a.jwt')
        self.assertIn(' 401', status)

    def test_whitelisted_host_is_tunnelled(self):
        status, body = self._connect(self.ports[8282], self.backend.target(), token=self._token())
        self.assertIn(' 200', status)
        self.assertTrue(body.endswith(self.backend.body), body)

    def test_pipe_ssh_connect_to_run_pod_is_tunnelled(self):
        body = self._pipe_ssh_connect(self.run_backend.target(), token=self._token())
        self.assertTrue(body.endswith(self.run_backend.body), body)
        self.assertEqual(RUN_POD_IP, self.api.searched_ips[-1])

    def test_run_pod_is_checked_and_tunnelled_by_request_line_target(self):
        # The "Host" header names the whitelisted address, but the request line targets the run pod:
        # the whitelist and the API search shall see the pod IP, and the tunnel shall go to the pod
        status, body = self._connect(self.ports[8282], self.run_backend.target(),
                                     host_header=self.backend.target(), token=self._token())
        self.assertIn(' 200', status)
        self.assertTrue(body.endswith(self.run_backend.body), body)
        self.assertEqual(RUN_POD_IP, self.api.searched_ips[-1])

    def test_host_without_run_is_rejected(self):
        status, _ = self._connect(self.ports[8282], self.run_backend.target(host='127.0.0.3'),
                                  host_header=self.backend.target(), token=self._token())
        self.assertIn(' 401', status)
        self.assertEqual('127.0.0.3', self.api.searched_ips[-1])

    def test_target_with_quote_is_rejected_before_lua(self):
        status, _ = self._connect(self.ports[8282], "a'b.c:80", token=self._token())
        self.assertIn(' 400', status)


if __name__ == '__main__':
    unittest.main()
