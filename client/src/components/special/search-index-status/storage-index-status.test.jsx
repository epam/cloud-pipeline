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
import {renderWithStores, screen, click, hover, waitFor, stubApi, flushPromises} from '@test';
import StorageIndexStatus from './index';

const OWNER_MASK = 9;
const READER_MASK = 1;

const INDEXED = {
  storageId: 7,
  displayStatus: 'UP_TO_DATE',
  lastSuccess: '2026-12-10T09:00:00Z',
  lastFinished: '2026-12-10T09:00:00Z',
  documents: 42
};

function preferences (searchEnabled = true) {
  return {searchEnabled, fetchIfNeededOrWait: () => Promise.resolve()};
}

function renderStatus (storage, searchEnabled = true) {
  return renderWithStores(
    <StorageIndexStatus storage={storage} />,
    {preferences: preferences(searchEnabled)}
  );
}

test('shows when the storage was indexed, and the details in a tooltip', async () => {
  stubApi({'/datastorage/7/index/status': INDEXED});

  renderStatus({id: 7, mask: READER_MASK});

  const tag = await screen.findByText('Indexed');
  expect(screen.getByText('Search index:')).toBeTruthy();
  await hover(tag);
  expect(await screen.findByText('Files: 42')).toBeTruthy();
});

test('lets an owner ask for the storage to be indexed first', async () => {
  const api = stubApi({
    '/datastorage/7/index/status': INDEXED,
    '/datastorage/7/index/reindex': {...INDEXED, reindexRequested: true}
  });
  renderStatus({id: 7, mask: OWNER_MASK});

  await click(await screen.findByText('Update search index'));

  await waitFor(() => {
    expect(api.calls.some(call => call.method === 'POST' &&
      call.path === '/datastorage/7/index/reindex')).toBe(true);
  });
  expect(await screen.findByText('Update requested')).toBeTruthy();
});

test('does not offer the update to a user who is not an owner', async () => {
  stubApi({'/datastorage/7/index/status': INDEXED});

  renderStatus({id: 7, mask: READER_MASK});

  await screen.findByText('Indexed');
  expect(screen.queryByText('Update search index')).toBeNull();
});

test('does not offer the update for a storage that no service indexes', async () => {
  stubApi({'/datastorage/7/index/status': {storageId: 7, displayStatus: 'NO_SERVICE'}});

  renderStatus({id: 7, mask: OWNER_MASK});

  await screen.findByText('Not indexed');
  expect(screen.queryByText('Update search index')).toBeNull();
});

test('does not offer the update while the search service is down', async () => {
  stubApi({'/datastorage/7/index/status': {storageId: 7, displayStatus: 'SERVICE_DOWN'}});

  renderStatus({id: 7, mask: OWNER_MASK});

  await screen.findByText('Search service down');
  expect(screen.queryByText('Update search index')).toBeNull();
});

test('shows nothing and requests nothing when the search is disabled', async () => {
  const api = stubApi({'/datastorage/7/index/status': INDEXED});

  const {container} = renderStatus({id: 7, mask: OWNER_MASK}, false);
  await flushPromises();

  expect(api.calls).toHaveLength(0);
  expect(container.textContent).toBe('');
});
