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

from autoscaler.exception import ForbiddenNodeScaleDownError
from autoscaler.model import Node, Persistence
from autoscaler.scaler import NodeScaler
from autoscaler.timer import AutoscalingTimer


def _scaler(configuration):
    return NodeScaler(configuration=configuration, timer=AutoscalingTimer(),
                      node_provider=None, instance_provider=None, pod_provider=None)


def _node(name, used):
    return Node(name, Persistence.TRANSIENT, reserved=False, used=used)


def test_unused_node_is_selected_first(configuration):
    nodes = [_node('i-1', used=True), _node('i-2', used=False), _node('i-3', used=True)]
    assert _scaler(configuration)._select_node_for_scale_down(nodes).name == 'i-2'


def test_used_node_is_selected_if_there_is_no_unused_one(configuration):
    nodes = [_node('i-1', used=True), _node('i-2', used=True)]
    assert _scaler(configuration)._select_node_for_scale_down(nodes).name == 'i-1'


def test_forbidden_node_is_skipped(configuration):
    nodes = [_node('ip-10-0-0-1', used=False), _node('i-2', used=True)]
    assert _scaler(configuration)._select_node_for_scale_down(nodes).name == 'i-2'


def test_only_forbidden_nodes_raise(configuration):
    with pytest.raises(ForbiddenNodeScaleDownError):
        _scaler(configuration)._select_node_for_scale_down([_node('ip-10-0-0-1', used=False)])


def test_no_nodes_selects_nothing(configuration):
    assert _scaler(configuration)._select_node_for_scale_down([]) is None
