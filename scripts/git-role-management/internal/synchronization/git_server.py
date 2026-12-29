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
from ..api.preference_api import Preference
from ..api.gitlab_api import GitLab, GitLabException
from ..compat import urlparse, quote_plus, to_bytes, to_str
import random
from requests.exceptions import ConnectionError
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.backends import default_backend


class GitServer(object):
    def __init__(self, server, pipeline_server):
        self.__config__ = Config.instance()
        self.__preferences__ = []
        self.__access_token__ = ''
        self.__root_user_name__ = ''
        self.__api__ = None
        self.__server__ = server
        self.__users__ = []
        self.__groups__ = []
        self.synchronized_groups = []
        self.synchronized_users = []
        self.__pipeline_server_ = pipeline_server
        self.initialized = False
        self.__gitlab_api_version__ = GitLab.DEFAULT_API_VERSION

    def initialize(self):
        try:
            print('Loading users and groups for server {}...'.format(self.__server__))
            preference_api = Preference()
            self.__preferences__ = preference_api.list()
            self.__access_token__ = self.__find_preference_value__('git.token')
            self.__root_user_name__ = self.__find_preference_value__('git.user.name')
            self.__gitlab_api_version__ = self.__find_preference_value__('git.gitlab.api.version') \
                or GitLab.DEFAULT_API_VERSION
            if self.__root_user_name__ is not None:
                self.__root_user_name__ = self.__root_user_name__.lower()
            self.__api__ = GitLab(self.__server__, self.__access_token__, self.__gitlab_api_version__)
            self.__users__ = self.__api__.list_users()
            self.__groups__ = self.__api__.list_groups()
            self.initialized = True
            print('Done.')
        except GitLabException as error:
            print('Initialization error: {}'.format(str(error)))
            print('Pipelines with git server {} will be skipped'.format(self.__server__))
        except ConnectionError as error:
            print('Initialization error: {}'.format(str(error)))
            print('Pipelines with git server {} will be skipped'.format(self.__server__))
        except KeyboardInterrupt:
            raise
        except:
            print('Initialization error. Pipelines with git server {} will be skipped'.format(self.__server__))

    def synchronize(self, pipeline):
        if not self.initialized:
            print('Skipping pipeline {} (#{})'.format(
                pipeline.name,
                pipeline.identifier
            ))
            return
        users_to_synchronize = []
        groups_to_synchronize = []
        for permission in pipeline.permissions:
            if permission.principal and permission.name not in self.synchronized_users:
                users_to_synchronize.append(permission.name)
            if not permission.principal and permission.name not in self.synchronized_groups:
                groups_to_synchronize.append(permission.name)

        if len(users_to_synchronize) > 0 or len(groups_to_synchronize) > 0:
            print('Synchronizing users and groups for git server {}'.format(self.__server__))
        for user in users_to_synchronize:
            self.synchronize_user(user)
        for group in groups_to_synchronize:
            self.synchronize_group(group, self.__pipeline_server_.get_group_members(group))

        self.synchronized_groups.extend(groups_to_synchronize)
        self.synchronized_users.extend(users_to_synchronize)

        parse_result = urlparse(pipeline.repository)
        project = quote_plus(to_bytes(parse_result.path)[1:])
        if project.lower().endswith('.git'):
            project = project[:-4]
        project_info = self.__api__.get_project(project)
        project_membres = self.__api__.get_project_members(project)

        def find_shared_group(id):
            matches = [x for x in project_info.shared_with_groups if x.group_id == id]
            if len(matches) == 0:
                return None
            return matches[0]

        def find_member(id):
            matches = [x for x in project_membres if x.id == id]
            if len(matches) == 0:
                return None
            return matches[0]

        def find_group_permission(group_name):
            matches = [x for x in pipeline.permissions if
                       not x.principal and '{}{}'.format(
                           self.__config__.git_group_prefix,
                           x.name
                       ).lower() == group_name.lower()]
            if len(matches) == 0:
                return None
            return matches[0]

        def find_user_permission(username):
            matches = [x for x in pipeline.permissions if x.principal and x.name.lower() == username.lower()]
            if len(matches) == 0:
                return None
            return matches[0]

        print('Managing users and groups for project {}'.format(project))
        for member in project_membres:
            if member.name.lower() == self.__root_user_name__:
                continue
            git_user = self.find_user_by_id(member.id)
            if git_user is not None:
                pipeline_user = self.__pipeline_server_.find_user_by_email(git_user.email)
                if pipeline_user is not None:
                    if self.__pipeline_server_.user_skipped(pipeline_user.email):
                        print('User {} ({}) has duplicated email set and wont be synchronized'.format(
                            pipeline_user.friendly_name,
                            pipeline_user.email
                        ))
                        continue
                    # A blocked user loses the access to the repository, whatever the pipeline permissions say
                    permission = None if pipeline_user.blocked else find_user_permission(pipeline_user.username)
                    if permission is None:
                        try:
                            self.__api__.remove_user_from_project(project, member.id)
                            print('User {} ({}) removed from project{}'.format(
                                pipeline_user.friendly_name,
                                git_user.email,
                                ' (blocked)' if pipeline_user.blocked else ''
                            ))
                        except GitLabException as error:
                            print('Error removing user {} ({}) from project: {}'.format(
                                pipeline_user.friendly_name,
                                git_user.email,
                                str(error)
                            ))
                        except ConnectionError as error:
                            print('Connection error while removing user {} ({}) from project: {}'.format(
                                pipeline_user.friendly_name,
                                git_user.email,
                                str(error)
                            ))
                        except KeyboardInterrupt:
                            raise
                        except:
                            print('General error removing user {} ({}) from project.'.format(
                                pipeline_user.friendly_name,
                                git_user.email
                            ))

        if project_info is not None:
            for shared_group in project_info.shared_with_groups:
                permission = find_group_permission(shared_group.group_name)
                if permission is None:
                    try:
                        self.__api__.remove_group_from_project(project, shared_group.group_id)
                        print('Shared group {} removed from project'.format(
                            shared_group.group_name
                        ))
                    except GitLabException as error:
                        print('Error removing shared group {} from project: {}'.format(
                            shared_group.group_name,
                            str(error)
                        ))
                    except ConnectionError as error:
                        print('Connection error while removing shared group {} from project: {}'.format(
                            shared_group.group_name,
                            str(error)
                        ))
                    except KeyboardInterrupt:
                        raise
                    except:
                        print('General error removing shared group {} from project.'.format(
                            shared_group.group_name,
                        ))
            for permission in pipeline.permissions:
                if not permission.principal:
                    git_group = self.find_git_group(permission.name)
                    if git_group is not None:
                        shared_group = find_shared_group(git_group.id)
                        if shared_group is not None and shared_group.group_access_level != permission.access_level:
                            try:
                                self.__api__.remove_group_from_project(project, git_group.id)
                                self.__api__.add_group_to_project(project, git_group.id, permission.access_level)
                                print('Shared group {} ({}) changed access level from {} ({}) to {} ({})'.format(
                                    permission.name,
                                    git_group.name,
                                    shared_group.group_access_level,
                                    GitServer.access_level_description(shared_group.group_access_level).lower(),
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower()
                                ))
                            except GitLabException as error:
                                message_format = 'Error changing access level for shared group {} ({}) ' \
                                      'from {} ({}) to {} ({}): {}'
                                print(message_format.format(
                                    permission.name,
                                    git_group.name,
                                    shared_group.group_access_level,
                                    GitServer.access_level_description(shared_group.group_access_level).lower(),
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower(),
                                    str(error)
                                ))
                            except ConnectionError as error:
                                message_format = 'Connection error while changing access level ' \
                                                 'for shared group {} ({}) from {} ({}) to {} ({}): {}'
                                print(message_format.format(
                                    permission.name,
                                    git_group.name,
                                    shared_group.group_access_level,
                                    GitServer.access_level_description(shared_group.group_access_level).lower(),
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower(),
                                    str(error)
                                ))
                            except KeyboardInterrupt:
                                raise
                            except:
                                message_format = 'General error changing access level ' \
                                                 'for shared group {} ({}) from {} ({}) to {} ({})'
                                print(message_format.format(
                                    permission.name,
                                    git_group.name,
                                    shared_group.group_access_level,
                                    GitServer.access_level_description(shared_group.group_access_level).lower(),
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower()
                                ))
                        elif shared_group is None:
                            try:
                                self.__api__.add_group_to_project(project, git_group.id, permission.access_level)
                                print('Shared group {} ({}) added to project with access level {} ({})'.format(
                                    permission.name,
                                    git_group.name,
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower()
                                ))
                            except GitLabException as error:
                                message_format = 'Error adding shared group {} ({}) to project ' \
                                      'with access level {} ({}): {}'
                                print(message_format.format(
                                    permission.name,
                                    git_group.name,
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower(),
                                    str(error)
                                ))
                            except ConnectionError as error:
                                message_format = 'Connection error adding shared group {} ({}) to project ' \
                                                 'with access level {} ({}): {}'
                                print(message_format.format(
                                    permission.name,
                                    git_group.name,
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower(),
                                    str(error)
                                ))
                            except KeyboardInterrupt:
                                raise
                            except:
                                message_format = 'General error adding shared group {} ({}) to project ' \
                                                 'with access level {} ({})'
                                print(message_format.format(
                                    permission.name,
                                    git_group.name,
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower()
                                ))
                        else:
                            print('Group {} ({}) already shared with access level {} ({})'.format(
                                permission.name,
                                git_group.name,
                                permission.access_level,
                                GitServer.access_level_description(permission.access_level).lower()
                            ))
                else:
                    pipeline_user = self.__pipeline_server_.find_user_by_username(permission.name)
                    if pipeline_user is not None:
                        if pipeline_user.blocked:
                            print('User {} ({}) is blocked and wont be added to project'.format(
                                pipeline_user.friendly_name,
                                pipeline_user.email
                            ))
                            continue
                        if self.__pipeline_server_.user_skipped(pipeline_user.email):
                            print('User {} ({}) has duplicated email set and wont be synchornized'.format(
                                pipeline_user.friendly_name,
                                pipeline_user.email
                            ))
                            continue
                        git_user = self.find_user_by_email(pipeline_user.email)
                        if git_user is not None:
                            member = find_member(git_user.id)
                            if member is not None and member.access_level != permission.access_level:
                                try:
                                    self.__api__.remove_user_from_project(project, member.id)
                                    self.__api__.add_user_to_project(project, member.id, permission.access_level)
                                    print('User {} ({}) changed access level from {} ({}) to {} ({})'.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        member.access_level,
                                        GitServer.access_level_description(member.access_level).lower(),
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower()
                                    ))
                                except GitLabException as error:
                                    message_format = 'Error changing access level for user {} ({}) ' \
                                                     'from {} ({}) to {} ({}): {}'
                                    print(message_format.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        member.access_level,
                                        GitServer.access_level_description(member.access_level).lower(),
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower(),
                                        str(error)
                                    ))
                                except ConnectionError as error:
                                    message_format = 'Connection error while changing access level ' \
                                                     'for user {} ({}) from {} ({}) to {} ({}): {}'
                                    print(message_format.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        member.access_level,
                                        GitServer.access_level_description(member.access_level).lower(),
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower(),
                                        str(error)
                                    ))
                                except KeyboardInterrupt:
                                    raise
                                except:
                                    message_format = 'General error changing access level ' \
                                                     'for user {} ({}) from {} ({}) to {} ({})'
                                    print(message_format.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        member.access_level,
                                        GitServer.access_level_description(member.access_level).lower(),
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower()
                                    ))
                            elif member is None:
                                try:
                                    self.__api__.add_user_to_project(project, git_user.id, permission.access_level)
                                    print('User {} ({}) added to project with access level {} ({})'.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower()
                                    ))
                                except GitLabException as error:
                                    message_format = 'Error adding user {} ({}) to project ' \
                                                     'with access level {} ({}): {}'
                                    print(message_format.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower(),
                                        str(error)
                                    ))
                                except ConnectionError as error:
                                    message_format = 'Connection error while adding user {} ({}) to project ' \
                                                     'with access level {} ({}): {}'
                                    print(message_format.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower(),
                                        str(error)
                                    ))
                                except KeyboardInterrupt:
                                    raise
                                except:
                                    message_format = 'General error adding user {} ({}) to project ' \
                                                     'with access level {} ({}): {}'
                                    print(message_format.format(
                                        pipeline_user.friendly_name,
                                        git_user.email,
                                        permission.access_level,
                                        GitServer.access_level_description(permission.access_level).lower()
                                    ))
                            else:
                                print('User {} ({}) already belongs to project with access level {} ({})'.format(
                                    pipeline_user.friendly_name,
                                    git_user.email,
                                    permission.access_level,
                                    GitServer.access_level_description(permission.access_level).lower()
                                ))

    def __find_preference_value__(self, key):
        matches = [x for x in self.__preferences__ if x.name == key]
        if len(matches) == 0:
            return None
        return matches[0].value

    @classmethod
    def generate_password(cls, length):
        alphabet = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789'
        password = ''
        for i in range(0, length):
            password += random.choice(alphabet)
        return password

    def find_user_by_email(self, email):
        if email is None:
            return None
        matches = [x for x in self.__users__ if x.email is not None and x.email.lower() == email.lower()]
        if len(matches) == 0:
            return None
        return matches[0]

    def replace_user_by_email(self, email, new_user):
        if email is None:
            return None
        matches = [x for x in self.__users__ if x.email is not None and x.email.lower() == email.lower()]
        if len(matches) == 0:
            return None
        index = self.__users__.index(matches[0])
        self.__users__[index] = new_user

    def find_user_by_id(self, id):
        matches = [x for x in self.__users__ if x.id == id]
        if len(matches) == 0:
            return None
        return matches[0]

    def find_git_group(self, name):
        matches = [x for x in self.__groups__ if x.name.lower() == '{}{}'.format(
            self.__config__.git_group_prefix,
            name
        ).lower()]
        if len(matches) == 0:
            return None
        return matches[0]

    def synchronize_user(self, username):
        try:
            pipeline_user = self.__pipeline_server_.find_user_by_username(username)
            if pipeline_user is None:
                print('Unknown user {}'.format(username))
                return None
            if pipeline_user.email is None:
                print('User {} has no email set and wont be created'.format(username))
                return None
            if pipeline_user.blocked:
                print('User {} ({}) is blocked and wont be synchronized'.format(
                    pipeline_user.friendly_name,
                    pipeline_user.email
                ))
                return None
            if self.__pipeline_server_.user_skipped(pipeline_user.email):
                print('User {} ({}) has duplicated email set and wont be created'.format(
                    pipeline_user.friendly_name,
                    pipeline_user.email
                ))
                return None
            git_user = self.find_user_by_email(pipeline_user.email)
            if git_user is not None:
                git_username_modified = pipeline_user.git_username is not None and git_user.username != pipeline_user.git_username
                git_name_modified = pipeline_user.friendly_name is not None and git_user.name != pipeline_user.friendly_name
                if git_username_modified or git_name_modified:
                    wrong_info = []
                    if git_username_modified:
                        wrong_info.append('username: expected {}, got {}'.format(
                            pipeline_user.git_username,
                            git_user.username
                        ))
                    if git_name_modified:
                        wrong_info.append('name: expected {}, got {}'.format(
                            pipeline_user.friendly_name,
                            git_user.name
                        ))
                    wrong_info_str = '; '.join(wrong_info)
                    print('User {} ({}) already exists at git, but has wrong info ({}). User\'s info will be updated'.format(
                        pipeline_user.friendly_name,
                        pipeline_user.email,
                        wrong_info_str
                    ))
                    result = self.__api__.update_user(
                        git_user.id,
                        pipeline_user.git_username if pipeline_user.git_username is not None else git_user.username,
                        pipeline_user.friendly_name if pipeline_user.friendly_name is not None else git_user.name
                    )
                    self.replace_user_by_email(pipeline_user.email, result)
                    self.synchronize_ssh_keys(pipeline_user, result)
                    return result
                else:
                    print('User {} ({}) already exists at git'.format(git_user.name, git_user.email))
                    if self.__config__.resync_user_ssh_keys:
                        self.synchronize_ssh_keys(pipeline_user, git_user)
                    return git_user
            if pipeline_user.friendly_name is not None:
                print('Creating user {} ({}).'.format(pipeline_user.friendly_name, pipeline_user.email))
                result = self.__api__.create_user(
                    pipeline_user.git_username,
                    pipeline_user.friendly_name,
                    pipeline_user.email,
                    GitServer.generate_password(100)
                )
                self.__users__.append(result)
                self.create_ssh_keys(pipeline_user, result)
                return result
        except GitLabException as error:
            print('Error synchronizing user {}: {}'.format(username, str(error)))
        except ConnectionError as error:
            print('Connection error while synchronizing user {}: {}'.format(username, str(error)))
        except KeyboardInterrupt:
            raise
        except:
            print('General error synchronizing user {}.'.format(username))
        return None

    def synchronize_ssh_keys(self, pipeline_user, git_user):
        user_private_key, user_public_key = self.__pipeline_server_.get_user_keys(pipeline_user)
        _, git_public_key = self.get_ssh_key(git_user)
        if user_private_key and user_public_key:
            if not git_public_key:
                self.add_user_ssh_key(git_user, user_public_key)
            elif user_public_key != git_public_key:
                self.replace_user_ssh_key(git_user, user_public_key)
        else:
            print('Generating ssh keys for user {} ({})'.format(git_user.name, git_user.email))
            private_key, public_key = self.generate_ssh_keys()
            if not git_public_key:
                self.add_user_ssh_key(git_user, public_key)
            else:
                self.replace_user_ssh_key(git_user, public_key)
            self.__pipeline_server_.update_user_keys(pipeline_user, private_key, public_key)

    def get_ssh_key(self, git_user):
        ssh_keys = self.__api__.get_user_ssh_keys(git_user.id)
        if not ssh_keys:
            return None, None
        for key in ssh_keys:
            if 'id' not in key or 'title' not in key or 'key' not in key:
                return None, None
            if key['title'] == self.__config__.git_ssh_title:
                return key['id'], self.get_ssh_key_value(key['key'])
        return None, None

    def get_ssh_key_value(self, key):
        # v4 returns the key with the comment GitLab appended to it: compare the type and the key only
        if self.__gitlab_api_version__ == 'v3':
            return key
        return ' '.join(key.split(' ')[:2]).strip()

    def add_user_ssh_key(self, git_user, public_key):
        print('Creating ssh public key for user {} ({}) in git'.format(git_user.name, git_user.email))
        self.__api__.add_user_ssh_key(git_user.id, self.__config__.git_ssh_title, public_key)

    def replace_user_ssh_key(self, git_user, public_key):
        self.remove_user_ssh_key(git_user)
        self.add_user_ssh_key(git_user, public_key)

    def remove_user_ssh_key(self, git_user):
        print('Removing ssh public key for user {} ({}) in git'.format(git_user.name, git_user.email))
        key_id, _ = self.get_ssh_key(git_user)
        if key_id:
            self.__api__.remove_user_ssh_key(git_user.id, key_id)

    def create_ssh_keys(self, pipeline_user, git_user):
        private_key, public_key = self.generate_ssh_keys()
        self.add_user_ssh_key(git_user, public_key)
        self.__pipeline_server_.update_user_keys(pipeline_user, private_key, public_key)

    def synchronize_group(self, group, members):
        git_group = self.find_git_group(group)
        if git_group is None:
            try:
                print('Creating group {}.'.format(group))
                git_group = self.__api__.create_group('{}{}'.format(
                    self.__config__.git_group_prefix,
                    group
                ))
                self.__groups__.append(git_group)
            except GitLabException as error:
                print('Error creating a group {}: {}'.format(group, str(error)))
            except ConnectionError as error:
                print('Connection error while creating a group {}: {}'.format(group, str(error)))
            except KeyboardInterrupt:
                raise
            except:
                print('General error creating a group {}.'.format(group))
        if git_group is not None:
            print('Appending users to group {}'.format(group))
            try:
                group_users = self.__api__.get_group_members(git_group.id)
                unused_users = list(map(lambda x: x.id,
                                   filter(lambda x: x.username is not None and x.username.lower() != self.__root_user_name__,
                                          group_users)))
            except GitLabException as error:
                print('Error fetching group users: {}'.format(str(error)))
            except ConnectionError as error:
                print('Connection error while fetching group users: {}'.format(str(error)))
            except KeyboardInterrupt:
                raise
            except:
                print('General error (while fetching group users) occurred.')
            for user in members:
                user_id = self.add_user_to_group(git_group, user, unused_users, group)
                if user_id in unused_users:
                    unused_users.remove(user_id)
            for user_id in unused_users:
                git_user = self.find_user_by_id(user_id)
                if git_user is not None:
                    if self.__pipeline_server_.user_skipped(git_user.email):
                        print('User {} has duplicated email set and wont be synchronized'.format(
                            git_user.email
                        ))
                        continue
                    print('Removing user {} from group {}'.format(git_user.name, group))
                    try:
                        self.__api__.remove_user_from_group(git_group.id, user_id)
                    except GitLabException as error:
                        print('Error removing user {} from group {}: {}'.format(git_user.name, group, str(error)))
                    except ConnectionError as error:
                        print('Connection error while removing user {} from group {}: {}'.format(
                            git_user.name,
                            group,
                            str(error)
                        ))
                    except KeyboardInterrupt:
                        raise
                    except:
                        print('General error removing user {} from group {}.'.format(git_user.name, group))

    def add_user_to_group(self, group, username, group_members_ids, group_friendly_name):
        user_modified = False
        pipeline_user = self.__pipeline_server_.find_user_by_username(username)
        if pipeline_user is None:
            print('Unknown user {}'.format(username))
            return None
        if pipeline_user.email is None:
            print('User {} has no email set'.format(username))
            return None
        if pipeline_user.blocked:
            # Not returning the GitLab user's id leaves them among the members to remove from the group
            print('User {} ({}) is blocked and wont be appended to group {}'.format(
                pipeline_user.friendly_name,
                pipeline_user.email,
                group_friendly_name
            ))
            return None
        if self.__pipeline_server_.user_skipped(pipeline_user.email):
            print('User {} ({}) has duplicated email set'.format(
                pipeline_user.friendly_name,
                pipeline_user.email
            ))
            return None
        git_user = self.find_user_by_email(pipeline_user.email)
        if git_user is None:
            git_user = self.synchronize_user(username)
        if git_user is not None:
            error_occurred = False
            if git_user.id not in group_members_ids:
                print('Appending user {} ({}) to group {} ({})'.format(
                    pipeline_user.friendly_name,
                    git_user.email,
                    group_friendly_name,
                    group.name
                ))
                try:
                    self.__api__.append_user_to_group(group.id, git_user.id, 40)
                    user_modified = True
                except GitLabException as error:
                    error_occurred = True
                    print('Error appending user {} to group {}: {}'.format(username, group.name, str(error)))
                except ConnectionError as error:
                    error_occurred = True
                    print('Connection error while appending user {} to group {}: {}'.format(
                        username,
                        group.name,
                        str(error)
                    ))
                except KeyboardInterrupt:
                    raise
                except:
                    error_occurred = True
                    print('General error appending user {} to group.'.format(username, group.name))
            else:
                print('User {} ({}) already belongs to group {} ({})'.format(
                    pipeline_user.friendly_name,
                    git_user.email,
                    group_friendly_name,
                    group.name
                ))
            if not error_occurred:
                try:
                    if user_modified or self.__config__.resync_user_ssh_keys:
                        self.synchronize_ssh_keys(pipeline_user, git_user)
                except GitLabException as error:
                    print('Error synchronizing ssh keys for user {} ({}): {}'.format(
                        git_user.name,
                        git_user.email,
                        str(error)
                    ))
                except ConnectionError as error:
                    print('Connection error while synchronizing ssh keys for user {} ({}): {}'.format(
                        git_user.name,
                        git_user.email,
                        str(error)
                    ))
                except KeyboardInterrupt:
                    raise
                except:
                    print('General error synchronizing ssh keys for user {} ({}).'.format(
                        git_user.name,
                        git_user.email
                    ))
            return git_user.id
        return None

    @classmethod
    def access_level_description(cls, access_level):
        if access_level == 10:
            return 'Guest access (read only)'
        elif access_level == 20:
            return 'Reporter access (read only)'
        elif access_level == 30:
            return 'Developer access'
        elif access_level == 40:
            return 'Master access'
        elif access_level == 50:
            return 'Owner'
        return ''

    def clear_users_and_groups(self):
        if not self.initialized:
            print('Skipping server {}'.format(self.__server__))
        else:
            for user in self.__users__:
                if user.username != self.__root_user_name__:
                    try:
                        self.__api__.remove_user(user.id)
                        print('User {} ({}) removed.'.format(user.name, user.username))
                    except GitLabException as error:
                        print('Error removing user {} ({}): {}'.format(user.username, self.__server__, str(error)))
            for group in self.__groups__:
                try:
                    self.__api__.remove_group(group.id)
                    print('Group #{} {} removed.'.format(group.id, group.name))
                except GitLabException as error:
                    print('Error removing group {} ({}): {}'.format(group.name, self.__server__, str(error)))

    @classmethod
    def generate_ssh_keys(cls):
        key = rsa.generate_private_key(
            public_exponent=65537,
            key_size=4096,
            backend=default_backend()
        )
        private_key = key.private_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PrivateFormat.PKCS8,
            encryption_algorithm=serialization.NoEncryption())
        public_key = key.public_key().public_bytes(
            encoding=serialization.Encoding.OpenSSH,
            format=serialization.PublicFormat.OpenSSH
        )
        # The keys go to JSON request bodies: the public one to GitLab, both to the metadata of the user
        return to_str(private_key), to_str(public_key)
