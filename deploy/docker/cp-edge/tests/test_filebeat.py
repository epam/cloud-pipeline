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

# Covers the Filebeat start of the "init" of cp-edge, its security log and WebDAV audit instances: filebeat 6.8 for the Elasticsearch of cp-search-elk, filebeat-oss 7.10
# for OpenSearch (CP_SEARCH_ELK_TYPE=opensearch), with the scheme and the basic auth of CP_SEARCH_ELK_AUTH_SECRET.
#
# The init script's own "Run Filebeat" code runs against the configs that the Dockerfile copies, in a temporary
# directory, with "nohup" stubbed. Needs bash and envsubst; the rendered config checks also need PyYAML.
# Run with `python3 -m unittest discover -s tests` (or under pytest) from inside deploy/docker/cp-edge.

import os
import re
import shutil
import subprocess
import tempfile
import unittest

try:
    import yaml
except ImportError:
    yaml = None

IMAGE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DOCKERFILE = os.path.join(IMAGE_DIR, 'Dockerfile')
INIT = os.path.join(IMAGE_DIR, 'init')
IMAGE_PATHS = ('/opt/filebeat-oss', '/etc/filebeat')
OPENSEARCH_CONFIGS = ['filebeat-security-log.yml', 'filebeat-audit-dav.yml']
SECRET_USER = 'cp-user'
SECRET_PASSWORD = 'P#ss: w\'o"rd$1 x!,{}[]&*:%'


def _read(path):
    with open(path) as f:
        return f.read()


def _filebeat_code():
    lines = _read(INIT).splitlines()
    start = next(i for i, line in enumerate(lines) if line.lstrip().startswith('# Run Filebeat'))
    indent = lines[start][:len(lines[start]) - len(lines[start].lstrip())]
    end = lines.index(indent + 'fi', start)
    return '\n'.join(line[len(indent):] for line in lines[start:end + 1])


def _dockerfile_copies():
    return re.findall(r'^(?:COPY|ADD) (\S*filebeat\S*) (\S+)$', _read(DOCKERFILE), re.M)


@unittest.skipIf(shutil.which('bash') is None or shutil.which('envsubst') is None, 'needs bash and envsubst')
class TestRunFilebeat(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)
        for source, target in _dockerfile_copies():
            target_dir = self._path(target)
            os.makedirs(target_dir, exist_ok=True)
            sources = [os.path.join(IMAGE_DIR, source)] if '*' not in source else \
                [os.path.join(IMAGE_DIR, os.path.dirname(source), name)
                 for name in os.listdir(os.path.join(IMAGE_DIR, os.path.dirname(source)))]
            for path in sources:
                self.assertTrue(os.path.isfile(path), 'the Dockerfile copies a missing file: ' + path)
                shutil.copy(path, target_dir)

    def _path(self, image_path):
        for prefix in IMAGE_PATHS:
            if image_path.startswith(prefix):
                return self.tmp + image_path
        raise AssertionError('a Filebeat file outside %s: %s' % (IMAGE_PATHS, image_path))

    def _run(self, **env):
        code = _filebeat_code()
        for prefix in IMAGE_PATHS:
            code = code.replace(prefix, self.tmp + prefix)
        script = 'nohup() { echo "$*" >> "%s/calls"; }\n%s\nwait\n' % (self.tmp, code)
        env = dict(env, PATH=os.environ['PATH'], CP_SEARCH_ELK_INTERNAL_HOST='search.example',
                   CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT='443')
        subprocess.run(['bash', '-c', script], env=env, cwd=self.tmp, check=True)
        return _read(os.path.join(self.tmp, 'calls')).splitlines()

    def _output(self, config_dir, name):
        return yaml.safe_load(_read(os.path.join(self.tmp + config_dir, name)))['output.elasticsearch']

    def test_elasticsearch_is_the_default(self):
        calls = self._run()
        self.assertEqual(2, len(calls), calls)
        for name in ('filebeat-security-log.yml', 'filebeat-audit-dav.yml'):
            self.assertTrue(any(call.startswith('filebeat ') and call.endswith('-c ' + name) for call in calls), calls)

    @unittest.skipIf(yaml is None, 'needs PyYAML')
    def test_elasticsearch_configs_are_plain_http_without_auth(self):
        for name in ('filebeat-security-log.yml', 'filebeat-audit-dav.yml'):
            output = self._output('/etc/filebeat', name)
            self.assertEqual(['http://${CP_SEARCH_ELK_INTERNAL_HOST}:${CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT}'],
                             output['hosts'])
            self.assertNotIn('username', output)

    @unittest.skipIf(yaml is None, 'needs PyYAML')
    def test_opensearch_runs_filebeat_oss_with_scheme_and_auth(self):
        calls = self._run(CP_SEARCH_ELK_TYPE='opensearch', CP_SEARCH_ELK_INTERNAL_SCHEME='https',
                          CP_SEARCH_ELK_AUTH_SECRET=SECRET_USER + ':' + SECRET_PASSWORD)
        self.assertEqual(len(OPENSEARCH_CONFIGS), len(calls), calls)
        self.assertTrue(all(call.startswith(self.tmp + '/opt/filebeat-oss/filebeat ') for call in calls), calls)
        for name in OPENSEARCH_CONFIGS:
            # the stubbed "nohup" calls run in the background, in any order
            self.assertTrue(any(call.endswith('-c %s/opt/filebeat-oss/%s' % (self.tmp, name)) for call in calls),
                            calls)
            output = self._output('/opt/filebeat-oss', name)
            self.assertEqual(['https://search.example:443'], output['hosts'])
            self.assertEqual(SECRET_USER, output['username'])
            self.assertEqual(SECRET_PASSWORD, output['password'])

    @unittest.skipIf(yaml is None, 'needs PyYAML')
    def test_opensearch_without_auth_defaults_to_http(self):
        self._run(CP_SEARCH_ELK_TYPE='opensearch')
        for name in OPENSEARCH_CONFIGS:
            output = self._output('/opt/filebeat-oss', name)
            self.assertEqual(['http://search.example:443'], output['hosts'])
            self.assertEqual('', output['username'])
            self.assertEqual('', output['password'])


if __name__ == '__main__':
    unittest.main()
