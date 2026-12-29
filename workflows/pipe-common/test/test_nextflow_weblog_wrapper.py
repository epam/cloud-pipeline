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

# Covers deploy/docker/cp-tools/base/nextflow/nextflow, the nextflow wrapper of the Nextflow tool image: the command
# it runs, and the Nextflow run view configuration it adds when nf-weblog-handler is enabled. Runs the wrapper with
# bash. $NXF_HOME/nextflow is a stub, which records its arguments, NXF_WORK and the configs it is given, and
# nf-weblog-handler.sh is a stub, which records its calls and answers --check with STUB_HANDLER_RUNNING, or with
# true once --start started it: with STUB_HANDLER_STARTS=true, or with STUB_HANDLER_STARTS=but-fails, where --start
# still exits with an error, as it does when the runtime data sync of an earlier start is still running.

import os
import subprocess

import pytest

NEXTFLOW_WRAPPER = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    'deploy', 'docker', 'cp-tools', 'base', 'nextflow', 'nextflow')

NEXTFLOW_STUB = '''#!/bin/bash
printf '%s\\n' "$@" > "$NEXTFLOW_ARGS"
echo "$NXF_WORK" > "$NEXTFLOW_WORK"
echo "${NXF_PLUGINS_DEFAULT-<unset>}" > "$NEXTFLOW_PLUGINS"
_previous=
for _arg in "$@"; do
    if [ "$_previous" == "-c" ]; then
        printf '== %s\\n' "$_arg" >> "$NEXTFLOW_CONFIGS"
        cat "$_arg" >> "$NEXTFLOW_CONFIGS" 2>/dev/null
    fi
    _previous="$_arg"
done
exit "${STUB_NEXTFLOW_EXIT_CODE:-0}"
'''

HANDLER_STUB = '''#!/bin/bash
printf '%s\\n' "$*" >> "$HANDLER_CALLS"
if [ "$1" == "--check" ]; then
    [ "$STUB_HANDLER_RUNNING" == "true" ] || [ -f "$HANDLER_CALLS.started" ]
    exit $?
fi
if [ "$1" == "--start" ]; then
    if [ "$STUB_HANDLER_STARTS" == "true" ] || [ "$STUB_HANDLER_STARTS" == "but-fails" ]; then
        touch "$HANDLER_CALLS.started"
    fi
    [ "$STUB_HANDLER_STARTS" == "true" ] || exit 14
fi
exit 0
'''


@pytest.fixture
def wrapper(tmpdir):
    nxf_home = tmpdir.mkdir('nxf-home')
    nextflow = nxf_home.join('nextflow')
    nextflow.write(NEXTFLOW_STUB)
    nextflow.chmod(0o755)
    handler_location = tmpdir.mkdir('nf-weblog-handler')
    handler = handler_location.join('nf-weblog-handler.sh')
    handler.write(HANDLER_STUB)
    handler.chmod(0o755)
    return Wrapper(tmpdir, dict(os.environ,
                                NXF_HOME=str(nxf_home),
                                TMPDIR=str(tmpdir.mkdir('tmp')),
                                ANALYSIS_DIR=str(tmpdir.join('analysis')),
                                CP_NF_DEFAULT_CONFIG='/etc/nextflow/default.config',
                                CP_NF_WEBLOG_HANDLER_LOCATION=str(handler_location),
                                NEXTFLOW_ARGS=str(tmpdir.join('args')),
                                NEXTFLOW_WORK=str(tmpdir.join('work')),
                                NEXTFLOW_CONFIGS=str(tmpdir.join('configs')),
                                NEXTFLOW_PLUGINS=str(tmpdir.join('plugins')),
                                CP_NF_WEBLOG_PLUGIN='nf-weblog@1.3.0',
                                HANDLER_CALLS=str(tmpdir.join('handler_calls'))))


class Wrapper(object):

    def __init__(self, tmpdir, env):
        self.tmpdir = tmpdir
        self.env = env
        for name in ('NXF_WORK', 'CP_NF_WORKDIR', 'CP_NF_TRACE_FILE_DIR', 'CP_NF_WEBLOG_HANDLER_ENABLED',
                     'CP_NF_WEBLOG_HANDLER_PORT', 'CP_NF_WEBLOG_HANDLER_CLEANUP_ON_RUN', 'CP_NF_WEBLOG_CONFIG',
                     'NXF_PLUGINS_DEFAULT'):
            self.env.pop(name, None)

    def run(self, *args, **env):
        return subprocess.run(['bash', NEXTFLOW_WRAPPER] + list(args), env=dict(self.env, **env),
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)

    def args(self):
        return self._read('args')

    def work(self):
        return self._read('work')[0]

    def plugins(self):
        return self._read('plugins')[0]

    def configs(self):
        return self._read('configs')

    def handler_calls(self):
        return self._read('handler_calls')

    def _read(self, name):
        path = self.tmpdir.join(name)
        return path.read().splitlines() if path.exists() else []


def test_runs_nextflow_with_the_default_config(wrapper):
    result = wrapper.run('run', 'main.nf', '--input', 'a b.txt')

    assert result.returncode == 0
    assert wrapper.args() == ['-c', '/etc/nextflow/default.config', 'run', 'main.nf', '--input', 'a b.txt']
    assert wrapper.work() == ''
    assert wrapper.handler_calls() == []


def test_does_not_enable_the_weblog_if_the_handler_cannot_be_started(wrapper):
    result = wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='false',
                         STUB_HANDLER_STARTS='false', STUB_NEXTFLOW_EXIT_CODE='3')

    assert result.returncode == 3
    assert wrapper.args() == ['-c', '/etc/nextflow/default.config', 'run', 'main.nf']
    assert wrapper.handler_calls() == ['--check', '--start --enable-runtime-data -p 8080', '--check']
    assert 'Cannot start the Nextflow weblog handler' in result.stdout


def test_starts_the_handler_if_it_is_not_running_and_enables_the_weblog(wrapper):
    workdir = str(wrapper.tmpdir.join('analysis', 'work'))

    result = wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='false',
                         STUB_HANDLER_STARTS='true', CP_NF_WEBLOG_HANDLER_PORT='8081')

    assert result.returncode == 0
    assert wrapper.handler_calls() == ['--check', '--start --enable-runtime-data -p 8081', '--check',
                                       '--wait-runtime-data -tf {}/trace.txt'.format(workdir)]
    assert "weblog.url = 'http://localhost:8081/nextflow/event'" in wrapper.configs()


def test_enables_the_weblog_if_the_handler_runs_although_its_start_failed(wrapper):
    result = wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='false',
                         STUB_HANDLER_STARTS='but-fails')

    assert result.returncode == 0
    assert wrapper.handler_calls()[:3] == ['--check', '--start --enable-runtime-data -p 8080', '--check']
    assert "weblog.enabled = true" in wrapper.configs()
    assert 'Cannot start the Nextflow weblog handler' not in result.stdout


def test_does_not_start_the_handler_if_it_is_already_running(wrapper):
    wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                STUB_HANDLER_STARTS='true')

    assert not [call for call in wrapper.handler_calls() if call.startswith('--start')]


@pytest.mark.parametrize('enabled', [None, '0'])
def test_does_not_start_the_handler_if_it_is_not_enabled(wrapper, enabled):
    env = {'STUB_HANDLER_STARTS': 'true'}
    if enabled is not None:
        env['CP_NF_WEBLOG_HANDLER_ENABLED'] = enabled

    wrapper.run('run', 'main.nf', **env)

    assert wrapper.args() == ['-c', '/etc/nextflow/default.config', 'run', 'main.nf']
    assert wrapper.handler_calls() == []


def test_does_not_enable_the_weblog_for_other_commands(wrapper):
    wrapper.run('info', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true')

    assert wrapper.args() == ['-c', '/etc/nextflow/default.config', 'info']
    assert wrapper.handler_calls() == []


def test_enables_the_weblog_and_the_trace_file(wrapper):
    workdir = str(wrapper.tmpdir.join('analysis', 'work'))

    wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                CP_NF_WEBLOG_HANDLER_PORT='8081')

    args = wrapper.args()
    assert args[:3] == ['-c', '/etc/nextflow/default.config', '-c']
    assert args[4:] == ['run', 'main.nf']
    # A new file of the run, in TMPDIR. It is kept: with -bg, Nextflow reads it after the wrapper returns
    assert os.path.dirname(args[3]) == wrapper.env['TMPDIR']
    assert os.path.exists(args[3])
    configs = wrapper.configs()
    assert "weblog.url = 'http://localhost:8081/nextflow/event'" in configs
    assert 'weblog.enabled = true' in configs
    assert 'trace.raw = true' in configs
    assert 'trace.file = "{}/trace.txt"'.format(workdir) in configs
    trace_fields = [line for line in configs if line.startswith('trace.fields')][0]
    for field in ('task_id', 'hash', 'native_id', 'process', 'tag', 'name', 'status', 'submit', 'complete'):
        assert field in trace_fields.split("'")[1].split(',')
    # The handler finds the files of a task in the work directory it syncs
    assert wrapper.work() == workdir
    assert os.path.isdir(workdir)


def test_sends_the_last_events_after_nextflow_finishes_and_keeps_its_exit_code(wrapper):
    workdir = str(wrapper.tmpdir.join('analysis', 'work'))

    result = wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                         STUB_NEXTFLOW_EXIT_CODE='3')

    assert result.returncode == 3
    assert wrapper.handler_calls() == ['--check', '--wait-runtime-data -tf {}/trace.txt'.format(workdir)]


def test_trace_file_and_work_directory_can_be_set_with_variables(wrapper):
    wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                CP_NF_WORKDIR='${ANALYSIS_DIR}/nf-work', CP_NF_TRACE_FILE_DIR='${ANALYSIS_DIR}/trace')

    analysis = str(wrapper.tmpdir.join('analysis'))
    assert wrapper.work() == analysis + '/nf-work'
    assert 'trace.file = "{}/trace/trace.txt"'.format(analysis) in wrapper.configs()


def test_weblog_cleanup_option_is_not_passed_to_nextflow(wrapper):
    wrapper.run('run', '-wc', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true')

    assert '-wc' not in wrapper.args()
    assert wrapper.args()[-2:] == ['run', 'main.nf']
    assert wrapper.handler_calls()[:2] == ['--check', '--cleanup']


def test_runs_nextflow_without_the_weblog_if_its_config_cannot_be_written(wrapper):
    result = wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                         CP_NF_WEBLOG_CONFIG=str(wrapper.tmpdir.join('missing', 'weblog.config')))

    assert result.returncode == 0
    assert 'Cannot write the Nextflow run view config' in result.stdout
    assert wrapper.args() == ['-c', '/etc/nextflow/default.config', 'run', 'main.nf']
    assert wrapper.handler_calls() == ['--check']


def test_a_configured_weblog_config_file_is_kept(wrapper):
    weblog_config = str(wrapper.tmpdir.join('weblog.config'))

    wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                CP_NF_WEBLOG_CONFIG=weblog_config)

    assert wrapper.args()[:4] == ['-c', '/etc/nextflow/default.config', '-c', weblog_config]
    assert 'weblog.enabled = true' in open(weblog_config).read().splitlines()


def test_names_the_weblog_plugin_of_the_image_as_a_default_plugin(wrapper):
    wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true')

    # A default plugin: a plugins block or -plugins would replace the plugins of the pipeline
    assert wrapper.plugins() == 'nf-weblog@1.3.0'
    assert not [line for line in wrapper.configs() if line.startswith('plugins')]
    assert '-plugins' not in wrapper.args()


@pytest.mark.parametrize('default_plugins,expected', [
    ('true', 'nf-weblog@1.3.0'),
    ('nf-amazon', 'nf-amazon,nf-weblog@1.3.0'),
    ('nf-weblog@1.2.0', 'nf-weblog@1.2.0'),
])
def test_adds_the_weblog_plugin_to_the_default_plugins_of_the_run(wrapper, default_plugins, expected):
    wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                NXF_PLUGINS_DEFAULT=default_plugins)

    assert wrapper.plugins() == expected


def test_keeps_the_default_plugins_disabled_with_a_warning(wrapper):
    result = wrapper.run('run', 'main.nf', CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true',
                         NXF_PLUGINS_DEFAULT='false')

    assert wrapper.plugins() == 'false'
    assert 'NXF_PLUGINS_DEFAULT=false' in result.stdout


@pytest.mark.parametrize('env', [
    dict(),
    dict(CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='false'),
    dict(CP_NF_WEBLOG_HANDLER_ENABLED='1', STUB_HANDLER_RUNNING='true', CP_NF_WEBLOG_PLUGIN=''),
])
def test_does_not_set_the_default_plugins_without_the_weblog_or_its_plugin(wrapper, env):
    wrapper.run('run', 'main.nf', **env)

    assert wrapper.plugins() == '<unset>'
