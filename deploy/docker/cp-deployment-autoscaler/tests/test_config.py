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

import pytest

from autoscaler.config import MissingConfigurationParameterError, InvalidConfigurationParameterError


def test_namespace_taints_and_mount_point_are_read(configuration):
    assert configuration.target.namespace == 'my-app'
    assert configuration.target.taints == ['my-app/app=true:NoSchedule']
    assert configuration.node.fs_mount_point == '/opt'


def test_namespace_taints_and_mount_point_defaults(configuration_factory):
    configuration = configuration_factory(remove=['target.namespace', 'target.taints',
                                                  'node.fs_mount_point', 'node.aws_fs_url'])
    assert configuration.target.namespace == 'default'
    assert configuration.target.taints == []
    assert configuration.node.fs_mount_point == '/opt'
    assert configuration.node.aws_fs_url == ''
    assert configuration.node.global_distribution_url == \
        'https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/'


def test_explicit_zero_is_not_replaced_by_default(configuration):
    assert configuration.trigger.cluster_nodes_per_target_replicas == 0


def test_missing_number_gets_default(configuration):
    assert configuration.trigger.memory_pressured_nodes == 0
    assert configuration.limit.min_scale_interval == 300
    assert configuration.timeout.scale_up_node_timeout == 900


def test_missing_required_string_raises(configuration_factory):
    with pytest.raises(MissingConfigurationParameterError):
        configuration_factory(remove=['instance.instance_image'])


def test_missing_required_list_raises(configuration_factory):
    with pytest.raises(MissingConfigurationParameterError):
        configuration_factory(remove=['target.deployments'])


@pytest.mark.parametrize('taint', ['my-app/app=true:NoSchedule', 'dedicated:NoExecute', 'a.b/c=:PreferNoSchedule'])
def test_valid_taints(configuration_factory, taint):
    assert configuration_factory(update={'target.taints': [taint]}).target.taints == [taint]


@pytest.mark.parametrize('taints', ['my-app/app=true:NoSchedule', ['my-app/app=true'], ['x=y:Never'],
                                    ['x=y:NoSchedule --kubeconfig=/tmp/x'], ['x=$(id):NoSchedule']])
def test_invalid_taints_raise(configuration_factory, taints):
    with pytest.raises(InvalidConfigurationParameterError):
        configuration_factory(update={'target.taints': taints})


def test_well_known_hosts_and_registry_certs_default_to_none(configuration):
    assert configuration.node.well_known_hosts == []
    assert configuration.node.docker_registry_certs == {}


def test_well_known_hosts_are_read(configuration_factory):
    hosts = [{'host': 'registry.example.com', 'ip': '10.0.0.5'}, {'host': 'api', 'ip': 'fd00::1'}]
    assert configuration_factory(update={'node.well_known_hosts': hosts}).node.well_known_hosts == hosts


@pytest.mark.parametrize('hosts', [
    {'host': 'registry.example.com', 'ip': '10.0.0.5'},
    [{'host': 'registry.example.com'}],
    [{'host': 'registry.example.com', 'ip': '10.0.0.500'}],
    [{'host': 'registry.example.com; reboot', 'ip': '10.0.0.5'}],
    [{'host': 'registry.example.com\n10.0.0.6 other', 'ip': '10.0.0.5'}],
    [{'host': '-registry', 'ip': '10.0.0.5'}],
])
def test_invalid_well_known_hosts_raise(configuration_factory, hosts):
    with pytest.raises(InvalidConfigurationParameterError):
        configuration_factory(update={'node.well_known_hosts': hosts})


def test_registry_certs_are_read(configuration_factory):
    certs = {'registry.example.com:443': '/etc/docker-registry-certs/registry.crt',
             'other.example.com': '/etc/docker-registry-certs/other.crt'}
    assert configuration_factory(update={'node.docker_registry_certs': certs}).node.docker_registry_certs == certs


@pytest.mark.parametrize('certs', [
    ['/etc/docker-registry-certs/registry.crt'],
    {'../../etc:443': '/etc/docker-registry-certs/registry.crt'},
    {'registry.example.com/x': '/etc/docker-registry-certs/registry.crt'},
    {'registry.example.com:443': ''},
])
def test_invalid_registry_certs_raise(configuration_factory, certs):
    with pytest.raises(InvalidConfigurationParameterError):
        configuration_factory(update={'node.docker_registry_certs': certs})


@pytest.mark.parametrize('parameter', ['timeout.scale_up_node_delay', 'timeout.scale_up_instance_delay',
                                       'timeout.scale_down_node_delay', 'timeout.scale_up_node_timeout',
                                       'timeout.scale_up_instance_timeout', 'timeout.scale_down_node_timeout'])
@pytest.mark.parametrize('value', [0, -10, '10', True])
def test_timeouts_and_delays_shall_be_positive_numbers(configuration_factory, parameter, value):
    with pytest.raises(InvalidConfigurationParameterError):
        configuration_factory(update={parameter: value})


@pytest.mark.parametrize('mount_point', ['/opt', '/mnt/shared-fs', '/data/fs_1.2'])
def test_valid_mount_points(configuration_factory, mount_point):
    assert configuration_factory(update={'node.fs_mount_point': mount_point}).node.fs_mount_point == mount_point


@pytest.mark.parametrize('mount_point', ['opt', '/opt"; reboot; "', '/opt fs', '/opt/$(id)', ''])
def test_invalid_mount_points_raise(configuration_factory, mount_point):
    with pytest.raises(InvalidConfigurationParameterError):
        configuration_factory(update={'node.fs_mount_point': mount_point})


@pytest.mark.parametrize('url', ['https://bucket.s3.eu-west-1.amazonaws.com/', 'https://distr.example.com:8443/cp/',
                                 'https://distr_host/', 'https://[fd00::1]/distr/', 'https://distr.example.com/a+b@c?x=1'])
def test_valid_distribution_urls(configuration_factory, url):
    assert configuration_factory(update={'node.global_distribution_url': url}).node.global_distribution_url == url


@pytest.mark.parametrize('url', ['http://distr.example.com/', 'ftp://distr.example.com/',
                                 'https://distr.example.com/"; reboot; "', 'https://distr.example.com/$(id)',
                                 'https://distr.example.com/a b', 'https://', ''])
def test_invalid_distribution_urls_raise(configuration_factory, url):
    with pytest.raises(InvalidConfigurationParameterError):
        configuration_factory(update={'node.global_distribution_url': url})
