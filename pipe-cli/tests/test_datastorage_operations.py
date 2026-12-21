# -*- coding: utf-8 -*-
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

import io
import os

from src.utilities.datastorage_operations import DataStorageOperations

SOURCE_PATH = u'/data/source'
TEXT_TYPE = type(u'')


def _read_file_list(tmpdir, content):
    file_list_path = str(tmpdir.join('files.list'))
    with io.open(file_list_path, 'wb') as file_list:
        file_list.write(content)
    return list(DataStorageOperations._DataStorageOperations__get_file_to_copy(file_list_path, SOURCE_PATH))


def test_file_list_yields_text_paths_and_sizes(tmpdir):
    # <path>\t<size> lines, as the InputData and OutputData steps of a run write them (an integer size).
    # A float size, and a size over 4 GiB, are accepted as well.
    items = _read_file_list(tmpdir, b'a.txt\t5\nsub/b.txt\t12.0\nbig.bin\t5368709120\n')

    assert items == [
        ('File', os.path.join(SOURCE_PATH, u'a.txt'), u'a.txt', 5),
        ('File', os.path.join(SOURCE_PATH, u'sub/b.txt'), u'sub/b.txt', 12),
        ('File', os.path.join(SOURCE_PATH, u'big.bin'), u'big.bin', 5368709120),
    ]
    assert all(isinstance(item[1], TEXT_TYPE) and isinstance(item[2], TEXT_TYPE) for item in items)


def test_file_list_reads_utf8_paths_with_crlf_line_ends(tmpdir):
    items = _read_file_list(tmpdir, u'данные/файл.txt\t3\r\n'.encode('utf-8'))

    assert items == [
        ('File', os.path.join(SOURCE_PATH, u'данные/файл.txt'), u'данные/файл.txt', 3),
    ]


def test_file_list_drops_the_utf8_bom(tmpdir):
    # Windows PowerShell 5.1 and older Notepad save UTF-8 with a BOM at the start of the file.
    items = _read_file_list(tmpdir, b'\xef\xbb\xbfa.txt\t5\r\nb.txt\t3\r\n')

    assert items == [
        ('File', os.path.join(SOURCE_PATH, u'a.txt'), u'a.txt', 5),
        ('File', os.path.join(SOURCE_PATH, u'b.txt'), u'b.txt', 3),
    ]


def test_file_list_skips_blank_lines(tmpdir):
    items = _read_file_list(tmpdir, b'\na.txt\t5\n\n  \t \nb.txt\t3\n\n')

    assert items == [
        ('File', os.path.join(SOURCE_PATH, u'a.txt'), u'a.txt', 5),
        ('File', os.path.join(SOURCE_PATH, u'b.txt'), u'b.txt', 3),
    ]


def test_mvtodir_moves_a_storage_to_the_root_folder():
    from unittest.mock import patch
    from src.utilities import datastorage_operations

    with patch.object(datastorage_operations.Folder, 'load') as load, \
            patch.object(datastorage_operations.DataStorage, 'mvtodir') as mvtodir:
        DataStorageOperations.mvtodir('storage', '/')

    load.assert_not_called()
    mvtodir.assert_called_once_with('storage', None)


def test_mvtodir_moves_a_storage_to_a_folder_by_path():
    from types import SimpleNamespace
    from unittest.mock import patch
    from src.utilities import datastorage_operations

    with patch.object(datastorage_operations.Folder, 'load', return_value=SimpleNamespace(id=7)) as load, \
            patch.object(datastorage_operations.DataStorage, 'mvtodir') as mvtodir:
        DataStorageOperations.mvtodir('storage', 'parent/child')

    load.assert_called_once_with('parent/child')
    mvtodir.assert_called_once_with('storage', 7)


def _transfer_returns(module_path):
    import ast
    with open(module_path) as module_file:
        tree = ast.parse(module_file.read())
    for cls in (node for node in tree.body if isinstance(node, ast.ClassDef)):
        for method in (node for node in cls.body if isinstance(node, ast.FunctionDef) and node.name == 'transfer'):
            for node in ast.walk(method):
                if isinstance(node, ast.Return) and node.value is not None:
                    yield cls.name


def test_transfer_managers_return_nothing():
    # A returned transfer result makes the CLI save the object tags with the batch tag API of the platform,
    # which this version of the API does not have
    storage_dir = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'src', 'utilities',
                               'storage')
    for module in ['s3.py', 'gs.py', 'azure.py', 'local.py']:
        assert list(_transfer_returns(os.path.join(storage_dir, module))) == [], module


def test_transfer_makes_no_tag_api_calls():
    from types import SimpleNamespace
    from unittest.mock import MagicMock, patch
    from src.utilities import datastorage_operations

    manager = MagicMock()
    manager.transfer.return_value = None
    destination = MagicMock()
    destination.is_local.return_value = False
    transfer_params = SimpleNamespace(manager=manager, source_wrapper=MagicMock(), destination_wrapper=destination,
                                      clean=True, quiet=True, tags=(), io_threads=None)
    items = [('File', '/data/file%d' % i, 'file%d' % i, 1) for i in range(150)]

    with patch.object(datastorage_operations, 'DataStorage') as data_storage:
        DataStorageOperations._transfer_items(items, transfer_params)

    assert manager.transfer.call_count == 150
    assert data_storage.mock_calls == []


def test_file_list_third_column_sets_the_destination_path(tmpdir):
    # <path>\t<size>\t<destination_path> lines, as the batch mode of sync_to_storage writes them.
    items = _read_file_list(tmpdir, b'a.txt\t5\tdest/a.txt\nb.txt\t3\n')

    assert items == [
        ('File', os.path.join(SOURCE_PATH, u'a.txt'), u'a.txt', 5, None, u'dest/a.txt'),
        ('File', os.path.join(SOURCE_PATH, u'b.txt'), u'b.txt', 3),
    ]


def _transfer_params(manager):
    from types import SimpleNamespace
    from unittest.mock import MagicMock

    destination = MagicMock()
    destination.is_local.return_value = True
    return SimpleNamespace(manager=manager, source_wrapper=MagicMock(), destination_wrapper=destination,
                           clean=False, quiet=True, tags=(), io_threads=None)


def test_transfer_uses_the_destination_path_of_the_item():
    from unittest.mock import MagicMock

    manager = MagicMock()
    manager.transfer.return_value = None
    items = [('File', '/data/a.txt', 'a.txt', 5, None, 'dest/a.txt'), ('File', '/data/b.txt', 'b.txt', 3)]

    DataStorageOperations._transfer_items(items, _transfer_params(manager))

    relative_paths = [call.kwargs['relative_path'] for call in manager.transfer.call_args_list]
    assert relative_paths == ['dest/a.txt', 'b.txt']


def test_unsafe_chars_processing_keeps_the_destination_path():
    from src.utilities.datastorage_operations import AllowedUnsafeCharsValues

    item = ('File', u'/data/файл.txt', u'файл.txt', 5, None, u'dest/file.txt')

    processed = DataStorageOperations._process_unsafe_chars(item, True, AllowedUnsafeCharsValues.REPLACE, u'_')

    assert processed[0] == 'File'
    assert processed[2] != u'файл.txt'
    assert processed[4:] == (None, u'dest/file.txt')


def test_filter_checks_the_destination_path_of_the_item():
    from unittest.mock import MagicMock
    from src.utilities.datastorage_operations import AllowedUnsafeCharsValues, EmptyFilesValues

    manager = MagicMock()
    source = MagicMock()
    source.is_local.return_value = False
    source.is_file.return_value = False
    source.path_with_trailing_separator.return_value = '/'
    source.path_separator = '/'
    items = [('File', '/data/a.txt', 'a.txt', 5, None, 'dest/a.txt'), ('File', '/data/b.txt', 'b.txt', 3)]

    filtered = DataStorageOperations._filter_items(items, manager, source, MagicMock(), os.R_OK,
                                                   include=[], exclude=[], force=True, quiet=True,
                                                   skip_existing=False, verify_destination=False,
                                                   unsafe_chars=AllowedUnsafeCharsValues.ALLOW,
                                                   unsafe_chars_replacement=None,
                                                   empty_files=EmptyFilesValues.ALLOW)

    assert filtered == items
    destination_paths = [call.args[1] for call in manager.get_destination_key.call_args_list]
    assert destination_paths == ['dest/a.txt', 'b.txt']
