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

"""
Tests of loading the versions (tags) of a tool.

The API skips an empty property of a response, so for a tool without versions it sends no payload at all.
"""

import pytest

try:
    from unittest.mock import MagicMock, patch
except ImportError:
    from mock import MagicMock, patch

from pipeline.api import api as api_module
from pipeline.api.api import PipelineAPI
from pipeline.api.token import StaticToken

API_URL = 'https://api.example.com/pipeline/restapi/'
TOOL_ID = 1


def _api():
    return PipelineAPI(api_url=API_URL, log_dir='/tmp', attempts=1, timeout=0, token=StaticToken('token'))


def _response(body):
    response = MagicMock()
    response.status_code = 200
    response.json.return_value = body
    return response


def test_loads_the_versions_of_a_tool():
    with patch.object(api_module.requests, 'get',
                      return_value=_response({'status': 'OK', 'payload': ['latest', '1.0']})) as get:
        versions = _api().load_tool_versions(TOOL_ID)

    assert versions == ['latest', '1.0']
    assert get.call_args[0][0] == API_URL + 'tool/1/tags'


def test_loads_no_versions_of_a_tool_without_versions():
    with patch.object(api_module.requests, 'get', return_value=_response({'status': 'OK'})):
        assert _api().load_tool_versions(TOOL_ID) == []


def test_fails_to_load_the_versions_if_the_api_fails():
    with patch.object(api_module.requests, 'get',
                      return_value=_response({'status': 'ERROR', 'message': 'Registry is not available'})):
        with pytest.raises(RuntimeError, match='Registry is not available'):
            _api().load_tool_versions(TOOL_ID)
