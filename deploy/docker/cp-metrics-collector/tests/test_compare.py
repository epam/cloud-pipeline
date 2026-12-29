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
from datetime import datetime, timezone

import pytest

from metrics_collector import compare

from conftest import FakeResponse, FakeSession, load_json

START = datetime(2026, 11, 19, 23, 50, tzinfo=timezone.utc)
END = datetime(2026, 11, 20, 0, 20, tzinfo=timezone.utc)
NODE_CPU = compare.VIEWS[0]
NODE_DISK = compare.VIEWS[3]


def _node_buckets(values):
    buckets = []
    for node, metrics in values.items():
        bucket = {'key': node, 'samples': {'value': 60}}
        bucket.update({'avg_' + metric: {'value': value} for metric, value in metrics.items()})
        buckets.append(bucket)
    return {'nodename': {'buckets': buckets}}


def test_index_names_span_the_days():
    assert compare.index_names('heapster', START, END) == ['heapster-2026.11.19', 'heapster-2026.11.20']


def test_query_filters_the_type_and_window_and_groups_by_raw_tags():
    session = FakeSession({('POST', 'http://es:9200/heapster-2026.11.19,heapster-2026.11.20/_search'):
                           FakeResponse(body={'aggregations': {}})})
    assert compare.averages(session, 'http://es:9200/', 'heapster', NODE_DISK, START, END) == {}
    _, _, kwargs = session.calls[0]
    assert kwargs['params'] == {'ignore_unavailable': 'true', 'allow_no_indices': 'true'}
    body = json.loads(kwargs['data'])
    assert body['size'] == 0
    assert body['query']['bool']['filter'][0] == {'term': {'MetricsTags.type': 'node'}}
    assert body['query']['bool']['filter'][1]['range']['FilesystemMetricsTimestamp'] == {
        'gte': int(START.timestamp() * 1000), 'lte': int(END.timestamp() * 1000)}
    nodes = body['aggs']['nodename']
    assert nodes['terms']['field'] == 'MetricsTags.nodename.raw'
    devices = nodes['aggs']['resource_id']
    assert devices['terms']['field'] == 'MetricsTags.resource_id'
    assert devices['aggs']['avg_filesystem/usage'] == {'avg': {'field': 'Metrics.filesystem/usage.value'}}


def test_nested_buckets_are_flattened():
    body = {'aggregations': {'nodename': {'buckets': [{'key': 'n1', 'resource_id': {'buckets': [
        {'key': '/dev/sda1', 'avg_filesystem/usage': {'value': 5.0}, 'avg_filesystem/limit': {'value': 10.0},
         'samples': {'value': 2}}]}}]}}}
    session = FakeSession({('POST', 'http://es/c-2026.11.19,c-2026.11.20/_search'): FakeResponse(body=body)})
    assert compare.averages(session, 'http://es', 'c', NODE_DISK, START, END) == {
        ('n1', '/dev/sda1'): {'filesystem/usage': 5.0, 'filesystem/limit': 10.0, 'samples': 2}}


@pytest.mark.parametrize('left, right, diff', [(100, 110, 10.0), (100, 90, -10.0), (0, 0, 0.0), (0, 1, None),
                                               (None, 1, None), (1, None, None), (-10, -5, 50.0)])
def test_difference(left, right, diff):
    assert compare.difference(left, right) == diff


def test_compare_and_render():
    path = 'http://es/%s-2026.11.19,%s-2026.11.20/_search'
    session = FakeSession({
        ('POST', path % ('heapster', 'heapster')): FakeResponse(body={'aggregations': _node_buckets({
            'n1': {'cpu/usage_rate': 100, 'cpu/node_utilization': 0.025, 'cpu/node_capacity': 4000},
            'gone': {'cpu/usage_rate': 1, 'cpu/node_utilization': 0.1, 'cpu/node_capacity': 1000}})}),
        ('POST', path % ('cmp', 'cmp')): FakeResponse(body={'aggregations': _node_buckets({
            'n1': {'cpu/usage_rate': 103, 'cpu/node_utilization': 0.02575, 'cpu/node_capacity': 4000}})}),
    })
    rows = compare.compare(session, 'http://es', 'heapster', 'cmp', START, END, views=[NODE_CPU])
    assert ('node cpu', 'n1', 'cpu/usage_rate', 100, 103, pytest.approx(3.0)) in rows
    assert ('node cpu', 'gone', 'cpu/usage_rate', 1, None, None) in rows
    table = compare.render(rows, 'heapster', 'cmp', threshold=5)
    lines = table.splitlines()
    assert lines[0].split()[:3] == ['view', 'entity', 'metric']
    assert not any(' n1 ' in line for line in lines[1:])
    assert any('gone' in line and 'cpu/usage_rate' in line for line in lines)
    assert 'cpu/usage_rate' in compare.render(rows, 'heapster', 'cmp', threshold=None)


def test_main_uses_the_collector_settings(capsys):
    calls = []

    class Session:
        def request(self, method, url, **kwargs):
            calls.append(url)
            return FakeResponse(body={'aggregations': {}})

    now = datetime(2026, 11, 20, 12, 0, tzinfo=timezone.utc)
    assert compare.main(['--right', 'cmp', '--minutes', '10'], env={'CP_HEAPSTER_ELK_INTERNAL_HOST': 'elk'},
                        session=Session(), now=now) == 0
    assert calls[0] == 'http://elk:30094/heapster-2026.11.20/_search'
    assert len(calls) == 2 * len(compare.VIEWS)
    out = capsys.readouterr().out
    assert out.startswith('2026-11-20T11:49:00+00:00 .. 2026-11-20T11:59:00+00:00, cmp against heapster')


@pytest.mark.parametrize('arguments, auth', [([], ('user', 'pass')), (['--elastic', 'http://other:9200'], None)])
def test_main_sends_the_secret_only_to_the_configured_server(capsys, arguments, auth):
    session = FakeSession({})
    session.request = lambda *args, **kwargs: FakeResponse(body={'aggregations': {}})
    assert compare.main(['--right', 'cmp'] + arguments, env={'CP_HEAPSTER_ELK_AUTH_SECRET': 'user:pass'},
                        session=session) == 0
    assert session.auth == auth
    assert 'pass' not in capsys.readouterr().out


@pytest.mark.parametrize('server', ['elasticsearch-5', 'opensearch-3'])
def test_averages_are_read_from_both_servers(server):
    """The responses saved from Elasticsearch 5.6.6 and OpenSearch 3.9.0, which held the same documents."""
    body = load_json('search', server + '-node-cpu.json')
    session = FakeSession({('POST', 'http://es/c-2026.11.19,c-2026.11.20/_search'): FakeResponse(body=body)})
    values = compare.averages(session, 'http://es', 'c', NODE_CPU, START, END)
    assert len(values) == 3
    assert values[('ip-10-0-0-10.ec2.internal',)] == {
        'cpu/usage_rate': pytest.approx(485.275), 'cpu/node_utilization': pytest.approx(0.12131875),
        'cpu/node_capacity': 4000.0, 'samples': 20}


POD_NETWORK = compare.VIEWS[6]
POD_NETWORK_BODY = {'aggregations': {'nodename': {'buckets': [{'key': 'n1', 'pod_name': {'buckets': [
    {'key': 'p1', 'avg_network/rx_rate': {'value': 110.0}, 'avg_network/tx_rate': {'value': 9.0},
     'samples': {'value': 61}, 'first': {'value': 1795176000000.0}, 'last': {'value': 1795177800000.0},
     'min_network/rx': {'value': 1000.0}, 'max_network/rx': {'value': 181000.0},
     'min_network/tx': {'value': 5.0}, 'max_network/tx': {'value': 5.0}},
    {'key': 'p2', 'samples': {'value': 1}, 'first': {'value': 1795176000000.0},
     'last': {'value': 1795176000000.0}, 'min_network/rx': {'value': 7.0}, 'max_network/rx': {'value': 7.0}},
]}}]}}}


def test_network_views_give_each_counters_change_over_the_window():
    assert POD_NETWORK[0] == 'pod network'
    session = FakeSession({('POST', 'http://es/c-2026.11.19,c-2026.11.20/_search'):
                           FakeResponse(body=POD_NETWORK_BODY)})
    values = compare.averages(session, 'http://es', 'c', POD_NETWORK, START, END)
    # 180000 bytes over the 30 minutes between the first and the last document.
    assert values[('n1', 'p1')]['network/rx counter rate'] == pytest.approx(100.0)
    assert values[('n1', 'p1')]['network/tx counter rate'] == 0.0
    # One document: no change to tell.
    assert values[('n1', 'p2')]['network/rx counter rate'] is None
    leaf = json.loads(session.calls[0][2]['data'])['aggs']['nodename']['aggs']['pod_name']['aggs']
    assert leaf['max_network/rx'] == {'max': {'field': 'Metrics.network/rx.value'}}
    assert leaf['first'] == {'min': {'field': 'NetworkMetricsTimestamp'}}


def test_compare_lists_the_counter_rates_after_the_averages():
    path = 'http://es/%s-2026.11.19,%s-2026.11.20/_search'
    session = FakeSession({('POST', path % (index, index)): FakeResponse(body=POD_NETWORK_BODY)
                           for index in ('heapster', 'cmp')})
    rows = compare.compare(session, 'http://es', 'heapster', 'cmp', START, END, views=[POD_NETWORK])
    assert [metric for _, entity, metric, _, _, _ in rows if entity == 'n1/p1'] == [
        'network/rx_rate', 'network/tx_rate', 'network/rx counter rate', 'network/tx counter rate', 'samples']
