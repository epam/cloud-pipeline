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
import {renderWithStores, screen, stubApi, fn, jsonResponse, ok} from '@test';
import SystemLogs from './index';

function renderLogs (user) {
  const api = stubApi({})
    .handle('/log/filter', (call) => jsonResponse(ok(call.method === 'POST'
      ? {logEntries: [{message: 'User logged in', user: 'reader', type: 'security'}], totalHits: 1}
      : {hostnames: [], serviceNames: [], types: []})));
  const stores = {
    authenticatedUserInfo: observable({loaded: true, pending: false, value: user}),
    users: observable({loaded: true, pending: false, value: [], fetch: fn()})
  };
  renderWithStores(<SystemLogs />, stores);
  return api;
}

test('shows the system logs to a settings reader', async () => {
  renderLogs({admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]});

  expect(await screen.findByText('User logged in')).toBeTruthy();
  expect(screen.queryByText('Access is denied')).toBeNull();
});

test('denies the system logs to a plain user', () => {
  renderLogs({admin: false, roles: [{name: 'ROLE_USER'}]});

  expect(screen.getByText('Access is denied')).toBeTruthy();
});
