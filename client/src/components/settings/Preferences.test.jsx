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
import {renderWithStores, screen, fn} from '@test';
import Preferences from './Preferences';

const PREFERENCES = [
  {name: 'git.host', value: 'gitlab', type: 'STRING', visible: false, preferenceGroup: 'GIT'},
  {name: 'git.fork.enabled', value: 'true', type: 'BOOLEAN', visible: true, preferenceGroup: 'GIT'}
];

function renderPreferences (user) {
  const stores = {
    preferences: observable({
      loaded: true,
      pending: false,
      error: undefined,
      value: PREFERENCES,
      fetch: fn()
    }),
    router: {push: fn()},
    authenticatedUserInfo: observable({loaded: true, pending: false, value: user})
  };
  return renderWithStores(<Preferences />, stores);
}

const READER = {admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]};
const ADMIN = {admin: true, roles: [{name: 'ROLE_ADMIN'}]};
const USER = {admin: false, roles: [{name: 'ROLE_USER'}]};

test('shows the preferences to a settings reader, with nothing to change them', async () => {
  renderPreferences(READER);

  expect(await screen.findByText('git.host')).toBeTruthy();
  expect(screen.getByText('git.fork.enabled')).toBeTruthy();
  expect(screen.getByDisplayValue('gitlab').disabled).toBe(true);
  expect(screen.getByRole('checkbox').disabled).toBe(true);
  expect(screen.queryByText('Save')).toBeNull();
  expect(screen.queryByText('Revert')).toBeNull();
});

test('lets an admin change the preferences', async () => {
  renderPreferences(ADMIN);

  expect(await screen.findByText('git.host')).toBeTruthy();
  expect(screen.getByDisplayValue('gitlab').disabled).toBe(false);
  expect(screen.getByText('Save')).toBeTruthy();
});

test('denies the preferences to a plain user', () => {
  renderPreferences(USER);

  expect(screen.getByText('Access is denied')).toBeTruthy();
});
