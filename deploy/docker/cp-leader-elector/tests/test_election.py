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

import election

from conftest import (LEADER_LABEL, MY_POD, NOW, OTHER_POD, TIME_LABEL, VOTE_EXPIRATION_SEC,
                      metadata)


class TestElectionDecisions:

    def test_no_leader_elects_current_pod(self, elect):
        assert elect(leader=None) == MY_POD

    def test_live_leader_within_the_window_is_kept(self, elect, noticeboard):
        leader = elect(leader=OTHER_POD, election_time=NOW - VOTE_EXPIRATION_SEC + 1)
        assert leader is None
        assert noticeboard.updates == 0

    def test_dead_leader_is_replaced(self, elect, alive_pods):
        alive_pods['alive'] = {MY_POD}
        assert elect(leader=OTHER_POD, election_time=NOW) == MY_POD

    def test_expired_vote_is_replaced(self, elect):
        assert elect(leader=OTHER_POD, election_time=NOW - VOTE_EXPIRATION_SEC) == MY_POD

    def test_leader_without_election_time_is_replaced(self, elect):
        """The recovery branch that int(None) used to make unreachable."""
        assert elect(leader=OTHER_POD, election_time=None) == MY_POD

    def test_current_pod_as_leader_refreshes_the_vote(self, elect, noticeboard):
        assert elect(leader=MY_POD, election_time=NOW - 1) == MY_POD
        assert noticeboard.labels[TIME_LABEL] == str(NOW)


class TestElectionTime:

    def test_missing_label_reads_as_none(self):
        assert election.get_election_time(metadata(leader=OTHER_POD)) is None

    def test_no_labels_at_all_reads_as_none(self):
        assert election.get_election_time({}) is None

    def test_present_label_reads_as_number(self):
        assert election.get_election_time(metadata(leader=OTHER_POD, election_time=NOW)) == NOW


class TestLeaderName:

    def test_missing_label_reads_as_none(self):
        assert election.get_leader_name(metadata(election_time=NOW)) is None

    def test_present_label_reads_as_name(self):
        assert election.get_leader_name(metadata(leader=OTHER_POD)) == OTHER_POD


class TestLeaderLabels:

    def test_both_labels_are_written(self, api, noticeboard, alive_pods):
        election.set_leader_labels(api, MY_POD, NOW)
        assert noticeboard.labels[LEADER_LABEL] == MY_POD
        assert noticeboard.labels[TIME_LABEL] == str(NOW)
        assert noticeboard.updates == 1

    def test_labels_of_other_owners_are_kept(self, api, noticeboard, alive_pods):
        noticeboard.labels['app.kubernetes.io/managed-by'] = 'Helm'
        election.set_leader_labels(api, MY_POD, NOW)
        assert noticeboard.labels['app.kubernetes.io/managed-by'] == 'Helm'

    def test_pod_that_is_not_ready_is_not_written(self, api, noticeboard, alive_pods):
        alive_pods['alive'] = set()
        election.set_leader_labels(api, MY_POD, NOW)
        assert noticeboard.labels == {}
        assert noticeboard.updates == 0
