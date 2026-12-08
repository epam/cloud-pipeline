# Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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

# Runs test_bearer_token_sources.lua (issue #5073) with the first Lua interpreter on the PATH -
# "luajit", "lua5.1" or "lua" - and skips when there is none. Run with
# `python -m unittest test_bearer_token_sources` (or under pytest) from inside deploy/docker/cp-edge/tests.

import os
import subprocess
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
LUA_TEST = os.path.join(THIS_DIR, 'test_bearer_token_sources.lua')
INTERPRETERS = ('luajit', 'lua5.1', 'lua')


def _which(name):
    for directory in os.environ.get('PATH', '').split(os.pathsep):
        candidate = os.path.join(directory, name)
        if os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


def _interpreter():
    for name in INTERPRETERS:
        path = _which(name)
        if path:
            return path
    return None


class BearerTokenSourcesTest(unittest.TestCase):

    def test_lua_suite(self):
        interpreter = _interpreter()
        if not interpreter:
            self.skipTest('no Lua interpreter on the PATH, tried: ' + ', '.join(INTERPRETERS))
        proc = subprocess.Popen([interpreter, LUA_TEST], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        output = proc.communicate()[0].decode('utf-8', 'replace')
        self.assertEqual(0, proc.returncode, output)


if __name__ == '__main__':
    unittest.main()
