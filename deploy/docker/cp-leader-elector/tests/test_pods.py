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

"""The pod calls the elector makes: who is Ready, and the leadership label it puts on its own pod."""

import election

from conftest import MY_POD, OTHER_POD, TYPE_LABEL


class TestPodLiveness:

    def test_running_and_ready_pod_is_alive(self, api, pods):
        pods.with_pods(MY_POD)
        assert election.is_pod_alive(api, MY_POD) is True

    def test_pod_is_looked_up_by_its_name(self, api, pods):
        pods.with_pods(MY_POD, OTHER_POD)
        election.is_pod_alive(api, OTHER_POD)
        assert pods.field_selectors == [{'metadata.name': OTHER_POD}]

    def test_running_pod_that_is_not_ready_is_not_alive(self, api, pods):
        pods.with_pods(MY_POD, ready=False)
        assert election.is_pod_alive(api, MY_POD) is False

    def test_pod_that_is_not_running_is_not_alive(self, api, pods):
        pods.with_pods(MY_POD, phase='Pending')
        assert election.is_pod_alive(api, MY_POD) is False

    def test_missing_pod_is_not_alive(self, api, pods):
        pods.with_pods(OTHER_POD)
        assert election.is_pod_alive(api, MY_POD) is False


class TestSelfLabels:

    def test_nothing_is_written_while_the_feature_is_off(self, api, pods, monkeypatch):
        monkeypatch.setattr(election, 'HA_ELECTION_SET_SELF_LABELS', False)
        pods.with_pods(MY_POD)
        election.check_self_labels(api, MY_POD)
        assert pods.requested_names == []

    def test_the_leader_labels_its_own_pod_as_leader(self, api, pods, monkeypatch):
        monkeypatch.setattr(election, 'HA_ELECTION_SET_SELF_LABELS', True)
        query = pods.with_pods(MY_POD)
        election.check_self_labels(api, MY_POD)
        assert query.objects[MY_POD].labels[TYPE_LABEL] == election.LEADERSHIP_TYPE_LEADER
        assert query.objects[MY_POD].updates == 1

    def test_a_follower_labels_its_own_pod_as_common(self, api, pods, monkeypatch):
        monkeypatch.setattr(election, 'HA_ELECTION_SET_SELF_LABELS', True)
        query = pods.with_pods(MY_POD)
        election.check_self_labels(api, OTHER_POD)
        assert query.objects[MY_POD].labels[TYPE_LABEL] == election.LEADERSHIP_TYPE_COMMON

    def test_an_already_correct_label_is_not_rewritten(self, api, pods, monkeypatch):
        monkeypatch.setattr(election, 'HA_ELECTION_SET_SELF_LABELS', True)
        query = pods.with_pods(MY_POD)
        election.check_self_labels(api, MY_POD)
        election.check_self_labels(api, MY_POD)
        assert query.objects[MY_POD].updates == 1
