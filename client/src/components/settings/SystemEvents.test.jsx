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
import {renderWithStores, screen, stubApi} from '@test';
import SystemEvents from './SystemEvents';

const NOTIFICATIONS = [
  {notificationId: 1, title: 'Maintenance', body: 'Tonight', severity: 'INFO', state: 'ACTIVE'}
];

function renderEvents (user) {
  const api = stubApi({'/notification/list': NOTIFICATIONS});
  const authenticatedUserInfo = observable({loaded: true, pending: false, value: user});
  renderWithStores(<SystemEvents />, {authenticatedUserInfo});
  return api;
}

test('shows the system events to a settings reader, with nothing to change them', async () => {
  renderEvents({admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]});

  expect(await screen.findByText('Maintenance')).toBeTruthy();
  screen.getAllByRole('checkbox').forEach(checkbox => expect(checkbox.disabled).toBe(true));
  expect(screen.queryByText('ADD')).toBeNull();
  expect(document.querySelector('#edit-notification-button')).toBeNull();
  expect(document.querySelector('#delete-notification-button')).toBeNull();
});

test('lets an admin change the system events', async () => {
  renderEvents({admin: true, roles: [{name: 'ROLE_ADMIN'}]});

  expect(await screen.findByText('Maintenance')).toBeTruthy();
  screen.getAllByRole('checkbox').forEach(checkbox => expect(checkbox.disabled).toBe(false));
  expect(screen.getByText('ADD')).toBeTruthy();
});

test('denies the system events to a plain user, without loading them', () => {
  const api = renderEvents({admin: false, roles: [{name: 'ROLE_USER'}]});

  expect(screen.getByText('Access is denied')).toBeTruthy();
  expect(api.calls).toHaveLength(0);
});
