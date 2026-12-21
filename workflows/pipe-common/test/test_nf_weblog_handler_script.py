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

# Covers deploy/docker/cp-tools/base/nextflow/nf-weblog-handler/nf-weblog-handler.sh: the wait for the task files
# of a finished Nextflow run (--wait-runtime-data), and the restart of the task file sync (--enable-runtime-data -f).
# Runs the script with bash. sync_to_storage, curl, ps and the pipe_log_* commands are stubs, which record
# their calls; sync_to_storage count answers STUB_SYNC_COUNT, and curl answers the preference of the sync.

import os
import subprocess

import pytest

HANDLER_SCRIPT = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    'deploy', 'docker', 'cp-tools', 'base', 'nextflow', 'nf-weblog-handler', 'nf-weblog-handler.sh')

RECORDING_STUB = '''#!/bin/bash
printf '%s\\n' "$(basename "$0") $*" >> "$CALLS"
'''

SYNC_TO_STORAGE_STUB = RECORDING_STUB + '''case "$1" in
    check) exit 0 ;;
    count) echo "$STUB_SYNC_COUNT" ;;
esac
'''

# The preference of the sync: the task files are read from their work directories, so the sync loop ends at once
CURL_STUB = RECORDING_STUB + '''echo '{"status": "OK", "payload": {"value": "{\\\\"data\\\\": {\\\\"NF_TASK\\\\": {\\\\"evalType\\\\": \\\\"WORKDIR\\\\"}}}"}}'
'''

TRACE_FILE = '/common/analysis/work/trace.txt'


@pytest.fixture
def handler(tmpdir):
    stubs = tmpdir.mkdir('stubs')
    for name, body in (('sync_to_storage', SYNC_TO_STORAGE_STUB), ('curl', CURL_STUB), ('ps', RECORDING_STUB),
                       ('pipe_log_info', RECORDING_STUB), ('pipe_log_warn', RECORDING_STUB)):
        stub = stubs.join(name)
        stub.write(body)
        stub.chmod(0o755)
    env = dict(os.environ,
               PATH='{}:{}'.format(str(stubs), os.environ['PATH']),
               CALLS=str(tmpdir.join('calls')),
               API='https://api/', API_TOKEN='token', RUN_ID='42',
               CP_NF_WEBLOG_HANDLER_ENABLED='1',
               CP_SYNC_TO_STORAGE_SPEC=str(tmpdir.join('sync_to_storage.list')),
               CP_NF_WEBLOG_HANDLER_PID_FILE=str(tmpdir.join('handler.pid')),
               CP_NF_RUNTIME_DATA_SYNC_PID_FILE=str(tmpdir.join('sync.pid')),
               CP_NF_RUNTIME_DATA_SYNC_LOG_FILE=str(tmpdir.join('sync.log')),
               CP_NF_RUNTIME_DATA_SYNC_PERIOD='2',
               CP_NF_RUNTIME_DATA_SYNC_BACKOFF_SEC='1')

    def run(*args, **extra_env):
        return subprocess.run(['bash', HANDLER_SCRIPT] + list(args), env=dict(env, **extra_env),
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True,
                              timeout=60)

    run.tmpdir = tmpdir
    run.env = env
    return run


def _spec(handler, *lines):
    handler.tmpdir.join('sync_to_storage.list').write(''.join(line + '\n' for line in lines))


def test_waits_until_only_the_trace_file_is_left_in_the_sync(handler):
    _spec(handler, '{} s3://bucket/runs/42/trace/trace.txt'.format(TRACE_FILE))

    result = handler('--wait-runtime-data', '-tf', TRACE_FILE, STUB_SYNC_COUNT='1')

    assert result.returncode == 0, result.stdout
    assert 'Synchronization of nextflow task runtime files finished.' in result.stdout


def test_a_task_file_left_without_the_trace_file_is_waited_for(handler):
    # NF_TRACE is not configured: the one entry left is a file of a task, which is not synced yet
    _spec(handler, '/common/analysis/work/3f/1a2b/.command.out s3://bucket/runs/42/tasks/3f/1a2b/.command.out')

    result = handler('--wait-runtime-data', '-tf', TRACE_FILE, STUB_SYNC_COUNT='1')

    assert result.returncode == 14
    assert "can't finished in configured time" in result.stdout


def test_an_empty_sync_without_the_trace_file_is_finished(handler):
    _spec(handler)

    result = handler('--wait-runtime-data', '-tf', TRACE_FILE, STUB_SYNC_COUNT='0')

    assert result.returncode == 0, result.stdout


def test_the_last_events_are_sent_before_the_wait(handler):
    _spec(handler, '{} s3://bucket/runs/42/trace/trace.txt'.format(TRACE_FILE))

    handler('--wait-runtime-data', '-tf', TRACE_FILE, STUB_SYNC_COUNT='1')

    calls = handler.tmpdir.join('calls').read()
    assert '/nextflow/event/flush' in calls
    assert '/nextflow/event/tracefile?path={}'.format(TRACE_FILE) in calls


def test_a_forced_restart_of_the_sync_keeps_the_handler_pid_file(handler):
    # The previous sync is a real process, as kill is a builtin of bash
    previous_sync = subprocess.Popen(['sleep', '60'])
    handler.tmpdir.join('handler.pid').write('100')
    handler.tmpdir.join('sync.pid').write(str(previous_sync.pid))

    result = handler('--enable-runtime-data', '-f')

    assert result.returncode == 0, result.stdout
    assert previous_sync.wait(timeout=10) != 0
    assert handler.tmpdir.join('handler.pid').read() == '100'
    assert handler.tmpdir.join('sync.pid').read().strip() not in ('', str(previous_sync.pid))
