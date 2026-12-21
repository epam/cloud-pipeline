/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import React from 'react';
import {observable} from 'mobx';
import {renderWithStores, screen, flushPromises, stubApi} from '@test';
import PermissionsForm from './PermissionsForm';

const loaded = (value) => observable({loaded: true, pending: false, value});

const libraryAdmin = {admin: false, userName: 'USER3', roles: [{name: 'ROLE_LIBRARY_ADMIN'}]};

async function renderForm (objectType) {
  const api = stubApi();
  api.reply(/^\/grant\?/, {
    entity: {id: 42, owner: 'USER1'},
    permissions: [{sid: {name: 'USER2', principal: true}, mask: 1}]
  });
  renderWithStores(
    <PermissionsForm objectIdentifier={42} objectType={objectType} />,
    {
      authenticatedUserInfo: loaded(libraryAdmin),
      usersInfo: loaded([])
    }
  );
  await flushPromises();
}

test('lets a ROLE_LIBRARY_ADMIN change the owner of a Library object it does not own', async () => {
  await renderForm('FOLDER');
  expect(screen.getByDisplayValue('USER1')).toBeEnabled();
});

test('takes the objectType in lower case, as the configuration form passes it', async () => {
  await renderForm('configuration');
  expect(screen.getByDisplayValue('USER1')).toBeEnabled();
});

test('shows a ROLE_LIBRARY_ADMIN the owner of a non-Library object read-only', async () => {
  await renderForm('TOOL');
  expect(screen.queryByDisplayValue('USER1')).toBeNull();
  expect(screen.getByText('USER1')).toBeInTheDocument();
});
