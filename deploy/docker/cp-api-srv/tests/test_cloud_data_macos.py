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

# Covers publish_cloud_data_macos_distribution of "init-api": with CP_CLOUD_DATA_APP_NAME set, the
# cloud-data-macos-arm64.zip bundled into the API jar is published as <name>-macos-arm64.zip, byte for byte,
# as the macOS app is signed. Without the name, or without the bundled archive, nothing is published.
# Needs bash and unzip (the image's tools), e.g. in a python:3 Linux container.
# Run with `python3 -m unittest discover -s tests` from inside deploy/docker/cp-api-srv.

import os
import shutil
import subprocess
import tempfile
import unittest
import zipfile

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
INIT_SCRIPT = os.path.join(os.path.dirname(THIS_DIR), 'init-api')
FUNCTION_START = 'function publish_cloud_data_macos_distribution() {'
BUNDLED_PATH = 'BOOT-INF/classes/static/cloud-data-macos-arm64.zip'


def _extract_function():
    with open(INIT_SCRIPT) as f:
        lines = f.read().splitlines()
    start = lines.index(FUNCTION_START)
    end = lines.index('}', start)
    return '\n'.join(lines[start:end + 1])


def _missing_tools():
    return [tool for tool in ('bash', 'unzip') if not shutil.which(tool)]


@unittest.skipIf(_missing_tools(), 'needs %s' % ', '.join(_missing_tools()))
class PublishCloudDataMacosDistributionTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.static_dir = os.path.join(self.tmp, 'static')
        os.mkdir(self.static_dir)
        self.jar = os.path.join(self.tmp, 'pipeline.jar')
        self.archive = os.path.join(self.tmp, 'cloud-data-macos-arm64.zip')
        with zipfile.ZipFile(self.archive, 'w') as z:
            z.writestr('cloud-data-darwin-arm64/cloud-data.app/Contents/MacOS/cloud-data', 'signed binary')
            z.writestr('cloud-data-darwin-arm64/cloud-data.app/Contents/_CodeSignature/CodeResources', 'seal')

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def _build_jar(self, with_macos):
        with zipfile.ZipFile(self.jar, 'w') as z:
            z.writestr('BOOT-INF/classes/static/other.txt', 'not a distribution')
            if with_macos:
                z.write(self.archive, BUNDLED_PATH)

    def _publish(self, name=None):
        env = dict(os.environ, TMPDIR=self.tmp)
        env.pop('CP_CLOUD_DATA_APP_NAME', None)
        if name:
            env['CP_CLOUD_DATA_APP_NAME'] = name
        script = '%s\npublish_cloud_data_macos_distribution "$1" "$2"' % _extract_function()
        return subprocess.run(['bash', '-c', script, 'init-api', self.jar, self.static_dir],
                              env=env, check=True, capture_output=True, text=True)

    def test_published_byte_for_byte_under_the_app_name(self):
        self._build_jar(with_macos=True)
        self._publish(name='MyData')
        self.assertEqual(['MyData-macos-arm64.zip'], os.listdir(self.static_dir))
        with open(self.archive, 'rb') as bundled, \
                open(os.path.join(self.static_dir, 'MyData-macos-arm64.zip'), 'rb') as published:
            self.assertEqual(bundled.read(), published.read())

    def test_nothing_published_without_the_app_name(self):
        self._build_jar(with_macos=True)
        result = self._publish()
        self.assertEqual([], os.listdir(self.static_dir))
        self.assertEqual('', result.stdout)

    def test_nothing_published_without_the_bundled_archive(self):
        self._build_jar(with_macos=False)
        result = self._publish(name='MyData')
        self.assertEqual([], os.listdir(self.static_dir))
        self.assertIn('Cloud Data for macOS is not found', result.stdout)


if __name__ == '__main__':
    unittest.main()
