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

# Covers the nginx of cp-tests/e2e-endpoints (issue #5193): the image is on Rocky Linux 9.8, and nginx comes from the
# nginx.org mainline repository, at a version with the security fixes of nginx 1.31.11. The sample server of
# that package ("conf.d/default.conf", port 80) is removed, so the endpoint's server is the only one.
#
# The static checks run anywhere. The runtime checks run inside the image: they need its nginx ($CP_E2E_NGINX_BIN,
# or /usr/sbin/nginx) and its /etc/nginx, and are skipped without them.
#
# Python 3 only. Run with `python3 -m unittest test_nginx` (or under pytest) from inside
# deploy/docker/cp-tests/e2e-endpoints/tests, or inside the image:
#   docker run --rm -v "$PWD/deploy/docker/cp-tests/e2e-endpoints:/src:ro" --entrypoint python3 <image> \
#       -m unittest discover -s /src/tests -v

import os
import re
import subprocess
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
CP_E2E_ENDPOINTS_DIR = os.path.dirname(THIS_DIR)
DOCKERFILE = os.path.join(CP_E2E_ENDPOINTS_DIR, 'Dockerfile')
NGINX_CONF = os.path.join(CP_E2E_ENDPOINTS_DIR, 'nginx.conf')

# 1.31.10 fixes CVE-2026-132779; 1.31.11 fixes CVE-2026-137663, CVE-2026-141128, CVE-2026-141132,
# CVE-2026-141133, CVE-2026-141135 and CVE-2026-141138
MIN_NGINX_VERSION = (1, 31, 11)
BASE_IMAGE = 'rockylinux/rockylinux:9.8'
NGINX_REPO_LINES = (
    "'baseurl=https://nginx.org/packages/mainline/centos/$releasever/$basearch/'",
    "'gpgcheck=1'",
    "'gpgkey=https://nginx.org/keys/nginx_signing.key'",
    "'module_hotfixes=true'",
)
LISTEN_PORTS = ['8081']


def _read(path):
    with open(path) as f:
        return f.read()


def _strip_comments(conf):
    return '\n'.join(line.split('#', 1)[0] for line in conf.splitlines())


def _version(text):
    match = re.match(r'^(\d+)\.(\d+)\.(\d+)', text)
    return tuple(int(v) for v in match.groups()) if match else None


def _dockerfile_arg(name):
    match = re.search(r'^ARG %s="?([^"\s]+)"?' % name, _read(DOCKERFILE), re.M)
    return match.group(1) if match else None


def _nginx_bin():
    for candidate in (os.environ.get('CP_E2E_NGINX_BIN'), '/usr/sbin/nginx'):
        if candidate and os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


def _in_image():
    return _nginx_bin() is not None and os.path.isfile('/etc/nginx/mime.types')


def _run(args):
    # nginx prints "-V", "-t" and "-T" diagnostics to stderr
    return subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)


class TestDockerfile(unittest.TestCase):

    def test_base_image_is_rocky_linux_9_8(self):
        self.assertEqual(BASE_IMAGE, _dockerfile_arg('BASE_IMAGE'))

    def test_nginx_comes_from_the_nginx_org_mainline_repository(self):
        dockerfile = _read(DOCKERFILE)
        for line in NGINX_REPO_LINES:
            self.assertIn(line, dockerfile)

    def test_pinned_nginx_version_has_the_security_fixes(self):
        version = _dockerfile_arg('CP_NGINX_VERSION')
        self.assertIsNotNone(version, 'CP_NGINX_VERSION is not declared in the Dockerfile')
        self.assertGreaterEqual(_version(version), MIN_NGINX_VERSION)

    def test_nginx_is_installed_at_the_pinned_version(self):
        self.assertRegex(_read(DOCKERFILE), r'(dnf|yum) install -y nginx-\$\{CP_NGINX_VERSION\}')

    def test_sample_server_of_the_package_is_removed(self):
        self.assertIn('rm -f /etc/nginx/conf.d/default.conf', _read(DOCKERFILE))


class TestNginxConf(unittest.TestCase):

    def test_loads_no_module_files(self):
        conf = _strip_comments(_read(NGINX_CONF))
        self.assertNotIn('load_module', conf)
        self.assertNotIn('/usr/share/nginx/modules', conf)

    def test_listens_on_the_endpoint_port(self):
        self.assertEqual(LISTEN_PORTS, re.findall(r'^\s*listen\s+(\d+)', _strip_comments(_read(NGINX_CONF)), re.M))


@unittest.skipIf(not _in_image(), 'not inside the image: no nginx binary (set CP_E2E_NGINX_BIN) or /etc/nginx')
class TestNginxRuntime(unittest.TestCase):

    def test_installed_nginx_version_has_the_security_fixes(self):
        match = re.search(r'nginx/(\d+\.\d+\.\d+)', _run([_nginx_bin(), '-V']).stdout)
        self.assertIsNotNone(match)
        self.assertGreaterEqual(_version(match.group(1)), MIN_NGINX_VERSION)

    def test_config_is_accepted(self):
        result = _run([_nginx_bin(), '-t', '-c', NGINX_CONF])
        self.assertEqual(0, result.returncode, result.stdout)

    def test_only_the_endpoint_port_is_served(self):
        # "nginx -T" dumps the config with every included file, conf.d/*.conf among them
        result = _run([_nginx_bin(), '-T', '-c', NGINX_CONF])
        self.assertEqual(0, result.returncode, result.stdout)
        self.assertEqual(LISTEN_PORTS, re.findall(r'^\s*listen\s+(\d+)', _strip_comments(result.stdout), re.M))


if __name__ == '__main__':
    unittest.main()
