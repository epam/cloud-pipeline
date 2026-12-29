import datetime

from elasticsearch5 import Elasticsearch
from elasticsearch5 import helpers
import logging

ES_INDEX_ROLLOVER_CONDITION = {
  "conditions": {
    "max_age": "1d"
  }
}

CP_ES_NETEVENT_MAPPING = {
    "netevent": {
        "properties": {
            "reporter": {
                "type": "keyword"
            },
            "timestamp": {
                "type": "date"
            },
            "host_name": {
                "type": "keyword"
            },
            "host_ip": {
                "type": "keyword"
            },
            "run_id": {
                "type": "keyword"
            },
            "resource": {
                "type": "text"
            },
            "resource_host": {
                "type": "keyword"
            },
            "method": {
                "type": "keyword"
            }
        }
    }
}

CP_ES_DOCUMENT_TYPE = "netevent"
CP_ES_NETEVENT_INDEX_POSTFIX = "-{now/m{yyyy.MM.dd}}-000001"

class ElasticSearchClient:

    def __init__(self, elasticsearch_host, index_alias, batch_size=16, rollover_index_count=30,
                 auth=None, opensearch=False, max_replicas=1):
        """
        :param auth: basic auth credentials as "user:password", no authentication if None
        :param opensearch: the server is OpenSearch, which has no document types
        :param max_replicas: how many replicas an index may get in OpenSearch, up to one per further data node
        """
        self.batch = []
        self.batch_size = batch_size
        self.index_alias = index_alias
        self.elasticsearch_host = elasticsearch_host
        self.client = Elasticsearch(elasticsearch_host, http_auth=auth)
        self.opensearch = opensearch
        self.max_replicas = max_replicas
        self.rollover_index_count = rollover_index_count
        self.crete_index_if_not_exists()
        self.last_rollover = self.try_to_rollover_index()

    def crete_index_if_not_exists(self):
        pattern = "{}-*".format(self.index_alias)
        if self.opensearch:
            index_body = {
                "settings": {
                    # an AWS domain gives an index 5 shards by default, too many for this amount of data
                    "index": {"number_of_shards": 1, "auto_expand_replicas": "0-{}".format(self.max_replicas)}
                },
                "mappings": CP_ES_NETEVENT_MAPPING[CP_ES_DOCUMENT_TYPE]
            }
            template = {"index_patterns": [pattern], **index_body}
        else:
            index_body = {"mappings": CP_ES_NETEVENT_MAPPING}
            template = {"template": pattern, **index_body}

        index_exists = self.client.cat.aliases(name=self.index_alias)
        if not index_exists:
            # use '<' and '>' to enable elk to name index according to the current date and rollover it each day
            index_name = "<" + self.index_alias + CP_ES_NETEVENT_INDEX_POSTFIX + ">"
            self.client.indices.create(
                index=index_name,
                body={
                    **index_body,
                    "aliases": {
                        self.index_alias: {}
                    }
                }
            )
        # in OpenSearch the template also holds the number of replicas, which can change between the starts
        if not index_exists or self.opensearch:
            self.client.indices.put_template(name=self.index_alias, body=template)

    def try_to_rollover_index(self):
        if self.client.indices.rollover(alias=self.index_alias, body=ES_INDEX_ROLLOVER_CONDITION):
            existing = self.client.indices.get(index=self.index_alias + "-*")
            if existing and len(existing) > self.rollover_index_count:
                logging.debug("Removing old indexes...")
                count_to_delete = len(existing) - self.rollover_index_count
                indexes_to_remove = sorted(existing.keys())[:count_to_delete]
                logging.debug("Removing: {} indexes".format(indexes_to_remove))
                self.client.indices.delete(index=",".join(indexes_to_remove))
            return datetime.datetime.now()
        return None

    def send_event(self, network_event):
        if len(self.batch) < self.batch_size:
            self.batch.append(network_event)
            return

        if not self.last_rollover or datetime.datetime.now() - self.last_rollover > datetime.timedelta(hours=1):
            self.last_rollover = self.try_to_rollover_index()

        helpers.bulk(self.client, self.generate_elk_docs())
        self.batch = []

    def generate_elk_docs(self):
        logging.debug("Sending network events: {}".format(self.batch))
        _index = {"_index": self.index_alias}
        if not self.opensearch:
            _index["_type"] = CP_ES_DOCUMENT_TYPE
        for e in self.batch:
            yield  {**_index, **e._asdict()}
