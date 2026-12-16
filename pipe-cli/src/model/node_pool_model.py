# Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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


class NodePoolModel(object):
    def __init__(self):
        self.id = None
        self.name = None
        self.instance_type = None
        self.region_id = None

    @classmethod
    def load(cls, result):
        instance = cls()
        instance.id = result['id']
        instance.name = result.get('name')
        instance.instance_type = result['instanceType']
        instance.region_id = result['regionId']
        return instance
