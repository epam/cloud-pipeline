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
import time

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
               CP_NF_SYNC_PROCESSED_TASKS_FILE=str(tmpdir.join('processed')),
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


def _trace(handler, *tasks):
    # the trace file of the run, as the task file sync reads it: task_id, hash, ..., status
    trace = handler.tmpdir.join('trace.txt')
    trace.write('task_id\thash\tname\tstatus\n' + ''.join(
        '{}\t{}\tALIGN ({})\t{}\n'.format(i, task_hash, i, status) for i, (task_hash, status) in enumerate(tasks)))
    return str(trace)


def _workdirs(handler, *hashes):
    # the work directories of the tasks: <work>/<hash>... , as Nextflow names them
    work = handler.tmpdir.join('work')
    for task_hash in hashes:
        work.join(task_hash + 'e1f2a3b4c5').ensure(dir=True)
    return str(work)


def _wait(handler, trace, **env):
    started = time.time()
    result = handler('--wait-runtime-data', '-tf', trace, STUB_SYNC_COUNT='1', **env)
    return result, time.time() - started


def test_waits_for_the_files_of_the_tasks_that_finished_last(handler):
    # The task file sync reads the trace file once a sync period: the last finished task is taken during the wait,
    # and the wait ends then, not with the period
    trace = _trace(handler, ('3f/1a2b', 'COMPLETED'), ('3a/9c8d', 'FAILED'))
    work = _workdirs(handler, '3f/1a2b', '3a/9c8d')
    _spec(handler, '{} s3://bucket/runs/42/trace/trace.txt'.format(trace))
    handler.tmpdir.join('processed').write('3f/1a2b\n')
    taker = subprocess.Popen(['bash', '-c', 'sleep 3; echo 3a/9c8d >> {}'.format(handler.tmpdir.join('processed'))])

    result, elapsed = _wait(handler, trace, CP_NF_WORKDIR=work, CP_NF_RUNTIME_DATA_SYNC_PERIOD='30')

    taker.wait()
    assert result.returncode == 0, result.stdout
    assert 'Waiting for the files of 1 finished task(s)' in result.stdout
    assert '[WARN] The files of' not in result.stdout
    assert 3 <= elapsed < 15, elapsed
    assert 'Synchronization of nextflow task runtime files finished.' in result.stdout


def test_does_not_wait_for_the_tasks_taken_already(handler):
    trace = _trace(handler, ('3f/1a2b', 'COMPLETED'), ('3a/9c8d', 'RUNNING'))
    work = _workdirs(handler, '3f/1a2b', '3a/9c8d')
    _spec(handler, '{} s3://bucket/runs/42/trace/trace.txt'.format(trace))
    handler.tmpdir.join('processed').write('3f/1a2b\n')

    result, elapsed = _wait(handler, trace, CP_NF_WORKDIR=work)

    assert result.returncode == 0, result.stdout
    assert 'Waiting for the files of' not in result.stdout
    assert elapsed < 5, elapsed


def test_does_not_wait_for_a_task_without_a_work_directory(handler):
    # e.g. a pipeline with another work directory: the sync can't take the task, so the wait would only stall
    trace = _trace(handler, ('3f/1a2b', 'COMPLETED'))
    work = _workdirs(handler)
    _spec(handler, '{} s3://bucket/runs/42/trace/trace.txt'.format(trace))
    handler.tmpdir.join('processed').write('')

    result, elapsed = _wait(handler, trace, CP_NF_WORKDIR=work)

    assert result.returncode == 0, result.stdout
    assert 'Waiting for the files of' not in result.stdout
    assert elapsed < 5, elapsed


def test_warns_when_the_tasks_are_not_taken_in_the_sync_period(handler):
    trace = _trace(handler, ('3f/1a2b', 'COMPLETED'))
    work = _workdirs(handler, '3f/1a2b')
    _spec(handler, '{} s3://bucket/runs/42/trace/trace.txt'.format(trace))
    handler.tmpdir.join('processed').write('')

    result, elapsed = _wait(handler, trace, CP_NF_WORKDIR=work, CP_NF_RUNTIME_DATA_SYNC_PERIOD='3')

    assert '[WARN] The files of 1 finished task(s) are not in the synchronization after 3 seconds' in result.stdout
    assert elapsed < 15, elapsed


def test_does_not_wait_for_tasks_without_the_task_file_sync(handler):
    # evalType WORKDIR: there is no task file sync, and no list of the tasks it took
    trace = _trace(handler, ('3f/1a2b', 'COMPLETED'))
    work = _workdirs(handler, '3f/1a2b')
    _spec(handler, '{} s3://bucket/runs/42/trace/trace.txt'.format(trace))

    result, elapsed = _wait(handler, trace, CP_NF_WORKDIR=work)

    assert result.returncode == 0, result.stdout
    assert 'Waiting for the files of' not in result.stdout
    assert elapsed < 5, elapsed
