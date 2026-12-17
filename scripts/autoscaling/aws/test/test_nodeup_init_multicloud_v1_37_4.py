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

import json
import os
import subprocess

try:
    from unittest.mock import patch
except ImportError:
    from mock import patch

import aws_nodeup

TEMPLATE_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), os.pardir, os.pardir,
                              'init_multicloud_v1.37.4.sh')
KUBE_CERT_HASH = 'test1234hash5678'


def _render(kube_cert_hash=KUBE_CERT_HASH):
    launch_configuration = {'init_script': TEMPLATE_PATH, 'embedded_scripts': None}
    with patch.object(aws_nodeup, 'get_certs_string', return_value=('', '')), \
            patch.object(aws_nodeup, 'get_well_known_hosts_string', return_value=''), \
            patch.object(aws_nodeup, 'replace_proxies', side_effect=lambda region, script: script), \
            patch.object(aws_nodeup, 'replace_swap', side_effect=lambda swap_size, script: script), \
            patch.object(aws_nodeup, 'replace_docker_images', side_effect=lambda images, script: script), \
            patch.object(aws_nodeup, 'pack_script_contents', side_effect=lambda script, embedded: script):
        return aws_nodeup.get_user_data_script(
            'api-url', 'api-token', 'api-user', 'region', 'm5.large', launch_configuration, 'linux',
            'kube-ip', 'kube-token', kube_cert_hash, 'kube-node-token', 'kube-cluster',
            'dist-url', '0', [], '22', 'run-id', '/data', 'overlay', 'false', None)


def test_every_join_uses_the_cri_dockerd_socket():
    script = _render()
    join_lines = [line for line in script.splitlines() if 'kubeadm join' in line]
    assert join_lines
    for line in join_lines:
        assert '--cri-socket unix:///var/run/cri-dockerd.sock' in line


def _discovery_args(kube_cert_hash):
    lines = _render(kube_cert_hash).splitlines()
    start = next(i for i, line in enumerate(lines) if line.startswith('_KUBE_CERT_HASH='))
    end = lines.index('fi', start)
    snippet = '\n'.join(lines[start:end + 1]) + '\necho "$_KUBE_DISCOVERY_ARGS"'
    return subprocess.check_output(['bash', '-c', snippet]).decode().strip()


def test_every_join_uses_the_discovery_args():
    joins = [line for line in _render().splitlines() if 'kubeadm join' in line]
    assert joins
    for line in joins:
        assert '$_KUBE_DISCOVERY_ARGS' in line


def test_a_cert_hash_verifies_the_cluster_ca():
    assert _discovery_args(KUBE_CERT_HASH) == '--discovery-token-ca-cert-hash sha256:' + KUBE_CERT_HASH


def test_no_cert_hash_skips_the_ca_verification():
    for kube_cert_hash in ('', 'empty'):
        assert _discovery_args(kube_cert_hash) == '--discovery-token-unsafe-skip-ca-verification'


def _daemon_json(fs_type, gpu, tmp_path):
    lines = _render().splitlines()
    start = lines.index('if [[ $FS_TYPE == "ext4" ]]; then')
    heredocs = [i for i, line in enumerate(lines) if line == 'cat <<EOT > /etc/docker/daemon.json']
    end = lines.index('fi', heredocs[-1])
    daemon_json = tmp_path / 'daemon.json'
    snippet = 'FS_TYPE=%s\ncheck_gpu_available() { %s; }\nnvidia-persistenced() { :; }\nnvidia-smi() { :; }\n' \
        % (fs_type, 'true' if gpu else 'false') \
        + '\n'.join(lines[start:end + 1]).replace('/etc/docker/daemon.json', str(daemon_json))
    subprocess.check_call(['bash', '-c', snippet])
    return json.loads(daemon_json.read_text())


def test_docker_gets_a_valid_daemon_json_without_storage_opts(tmp_path):
    for fs_type in ('ext4', 'btrfs'):
        for gpu in (True, False):
            daemon_json = _daemon_json(fs_type, gpu, tmp_path)
            assert 'storage-opts' not in daemon_json
            assert daemon_json['storage-driver'] == ('overlay2' if fs_type == 'ext4' else 'btrfs')


def test_the_dropped_1_15_flags_are_gone():
    script = _render()
    for flag in ('--logtostderr', '--log-dir', '--image-pull-progress-deadline',
                 '--skip-preflight-checks', 'CSIMigration'):
        assert flag not in script


def test_the_rendered_script_is_valid_bash(tmp_path):
    script = _render()
    script_path = tmp_path / 'rendered.sh'
    script_path.write_text(script)
    result = subprocess.run(['bash', '-n', str(script_path)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    assert result.returncode == 0, result.stdout


def _cgroup_v1_args(cgroup_fs_type):
    lines = _render().splitlines()
    start = lines.index('_KUBE_CGROUP_V1_ARGS=""')
    end = lines.index('fi', start)
    snippet = 'stat() { [[ "$*" == "-fc %%T /sys/fs/cgroup" ]] && echo %s; }\n' % cgroup_fs_type + '\n'.join(lines[start:end + 1]) \
        + '\necho "$_KUBE_CGROUP_V1_ARGS"'
    return subprocess.check_output(['bash', '-c', snippet]).decode().strip().splitlines()[-1:]


def test_a_cgroup_v1_host_lets_the_kubelet_start():
    assert _cgroup_v1_args('tmpfs') == ['--fail-cgroupv1=false']


def test_a_cgroup_v2_host_keeps_the_kubelet_default():
    assert _cgroup_v1_args('cgroup2fs') == []


def test_the_kubelet_gets_the_cgroup_v1_args():
    assert any(line.startswith('echo "KUBELET_EXTRA_ARGS=') and '$_KUBE_CGROUP_V1_ARGS' in line
               for line in _render().splitlines())
