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

import logging
import os
import sys

import pykube.http
import pytest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), '..'))

import autoscale_deploy  # noqa: E402


@pytest.fixture
def service_account(tmp_path, monkeypatch):
    path = tmp_path / 'serviceaccount'
    path.mkdir()
    (path / 'token').write_text('token')
    (path / 'ca.crt').write_text('-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n')
    (path / 'namespace').write_text('my-app')
    monkeypatch.setenv('KUBERNETES_SERVICE_HOST', '10.96.0.1')
    monkeypatch.setenv('KUBERNETES_SERVICE_PORT', '443')
    return path


def _verify_of(client, monkeypatch):
    """
    Returns what the client's requests to the API server are verified with: requests' verify argument
    as the client's adapter passes it on. Nothing is sent.
    """
    captured = {}

    class NotSent(Exception):
        pass

    def do_send(adapter, request, **kwargs):
        captured.update(kwargs)
        raise NotSent()
    monkeypatch.setattr(pykube.http.KubernetesHTTPAdapter, '_do_send', do_send)
    with pytest.raises(NotSent):
        client.get(url='nodes', version='v1')
    return captured.get('verify')


def test_service_account_client_verifies_the_api_server_with_the_cluster_ca(service_account, monkeypatch):
    client = autoscale_deploy.create_kube_client(service_account_path=str(service_account))
    assert client.url == 'https://10.96.0.1:443'
    assert client.config.namespace == 'my-app'
    assert client.session.verify is True
    assert _verify_of(client, monkeypatch) == str(service_account / 'ca.crt')


def test_kubeconfig_client_is_used_without_a_service_account(tmp_path, monkeypatch):
    ca = tmp_path / 'ca.crt'
    ca.write_text('-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n')
    kube_config = tmp_path / 'config'
    kube_config.write_text(f'''
apiVersion: v1
kind: Config
clusters:
- name: c
  cluster: {{server: "https://10.0.0.1:6443", certificate-authority: "{ca}"}}
users:
- name: u
  user: {{token: t}}
contexts:
- name: x
  context: {{cluster: c, user: u}}
current-context: x
''')
    client = autoscale_deploy.create_kube_client(service_account_path=str(tmp_path / 'missing'),
                                                 kube_config_path=str(kube_config))
    assert client.url == 'https://10.0.0.1:6443'
    assert client.session.verify is True
    assert _verify_of(client, monkeypatch) == str(ca)


def test_requests_time_out_after_60_seconds_by_default(service_account, monkeypatch):
    monkeypatch.delenv('CP_DEPLOYMENT_AUTOSCALE_KUBE_TIMEOUT', raising=False)
    assert autoscale_deploy.create_kube_client(service_account_path=str(service_account)).timeout == 60


def test_requests_timeout_is_configurable(service_account, monkeypatch):
    monkeypatch.setenv('CP_DEPLOYMENT_AUTOSCALE_KUBE_TIMEOUT', '120')
    assert autoscale_deploy.create_kube_client(service_account_path=str(service_account)).timeout == 120


def test_service_account_error_is_logged(tmp_path, caplog):
    caplog.set_level(logging.INFO)
    with pytest.raises(Exception):
        autoscale_deploy.create_kube_client(service_account_path=str(tmp_path / 'missing'),
                                            kube_config_path=str(tmp_path / 'missing-config'))
    assert 'missing/token' in caplog.text
