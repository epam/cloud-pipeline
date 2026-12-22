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

from src.utilities.storage_path_permissions_manager import is_user_admin_or_owner


@pytest.mark.parametrize('role', ['ROLE_ADMIN', 'ROLE_STORAGE_ADMIN', 'ROLE_LIBRARY_ADMIN'])
def test_storage_administrators_skip_path_permissions(role):
    assert is_user_admin_or_owner({'userName': 'USER', 'roles': [{'name': role}], 'groups': []}, 'OWNER')
    assert is_user_admin_or_owner({'userName': 'USER', 'roles': [], 'groups': [role.lower()]}, 'OWNER')


def test_the_storage_owner_skips_path_permissions():
    assert is_user_admin_or_owner({'userName': 'owner', 'roles': [], 'groups': []}, 'OWNER')


def test_other_users_get_path_permissions():
    user = {'userName': 'USER', 'roles': [{'name': 'ROLE_STORAGE_MANAGER'}], 'groups': ['ROLE_PIPELINE_ADMIN']}

    assert not is_user_admin_or_owner(user, 'OWNER')
