# Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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
from src.model.docker_registry_model import ToolScanResultsModel


class Tool(API):

    def __init__(self):
        super(Tool, self).__init__()

    def find_tool_by_name(self, image):
        response_data = self.call('/tool/load?image=%s' % image, None)
        if 'payload' in response_data:
            return response_data['payload']
        if 'message' in response_data:
            raise RuntimeError(response_data['message'])
        else:
            raise RuntimeError("Failed to load tool by name %s" % image)

    def load_settings(self, tool_id, version):
        response_data = self.call('/tool/%d/settings?version=%s' % (tool_id, version), None)
        return response_data['payload'] if 'payload' in response_data else None

    def load_tags(self, tool_id):
        response_data = self.call('/tool/%d/tags' % tool_id, None)
        if 'payload' in response_data:
            return response_data['payload'] or []
        if 'message' in response_data:
            raise RuntimeError(response_data['message'])
        else:
            return []

    def load_tool(self, registry, image):
        response_data = self.call('/tool/load?registry=%s&image=%s' % (quote(registry), quote(image)), None)
        if 'payload' in response_data:
            return response_data['payload']
        if 'message' in response_data:
            raise RuntimeError(response_data['message'])
        else:
            raise RuntimeError('Failed to load tool %s' % image)

    def load_attributes(self, tool_id):
        response_data = self.call('/tool/%d/attributes' % tool_id, None)
        if 'payload' in response_data:
            return response_data['payload'] or {}
        if 'message' in response_data:
            raise RuntimeError(response_data['message'])
        else:
            return {}

    def delete_version(self, registry, image, version, mode):
        url = '/tool/delete?registry=%s&image=%s&version=%s&mode=%s' \
              % (quote(registry), quote(image), quote(version), quote(mode))
        response_data = self.call(url, None, http_method='DELETE')
        if 'payload' in response_data:
            return response_data['payload']
        if 'message' in response_data:
            raise RuntimeError(response_data['message'])
        else:
            raise RuntimeError('Failed to delete version %s of tool %s' % (version, image))

    def load_vulnerabilities(self, registry, group, tool):
        tool_path = group + '/' + tool
        url = '/tool/scan?registry=%s&tool=%s' % (quote(registry), quote(tool_path))
        return self._load_tool_scan(url)

    def load_tool_scan(self, tool_path):
        url = '/tool/scan?tool=%s' % quote(tool_path)
        return self._load_tool_scan(url)

    def _load_tool_scan(self, url):
        response_data = self.call(url, None)
        if 'payload' in response_data:
            return ToolScanResultsModel.load(response_data['payload'])
        if 'message' in response_data:
            raise RuntimeError(response_data['message'])
        else:
            return ToolScanResultsModel.load({})
