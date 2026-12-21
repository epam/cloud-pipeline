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

"""
Tests of the engine task events method: the endpoint it calls and the body it sends.

No HTTP happens - `_request` is replaced. The caller is `nf-weblog-handler` of the `nextflow` tool
image, which batches the Nextflow weblog events of a run and sends them with this method.
"""

import pytest
from mock import Mock

from pipeline.api.api import PipelineAPI
from pipeline.api.token import StaticToken


def _api():
    api = PipelineAPI(api_url='https://api.example.com/pipeline/restapi', log_dir='/tmp',
                      token=StaticToken('token'))
    api._request = Mock(return_value=2)
    return api


def test_posts_the_events_of_a_run():
    api = _api()
    events = [{'engineType': 'NEXTFLOW', 'taskId': '1', 'status': 'RUNNING'},
              {'engineType': 'NEXTFLOW', 'taskId': '2', 'status': 'COMPLETED'}]

    stored = api.log_pipeline_run_engine_task_events(42, events)

    api._request.assert_called_once_with(endpoint='/run/42/engine/tasks', http_method='post', data=events)
    assert stored == 2


def test_a_failed_request_names_the_run():
    api = _api()
    api._request.side_effect = RuntimeError('API responded with http status 500.')

    with pytest.raises(RuntimeError) as error:
        api.log_pipeline_run_engine_task_events(42, [])

    assert "run ID '42'" in str(error.value)
    assert 'http status 500' in str(error.value)
