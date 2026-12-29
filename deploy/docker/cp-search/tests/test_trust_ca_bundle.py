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

# Covers the CA bundle of the cp-search image (issue #5236):
# - trust-ca-bundle copies the bundle to the anchors of the system trust, and runs update-ca-trust, which is stubbed
# - init runs trust-ca-bundle with CP_SEARCH_CA_BUNDLE before it starts the agent, and not when it is not set
# - with the real update-ca-trust, Java trusts the bundle (needs root and unshare, see the class)
# The init tests stop init once its stub "java" on PATH has started.
# Run with `python3 -m unittest discover -s .` from inside deploy/docker/cp-search/tests, on Linux, with bash, nohup
# and tail on PATH.

import os
import shutil
import signal
import stat
import subprocess
import tempfile
import time
import unittest

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
IMAGE_DIR = os.path.dirname(THIS_DIR)
TRUST_CA_BUNDLE = os.path.join(IMAGE_DIR, 'trust-ca-bundle')
INIT_SCRIPT = os.path.join(IMAGE_DIR, 'init')
BASH = shutil.which('bash') or '/bin/bash'
TIMEOUT = 30

CERTIFICATE = '-----BEGIN CERTIFICATE-----\nMIIB%s\n-----END CERTIFICATE-----\n'


def _script(directory, name, body):
    path = os.path.join(directory, name)
    with open(path, 'w') as script:
        script.write('#!/bin/bash\n' + body)
    os.chmod(path, os.stat(path).st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    return path


class TestTrustCaBundle(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix='cp-search-trust-')
        self.bin = os.path.join(self.tmp, 'bin')
        os.makedirs(self.bin)
        self.anchors = os.path.join(self.tmp, 'anchors')
        self.output = os.path.join(self.tmp, 'extracted')
        self.calls = os.path.join(self.tmp, 'update-ca-trust.calls')
        self.update_ca_trust(0)
        # The trust store of the container before the script: the 2 CAs of the system
        os.makedirs(os.path.join(self.output, 'pem'))
        with open(os.path.join(self.output, 'pem', 'tls-ca-bundle.pem'), 'w') as extracted:
            extracted.write(CERTIFICATE % 'system' * 2)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def update_ca_trust(self, exit_code):
        # Like the real one, the stub writes pem/tls-ca-bundle.pem into the -o directory: the 2 CAs of the system and
        # the certificates of the anchors. It records its arguments, and the anchors it finds
        system = os.path.join(self.tmp, 'system.pem')
        with open(system, 'w') as system_cas:
            system_cas.write(CERTIFICATE % 'system' * 2)
        _script(self.bin, 'update-ca-trust',
                'echo "$* anchors=[$(ls "%(anchors)s" 2>/dev/null | tr "\\n" " ")]" >> "%(calls)s"\n'
                'echo "stub output"\n'
                'if [ %(code)d -ne 0 ]; then exit %(code)d; fi\n'
                'mkdir -p "$3/pem"\n'
                'cat "%(system)s" "%(anchors)s"/*.pem > "$3/pem/tls-ca-bundle.pem" 2>/dev/null\n'
                'exit 0\n'
                % {'anchors': self.anchors, 'calls': self.calls, 'code': exit_code, 'system': system})

    def bundle(self, *certificates):
        path = os.path.join(self.tmp, 'bundle.pem')
        with open(path, 'w') as bundle:
            bundle.write(''.join(certificates))
        return path

    def run_script(self, *args):
        env = {'PATH': self.bin + os.pathsep + '/usr/bin' + os.pathsep + '/bin',
               'CP_SEARCH_CA_ANCHORS_DIR': self.anchors, 'CP_SEARCH_CA_TRUST_OUTPUT_DIR': self.output}
        result = subprocess.run([BASH, TRUST_CA_BUNDLE] + list(args), env=env, stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, universal_newlines=True, timeout=TIMEOUT)
        self.assertEqual(0, result.returncode, result.stdout)
        return result.stdout

    def read_calls(self):
        if not os.path.exists(self.calls):
            return []
        with open(self.calls) as calls:
            return calls.read().splitlines()

    def anchor_path(self):
        return os.path.join(self.anchors, 'cp-search-ca-bundle.pem')

    def anchor(self):
        with open(self.anchor_path()) as anchor:
            return anchor.read()

    def previous_copy(self):
        os.makedirs(self.anchors)
        with open(self.anchor_path(), 'w') as old:
            old.write(CERTIFICATE % 'old')

    def test_the_bundle_is_added_to_the_anchors_and_the_trust_store_is_updated(self):
        content = CERTIFICATE % 'first' + 'some text between\n' + CERTIFICATE % 'second'
        out = self.run_script(self.bundle(content))
        self.assertEqual(content, self.anchor())
        self.assertEqual(['extract -o %s anchors=[cp-search-ca-bundle.pem ]' % self.output], self.read_calls())
        self.assertIn('[INFO] Added the CA bundle %s (2 certificates) to the trust store: it has 4 CA certificates'
                      % os.path.join(self.tmp, 'bundle.pem'), out)

    def test_trusted_certificate_blocks_count(self):
        out = self.run_script(self.bundle(CERTIFICATE.replace('CERTIFICATE', 'TRUSTED CERTIFICATE') % 'first'))
        self.assertIn('(1 certificates)', out)
        self.assertTrue(os.path.exists(self.anchor_path()))

    def test_the_copy_of_a_previous_start_is_replaced(self):
        self.previous_copy()
        self.update_ca_trust(0)
        out = self.run_script(self.bundle(CERTIFICATE % 'new'))
        self.assertEqual(CERTIFICATE % 'new', self.anchor())
        # the 2 CAs of the system and the new one, not the old one
        self.assertIn('(1 certificates) to the trust store: it has 3 CA certificates', out)

    def test_a_missing_bundle_adds_nothing(self):
        out = self.run_script(os.path.join(self.tmp, 'missing.pem'))
        self.assertIn('[WARN] The CA bundle', out)
        self.assertFalse(os.path.exists(self.anchors))
        self.assertEqual([], self.read_calls())

    def test_a_missing_bundle_removes_the_copy_of_a_previous_start(self):
        self.previous_copy()
        out = self.run_script(os.path.join(self.tmp, 'missing.pem'))
        self.assertFalse(os.path.exists(self.anchor_path()))
        self.assertEqual(['extract -o %s anchors=[]' % self.output], self.read_calls())
        self.assertIn('[INFO] Removed the CA certificates of a previous start from the trust store', out)

    def test_a_bundle_without_certificates_removes_the_copy_of_a_previous_start(self):
        self.previous_copy()
        out = self.run_script(self.bundle('not a certificate\n'))
        self.assertIn('has no certificates', out)
        self.assertFalse(os.path.exists(self.anchor_path()))
        self.assertEqual(['extract -o %s anchors=[]' % self.output], self.read_calls())

    def test_no_bundle_argument_adds_nothing(self):
        out = self.run_script()
        self.assertIn('[WARN] The CA bundle [] is not a file', out)
        self.assertEqual([], self.read_calls())

    def test_a_bundle_without_certificates_adds_nothing(self):
        out = self.run_script(self.bundle('not a certificate\n'))
        self.assertIn('has no certificates', out)
        self.assertFalse(os.path.exists(self.anchors))
        self.assertEqual([], self.read_calls())

    def test_a_failed_update_is_logged_and_does_not_fail(self):
        self.update_ca_trust(1)
        out = self.run_script(self.bundle(CERTIFICATE % 'first'))
        self.assertIn('[ERROR] Unable to update the trust store with the CA bundle', out)
        self.assertIn('stub output', out)

    def test_an_anchors_dir_that_cannot_be_written_is_logged_and_does_not_fail(self):
        # A file where the anchors directory should be
        with open(self.anchors, 'w') as blocker:
            blocker.write('')
        out = self.run_script(self.bundle(CERTIFICATE % 'first'))
        self.assertIn('[ERROR] Unable to copy the CA bundle', out)
        self.assertEqual([], self.read_calls())


REAL_TOOLS = all(shutil.which(tool) for tool in ('unshare', 'mount', 'update-ca-trust', 'openssl', 'keytool'))
SYSTEM_ANCHORS = '/etc/pki/ca-trust/source/anchors'


@unittest.skipUnless(REAL_TOOLS and hasattr(os, 'geteuid') and os.geteuid() == 0
                     and os.path.isdir(SYSTEM_ANCHORS),
                     'needs root, unshare, mount, update-ca-trust, openssl and keytool, and ' + SYSTEM_ANCHORS)
class TestTrustCaBundleWithUpdateCaTrust(unittest.TestCase):
    """Runs the real update-ca-trust of the host (Rocky Linux, as the image). The script runs in a mount namespace of
    its own, with an empty directory mounted over the system anchors, and update-ca-trust writes into a directory of
    the test (-o): the trust store of the host does not change."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix='cp-search-trust-real-')
        self.anchors = os.path.join(self.tmp, 'anchors')
        self.output = os.path.join(self.tmp, 'extracted')
        os.makedirs(self.anchors)
        self.bundle = os.path.join(self.tmp, 'bundle.pem')
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '2',
                        '-subj', '/CN=cp-search-test-ca', '-keyout', os.path.join(self.tmp, 'key.pem'),
                        '-out', self.bundle], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                       timeout=TIMEOUT)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def run_isolated(self, bundle):
        # The trust store of the container before the script: the CAs of the system, extracted once
        command = ('mount --bind "%s" "%s" && { [ -d "%s" ] || update-ca-trust extract -o "%s"; } && "%s" "%s" "%s"'
                   % (self.anchors, SYSTEM_ANCHORS, self.output, self.output, BASH, TRUST_CA_BUNDLE, bundle))
        env = dict(os.environ, CP_SEARCH_CA_TRUST_OUTPUT_DIR=self.output)
        result = subprocess.run(['unshare', '--mount', '--propagation', 'private', BASH, '-c', command], env=env,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True,
                                timeout=TIMEOUT)
        self.assertEqual(0, result.returncode, result.stdout)
        return result.stdout

    def java_trusts_the_test_ca(self):
        result = subprocess.run(['keytool', '-list', '-v', '-storepass', 'changeit', '-keystore',
                                 os.path.join(self.output, 'java', 'cacerts')], stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, universal_newlines=True, timeout=TIMEOUT)
        self.assertEqual(0, result.returncode, result.stdout)
        return 'CN=cp-search-test-ca' in result.stdout

    def test_java_trusts_the_bundle(self):
        out = self.run_isolated(self.bundle)
        self.assertIn('(1 certificates) to the trust store', out)
        self.assertTrue(self.java_trusts_the_test_ca(), out)

    def test_a_bundle_that_is_gone_is_no_longer_trusted(self):
        self.run_isolated(self.bundle)
        self.assertTrue(self.java_trusts_the_test_ca())
        out = self.run_isolated(os.path.join(self.tmp, 'gone.pem'))
        self.assertIn('Removed the CA certificates of a previous start', out)
        self.assertFalse(self.java_trusts_the_test_ca(), out)


class TestInit(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix='cp-search-init-')
        self.home = os.path.join(self.tmp, 'search')
        self.bin = os.path.join(self.tmp, 'bin')
        os.makedirs(self.home)
        os.makedirs(self.bin)
        self.events = os.path.join(self.tmp, 'events')
        # The stubs append to one file, so that the order of the calls shows
        _script(self.bin, 'trust-ca-bundle', 'echo "trust-ca-bundle $*" >> "%s"\n' % self.events)
        _script(self.bin, 'java', 'echo "java $*" >> "%s"\nexec sleep 60\n' % self.events)
        self.init = None

    def tearDown(self):
        if self.init is not None and self.init.poll() is None:
            try:
                os.killpg(self.init.pid, signal.SIGKILL)
            except OSError:
                pass
            self.init.wait()
        shutil.rmtree(self.tmp, ignore_errors=True)

    def start_init(self, env):
        environment = {'PATH': self.bin + os.pathsep + '/usr/bin' + os.pathsep + '/bin',
                       'CP_SEARCH_HOME': self.home}
        environment.update(env)
        self.init = subprocess.Popen([BASH, INIT_SCRIPT], env=environment, stdout=subprocess.DEVNULL,
                                     stderr=subprocess.DEVNULL, start_new_session=True)

    def wait_for_java(self):
        deadline = time.time() + TIMEOUT
        while time.time() < deadline:
            if os.path.exists(self.events):
                with open(self.events) as events:
                    lines = events.read().splitlines()
                if any(line.startswith('java ') for line in lines):
                    return lines
            time.sleep(0.1)
        self.fail('init did not start java')

    def test_the_ca_bundle_is_trusted_before_the_agent_starts(self):
        self.start_init({'CP_SEARCH_CA_BUNDLE': '/opt/common/pki/all-trusted-root-certs.pem',
                         'CP_SEARCH_JAVA_OPTS': '-Xmx1g'})
        lines = self.wait_for_java()
        self.assertEqual(['trust-ca-bundle /opt/common/pki/all-trusted-root-certs.pem',
                          'java -Xmx1g -jar elasticsearch-agent.jar'], lines)

    def test_no_ca_bundle_is_trusted_without_the_setting(self):
        self.start_init({'CP_SEARCH_JAVA_OPTS': '-Xmx1g'})
        lines = self.wait_for_java()
        self.assertEqual(['java -Xmx1g -jar elasticsearch-agent.jar'], lines)


if __name__ == '__main__':
    unittest.main()
