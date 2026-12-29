# Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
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

from .permission_model import PermissionModel
from ..compat import urlparse


class PipelineModel(object):
    def __init__(self):
        self.identifier = None
        self.name = None
        self.repository = None
        self.permissions = []

    @classmethod
    def load(cls, json):
        instance = PipelineModel()
        instance.identifier = json['id']
        instance.name = json['name']
        if 'description' in json:
            instance.description = json['description']
        if 'repository' in json:
            instance.repository = json['repository']
        if 'owner' in json and json['owner'].lower() != 'unauthorized':
            owner = PermissionModel()
            owner.name = json['owner']
            owner.principal = True
            owner.access_level = 40
            instance.permissions.append(owner)
        if 'permissions' in json:
            for permission_json in json['permissions']:
                permission = PermissionModel.load(permission_json)
                permission_exists = len([x for x in instance.permissions if x.principal == permission.principal and x.name.lower() == permission.name.lower()]) > 0
                if not permission_exists and permission.access_level > 0:
                    instance.permissions.append(permission)
        return instance

    def repository_key(self):
        # The same repository may be written with another case, a trailing slash or without .git
        if not self.repository:
            return None
        parse_result = urlparse(self.repository.strip())
        path = parse_result.path.rstrip('/')
        if path.lower().endswith('.git'):
            path = path[:-4]
        return '{}://{}{}'.format(parse_result.scheme, parse_result.netloc, path).lower()

    @classmethod
    def merge(cls, pipelines):
        # Several pipelines on one repository: their permissions apply to the one GitLab project, so they are
        # synchronized together. Synchronized one by one, each pipeline would remove the users the others add.
        instance = PipelineModel()
        instance.identifier = pipelines[0].identifier
        instance.name = ', '.join(x.name for x in pipelines)
        instance.repository = pipelines[0].repository
        for pipeline in pipelines:
            for permission in pipeline.permissions:
                matches = [x for x in instance.permissions
                           if x.principal == permission.principal and x.name.lower() == permission.name.lower()]
                if len(matches) > 0:
                    matches[0].access_level = max(matches[0].access_level, permission.access_level)
                    continue
                merged = PermissionModel()
                merged.name = permission.name
                merged.principal = permission.principal
                merged.mask = permission.mask
                merged.access_level = permission.access_level
                instance.permissions.append(merged)
        return instance

    def add_group_permission(self, name, access_level):
        # A second entry for the same group would make its share access level flip on every sync pass
        matches = [x for x in self.permissions if not x.principal and x.name.lower() == name.lower()]
        if len(matches) > 0:
            matches[0].access_level = max(matches[0].access_level, access_level)
            return
        permission = PermissionModel()
        permission.name = name
        permission.principal = False
        permission.access_level = access_level
        self.permissions.append(permission)
