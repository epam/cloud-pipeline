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

# Covers the "Setup Apptainer support" step of scripts/pipeline-launch/launch.sh: apptainer_setup runs only when
# CP_CAP_APPTAINER is "true", and after the Singularity step, which apptainer_setup relies on to leave the
# "singularity" command to Singularity. Runs the step with bash, with apptainer_setup replaced by a stub.

import os
import subprocess

import pytest

LAUNCH_SH = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
                         'scripts', 'pipeline-launch', 'launch.sh')

STEP_START = 'if [ "$CP_CAP_APPTAINER" == "true" ]; then'

STUBS = '''
apptainer_setup() { echo setup; }
'''


def _launch_sh():
    with open(LAUNCH_SH) as f:
        return f.read()


def _step_source(text):
    start = text.index(STEP_START)
    end = text.index('\nfi\n', start) + len('\nfi\n')
    return text[start:end]


def _step_output(cap=None):
    env = dict(os.environ)
    env.pop('CP_CAP_APPTAINER', None)
    if cap is not None:
        env['CP_CAP_APPTAINER'] = cap
    return subprocess.check_output(['bash', '-c', STUBS + _step_source(_launch_sh())], env=env,
                                   universal_newlines=True).strip()


def test_apptainer_is_set_up_if_requested():
    assert _step_output('true') == 'setup'


@pytest.mark.parametrize('cap', [None, 'false', ''])
def test_apptainer_is_not_set_up_otherwise(cap):
    assert _step_output(cap) == 'Apptainer support is not requested'


def test_apptainer_step_comes_after_the_singularity_step():
    text = _launch_sh()

    assert text.index('      singularity_setup\n') < text.index('      apptainer_setup\n')
