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

# workflows/pipe-common/shell/proc_monitor_setup is a standalone script (not a function inside launch.sh,
# unlike test_launch_apt_repo.py's subject), so this reads its source directly and substitutes the
# hardcoded /opt/aws/amazon-cloudwatch-agent path for a temp root - the same technique
# test_launch_apt_repo.py uses for /etc and /usr/lib/apt - then runs the result with bash.

import json
import os
import re
import stat
import subprocess
import time

import pytest

SCRIPT_PATH = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                            'shell', 'proc_monitor_setup')

CW_AGENT_HOME = '/opt/aws/amazon-cloudwatch-agent'
CW_AGENT_HOME_RE = re.compile(re.escape(CW_AGENT_HOME))

PROFILE_NAME = 'proc-monitor'
AWS_CONFIG_WITH_PROFILE = '[profile %s]\nregion = us-east-1\ncredential_process = /bin/true\n' % PROFILE_NAME
DEFAULT_METRICS = 'pattern=python:cpu_usage,memory_rss'

# Logs its invocation and the credential env vars it was started with
AGENT_STUB = '''#!/bin/bash
echo "agent $* AWS_PROFILE=$AWS_PROFILE AWS_CONFIG_FILE=$AWS_CONFIG_FILE AWS_SDK_LOAD_CONFIG=$AWS_SDK_LOAD_CONFIG" >> "$STUB_LOG"
'''
TRANSLATOR_STUB = '#!/bin/bash\necho "config-translator $*" >> "$STUB_LOG"\n'
# curl that "succeeds" without touching the network - only used by the install-path tests that pre-create
# the binaries anyway, or by the one test that wants curl to fail
CURL_OK_STUB = '#!/bin/bash\nexit 0\n'
CURL_FAIL_STUB = '#!/bin/bash\nexit 1\n'
CURL_FAIL_LOG_STUB = '#!/bin/bash\necho "curl $*" >> "$STUB_LOG"\nexit 1\n'
# Only "succeeds" for a URL naming AWS's own bucket - simulates the mirror not having the package yet
CURL_SUCCEED_ONLY_FOR_AWS_STUB = '''#!/bin/bash
echo "curl $*" >> "$STUB_LOG"
for arg in "$@"; do
    case "$arg" in
        *amazoncloudwatch-agent.s3.amazonaws.com*) exit 0 ;;
    esac
done
exit 1
'''
CURL_LOG_STUB = '#!/bin/bash\necho "curl $*" >> "$STUB_LOG"\nexit 0\n'
# Logs every call, but fails for a URL naming the custom mirror and succeeds for anything else -
# simulates a stale/unreachable custom CP_PROC_MONITOR_AGENT_URL with AWS's own bucket still reachable
CURL_FAIL_CUSTOM_MIRROR_STUB = '''#!/bin/bash
echo "curl $*" >> "$STUB_LOG"
for arg in "$@"; do
    case "$arg" in
        *example.internal*) exit 1 ;;
    esac
done
exit 0
'''


def _read(path):
    with open(path) as f:
        return f.read()


def _write(path, text):
    with open(path, 'w') as f:
        f.write(text)


def _stub(path, body):
    _write(path, body)
    os.chmod(path, stat.S_IRWXU)


def _wait_until(predicate, timeout=2.0, interval=0.05):
    deadline = time.time() + timeout
    while time.time() < deadline:
        if predicate():
            return True
        time.sleep(interval)
    return predicate()


class Run(object):

    def __init__(self, tmpdir):
        self.agent_root = str(tmpdir.join('agent-root'))
        self.home = str(tmpdir.join('home'))
        self.log_dir = str(tmpdir.join('log-dir'))
        os.makedirs(os.path.join(self.agent_root, 'bin'))
        os.makedirs(os.path.join(self.home, '.aws'))
        os.makedirs(self.log_dir)
        self.log = str(tmpdir.join('calls.log'))
        self.stub_bin = str(tmpdir.mkdir('stub-bin'))
        _stub(os.path.join(self.stub_bin, 'curl'), CURL_OK_STUB)
        self.script = CW_AGENT_HOME_RE.sub(lambda match: self.agent_root, _read(SCRIPT_PATH))
        assert CW_AGENT_HOME_RE.search(self.script) is None

    def agent_path(self, *parts):
        return os.path.join(self.agent_root, *parts)

    def config_fragment_path(self):
        return self.agent_path('etc', 'amazon-cloudwatch-agent.d', 'proc-monitor.json.tmp')

    def write_aws_config(self, content):
        _write(os.path.join(self.home, '.aws', 'config'), content)

    def install_binaries(self, translator_body=TRANSLATOR_STUB, agent_body=AGENT_STUB):
        _stub(self.agent_path('bin', 'config-translator'), translator_body)
        _stub(self.agent_path('bin', 'amazon-cloudwatch-agent'), agent_body)

    def fail_curl(self):
        _stub(os.path.join(self.stub_bin, 'curl'), CURL_FAIL_STUB)

    def fail_curl_logging_calls(self):
        _stub(os.path.join(self.stub_bin, 'curl'), CURL_FAIL_LOG_STUB)

    def log_curl(self):
        _stub(os.path.join(self.stub_bin, 'curl'), CURL_LOG_STUB)

    def fail_curl_for_custom_mirror_only(self):
        _stub(os.path.join(self.stub_bin, 'curl'), CURL_FAIL_CUSTOM_MIRROR_STUB)

    def succeed_curl_only_for_aws(self):
        _stub(os.path.join(self.stub_bin, 'curl'), CURL_SUCCEED_ONLY_FOR_AWS_STUB)

    def calls(self):
        return _read(self.log).splitlines() if os.path.exists(self.log) else []

    def wait_for_call(self, prefix):
        return _wait_until(lambda: any(call.startswith(prefix) for call in self.calls()))

    def __call__(self, **env):
        run_env = {'PATH': self.stub_bin + os.pathsep + os.environ.get('PATH', ''),
                   'HOME': self.home, 'STUB_LOG': self.log, 'LOG_DIR': self.log_dir,
                   'CLOUD_PROVIDER': 'AWS', 'RUN_ID': '12345', 'CP_PROC_MONITOR_METRICS': DEFAULT_METRICS}
        run_env.update(env)
        proc = subprocess.Popen(['bash', '-c', self.script], env=run_env, stdout=subprocess.PIPE,
                                 stderr=subprocess.PIPE, universal_newlines=True)
        stdout, stderr = proc.communicate()
        assert proc.returncode == 0, stderr
        return stdout


@pytest.fixture
def run(tmpdir):
    return Run(tmpdir)


def _assert_nothing_happened(run):
    assert run.calls() == []
    assert not os.path.exists(run.config_fragment_path())
    assert not os.path.exists(run.agent_path('etc', 'common-config.toml'))


# --- 3.1 Guard ---

def test_disabled_flag_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CP_PROC_MONITOR_DISABLED='true')
    assert 'CP_PROC_MONITOR_DISABLED' in stdout
    _assert_nothing_happened(run)


def test_non_aws_cloud_provider_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CLOUD_PROVIDER='AZURE')
    assert 'not AWS' in stdout
    _assert_nothing_happened(run)


def test_empty_metrics_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CP_PROC_MONITOR_METRICS='')
    assert 'CP_PROC_MONITOR_METRICS is empty' in stdout
    _assert_nothing_happened(run)


# --- 3.3 Profile ---

def test_missing_aws_config_file_skips_silently(run):
    stdout = run()
    assert PROFILE_NAME in stdout
    _assert_nothing_happened(run)


def test_profile_not_present_in_aws_config_skips_silently(run):
    run.write_aws_config('[profile some-other-profile]\nregion = us-east-1\n')
    stdout = run()
    assert PROFILE_NAME in stdout
    _assert_nothing_happened(run)


def test_custom_profile_name_is_honored(run):
    run.write_aws_config('[profile custom]\nregion = us-east-1\ncredential_process = /bin/true\n')
    run.install_binaries()
    run(CP_PROC_MONITOR_PROFILE='custom')
    run.wait_for_call('agent ')
    agent_call = next(call for call in run.calls() if call.startswith('agent '))
    assert 'AWS_PROFILE=custom' in agent_call


# --- 3.5 Parsing CP_PROC_MONITOR_METRICS ---

def test_malformed_entry_without_colon_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CP_PROC_MONITOR_METRICS='python_cpu_usage')
    assert 'malformed' in stdout
    _assert_nothing_happened(run)


def test_unknown_kind_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CP_PROC_MONITOR_METRICS='foo=python:cpu_usage')
    assert "unknown" in stdout and "kind 'foo'" in stdout
    _assert_nothing_happened(run)


def test_unknown_measurement_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CP_PROC_MONITOR_METRICS='pattern=python:bogus_measurement')
    assert "unknown procstat measurement 'bogus_measurement'" in stdout
    _assert_nothing_happened(run)


def test_default_kind_is_pattern(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    run(CP_PROC_MONITOR_METRICS='python:cpu_usage')
    config = json.loads(_read(run.config_fragment_path()))
    procstat = config['metrics']['metrics_collected']['procstat']
    assert procstat == [{'pattern': 'python', 'measurement': ['cpu_usage'],
                          'append_dimensions': {'RunID': '12345'}}]


def test_multiple_entries_and_explicit_kinds_are_all_translated(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    metrics = 'pattern=python:cpu_usage,memory_rss exe=agent:cpu_time pidfile=/var/run/x.pid:read_bytes'
    run(CP_PROC_MONITOR_METRICS=metrics, RUN_ID='777')
    config = json.loads(_read(run.config_fragment_path()))
    procstat = config['metrics']['metrics_collected']['procstat']
    assert procstat == [
        {'pattern': 'python', 'measurement': ['cpu_usage', 'memory_rss'], 'append_dimensions': {'RunID': '777'}},
        {'exe': 'agent', 'measurement': ['cpu_time'], 'append_dimensions': {'RunID': '777'}},
        {'pid_file': '/var/run/x.pid', 'measurement': ['read_bytes'], 'append_dimensions': {'RunID': '777'}},
    ]
    assert config['metrics']['namespace'] == 'CloudPipeline/Runs'


def test_cloud_namespace_can_be_overridden(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    run(CP_PROC_MONITOR_METRICS_CLOUD_NAMESPACE='Custom/Namespace')
    config = json.loads(_read(run.config_fragment_path()))
    assert config['metrics']['namespace'] == 'Custom/Namespace'


def test_per_entry_collection_interval_is_honored(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    metrics = 'pattern=python:cpu_usage:10 exe=agent:cpu_time'
    run(CP_PROC_MONITOR_METRICS=metrics)
    config = json.loads(_read(run.config_fragment_path()))
    procstat = config['metrics']['metrics_collected']['procstat']
    assert procstat == [
        {'pattern': 'python', 'metrics_collection_interval': 10, 'measurement': ['cpu_usage'],
         'append_dimensions': {'RunID': '12345'}},
        {'exe': 'agent', 'measurement': ['cpu_time'], 'append_dimensions': {'RunID': '12345'}},
    ]


def test_collection_interval_that_is_not_a_positive_integer_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CP_PROC_MONITOR_METRICS='pattern=python:cpu_usage:0')
    assert "interval '0'" in stdout
    _assert_nothing_happened(run)


def test_selector_with_quote_and_backslash_is_escaped_correctly(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    selector = 'weird"name\\with\\backslashes'
    run(CP_PROC_MONITOR_METRICS='pattern=%s:cpu_usage' % selector)
    config = json.loads(_read(run.config_fragment_path()))
    procstat = config['metrics']['metrics_collected']['procstat']
    assert procstat == [{'pattern': selector, 'measurement': ['cpu_usage'], 'append_dimensions': {'RunID': '12345'}}]


def test_selector_equal_to_an_echo_option_is_not_swallowed(run):
    # `echo -n "-e"` prints nothing: proc_monitor_json_escape must use printf, not `echo -n`, or a
    # selector/RunID equal to exactly "-e"/"-n"/"-E" is silently escaped away to an empty string.
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    run(CP_PROC_MONITOR_METRICS='pattern=-e:cpu_usage', RUN_ID='-n')
    config = json.loads(_read(run.config_fragment_path()))
    procstat = config['metrics']['metrics_collected']['procstat']
    assert procstat == [{'pattern': '-e', 'measurement': ['cpu_usage'], 'append_dimensions': {'RunID': '-n'}}]


def test_glob_characters_in_a_selector_are_not_expanded(run, tmpdir):
    # CP_PROC_MONITOR_METRICS entries are split into words unquoted, so a whole "kind=selector:measurement"
    # token containing a glob character must not be expanded against the filesystem - pathname expansion
    # matches the entire word, not just the selector substring, so the decoy file has to be named after
    # the whole token for this to actually exercise the risk.
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    decoy = tmpdir.join('pidfile=myapp123.pid:cpu_usage')
    decoy.write('')
    literal_selector = 'myapp*.pid'
    proc = subprocess.Popen(['bash', '-c', run.script], cwd=str(tmpdir),
                             env={'PATH': run.stub_bin + os.pathsep + os.environ.get('PATH', ''),
                                  'HOME': run.home, 'STUB_LOG': run.log, 'LOG_DIR': run.log_dir,
                                  'CLOUD_PROVIDER': 'AWS', 'RUN_ID': '12345',
                                  'CP_PROC_MONITOR_METRICS': 'pidfile=%s:cpu_usage' % literal_selector},
                             stdout=subprocess.PIPE, stderr=subprocess.PIPE, universal_newlines=True)
    stdout, stderr = proc.communicate()
    assert proc.returncode == 0, stderr
    config = json.loads(_read(run.config_fragment_path()))
    procstat = config['metrics']['metrics_collected']['procstat']
    assert procstat == [{'pid_file': literal_selector, 'measurement': ['cpu_usage'],
                          'append_dimensions': {'RunID': '12345'}}]


# --- 3.4 Binary install ---

def test_binary_already_present_is_not_reinstalled(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    run.fail_curl()
    run()
    assert run.wait_for_call('agent ')


def test_binary_missing_and_install_failing_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.fail_curl()
    stdout = run(CP_OS_FAMILY='debian')
    assert 'could not be installed' in stdout
    _assert_nothing_happened(run)


def test_unsupported_os_family_skips_silently(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    stdout = run(CP_OS_FAMILY='suse')
    assert 'could not be installed' in stdout
    _assert_nothing_happened(run)


def test_agent_distribution_url_can_be_overridden(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.log_curl()
    run(CP_OS_FAMILY='debian', CP_PROC_MONITOR_AGENT_URL='https://example.internal/mirror')
    curl_call = next(call for call in run.calls() if call.startswith('curl '))
    assert 'https://example.internal/mirror/debian/amd64/latest/amazon-cloudwatch-agent.deb' in curl_call


def test_agent_distribution_url_defaults_to_the_platform_distribution_tree(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.log_curl()
    run(CP_OS_FAMILY='rhel', GLOBAL_DISTRIBUTION_URL='https://cloud-pipeline-oss-builds.s3.amazonaws.com/')
    curl_call = next(call for call in run.calls() if call.startswith('curl '))
    assert ('https://cloud-pipeline-oss-builds.s3.amazonaws.com/tools/amazon-cloudwatch-agent'
            '/redhat/amd64/latest/amazon-cloudwatch-agent.rpm') in curl_call


def test_falls_back_to_aws_by_default_when_the_distribution_tree_has_no_package(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.succeed_curl_only_for_aws()
    run(CP_OS_FAMILY='debian', GLOBAL_DISTRIBUTION_URL='https://cloud-pipeline-oss-builds.s3.amazonaws.com/')
    calls = [call for call in run.calls() if call.startswith('curl ')]
    assert len(calls) == 2
    assert 'cloud-pipeline-oss-builds.s3.amazonaws.com/tools/amazon-cloudwatch-agent' in calls[0]
    assert 'https://amazoncloudwatch-agent.s3.amazonaws.com/debian/amd64/latest/amazon-cloudwatch-agent.deb' in calls[1]


def test_falls_back_to_aws_when_the_custom_mirror_fails(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.fail_curl_for_custom_mirror_only()
    run(CP_OS_FAMILY='debian', CP_PROC_MONITOR_AGENT_URL='https://example.internal/mirror')
    calls = [call for call in run.calls() if call.startswith('curl ')]
    assert len(calls) == 2
    assert 'https://example.internal/mirror/debian/amd64/latest/amazon-cloudwatch-agent.deb' in calls[0]
    assert 'https://amazoncloudwatch-agent.s3.amazonaws.com/debian/amd64/latest/amazon-cloudwatch-agent.deb' in calls[1]


def test_does_not_retry_aws_twice_when_agent_url_is_already_aws(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.fail_curl_logging_calls()
    stdout = run(CP_OS_FAMILY='debian', CP_PROC_MONITOR_AGENT_URL='https://amazoncloudwatch-agent.s3.amazonaws.com')
    assert 'could not be installed' in stdout
    assert len(run.calls()) == 1


# --- 3.7 Start without systemd / credentials mechanism ---

def test_happy_path_starts_agent_with_credential_process_env_vars_and_empty_common_config(run):
    run.write_aws_config(AWS_CONFIG_WITH_PROFILE)
    run.install_binaries()
    run()

    assert run.wait_for_call('config-translator ')
    translator_call = next(call for call in run.calls() if call.startswith('config-translator '))
    assert '-multi-config default' in translator_call
    assert '-input-dir %s' % run.agent_path('etc', 'amazon-cloudwatch-agent.d') in translator_call
    assert os.path.exists(run.config_fragment_path())

    assert run.wait_for_call('agent ')
    agent_call = next(call for call in run.calls() if call.startswith('agent '))
    assert 'AWS_PROFILE=%s' % PROFILE_NAME in agent_call
    assert 'AWS_CONFIG_FILE=%s' % os.path.join(run.home, '.aws', 'config') in agent_call
    assert 'AWS_SDK_LOAD_CONFIG=1' in agent_call

    assert _read(run.agent_path('etc', 'common-config.toml')) == ''
