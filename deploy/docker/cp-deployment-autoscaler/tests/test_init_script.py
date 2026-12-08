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


PLATFORM_INIT_SCRIPT = os.path.join(os.path.dirname(__file__), '..', '..', '..', '..',
                                    'scripts', 'autoscaling', 'init_multicloud_v1.15.4.ext.sh')


def _system_images_of_init_script():
    script = open(INIT_SCRIPT).read()
    loop = script[script.index('for _DOCKER_SYS_IMG in calico-node'):]
    loop = loop[:loop.index('; do')]
    return sorted(name for name in loop.replace('\\', ' ').split()[3:])


def _system_images_of_platform_init_script():
    import re
    return sorted(set(re.findall(r'_DOCKER_SYS_IMGS/([A-Za-z0-9._-]+)\.tar', open(PLATFORM_INIT_SCRIPT).read())))


def test_system_images_are_the_platform_node_init_script_ones():
    assert _system_images_of_init_script() == _system_images_of_platform_init_script()


def test_flannel_is_the_platform_one_not_v0_11_0():
    images = _system_images_of_init_script()
    assert 'ghcr.io-flannel-io-flannel-v0.26.4' in images
    assert 'quay.io-coreos-flannel-v0.11.0' not in images


SYS_IMGS_BEGIN = "# The system pods' images, as the platform's node init script loads them"
SYS_IMGS_END = 'rm -rf "${_SYS_IMGS_DOWNLOADED:?}"\n'


def _system_images_block():
    script = open(INIT_SCRIPT).read()
    start = script.index(SYS_IMGS_BEGIN)
    return script[start:script.index(SYS_IMGS_END, start) + len(SYS_IMGS_END)]


def _run_system_images_block(tmp_path, failing_image=None, node_image_has_images=True):
    """
    Runs the init script's system images step with stubs of kubelet, wget and docker in a temporary directory.
    Returns the image files docker loaded, in order.
    """
    bin_dir = tmp_path / 'bin'
    bin_dir.mkdir()
    (bin_dir / 'kubelet').write_text('#!/bin/bash\necho "Kubernetes v1.15.4"\n')
    (bin_dir / 'wget').write_text('''#!/bin/bash
while [ $# -gt 0 ]; do [ "$1" == "-O" ] && out="$2"; url="$1"; shift; done
[ "$FAILING_IMAGE" ] && [[ "$out" == *"/$FAILING_IMAGE.tar" ]] && exit 4
echo "downloaded" > "$out"
''')
    (bin_dir / 'docker').write_text('#!/bin/bash\n[ "$1" == "load" ] && echo "$3" >> "$DOCKER_LOG"\n')
    for stub in bin_dir.iterdir():
        stub.chmod(0o755)
    node_image_dir = tmp_path / 'opt-docker-system-images'
    if node_image_has_images:
        node_image_dir.mkdir()
        (node_image_dir / 'quay.io-coreos-flannel-v0.11.0.tar').write_text('flannel 0.11.0')
    log = tmp_path / 'docker.log'
    env = dict(os.environ, PATH=f'{bin_dir}:{os.environ["PATH"]}', DOCKER_LOG=str(log),
               FAILING_IMAGE=failing_image or '', GLOBAL_DISTRIBUTION_URL='https://distr.example.com/',
               _SYS_IMGS_DOWNLOADED=str(tmp_path / 'downloaded'), _SYS_IMGS_OF_IMAGE=str(node_image_dir))
    subprocess.run(['bash', '-c', _system_images_block()], env=env, check=True, capture_output=True)
    assert not (tmp_path / 'downloaded').exists()
    return [os.path.basename(line) for line in log.read_text().split()] if log.exists() else []


def test_downloaded_system_images_are_loaded_without_the_node_image_ones(tmp_path):
    loaded = _run_system_images_block(tmp_path)
    assert sorted(loaded) == sorted(f'{name}.tar' for name in _system_images_of_platform_init_script())
    assert 'quay.io-coreos-flannel-v0.11.0.tar' not in loaded


def test_node_image_system_images_are_loaded_if_a_download_fails(tmp_path):
    loaded = _run_system_images_block(tmp_path, failing_image='calico-cni-v3.14.1')
    assert loaded == ['quay.io-coreos-flannel-v0.11.0.tar']


def test_nothing_is_loaded_if_a_download_fails_and_the_node_image_has_none(tmp_path):
    assert _run_system_images_block(tmp_path, failing_image='calico-cni-v3.14.1', node_image_has_images=False) == []
