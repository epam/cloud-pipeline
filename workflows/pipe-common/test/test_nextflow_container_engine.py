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

# Covers the container engine that deploy/docker/cp-tools/base/nextflow/nextflow, the nextflow wrapper of the
# Nextflow tool image, configures from the run capabilities: Apptainer, Singularity or Docker in Docker. Runs the
# "Executor parameters" section of the wrapper with bash, writing the config into a temporary NXF_HOME;
# nvidia-smi is a stub that fails, as on a node without a GPU.

import os
import stat
import subprocess

import pytest

NEXTFLOW_WRAPPER = os.path.join(
    os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))),
    'deploy', 'docker', 'cp-tools', 'base', 'nextflow', 'nextflow')

SECTION_START = '# Executor parameters\n'
SECTION_END = '\ngenerate_extra_nf_config_option\n'


def _section():
    with open(NEXTFLOW_WRAPPER) as f:
        text = f.read()
    start = text.index(SECTION_START)
    return text[start:text.index(SECTION_END, start)]


@pytest.fixture
def nextflow_config(tmpdir):
    stub_bin = tmpdir.mkdir('stub-bin')
    nvidia_smi = stub_bin.join('nvidia-smi')
    nvidia_smi.write('#!/bin/bash\nexit 1\n')
    os.chmod(str(nvidia_smi), stat.S_IRWXU)

    def run(**capabilities):
        env = {
            'PATH': str(stub_bin) + os.pathsep + os.environ['PATH'],
            'NXF_HOME': str(tmpdir.join('nxf-home'))
        }
        env.update(capabilities)
        subprocess.check_call(['bash', '-c', _section()], env=env)
        config = tmpdir.join('nxf-home', 'config')
        return config.read().splitlines() if config.exists() else []

    return run


def test_apptainer_is_enabled(nextflow_config):
    assert nextflow_config(CP_CAP_APPTAINER='true') == ['apptainer.enabled = true']


def test_apptainer_wins_over_singularity_and_docker(nextflow_config):
    config = nextflow_config(CP_CAP_APPTAINER='true', CP_CAP_SINGULARITY='true', CP_CAP_DIND_CONTAINER='true')

    assert config == ['apptainer.enabled = true']


def test_singularity_is_enabled_without_apptainer(nextflow_config):
    assert nextflow_config(CP_CAP_SINGULARITY='true', CP_CAP_APPTAINER='false') == ['singularity.enabled = true']


def test_docker_is_enabled_without_apptainer_and_singularity(nextflow_config):
    config = nextflow_config(CP_CAP_DIND_CONTAINER='true')

    assert config[0] == 'docker.enabled = true'
    assert not [line for line in config if 'apptainer' in line or 'singularity' in line]


def test_no_container_engine_without_capabilities(nextflow_config):
    assert nextflow_config() == []
