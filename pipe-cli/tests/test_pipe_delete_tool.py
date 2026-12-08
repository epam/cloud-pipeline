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

import os
from mock import ANY, patch

import pytest
from click.testing import CliRunner

import pipe
from pipe import cli


@pytest.fixture(autouse=True)
def api_config():
    with patch.dict(os.environ, {'API': 'https://pipeline-cloud/pipeline/restapi/', 'API_TOKEN': 'token'}):
        yield


@pytest.mark.parametrize('args,expected', [
    (['registry:443/library/tool:1.0'], ('library', 'tool', '1.0', 'registry:443')),
    (['-g', 'library', '-t', 'tool', '-v', '1.0'], ('library', 'tool', '1.0', None)),
    (['-r', 'registry:443', '-g', 'library', '-t', 'tool', '-v', '1.0'], ('library', 'tool', '1.0', 'registry:443')),
    (['-t', 'registry:443/library/tool:1.0'], ('library', 'tool', '1.0', 'registry:443')),
])
def test_delete_tool_deletes_a_tag_by_default(args, expected):
    with patch.object(pipe.ToolOperations, 'delete_version') as delete_version:
        result = CliRunner().invoke(cli, ['delete-tool'] + args)

    assert result.exit_code == 0, result.output
    delete_version.assert_called_once_with(*(expected + (ANY,)), mode='tag', yes=False)


def test_delete_tool_passes_the_mode_and_the_confirmation_flag():
    with patch.object(pipe.ToolOperations, 'delete_version') as delete_version:
        result = CliRunner().invoke(cli, ['delete-tool', 'registry:443/library/tool:1.0', '--mode', 'digest', '-y'])

    assert result.exit_code == 0, result.output
    delete_version.assert_called_once_with('library', 'tool', '1.0', 'registry:443', ANY,
                                           mode='digest', yes=True)


@pytest.mark.parametrize('args', [
    ['registry:443/library/tool'],
    ['-g', 'library', '-t', 'tool'],
    ['-t', 'tool', '-v', '1.0'],
    ['registry:443/library/tool:1.0', '-v', '1.0'],
    ['registry:443/library/tool:1.0', '--mode', 'image'],
])
def test_delete_tool_requires_a_full_tool_version(args):
    with patch.object(pipe.ToolOperations, 'delete_version') as delete_version:
        result = CliRunner().invoke(cli, ['delete-tool'] + args)

    assert result.exit_code != 0
    delete_version.assert_not_called()
