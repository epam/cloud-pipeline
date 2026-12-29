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

import base64
import datetime
import json
import os

import pytest
import requests

from autoscaler.elastic import ElasticSearchClient


def _timestamp(*args):
    return datetime.datetime(*args, tzinfo=datetime.timezone.utc).timestamp()


def test_period_within_a_day_uses_its_utc_index():
    assert ElasticSearchClient._get_indices(_timestamp(2026, 12, 8, 10, 0), _timestamp(2026, 12, 8, 10, 10)) \
        == ['heapster-2026.12.08']


def test_period_across_midnight_uses_both_indices():
    assert ElasticSearchClient._get_indices(_timestamp(2026, 12, 31, 23, 55), _timestamp(2027, 1, 1, 0, 5)) \
        == ['heapster-2026.12.31', 'heapster-2027.01.01']


def test_request_queries_the_indices_ignoring_missing_ones(monkeypatch):
    urls = []

    class Response:
        status_code = 200

        def json(self):
            return {'aggregations': {'avg_cpu_utilization': {'value': 0.5}, 'avg_cpu_capacity': {'value': 4000}}}

    monkeypatch.setattr('requests.request', lambda method, url, **kwargs: urls.append(url) or Response())
    client = ElasticSearchClient('http', 'elk', '30094')
    node = type('Node', (), {'name': 'i-1'})()
    cpu, _ = client.get_utilization(node, _timestamp(2026, 12, 31, 23, 55), _timestamp(2027, 1, 1, 0, 5))
    assert cpu == 50
    assert urls[0] == 'http://elk:30094/heapster-2026.12.31,heapster-2027.01.01/_search?ignore_unavailable=true'


def _answer_as(monkeypatch, server):
    """Answers with the responses saved from Elasticsearch 5.6.6 or OpenSearch 3.9.0. Returns the requests sent."""
    sent = []

    def send(self, request, **kwargs):
        sent.append(request)
        family = 'cpu' if 'CpuMetricsTimestamp' in request.body else 'memory'
        response = requests.Response()
        response.status_code = 200
        response.url = request.url
        with open(os.path.join(os.path.dirname(__file__), 'fixtures', '%s-%s.json' % (server, family)), 'rb') as f:
            response._content = f.read()
        return response

    monkeypatch.setattr('requests.adapters.HTTPAdapter.send', send)
    return sent


def _utilization(client):
    node = type('Node', (), {'name': 'ip-10-0-0-10.ec2.internal'})()
    return client.get_utilization(node, _timestamp(2026, 12, 29, 9, 59), _timestamp(2026, 12, 29, 10, 15))


@pytest.mark.parametrize('server', ['elasticsearch-5', 'opensearch-3'])
def test_utilization_is_read_from_both_servers(monkeypatch, server):
    sent = _answer_as(monkeypatch, server)
    assert _utilization(ElasticSearchClient('https', 'search', '443', auth='user:pa:ss')) == (12, 9)
    assert len(sent) == 2
    for request in sent:
        assert request.url == 'https://search:443/heapster-2026.12.29/_search?ignore_unavailable=true'
        assert request.headers['Authorization'] == 'Basic ' + base64.b64encode(b'user:pa:ss').decode()
        # OpenSearch refuses a query with it.
        assert 'disable_coord' not in json.loads(request.body)['query']['bool']


@pytest.mark.parametrize('auth', [None, ''])
def test_no_auth_is_sent_if_it_is_not_configured(monkeypatch, auth):
    sent = _answer_as(monkeypatch, 'elasticsearch-5')
    _utilization(ElasticSearchClient('http', 'elk', '30094', auth=auth))
    assert len(sent) == 2
    assert all('Authorization' not in request.headers for request in sent)
