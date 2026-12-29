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

# Exercises the full sync flow (users/pipelines/preferences/gitlab all mocked, no network):
# `python3 -m unittest test_syncgit`.

import json
import os
import shutil
import tempfile
import unittest

os.environ['API'] = 'https://pipeline.example.com/restapi'
os.environ['API_TOKEN'] = 'test-token'

from unittest import mock

from internal.config import Config
from internal.model.user_model import UserModel
from internal.model.pipeline_model import PipelineModel
from internal.model.preference_model import PreferenceModel
from internal.model.git_user import GitUser
from internal.model.git_group import GitGroup
from internal.model.git_project import GitProject
from internal.api.gitlab_api import GitLab
from internal.synchronization.pipeline_server import PipelineServer
from internal.synchronization.git_server import GitServer
import syncgit


class SyncgitFlowTest(unittest.TestCase):

    def setUp(self):
        self.user = UserModel.load({
            'id': 1,
            'userName': 'jdoe',
            'email': 'jdoe@example.com',
            'attributes': {'Name': 'John Doe'},
            'roles': [{'id': 1, 'name': 'ROLE_USER', 'predefined': True}],
            'groups': ['ANALYSTS']
        })
        self.pipeline = PipelineModel.load({
            'id': 42,
            'name': 'demo-pipeline',
            'repository': 'https://git.example.com/research/demo-pipeline.git',
            'permissions': [
                {'sid': {'name': 'jdoe', 'principal': True}, 'mask': 5},
                {'sid': {'name': 'ANALYSTS', 'principal': False}, 'mask': 5}
            ]
        })
        self.preferences = [
            PreferenceModel.load({'name': 'git.token', 'value': 'glpat-xxx'}),
            PreferenceModel.load({'name': 'git.user.name', 'value': 'root'}),
            PreferenceModel.load({'name': 'git.gitlab.api.version', 'value': 'v4'}),
        ]
        self.git_user = GitUser.load({
            'id': 100, 'username': 'jdoe', 'name': 'John Doe',
            'email': 'jdoe@example.com', 'access_level': 30
        })
        self.stale_git_user = GitUser.load({
            'id': 200, 'username': 'stale_guy', 'name': 'Stale Guy',
            'email': 'stale@example.com', 'access_level': 30
        })
        self.git_project = GitProject.load({
            'id': 7, 'name': 'demo-pipeline', 'path_with_namespace': 'research/demo-pipeline',
            'shared_with_groups': []
        })

    def test_synchronize_end_to_end(self):
        # Has no entry in the pipeline permissions, only the role
        reader = UserModel.load({
            'id': 2,
            'userName': 'rreader',
            'email': 'rreader@example.com',
            'attributes': {'Name': 'Rita Reader'},
            'roles': [{'id': 2, 'name': 'ROLE_PIPELINE_READER', 'predefined': True}],
            'groups': []
        })
        git_reader = GitUser.load({
            'id': 101, 'username': 'rreader', 'name': 'Rita Reader',
            'email': 'rreader@example.com', 'access_level': 30
        })
        git_users = {'jdoe@example.com': self.git_user, 'rreader@example.com': git_reader}
        # A fixed id per group name: Python 3 salts the hash of a str in every process, so two names may collide
        group_ids = {}
        with mock.patch('internal.api.users_api.Users.list', return_value=[self.user, reader]), \
             mock.patch('internal.api.pipeline_api.Pipeline.list', return_value=([self.pipeline], 1)), \
             mock.patch('internal.api.preference_api.Preference.list', return_value=self.preferences), \
             mock.patch('internal.api.metadata_api.Metadata.load', return_value={}), \
             mock.patch('internal.api.metadata_api.Metadata.update_keys'), \
             mock.patch.object(GitLab, 'list_users', return_value=[]), \
             mock.patch.object(GitLab, 'list_groups', return_value=[]), \
             mock.patch.object(GitLab, 'get_project', return_value=self.git_project), \
             mock.patch.object(GitLab, 'get_project_members', return_value=[]), \
             mock.patch.object(GitLab, 'get_user_ssh_keys', return_value=[]), \
             mock.patch.object(
                 GitLab, 'create_user',
                 side_effect=lambda username, name, email, password: git_users[email]
             ) as create_user, \
             mock.patch.object(
                 GitLab, 'create_group',
                 side_effect=lambda name: GitGroup.load({'id': group_ids.setdefault(name, 500 + len(group_ids)),
                                                       'name': name})
             ) as create_group, \
             mock.patch.object(GitLab, 'add_user_ssh_key') as add_user_ssh_key, \
             mock.patch.object(GitLab, 'append_user_to_group') as append_user_to_group, \
             mock.patch.object(GitLab, 'add_user_to_project') as add_user_to_project, \
             mock.patch.object(GitLab, 'add_group_to_project') as add_group_to_project, \
             mock.patch.object(GitLab, 'get_group_members', return_value=[]):

            server = PipelineServer()
            server.synchronize()

            # ANALYSTS (from the fixture permission) plus ROLE_ADMIN, ROLE_PIPELINE_ADMIN,
            # ROLE_LIBRARY_ADMIN and ROLE_PIPELINE_READER (added automatically by
            # PipelineServer.list_pipelines() for every pipeline). The reader gets a GitLab account
            # and joins the ROLE_PIPELINE_READER group.
            self.assertEqual(create_user.call_count, 2)
            self.assertEqual(create_group.call_count, 5)
            add_user_ssh_key.assert_called()
            self.assertEqual(append_user_to_group.call_count, 2)
            append_user_to_group.assert_any_call(group_ids['PIPELINE-ROLE_PIPELINE_READER'], 101, 40)
            add_user_to_project.assert_called_once()
            self.assertEqual(add_group_to_project.call_count, 5)
            add_group_to_project.assert_any_call(
                'research%2Fdemo-pipeline', group_ids['PIPELINE-ROLE_PIPELINE_ADMIN'], 40)
            add_group_to_project.assert_any_call(
                'research%2Fdemo-pipeline', group_ids['PIPELINE-ROLE_LIBRARY_ADMIN'], 40)
            add_group_to_project.assert_any_call(
                'research%2Fdemo-pipeline', group_ids['PIPELINE-ROLE_PIPELINE_READER'], 20)

        members = server.get_group_members('ANALYSTS')
        self.assertEqual(members, ['jdoe'])
        readers = server.get_group_members('ROLE_PIPELINE_READER')
        self.assertEqual(readers, ['rreader'])

    def test_sync_command_does_not_crash_with_no_extra_pipeline_ids(self):
        # Regression test: syncgit.py wrapped its pipeline_ids in a bare map(...), which has no
        # __len__ under Python 3. PipelineServer.synchronize() evaluates len(pipeline_ids) inside
        # its own try/except (pipeline_server.py's bare `except: print(...)`), so the resulting
        # TypeError is swallowed rather than propagating - a naive "call it and see if it raises"
        # test would pass whether or not the bug is present. Assert on the actually-observable
        # effect instead: with the bug, the TypeError fires before synchronize_pipeline() is ever
        # reached, so it is never called; fixed, it is called once for the one listed pipeline.
        with mock.patch('internal.api.users_api.Users.list', return_value=[]), \
             mock.patch('internal.api.pipeline_api.Pipeline.list', return_value=([self.pipeline], 1)), \
             mock.patch.object(PipelineServer, 'synchronize_pipeline') as synchronize_pipeline:
            syncgit.main(['sync'])

            synchronize_pipeline.assert_called_once_with(self.pipeline)

    def test_synchronize_group_removes_a_stale_member_no_longer_in_the_group(self):
        # Regression test: unused_users was a bare map(filter(...)) never wrapped in list(...).
        # A single-use Python 3 iterator gets partially drained by the "is this member already
        # in the group" check inside add_user_to_group, so by the time the stale-member sweep
        # (`for user_id in unused_users`) runs afterwards, it silently finds nothing left to
        # remove - stale_git_user below would never be dropped from the group under the bug,
        # even though it is not one of the currently-desired `members`.
        pipeline_server = mock.MagicMock()
        pipeline_server.find_user_by_username.return_value = self.user
        pipeline_server.user_skipped.return_value = False
        pipeline_server.get_user_keys.return_value = (None, None)

        with mock.patch.object(GitLab, 'list_users', return_value=[self.git_user, self.stale_git_user]), \
             mock.patch.object(GitLab, 'list_groups', return_value=[]), \
             mock.patch('internal.synchronization.git_server.Preference.list', return_value=self.preferences), \
             mock.patch.object(GitLab, 'get_group_members', return_value=[self.git_user, self.stale_git_user]), \
             mock.patch.object(GitLab, 'get_user_ssh_keys', return_value=[]), \
             mock.patch.object(GitLab, 'add_user_ssh_key'), \
             mock.patch.object(GitLab, 'remove_user_from_group') as remove_user_from_group, \
             mock.patch.object(
                 GitLab, 'create_group',
                 side_effect=lambda name: GitGroup.load({'id': 5, 'name': name})
             ):
            git_server = GitServer('https://git.example.com', pipeline_server)
            git_server.initialize()
            # Only 'jdoe' is still a desired member; stale_git_user (id 200) is not in this
            # list, so it must be swept out of the group.
            git_server.synchronize_group('ANALYSTS', ['jdoe'])

            remove_user_from_group.assert_called_once_with(5, 200)

    def test_get_distinct_git_servers_is_a_generator_not_a_broken_iterator(self):
        with mock.patch('internal.api.pipeline_api.Pipeline.list', return_value=([self.pipeline], 1)), \
             mock.patch('internal.api.preference_api.Preference.list', return_value=self.preferences), \
             mock.patch.object(GitLab, 'list_users', return_value=[]), \
             mock.patch.object(GitLab, 'list_groups', return_value=[]):
            server = PipelineServer()
            server.__users__ = [self.user]
            servers = list(server.get_distinct_git_servers())
            self.assertEqual(len(servers), 1)
            self.assertTrue(servers[0].initialized)

    def test_generated_ssh_keys_go_to_gitlab_and_to_the_metadata_as_text(self):
        # GitLab gets the public key in a JSON request body, the platform metadata gets both keys in one: under
        # Python 3, the bytes that cryptography returns cannot be written there
        pipeline_server = mock.MagicMock()
        pipeline_server.get_user_keys.return_value = (None, None)

        with mock.patch('internal.synchronization.git_server.Preference.list', return_value=self.preferences), \
             mock.patch.object(GitLab, 'list_users', return_value=[self.git_user]), \
             mock.patch.object(GitLab, 'list_groups', return_value=[]), \
             mock.patch.object(GitLab, 'get_user_ssh_keys', return_value=[]), \
             mock.patch.object(GitLab, 'add_user_ssh_key') as add_user_ssh_key:
            git_server = GitServer('https://git.example.com', pipeline_server)
            git_server.initialize()
            git_server.synchronize_ssh_keys(self.user, self.git_user)

        _, _, public_key = add_user_ssh_key.call_args[0]
        _, private_key, metadata_public_key = pipeline_server.update_user_keys.call_args[0]
        self.assertEqual(public_key, metadata_public_key)
        json.dumps({'title': 'key', 'key': public_key})
        json.dumps({'private': {'value': private_key}, 'public': {'value': public_key}})


    def test_list_pipelines_shares_every_pipeline_with_the_admin_pipeline_and_library_role_groups(self):
        with mock.patch('internal.api.pipeline_api.Pipeline.list', return_value=([self.pipeline], 1)):
            pipelines = list(PipelineServer().list_pipelines())

        self.assertEqual(len(pipelines), 1)
        self.assertEqual(self._group_permissions(pipelines[0]), [
            ('ANALYSTS', 40),
            ('ROLE_ADMIN', 40),
            ('ROLE_LIBRARY_ADMIN', 40),
            ('ROLE_PIPELINE_ADMIN', 40),
            ('ROLE_PIPELINE_READER', 20)
        ])

    def test_list_pipelines_keeps_one_entry_with_the_higher_level_for_a_role_set_in_the_acl(self):
        pipeline = PipelineModel.load({
            'id': 43,
            'name': 'shared-pipeline',
            'repository': 'https://git.example.com/research/shared-pipeline.git',
            'permissions': [
                # READ only (reporter) is raised to the maintainer level of the role
                {'sid': {'name': 'ROLE_PIPELINE_ADMIN', 'principal': False}, 'mask': 1},
                # READ and WRITE (maintainer) is kept over the reporter level of the role
                {'sid': {'name': 'ROLE_PIPELINE_READER', 'principal': False}, 'mask': 5}
            ]
        })
        with mock.patch('internal.api.pipeline_api.Pipeline.list', return_value=([pipeline], 1)):
            pipelines = list(PipelineServer().list_pipelines())

        self.assertEqual(self._group_permissions(pipelines[0]), [
            ('ROLE_ADMIN', 40),
            ('ROLE_LIBRARY_ADMIN', 40),
            ('ROLE_PIPELINE_ADMIN', 40),
            ('ROLE_PIPELINE_READER', 40)
        ])

    def test_add_group_permission_merges_only_a_group_entry_of_the_same_name(self):
        pipeline = PipelineModel.load({
            'id': 44,
            'name': 'named-pipeline',
            'permissions': [
                {'sid': {'name': 'readers', 'principal': False}, 'mask': 1},
                {'sid': {'name': 'ROLE_PIPELINE_ADMIN', 'principal': True}, 'mask': 1}
            ]
        })

        pipeline.add_group_permission('READERS', 40)
        pipeline.add_group_permission('ROLE_PIPELINE_ADMIN', 40)

        self.assertEqual(
            sorted((x.name, x.principal, x.access_level) for x in pipeline.permissions),
            [('ROLE_PIPELINE_ADMIN', False, 40), ('ROLE_PIPELINE_ADMIN', True, 20), ('readers', False, 40)]
        )

    def test_configure_stores_the_pipeline_role_group_names(self):
        config_dir = tempfile.mkdtemp()
        try:
            with mock.patch.object(Config, 'config_path', return_value=os.path.join(config_dir, 'config.json')):
                with self.assertRaises(SystemExit) as configure:
                    syncgit.main(['configure', '--pipeline-admins-group=PIPELINE_ADMINS',
                                  '--pipeline-readers-group=PIPELINE_READERS',
                                  '--library-admins-group=LIBRARY_ADMINS'])
                self.assertEqual(configure.exception.code, 0)
                # The configuration file is read only when API and API_TOKEN are not in the environment
                with mock.patch.dict(os.environ):
                    del os.environ['API']
                    config = Config.instance()
        finally:
            shutil.rmtree(config_dir)

        self.assertEqual(config.pipeline_admins_group_name, 'PIPELINE_ADMINS')
        self.assertEqual(config.pipeline_readers_group_name, 'PIPELINE_READERS')
        self.assertEqual(config.library_admins_group_name, 'LIBRARY_ADMINS')
        self.assertEqual(config.admins_group_name, 'ROLE_ADMIN')

    @staticmethod
    def _group_permissions(pipeline):
        return sorted((x.name, x.access_level) for x in pipeline.permissions if not x.principal)


class BlockedUsersAndSharedRepositoriesTest(unittest.TestCase):

    REPOSITORY = 'https://git.example.com/research/shared.git'
    PROJECT = 'research%2Fshared'

    def setUp(self):
        self.preferences = [
            PreferenceModel.load({'name': 'git.token', 'value': 'glpat-xxx'}),
            PreferenceModel.load({'name': 'git.user.name', 'value': 'root'}),
            PreferenceModel.load({'name': 'git.gitlab.api.version', 'value': 'v4'}),
        ]
        # The same person: an old blocked account and the new active one, with the same email in another case
        self.old_account = self._user(1, 'OLD001', 'Jane.Doe@example.com', blocked=True, name='Jane Doe')
        self.new_account = self._user(2, 'NEW002', 'jane.doe@example.com', name='Jane Doe')
        self.git_jane = GitUser.load({'id': 100, 'username': 'NEW002', 'name': 'Jane Doe',
                                      'email': 'jane.doe@example.com', 'access_level': 20})
        self.git_project = GitProject.load({'id': 7, 'name': 'shared', 'path_with_namespace': 'research/shared',
                                            'shared_with_groups': []})

    @staticmethod
    def _user(identifier, username, email, blocked=False, groups=None, name=None):
        return UserModel.load({'id': identifier, 'userName': username, 'email': email, 'blocked': blocked,
                               'attributes': {'Name': name or username}, 'roles': [], 'groups': groups or []})

    @classmethod
    def _pipeline(cls, identifier, permissions, repository=REPOSITORY, owner=None):
        json_data = {'id': identifier, 'name': 'pipeline-{}'.format(identifier), 'repository': repository,
                     'permissions': [{'sid': {'name': name, 'principal': principal}, 'mask': mask}
                                     for name, principal, mask in permissions]}
        if owner:
            json_data['owner'] = owner
        return PipelineModel.load(json_data)

    def _pipeline_server(self, users):
        with mock.patch('internal.api.users_api.Users.list', return_value=users):
            server = PipelineServer()
            server.__load_users__()
        return server

    def _sync_project(self, users, pipeline, members):
        server = self._pipeline_server(users)
        with mock.patch('internal.synchronization.git_server.Preference.list', return_value=self.preferences), \
             mock.patch.object(GitLab, 'list_users', return_value=[self.git_jane]), \
             mock.patch.object(GitLab, 'list_groups', return_value=[]), \
             mock.patch.object(GitLab, 'get_project', return_value=self.git_project), \
             mock.patch.object(GitLab, 'get_project_members', return_value=members), \
             mock.patch.object(GitLab, 'get_user_ssh_keys', return_value=[]), \
             mock.patch('internal.api.metadata_api.Metadata.load', return_value={}), \
             mock.patch('internal.api.metadata_api.Metadata.update_keys'), \
             mock.patch.object(GitLab, 'add_user_ssh_key'), \
             mock.patch.object(GitLab, 'create_user') as create_user, \
             mock.patch.object(GitLab, 'remove_user_from_project') as remove_user_from_project, \
             mock.patch.object(GitLab, 'add_user_to_project') as add_user_to_project:
            git_server = GitServer('https://git.example.com', server)
            git_server.initialize()
            git_server.synchronize(pipeline)
        return create_user, remove_user_from_project, add_user_to_project

    def test_user_model_loads_the_blocked_flag(self):
        self.assertTrue(self.old_account.blocked)
        self.assertFalse(self.new_account.blocked)
        self.assertFalse(UserModel.load({'id': 3, 'userName': 'x'}).blocked)

    def test_repository_key_ignores_case_trailing_slash_and_git_suffix(self):
        keys = {self._pipeline(i, [], repository=r).repository_key() for i, r in enumerate([
            'https://git.example.com/research/shared.git',
            'https://GIT.example.com/Research/Shared',
            'https://git.example.com/research/shared.git/',
            ' https://git.example.com/research/shared/ '])}
        self.assertEqual(keys, {'https://git.example.com/research/shared'})
        self.assertIsNone(self._pipeline(9, [], repository=None).repository_key())

    def test_merge_keeps_every_permission_once_with_the_highest_level(self):
        first = self._pipeline(1, [('NEW002', True, 1), ('ANALYSTS', False, 5)], owner='OWNER1')
        second = self._pipeline(2, [('new002', True, 5), ('READERS', False, 1)], owner='OWNER2')

        merged = PipelineModel.merge([first, second])

        self.assertEqual(merged.identifier, 1)
        self.assertEqual(merged.repository, self.REPOSITORY)
        self.assertEqual(sorted((x.name.lower(), x.principal, x.access_level) for x in merged.permissions), [
            ('analysts', False, 40), ('new002', True, 40), ('owner1', True, 40), ('owner2', True, 40),
            ('readers', False, 20)])
        # The pipelines themselves are not changed
        self.assertEqual([x.access_level for x in first.permissions if x.name == 'NEW002'], [20])

    def test_find_user_by_email_prefers_the_active_account(self):
        server = self._pipeline_server([self.old_account, self.new_account])
        self.assertEqual(server.find_user_by_email('JANE.DOE@example.com').username, 'NEW002')

        only_blocked = self._pipeline_server([self.old_account])
        self.assertEqual(only_blocked.find_user_by_email('jane.doe@example.com').username, 'OLD001')

    def test_only_active_accounts_count_as_a_duplicated_email(self):
        server = self._pipeline_server([self.old_account, self.new_account])
        self.assertFalse(server.user_skipped('Jane.Doe@example.com'))

        twin = self._user(3, 'TWIN003', 'JANE.DOE@EXAMPLE.COM')
        server = self._pipeline_server([self.old_account, self.new_account, twin])
        # The emails differ in case only: both forms are skipped
        self.assertTrue(server.user_skipped('Jane.Doe@example.com'))
        self.assertTrue(server.user_skipped('jane.doe@example.com'))
        self.assertFalse(server.user_skipped(None))

    def test_synchronize_merges_the_pipelines_sharing_a_repository(self):
        first = self._pipeline(1, [('NEW002', True, 1)])
        second = self._pipeline(2, [('OTHER', True, 5)], repository='https://git.example.com/research/SHARED')
        alone = self._pipeline(3, [('NEW002', True, 1)], repository='https://git.example.com/research/alone.git')
        with mock.patch('internal.api.users_api.Users.list', return_value=[self.new_account]), \
             mock.patch('internal.api.pipeline_api.Pipeline.list', return_value=([first, second, alone], 3)), \
             mock.patch.object(PipelineServer, 'synchronize_pipeline') as synchronize_pipeline:
            PipelineServer().synchronize()
            synced = [call[0][0] for call in synchronize_pipeline.call_args_list]
            self.assertEqual([x.identifier for x in synced], [1, 3])
            self.assertEqual(sorted(x.name for x in synced[0].permissions if x.principal), ['NEW002', 'OTHER'])

            # Asked for one of the two, the sync still applies the permissions of both
            synchronize_pipeline.reset_mock()
            PipelineServer().synchronize([2])
            synced = [call[0][0] for call in synchronize_pipeline.call_args_list]
            self.assertEqual(len(synced), 1)
            self.assertEqual(sorted(x.name for x in synced[0].permissions if x.principal), ['NEW002', 'OTHER'])

    def test_a_blocked_account_with_the_same_email_does_not_remove_the_member(self):
        pipeline = self._pipeline(1, [('NEW002', True, 1)])
        _, remove_user_from_project, add_user_to_project = self._sync_project(
            [self.old_account, self.new_account], pipeline, [self.git_jane])

        remove_user_from_project.assert_not_called()
        add_user_to_project.assert_not_called()

    def test_a_blocked_user_is_removed_from_the_project_and_not_added_back(self):
        # The blocked user still has the permission on the pipeline
        pipeline = self._pipeline(1, [('OLD001', True, 1)])
        create_user, remove_user_from_project, add_user_to_project = self._sync_project(
            [self.old_account], pipeline, [self.git_jane])

        remove_user_from_project.assert_called_once_with(self.PROJECT, 100)
        add_user_to_project.assert_not_called()
        create_user.assert_not_called()

    def test_a_blocked_user_who_is_not_a_member_is_not_added(self):
        pipeline = self._pipeline(1, [('OLD001', True, 1)], owner='OLD001')
        create_user, remove_user_from_project, add_user_to_project = self._sync_project(
            [self.old_account], pipeline, [])

        add_user_to_project.assert_not_called()
        create_user.assert_not_called()
        remove_user_from_project.assert_not_called()

    def test_a_blocked_user_is_removed_from_a_group(self):
        server = self._pipeline_server([self.old_account])
        git_active = GitUser.load({'id': 101, 'username': 'ACTIVE', 'name': 'Active',
                                   'email': 'active@example.com', 'access_level': 40})
        server.__users__.append(self._user(4, 'ACTIVE', 'active@example.com', name='Active'))
        with mock.patch('internal.synchronization.git_server.Preference.list', return_value=self.preferences), \
             mock.patch.object(GitLab, 'list_users', return_value=[self.git_jane, git_active]), \
             mock.patch.object(GitLab, 'list_groups',
                               return_value=[GitGroup.load({'id': 5, 'name': 'PIPELINE-ANALYSTS'})]), \
             mock.patch.object(GitLab, 'get_group_members', return_value=[self.git_jane, git_active]), \
             mock.patch('internal.api.metadata_api.Metadata.load', return_value={}), \
             mock.patch('internal.api.metadata_api.Metadata.update_keys'), \
             mock.patch.object(GitLab, 'add_user_ssh_key'), \
             mock.patch.object(GitLab, 'get_user_ssh_keys', return_value=[]), \
             mock.patch.object(GitLab, 'append_user_to_group') as append_user_to_group, \
             mock.patch.object(GitLab, 'remove_user_from_group') as remove_user_from_group:
            git_server = GitServer('https://git.example.com', server)
            git_server.initialize()
            git_server.synchronize_group('ANALYSTS', ['OLD001', 'ACTIVE'])

        remove_user_from_group.assert_called_once_with(5, 100)
        append_user_to_group.assert_not_called()


class GenerateSshKeysTest(unittest.TestCase):

    def test_keys_are_text(self):
        private_key, public_key = GitServer.generate_ssh_keys()

        # Compares the types only: a failure does not print the key
        self.assertEqual(str, type(private_key))
        self.assertEqual(str, type(public_key))
        self.assertTrue(private_key.startswith('-----BEGIN PRIVATE KEY-----'))
        self.assertTrue(public_key.startswith('ssh-rsa '))


if __name__ == '__main__':
    unittest.main()
