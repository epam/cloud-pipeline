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

import pytest
from mock import patch

from src.utilities.datastorage_du_operation import DataUsageCommand
from src.utilities.user_operations_manager import UserOperationsManager

STORAGE_ADMIN_ROLES = ['ROLE_ADMIN', 'ROLE_STORAGE_ADMIN', 'ROLE_LIBRARY_ADMIN']


def _user(roles=(), groups=()):
    return {'userName': 'USER', 'roles': [{'name': role} for role in roles], 'groups': list(groups)}


def _manager(user):
    with patch('src.utilities.user_operations_manager.User.whoami', return_value=user):
        return UserOperationsManager()


def _du(generation):
    return DataUsageCommand('storage', None, None, False, 'brief', generation, 'Mb')


@pytest.mark.parametrize('role', STORAGE_ADMIN_ROLES)
def test_storage_administrators_have_storage_archive_permissions(role):
    assert _manager(_user(roles=[role])).has_storage_archive_permissions('storage', owner='OWNER')
    assert _manager(_user(groups=[role.lower()])).has_storage_archive_permissions('storage', owner='OWNER')


def test_other_users_have_no_storage_archive_permissions_on_a_foreign_storage():
    user = _user(roles=['ROLE_STORAGE_MANAGER'], groups=['ROLE_PIPELINE_ADMIN'])

    assert not _manager(user).has_storage_archive_permissions('storage', owner='OWNER')


@pytest.mark.parametrize('role', STORAGE_ADMIN_ROLES)
def test_storage_administrators_may_load_old_versions_of_a_foreign_storage(role):
    with patch('src.utilities.datastorage_du_operation.UserOperationsManager',
               return_value=_manager(_user(roles=[role]))), \
            patch('src.utilities.datastorage_du_operation.Entity.load_by_id_or_name') as load_entity:
        command = _du('old')
        command._validate_generation_permissions()

    assert command.generation == 'old'
    load_entity.assert_not_called()


def test_other_users_may_not_load_old_versions_of_a_foreign_storage():
    with patch('src.utilities.datastorage_du_operation.UserOperationsManager',
               return_value=_manager(_user(roles=['ROLE_STORAGE_MANAGER']))), \
            patch('src.utilities.datastorage_du_operation.Entity.load_by_id_or_name',
                  return_value={'owner': 'OWNER'}):
        with pytest.raises(RuntimeError):
            _du('old')._validate_generation_permissions()
