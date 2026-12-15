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
import {renderWithRouter, screen, stubApi, click, fn, jsonResponse, ok} from '@test';
import SystemManagement from './system-management';

function renderManagement (user) {
  stubApi({'/rules': [{externalName: 'example.com', externalPort: 443, description: 'Example'}]})
    .handle('/log/filter', (call) => jsonResponse(ok(call.method === 'POST'
      ? {logEntries: [], totalHits: 0}
      : {hostnames: [], serviceNames: [], types: []})));
  const stores = {
    authenticatedUserInfo: observable({loaded: true, pending: false, value: user}),
    users: observable({loaded: true, pending: false, value: [], fetch: fn()})
  };
  return renderWithRouter(<SystemManagement />, {stores});
}

test('opens the NAT gateway read-only for a settings reader', async () => {
  renderManagement({admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]});

  await click((await screen.findAllByText('NAT GATEWAY'))[0]);

  expect(await screen.findByText('Example')).toBeTruthy();
  expect(screen.queryByText('ADD ROUTE')).toBeNull();
});

test('opens the NAT gateway editable for an admin', async () => {
  renderManagement({admin: true, roles: [{name: 'ROLE_ADMIN'}]});

  await click((await screen.findAllByText('NAT GATEWAY'))[0]);

  expect(await screen.findByText('Example')).toBeTruthy();
  expect(screen.getByText('ADD ROUTE')).toBeTruthy();
});
