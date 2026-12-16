/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import React from 'react';
import {observable} from 'mobx';
import {renderWithRouter, screen, stubApi, fn} from '@test';
import UserManagementForm from './UserManagementForm';

function store (value = []) {
  return observable({loaded: true, pending: false, value, fetch: fn(), fetchIfNeededOrWait: fn()});
}

function renderForm (user) {
  stubApi({}).reply(/.*/, []);
  const stores = {
    authenticatedUserInfo: observable({loaded: true, pending: false, value: user}),
    dataStorages: store(),
    userMetadataKeys: store(),
    users: store(),
    preferences: store()
  };
  return renderWithRouter(<UserManagementForm />, {stores});
}

test('lists the user management sections for a settings reader', async () => {
  renderForm({admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]});

  expect((await screen.findAllByText('Users')).length).toBeGreaterThan(0);
  expect(screen.getAllByText('Groups').length).toBeGreaterThan(0);
  expect(screen.getAllByText('Roles').length).toBeGreaterThan(0);
});

test('denies the user management to a user with no access to users', async () => {
  renderForm({admin: false, roles: [{name: 'ROLE_USER'}]});

  expect(await screen.findByText('Access is denied')).toBeTruthy();
});
