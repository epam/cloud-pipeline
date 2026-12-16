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

try:
    from unittest.mock import patch
except ImportError:
    from mock import patch

import azure_nodeup

POOL_ID = '42'


def _generated_script(pool_id, tmp_path):
    init_script = tmp_path / 'init.sh'
    init_script.write_text(u'pool_id=@POOL_ID@')
    allowed_instance = {'init_script': str(init_script), 'embedded_scripts': None, 'fs_type': 'btrfs'}

    with patch.object(azure_nodeup, 'get_allowed_instance_image', return_value=allowed_instance), \
            patch.object(azure_nodeup, 'get_certs_string', return_value=''), \
            patch.object(azure_nodeup, 'get_well_known_hosts_string', return_value=''), \
            patch.object(azure_nodeup, 'replace_proxies', side_effect=lambda region, script: script), \
            patch.object(azure_nodeup, 'replace_swap', side_effect=lambda swap_size, script: script), \
            patch.object(azure_nodeup, 'replace_docker_images', side_effect=lambda images, script: script), \
            patch.object(azure_nodeup, 'pack_script_contents', side_effect=lambda script, embedded: script):
        return azure_nodeup.get_user_data_script(
            'api-url', 'api-token', 'api-user', 'region', 'Standard_D2_v3', 'image-id', 'linux',
            'kube-ip', 'kube-token', 'kube-cert-hash', 'kube-node-token',
            'dist-url', '0', [], pool_id)


def test_substitutes_the_pools_id_for_a_pool_node(tmp_path):
    assert _generated_script(POOL_ID, tmp_path) == 'pool_id=' + POOL_ID


def test_substitutes_the_empty_string_for_a_node_outside_any_pool(tmp_path):
    assert _generated_script(None, tmp_path) == 'pool_id='
