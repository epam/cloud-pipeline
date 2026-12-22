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

# Covers the nginx of cp-tinyproxy (issue #5193): it comes from the nginx.org mainline repository, at a version
# with the security fixes of nginx 1.31.11, and its "stream" and "mail" modules are built in. The config that
# the init script writes shall work with it: it loads no module files, as the Rocky Linux packages needed.
#
# The static checks run anywhere. The runtime checks need the nginx of the image: they use $CP_TP_NGINX_BIN,
# or /usr/sbin/nginx, and are skipped when neither exists. They render the nginx config with the init script's
# own code (its config header, nginx_add_proxy_entry and its footer) into a temporary directory and test it.
#
# Python 3 only. Run with `python3 -m unittest test_nginx` (or under pytest) from inside
# deploy/docker/cp-tinyproxy/tests, or inside the image:
#   docker run --rm -v "$PWD/deploy/docker/cp-tinyproxy:/src:ro" --entrypoint python3 <image> \
#       -m unittest discover -s /src/tests -v

import os
import pwd
import re
import shutil
import subprocess
import tempfile
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
CP_TINYPROXY_DIR = os.path.dirname(THIS_DIR)
DOCKERFILE = os.path.join(CP_TINYPROXY_DIR, 'Dockerfile')
INIT = os.path.join(CP_TINYPROXY_DIR, 'init')

# 1.31.10 fixes CVE-2026-132779; 1.31.11 fixes CVE-2026-137663, CVE-2026-141128, CVE-2026-141132,
# CVE-2026-141133, CVE-2026-141135 and CVE-2026-141138
MIN_NGINX_VERSION = (1, 31, 11)
NGINX_REPO_LINES = (
    "'baseurl=https://nginx.org/packages/mainline/centos/$releasever/$basearch/'",
    "'gpgcheck=1'",
    "'gpgkey=https://nginx.org/keys/nginx_signing.key'",
    "'module_hotfixes=true'",
)
CONFIG_HEADER_START = 'cat > "$CP_TP_NGINX_CONFIG" <<EOF'
CONFIG_FOOTER = 'echo " }" >> "$CP_TP_NGINX_CONFIG"'


def _read(path):
    with open(path) as f:
        return f.read()


def _code_lines(text):
    return [line for line in text.splitlines() if not line.lstrip().startswith('#')]


def _version(text):
    match = re.match(r'^(\d+)\.(\d+)\.(\d+)', text)
    return tuple(int(v) for v in match.groups()) if match else None


def _dockerfile_arg(name):
    match = re.search(r'^ARG %s="([^"]+)"' % name, _read(DOCKERFILE), re.M)
    return match.group(1) if match else None


def _nginx_bin():
    for candidate in (os.environ.get('CP_TP_NGINX_BIN'), '/usr/sbin/nginx'):
        if candidate and os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


def _nginx_build_info(nginx_bin):
    # "nginx -V" prints to stderr
    return subprocess.run([nginx_bin, '-V'], stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          universal_newlines=True, check=True).stdout


def _function_end(lines, start):
    """The line that closes the function starting at the given line: a "}" outside its here-documents."""
    heredoc_end = None
    for i in range(start + 1, len(lines)):
        if heredoc_end is not None:
            if lines[i] == heredoc_end:
                heredoc_end = None
            continue
        heredoc = re.search(r'<<-?\s*(\w+)\s*$', lines[i])
        if heredoc:
            heredoc_end = heredoc.group(1)
        elif lines[i] == '}':
            return i
    raise AssertionError('the function at line %d of the init script is not closed' % (start + 1))


def _init_code():
    """The code of the init script that writes the nginx config: nginx_add_proxy_entry and the config header.

    The entries are added after it, and then the config footer, which closes the "stream" block.
    """
    lines = _read(INIT).splitlines()
    header_start = lines.index(CONFIG_HEADER_START)
    header_end = lines.index('EOF', header_start)
    function_start = next(i for i, line in enumerate(lines) if line.startswith('function nginx_add_proxy_entry'))
    function_end = _function_end(lines, function_start)
    if CONFIG_FOOTER not in lines:
        raise AssertionError('the init script has no config footer: ' + CONFIG_FOOTER)
    return '\n'.join(lines[function_start:function_end + 1] + lines[header_start:header_end + 1])


class TestDockerfile(unittest.TestCase):

    def test_nginx_comes_from_the_nginx_org_mainline_repository(self):
        dockerfile = _read(DOCKERFILE)
        for line in NGINX_REPO_LINES:
            self.assertIn(line, dockerfile)

    def test_pinned_nginx_version_has_the_security_fixes(self):
        version = _dockerfile_arg('CP_NGINX_VERSION')
        self.assertIsNotNone(version, 'CP_NGINX_VERSION is not declared in the Dockerfile')
        self.assertGreaterEqual(_version(version), MIN_NGINX_VERSION)

    def test_nginx_is_installed_at_the_pinned_version(self):
        self.assertRegex(_read(DOCKERFILE), r'dnf install -y nginx-\$\{CP_NGINX_VERSION\}')

    def test_no_module_packages_of_rocky_linux(self):
        # nginx.org builds "stream" and "mail" in; the "nginx-mod-*" packages need the nginx of Rocky Linux
        self.assertNotIn('nginx-mod-', '\n'.join(_code_lines(_read(DOCKERFILE))))


class TestInitConfig(unittest.TestCase):

    @unittest.skipIf(shutil.which('bash') is None, 'no bash to parse the init script code')
    def test_config_code_is_taken_whole_from_the_init_script(self):
        result = subprocess.run(['bash', '-n', '-c', _init_code() + '\n' + CONFIG_FOOTER], stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, universal_newlines=True)
        self.assertEqual(0, result.returncode, result.stdout)

    def test_config_loads_no_module_files(self):
        code = _init_code()
        self.assertNotIn('load_module', code)
        self.assertNotIn('/usr/share/nginx/modules', code)

    def test_config_has_stream_and_mail_blocks(self):
        code = _init_code()
        self.assertRegex(code, r'(?m)^stream \{')
        self.assertRegex(code, r'(?m)^mail \{')


@unittest.skipIf(_nginx_bin() is None, 'no nginx binary of the image: set CP_TP_NGINX_BIN')
class TestNginxRuntime(unittest.TestCase):

    def setUp(self):
        self.nginx = _nginx_bin()
        self.dir = tempfile.mkdtemp(prefix='cp-tinyproxy-nginx-')

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def _render_config(self):
        conf = os.path.join(self.dir, 'nginx.conf')
        env = dict(os.environ,
                   CP_TP_NGINX_CONFIG=conf,
                   CP_TP_NGINX_DNS_MAPS=os.path.join(self.dir, 'maps'),
                   CP_TP_NGINX_SMTP_CONFIGS=os.path.join(self.dir, 'smtp'),
                   CP_TP_NGINX_LOG_DIR=os.path.join(self.dir, 'logs'),
                   CP_TP_NGINX_ACCESS_LOG_DISABLED='access_log off;',
                   CP_TP_CLUSTER_RESOLVER='127.0.0.1',
                   CP_TP_NGINX_SMTP_AUTH_SRV_PORT='8000',
                   CP_TP_NGINX_WORKER_CONNECTIONS='1024')
        for name in ('CP_TP_NGINX_DNS_MAPS', 'CP_TP_NGINX_SMTP_CONFIGS', 'CP_TP_NGINX_LOG_DIR'):
            os.makedirs(env[name])
        # The entries as the init script adds them, see CP_TP_TCP_DEST, CP_TP_UDP_DEST and CP_TP_SMTP_DEST:
        # a host name (written as a map) and an IP address over TCP, UDP, and an SMTP proxy
        script = '\n'.join([
            _init_code(),
            'nginx_add_proxy_entry "8443:example.com:443,8022:10.0.0.1:22" "tcp"',
            'nginx_add_proxy_entry "5353:10.0.0.2:53" "udp"',
            'nginx_add_proxy_entry "2525:smtp.example.com:25" "smtp"',
            CONFIG_FOOTER,
        ])
        subprocess.run(['bash', '-c', script], env=env, check=True, stdout=subprocess.DEVNULL)
        config = _read(conf)
        if os.geteuid() == 0:
            try:
                pwd.getpwnam('nginx')
            except KeyError:
                # Outside the image there may be no "nginx" user, which nginx -t requires when run as root
                config = config.replace('user nginx;', '')
        with open(conf, 'w') as f:
            f.write(config)
        return conf

    def test_installed_nginx_version_has_the_security_fixes(self):
        match = re.search(r'nginx/(\d+\.\d+\.\d+)', _nginx_build_info(self.nginx))
        self.assertIsNotNone(match)
        self.assertGreaterEqual(_version(match.group(1)), MIN_NGINX_VERSION)

    def test_stream_and_mail_modules_are_built_in(self):
        flags = _nginx_build_info(self.nginx).split()
        self.assertIn('--with-stream', flags)
        self.assertIn('--with-mail', flags)

    def test_init_config_is_accepted(self):
        conf = self._render_config()
        result = subprocess.run([self.nginx, '-t', '-c', conf, '-p', self.dir], stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, universal_newlines=True)
        self.assertEqual(0, result.returncode, result.stdout + '\n' + _read(conf))
        self.assertIn('test is successful', result.stdout)


if __name__ == '__main__':
    unittest.main()
