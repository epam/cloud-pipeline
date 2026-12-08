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

import copy
import json
import os
import sys

import pytest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), '..'))

from autoscaler.config import LocalFileAutoscalingConfiguration  # noqa: E402

BASE_CONFIGURATION = {
    'target': {
        'namespace': 'my-app',
        'deployments': ['my-app'],
        'labels': {'my-app/app': 'true'},
        'transient_labels': {'cloud-pipeline/persistence': 'transient'},
        'taints': ['my-app/app=true:NoSchedule'],
        'tags': {'cloud-pipeline/deployment': 'my-app'},
        'transient_tags': {'cloud-pipeline/persistence': 'transient'},
        'reserved_labels': ['my-app/leader'],
        'forbidden_instances': ['i-00000000000000000'],
        'forbidden_nodes': ['ip-10-0-0-1']
    },
    'trigger': {
        'cluster_nodes_per_target_replicas': 0,
        'target_replicas_per_target_nodes': 1
    },
    'limit': {
        'min_replicas_number': 1,
        'max_replicas_number': 4
    },
    'instance': {
        'instance_cloud': 'aws',
        'instance_region': 'us-east-1',
        'instance_image': 'ami-00000000000000000',
        'instance_type': 'm5.xlarge',
        'instance_disk': 100,
        'instance_sshkey': 'key',
        'instance_subnet': 'subnet-00000000',
        'instance_security_groups': ['sg-00000000'],
        'instance_role': 'arn:aws:iam::000000000000:instance-profile/role',
        'instance_name': 'my-app-node',
        'instance_init_script': os.path.join(os.path.dirname(__file__), '..', 'init_multicloud.sh')
    },
    'node': {
        'kube_token': 'token',
        'kube_ip': '10.0.0.10',
        'kube_port': '6443',
        'kube_dns_ip': '10.96.0.10',
        'aws_fs_url': '10.0.0.20@tcp:/fsname',
        'fs_mount_point': '/opt'
    },
    'timeout': {
        'scale_down_node_timeout': 120,
        'scale_down_node_delay': 10
    }
}


@pytest.fixture
def configuration_factory(tmp_path):
    def _factory(update=None, remove=None):
        configuration = copy.deepcopy(BASE_CONFIGURATION)
        for path, value in (update or {}).items():
            section, key = path.split('.', 1)
            configuration.setdefault(section, {})[key] = value
        for path in remove or []:
            section, key = path.split('.', 1)
            configuration[section].pop(key, None)
        configuration_path = tmp_path / 'config.json'
        configuration_path.write_text(json.dumps(configuration))
        loaded = LocalFileAutoscalingConfiguration(str(configuration_path))
        loaded.refresh()
        return loaded
    return _factory


@pytest.fixture
def configuration(configuration_factory):
    return configuration_factory()
