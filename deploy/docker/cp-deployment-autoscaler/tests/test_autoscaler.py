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

import json
import os
import re
import sys
import types

import pykube
import pytest

COMPONENT_DIR = os.path.join(os.path.dirname(__file__), os.pardir)
sys.path.insert(0, COMPONENT_DIR)

import autoscale_deploy  # noqa: E402
from autoscaler.cluster.kube import KubeProvider  # noqa: E402
from autoscaler.instance import aws  # noqa: E402
from autoscaler.model import Deployment  # noqa: E402

KUBECONFIG = """
apiVersion: v1
kind: Config
current-context: admin
clusters:
- name: kubernetes
  cluster:
    server: https://10.0.0.1:6443
    certificate-authority-data: bm90IGEgY2VydGlmaWNhdGU=
contexts:
- name: admin
  context:
    cluster: kubernetes
    user: admin
users:
- name: admin
  user:
    token: token
"""


class FakeResponse:

    def __init__(self, body):
        self._body = body
        self.status_code = 200
        self.ok = True

    def json(self):
        return self._body

    def raise_for_status(self):
        pass


def _fake_kube(monkeypatch, bodies):
    client = pykube.HTTPClient(pykube.KubeConfig.from_url('https://10.0.0.1:6443'))
    requests = []

    def request(method, url, **kwargs):
        requests.append((method, url, kwargs.get('data')))
        path = url.split('6443', 1)[1].split('?', 1)[0]
        return FakeResponse(bodies.get((method, path), {}))

    monkeypatch.setattr(client.session, 'request', request)
    return client, requests


def _deployment(replicas=2):
    return {'kind': 'Deployment', 'apiVersion': 'apps/v1',
            'metadata': {'name': 'cp-api-srv', 'namespace': 'default', 'labels': {'app': 'api'}},
            'spec': {'replicas': replicas}}


def test_kube_client_skips_the_certificate_check(tmp_path, monkeypatch):
    (tmp_path / '.kube').mkdir()
    (tmp_path / '.kube' / 'config').write_text(KUBECONFIG)
    monkeypatch.setenv('HOME', str(tmp_path))
    monkeypatch.delenv('PYKUBE_SSL_CERTIFICATE_AUTHORITY', raising=False)

    def no_service_account():
        raise FileNotFoundError('not in a pod')

    monkeypatch.setattr(pykube.KubeConfig, 'from_service_account', no_service_account)

    client = autoscale_deploy.create_kube_client()
    request_kwargs = {}
    # the adapter decides `verify` for every request, whatever the session says
    client.session.get_adapter(client.url)._setup_request_certificates(client.config, None, request_kwargs)

    assert request_kwargs['verify'] is False


def test_deployments_are_read_and_scaled_through_apps_v1(monkeypatch):
    path = '/apis/apps/v1/namespaces/default/deployments/cp-api-srv'
    kube, requests = _fake_kube(monkeypatch, {('GET', path): _deployment(), ('PATCH', path): _deployment(3)})
    provider = KubeProvider(kube=kube, configuration=types.SimpleNamespace())

    deployments = list(provider.get_deployments(['cp-api-srv']))
    provider.scale_deployment(deployments[0], 3)

    assert deployments == [Deployment(name='cp-api-srv', replicas=2, labels={'app': 'api'})]
    assert [(method, url.split('6443', 1)[1]) for method, url, _ in requests] == [('GET', path), ('GET', path),
                                                                                  ('PATCH', path)]
    assert json.loads(requests[2][2])['spec']['replicas'] == 3


def test_pods_are_found_through_the_apps_v1_replica_sets(monkeypatch):
    owned_by = (lambda kind, name: {'ownerReferences': [{'kind': kind, 'name': name}]})
    kube, requests = _fake_kube(monkeypatch, {
        ('GET', '/apis/apps/v1/namespaces/default/replicasets'): {'items': [
            {'metadata': dict(name='cp-api-srv-1', namespace='default', **owned_by('Deployment', 'cp-api-srv'))},
            {'metadata': dict(name='other-1', namespace='default', **owned_by('Deployment', 'other'))}]},
        ('GET', '/api/v1/namespaces/default/pods'): {'items': [
            {'metadata': dict(name='cp-api-srv-1-a', namespace='default', **owned_by('ReplicaSet', 'cp-api-srv-1')),
             'spec': {'nodeName': 'node-1'}},
            {'metadata': dict(name='other-1-a', namespace='default', **owned_by('ReplicaSet', 'other-1')),
             'spec': {'nodeName': 'node-2'}}]}})
    configuration = types.SimpleNamespace(target=types.SimpleNamespace(reserved_labels=[]))
    provider = KubeProvider(kube=kube, configuration=configuration)

    pods = list(provider.get_pods_by_deployments([Deployment(name='cp-api-srv', replicas=1, labels={})]))

    assert [(pod.name, pod.node_name) for pod in pods] == [('cp-api-srv-1-a', 'node-1')]


class FakeEc2:

    def __init__(self, images):
        self._images = images
        self.run_instances_kwargs = None

    def describe_images(self, ImageIds):
        if isinstance(self._images, Exception):
            raise self._images
        return {'Images': self._images}

    def run_instances(self, **kwargs):
        self.run_instances_kwargs = kwargs
        return {'Instances': [{'InstanceId': 'i-1', 'PrivateIpAddress': '10.0.0.2'}]}

    def describe_instance_status(self, InstanceIds):
        return {'InstanceStatuses': [{'InstanceState': {'Code': 16}}]}


def _launch(monkeypatch, init_script, images, distribution_url=''):
    ec2 = FakeEc2(images)
    monkeypatch.setattr(aws.boto3, 'client', lambda *args, **kwargs: ec2)
    monkeypatch.setattr(aws, 'pack_script_contents', lambda script: script)
    monkeypatch.setattr(aws.time, 'sleep', lambda seconds: None)
    configuration = types.SimpleNamespace(
        instance=types.SimpleNamespace(region='us-east-1', image='ami-1', sshkey='key', type='m5.xlarge', disk=500,
                                       name='cp-deployment-autoscaler-instance', role='arn:role', subnet='subnet-1',
                                       security_groups=['sg-1'], init_script=os.path.join(COMPONENT_DIR, init_script)),
        target=types.SimpleNamespace(labels={'cloud-pipeline/cp-api-srv': 'true'},
                                     transient_labels={'cloud-pipeline/persistence': 'transient'},
                                     tags={}, transient_tags={}),
        node=types.SimpleNamespace(kube_ip='10.0.0.1', kube_port='6443', kube_token='token', kube_dns_ip='10.96.0.10',
                                   aws_fs_url='fs-1@tcp:/fsx', http_proxy='', https_proxy='', no_proxy='',
                                   distribution_url=distribution_url),
        timeout=types.SimpleNamespace(scale_up_instance_timeout=60, scale_up_instance_delay=10),
        misc=types.SimpleNamespace(boto3_retry_count=1))
    aws.AwsProvider(configuration).launch_instance()
    return ec2.run_instances_kwargs


@pytest.mark.parametrize('init_script', ['init_multicloud.sh', 'init_multicloud_v1.37.4.sh'])
def test_every_template_placeholder_is_substituted(monkeypatch, init_script):
    user_data = _launch(monkeypatch, init_script, [{'RootDeviceName': '/dev/xvda'}],
                        distribution_url='https://dist.example.com/')['UserData']

    # "@"*"@" in the templates is the check for an unsubstituted value, not a placeholder
    assert re.findall(r'@[A-Z_]+@', user_data) == []
    assert 'KUBE_LABELS="cloud-pipeline/cp-api-srv=true,cloud-pipeline/persistence=transient"' in user_data


def test_the_1_37_template_joins_through_cri_dockerd_with_the_configured_distribution(monkeypatch):
    user_data = _launch(monkeypatch, 'init_multicloud_v1.37.4.sh', [{'RootDeviceName': '/dev/xvda'}],
                        distribution_url='https://dist.example.com/')['UserData']

    joins = [line for line in user_data.splitlines() if line.startswith('kubeadm join')]
    assert len(joins) == 1
    assert '--cri-socket unix:///var/run/cri-dockerd.sock' in joins[0]
    assert 'GLOBAL_DISTRIBUTION_URL="https://dist.example.com/"' in user_data
    assert 'export CP_KUBE_VERSION="1.37.4"' in user_data
    # docker stays outside /opt, which the shared file system is mounted over
    assert 'export CP_DOCKER_HOME="/usr/local/docker"' in user_data


@pytest.mark.parametrize('images, device', [([{'RootDeviceName': '/dev/xvda'}], '/dev/xvda'),
                                            ([], '/dev/sda1'),
                                            (RuntimeError('AccessDenied'), '/dev/sda1')])
def test_the_disk_size_goes_to_the_root_device_of_the_image(monkeypatch, images, device):
    block_devices = _launch(monkeypatch, 'init_multicloud.sh', images)['BlockDeviceMappings']

    assert block_devices == [{'DeviceName': device, 'Ebs': {'VolumeSize': 500}}]
