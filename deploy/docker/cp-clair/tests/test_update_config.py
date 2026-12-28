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

# Covers the database sslmode in the config that cp-clair's (Clair v2) "update_config.sh" writes (issue #5201):
# "disable" by default, CP_CLAIR_DATABASE_SSL_MODE otherwise.
#
# "update-ca-certificates" is a stub on PATH. Run with `python3 -m unittest test_update_config` from inside
# deploy/docker/cp-clair/tests, on Linux or macOS, with sh on PATH.

import os
import re
import shutil
import stat
import subprocess
import tempfile
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(os.path.dirname(THIS_DIR), 'update_config.sh')
SH = shutil.which('sh') or '/bin/sh'
TIMEOUT = 30


class TestUpdateConfig(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix='cp-clair-config-')
        self.bin = os.path.join(self.tmp, 'bin')
        os.makedirs(self.bin)
        stub = os.path.join(self.bin, 'update-ca-certificates')
        with open(stub, 'w') as f:
            f.write('#!/bin/sh\nexit 0\n')
        os.chmod(stub, os.stat(stub).st_mode | stat.S_IEXEC)
        self.config = os.path.join(self.tmp, 'config', 'config.yaml')

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _render(self, **env):
        run_env = {
            'PATH': self.bin + os.pathsep + os.environ.get('PATH', ''),
            'CP_COMMON_CERT_DIR': self.tmp,
            'CP_DOCKER_CERT_DIR': self.tmp,
            'CP_CLAIR_DATABASE_HOST': 'db.example.com',
            'CP_CLAIR_DATABASE_PORT': '5432',
            'CP_CLAIR_DATABASE_USERNAME': 'clair',
            'CP_CLAIR_DATABASE_DATABASE': 'clair',
            'CP_CLAIR_DATABASE_PASSWORD': 'secret',
        }
        run_env.update(env)
        subprocess.run([SH, SCRIPT, self.config], env=run_env, timeout=TIMEOUT,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        with open(self.config) as f:
            return f.read()

    def _ssl_modes(self, config):
        sources = re.findall(r'^\s*source: (.*)$', config, re.MULTILINE)
        self.assertEqual(1, len(sources), config)
        return [re.search(r'\bsslmode=(\S*)', c).group(1) for c in sources]

    def test_ssl_disabled_by_default(self):
        self.assertEqual(['disable'], self._ssl_modes(self._render()))

    def test_ssl_mode_from_env(self):
        config = self._render(CP_CLAIR_DATABASE_SSL_MODE='require')
        self.assertEqual(['require'], self._ssl_modes(config))

    def test_source_keeps_db_settings(self):
        config = self._render(CP_CLAIR_DATABASE_SSL_MODE='require')
        self.assertIn('source: host=db.example.com port=5432 user=clair password=secret '
                      'sslmode=require statement_timeout=60000', config)


if __name__ == '__main__':
    unittest.main()
