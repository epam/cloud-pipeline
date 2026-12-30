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

"""Writes the documents to Elasticsearch 5 as heapster's sink did (common/elasticsearch/elasticsearch.go),
or to OpenSearch.

The index is `<index>-YYYY.MM.dd` of the batch time in UTC, created with heapster's mapping when it
does not exist, and carries the aliases `<index>-<family>`. The family is the document type, except in
OpenSearch, which has no types: each family has its own timestamp field there too.

As heapster did, the index is checked before every batch. A missing one, a new day's or one that an
Elasticsearch which lost its data no longer has, is created again, after the index template for
`<index>-*`, which holds the same mapping and aliases, is put back too. Without the template, an
index deleted between the check and the bulk request would be mapped dynamically by Elasticsearch,
with no `.raw` fields for the readers to match until the next day's index.
"""

import json
import logging
from datetime import datetime, timezone

from metrics_collector.mapping import FAMILIES, index_mapping, opensearch_index_mapping

logger = logging.getLogger(__name__)

_ALREADY_EXISTS = ('index_already_exists_exception', 'resource_already_exists_exception')


class ElasticError(Exception):
    pass


def template_name(index):
    return 'cp-metrics-collector-' + index


def index_template(index, opensearch=False, max_replicas=1):
    """The body of the template request. Elasticsearch 5 names the pattern `template`, OpenSearch `index_patterns`."""
    pattern = index + '-*'
    body = (dict(opensearch_index_mapping(max_replicas), index_patterns=[pattern]) if opensearch
            else dict(index_mapping(), template=pattern))
    return dict(body, order=0, aliases={'%s-%s' % (index, family): {} for family in FAMILIES})


def index_name(index, epoch_seconds):
    return '%s-%s' % (index, datetime.fromtimestamp(epoch_seconds, tz=timezone.utc).strftime('%Y.%m.%d'))


class ElasticWriter:

    def __init__(self, url, index, session, timeout, bulk_size=2000, opensearch=False, max_replicas=1):
        self._url = url.rstrip('/')
        self._index = index
        self._session = session
        self._timeout = timeout
        self._bulk_size = bulk_size
        self._opensearch = opensearch
        self._max_replicas = max_replicas
        self._ready = set()
        self._template_ready = False

    def write(self, epoch_seconds, docs):
        """Writes [(family, document)]; returns how many Elasticsearch rejected."""
        if not docs:
            return 0
        name = index_name(self._index, epoch_seconds)
        self._ensure_index(name)
        rejected = 0
        for start in range(0, len(docs), self._bulk_size):
            rejected += self._bulk(name, docs[start:start + self._bulk_size])
        return rejected

    def _put_template(self):
        response = self._request('PUT', '/_template/' + template_name(self._index),
                                 data=json.dumps(index_template(self._index, self._opensearch, self._max_replicas)))
        if response.status_code >= 300:
            raise ElasticError('Cannot put the index template %s: %s %s' % (
                template_name(self._index), response.status_code, response.text[:500]))
        self._template_ready = True

    def _ensure_index(self, name):
        response = self._request('HEAD', '/' + name)
        if response.status_code == 404:
            self._put_template()
            self._ready.discard(name)
            body = opensearch_index_mapping(self._max_replicas) if self._opensearch else index_mapping()
            response = self._request('PUT', '/' + name, data=json.dumps(body))
            if response.status_code < 300:
                logger.info('Created the index %s', name)
            elif not any(text in response.text for text in _ALREADY_EXISTS):
                raise ElasticError('Cannot create the index %s: %s %s' % (name, response.status_code,
                                                                          response.text[:500]))
        elif response.status_code >= 300:
            raise ElasticError('Cannot check the index %s: %s' % (name, response.status_code))
        elif not self._template_ready:
            self._put_template()
        if name in self._ready:
            return
        self._ensure_aliases(name)
        # Forget the earlier days' indices: the names differ only in the date, so they sort by it.
        self._ready = {ready for ready in self._ready if ready >= name}
        self._ready.add(name)

    def _ensure_aliases(self, name):
        response = self._request('GET', '/%s/_alias' % name)
        existing = set()
        if response.status_code == 200:
            existing = set(((response.json().get(name) or {}).get('aliases') or {}).keys())
        actions = [{'add': {'index': name, 'alias': '%s-%s' % (self._index, family)}}
                   for family in FAMILIES if '%s-%s' % (self._index, family) not in existing]
        if not actions:
            return
        response = self._request('POST', '/_aliases', data=json.dumps({'actions': actions}))
        if response.status_code >= 300:
            raise ElasticError('Cannot add the aliases of %s: %s %s' % (name, response.status_code,
                                                                        response.text[:500]))

    def _bulk(self, name, docs):
        lines = []
        for family, doc in docs:
            action = {'_index': name} if self._opensearch else {'_index': name, '_type': family}
            lines.append(json.dumps({'index': action}))
            lines.append(json.dumps(doc, separators=(',', ':')))
        response = self._request('POST', '/_bulk', data='\n'.join(lines) + '\n',
                                 content_type='application/x-ndjson')
        if response.status_code >= 300:
            raise ElasticError('Bulk request to %s failed: %s %s' % (name, response.status_code,
                                                                     response.text[:500]))
        body = response.json()
        if not body.get('errors'):
            return 0
        failed = [item.get('index') or {} for item in body.get('items') or []
                  if (item.get('index') or {}).get('status', 200) >= 300]
        if failed:
            logger.warning('Elasticsearch rejected %d of %d documents in %s, the first: %s',
                           len(failed), len(docs), name, json.dumps(failed[0].get('error'))[:500])
        return len(failed)

    def _request(self, method, path, data=None, content_type='application/json'):
        headers = {'Content-Type': content_type} if data is not None else {}
        return self._session.request(method, self._url + path, data=data, headers=headers,
                                     timeout=self._timeout)
