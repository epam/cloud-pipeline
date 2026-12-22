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

# Covers the move of cp-docker-registry to a supported Alpine release (issue #5193). The registry stays on
# docker/distribution 2.7.1: its binary, default config and entrypoint are copied from the registry:2.7.1 image.
# nginx comes from the nginx.org mainline repository, at a version with the security fixes of nginx 1.31.11.
# update_config.sh shall keep the storage section of config.yml indented under "storage:" with the shell of the
# new Alpine (busybox 1.38), which, as bash does, strips the leading whitespace in "read".
#
# The static checks and the update_config.sh checks run anywhere with "sh" (bash or busybox). The image checks
# run when $CP_DOCKER_REGISTRY_IMAGE names a built image and docker is available: they run the scripts inside it,
# as the image has no Python.
#
# Python 3 only. Run with `python3 -m unittest test_registry_image` (or under pytest) from inside
# deploy/docker/cp-docker-registry/tests, e.g.:
#   docker build -t cp-docker-registry:test deploy/docker/cp-docker-registry
#   CP_DOCKER_REGISTRY_IMAGE=cp-docker-registry:test python3 -m unittest test_registry_image -v

import hashlib
import os
import re
import shutil
import subprocess
import tempfile
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
CP_DOCKER_REGISTRY_DIR = os.path.dirname(THIS_DIR)
DOCKERFILE = os.path.join(CP_DOCKER_REGISTRY_DIR, 'Dockerfile')
UPDATE_CONFIG = os.path.join(CP_DOCKER_REGISTRY_DIR, 'update_config.sh')
NGINX_SIGNING_KEY = os.path.join(CP_DOCKER_REGISTRY_DIR, 'nginx_signing.rsa.pub')

REGISTRY_IMAGE = 'registry:2.7.1'
REGISTRY_VERSION = 'v2.7.1'
# 1.31.10 fixes CVE-2026-132779; 1.31.11 fixes CVE-2026-137663, CVE-2026-141128, CVE-2026-141132,
# CVE-2026-141133, CVE-2026-141135 and CVE-2026-141138
MIN_NGINX_VERSION = (1, 31, 11)
# https://nginx.org/keys/nginx_signing.rsa.pub, its modulus checked against https://nginx.org/en/linux_packages.html
NGINX_SIGNING_KEY_SHA256 = 'ff7cf138acc09f2a5029300ab713fe6a1440605fca72e2bab76a4da9206fec87'
CMD = '["/update_nginx_config.sh; /update_config.sh; /setup_cron.sh; /entrypoint.sh /etc/docker/registry/config.yml"]'

CONFIG_TOP_LEVEL_KEYS = ['version', 'log', 'auth', 'notifications', 'health', 'storage']
# The storage driver each CP_CLOUD_PLATFORM gets, with the environment update_config.sh needs for it
STORAGE_VARIANTS = {
    'filesystem': {},
    's3': {'CP_DOCKER_STORAGE_TYPE': 'obj', 'CP_CLOUD_PLATFORM': 'aws', 'CP_CLOUD_REGION_ID': 'eu-central-1',
           'CP_DOCKER_STORAGE_KEY_NAME': 'key', 'CP_DOCKER_STORAGE_KEY_SECRET': 'secret',
           'CP_DOCKER_STORAGE_CONTAINER': 'bucket', 'CP_DOCKER_STORAGE_ENDPOINT': 'https://s3.example.com'},
    'azure': {'CP_DOCKER_STORAGE_TYPE': 'obj', 'CP_CLOUD_PLATFORM': 'az', 'CP_AZURE_STORAGE_ACCOUNT': 'account',
              'CP_AZURE_STORAGE_KEY': 'key', 'CP_DOCKER_STORAGE_CONTAINER': 'container'},
    'gcs': {'CP_DOCKER_STORAGE_TYPE': 'obj', 'CP_CLOUD_PLATFORM': 'gcp', 'CP_DOCKER_STORAGE_CONTAINER': 'bucket',
            'CP_CLOUD_CREDENTIALS_LOCATION': '/root/.cloud/credentials.json'},
}
COMMON_ENV = {'CP_DOCKER_INTERNAL_HOST': 'registry.example.com', 'CP_DOCKER_INTERNAL_PORT': '443',
              'CP_API_SRV_INTERNAL_HOST': 'api.example.com', 'CP_API_SRV_INTERNAL_PORT': '31080',
              'CP_API_JWT_ADMIN': 'jwt'}
# update_config.sh trusts the API certificate first: these stand in for "ln" and "update-ca-certificates"
STUB_COMMANDS = ('ln', 'update-ca-certificates')


def _read(path):
    with open(path) as f:
        return f.read()


def _version(text):
    match = re.match(r'^(\d+)\.(\d+)\.(\d+)', text)
    return tuple(int(v) for v in match.groups()) if match else None


def _dockerfile_arg(name):
    match = re.search(r'^ARG %s="([^"]+)"' % name, _read(DOCKERFILE), re.M)
    return match.group(1) if match else None


def _shells():
    """The shells to run update_config.sh with: "sh", and busybox's where it is installed."""
    shells = [['sh']]
    if shutil.which('busybox'):
        shells.append(['busybox', 'sh'])
    return shells


def _registry_image():
    image = os.environ.get('CP_DOCKER_REGISTRY_IMAGE')
    return image if image and shutil.which('docker') else None


def _docker_run(image, script, env=None, volumes=None):
    args = ['docker', 'run', '--rm', '--entrypoint', 'sh']
    for name, value in (env or {}).items():
        args += ['-e', '%s=%s' % (name, value)]
    for host_path, container_path in (volumes or {}).items():
        args += ['-v', '%s:%s' % (host_path, container_path)]
    return subprocess.run(args + [image, '-c', script], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          universal_newlines=True)


def _storage_section(config):
    lines = config.splitlines()
    start = lines.index('storage:')
    return lines[start + 1:]


class ConfigAssertions(object):

    def assert_storage_driver_is_nested(self, config, driver):
        top_level_keys = [line.split(':', 1)[0] for line in config.splitlines() if re.match(r'^[a-z]', line)]
        self.assertEqual(CONFIG_TOP_LEVEL_KEYS, top_level_keys, config)
        section = [line.rstrip() for line in _storage_section(config) if line.strip()]
        self.assertIn('  %s:' % driver, section, config)
        driver_options = section[section.index('  %s:' % driver) + 1:]
        self.assertTrue(driver_options, config)
        for line in driver_options:
            self.assertRegex(line, r'^    \S', config)


class TestDockerfile(unittest.TestCase):

    def test_registry_files_come_from_the_registry_image(self):
        dockerfile = _read(DOCKERFILE)
        self.assertEqual(REGISTRY_IMAGE, _dockerfile_arg('CP_REGISTRY_IMAGE'))
        self.assertRegex(dockerfile, r'(?m)^FROM \$\{CP_REGISTRY_IMAGE\} AS registry$')
        for path in ('/bin/registry', '/etc/docker/registry/config.yml', '/entrypoint.sh'):
            self.assertIn('COPY --from=registry %s %s' % (path, path), dockerfile)

    def test_nginx_repository_matches_the_alpine_release(self):
        dockerfile = _read(DOCKERFILE)
        alpine = re.search(r'(?m)^FROM alpine:(\d+)\.(\d+)\.\d+$', dockerfile)
        self.assertIsNotNone(alpine, 'the Dockerfile does not build on a pinned alpine image')
        self.assertIn('@nginx https://nginx.org/packages/mainline/alpine/v%s.%s/main' % alpine.groups(), dockerfile)

    def test_pinned_nginx_version_has_the_security_fixes(self):
        version = _dockerfile_arg('CP_NGINX_VERSION')
        self.assertIsNotNone(version, 'CP_NGINX_VERSION is not declared in the Dockerfile')
        self.assertGreaterEqual(_version(version), MIN_NGINX_VERSION)
        self.assertIn('nginx@nginx=${CP_NGINX_VERSION}', _read(DOCKERFILE))

    def test_nginx_signing_key_is_the_checked_one(self):
        with open(NGINX_SIGNING_KEY, 'rb') as f:
            self.assertEqual(NGINX_SIGNING_KEY_SHA256, hashlib.sha256(f.read()).hexdigest())
        self.assertIn('ADD nginx_signing.rsa.pub /etc/apk/keys/nginx_signing.rsa.pub', _read(DOCKERFILE))

    def test_container_command_is_kept(self):
        self.assertIn('ENTRYPOINT ["/bin/sh", "-c"]', _read(DOCKERFILE))
        self.assertIn('CMD ' + CMD, _read(DOCKERFILE))


class TestUpdateConfig(ConfigAssertions, unittest.TestCase):

    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix='cp-docker-registry-config-')
        stubs = os.path.join(self.dir, 'bin')
        os.makedirs(stubs)
        for command in STUB_COMMANDS:
            stub = os.path.join(stubs, command)
            with open(stub, 'w') as f:
                f.write('#!/bin/sh\nexit 0\n')
            os.chmod(stub, 0o755)
        self.path = stubs + os.pathsep + os.environ.get('PATH', '')

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def _config(self, shell, variant):
        config_path = os.path.join(self.dir, 'config.yml')
        env = {name: value for name, value in os.environ.items() if not name.startswith('CP_')}
        env.update(COMMON_ENV, PATH=self.path, **STORAGE_VARIANTS[variant])
        subprocess.run(shell + [UPDATE_CONFIG, config_path], env=env, check=True,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return _read(config_path)

    def test_storage_driver_is_nested_under_storage(self):
        for shell in _shells():
            for variant in STORAGE_VARIANTS:
                with self.subTest(shell=' '.join(shell), storage=variant):
                    self.assert_storage_driver_is_nested(self._config(shell, variant), variant)

    def test_s3_endpoint_is_an_option_of_the_s3_driver(self):
        for shell in _shells():
            with self.subTest(shell=' '.join(shell)):
                section = _storage_section(self._config(shell, 's3'))
                self.assertIn('    regionendpoint: https://s3.example.com', section)


@unittest.skipIf(_registry_image() is None, 'no image to check: set CP_DOCKER_REGISTRY_IMAGE')
class TestRegistryImage(ConfigAssertions, unittest.TestCase):

    def setUp(self):
        self.image = _registry_image()
        self.dir = tempfile.mkdtemp(prefix='cp-docker-registry-image-')

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def test_registry_version_is_kept(self):
        result = _docker_run(self.image, 'registry --version')
        self.assertEqual(0, result.returncode, result.stdout)
        self.assertIn(REGISTRY_VERSION, result.stdout.split())

    def test_installed_nginx_version_has_the_security_fixes(self):
        result = _docker_run(self.image, 'nginx -v')
        match = re.search(r'nginx/(\d+\.\d+\.\d+)', result.stdout)
        self.assertIsNotNone(match, result.stdout)
        self.assertGreaterEqual(_version(match.group(1)), MIN_NGINX_VERSION)

    def test_storage_driver_is_nested_under_storage(self):
        # The shell of the image runs update_config.sh, as the container command does
        script = ('mkdir -p /tmp/stubs && for c in %s; do printf "#!/bin/sh\\nexit 0\\n" > /tmp/stubs/$c; '
                  'chmod +x /tmp/stubs/$c; done && PATH=/tmp/stubs:$PATH /update_config.sh /out/config.yml'
                  % ' '.join(STUB_COMMANDS))
        for variant, env in STORAGE_VARIANTS.items():
            with self.subTest(storage=variant):
                result = _docker_run(self.image, script, env=dict(COMMON_ENV, **env), volumes={self.dir: '/out'})
                self.assertEqual(0, result.returncode, result.stdout)
                self.assert_storage_driver_is_nested(_read(os.path.join(self.dir, 'config.yml')), variant)

    @unittest.skipIf(shutil.which('openssl') is None, 'no openssl to create a test certificate')
    def test_nginx_accepts_the_generated_config(self):
        pki = os.path.join(self.dir, 'pki')
        os.makedirs(pki)
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
                        '-subj', '/CN=registry.example.com',
                        '-keyout', os.path.join(pki, 'docker-private-key.pem'),
                        '-out', os.path.join(pki, 'docker-public-cert.pem')],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for name in os.listdir(pki):
            os.chmod(os.path.join(pki, name), 0o644)
        # update_nginx_config.sh starts nginx as its last command: here the config is only tested
        script = 'sed "/^nginx$/d" /update_nginx_config.sh > /tmp/update_nginx_config.sh && ' \
                 'sh /tmp/update_nginx_config.sh && nginx -t'
        env = dict(COMMON_ENV, CP_DOCKER_EXTERNAL_HOST='registry.external.example.com',
                   CP_API_SRV_EXTERNAL_HOST='api.external.example.com', CP_API_SRV_EXTERNAL_PORT='443')
        result = _docker_run(self.image, script, env=env, volumes={pki: '/opt/docker-registry/pki:ro'})
        self.assertEqual(0, result.returncode, result.stdout)
        self.assertIn('test is successful', result.stdout)


if __name__ == '__main__':
    unittest.main()
