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

# Covers the arguments wetty (wetty/app.cjs) passes to pty.spawn for a GUI SSH session (issue #5220).
# node-pty 1.1.0 reads each argument as a string without a type check, and a number aborts the whole
# node process ("free(): invalid pointer"), so every GUI SSH session through the EDGE gets 502 from then on.
# Each argument shall be a string - the SSH port among them, both the default one and an explicit --sshport.
#
# The test loads the real app.cjs under node, with express, http, socket.io, node-pty, sync-request, optimist,
# child_process and maintenance.cjs replaced by stubs, so no node_modules are needed. It opens one fake socket.io
# connection for a run and records what pty.spawn receives. It uses $CP_EDGE_NODE_BIN,
# /etc/ssh-proxy/node/bin/node (the node of the cp-edge image, which does not ship tests/, so they have to be copied
# in) or "node" on the PATH, and is skipped when there is none.
#
# Python 3 only. Run with `python3 -m unittest test_wetty_pty_spawn_args` (or under pytest) from inside
# deploy/docker/cp-edge/tests.

import json
import os
import shutil
import subprocess
import tempfile
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
CP_EDGE_DIR = os.path.dirname(THIS_DIR)
WETTY_APP = os.path.join(CP_EDGE_DIR, 'wetty', 'app.cjs')

HARNESS = r"""
const Module = require('module');
const fs = require('fs');

const [appPath, resultPath, sshportArg] = process.argv.slice(2);
const spawns = [];
const handlers = {};

const run = {
    id: 123,
    podIP: '10.0.0.1',
    sshPassword: 'run-pass',
    owner: 'owner@example.com',
    podId: 'pipeline-123',
    platform: 'linux',
    pipelineRunParameters: []
};

function api(method, url) {
    const respond = (payload) => ({statusCode: 200, getBody: () => JSON.stringify({payload})});
    if (url.endsWith('/run/123')) {
        return respond(run);
    }
    if (url.endsWith('/whoami')) {
        return respond({id: 1, userName: 'USER1', admin: false, groups: [], roles: []});
    }
    if (url.endsWith('/metadata/load')) {
        return respond([]);
    }
    if (url.endsWith('/preferences/system.ssh.default.root.user.enabled')) {
        return respond({value: 'true'});
    }
    return {statusCode: 404, getBody: () => ''};
}

const argv = {port: 0};
if (sshportArg !== undefined) {
    // optimist turns a numeric command line value into a number
    argv.sshport = Number(sshportArg);
}
const optimist = {options() { return optimist; }, boolean() { return optimist; }, argv};

function express() {
    return {get() {}, use() {}};
}
express.static = () => () => {};

const stubs = {
    'express': express,
    'http': {createServer: () => ({listen(port, callback) { return this; }})},
    'socket.io': () => ({on: (event, handler) => { handlers[event] = handler; }}),
    'node-pty': {
        spawn(file, args, options) {
            spawns.push({file, args, env: options.env});
            return {pid: 4242, on() {}, resize() {}, write() {}, end() {}};
        }
    },
    'sync-request': api,
    'optimist': optimist,
    'child_process': {
        execSync() {
            const err = new Error('no ssh processes');
            err.status = 1;
            throw err;
        }
    }
};

const load = Module._load;
Module._load = function(request, parent, isMain) {
    if (Object.prototype.hasOwnProperty.call(stubs, request)) {
        return stubs[request];
    }
    if (request.endsWith('maintenance.cjs')) {
        return () => ({addListener: () => () => {}});
    }
    return load.apply(this, arguments);
};

require(appPath);
handlers.connection({
    handshake: {headers: {token: 'token'}},
    request: {headers: {referer: 'https://edge.example.com/ssh/pipeline/123'}},
    on() {},
    emit() {},
    disconnect() {}
});
fs.writeFileSync(resultPath, JSON.stringify(spawns));
"""


def _node_bin():
    for candidate in (os.environ.get('CP_EDGE_NODE_BIN'), '/etc/ssh-proxy/node/bin/node', shutil.which('node')):
        if candidate and os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


@unittest.skipIf(_node_bin() is None, 'no node binary: set CP_EDGE_NODE_BIN')
class WettyPtySpawnArgsTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)

    def _spawns(self, *sshport):
        harness = os.path.join(self.tmp, 'harness.cjs')
        result = os.path.join(self.tmp, 'spawns.json')
        with open(harness, 'w') as f:
            f.write(HARNESS)
        proc = subprocess.run([_node_bin(), harness, WETTY_APP, result] + list(sshport),
                              cwd=self.tmp, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              universal_newlines=True, timeout=60)
        self.assertEqual(0, proc.returncode, proc.stdout)
        # app.cjs logs an uncaught exception instead of exiting, so a missing result is the failure to report
        self.assertTrue(os.path.isfile(result), 'pty.spawn was not reached:\n' + proc.stdout)
        with open(result) as f:
            spawns = json.load(f)
        self.assertEqual(1, len(spawns), proc.stdout)
        return spawns[0]

    def _assert_all_strings(self, spawn):
        self.assertIsInstance(spawn['file'], str)
        for arg in spawn['args']:
            self.assertIsInstance(arg, str, 'pty.spawn argument %r is not a string: %r' % (arg, spawn['args']))
        for name, value in spawn['env'].items():
            self.assertIsInstance(value, str, 'pty.spawn env %s=%r is not a string' % (name, value))

    def _port(self, spawn):
        args = spawn['args']
        return args[args.index('-p', args.index('ssh')) + 1]

    def test_default_ssh_port_is_a_string(self):
        spawn = self._spawns()
        self._assert_all_strings(spawn)
        self.assertEqual('sshpass', spawn['file'])
        self.assertEqual('22', self._port(spawn))
        self.assertIn('root@10.0.0.1', spawn['args'])
        self.assertEqual({'CP_ENV_TAG_RUNID': '123'}, spawn['env'])

    def test_explicit_ssh_port_is_a_string(self):
        spawn = self._spawns('2222')
        self._assert_all_strings(spawn)
        self.assertEqual('2222', self._port(spawn))


if __name__ == '__main__':
    unittest.main()
