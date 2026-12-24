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

"""Copies the indices of an Elasticsearch 6.7+ cluster to an OpenSearch 2 cluster.

Each index is created on the target with the mapping (without the type), the shards, the analysis and the aliases
of the source, then its documents are copied by id. An index that already exists on the target only gets the
documents again, so a second run updates the documents the first one copied. A target index that the source no longer
has and that holds an alias of a copied index is removed: e.g. a storage index that the search service has rebuilt
under a new name since the first run. Prints the document counts of both sides and exits with 1 if they differ or a
document failed.
"""

import argparse
import fnmatch
import json
import sys
import time

import requests

# Index settings taken from the source; the others (uuid, creation date, version, lifecycle) belong to the source
COPIED_SETTINGS = ('number_of_shards', 'analysis', 'mapping', 'max_result_window')


def index_body(source_index, replicas, excluded_aliases):
    settings = source_index.get('settings', {}).get('index', {})
    body = {
        'settings': {'index': dict({key: settings[key] for key in COPIED_SETTINGS if key in settings},
                                   number_of_replicas=replicas)},
        'aliases': {name: alias for name, alias in source_index.get('aliases', {}).items()
                    if name not in excluded_aliases}
    }
    if source_index.get('mappings'):
        body['mappings'] = source_index['mappings']
    return body


def bulk_body(index, hits):
    lines = []
    for hit in hits:
        action = {'_index': index, '_id': hit['_id']}
        if '_routing' in hit:
            action['routing'] = hit['_routing']
        lines.append(json.dumps({'index': action}))
        lines.append(json.dumps(hit['_source']))
    return '\n'.join(lines) + '\n'


class Cluster(object):

    def __init__(self, url, auth):
        self.url = url.rstrip('/')
        self.session = requests.Session()
        if auth:
            user, _, password = auth.partition(':')
            self.session.auth = (user, password)
        self.session.headers['Content-Type'] = 'application/json'

    def call(self, method, path, body=None, ok=(200,)):
        response = self.session.request(method, self.url + '/' + path, data=body, timeout=300)
        if response.status_code not in ok:
            raise RuntimeError('%s %s: HTTP %d %s' % (method, path, response.status_code, response.text[:500]))
        return response.json() if response.text else {}

    def exists(self, index):
        return self.session.head(self.url + '/' + index, timeout=300).status_code == 200

    def count(self, index):
        return self.call('GET', index + '/_count')['count']

    def aliases(self):
        return {index: set(value.get('aliases', {})) for index, value in self.call('GET', '_alias').items()}


# Sends the documents, in halves while the request is too large (AWS limits it to 10 MiB on small instance types),
# and again while the target is busy. Returns the number of failed documents
def send_documents(target, index, hits, attempts=5):
    for attempt in range(attempts):
        response = target.session.post(target.url + '/_bulk', data=bulk_body(index, hits), timeout=300)
        if response.status_code == 413 and len(hits) > 1:
            middle = len(hits) // 2
            return send_documents(target, index, hits[:middle]) + send_documents(target, index, hits[middle:])
        if response.status_code != 429:
            break
        time.sleep(2 ** attempt)
    if response.status_code != 200:
        raise RuntimeError('POST _bulk: HTTP %d %s' % (response.status_code, response.text[:500]))
    result = response.json()
    if not result.get('errors'):
        return 0
    errors = [item['index'] for item in result['items'] if 'error' in item['index']]
    print('%s: %d documents failed, e.g. %s' % (index, len(errors), json.dumps(errors[0])))
    return len(errors)


def copy_index(source, target, index, args):
    if target.exists(index):
        print('%s exists on the target: copying the documents again' % index)
    else:
        source_index = source.call('GET', index + '?include_type_name=false')[index]
        target.call('PUT', index, json.dumps(index_body(source_index, args.replicas, args.exclude_alias)))
    failed = 0
    response = source.call('POST', index + '/_search?scroll=10m',
                           json.dumps({'size': args.batch_size, 'sort': ['_doc']}))
    scroll_id = response.get('_scroll_id')
    try:
        while response['hits']['hits']:
            failed += send_documents(target, index, response['hits']['hits'])
            response = source.call('POST', '_search/scroll', json.dumps({'scroll': '10m', 'scroll_id': scroll_id}))
            scroll_id = response.get('_scroll_id', scroll_id)
    finally:
        if scroll_id:
            source.call('DELETE', '_search/scroll', json.dumps({'scroll_id': scroll_id}), ok=(200, 404))
    target.call('POST', index + '/_refresh')
    return failed


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--source', required=True, help='e.g. http://cp-search-elk.default.svc.cluster.local:30091')
    parser.add_argument('--source-auth', help='user:password')
    parser.add_argument('--target', required=True, help='e.g. https://<domain endpoint>:443')
    parser.add_argument('--target-auth', help='user:password')
    parser.add_argument('--indices', nargs='+', default=['*'], help='index name patterns, by default all indices')
    parser.add_argument('--exclude-alias', nargs='*', default=['security_log'],
                        help='aliases not created on the target, by default security_log')
    parser.add_argument('--replicas', type=int, default=0)
    parser.add_argument('--batch-size', type=int, default=1000)
    args = parser.parse_args()

    source = Cluster(args.source, args.source_auth)
    target = Cluster(args.target, args.target_auth)
    source_aliases = source.aliases()
    indices = sorted(index for index in source_aliases if not index.startswith('.')
                     and any(fnmatch.fnmatch(index, pattern) for pattern in args.indices))
    copied_aliases = set().union(*[source_aliases[index] for index in indices]) - set(args.exclude_alias)
    for index, aliases in sorted(target.aliases().items()):
        if index not in source_aliases and aliases & copied_aliases:
            print('Removing %s: the source does not have it, and its alias %s is copied with another index'
                  % (index, ', '.join(sorted(aliases & copied_aliases))))
            target.call('DELETE', index)
    failed = {}
    for index in indices:
        print('Copying %s' % index)
        sys.stdout.flush()
        failed[index] = copy_index(source, target, index, args)
    print('%-60s %12s %12s %8s' % ('index', 'source', 'target', 'failed'))
    differs = False
    for index in indices:
        source_count, target_count = source.count(index), target.count(index)
        print('%-60s %12s %12s %8s' % (index, source_count, target_count, failed[index]))
        differs = differs or source_count != target_count or failed[index]
    sys.exit(1 if differs else 0)


if __name__ == '__main__':
    main()
