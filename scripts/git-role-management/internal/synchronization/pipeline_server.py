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

from ..config import Config
from ..api.users_api import Users
from ..api.pipeline_api import Pipeline
from ..api.metadata_api import Metadata
from ..compat import urlparse, to_bytes
from .git_server import GitServer
from ..model.pipeline_model import PipelineModel
import sys
import traceback
from requests.exceptions import ConnectionError


class PipelineServer(object):
    def __init__(self):
        self.__users_api__ = Users()
        self.__pipeline_api__ = Pipeline()
        self.__metadata_api__ = Metadata()
        self.__config__ = Config.instance()
        self.__users__ = []
        self.__duplicated_users__ = []
        self.__groups__ = []
        self.__git_servers__ = {}

    def __load_users__(self):
        self.__users__ = self.__users_api__.list()
        # A blocked account does not count: a user who got a new account keeps the old one blocked, with the same email
        __users_with_email__ = list(filter(lambda x: x.email is not None and not x.blocked, self.__users__))
        emails = list(map(lambda x: x.email.lower(), __users_with_email__))
        self.__duplicated_users__ = list(set(filter(lambda x: emails.count(x) > 1, emails)))
        if len(self.__duplicated_users__) > 0:
            print('Following users wont be synchronized:')
            for duplicate in self.__duplicated_users__:
                duplicates = map(
                    lambda x: '{} ({})'.format(x.friendly_name, x.username),
                    list(filter(lambda x: x.email.lower() == duplicate, __users_with_email__))
                )
                print('{}: duplicated email \'{}\'.'.format(', '.join(duplicates), duplicate))

    def synchronize(self, pipeline_ids=[]):
        try:
            self.__load_users__()
            self.__groups__ = PipelineServer.__create_group_users_map__(self.__users__)
            self.__git_servers__ = {}
            for pipeline in self.__group_by_repository__(self.list_pipelines(), pipeline_ids):
                self.synchronize_pipeline(pipeline)
                print('')
        except RuntimeError as error:
            print(str(error))
        except KeyboardInterrupt:
            raise
        except:
            print('Error: ', traceback.format_exc())

    @classmethod
    def __group_by_repository__(cls, pipelines, pipeline_ids=None):
        # Pipelines on one repository are synchronized together, else each one removes the members the others add
        groups = []
        groups_by_key = {}
        for pipeline in pipelines:
            key = pipeline.repository_key()
            if key is None:
                groups.append([pipeline])
            elif key in groups_by_key:
                groups_by_key[key].append(pipeline)
            else:
                groups_by_key[key] = [pipeline]
                groups.append(groups_by_key[key])
        for group in groups:
            if pipeline_ids and not [x for x in group if x.identifier in pipeline_ids]:
                continue
            if len(group) == 1:
                yield group[0]
                continue
            print('Pipelines {} share the repository {}: their permissions are merged.'.format(
                ', '.join('#{} {}'.format(x.identifier, x.name) for x in group),
                group[0].repository
            ))
            yield PipelineModel.merge(group)

    def synchronize_users(self, git_servers=[]):
        try:
            self.__load_users__()
            for git_server_url in git_servers:
                git_server = GitServer(git_server_url, self)
                git_server.initialize()
                if git_server.initialized:
                    for user in self.__users__:
                        if user.username is not None:
                            git_server.synchronize_user(user.username)
        except RuntimeError as error:
            print(str(error))
        except KeyboardInterrupt:
            raise
        except:
            print('Error: ', traceback.format_exc())

    def synchronize_pipeline(self, pipeline):
        try:
            print('Processing pipeline #{} {}.'.format(pipeline.identifier, pipeline.name))
            parse_result = urlparse(pipeline.repository)
            server = '{}://{}'.format(parse_result.scheme, parse_result.netloc).lower()
            if server not in self.__git_servers__:
                git_server = GitServer(server, self)
                git_server.initialize()
                self.__git_servers__[server] = git_server
            git_server = self.__git_servers__[server]
            git_server.synchronize(pipeline)
        except RuntimeError as error:
            print(str(error))
        except KeyboardInterrupt:
            raise
        except:
            print('Error: ', traceback.format_exc())

    def get_distinct_git_servers(self):
        try:
            server_paths = []
            for pipeline in self.list_pipelines():
                parse_result = urlparse(pipeline.repository)
                server = '{}://{}'.format(parse_result.scheme, parse_result.netloc).lower()
                if server not in server_paths:
                    print(server)
                    git_server = GitServer(server, self)
                    git_server.initialize()
                    server_paths.append(server)
                    yield git_server
        except RuntimeError as error:
            print(str(error))
        except KeyboardInterrupt:
            raise
        except:
            print('Error: ', traceback.format_exc())

    def get_group_members(self, group):
        return self.__groups__[group] if group in self.__groups__ else []

    @classmethod
    def __create_group_users_map__(cls, users):
        groups = {}
        for user in users:
            for role in user.roles:
                if to_bytes(role.name) not in groups:
                    groups[to_bytes(role.name)] = [to_bytes(user.username)]
                else:
                    groups[to_bytes(role.name)].append(to_bytes(user.username))
            for group in user.groups:
                if to_bytes(group) not in groups:
                    groups[to_bytes(group)] = [to_bytes(user.username)]
                else:
                    groups[to_bytes(group)].append(to_bytes(user.username))
        return groups

    def find_user_by_username(self, username):
        matches = [x for x in self.__users__ if x.username is not None and  x.username.lower() == username.lower()]
        if len(matches) == 0:
            return None
        return matches[0]

    def find_user_by_email(self, email):
        # An active account wins over a blocked one with the same email. A blocked one is returned only when it is the
        # only match, so the caller can tell a blocked user from an unknown one
        matches = [x for x in self.__users__ if x.email is not None and x.email.lower() == email.lower()]
        if len(matches) == 0:
            return None
        active = [x for x in matches if not x.blocked]
        return active[0] if len(active) > 0 else matches[0]

    def user_skipped(self, email):
        return email is not None and self.__duplicated_users__.count(email.lower()) > 0

    def update_user_keys(self, pipeline_user, private_key, public_key):
        metadata = {
            self.__config__.ssh_prv_metadata_name: private_key,
            self.__config__.ssh_pub_metadata_name: public_key
        }
        self.update_user_metadata(pipeline_user.identifier, metadata)

    def update_user_metadata(self, user_id, metadata):
        self.__metadata_api__.update_keys(user_id, Metadata.Class.PIPELINE_USER, metadata)

    def get_user_keys(self, pipeline_user):
        metadata = self.get_user_metadata(pipeline_user.identifier)
        private_key = metadata.get(self.__config__.ssh_prv_metadata_name)
        public_key = metadata.get(self.__config__.ssh_pub_metadata_name)
        return private_key, public_key

    def get_user_metadata(self, user_id):
        return self.__metadata_api__.load(user_id, Metadata.Class.PIPELINE_USER)

    def list_pipelines(self):
        page = 0
        page_size = 150
        try:
            total = page_size + 1
            while total > page * page_size:
                (pipelines, total_count) = self.__pipeline_api__.list(page + 1, page_size)
                total = total_count
                for pipeline in pipelines:
                    pipeline.add_group_permission(self.__config__.admins_group_name, 40)
                    pipeline.add_group_permission(self.__config__.pipeline_admins_group_name, 40)
                    pipeline.add_group_permission(self.__config__.library_admins_group_name, 40)
                    pipeline.add_group_permission(self.__config__.pipeline_readers_group_name, 20)
                    yield pipeline
                page += 1
        except RuntimeError as error:
            print(str(error))
        except ConnectionError as error:
            print(str(error))
        except:
            print('Error: ', traceback.format_exc())
