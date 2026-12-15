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
import {renderWithStores, screen, stubApi, fn} from '@test';
import NATGateway from './nat-gateway-configuration';

const ROUTES = [
  {
    externalName: 'example.com',
    externalIp: '10.0.0.1',
    externalPort: 443,
    internalName: 'example-com',
    internalIp: '172.0.0.1',
    internalPort: 443,
    protocol: 'TCP',
    status: 'ACTIVE',
    description: 'Example'
  }
];

function renderGateway (readOnly) {
  stubApi({'/rules': ROUTES});
  return renderWithStores(<NATGateway handleModified={fn()} readOnly={readOnly} />, {});
}

test('shows the routes to a settings reader, with nothing to change them', async () => {
  renderGateway(true);

  expect(await screen.findByText('Example')).toBeTruthy();
  expect(screen.queryByText('ADD ROUTE')).toBeNull();
  expect(screen.queryByText('SAVE')).toBeNull();
  // REFRESH only: no button to remove a route
  expect(screen.getAllByRole('button')).toHaveLength(1);
  expect(screen.getByRole('button').textContent).toBe('REFRESH');
});

test('lets an admin change the routes', async () => {
  renderGateway(false);

  expect(await screen.findByText('Example')).toBeTruthy();
  expect(screen.getByText('ADD ROUTE')).toBeTruthy();
  expect(screen.getByText('SAVE')).toBeTruthy();
  // REFRESH, ADD ROUTE, REVERT, SAVE and the button removing the route
  expect(screen.getAllByRole('button')).toHaveLength(5);
});
