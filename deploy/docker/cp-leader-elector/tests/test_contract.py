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

"""What the elector needs from the Kubernetes client, so a downgrade of the pin fails here rather
than on a cluster. Kubernetes stopped serving Deployments from extensions/v1beta1 in 1.16."""

import inspect

import pykube
from pykube.query import Query


class TestApiGroups:

    def test_deployment_is_served_by_apps_v1(self):
        assert pykube.Deployment.version == 'apps/v1'

    def test_pod_is_served_by_core_v1(self):
        assert pykube.Pod.version == 'v1'


class TestQuerySurface:

    def test_filter_takes_a_field_selector(self):
        assert 'field_selector' in inspect.signature(Query.filter).parameters

    def test_query_reports_how_many_objects_matched(self):
        assert callable(getattr(Query, '__len__', None))

    def test_query_exposes_the_raw_response(self):
        assert isinstance(Query.__dict__.get('response'), property)

    def test_query_looks_an_object_up_by_name(self):
        assert callable(getattr(Query, 'get_by_name', None))


class TestObjectSurface:

    def test_object_writes_itself_back(self):
        assert callable(getattr(pykube.objects.APIObject, 'update', None))

    def test_config_reads_the_pod_service_account(self):
        assert callable(getattr(pykube.KubeConfig, 'from_service_account', None))

    def test_config_reads_a_kubeconfig_file(self):
        assert callable(getattr(pykube.KubeConfig, 'from_file', None))
