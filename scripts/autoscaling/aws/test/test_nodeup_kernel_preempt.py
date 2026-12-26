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

import os
import subprocess

try:
    from unittest.mock import patch
except ImportError:
    from mock import patch

import pytest

import aws_nodeup

TEMPLATES_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), os.pardir, os.pardir)
KERNEL_PREEMPT_PATH = '/sys/kernel/debug/sched/preempt'
GRUBBY_ARGS = 'grubby --update-kernel=ALL --args=preempt=full'
FULL_MODE = [{'name': 'kernel_preempt', 'path': 'full'}]


@pytest.fixture(params=['init_multicloud_v1.15.4_al2023.sh', 'init_multicloud_v1.37.4.sh'])
def template_path(request):
    return os.path.join(TEMPLATES_DIR, request.param)


def _setup_kernel_preempt(template_path, tmp_path, proxies, mode_file='preempt', grubby='echo "grubby $*"'):
    with open(template_path) as template, \
            patch.object(aws_nodeup, 'get_cloud_config_section', return_value=proxies):
        lines = aws_nodeup.replace_proxies('region', template.read()).splitlines()
    start = next(i for i, line in enumerate(lines) if line.startswith('kernel_preempt='))
    end = lines.index('fi', start)
    snippet = '\n'.join(lines[start:end + 1])
    assert KERNEL_PREEMPT_PATH in snippet
    kernel_preempt = tmp_path / mode_file
    output = subprocess.check_output(
        ['bash', '-c', 'grubby() { %s; }\n%s' % (grubby, snippet.replace(KERNEL_PREEMPT_PATH, str(kernel_preempt)))],
        stderr=subprocess.STDOUT).decode()
    return output, kernel_preempt.read_text().strip() if kernel_preempt.exists() else None


def test_the_mode_is_set_at_once_and_for_the_next_boot(template_path, tmp_path):
    output, mode = _setup_kernel_preempt(template_path, tmp_path, FULL_MODE)
    assert mode == 'full'
    assert GRUBBY_ARGS in output
    assert '[ERROR]' not in output


def test_nothing_changes_without_the_parameter(template_path, tmp_path):
    for proxies in (None, [], [{'name': 'http_proxy', 'path': 'http://proxy'}],
                    [{'name': 'kernel_preempt', 'path': ''}]):
        assert _setup_kernel_preempt(template_path, tmp_path, proxies) == ('', None)


def test_a_mode_the_kernel_refuses_is_not_kept_for_the_next_boot(template_path, tmp_path):
    output, _ = _setup_kernel_preempt(template_path, tmp_path, FULL_MODE, mode_file='absent/preempt')
    assert '[ERROR] Failed to set the full kernel preemption mode' in output
    assert GRUBBY_ARGS not in output


def test_a_mode_that_a_reboot_will_lose_is_reported(template_path, tmp_path):
    output, mode = _setup_kernel_preempt(template_path, tmp_path, FULL_MODE, grubby='false')
    assert mode == 'full'
    assert '[ERROR] Failed to set the full kernel preemption mode' in output
