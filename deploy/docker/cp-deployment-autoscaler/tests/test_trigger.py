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

from autoscaler.model import DeploymentsContainer, NodesContainer, InstancesContainer, Deployment, Node, Persistence
from autoscaler.trigger import ClusterNodesPerTargetReplicasCoefficientTrigger, \
    TargetReplicasPerTargetNodesCoefficientTrigger


def _containers(replicas, target_nodes, cluster_nodes):
    deployments = DeploymentsContainer(deployments=[Deployment('my-app', replicas, {})], pods=[])
    nodes = NodesContainer(cluster_nodes_number=cluster_nodes,
                           nodes=[Node(f'i-{i}', Persistence.TRANSIENT, False, True) for i in range(target_nodes)])
    return deployments, nodes, InstancesContainer(instances=[])


def test_disabled_coefficient_requires_min_replicas(configuration):
    deployments, nodes, instances = _containers(replicas=3, target_nodes=3, cluster_nodes=340)
    trigger = ClusterNodesPerTargetReplicasCoefficientTrigger(configuration)
    assert trigger.apply(deployments, nodes, instances, 3, 3, 3, 3) == (3, 1)


def test_enabled_coefficient_scales_replicas_by_cluster_size(configuration_factory):
    configuration = configuration_factory(update={'trigger.cluster_nodes_per_target_replicas': 100})
    deployments, nodes, instances = _containers(replicas=1, target_nodes=1, cluster_nodes=338)
    trigger = ClusterNodesPerTargetReplicasCoefficientTrigger(configuration)
    assert trigger.apply(deployments, nodes, instances, 1, 1, 1, 1) == (1, 3)


def test_nodes_follow_min_replicas_when_coefficient_is_disabled(configuration):
    deployments, nodes, instances = _containers(replicas=3, target_nodes=3, cluster_nodes=340)
    required_nodes, required_replicas = ClusterNodesPerTargetReplicasCoefficientTrigger(configuration) \
        .apply(deployments, nodes, instances, 3, 3, 3, 3)
    assert TargetReplicasPerTargetNodesCoefficientTrigger(configuration) \
        .apply(deployments, nodes, instances, 3, required_nodes, 3, required_replicas) == (1, 1)
