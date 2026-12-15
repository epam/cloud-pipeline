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
import SystemDictionaries from './SystemDictionaries';

const DICTIONARIES = [
  {key: 'Project', values: [{value: 'alpha', links: []}, {value: 'beta', links: []}]}
];

function renderDictionaries (user) {
  const stores = {
    authenticatedUserInfo: observable({loaded: true, pending: false, value: user}),
    systemDictionaries: observable({
      loaded: true,
      pending: false,
      error: undefined,
      value: DICTIONARIES,
      fetch: fn()
    })
  };
  return renderWithStores(<SystemDictionaries />, stores);
}

test('shows the dictionaries to a settings reader, with nothing to change them', async () => {
  renderDictionaries({admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]});

  expect((await screen.findAllByText('Project')).length).toBeGreaterThan(0);
  expect(screen.getByDisplayValue('alpha').disabled).toBe(true);
  expect(screen.queryByText('Add dictionary')).toBeNull();
  expect(screen.queryByText('Add value')).toBeNull();
  expect(screen.queryByText('Add linked dictionary item')).toBeNull();
  expect(screen.queryByText('Save')).toBeNull();
  expect(screen.queryByText('Delete')).toBeNull();
});

test('lets an admin change the dictionaries', async () => {
  renderDictionaries({admin: true, roles: [{name: 'ROLE_ADMIN'}]});

  expect((await screen.findAllByText('Project')).length).toBeGreaterThan(0);
  expect(screen.getByDisplayValue('alpha').disabled).toBe(false);
  expect(screen.getByText('Add dictionary')).toBeTruthy();
  expect(screen.getByText('Save')).toBeTruthy();
});

test('denies the dictionaries to a plain user', () => {
  renderDictionaries({admin: false, roles: [{name: 'ROLE_USER'}]});

  expect(screen.getByText('Access is denied')).toBeTruthy();
});
