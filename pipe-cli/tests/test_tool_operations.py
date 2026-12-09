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

from contextlib import contextmanager
from types import SimpleNamespace
from unittest.mock import patch

import click
import pytest

from src.utilities import tool_operations
from src.utilities.tool_operations import ToolOperations


def test_view_version_shows_the_size_in_whole_megabytes(capsys):
    tool = SimpleNamespace(id=1, image='library/tool')
    registry = SimpleNamespace(path='registry:443')
    with patch.object(tool_operations.DockerRegistry, 'load_tree', return_value=[]), \
            patch.object(ToolOperations, 'find_registry', return_value=registry), \
            patch.object(ToolOperations, 'find_tool_group', return_value=SimpleNamespace()), \
            patch.object(ToolOperations, 'find_tool', return_value=tool), \
            patch.object(tool_operations, 'Tool') as tool_api:
        tool_api.return_value.load_tags.return_value = ['latest']
        tool_api.return_value.load_settings.return_value = [{'size': 5 * tool_operations.MB + 1}]
        tool_api.return_value.load_vulnerabilities.return_value = None
        ToolOperations.view_version('library', 'tool', 'latest')

    size_rows = [line for line in capsys.readouterr().out.splitlines() if 'Size:' in line]
    assert len(size_rows) == 1
    assert '5 MB' in size_rows[0]
    assert '5.0' not in size_rows[0]


@contextmanager
def _viewed_tool(tags):
    tool = SimpleNamespace(id=1, image='library/tool', owner='owner', created='2026-12-09',
                           short_description='description')
    with patch.object(tool_operations.DockerRegistry, 'load_tree', return_value=[]), \
            patch.object(ToolOperations, 'find_registry', return_value=SimpleNamespace()), \
            patch.object(ToolOperations, 'find_tool_group', return_value=SimpleNamespace()), \
            patch.object(ToolOperations, 'find_tool', return_value=tool), \
            patch.object(tool_operations, 'Tool') as tool_api:
        tool_api.return_value.load_tags.return_value = tags
        yield


def test_view_tool_lists_the_versions(capsys):
    with _viewed_tool(['latest', '1.0']):
        ToolOperations.view_tool('library', 'tool')

    out = capsys.readouterr().out
    assert 'Versions:' in out
    assert '1.0' in out
    assert 'No versions found.' not in out


@pytest.mark.parametrize('tags', [[], None])
def test_view_tool_reports_a_tool_without_versions(capsys, tags):
    with _viewed_tool(tags):
        ToolOperations.view_tool('library', 'tool')

    out = capsys.readouterr().out
    assert 'No versions found.' in out
    assert 'Versions:' not in out


def test_view_version_shows_the_digest(capsys):
    with _view_version_context(settings=[{'size': 1, 'digest': 'sha256:abc'}]):
        ToolOperations.view_version('library', 'tool', 'latest')

    digest_rows = [line for line in capsys.readouterr().out.splitlines() if 'Digest:' in line]
    assert len(digest_rows) == 1
    assert 'sha256:abc' in digest_rows[0]


ATTRIBUTES = {'versions': [
    {'version': 'latest', 'attributes': {'digest': 'sha256:shared'}},
    {'version': '1.0', 'attributes': {'digest': 'sha256:shared'}},
    {'version': '0.9', 'attributes': {'digest': 'sha256:other'}},
    {'version': 'unknown', 'attributes': None}
]}


def test_tag_deletion_deletes_only_the_selected_tag(capsys):
    with _delete_version_context(ATTRIBUTES) as tool_api:
        ToolOperations.delete_version('library', 'tool', '1.0', mode='tag', yes=True)

    tool_api.return_value.delete_version.assert_called_once_with('registry:443', 'library/tool', '1.0', 'TAG')
    output = capsys.readouterr().out
    assert 'Versions sharing the image of version 1.0: latest' in output
    assert 'Version 1.0 of tool tool is deleted' in output


def test_digest_deletion_names_the_sharing_tags_in_the_confirmation():
    with _delete_version_context(ATTRIBUTES) as tool_api, \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '1.0', mode='digest', yes=False)

    prompt = confirm.call_args[0][0]
    assert 'image of version 1.0' in prompt
    assert 'Versions latest will be deleted as well' in prompt
    tool_api.return_value.delete_version.assert_called_once_with('registry:443', 'library/tool', '1.0', 'DIGEST')


def test_tag_deletion_asks_for_confirmation_unless_skipped():
    with _delete_version_context(ATTRIBUTES), \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '0.9', mode='tag', yes=False)
    assert 'Other versions and the image are kept' in confirm.call_args[0][0]

    with _delete_version_context(ATTRIBUTES), \
            patch.object(tool_operations.click, 'confirm') as confirm:
        ToolOperations.delete_version('library', 'tool', '0.9', mode='tag', yes=True)
    confirm.assert_not_called()


def test_aborted_confirmation_deletes_nothing():
    with _delete_version_context(ATTRIBUTES) as tool_api, \
            patch.object(tool_operations.click, 'confirm', side_effect=click.Abort()), \
            pytest.raises(click.Abort):
        ToolOperations.delete_version('library', 'tool', '1.0', mode='digest', yes=False)
    tool_api.return_value.delete_version.assert_not_called()


def test_version_without_digest_shares_nothing():
    assert ToolOperations.find_versions_sharing_digest({'a': None, 'b': None}, 'a') == []


def test_only_version_of_the_tool_cannot_be_deleted():
    attributes = {'versions': [{'version': 'latest', 'attributes': {'digest': 'sha256:shared'}}]}
    with _delete_version_context(attributes) as tool_api, pytest.raises(SystemExit):
        ToolOperations.delete_version('library', 'tool', 'latest', mode='tag', yes=True)
    tool_api.return_value.delete_version.assert_not_called()


def test_digest_deletion_of_every_version_is_refused():
    attributes = {'versions': [
        {'version': 'latest', 'attributes': {'digest': 'sha256:shared'}},
        {'version': '1.0', 'attributes': {'digest': 'sha256:shared'}}
    ]}
    with _delete_version_context(attributes) as tool_api, pytest.raises(SystemExit):
        ToolOperations.delete_version('library', 'tool', '1.0', mode='digest', yes=True)
    tool_api.return_value.delete_version.assert_not_called()

    with _delete_version_context(attributes) as tool_api:
        ToolOperations.delete_version('library', 'tool', '1.0', mode='tag', yes=True)
    tool_api.return_value.delete_version.assert_called_once()


def test_missing_version_cannot_be_deleted():
    with _delete_version_context(ATTRIBUTES) as tool_api, pytest.raises(SystemExit):
        ToolOperations.delete_version('library', 'tool', '2.0', mode='tag', yes=True)
    tool_api.return_value.delete_version.assert_not_called()


@contextmanager
def _view_version_context(settings):
    with _tool_context() as tool_api:
        tool_api.return_value.load_tags.return_value = ['latest']
        tool_api.return_value.load_settings.return_value = settings
        tool_api.return_value.load_vulnerabilities.return_value = None
        yield tool_api


@contextmanager
def _delete_version_context(attributes):
    with _tool_context() as tool_api:
        tool_api.return_value.load_attributes.return_value = attributes
        yield tool_api


@contextmanager
def _tool_context():
    tool = SimpleNamespace(id=1, image='library/tool')
    registry = SimpleNamespace(path='registry:443')
    with patch.object(tool_operations.DockerRegistry, 'load_tree', return_value=[]), \
            patch.object(ToolOperations, 'find_registry', return_value=registry), \
            patch.object(ToolOperations, 'find_tool_group', return_value=SimpleNamespace()), \
            patch.object(ToolOperations, 'find_tool', return_value=tool), \
            patch.object(tool_operations, 'Tool') as tool_api:
        yield tool_api
