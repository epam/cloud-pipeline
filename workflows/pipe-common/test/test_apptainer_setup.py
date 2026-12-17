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

# Covers the installation of Apptainer by workflows/pipe-common/shell/apptainer_setup. Runs the script with bash,
# with the absolute paths it uses replaced by temporary ones. which_pkg_manager, yum, apt-get, wget, tar, curl, jq,
# apptainer_root_capabilities, motd_setup and the pipe_log_* commands are replaced by stubs, which record their calls.
# The tar stub unpacks a distribution whose bin/apptainer is a stub too. The script looks for mksquashfs under a stub
# name, so the mksquashfs of the host does not matter.

import json
import os
import stat
import subprocess

import pytest

APPTAINER_SETUP = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'shell',
                               'apptainer_setup')

RECORDING_STUB = '''#!/bin/bash
printf '%s\\n' "$(basename "$0") $*" >> "$CALLS"
'''

WHICH_PKG_MANAGER_STUB = RECORDING_STUB + 'echo "$STUB_PKG_MANAGER"\n'

# apt-get install fails once if STUB_APT_FAILS_ONCE is set, as with stale package lists
APT_GET_STUB = RECORDING_STUB + '''if [ "$1" == "install" ] && [ -n "$STUB_APT_FAILS_ONCE" ] \\
        && [ ! -f "$STUB_APT_FAILS_ONCE" ]; then
    touch "$STUB_APT_FAILS_ONCE"
    exit 100
fi
exit 0
'''

# wget -q <url> -O <file>; STUB_WGET_FAILS: the download fails
WGET_STUB = RECORDING_STUB + '''[ "$STUB_WGET_FAILS" == "true" ] && exit 8
echo distribution > "$4"
'''

# tar -zxf <file> -C <dir>: a distribution with a bin/apptainer stub, which records its calls and prints its version.
# STUB_TAR_EMPTY: the tarball has no apptainer folder
TAR_STUB = RECORDING_STUB + '''[ "$STUB_TAR_EMPTY" == "true" ] && exit 0
mkdir -p "$4/apptainer/bin"
cat > "$4/apptainer/bin/apptainer" <<'EOF'
#!/bin/bash
printf '%s\\n' "apptainer $*" >> "$CALLS"
[ "$1" == "--version" ] && echo "apptainer version 1.6.1"
exit 0
EOF
chmod +x "$4/apptainer/bin/apptainer"
for name in singularity run-singularity; do
    ln -s apptainer "$4/apptainer/bin/$name"
done
'''

# apptainer_root_capabilities <apptainer>: STUB_ROOT_CAPABILITIES_FAIL, it fails
ROOT_CAPABILITIES_STUB = RECORDING_STUB + '''if [ "$STUB_ROOT_CAPABILITIES_FAIL" == "true" ]; then
    echo "no capabilities"
    exit 1
fi
echo "Root keeps all the capabilities in the containers"
'''

# curl ... <api>/dockerRegistry/loadCerts: the certificates of the registries, from STUB_CERTS
CURL_STUB = RECORDING_STUB + 'echo "$STUB_CERTS"\n'

# The two filters of the script: '.payload | keys[]' and '.payload."<registry>"'
JQ_STUB = '''#!/usr/bin/env python3
import json, sys
payload = json.load(sys.stdin)['payload']
query = sys.argv[-1]
if query == '.payload | keys[]':
    print('\\n'.join(sorted(payload)))
else:
    print(payload[query.split('"')[1]])
'''

CERTS = {'payload': {'registry.example.com:443': 'CERT-A', 'other.example.com': 'CERT-B'}}


def _stub(directory, name, body):
    stub = directory.join(name)
    stub.write(body)
    os.chmod(str(stub), stat.S_IRWXU)


@pytest.fixture
def apptainer_setup(tmpdir):
    stub_bin = tmpdir.mkdir('stub-bin')
    for name in ('yum', 'motd_setup', 'pipe_log_info', 'pipe_log_warn', 'pipe_log_success', 'pipe_log_fail'):
        _stub(stub_bin, name, RECORDING_STUB)
    _stub(stub_bin, 'apptainer_root_capabilities', ROOT_CAPABILITIES_STUB)
    _stub(stub_bin, 'which_pkg_manager', WHICH_PKG_MANAGER_STUB)
    _stub(stub_bin, 'apt-get', APT_GET_STUB)
    _stub(stub_bin, 'wget', WGET_STUB)
    _stub(stub_bin, 'tar', TAR_STUB)
    _stub(stub_bin, 'curl', CURL_STUB)
    _stub(stub_bin, 'jq', JQ_STUB)
    usr_bin = tmpdir.mkdir('cp-usr-bin')
    usr_local_bin = tmpdir.mkdir('usr-local-bin')
    calls = tmpdir.join('calls')
    with open(APPTAINER_SETUP) as f:
        script = f.read() \
            .replace('command -v mksquashfs', 'command -v stub-mksquashfs') \
            .replace('/var/lib/apptainer-tmp', str(tmpdir.join('apptainer-tmp'))) \
            .replace('/var/lib/apptainer', str(tmpdir.join('apptainer'))) \
            .replace('/tmp/apptainer.tgz', str(tmpdir.join('apptainer.tgz'))) \
            .replace('/usr/local/bin', str(usr_local_bin)) \
            .replace('/etc/ssl/certs', str(tmpdir.join('certs')))

    def run(pkg_manager='yum', mksquashfs=False, **variables):
        if mksquashfs:
            _stub(stub_bin, 'stub-mksquashfs', '#!/bin/bash\n')
        env = {
            'PATH': str(stub_bin) + os.pathsep + os.environ['PATH'],
            'CALLS': str(calls),
            'CP_USR_BIN': str(usr_bin),
            'CP_ENV_FILE_TO_SOURCE': str(tmpdir.join('cp_env.sh')),
            'GLOBAL_DISTRIBUTION_URL': 'https://dist.example.com/',
            'STUB_PKG_MANAGER': pkg_manager,
            'STUB_CERTS': json.dumps(CERTS)
        }
        env.update(variables)
        exit_code = subprocess.call(['bash', '-c', script], env=env)
        return exit_code, calls.read().splitlines() if calls.exists() else []

    run.tmpdir = tmpdir
    run.usr_bin = usr_bin
    run.usr_local_bin = usr_local_bin
    return run


def _called(calls, prefix):
    return [call for call in calls if call.startswith(prefix)]


def _link(directory, name):
    path = str(directory.join(name))
    return os.readlink(path) if os.path.islink(path) else None


def test_squashfs_tools_are_installed_with_yum(apptainer_setup):
    exit_code, calls = apptainer_setup('yum')

    assert exit_code == 0
    assert 'yum install squashfs-tools -y -q' in calls


def test_squashfs_tools_are_installed_with_apt_from_any_release(apptainer_setup):
    # "-t stable", as singularity_setup has it, fails where the platform's apt repository is no source
    exit_code, calls = apptainer_setup('apt')

    assert exit_code == 0
    assert 'apt-get install squashfs-tools -y -qq' in calls
    assert not [call for call in _called(calls, 'apt-get ') if '-t stable' in call]


def test_apt_install_is_retried_after_an_update(apptainer_setup):
    exit_code, calls = apptainer_setup('apt', STUB_APT_FAILS_ONCE=str(apptainer_setup.tmpdir.join('apt-failed')))

    assert exit_code == 0
    assert _called(calls, 'apt-get ') == ['apt-get install squashfs-tools -y -qq', 'apt-get update -qq',
                                          'apt-get install squashfs-tools -y -qq']


def test_squashfs_tools_are_not_installed_if_mksquashfs_is_there(apptainer_setup):
    exit_code, calls = apptainer_setup('yum', mksquashfs=True)

    assert exit_code == 0
    assert not _called(calls, 'yum ')
    assert not _called(calls, 'which_pkg_manager')


def test_unknown_package_manager_fails(apptainer_setup):
    exit_code, calls = apptainer_setup('zypper')

    assert exit_code == 1
    assert _called(calls, 'pipe_log_fail Unknown package manager: zypper')
    assert not _called(calls, 'wget ')


def test_the_distribution_of_the_platform_is_downloaded_by_default(apptainer_setup):
    exit_code, calls = apptainer_setup()

    assert _called(calls, 'wget -q https://dist.example.com/tools/apptainer/1.6.1/apptainer.tgz -O ')


def test_the_distribution_url_can_be_overridden(apptainer_setup):
    exit_code, calls = apptainer_setup(CP_APPTAINER_DISTR_URL='https://mirror.example.com/apptainer.tgz')

    assert _called(calls, 'wget -q https://mirror.example.com/apptainer.tgz -O ')


def test_apptainer_is_installed_and_linked(apptainer_setup):
    exit_code, calls = apptainer_setup()

    install_path = str(apptainer_setup.tmpdir.join('apptainer'))
    assert exit_code == 0
    assert os.path.isfile(os.path.join(install_path, 'bin', 'apptainer'))
    assert not apptainer_setup.tmpdir.join('apptainer-tmp').exists()
    assert not apptainer_setup.tmpdir.join('apptainer.tgz').exists()
    for directory in (apptainer_setup.usr_bin, apptainer_setup.usr_local_bin):
        for name in ('apptainer', 'singularity', 'run-singularity'):
            assert _link(directory, name) == os.path.join(install_path, 'bin', name)
    assert 'pipe_log_success Apptainer successfully installed (version: apptainer version 1.6.1) SetupApptainer' \
        in calls


def test_singularity_command_stays_singularity_if_it_is_requested_too(apptainer_setup):
    for directory in (apptainer_setup.usr_bin, apptainer_setup.usr_local_bin):
        os.symlink('/var/lib/singularity/bin/singularity', str(directory.join('singularity')))

    exit_code, calls = apptainer_setup(CP_CAP_SINGULARITY='true')

    assert exit_code == 0
    for directory in (apptainer_setup.usr_bin, apptainer_setup.usr_local_bin):
        assert _link(directory, 'singularity') == '/var/lib/singularity/bin/singularity'
        assert _link(directory, 'apptainer') == str(apptainer_setup.tmpdir.join('apptainer', 'bin', 'apptainer'))


def test_registry_credentials_go_to_the_environment_of_the_run(apptainer_setup):
    exit_code, calls = apptainer_setup(OWNER='user1', API_TOKEN='token1')

    env_file = apptainer_setup.tmpdir.join('cp_env.sh').read().splitlines()
    assert 'export APPTAINER_DOCKER_USERNAME="user1"' in env_file
    assert 'export APPTAINER_DOCKER_PASSWORD="token1"' in env_file


def test_registry_certificates_are_written(apptainer_setup):
    exit_code, calls = apptainer_setup(OWNER='user1', API_TOKEN='token1', API='https://cp.example.com/pipeline/restapi')

    certs = apptainer_setup.tmpdir.join('certs')
    assert exit_code == 0
    assert certs.join('registry.example.com:443.pem').read().strip() == 'CERT-A'
    assert certs.join('other.example.com.pem').read().strip() == 'CERT-B'
    load_certs = 'https://cp.example.com/pipeline/restapi/dockerRegistry/loadCerts'
    assert [call for call in _called(calls, 'curl ') if load_certs in call]


def test_without_an_api_token_there_are_no_credentials(apptainer_setup):
    exit_code, calls = apptainer_setup(OWNER='user1')

    assert exit_code == 0
    assert not apptainer_setup.tmpdir.join('cp_env.sh').exists()
    assert not _called(calls, 'curl ')
    assert _called(calls, 'pipe_log_warn OWNER or API_TOKEN are not set')


def test_host_file_systems_are_mounted_only_if_requested(apptainer_setup):
    exit_code, calls = apptainer_setup()
    assert not _called(calls, 'apptainer config ')

    exit_code, calls = apptainer_setup(CP_CAP_APPTAINER_MOUNT_FS='true')
    assert 'apptainer config global --set mount hostfs yes' in calls


def test_failed_download_keeps_the_installed_apptainer(apptainer_setup):
    installed = apptainer_setup.tmpdir.mkdir('apptainer').join('installed')
    installed.write('')

    exit_code, calls = apptainer_setup(STUB_WGET_FAILS='true')

    assert exit_code == 1
    assert installed.exists()
    assert _called(calls, 'pipe_log_fail Cannot download Apptainer distribution from ')
    assert not _called(calls, 'pipe_log_success ')


def test_distribution_without_apptainer_keeps_the_installed_apptainer(apptainer_setup):
    installed = apptainer_setup.tmpdir.mkdir('apptainer').join('installed')
    installed.write('')

    exit_code, calls = apptainer_setup(STUB_TAR_EMPTY='true')

    assert exit_code == 1
    assert installed.exists()
    assert not apptainer_setup.tmpdir.join('apptainer-tmp').exists()
    assert _called(calls, 'pipe_log_fail Cannot unpack Apptainer distribution ')


def test_root_capabilities_are_configured_for_the_installed_apptainer(apptainer_setup):
    exit_code, calls = apptainer_setup()

    apptainer = str(apptainer_setup.tmpdir.join('apptainer', 'bin', 'apptainer'))
    assert exit_code == 0
    assert 'apptainer_root_capabilities ' + apptainer in calls
    assert 'pipe_log_info Root keeps all the capabilities in the containers SetupApptainer' in calls


def test_root_capabilities_that_cannot_be_configured_only_warn(apptainer_setup):
    exit_code, calls = apptainer_setup(STUB_ROOT_CAPABILITIES_FAIL='true')

    assert exit_code == 0
    assert _called(calls, 'pipe_log_warn Cannot configure the capabilities of root, the containers may not start '
                          'as root: no capabilities')
    assert _called(calls, 'pipe_log_success ')
