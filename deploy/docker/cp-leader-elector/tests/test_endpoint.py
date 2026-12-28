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

"""The answer the API reads from port 4040. Whatever happens, it names a pod: the API takes a reply
it cannot read as "no leader found", and then every replica believes it is the leader."""

import json

import election
import endpoint
import pytest

from conftest import MY_POD, OTHER_POD, metadata


@pytest.fixture
def ask(monkeypatch, api):
    """Asks the endpoint who the leader is, over the given noticeboard state."""
    written = []

    def set_leader_labels(api, name, election_time):
        written.append(name)

    monkeypatch.setattr(election, 'get_kube_api', lambda: api)
    monkeypatch.setattr(election, 'set_leader_labels', set_leader_labels)
    client = endpoint.app.test_client()

    def run(leader=None, alive=True):
        monkeypatch.setattr(election, 'get_service_metadata',
                            lambda api, service_name: metadata(leader, 1766500000))
        monkeypatch.setattr(election, 'is_pod_alive', lambda api, pod_id: alive)
        response = client.get('/')
        return response, json.loads(response.data)['name'], written

    return run


class TestMasterPodInfo:

    def test_a_live_leader_is_reported_as_it_is(self, ask):
        response, name, written = ask(leader=OTHER_POD, alive=True)
        assert response.status_code == 200
        assert name == OTHER_POD
        assert written == []

    def test_no_leader_elects_the_asked_pod(self, ask):
        response, name, written = ask(leader=None)
        assert response.status_code == 200
        assert name == MY_POD
        assert written == [MY_POD]

    def test_a_dead_leader_is_replaced_by_the_asked_pod(self, ask):
        response, name, written = ask(leader=OTHER_POD, alive=False)
        assert name == MY_POD
        assert written == [MY_POD]

    def test_a_failed_write_still_names_the_asked_pod(self, ask, monkeypatch):
        """The deliberate fallback: the API must get an answer even when the labels cannot be
        written, so the pod it asked takes the leadership for this request."""

        def explode(api, name, election_time):
            raise RuntimeError('the cluster said no')

        monkeypatch.setattr(election, 'set_leader_labels', explode)
        response, name, _ = ask(leader=None)
        assert response.status_code == 200
        assert name == MY_POD
