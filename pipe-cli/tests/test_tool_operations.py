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

import json
from contextlib import contextmanager

import click
import pytest
from mock import Mock, patch

from src.utilities import tool_operations
from src.utilities.printing.tool import create_tool_print_service
from src.utilities.tool_operations import ToolOperations

ATTRIBUTES = {'versions': [
    {'version': 'latest', 'attributes': {'digest': 'sha256:shared'}},
    {'version': '1.0', 'attributes': {'digest': 'sha256:shared'}},
    {'version': '0.9', 'attributes': {'digest': 'sha256:other'}},
    {'version': 'unknown', 'attributes': None}
]}

TABLE = create_tool_print_service(None)


def test_tag_deletion_deletes_only_the_selected_tag(capsys):
    with _delete_version_context(ATTRIBUTES) as tool_api:
        ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='tag', yes=True)

    tool_api.return_value.delete_version.assert_called_once_with('registry:443', 'library/tool', '1.0', 'TAG')
    output = capsys.readouterr()[0]
    assert 'Versions sharing the image of version 1.0: latest' in output
    assert 'Version 1.0 of tool tool is deleted' in output


def test_digest_deletion_names_the_sharing_tags_in_the_confirmation():
    with _delete_version_context(ATTRIBUTES) as tool_api, \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='digest', yes=False)

    prompt = confirm.call_args[0][0]
    assert 'image of version 1.0' in prompt
    assert 'Versions latest will be deleted as well' in prompt
    tool_api.return_value.delete_version.assert_called_once_with('registry:443', 'library/tool', '1.0', 'DIGEST')


def test_tag_deletion_asks_for_confirmation_unless_skipped():
    with _delete_version_context(ATTRIBUTES), \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '0.9', None, TABLE, mode='tag', yes=False)
    assert 'Other versions and the image are kept' in confirm.call_args[0][0]

    with _delete_version_context(ATTRIBUTES), \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '0.9', None, TABLE, mode='tag', yes=True)
    assert not confirm.called


def test_aborted_confirmation_deletes_nothing():
    with _delete_version_context(ATTRIBUTES) as tool_api, \
            patch.object(tool_operations.click, 'confirm', side_effect=click.Abort()):
        with pytest.raises(click.Abort):
            ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='digest', yes=False)
    assert not tool_api.return_value.delete_version.called


def test_digest_deletion_warns_about_the_default_version_of_the_same_image(capsys):
    with _delete_version_context(ATTRIBUTES, default_version='latest'), \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='digest', yes=False)

    assert 'The default version latest of the tool is deleted' in confirm.call_args[0][0]
    assert 'The tool has no default version any longer' in capsys.readouterr()[0]


def test_tag_deletion_keeps_the_default_version_of_the_same_image(capsys):
    with _delete_version_context(ATTRIBUTES, default_version='latest'), \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='tag', yes=False)

    assert 'default version' not in confirm.call_args[0][0]
    assert 'no default version' not in capsys.readouterr()[0]


def test_tag_deletion_of_the_default_version_warns_about_it():
    with _delete_version_context(ATTRIBUTES, default_version='1.0'), \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='tag', yes=False)

    assert 'The default version 1.0 of the tool is deleted' in confirm.call_args[0][0]


def test_version_without_digest_shares_nothing():
    assert ToolOperations.find_versions_sharing_digest({'a': None, 'b': None}, 'a') == []


def test_only_version_of_the_tool_cannot_be_deleted():
    attributes = {'versions': [{'version': 'latest', 'attributes': {'digest': 'sha256:shared'}}]}
    with _delete_version_context(attributes) as tool_api:
        with pytest.raises(SystemExit):
            ToolOperations.delete_version('library', 'tool', 'latest', None, TABLE, mode='tag', yes=True)
    assert not tool_api.return_value.delete_version.called


def test_digest_deletion_of_every_version_is_refused():
    attributes = {'versions': [
        {'version': 'latest', 'attributes': {'digest': 'sha256:shared'}},
        {'version': '1.0', 'attributes': {'digest': 'sha256:shared'}}
    ]}
    with _delete_version_context(attributes) as tool_api:
        with pytest.raises(SystemExit):
            ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='digest', yes=True)
    assert not tool_api.return_value.delete_version.called

    with _delete_version_context(attributes) as tool_api:
        ToolOperations.delete_version('library', 'tool', '1.0', None, TABLE, mode='tag', yes=True)
    assert tool_api.return_value.delete_version.call_count == 1


def test_missing_version_cannot_be_deleted():
    with _delete_version_context(ATTRIBUTES) as tool_api:
        with pytest.raises(SystemExit):
            ToolOperations.delete_version('library', 'tool', '2.0', None, TABLE, mode='tag', yes=True)
    assert not tool_api.return_value.delete_version.called


def test_view_version_shows_the_digest(capsys):
    with _view_version_context(settings=[{'size': 1, 'digest': 'sha256:abc'}]):
        ToolOperations.view_version('library', 'tool', 'latest', None, TABLE)

    digest_rows = [line for line in capsys.readouterr()[0].splitlines() if 'Digest:' in line]
    assert len(digest_rows) == 1
    assert 'sha256:abc' in digest_rows[0]


def test_view_version_in_json_has_the_digest(capsys):
    with _view_version_context(settings=[{'size': 1, 'digest': 'sha256:abc'}]):
        ToolOperations.view_version('library', 'tool', 'latest', None, create_tool_print_service('json'))

    assert json.loads(capsys.readouterr()[0])['digest'] == 'sha256:abc'


@contextmanager
def _view_version_context(settings):
    with _tool_context() as tool_api:
        tool_api.return_value.load_tags.return_value = ['latest']
        tool_api.return_value.load_settings.return_value = settings
        tool_api.return_value.load_vulnerabilities.return_value = None
        yield tool_api


@contextmanager
def _delete_version_context(attributes, default_version=None):
    with _tool_context() as tool_api:
        tool_api.return_value.load_attributes.return_value = attributes
        tool_api.return_value.load_tool.return_value = {'id': 1, 'defaultVersion': default_version}
        yield tool_api


@contextmanager
def _tool_context():
    tool = Mock(id=1, image='library/tool')
    registry = Mock(path='registry:443')
    with patch.object(tool_operations.DockerRegistry, 'load_tree', return_value=[]), \
            patch.object(ToolOperations, 'find_registry', return_value=registry), \
            patch.object(ToolOperations, 'find_tool_group', return_value=Mock()), \
            patch.object(ToolOperations, 'find_tool', return_value=tool), \
            patch.object(tool_operations, 'Tool') as tool_api:
        yield tool_api
