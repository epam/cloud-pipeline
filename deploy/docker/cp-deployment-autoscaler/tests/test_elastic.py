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

import datetime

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
