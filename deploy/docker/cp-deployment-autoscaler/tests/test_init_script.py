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

import os
import subprocess

import pytest

INIT_SCRIPT = os.path.join(os.path.dirname(__file__), '..', 'init_multicloud.sh')
BLOCK_BEGIN = '# The hosts which shall resolve to cluster addresses'
BLOCK_END = 'cat <<EOT > /etc/docker/daemon.json'


def _hosts_and_certs_block():
    script = open(INIT_SCRIPT).read()
    return script[script.index(BLOCK_BEGIN):script.index(BLOCK_END)]


def _can_unshare():
    if os.geteuid() != 0:
        return False
    try:
        return subprocess.run(['unshare', '-m', 'true'], capture_output=True).returncode == 0
    except FileNotFoundError:
        return False


@pytest.mark.skipif(not _can_unshare(), reason='needs root and unshare for a private /etc')
def test_hosts_are_appended_and_certs_are_copied(tmp_path):
    init_dir = tmp_path / 'init'
    (init_dir / 'docker-certs' / 'registry.example.com:443').mkdir(parents=True)
    (init_dir / 'docker-certs' / 'registry.example.com:443' / 'ca.crt').write_text('CERT\n')
    (init_dir / 'well_known_hosts').write_text('10.0.0.5 registry.example.com\n')
    result = tmp_path / 'result'
    result.mkdir()
    # /etc is a tmpfs in a private mount namespace: the host's files are not touched
    command = f'''
set -e
mount -t tmpfs none /etc
echo "127.0.0.1 localhost" > /etc/hosts
_INIT_DIR="{init_dir}"
{_hosts_and_certs_block()}
cp /etc/hosts "{result}/hosts"
cp -r /etc/docker "{result}/docker"
'''
    subprocess.run(['unshare', '-m', 'bash', '-c', command], check=True)
    assert (result / 'hosts').read_text() == '127.0.0.1 localhost\n10.0.0.5 registry.example.com\n'
    assert (result / 'docker' / 'certs.d' / 'registry.example.com:443' / 'ca.crt').read_text() == 'CERT\n'


@pytest.mark.skipif(not _can_unshare(), reason='needs root and unshare for a private /etc')
def test_nothing_changes_without_hosts_and_certs(tmp_path):
    init_dir = tmp_path / 'init'
    init_dir.mkdir()
    result = tmp_path / 'result'
    result.mkdir()
    command = f'''
set -e
mount -t tmpfs none /etc
echo "127.0.0.1 localhost" > /etc/hosts
_INIT_DIR="{init_dir}"
{_hosts_and_certs_block()}
cp /etc/hosts "{result}/hosts"
ls -A /etc/docker > "{result}/docker"
'''
    subprocess.run(['unshare', '-m', 'bash', '-c', command], check=True)
    assert (result / 'hosts').read_text() == '127.0.0.1 localhost\n'
    assert (result / 'docker').read_text() == ''
