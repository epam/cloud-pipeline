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

# There was no test runner for this script before (issue #4999). Follows the same technique as
# scripts/autoscaling/aws/test/test_nodeup_init_multicloud_v1_37_4.py: slice the real script by
# anchor line and run the slice with bash, rather than sourcing (and so running) the whole script,
# which also curl-installs jq/pipe and talks to the API server.

import os
import subprocess

INIT_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), os.pardir, 'init')

with open(INIT_PATH) as _f:
    _LINES = _f.read().splitlines()


def _resolve_journald_log_source():
    start = _LINES.index('function resolve_journald_log_source() {')
    end = _LINES.index('}', start)
    return '\n'.join(_LINES[start:end + 1])


def _loop_body():
    # one pass through the while loop, without the infinite loop or the actual upload call -
    # the point is the command it *would* run, not /pipe or cp actually running in a test sandbox
    start = _LINES.index('while : ; do') + 1
    end = _LINES.index('done', start)
    body = [line for line in _LINES[start:end]
            if 'sleep $CP_LOGGER_CYCLE_TIMEOUT' not in line and 'eval $CP_LOGGER_COPY_CMD' not in line]
    return '\n'.join(body)


def _run(snippet):
    return subprocess.check_output(['bash', '-c', snippet]).decode()


def test_default_log_path_preserves_the_legacy_filename_parsing(tmp_path):
    source_dir = tmp_path / 'kubelet'
    source_dir.mkdir()
    (source_dir / 'kubelet.worker-7.root.log.INFO.20261221-000000.1').write_text('legacy line\n')
    out = _run('''
CP_LOGGER_SOURCE_DIRECTORY="%s"
CP_LOGGER_LOG_PATH="kubelet.log"
CP_NODE_LOGGER_SYNC_MODE="copy"
CP_PREF_STORAGE_SCHEMA="cp"
CP_LOGGER_SYSTEM_STORAGE_NAME="sys-storage"
%s
''' % (source_dir, _loop_body()))
    assert 'cp://sys-storage/logs/nodes/worker-7/kubelet/' in out
    assert 'kubelet.*.log.*' in out


def test_default_log_path_ignores_node_name_and_journal(tmp_path):
    source_dir = tmp_path / 'kubelet'
    source_dir.mkdir()
    (source_dir / 'kubelet.worker-7.root.log.INFO.20261221-000000.1').write_text('legacy line\n')
    out = _run('''
function journalctl() { echo "journalctl should not be called in the default mode" >&2; exit 1; }
CP_LOGGER_SOURCE_DIRECTORY="%s"
CP_LOGGER_LOG_PATH="kubelet.log"
CP_NODE_LOGGER_SYNC_MODE="copy"
CP_PREF_STORAGE_SCHEMA="cp"
CP_LOGGER_SYSTEM_STORAGE_NAME="sys-storage"
NODE_NAME="should-not-be-used"
%s
''' % (source_dir, _loop_body()))
    assert 'should-not-be-used' not in out
    assert 'journalctl should not be called' not in out


def test_journalctl_log_path_reads_the_journal_when_set(tmp_path):
    source_dir = tmp_path / 'kubelet'
    source_dir.mkdir()
    export_dir = tmp_path / 'export'
    persistent_dir = tmp_path / 'var-log-journal'
    (persistent_dir / 'abcd1234').mkdir(parents=True)
    out = _run('''
%s
function journalctl() { echo "journalctl $*" >&2; echo "-- fake kubelet journal line --"; }
CP_LOGGER_SOURCE_DIRECTORY="%s"
CP_LOGGER_LOG_PATH="journalctl"
CP_LOGGER_JOURNALD_EXPORT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_PERSISTENT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_VOLATILE_DIRECTORY="%s/no-such-dir"
CP_NODE_LOGGER_SYNC_MODE="copy"
CP_PREF_STORAGE_SCHEMA="cp"
CP_LOGGER_SYSTEM_STORAGE_NAME="sys-storage"
NODE_NAME="worker-7"
%s
''' % (_resolve_journald_log_source(), source_dir, export_dir, persistent_dir, tmp_path, _loop_body()))
    assert 'cp://sys-storage/logs/nodes/worker-7/kubelet/' in out
    assert (export_dir / 'kubelet.log').read_text() == '-- fake kubelet journal line --\n'


def test_resolve_journald_log_source_prefers_the_persistent_journal_directory(tmp_path):
    # Observed live on a real node: /run/log/journal existed but had no kubelet entries,
    # while /var/log/journal (persistent) held the real ones - the persistent directory
    # must win when both are present.
    export_dir = tmp_path / 'export'
    persistent_dir = tmp_path / 'var-log-journal'
    volatile_dir = tmp_path / 'run-log-journal'
    (persistent_dir / 'abcd1234').mkdir(parents=True)
    (volatile_dir / 'efgh5678').mkdir(parents=True)
    calls_file = tmp_path / 'journalctl_args.txt'
    out = _run('''
%s
function journalctl() { echo "$*" > "%s"; echo "-- fake kubelet journal line --"; }
CP_LOGGER_JOURNALD_EXPORT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_PERSISTENT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_VOLATILE_DIRECTORY="%s"
resolve_journald_log_source
echo "rc=$?"
''' % (_resolve_journald_log_source(), calls_file, export_dir, persistent_dir, volatile_dir))
    assert 'rc=0' in out
    assert calls_file.read_text().strip() == (
        '--directory=%s/abcd1234/ -u kubelet --no-pager -o short-iso '
        '--cursor-file=%s/kubelet.cursor' % (persistent_dir, export_dir)
    )


def test_resolve_journald_log_source_reports_failure_with_no_journal(tmp_path):
    export_dir = tmp_path / 'export'
    out = _run('''
%s
CP_LOGGER_JOURNALD_EXPORT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_PERSISTENT_DIRECTORY="%s/no-such-persistent-dir"
CP_LOGGER_JOURNALD_VOLATILE_DIRECTORY="%s/no-such-volatile-dir"
resolve_journald_log_source
echo "rc=$?"
''' % (_resolve_journald_log_source(), export_dir, tmp_path, tmp_path))
    assert out.strip() == 'rc=1'


def test_resolve_journald_log_source_reports_failure_when_journalctl_fails(tmp_path):
    export_dir = tmp_path / 'export'
    persistent_dir = tmp_path / 'var-log-journal'
    (persistent_dir / 'abcd1234').mkdir(parents=True)
    out = _run('''
%s
function journalctl() { return 1; }
CP_LOGGER_JOURNALD_EXPORT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_PERSISTENT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_VOLATILE_DIRECTORY="%s/no-such-dir"
resolve_journald_log_source
echo "rc=$?"
''' % (_resolve_journald_log_source(), export_dir, persistent_dir, tmp_path))
    assert out.strip() == 'rc=1'


def test_journalctl_log_path_mount_mode_creates_the_destination_directory(tmp_path):
    # Live bug: mount mode's "cp" failed with "No such file or directory" the first time a
    # node's logs/nodes/<name>/kubelet/ path was written, because it was never mkdir -p'd first.
    export_dir = tmp_path / 'export'
    persistent_dir = tmp_path / 'var-log-journal'
    (persistent_dir / 'abcd1234').mkdir(parents=True)
    out = _run('''
%s
function journalctl() { echo "-- fake kubelet journal line --"; }
CP_LOGGER_LOG_PATH="journalctl"
CP_LOGGER_JOURNALD_EXPORT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_PERSISTENT_DIRECTORY="%s"
CP_LOGGER_JOURNALD_VOLATILE_DIRECTORY="%s/no-such-dir"
CP_NODE_LOGGER_SYNC_MODE="mount"
CP_LOGGER_SYSTEM_STORAGE_MOUNT_DIRECTORY="/mount"
NODE_NAME="worker-7"
%s
''' % (_resolve_journald_log_source(), export_dir, persistent_dir, tmp_path, _loop_body()))
    assert 'mkdir -p "/mount/logs/nodes/worker-7/kubelet/" &&' in out


def test_default_log_path_mount_mode_creates_the_destination_directory(tmp_path):
    source_dir = tmp_path / 'kubelet'
    source_dir.mkdir()
    (source_dir / 'kubelet.worker-7.root.log.INFO.20261221-000000.1').write_text('legacy line\n')
    out = _run('''
CP_LOGGER_SOURCE_DIRECTORY="%s"
CP_LOGGER_LOG_PATH="kubelet.log"
CP_NODE_LOGGER_SYNC_MODE="mount"
CP_LOGGER_SYSTEM_STORAGE_MOUNT_DIRECTORY="/mount"
%s
''' % (source_dir, _loop_body()))
    assert 'mkdir -p "/mount/logs/nodes/worker-7/kubelet/" &&' in out


def test_the_whole_script_is_valid_bash():
    result = subprocess.run(['bash', '-n', INIT_PATH], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    assert result.returncode == 0, result.stdout
