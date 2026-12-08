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
from urllib.parse import urlparse

import pykube
import pytest

from autoscaler.cluster.kube import KubeProvider
from autoscaler.exception import NodeEvictionTimeoutError
from autoscaler.model import Deployment, Node, Persistence


class FakeResponse:

    def __init__(self, status_code, body):
        self.status_code = status_code
        self.ok = status_code < 400
        self._body = body
        self.content = json.dumps(body).encode()
        self.text = self.content.decode()

    def json(self):
        return self._body

    def raise_for_status(self):
        if not self.ok:
            raise RuntimeError(self.status_code)


class FakeSession:
    """
    Kubernetes API of a few objects. Records the requests' methods and paths.
    """

    def __init__(self, routes):
        self.routes = routes
        self.requests = []

    def _handle(self, method, url, **kwargs):
        path = urlparse(url).path
        self.requests.append((method, path))
        handler = self.routes.get((method, path))
        if handler is None:
            return FakeResponse(404, {'kind': 'Status', 'code': 404})
        body = handler(kwargs) if callable(handler) else handler
        return FakeResponse(200, body)

    def get(self, url=None, **kwargs):
        return self._handle('GET', url, **kwargs)

    def patch(self, url=None, **kwargs):
        return self._handle('PATCH', url, **kwargs)

    def delete(self, url=None, **kwargs):
        return self._handle('DELETE', url, **kwargs)

    def request(self, method, url=None, **kwargs):
        return self._handle(method.upper(), url, **kwargs)


def _client(routes):
    config = pykube.KubeConfig({
        'clusters': [{'name': 'c', 'cluster': {'server': 'https://kube:6443'}}],
        'users': [{'name': 'u', 'user': {'token': 't'}}],
        'contexts': [{'name': 'x', 'context': {'cluster': 'c', 'user': 'u', 'namespace': 'default'}}],
        'current-context': 'x'
    })
    client = pykube.HTTPClient(config)
    client.session = FakeSession(routes)
    return client


def _list(kind, items):
    return {'kind': kind + 'List', 'apiVersion': 'v1', 'metadata': {}, 'items': items}


def _pod(name, namespace, node_name, owner_kind=None, owner_name=None, grace_period=None):
    pod = {'kind': 'Pod', 'apiVersion': 'v1',
           'metadata': {'name': name, 'namespace': namespace,
                        'ownerReferences': [{'kind': owner_kind, 'name': owner_name}] if owner_kind else []},
           'spec': {'nodeName': node_name}}
    if grace_period is not None:
        pod['spec']['terminationGracePeriodSeconds'] = grace_period
    return pod


def _node(name, labels):
    return {'kind': 'Node', 'apiVersion': 'v1', 'metadata': {'name': name, 'labels': labels}, 'spec': {}}


DEPLOYMENT = {'kind': 'Deployment', 'apiVersion': 'apps/v1',
              'metadata': {'name': 'my-app', 'namespace': 'my-app', 'labels': {'app': 'my-app'}},
              'spec': {'replicas': 2}}
REPLICA_SET = {'kind': 'ReplicaSet', 'apiVersion': 'apps/v1',
               'metadata': {'name': 'my-app-1', 'namespace': 'my-app',
                            'ownerReferences': [{'kind': 'Deployment', 'name': 'my-app'}]}}
TARGET_POD = _pod('my-app-1-a', 'my-app', 'i-1', 'ReplicaSet', 'my-app-1')
NODES = [_node('ip-10-0-0-1', {'my-app/app': 'true'}),
         _node('i-1', {'my-app/app': 'true', 'cloud-pipeline/persistence': 'transient'}),
         _node('i-2', {'my-app/app': 'true', 'cloud-pipeline/persistence': 'transient'}),
         _node('i-3', {'my-app/app': 'true', 'cloud-pipeline/persistence': 'transient'}),
         _node('other', {})]


def test_deployment_is_read_from_target_namespace_with_apps_v1(configuration):
    client = _client({('GET', '/apis/apps/v1/namespaces/my-app/deployments/my-app'): DEPLOYMENT})
    deployments = list(KubeProvider(client, configuration).get_deployments(['my-app']))
    assert deployments == [Deployment(name='my-app', replicas=2, labels={'app': 'my-app'})]


def test_deployment_is_scaled_in_target_namespace_with_apps_v1(configuration):
    patches = []
    client = _client({
        ('GET', '/apis/apps/v1/namespaces/my-app/deployments/my-app'): DEPLOYMENT,
        ('PATCH', '/apis/apps/v1/namespaces/my-app/deployments/my-app'):
            lambda kwargs: patches.append(json.loads(kwargs['data'])) or DEPLOYMENT})
    KubeProvider(client, configuration).scale_deployment(
        Deployment(name='my-app', replicas=2, labels={}), replicas=3)
    assert patches[0]['spec']['replicas'] == 3


def test_target_pods_are_found_by_replica_sets_of_target_namespace(configuration):
    client = _client({
        ('GET', '/apis/apps/v1/namespaces/my-app/replicasets'): _list('ReplicaSet', [REPLICA_SET]),
        ('GET', '/api/v1/namespaces/my-app/pods'): _list('Pod', [
            TARGET_POD, _pod('db-0', 'my-app', 'ip-10-0-0-1', 'ReplicaSet', 'db-1')])})
    deployments = [Deployment(name='my-app', replicas=1, labels={})]
    pods = list(KubeProvider(client, configuration).get_pods_by_deployments(deployments))
    assert [(pod.name, pod.namespace, pod.node_name) for pod in pods] == [('my-app-1-a', 'my-app', 'i-1')]


def test_node_is_reserved_by_a_running_pod_of_any_namespace_but_not_by_daemon_set_pods(configuration):
    client = _client({
        ('GET', '/api/v1/nodes'): _list('Node', NODES),
        ('GET', '/api/v1/pods'): _list('Pod', [
            TARGET_POD,
            _pod('db-0', 'my-app', 'ip-10-0-0-1', 'ReplicaSet', 'db-1'),
            _pod('stray', 'other-namespace', 'i-2', 'ReplicaSet', 'stray-1'),
            _pod('flannel-x', 'kube-system', 'i-3', 'DaemonSet', 'flannel'),
            dict(_pod('cleanup-1', 'my-app', 'i-3', 'Job', 'cleanup'), status={'phase': 'Succeeded'}),
            dict(_pod('crashed-1', 'my-app', 'i-3', 'Job', 'crashed'), status={'phase': 'Failed'}),
            # The same name as the target pod, in another namespace
            _pod('my-app-1-a', 'other-namespace', 'i-1', 'ReplicaSet', 'my-app-1')])})
    provider = KubeProvider(client, configuration)
    target_pods = [provider._get_pod(pykube.Pod(client, TARGET_POD))]
    nodes = {node.name: node for node in provider.get_nodes_by_pods(target_pods)}
    assert set(nodes) == {'ip-10-0-0-1', 'i-1', 'i-2', 'i-3'}
    assert nodes['ip-10-0-0-1'] == Node('ip-10-0-0-1', Persistence.PERSISTENT, reserved=True, used=False)
    assert nodes['i-1'] == Node('i-1', Persistence.TRANSIENT, reserved=True, used=True)
    assert nodes['i-2'] == Node('i-2', Persistence.TRANSIENT, reserved=True, used=False)
    assert nodes['i-3'] == Node('i-3', Persistence.TRANSIENT, reserved=False, used=False)


def test_node_with_target_pods_only_is_not_reserved(configuration):
    client = _client({
        ('GET', '/api/v1/nodes'): _list('Node', NODES),
        ('GET', '/api/v1/pods'): _list('Pod', [TARGET_POD])})
    provider = KubeProvider(client, configuration)
    nodes = {node.name: node for node in provider.get_nodes_by_pods([provider._get_pod(pykube.Pod(client, TARGET_POD))])}
    assert nodes['i-1'] == Node('i-1', Persistence.TRANSIENT, reserved=False, used=True)


def test_eviction_deletes_pods_of_all_namespaces_except_daemon_sets(configuration, monkeypatch):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    deleted = set()
    cordons = []
    routes = {
        ('GET', '/api/v1/nodes/i-1'): _node('i-1', {}),
        ('PATCH', '/api/v1/nodes/i-1'):
            lambda kwargs: cordons.append(json.loads(kwargs['data'])['spec'].get('unschedulable')) or _node('i-1', {}),
        ('GET', '/api/v1/pods'): _list('Pod', [
            TARGET_POD,
            _pod('stray', 'other-namespace', 'i-1', 'ReplicaSet', 'stray-1'),
            _pod('flannel-x', 'kube-system', 'i-1', 'DaemonSet', 'flannel'),
            _pod('elsewhere', 'my-app', 'i-2', 'ReplicaSet', 'my-app-1')])}
    for namespace, name in [('my-app', 'my-app-1-a'), ('other-namespace', 'stray')]:
        path = f'/api/v1/namespaces/{namespace}/pods/{name}'
        routes[('DELETE', path)] = lambda kwargs, name=name: deleted.add(name) or {}
    client = _client(routes)
    KubeProvider(client, configuration).drain_node(Node('i-1', Persistence.TRANSIENT, False, True))
    assert deleted == {'my-app-1-a', 'stray'}
    assert ('PATCH', '/api/v1/nodes/i-1') in client.session.requests
    assert cordons == [True]


@pytest.mark.parametrize('grace_periods, expected_timeout', [
    ([], 120),
    ([None], 120),
    ([30, 60], 120),
    ([1800], 1810),
])
def test_eviction_timeout_covers_the_longest_grace_period(configuration, grace_periods, expected_timeout):
    pods = [pykube.Pod(None, _pod(f'p{i}', 'my-app', 'i-1', grace_period=grace_period))
            for i, grace_period in enumerate(grace_periods)]
    assert KubeProvider(None, configuration)._get_eviction_timeout(pods) == expected_timeout


def test_eviction_waits_for_a_pod_beyond_the_configured_timeout(configuration, monkeypatch):
    slept = []
    monkeypatch.setattr('time.sleep', lambda seconds: slept.append(seconds))
    exists_checks = []

    def pod_status(kwargs):
        exists_checks.append(1)
        # The pod finishes its graceful termination after 30 polls (300 s > 120 s configured)
        return TARGET_POD if len(exists_checks) < 30 else None
    long_pod = dict(TARGET_POD, spec=dict(TARGET_POD['spec'], terminationGracePeriodSeconds=1800))
    client = _client({
        ('GET', '/api/v1/nodes/i-1'): _node('i-1', {}),
        ('PATCH', '/api/v1/nodes/i-1'): _node('i-1', {}),
        ('GET', '/api/v1/pods'): _list('Pod', [long_pod]),
        ('DELETE', '/api/v1/namespaces/my-app/pods/my-app-1-a'): {}})
    original_handle = client.session._handle

    def handle(method, url, **kwargs):
        if method == 'GET' and urlparse(url).path == '/api/v1/namespaces/my-app/pods/my-app-1-a':
            client.session.requests.append((method, urlparse(url).path))
            return FakeResponse(200, TARGET_POD) if pod_status(kwargs) else FakeResponse(404, {})
        return original_handle(method, url, **kwargs)
    client.session._handle = handle
    KubeProvider(client, configuration).drain_node(Node('i-1', Persistence.TRANSIENT, False, True))
    assert sum(slept) == 300


def test_eviction_raises_after_the_timeout(configuration, monkeypatch):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    client = _client({
        ('GET', '/api/v1/nodes/i-1'): _node('i-1', {}),
        ('PATCH', '/api/v1/nodes/i-1'): _node('i-1', {}),
        ('GET', '/api/v1/pods'): _list('Pod', [TARGET_POD]),
        ('DELETE', '/api/v1/namespaces/my-app/pods/my-app-1-a'): {},
        ('GET', '/api/v1/namespaces/my-app/pods/my-app-1-a'): TARGET_POD})
    with pytest.raises(NodeEvictionTimeoutError):
        KubeProvider(client, configuration).drain_node(Node('i-1', Persistence.TRANSIENT, False, True))


def _mirror_pod(name, node_name):
    pod = _pod(name, 'kube-system', node_name, 'Node', node_name)
    pod['metadata']['annotations'] = {'kubernetes.io/config.mirror': 'abc'}
    return pod


def test_mirror_pod_does_not_reserve_a_node(configuration):
    client = _client({
        ('GET', '/api/v1/nodes'): _list('Node', NODES),
        ('GET', '/api/v1/pods'): _list('Pod', [TARGET_POD, _mirror_pod('etcd-i-2', 'i-2')])})
    provider = KubeProvider(client, configuration)
    nodes = {node.name: node for node in provider.get_nodes_by_pods([provider._get_pod(pykube.Pod(client, TARGET_POD))])}
    assert nodes['i-2'] == Node('i-2', Persistence.TRANSIENT, reserved=False, used=False)


def test_eviction_skips_mirror_pods(configuration, monkeypatch):
    monkeypatch.setattr('time.sleep', lambda seconds: None)
    client = _client({
        ('GET', '/api/v1/nodes/i-1'): _node('i-1', {}),
        ('PATCH', '/api/v1/nodes/i-1'): _node('i-1', {}),
        ('GET', '/api/v1/pods'): _list('Pod', [_mirror_pod('etcd-i-1', 'i-1')])})
    KubeProvider(client, configuration).drain_node(Node('i-1', Persistence.TRANSIENT, False, False))
    assert not [request for request in client.session.requests if request[0] == 'DELETE']


def test_all_nodes_are_counted(configuration):
    client = _client({('GET', '/api/v1/nodes'): _list('Node', NODES)})
    assert KubeProvider(client, configuration).get_all_nodes_count() == len(NODES)


def test_missing_node_is_none(configuration):
    client = _client({('GET', '/api/v1/nodes/i-1'): _node('i-1', {})})
    provider = KubeProvider(client, configuration)
    assert provider.get_node('i-1').name == 'i-1'
    assert provider.get_node('i-404') is None
