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

import os
import sys
from unittest import mock

import pytest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), os.pardir))
import policy_manager  # noqa: E402

TEMPLATES = os.path.join(os.path.dirname(__file__), os.pardir, 'templates')
OWNER = 'User.Name@example.com'
CALICO = dict(group='crd.projectcalico.org', version='v1', namespace='default', plural='networkpolicies')


@pytest.fixture(autouse=True)
def local_templates(monkeypatch):
    for name, file_name in [('COMMON_NETPOL_TEMPLATE_PATH', 'common-run-policy-template.yaml'),
                            ('INTERNAL_NETPOL_TEMPLATE_PATH', 'internal-run-policy-template.yaml'),
                            ('SENSITIVE_NETPOL_TEMPLATE_PATH', 'sensitive-run-policy-template.yaml')]:
        monkeypatch.setattr(policy_manager, name, os.path.join(TEMPLATES, file_name))


@pytest.fixture
def cp_api(monkeypatch):
    responses = {}
    calls = []

    def cp_get(api_method, access_key=None):
        calls.append((api_method, access_key))
        return responses.get(api_method)

    monkeypatch.setattr(policy_manager, 'cp_get', cp_get)
    return responses, calls


@pytest.fixture
def kube(monkeypatch):
    api = mock.Mock()
    api.list_namespaced_custom_object.return_value = {'items': []}
    monkeypatch.setattr(policy_manager, 'get_custom_resource_api', lambda: api)
    return api


def with_file_shares(responses, *mount_roots):
    responses['user/token?name=' + OWNER] = {'token': 'user-token'}
    responses['datastorage/availableWithMounts'] = [{'shareMount': {'mountRoot': root}} for root in mount_roots]


@pytest.mark.parametrize('policy_type, name, selector', [
    ('common', '<POLICY_NAME_PREFIX>-runs-policy-non-sensitive',
     "owner == '{0}' && sensitive != 'true' && network_policy_type != 'internal'"),
    ('internal', '<POLICY_NAME_PREFIX>-runs-policy-internal',
     "owner == '{0}' && network_policy_type == 'internal'"),
    ('sensitive', '<POLICY_NAME_PREFIX>-runs-policy-sensitive',
     "owner == '{0}' && sensitive == 'true'"),
])
def test_renders_each_template_for_the_owner(cp_api, policy_type, name, selector):
    policy = policy_manager.create_policy_yaml_object(OWNER, policy_type)

    assert policy['apiVersion'] == 'crd.projectcalico.org/v1'
    assert policy['kind'] == 'NetworkPolicy'
    assert policy['metadata']['name'] == name
    assert policy['metadata']['labels']['owner'] == OWNER
    assert policy['metadata']['labels']['network_policy_type'] == policy_type
    assert policy['spec']['selector'] == selector.format(OWNER)


def test_common_policy_does_not_look_up_file_shares(cp_api):
    _, calls = cp_api

    policy = policy_manager.create_policy_yaml_object(OWNER, 'common')

    assert calls == []
    assert 'egress' not in policy['spec']


def test_internal_policy_allows_egress_to_the_owners_file_shares(cp_api):
    responses, calls = cp_api
    with_file_shares(responses, '10.0.0.7:/share', '10.0.0.5:/other', 'fs.example.com:/share', ':/empty', '')

    policy = policy_manager.create_policy_yaml_object(OWNER, 'internal')

    assert policy['spec']['egress'][-1] == {'action': 'Allow', 'destination': {'nets': ['10.0.0.5/32', '10.0.0.7/32']}}
    assert ('datastorage/availableWithMounts', 'user-token') in calls


def test_internal_policy_without_a_user_token_keeps_the_template_egress(cp_api):
    policy = policy_manager.create_policy_yaml_object(OWNER, 'internal')

    assert policy['spec']['egress'] == [
        {'action': 'Allow', 'destination': {'selector': "owner == '{}' && network_policy_type == 'internal'".format(OWNER)}}]


def test_create_policy_names_it_after_the_sanitized_owner(cp_api, kube):
    policy_manager.create_policy(OWNER, 'common')

    body = kube.create_namespaced_custom_object.call_args.kwargs['body']
    assert body['metadata']['name'] == 'user-name-example-com-runs-policy-non-sensitive'
    assert kube.create_namespaced_custom_object.call_args.kwargs == dict(CALICO, body=body)


def test_create_policy_adds_a_suffix_when_the_name_is_taken(cp_api, kube):
    kube.list_namespaced_custom_object.side_effect = [{'items': [{}]}, {'items': []}]

    policy_manager.create_policy(OWNER, 'common')

    name = kube.create_namespaced_custom_object.call_args.kwargs['body']['metadata']['name']
    assert name.startswith('user-name-example-com-runs-policy-non-sensitive-')
    assert len(name) == len('user-name-example-com-runs-policy-non-sensitive-') + 8


def stored_policy(policy_type, **spec_changes):
    policy = policy_manager.create_policy_yaml_object(OWNER, policy_type)
    policy['metadata']['name'] = 'stored-name'
    policy['spec'].update(spec_changes)
    return policy


def test_update_policy_ignores_fields_the_api_server_defaults(cp_api, kube):
    policy_manager.update_policy(OWNER, 'internal', stored_policy('internal', tier='default'))

    kube.patch_namespaced_custom_object.assert_not_called()


def test_update_policy_patches_a_changed_spec(cp_api, kube):
    responses, _ = cp_api
    actual = stored_policy('internal', tier='default')
    with_file_shares(responses, '10.0.0.5:/share')

    policy_manager.update_policy(OWNER, 'internal', actual)

    kwargs = kube.patch_namespaced_custom_object.call_args.kwargs
    assert kwargs['name'] == 'stored-name'
    assert kwargs['body']['spec']['egress'][-1]['destination'] == {'nets': ['10.0.0.5/32']}
    assert kwargs == dict(CALICO, name='stored-name', body=kwargs['body'])


@pytest.fixture
def kube_config_loaders(monkeypatch):
    kube_config = mock.Mock()
    in_cluster = mock.Mock()
    monkeypatch.setattr(policy_manager.config, 'load_kube_config', kube_config)
    monkeypatch.setattr(policy_manager.config, 'load_incluster_config', in_cluster)
    return kube_config, in_cluster


def test_kube_config_is_read_from_the_kubeconfig_when_one_is_given(monkeypatch, tmp_path, kube_config_loaders):
    kube_config_file = tmp_path / 'config'
    kube_config_file.write_text('')
    monkeypatch.setattr(policy_manager.config, 'KUBE_CONFIG_DEFAULT_LOCATION', str(kube_config_file))
    kube_config, in_cluster = kube_config_loaders

    policy_manager.load_kube_config()

    kube_config.assert_called_once_with()
    in_cluster.assert_not_called()


def test_kube_config_falls_back_to_the_service_account(monkeypatch, tmp_path, kube_config_loaders):
    monkeypatch.setattr(policy_manager.config, 'KUBE_CONFIG_DEFAULT_LOCATION', str(tmp_path / 'config'))
    kube_config, in_cluster = kube_config_loaders

    policy_manager.load_kube_config()

    in_cluster.assert_called_once_with()
    kube_config.assert_not_called()


def test_a_broken_kubeconfig_fails_instead_of_falling_back(monkeypatch, tmp_path):
    kube_config_file = tmp_path / 'config'
    kube_config_file.write_text('apiVersion: v1\nkind: Config\nusers: []\n')
    # the loader reads its own copy of the default location, taken at import
    for module in [policy_manager.config, policy_manager.config.kube_config]:
        monkeypatch.setattr(module, 'KUBE_CONFIG_DEFAULT_LOCATION', str(kube_config_file))
    in_cluster = mock.Mock()
    monkeypatch.setattr(policy_manager.config, 'load_incluster_config', in_cluster)

    with pytest.raises(policy_manager.config.ConfigException, match='current-context'):
        policy_manager.load_kube_config()

    in_cluster.assert_not_called()
