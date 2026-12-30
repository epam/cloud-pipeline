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
import {render, screen, click} from '@test';
import DockerRegistriesGroupsList from './DockerRegistriesGroupsList';

const groups = [
  {id: 1, name: 'library'},
  {id: 2, name: 'user', privateGroup: true}
];

const myTools = {id: 'personal', title: 'My tools', name: 'My tools'};

async function renderList (entry, groupSearch) {
  render(
    <DockerRegistriesGroupsList
      groups={groups}
      filters={{groups: [entry]}}
      groupSearch={groupSearch}
    />
  );
  if (!groupSearch) {
    await click(screen.getByText('All groups'));
  }
}

test('hides the "Personal" group when an entry is the personal group', async () => {
  await renderList({...myTools, personalGroup: true});
  expect(screen.getByText('My tools')).toBeInTheDocument();
  expect(screen.getByText('library')).toBeInTheDocument();
  expect(screen.queryByText('Personal')).toBeNull();
});

test('lists the "Personal" group when no entry is the personal group', async () => {
  await renderList({...myTools, filters: {my: true}});
  expect(screen.getByText('Personal')).toBeInTheDocument();
});

test('lists the "Personal" group while searching, as the entries are hidden then', async () => {
  await renderList({...myTools, personalGroup: true}, 'pers');
  expect(screen.queryByText('My tools')).toBeNull();
  expect(screen.getByText('Personal')).toBeInTheDocument();
});
