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
import {renderWithStores, screen, flushPromises, fn, stubApi} from '@test';
import AppLocalization from '../../utils/localization';
import Tools from './Tools';

// jsdom lays nothing out, and the split panel around the content renders
// nothing in a container 0 px wide
const offsetWidth = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetWidth');

beforeAll(() => {
  Object.defineProperty(HTMLElement.prototype, 'offsetWidth', {
    configurable: true,
    get: () => 1000
  });
});

afterAll(() => {
  Object.defineProperty(HTMLElement.prototype, 'offsetWidth', offsetWidth);
});

const library = {
  id: 1,
  name: 'library',
  tools: [{id: 11, image: 'library/ubuntu'}]
};

const personal = {
  id: 2,
  name: 'user',
  owner: 'USER',
  privateGroup: true,
  tools: [{id: 21, image: 'user/my-tool'}]
};

function stores ({groups, privateGroupAllowed = true, entry}) {
  const registries = [{id: 1, path: 'registry', privateGroupAllowed, groups}];
  return {
    dockerRegistries: ({
      loaded: true,
      pending: false,
      error: null,
      value: {registries},
      fetch: fn(() => Promise.resolve()),
      invalidateCache: fn()
    }),
    preferences: ({
      loaded: true,
      uiToolsFilters: {groups: [entry]},
      fetchIfNeededOrWait: fn(() => Promise.resolve())
    }),
    authenticatedUserInfo: ({
      loaded: true,
      value: {userName: 'USER', groups: [], roles: []},
      fetch: fn(() => Promise.resolve())
    }),
    hiddenObjects: {isHidden: () => false, preferences: {}},
    localization: new AppLocalization.Localization()
  };
}

async function renderTools (options, routes = {}) {
  const api = stubApi({'/user/controls': [], ...routes});
  renderWithStores(
    <Tools params={{registryId: '1', groupId: 'personal'}} router={{push: fn()}} />,
    stores(options)
  );
  await flushPromises();
  return api;
}

const myTools = {id: 'personal', title: 'My tools', personalGroup: true};

test('offers to create the personal group when the user has none', async () => {
  await renderTools({groups: [library], entry: myTools});
  expect(screen.getByText('Personal tool group was not found in registry.'))
    .toBeInTheDocument();
  expect(screen.getByText('CREATE PERSONAL TOOL GROUP')).toBeInTheDocument();
});

test('shows the tools of the personal group when the user has one', async () => {
  await renderTools({groups: [library, personal], entry: myTools});
  expect(screen.getByText('user/my-tool')).toBeInTheDocument();
  expect(screen.queryByText('library/ubuntu')).toBeNull();
  expect(screen.getByText('Show attributes')).toBeInTheDocument();
});

test('shows the issue counts of the tools of the personal group', async () => {
  const api = await renderTools(
    {groups: [library, personal], entry: myTools},
    {'/toolGroup/2/issuesCount': {toolsWithIssues: [{id: 21, issuesCount: 3}]}}
  );
  expect(api.calls.some((call) => /\/toolGroup\/2\/issuesCount/.test(call.url))).toBe(true);
  expect(screen.getByText('3')).toBeInTheDocument();
});

test('keeps an entry without "personalGroup" a filter over the tools', async () => {
  await renderTools({
    groups: [library],
    entry: {id: 'personal', title: 'My tools', filters: {my: true}}
  });
  expect(screen.getByText('No tools found')).toBeInTheDocument();
  expect(screen.queryByText('CREATE PERSONAL TOOL GROUP')).toBeNull();
});

test('drops the entry when the registry allows no personal groups', async () => {
  await renderTools({groups: [library], privateGroupAllowed: false, entry: myTools});
  expect(screen.queryByText('CREATE PERSONAL TOOL GROUP')).toBeNull();
  expect(screen.getByText('No tools found')).toBeInTheDocument();
});
