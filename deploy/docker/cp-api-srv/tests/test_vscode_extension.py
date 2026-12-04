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

# Covers configure_vscode_extension of "init-api": the VS Code extension bundled into the API jar as
# cloud-pipeline-remote.<version>.vsix is published as <name>-remote.<version>.vsix, with <name>-remote.vsix
# linked to it; the update URL inside the package is the unversioned one, and both URLs are exported for the API.
# Needs bash, zip, unzip and GNU sed (the image's tools), e.g. in a python:3 Linux container.
# Run with `python3 -m unittest discover -s tests` from inside deploy/docker/cp-api-srv.

import os
import shutil
import subprocess
import tempfile
import unittest
import zipfile

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
INIT_SCRIPT = os.path.join(os.path.dirname(THIS_DIR), 'init-api')
FUNCTION_START = 'function configure_vscode_extension() {'
BASE_URL = 'https://cp.example.com:443/pipeline/'
VERSION = '0.16.0.1111.0123456789abcdef0123456789abcdef01234567'
ENV_EXAMPLE = ('# CLOUD_PIPELINE_DEFAULT_API_URL=https://example.com/pipeline/restapi\n'
               '# CLOUD_PIPELINE_BRAND_NAME=My Brand\n'
               '# CLOUD_PIPELINE_VSIX_UPDATE_URL=https://example.com/pipeline/cloud-pipeline-remote.vsix\n')


def _extract_function():
    with open(INIT_SCRIPT) as f:
        lines = f.read().splitlines()
    start = lines.index(FUNCTION_START)
    end = lines.index('}', start)
    return '\n'.join(lines[start:end + 1])


def _missing_tools():
    missing = [tool for tool in ('bash', 'zip', 'unzip') if not shutil.which(tool)]
    try:
        subprocess.run(['sed', '--version'], check=True, capture_output=True)
    except (OSError, subprocess.CalledProcessError):
        missing.append('GNU sed')
    return missing


@unittest.skipIf(_missing_tools(), 'needs %s' % ', '.join(_missing_tools()))
class ConfigureVscodeExtensionTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.static_dir = os.path.join(self.tmp, 'static')
        os.mkdir(self.static_dir)
        self.jar = os.path.join(self.tmp, 'pipeline.jar')

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def _build_jar(self, bundled_name):
        vsix = os.path.join(self.tmp, 'bundled.vsix')
        with zipfile.ZipFile(vsix, 'w') as z:
            z.writestr('extension.vsixmanifest', '<DisplayName>Cloud Pipeline Remote</DisplayName>')
            z.writestr('extension/package.json', '{"name": "cloud-pipeline-remote", "publisher": "cloud-pipeline"}')
            z.writestr('extension/README.md', 'Cloud Pipeline Remote')
            z.writestr('extension/.env.example', ENV_EXAMPLE)
        with zipfile.ZipFile(self.jar, 'w') as z:
            z.writestr('BOOT-INF/classes/static/other.txt', 'not an extension')
            if bundled_name:
                z.write(vsix, 'BOOT-INF/classes/static/' + bundled_name)

    def _configure(self, brand=None):
        env = dict(os.environ,
                   TMPDIR=self.tmp,
                   CP_API_SRV_EXTERNAL_HOST='cp.example.com',
                   CP_API_SRV_EXTERNAL_PORT='443',
                   CP_API_SRV_STATIC_DIR=self.static_dir)
        for name in ('VSC_EXTENSION_NAME', 'CP_API_VSC_EXTENSION_URL_FULL', 'CP_API_VSC_EXTENSION_URL_SHORT'):
            env.pop(name, None)
        if brand:
            env['VSC_EXTENSION_NAME'] = brand
        script = ('%s\nconfigure_vscode_extension "$1" "$2"\n'
                  'echo "URL_FULL=$CP_API_VSC_EXTENSION_URL_FULL"\n'
                  'echo "URL_SHORT=$CP_API_VSC_EXTENSION_URL_SHORT"') % _extract_function()
        return subprocess.run(['bash', '-c', script, 'init-api', self.jar, self.static_dir],
                              env=env, check=True, capture_output=True, text=True)

    def _exported_urls(self, result):
        lines = result.stdout.splitlines()
        return [line.split('=', 1)[1] for line in lines if line.startswith(('URL_FULL=', 'URL_SHORT='))]

    def _published(self):
        return sorted(name for name in os.listdir(self.static_dir) if name.endswith('.vsix'))

    def _read(self, name, member):
        with zipfile.ZipFile(os.path.join(self.static_dir, name)) as z:
            return z.read(member).decode()

    def test_versioned_file_with_fixed_name_linked_to_it(self):
        self._build_jar('cloud-pipeline-remote.%s.vsix' % VERSION)
        result = self._configure()
        versioned = 'cloud-pipeline-remote.%s.vsix' % VERSION
        self.assertEqual([BASE_URL + versioned, BASE_URL + 'cloud-pipeline-remote.vsix'],
                         self._exported_urls(result))
        self.assertEqual(sorted(['cloud-pipeline-remote.vsix', versioned]), self._published())
        link = os.path.join(self.static_dir, 'cloud-pipeline-remote.vsix')
        self.assertTrue(os.path.islink(link))
        self.assertEqual(versioned, os.readlink(link))
        self.assertFalse(os.path.islink(os.path.join(self.static_dir, versioned)))
        env = self._read(versioned, 'extension/.env')
        self.assertIn('CLOUD_PIPELINE_DEFAULT_API_URL=https://cp.example.com:443/pipeline/restapi\n', env)
        self.assertIn('CLOUD_PIPELINE_VSIX_UPDATE_URL='
                      'https://cp.example.com:443/pipeline/cloud-pipeline-remote.vsix\n', env)
        self.assertNotIn('CLOUD_PIPELINE_BRAND_NAME', env)

    def test_branded_versioned_file_with_fixed_name_linked_to_it(self):
        self._build_jar('cloud-pipeline-remote.%s.vsix' % VERSION)
        result = self._configure(brand='My Brand')
        versioned = 'my-brand-remote.%s.vsix' % VERSION
        self.assertEqual([BASE_URL + versioned, BASE_URL + 'my-brand-remote.vsix'], self._exported_urls(result))
        self.assertEqual(sorted(['my-brand-remote.vsix', versioned]), self._published())
        self.assertEqual(versioned, os.readlink(os.path.join(self.static_dir, 'my-brand-remote.vsix')))
        env = self._read('my-brand-remote.vsix', 'extension/.env')
        self.assertIn('CLOUD_PIPELINE_BRAND_NAME=My Brand\n', env)
        self.assertIn('CLOUD_PIPELINE_VSIX_UPDATE_URL='
                      'https://cp.example.com:443/pipeline/my-brand-remote.vsix\n', env)
        self.assertIn('"publisher": "my-brand"', self._read(versioned, 'extension/package.json'))

    def test_unversioned_bundle_published_under_fixed_name_only(self):
        self._build_jar('cloud-pipeline-remote.vsix')
        result = self._configure()
        self.assertEqual([BASE_URL + 'cloud-pipeline-remote.vsix'] * 2, self._exported_urls(result))
        self.assertEqual(['cloud-pipeline-remote.vsix'], self._published())
        self.assertFalse(os.path.islink(os.path.join(self.static_dir, 'cloud-pipeline-remote.vsix')))

    def test_jar_without_extension_publishes_nothing(self):
        self._build_jar(None)
        result = self._configure()
        self.assertEqual([], self._published())
        self.assertIn('VS Code extension is not found', result.stdout)
        self.assertEqual(['', ''], self._exported_urls(result))


if __name__ == '__main__':
    unittest.main()
