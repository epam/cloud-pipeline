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

import importlib.util
import json
import os
import unittest
import unittest.mock

try:
    import requests  # noqa: F401
except ImportError:
    requests = None

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'copy-indices.py')


@unittest.skipIf(requests is None, 'requests is not installed')
class CopyIndicesTest(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        spec = importlib.util.spec_from_file_location('copy_indices', SCRIPT)
        cls.module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.module)

    def test_index_body_keeps_mapping_shards_analysis_and_aliases_but_not_source_state(self):
        source = {
            'aliases': {'security_log': {'is_write_index': True}, 'cp-s3-file-12': {}},
            'mappings': {'properties': {'path': {'type': 'text', 'analyzer': 'file_path_analyzer'}}},
            'settings': {'index': {
                'number_of_shards': '1', 'number_of_replicas': '0', 'creation_date': '1798000000000',
                'uuid': 'abc', 'version': {'created': '6080399'}, 'provided_name': 'x',
                'lifecycle': {'name': 'security_log_policy', 'rollover_alias': 'security_log'},
                'analysis': {'analyzer': {'file_path_analyzer': {'tokenizer': 'file_path_tokenizer'}}}}}
        }
        body = self.module.index_body(source, 1, ['security_log'])
        self.assertEqual({'index': {'number_of_shards': '1', 'number_of_replicas': 1,
                                    'analysis': source['settings']['index']['analysis']}}, body['settings'])
        self.assertEqual(source['mappings'], body['mappings'])
        self.assertEqual({'cp-s3-file-12': {}}, body['aliases'])

    def test_index_body_without_mapping(self):
        self.assertNotIn('mappings', self.module.index_body({'mappings': {}, 'settings': {}}, 0, []))

    def test_bulk_body_indexes_by_id_with_routing_and_no_type(self):
        lines = self.module.bulk_body('idx', [{'_id': '1', '_type': 'doc', '_source': {'a': 1}},
                                              {'_id': '2', '_routing': 'r', '_source': {'b': 2}}])
        self.assertTrue(lines.endswith('\n'))
        self.assertEqual([{'index': {'_index': 'idx', '_id': '1'}}, {'a': 1},
                          {'index': {'_index': 'idx', '_id': '2', 'routing': 'r'}}, {'b': 2}],
                         [json.loads(line) for line in lines.splitlines()])

    def test_send_documents_splits_too_large_requests_and_retries_busy_ones(self):
        hits = [{'_id': str(i), '_source': {}} for i in range(4)]
        target = FakeTarget(lambda docs, calls: 413 if docs > 1 else (429 if calls == 3 else 200))
        self.module.time.sleep = lambda seconds: None
        self.assertEqual(0, self.module.send_documents(target, 'idx', hits))
        self.assertEqual([4, 2, 1, 1, 1, 2, 1, 1], target.sizes)

    def test_send_documents_counts_failed_documents(self):
        target = FakeTarget(lambda docs, calls: 200, errors=True)
        self.assertEqual(2, self.module.send_documents(target, 'idx', [{'_id': '1', '_source': {}},
                                                                     {'_id': '2', '_source': {}}]))


class FakeTarget(object):

    def __init__(self, status, errors=False):
        self.url, self.session, self.sizes, self.status, self.errors = 'http://target', self, [], status, errors

    def post(self, url, data, timeout):
        docs = len(data.splitlines()) // 2
        self.sizes.append(docs)
        response = unittest.mock.Mock(status_code=self.status(docs, len(self.sizes)), text='')
        response.json.return_value = {'errors': self.errors,
                                      'items': [{'index': {'error': {'type': 'x'}}}] * docs}
        return response


if __name__ == '__main__':
    unittest.main()
