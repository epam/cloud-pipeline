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

# Covers workflows/pipe-common/shell/sync_to_storage: the sync spec it keeps, and the pipe commands one sync
# cycle of its daemon runs. The paths the script keeps its state in are temporary ones, and pipe is a stub,
# which records its calls and the --file-list it is given.
# The stop flag file is created before the daemon starts, so the daemon runs one cycle and exits.

import os
import subprocess
import time

import pytest

SYNC_TO_STORAGE = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'shell',
                               'sync_to_storage')

PIPE_STUB = '''#!/bin/bash
printf '%s\\n' "pipe $*" >> "$CALLS"
_previous=
for _arg in "$@"; do
    if [ "$_previous" == "--file-list" ]; then
        cat "$_arg" >> "$FILE_LISTS"
    fi
    _previous="$_arg"
done
'''

BUCKET = 's3://bucket'


@pytest.fixture
def sync(tmpdir):
    stubs = tmpdir.mkdir('stubs')
    pipe = stubs.join('pipe')
    pipe.write(PIPE_STUB)
    pipe.chmod(0o755)
    state = tmpdir.mkdir('state')
    env = dict(os.environ,
               PATH='{}:{}'.format(str(stubs), os.environ['PATH']),
               RUN_ID='42',
               CALLS=str(tmpdir.join('calls')),
               FILE_LISTS=str(tmpdir.join('file_lists')),
               CP_SYNC_TO_STORAGE_SPEC=str(state.join('sync_to_storage.list')),
               CP_SYNC_TO_STORAGE_REMOVE_SPEC=str(state.join('sync_to_storage_remove.list')),
               CP_SYNC_TO_STORAGE_PID_FILE=str(state.join('sync_to_storage.pid')),
               CP_SYNC_TO_STORAGE_STOP_FLAG_FILE=str(state.join('sync_to_storage.stop')),
               CP_SYNC_TO_STORAGE_LOGFILE=str(state.join('sync_to_storage.log')),
               CP_SYNC_TO_STORAGE_TIMEOUT_SEC='1')
    env.pop('CP_SYNC_TO_STORAGE_DESTINATION', None)
    env.pop('CP_SYNC_TO_STORAGE_BATCH_MODE', None)
    env.pop('CP_SYNC_TO_STORAGE_THREADS', None)
    return Sync(tmpdir, env)


class Sync(object):

    def __init__(self, tmpdir, env):
        self.tmpdir = tmpdir
        self.env = env

    def file(self, path, content='data'):
        local = self.tmpdir.join('work', path)
        local.dirpath().ensure(dir=True)
        local.write(content)
        return str(local)

    def run(self, *args, **env):
        return subprocess.run(['bash', SYNC_TO_STORAGE] + list(args), env=dict(self.env, **env),
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)

    def cycle(self, **env):
        # One sync cycle: the daemon sees the stop flag, syncs once and exits
        open(self.env['CP_SYNC_TO_STORAGE_STOP_FLAG_FILE'], 'w').close()
        assert self.run('start', **env).returncode == 0
        with open(self.env['CP_SYNC_TO_STORAGE_PID_FILE']) as pid_file:
            pid = int(pid_file.read().strip())
        deadline = time.time() + 30
        while os.path.exists('/proc/{}'.format(pid)) and time.time() < deadline:
            time.sleep(0.1)
        assert not os.path.exists('/proc/{}'.format(pid)), self.log()

    def calls(self):
        return self._lines(self.env['CALLS'])

    def file_list(self):
        return [line.split('\t') for line in self._lines(self.env['FILE_LISTS'])]

    def spec(self):
        return self._lines(self.env['CP_SYNC_TO_STORAGE_SPEC'])

    def log(self):
        return '\n'.join(self._lines(self.env['CP_SYNC_TO_STORAGE_LOGFILE']))

    @staticmethod
    def _lines(path):
        if not os.path.exists(path):
            return []
        with open(path) as f:
            return [line.rstrip('\n') for line in f if line.strip()]


def _batch_destinations(sync):
    # The key pipe writes each file to: the destination of the command, '/', and the third column
    calls = sync.calls()
    assert len(calls) == 1, calls
    args = calls[0].split()
    assert args[:5] == ['pipe', 'storage', 'cp', '-f', '-r']
    assert args[5] == '/'
    destination = args[6]
    assert destination.endswith('/'), destination
    return {source: destination + relative for source, size, relative in sync.file_list()}


def test_add_keeps_one_entry_per_location(sync):
    source = sync.file('a.txt')

    sync.run('add', source, BUCKET + '/a.txt')
    sync.run('add', source, BUCKET + '/a.txt')

    assert sync.spec() == ['{} {}/a.txt'.format(source, BUCKET)]


def test_add_needs_a_destination(sync):
    result = sync.run('add', sync.file('a.txt'))

    assert result.returncode == 1
    assert 'CP_SYNC_TO_STORAGE_DESTINATION' in result.stdout
    assert sync.spec() == []


def test_copies_each_file_with_its_own_command(sync):
    first = sync.file('a.txt')
    second = sync.file('b.txt')
    sync.run('add', first, BUCKET + '/runs/42/a.txt')
    sync.run('add', second, BUCKET + '/runs/42/b.txt')

    sync.cycle()

    assert sync.calls() == [
        'pipe storage cp -f {} {}/runs/42/a.txt -q'.format(first, BUCKET),
        'pipe storage cp -f {} {}/runs/42/b.txt -q'.format(second, BUCKET),
    ]


def test_batch_mode_copies_the_files_of_one_task_to_their_destinations(sync):
    # The destinations share '.../1a2b/.command.' - a prefix that ends in the middle of a file name
    task = BUCKET + '/runs/42/nf/3f/1a2b'
    sources = {sync.file('3f/1a2b/.command.' + name): task + '/.command.' + name for name in ('out', 'err', 'sh')}
    for source, destination in sources.items():
        sync.run('add', source, destination)

    sync.cycle(CP_SYNC_TO_STORAGE_BATCH_MODE='1')

    assert _batch_destinations(sync) == {source.lstrip('/'): destination for source, destination in sources.items()}


def test_batch_mode_copies_the_files_of_tasks_whose_hashes_share_a_prefix(sync):
    # The destinations share '.../nf/3' - a prefix that ends in the middle of a folder name
    sources = {sync.file('3f/1a2b/.command.out'): BUCKET + '/runs/42/nf/3f/1a2b/.command.out',
               sync.file('3a/9c8d/.command.out'): BUCKET + '/runs/42/nf/3a/9c8d/.command.out'}
    for source, destination in sources.items():
        sync.run('add', source, destination)

    sync.cycle(CP_SYNC_TO_STORAGE_BATCH_MODE='1')

    assert _batch_destinations(sync) == {source.lstrip('/'): destination for source, destination in sources.items()}


def test_batch_mode_passes_the_file_sizes_and_threads(sync):
    first = sync.file('a.txt', content='12345')
    second = sync.file('b.txt', content='123')
    sync.run('add', first, BUCKET + '/runs/42/a.txt')
    sync.run('add', second, BUCKET + '/runs/42/b.txt')

    sync.cycle(CP_SYNC_TO_STORAGE_BATCH_MODE='1', CP_SYNC_TO_STORAGE_THREADS='4')

    assert sync.calls()[0].endswith('-q --threads 4')
    assert [[path, size] for path, size, _ in sync.file_list()] == [[first.lstrip('/'), '5'],
                                                                    [second.lstrip('/'), '3']]


def test_batch_mode_is_not_used_for_a_folder(sync):
    folder = os.path.dirname(sync.file('folder/a.txt'))
    source = sync.file('b.txt')
    sync.run('add', folder, BUCKET + '/runs/42/folder')
    sync.run('add', source, BUCKET + '/runs/42/b.txt')

    sync.cycle(CP_SYNC_TO_STORAGE_BATCH_MODE='1')

    assert sync.calls() == [
        'pipe storage cp -f {} {}/runs/42/folder -r -q'.format(folder, BUCKET),
        'pipe storage cp -f {} {}/runs/42/b.txt -q'.format(source, BUCKET),
    ]


def test_removed_entries_are_synced_once_more_and_dropped(sync):
    # A finished task is removed from the spec - after the cycle that uploads its final files
    finished = sync.file('finished.txt')
    running = sync.file('running.txt')
    sync.run('add', finished, BUCKET + '/runs/42/finished.txt')
    sync.run('add', running, BUCKET + '/runs/42/running.txt')
    sync.run('remove', finished)

    sync.cycle()

    assert len(sync.calls()) == 2
    assert sync.spec() == ['{} {}/runs/42/running.txt'.format(running, BUCKET)]


def test_batch_mode_skips_a_removed_file(sync):
    kept = sync.file('a.txt', content='12345')
    removed = sync.file('b.txt')
    sync.run('add', kept, BUCKET + '/runs/42/a.txt')
    sync.run('add', removed, BUCKET + '/runs/42/b.txt')
    os.remove(removed)

    sync.cycle(CP_SYNC_TO_STORAGE_BATCH_MODE='1')

    assert sync.file_list() == [[kept.lstrip('/'), '5', 'a.txt']]


def test_batch_mode_runs_no_command_if_no_file_exists(sync):
    first = sync.file('a.txt')
    second = sync.file('b.txt')
    sync.run('add', first, BUCKET + '/runs/42/a.txt')
    sync.run('add', second, BUCKET + '/runs/42/b.txt')
    os.remove(first)
    os.remove(second)

    sync.cycle(CP_SYNC_TO_STORAGE_BATCH_MODE='1')

    assert sync.calls() == []
