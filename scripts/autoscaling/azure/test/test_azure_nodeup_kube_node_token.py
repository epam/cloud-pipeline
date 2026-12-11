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

import azure_nodeup

KUBE_NODE_TOKEN = 'kube-node-token'


@pytest.mark.parametrize('kube_node_token', ['', None])
def test_rejects_a_windows_node_without_the_token(kube_node_token):
    with pytest.raises(RuntimeError):
        azure_nodeup.validate_kube_node_token('windows', kube_node_token)


def test_accepts_a_windows_node_with_the_token():
    azure_nodeup.validate_kube_node_token('windows', KUBE_NODE_TOKEN)


@pytest.mark.parametrize('kube_node_token', ['', None, KUBE_NODE_TOKEN])
def test_accepts_a_linux_node_whether_the_token_is_set_or_not(kube_node_token):
    azure_nodeup.validate_kube_node_token('linux', kube_node_token)
