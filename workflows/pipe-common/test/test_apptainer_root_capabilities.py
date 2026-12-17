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

# Covers workflows/pipe-common/shell/apptainer_root_capabilities: root keeps all the capabilities in the Apptainer
# containers where the job container has all those of the kernel, and gets those of the job container otherwise.
# Runs the script with bash, with /proc/sys/kernel/cap_last_cap and /proc/self/status replaced by temporary files.
# The apptainer command is a stub, which records its calls; STUB_APPTAINER_FAILS makes it fail.

import os
import stat
import subprocess

import pytest

ROOT_CAPABILITIES = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'shell',
                                 'apptainer_root_capabilities')

# It warns as Apptainer does for each capability given to root
APPTAINER_STUB = '''#!/bin/bash
printf '%s\\n' "apptainer $*" >> "$CALLS"
echo "WARNING: Adding 'CAP_CHOWN' capability will likely allow user root to escalate privilege on the host" >&2
[ "$STUB_APPTAINER_FAILS" == "true" ] && { echo "FATAL: cannot write capability.json" >&2; exit 255; }
exit 0
'''

ALL_41 = '000001ffffffffff'
# Docker 20.10 in a privileged container: up to CAP_AUDIT_READ (37)
DOCKER_20_10 = '0000003fffffffff'


@pytest.fixture
def root_capabilities(tmpdir):
    apptainer = tmpdir.join('apptainer')
    apptainer.write(APPTAINER_STUB)
    os.chmod(str(apptainer), stat.S_IRWXU)
    cap_last_cap = tmpdir.join('cap_last_cap')
    status = tmpdir.join('status')
    calls = tmpdir.join('calls')
    with open(ROOT_CAPABILITIES) as f:
        script = f.read() \
            .replace('/proc/sys/kernel/cap_last_cap', str(cap_last_cap)) \
            .replace('/proc/self/status', str(status))

    def run(last_cap, cap_prm, **variables):
        cap_last_cap.write('%s\n' % last_cap)
        status.write('Name:\tbash\nCapInh:\t0000000000000000\nCapPrm:\t%s\nCapEff:\t%s\n' % (cap_prm, cap_prm))
        env = dict(os.environ, CALLS=str(calls), **variables)
        process = subprocess.Popen(['bash', '-c', script, 'apptainer_root_capabilities', str(apptainer)], env=env,
                                   stdout=subprocess.PIPE, stderr=subprocess.PIPE, universal_newlines=True)
        out, err = process.communicate()
        result = calls.read().splitlines() if calls.exists() else []
        if calls.exists():
            calls.remove()
        return process.returncode, out.strip(), err.strip(), result

    return run


def _added_capabilities(calls):
    add = [call for call in calls if call.startswith('apptainer capability add --user root ')]
    assert len(add) == 1
    return add[0].split()[-1].split(',')


def test_root_keeps_all_capabilities_if_the_run_has_all_of_the_kernel(root_capabilities):
    code, out, err, calls = root_capabilities(40, ALL_41)

    assert code == 0
    assert out == 'Root keeps all the capabilities in the containers'
    assert calls == []


def test_root_gets_the_capabilities_of_the_run_with_an_older_runtime(root_capabilities):
    code, out, err, calls = root_capabilities(40, DOCKER_20_10)

    assert code == 0
    added = _added_capabilities(calls)
    assert len(added) == 38
    assert added[0] == 'CAP_CHOWN'
    assert added[-1] == 'CAP_AUDIT_READ'
    assert 'apptainer config global --set root default capabilities file' in calls
    assert out == 'Root gets the capabilities of the run in the containers, without ' \
                  'CAP_PERFMON,CAP_BPF,CAP_CHECKPOINT_RESTORE'
    assert err == ''


def test_root_keeps_all_capabilities_on_an_older_kernel(root_capabilities):
    code, out, err, calls = root_capabilities(37, DOCKER_20_10)

    assert code == 0
    assert calls == []


def test_capabilities_unknown_to_apptainer_do_not_count(root_capabilities):
    # A kernel newer than Apptainer: its starter handles the capabilities 0 to 40 only
    code, out, err, calls = root_capabilities(43, ALL_41)

    assert code == 0
    assert calls == []


def test_a_capability_dropped_from_the_run_is_left_out(root_capabilities):
    without_sys_admin = '%016x' % (int(ALL_41, 16) & ~(1 << 21))

    code, out, err, calls = root_capabilities(40, without_sys_admin)

    added = _added_capabilities(calls)
    assert code == 0
    assert 'CAP_SYS_ADMIN' not in added
    assert len(added) == 40
    assert out.endswith('without CAP_SYS_ADMIN')


def test_a_process_without_capabilities_fails(root_capabilities):
    code, out, err, calls = root_capabilities(40, '0000000000000000')

    assert code == 1
    assert 'run it as root' in err
    assert calls == []


@pytest.mark.parametrize('last_cap, cap_prm', [('', ALL_41), (40, ''), ('unknown', ALL_41), (40, 'xyz')])
def test_unreadable_capabilities_fail(root_capabilities, last_cap, cap_prm):
    code, out, err, calls = root_capabilities(last_cap, cap_prm)

    assert code == 1
    assert err.startswith('Cannot read the capabilities')
    assert calls == []


def test_apptainer_that_fails_to_set_them_fails(root_capabilities):
    code, out, err, calls = root_capabilities(40, DOCKER_20_10, STUB_APPTAINER_FAILS='true')

    assert code == 1
    assert err.startswith('Cannot set the capabilities of root: ')
    assert err.endswith('FATAL: cannot write capability.json')
    assert not [call for call in calls if call.startswith('apptainer config ')]
