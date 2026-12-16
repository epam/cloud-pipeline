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

try:
    from urllib import quote
except ImportError:
    from urllib.parse import quote

from src.api.base import API
from src.model.node_pool_model import NodePoolModel


class NodePoolAPI(API):

    def __init__(self):
        super(NodePoolAPI, self).__init__()

    @classmethod
    def find(cls, identifier):
        api = cls.instance()
        response_data = api.call('cluster/pool/find?id=%s' % quote(str(identifier), safe=''), None)
        if 'payload' in response_data:
            return NodePoolModel.load(response_data['payload'])
        raise RuntimeError('Failed to find node pool %s.' % identifier)
