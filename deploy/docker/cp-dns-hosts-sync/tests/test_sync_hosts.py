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

import collections
import importlib.util
import os
import queue
import types

import pytest

_spec = importlib.util.spec_from_file_location(
    'sync_hosts', os.path.join(os.path.dirname(__file__), os.pardir, 'sync-hosts.py'))
sync_hosts = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(sync_hosts)


def host(action, name, ip, phase='Running'):
    return sync_hosts.Host(action=action, name=name, ip=ip, phase=phase)


def read(path):
    with open(path) as f:
        return f.read()


def test_write_hosts_file_replaces_the_file_and_leaves_no_temp_file(tmp_path):
    hosts_file = tmp_path / 'hosts'
    hosts_file.write_text('10.0.0.9\tstale\n')

    sync_hosts.write_hosts_file(str(hosts_file), {'pipeline-2': '10.0.0.2', 'pipeline-1': '10.0.0.1'})

    assert read(hosts_file) == '10.0.0.1\tpipeline-1\n10.0.0.2\tpipeline-2\n'
    assert os.listdir(str(tmp_path)) == ['hosts']


def test_memory_manager_flushes_through_the_atomic_write(tmp_path):
    hosts_file = str(tmp_path / 'hosts')
    manager = sync_hosts.MemoryToFileHostsManager(hosts_file)
    manager.add(host('ADDED', 'pipeline-1', '10.0.0.1'))
    manager.add(host('ADDED', 'pipeline-2', '10.0.0.1'))

    manager.flush()

    assert read(hosts_file) == '10.0.0.1\tpipeline-2\n'
    assert os.listdir(str(tmp_path)) == ['hosts']


def test_single_file_manager_merges_into_the_existing_file(tmp_path):
    hosts_file = tmp_path / 'hosts'
    hosts_file.write_text('10.0.0.1\tpipeline-1\n10.0.0.2\tpipeline-2\n')
    manager = sync_hosts.SingleFileHostsManager(str(hosts_file))
    manager.remove(host('DELETED', 'pipeline-1', '10.0.0.1'))
    manager.add(host('ADDED', 'pipeline-3', '10.0.0.3'))

    manager.flush()

    assert read(hosts_file) == '10.0.0.2\tpipeline-2\n10.0.0.3\tpipeline-3\n'
    assert os.listdir(str(tmp_path)) == ['hosts']


@pytest.mark.parametrize('processor_class', [sync_hosts.EventActionHostProcessor,
                                             sync_hosts.PodPhaseHostProcessor])
def test_processors_add_and_remove_hosts(tmp_path, processor_class):
    manager = sync_hosts.MemoryToFileHostsManager(str(tmp_path / 'hosts'))
    processor = processor_class(manager)

    processor.process(host('ADDED', 'pipeline-1', '10.0.0.1'))
    processor.process(host('ADDED', 'pipeline-2', '10.0.0.2'))
    processor.process(host('DELETED', 'pipeline-1', '10.0.0.1'))
    manager.flush()

    assert read(tmp_path / 'hosts') == '10.0.0.2\tpipeline-2\n'


def test_kube_client_skips_the_certificate_check_and_the_read_timeout(tmp_path, monkeypatch):
    for name, content in (('token', 'token'), ('namespace', 'default'), ('ca.crt', 'not a certificate')):
        (tmp_path / name).write_text(content)
    monkeypatch.setenv('KUBERNETES_SERVICE_HOST', '10.96.0.1')
    monkeypatch.setenv('KUBERNETES_SERVICE_PORT', '443')
    monkeypatch.delenv('PYKUBE_SSL_CERTIFICATE_AUTHORITY', raising=False)
    from_service_account = sync_hosts.KubeConfig.from_service_account
    monkeypatch.setattr(sync_hosts.KubeConfig, 'from_service_account',
                        lambda: from_service_account(path=str(tmp_path)))

    client = sync_hosts.kube_client()
    request_kwargs = {}
    # the adapter decides `verify` for every request, whatever the session says
    client.session.get_adapter(client.url)._setup_request_certificates(client.config, None, request_kwargs)

    assert request_kwargs['verify'] is False
    assert client.timeout is None


def test_watcher_queues_the_pods_of_the_watch(monkeypatch):
    pod = types.SimpleNamespace(name='pipeline-1', obj={'status': {'podIP': '10.0.0.1', 'phase': 'Running'}})
    unnamed = types.SimpleNamespace(name=None, obj={'status': {'podIP': '10.0.0.2', 'phase': 'Running'}})
    watch_event = collections.namedtuple('WatchEvent', 'type object')
    client = object()

    class FakeQuery:
        def filter(self, selector):
            assert selector == {'type': 'pipeline'}
            return self

        def watch(self):
            return iter([watch_event('ADDED', pod), watch_event('ADDED', unnamed)])

    def objects(api, namespace):
        assert api is client and namespace == 'default'
        return FakeQuery()

    monkeypatch.setattr(sync_hosts, 'kube_client', lambda: client)
    monkeypatch.setattr(sync_hosts.Pod, 'objects', objects)
    task_queue = queue.Queue()

    sync_hosts.Watcher(task_queue, error_delay=0)._watch()

    assert list(task_queue.queue) == [host('ADDED', 'pipeline-1', '10.0.0.1')]


class Reloaded(Exception):
    pass


def test_synchronizer_reloads_the_dns_server_after_writing_the_hosts(tmp_path):
    hosts_file = str(tmp_path / 'hosts')
    manager = sync_hosts.MemoryToFileHostsManager(hosts_file)
    task_queue = queue.Queue()
    task_queue.put(host('ADDED', 'pipeline-1', '10.0.0.1'))
    seen = []

    def reload_dns():
        seen.append(read(hosts_file))
        raise Reloaded()

    synchronizer = sync_hosts.Synchronizer(queue=task_queue, hosts_manager=manager,
                                           hosts_processor=sync_hosts.PodPhaseHostProcessor(manager),
                                           reload_dns=reload_dns, delay=0, init_delay=0, error_delay=0,
                                           refresh_delay=1)
    with pytest.raises(Reloaded):
        synchronizer._sync()

    assert seen == ['10.0.0.1\tpipeline-1\n']


def test_memory_manager_puts_the_static_hosts_first_on_their_own_line(tmp_path):
    static_file = tmp_path / 'static'
    static_file.write_text('10.0.0.1 cp-edge.example\n10.0.0.2 cp-git.example')
    hosts_file = tmp_path / 'pods' / 'hosts'
    hosts_file.parent.mkdir()
    manager = sync_hosts.MemoryToFileHostsManager(str(hosts_file), str(static_file))
    manager.add(host('ADDED', 'pipeline-1', '10.244.0.5'))

    manager.flush()

    assert read(hosts_file) == '10.0.0.1 cp-edge.example\n10.0.0.2 cp-git.example\n10.244.0.5\tpipeline-1\n'


def test_memory_manager_rewrites_the_file_only_when_the_static_hosts_change(tmp_path):
    static_file = tmp_path / 'static'
    hosts_file = tmp_path / 'pods' / 'hosts'
    hosts_file.parent.mkdir()
    manager = sync_hosts.MemoryToFileHostsManager(str(hosts_file), str(static_file))
    manager.add(host('ADDED', 'pipeline-1', '10.244.0.5'))
    manager.flush()

    assert manager.refresh() is False

    static_file.write_text('10.0.0.1 cp-edge.example\n')
    assert manager.refresh() is True
    assert read(hosts_file) == '10.0.0.1 cp-edge.example\n10.244.0.5\tpipeline-1\n'
    assert manager.refresh() is False

    static_file.unlink()
    assert manager.refresh() is True
    assert read(hosts_file) == '10.244.0.5\tpipeline-1\n'


def test_memory_manager_without_static_hosts_never_refreshes(tmp_path):
    manager = sync_hosts.MemoryToFileHostsManager(str(tmp_path / 'hosts'))
    manager.flush()

    assert manager.refresh() is False


def test_memory_manager_retries_a_static_change_whose_write_failed(tmp_path, monkeypatch):
    static_file = tmp_path / 'static'
    hosts_file = tmp_path / 'pods' / 'hosts'
    hosts_file.parent.mkdir()
    manager = sync_hosts.MemoryToFileHostsManager(str(hosts_file), str(static_file))
    manager.flush()
    static_file.write_text('10.0.0.1 cp-edge.example\n')
    write_hosts_file = sync_hosts.write_hosts_file

    def failing_write(*args):
        raise OSError('no space left on device')

    monkeypatch.setattr(sync_hosts, 'write_hosts_file', failing_write)
    with pytest.raises(OSError):
        manager.refresh()
    monkeypatch.setattr(sync_hosts, 'write_hosts_file', write_hosts_file)

    assert manager.refresh() is True
    assert read(hosts_file) == '10.0.0.1 cp-edge.example\n'


def test_memory_manager_keeps_the_last_static_hosts_when_the_file_cannot_be_read(tmp_path, monkeypatch):
    static_file = tmp_path / 'static'
    static_file.write_text('10.0.0.1 cp-edge.example\n')
    hosts_file = tmp_path / 'pods' / 'hosts'
    hosts_file.parent.mkdir()
    manager = sync_hosts.MemoryToFileHostsManager(str(hosts_file), str(static_file))
    manager.flush()
    monkeypatch.setattr(sync_hosts, 'read_static_hosts', lambda path: None)

    assert manager.refresh() is False
    manager.add(host('ADDED', 'pipeline-1', '10.244.0.5'))
    manager.flush()

    assert read(hosts_file) == '10.0.0.1 cp-edge.example\n10.244.0.5\tpipeline-1\n'


def test_read_static_hosts_reports_an_unreadable_file(tmp_path):
    assert sync_hosts.read_static_hosts(str(tmp_path)) is None
    assert sync_hosts.read_static_hosts(str(tmp_path / 'missing')) == ''
    assert sync_hosts.read_static_hosts('') == ''


def test_memory_manager_flush_picks_up_new_static_hosts(tmp_path):
    static_file = tmp_path / 'static'
    hosts_file = tmp_path / 'pods' / 'hosts'
    hosts_file.parent.mkdir()
    manager = sync_hosts.MemoryToFileHostsManager(str(hosts_file), str(static_file))
    manager.flush()
    static_file.write_text('10.0.0.1 cp-edge.example\n')
    manager.add(host('ADDED', 'pipeline-1', '10.244.0.5'))

    manager.flush()

    assert read(hosts_file) == '10.0.0.1 cp-edge.example\n10.244.0.5\tpipeline-1\n'
    assert manager.refresh() is False


class Stopped(Exception):
    pass


class IdleQueue:
    """A queue with no pod events that stops the synchronizer after a few waits."""

    def __init__(self, waits):
        self.waits = waits
        self.timeouts = []

    def get(self, timeout=None):
        if len(self.timeouts) == self.waits:
            raise Stopped()
        self.timeouts.append(timeout)
        raise queue.Empty()


class Refreshes:

    def __init__(self, results):
        self.results = list(results)

    def refresh(self):
        return self.results.pop(0)


def idle_synchronizer(task_queue, manager, reloads):
    return sync_hosts.Synchronizer(queue=task_queue, hosts_manager=manager, hosts_processor=None,
                                   reload_dns=lambda: reloads.append(True), delay=0, init_delay=0,
                                   error_delay=0, refresh_delay=5)


def test_synchronizer_reloads_only_when_the_static_hosts_change_while_no_pod_changes():
    task_queue = IdleQueue(waits=3)
    reloads = []

    with pytest.raises(Stopped):
        idle_synchronizer(task_queue, Refreshes([False, True, False]), reloads)._sync()

    assert task_queue.timeouts == [5, 5, 5]
    assert reloads == [True]


def test_synchronizer_writes_the_changed_static_hosts_while_no_pod_changes(tmp_path):
    static_file = tmp_path / 'static'
    hosts_file = tmp_path / 'pods' / 'hosts'
    hosts_file.parent.mkdir()
    manager = sync_hosts.MemoryToFileHostsManager(str(hosts_file), str(static_file))
    manager.flush()
    static_file.write_text('10.0.0.1 cp-edge.example\n')
    reloads = []

    with pytest.raises(Stopped):
        idle_synchronizer(IdleQueue(waits=2), manager, reloads)._sync()

    assert reloads == [True]
    assert read(hosts_file) == '10.0.0.1 cp-edge.example\n'


@pytest.mark.parametrize('persist_method', ['file', 'mem-file', 'dir'])
def test_dnsmasq_is_signalled(persist_method):
    assert sync_hosts.get_dns_reloader('dnsmasq', persist_method) is sync_hosts.reload_dnsmasq


@pytest.mark.parametrize('persist_method', ['file', 'mem-file'])
def test_coredns_is_not_signalled(persist_method):
    assert sync_hosts.get_dns_reloader('coredns', persist_method) is sync_hosts.reload_coredns


def test_coredns_rejects_one_file_per_host():
    with pytest.raises(RuntimeError, match='dir is not supported for coredns'):
        sync_hosts.get_dns_reloader('coredns', 'dir')


def test_unknown_dns_server_is_rejected():
    with pytest.raises(RuntimeError, match='unbound is not supported'):
        sync_hosts.get_dns_reloader('unbound', 'mem-file')
