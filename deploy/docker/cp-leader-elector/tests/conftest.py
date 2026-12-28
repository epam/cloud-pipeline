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

import os
import sys

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

SERVICE_NAME = 'cp-api-srv'
MY_POD = 'cp-api-srv-aaaaaaaaaa-mine'
OTHER_POD = 'cp-api-srv-aaaaaaaaaa-other'
VOTE_EXPIRATION_SEC = 7

os.environ['HA_ELECTION_SERVICE_NAME'] = SERVICE_NAME
os.environ['HA_ELECTION_PERIOD_SEC'] = '5'
os.environ['HA_VOTE_EXPIRATION_PERIOD_SEC'] = str(VOTE_EXPIRATION_SEC)
os.environ['HOSTNAME'] = MY_POD

import election  # noqa: E402

LEADER_LABEL = election.LEADER_NAME_LABEL
TIME_LABEL = election.ELECTION_TIME_LABEL
TYPE_LABEL = election.LEADERSHIP_TYPE_LABEL

NOW = 1766500000


def metadata(leader=None, election_time=None, extra_labels=None):
    labels = dict(extra_labels or {})
    if leader is not None:
        labels[LEADER_LABEL] = leader
    if election_time is not None:
        labels[TIME_LABEL] = str(election_time)
    return {'labels': labels} if labels else {}


def pod_item(name, phase='Running', ready=True):
    """A pod as the Kubernetes API lists it."""
    return {'metadata': {'name': name},
            'status': {'phase': phase,
                       'conditions': [{'type': 'Initialized', 'status': 'True'},
                                      {'type': 'Ready', 'status': 'True' if ready else 'False'}]}}


class FakeApiObject:
    """Mirrors how pykube exposes an object: labels are a live view of its metadata, so mutating
    them and calling update() is what writes them back."""

    def __init__(self, name, labels=None):
        self.obj = {'metadata': {'name': name, 'labels': dict(labels or {})}}
        self.updates = 0

    @property
    def labels(self):
        return self.obj['metadata'].setdefault('labels', {})

    def update(self):
        self.updates += 1


class FakeQuery:
    """Stands in for pykube's Deployment.objects / Pod.objects. As in pykube, filter() narrows a
    clone and leaves this query untouched; `field_selectors` and `requested_names` are shared with
    every clone, so a test can read what was asked for."""

    def __init__(self, expected_namespace, objects=None, items=None, recorder=None):
        self.expected_namespace = expected_namespace
        self.objects = objects if objects is not None else {}
        self.items = items if items is not None else []
        self.matched = list(self.items)
        recorder = recorder if recorder is not None else {'selectors': [], 'names': []}
        self.field_selectors = recorder['selectors']
        self.requested_names = recorder['names']
        self._recorder = recorder

    def __call__(self, api, namespace=None):
        assert namespace == self.expected_namespace
        return self

    def filter(self, field_selector=None):
        self.field_selectors.append(field_selector)
        clone = FakeQuery(self.expected_namespace, objects=self.objects, items=self.items,
                          recorder=self._recorder)
        name = (field_selector or {}).get('metadata.name')
        clone.matched = [item for item in self.items if item['metadata']['name'] == name]
        return clone

    def __len__(self):
        return len(self.matched)

    @property
    def response(self):
        return {'items': self.matched}

    def get_by_name(self, name):
        self.requested_names.append(name)
        if name not in self.objects:
            raise election.pykube.exceptions.ObjectDoesNotExist('%s does not exist.' % name)
        return self.objects[name]


@pytest.fixture
def api():
    return object()


@pytest.fixture
def deployment(monkeypatch):
    """The Deployment the elector uses as its noticeboard."""
    board = FakeApiObject(SERVICE_NAME)
    query = FakeQuery(election.CP_KUBE_NAMESPACE, objects={SERVICE_NAME: board})
    monkeypatch.setattr(election.pykube.Deployment, 'objects', query)
    return board


@pytest.fixture
def pods(monkeypatch):
    """The pods of the namespace, as both a listing and objects to label."""
    query = FakeQuery(election.CP_KUBE_NAMESPACE)

    def with_pods(*names, **kwargs):
        query.items = [pod_item(name, **kwargs) for name in names]
        query.matched = list(query.items)
        query.objects = {name: FakeApiObject(name) for name in names}
        return query

    monkeypatch.setattr(election.pykube.Pod, 'objects', query)
    query.with_pods = with_pods
    return query


@pytest.fixture
def alive_pods(monkeypatch):
    """Every pod is Ready unless a test narrows the set down."""
    state = {'alive': None}

    def is_pod_alive(api, pod_id):
        return state['alive'] is None or pod_id in state['alive']

    monkeypatch.setattr(election, 'is_pod_alive', is_pod_alive)
    return state


@pytest.fixture
def noticeboard(monkeypatch, api, deployment):
    monkeypatch.setattr(election, 'get_kube_api', lambda: api)
    monkeypatch.setattr(election, 'check_self_labels', lambda api, leader_name: None)
    return deployment


@pytest.fixture
def elect(monkeypatch, noticeboard, alive_pods):
    """Runs one election round over the given noticeboard state, and reports the leader it left."""

    def run(leader=None, election_time=None, now=NOW):
        monkeypatch.setattr(election, 'get_service_metadata',
                            lambda api, service_name: metadata(leader, election_time))
        election.check_leader_info_labels(now)
        return noticeboard.labels.get(LEADER_LABEL)

    return run
