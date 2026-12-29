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

# Covers what the network event scrapper sends to Elasticsearch 5 and to OpenSearch 3, against a local server that
# gives the answers these servers gave, and how app.py and the init script take the settings.
#
# Python 3 only. Needs elasticsearch5. Run with `python3 -m unittest test_network_event_scrapper` (or under pytest)
# from inside deploy/docker/cp-tinyproxy/tests.

import base64
import io
import json
import logging
import os
import runpy
import subprocess
import sys
import tempfile
import threading
import types
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from unittest import mock

THIS_DIR = os.path.dirname(os.path.abspath(__file__))
CP_TINYPROXY_DIR = os.path.dirname(THIS_DIR)
SCRAPPER_DIR = os.path.join(CP_TINYPROXY_DIR, 'network-event-scrapper')
INIT = os.path.join(CP_TINYPROXY_DIR, 'init')
sys.path.insert(0, SCRAPPER_DIR)

import elasticsearch_client  # noqa: E402
from elasticsearch5 import TransportError  # noqa: E402
from common import NetworkEvent  # noqa: E402

ALIAS = 'cp-network-events'
INDEX = ALIAS + '-2026.12.29-000001'
CREATE_INDEX = 'PUT /%3Ccp-network-events-%7Bnow%2Fm%7Byyyy.MM.dd%7D%7D-000001%3E'
PUT_TEMPLATE = 'PUT /_template/cp-network-events'
ROLLOVER = 'POST /cp-network-events/_rollover'
SECRET = 'metrics:Pa55-word'
ENCODED_SECRET = base64.b64encode(SECRET.encode()).decode()
FIELDS = {'reporter': {'type': 'keyword'}, 'timestamp': {'type': 'date'}, 'host_name': {'type': 'keyword'},
          'host_ip': {'type': 'keyword'}, 'run_id': {'type': 'keyword'}, 'resource': {'type': 'text'},
          'resource_host': {'type': 'keyword'}, 'method': {'type': 'keyword'}}
EVENT = NetworkEvent('tinyproxy', 1798538400000, 'pipeline-1', '10.0.0.1', '1', 'https://host.com/x', 'host.com', 'GET')


class SearchServer:
    """Keeps the requests; `existing` tells whether the index is there already."""

    def __init__(self, existing=False, bulk_status=200):
        self.requests = []
        self.credentials = set()
        search_server = self

        class Handler(BaseHTTPRequestHandler):
            def answer(self):
                body = self.rfile.read(int(self.headers.get('Content-Length') or 0)).decode()
                request = '%s %s' % (self.command, self.path)
                search_server.requests.append((request, body))
                search_server.credentials.add(self.headers.get('Authorization'))
                status, content_type, response = 200, 'application/json; charset=UTF-8', '{"acknowledged":true}'
                if request == 'GET /_cat/aliases/' + ALIAS:
                    content_type = 'text/plain; charset=UTF-8'
                    response = '%s %s - - - \n' % (ALIAS, INDEX) if existing else ''
                elif request == 'GET /%s-*' % ALIAS:
                    response = json.dumps({INDEX: {'aliases': {ALIAS: {}}}})
                elif request == 'POST /_bulk':
                    status = bulk_status
                    response = json.dumps({'took': 1, 'errors': False, 'items': [
                        {'index': {'_index': INDEX, '_id': '1', '_version': 1, 'result': 'created', 'status': 201}}]})
                self.send_response(status)
                self.send_header('Content-Type', content_type)
                self.send_header('Content-Length', str(len(response)))
                self.end_headers()
                self.wfile.write(response.encode())

            do_GET = do_POST = do_PUT = answer

            def log_message(self, *args):
                pass

        self._server = HTTPServer(('127.0.0.1', 0), Handler)
        self.url = 'http://127.0.0.1:%d' % self._server.server_port

    def __enter__(self):
        threading.Thread(target=self._server.serve_forever, daemon=True).start()
        return self

    def __exit__(self, *args):
        self._server.shutdown()
        self._server.server_close()

    def body(self, request):
        return json.loads(next(body for name, body in self.requests if name == request))

    def bulk_lines(self):
        return [json.loads(line) for name, body in self.requests if name == 'POST /_bulk'
                for line in body.splitlines()]


def _send_batch(client):
    for _ in range(client.batch_size + 1):
        client.send_event(EVENT)


class ElasticSearchClientTest(unittest.TestCase):

    def test_elasticsearch_gets_the_document_type(self):
        with SearchServer() as server:
            _send_batch(elasticsearch_client.ElasticSearchClient(server.url, ALIAS, batch_size=1))
        self.assertEqual([name for name, _ in server.requests],
                         ['GET /_cat/aliases/' + ALIAS, CREATE_INDEX, PUT_TEMPLATE, ROLLOVER,
                          'GET /cp-network-events-*', 'POST /_bulk'])
        mappings = {'netevent': {'properties': FIELDS}}
        self.assertEqual(server.body(CREATE_INDEX), {'mappings': mappings, 'aliases': {ALIAS: {}}})
        self.assertEqual(server.body(PUT_TEMPLATE), {'template': 'cp-network-events-*', 'mappings': mappings})
        self.assertEqual(server.bulk_lines(), [{'index': {'_index': ALIAS, '_type': 'netevent'}}, EVENT._asdict()])
        self.assertEqual(server.credentials, {None})

    def test_opensearch_gets_no_document_type(self):
        with SearchServer() as server:
            _send_batch(elasticsearch_client.ElasticSearchClient(server.url, ALIAS, batch_size=1, auth=SECRET,
                                                                 opensearch=True, max_replicas=2))
        index = {'settings': {'index': {'number_of_shards': 1, 'auto_expand_replicas': '0-2'}},
                 'mappings': {'properties': FIELDS}}
        self.assertEqual(server.body(CREATE_INDEX), dict(index, aliases={ALIAS: {}}))
        self.assertEqual(server.body(PUT_TEMPLATE), dict(index, index_patterns=['cp-network-events-*']))
        self.assertEqual(server.bulk_lines(), [{'index': {'_index': ALIAS}}, EVENT._asdict()])
        self.assertEqual(server.credentials, {'Basic ' + ENCODED_SECRET})

    def test_only_opensearch_gets_the_template_again_when_the_index_exists(self):
        for opensearch in (False, True):
            with self.subTest(opensearch=opensearch), SearchServer(existing=True) as server:
                elasticsearch_client.ElasticSearchClient(server.url, ALIAS, opensearch=opensearch)
                names = [name for name, _ in server.requests]
                self.assertNotIn(CREATE_INDEX, names)
                self.assertEqual(PUT_TEMPLATE in names, opensearch)

    def test_the_secret_is_not_logged(self):
        output = io.StringIO()
        handler = logging.StreamHandler(output)
        root = logging.getLogger()
        level = root.level
        root.addHandler(handler)
        root.setLevel(logging.DEBUG)
        try:
            with SearchServer(bulk_status=401) as server:
                client = elasticsearch_client.ElasticSearchClient(server.url, ALIAS, batch_size=1, auth=SECRET,
                                                                  opensearch=True)
                with self.assertRaises(TransportError) as refused:
                    _send_batch(client)
                logging.error('Failed to send to %s', client.client, exc_info=refused.exception)
        finally:
            root.removeHandler(handler)
            root.setLevel(level)
        self.assertIn('status:401', output.getvalue())
        self.assertNotIn('Pa55-word', output.getvalue())
        self.assertNotIn(ENCODED_SECRET, output.getvalue())


class SettingsTest(unittest.TestCase):

    def _run_app(self, **env):
        client = mock.Mock()
        modules = {'elasticsearch_client': types.SimpleNamespace(ElasticSearchClient=client),
                   'host_cache': mock.Mock(), 'tinyproxy_log_scrapper': mock.Mock()}
        with tempfile.TemporaryDirectory() as logs, mock.patch.dict(sys.modules, modules), \
                mock.patch.object(logging, 'basicConfig'), mock.patch.dict(os.environ, dict({
                    'CP_TP_NETWORK_EVENT_SCRAPPER_LOG_DIR': logs,
                    'CP_TP_NETWORK_EVENT_SCRAPPER_LOG_SOURCE_FILE': 'tinyproxy.log',
                    'CP_TP_NETWORK_EVENT_SCRAPPER_ELASTICSEARCH_HOST': 'https://domain:443'}, **env), clear=True):
            runpy.run_path(os.path.join(SCRAPPER_DIR, 'app.py'), run_name='__main__')
        return client

    def test_app_uses_elasticsearch_without_a_secret_by_default(self):
        for env in ({}, {'CP_HEAPSTER_ELK_TYPE': '', 'CP_HEAPSTER_ELK_AUTH_SECRET': '',
                         'CP_HEAPSTER_ELK_MAX_REPLICAS': ''}):
            with self.subTest(env=env):
                self._run_app(**env).assert_called_once_with('https://domain:443', ALIAS, 16, 30, auth=None,
                                                             opensearch=False, max_replicas=1)

    def test_app_uses_opensearch(self):
        self._run_app(CP_HEAPSTER_ELK_TYPE='opensearch', CP_HEAPSTER_ELK_AUTH_SECRET=SECRET,
                      CP_HEAPSTER_ELK_MAX_REPLICAS='2').assert_called_once_with(
            'https://domain:443', ALIAS, 16, 30, auth=SECRET, opensearch=True, max_replicas=2)

    def test_app_refuses_an_unknown_server_type(self):
        with self.assertRaises(SystemExit):
            self._run_app(CP_HEAPSTER_ELK_TYPE='solr')

    def test_init_builds_the_address_from_the_scheme(self):
        with open(INIT) as init:
            line = next(line for line in init if 'export CP_TP_NETWORK_EVENT_SCRAPPER_ELASTICSEARCH_HOST=' in line)
        for scheme, url in ((None, 'http://elk:30094'), ('https', 'https://elk:30094')):
            env = {'CP_HEAPSTER_ELK_INTERNAL_HOST': 'elk', 'CP_HEAPSTER_ELK_INTERNAL_PORT': '30094'}
            if scheme:
                env['CP_HEAPSTER_ELK_INTERNAL_SCHEME'] = scheme
            output = subprocess.check_output(
                ['/bin/bash', '-c', line + 'echo "$CP_TP_NETWORK_EVENT_SCRAPPER_ELASTICSEARCH_HOST"'], env=env)
            self.assertEqual(output.decode().strip(), url)


if __name__ == '__main__':
    unittest.main()
