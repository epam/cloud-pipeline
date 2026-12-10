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
import {renderWithStores, screen, hover, waitFor, stubApi, flushPromises} from '@test';
import StorageIndexStatus from './index';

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

function renderStatus (props, searchEnabled = true) {
  return renderWithStores(
    <StorageIndexStatus {...props} />,
    {preferences: preferences(searchEnabled)}
  );
}

const INDEXED_LINE = /^Indexed .+ ago$/;

test('shows the status in one line, with the details in a tooltip', async () => {
  stubApi({'/datastorage/7/index/status': INDEXED});

  renderStatus({storage: {id: 7}});

  const line = await screen.findByText(INDEXED_LINE);
  expect(line.className).toBe('cp-text-not-important');
  expect(document.querySelector('.cp-tag')).toBeNull();
  expect(screen.queryByText('Update search index')).toBeNull();
  await hover(line);
  expect(await screen.findByText('Files: 42')).toBeTruthy();
});

test('colors a failed indexing, and shows its error in the tooltip', async () => {
  stubApi({'/datastorage/7/index/status': {
    ...INDEXED,
    displayStatus: 'FAILED',
    lastFinished: '2026-12-10T10:00:00Z',
    lastError: 'Access denied'
  }});

  renderStatus({storage: {id: 7}});

  const line = await screen.findByText(/^Indexing failed .+ ago$/);
  expect(line.className).toBe('cp-error');
  await hover(line);
  expect(await screen.findByText('Error: Access denied')).toBeTruthy();
});

test('tells in the tooltip when no successful indexing is recorded', async () => {
  stubApi({'/datastorage/7/index/status': {
    storageId: 7,
    displayStatus: 'FAILED',
    lastFinished: '2026-12-10T10:00:00Z',
    lastError: 'Access denied'
  }});

  renderStatus({storage: {id: 7}});

  await hover(await screen.findByText(/^Indexing failed .+ ago$/));
  expect(await screen.findByText(
    'The indexing of the storage failed, and no successful indexing is recorded for it yet.'
  )).toBeTruthy();
  expect(screen.queryByText(/last successful indexing/)).toBeNull();
  // the class that wraps a long error inside the tooltip
  expect(screen.getByText('Error: Access denied').parentElement.className).toBe('details');
});

test('shows nothing for a storage that no search service indexes', async () => {
  stubApi({
    '/datastorage/7/index/status': {storageId: 7, displayStatus: 'NO_SERVICE'},
    '/datastorage/8/index/status': {...INDEXED, storageId: 8}
  });

  const {container} = renderStatus({storage: {id: 7}});
  // both load alike: once the indexed storage shows, the one without a service has loaded too
  renderStatus({storage: {id: 8}});
  await screen.findByText(INDEXED_LINE);

  expect(container.textContent).toBe('');
});

test('tells in the tooltip that an update is requested', async () => {
  stubApi({'/datastorage/7/index/status': {...INDEXED, reindexRequested: true}});

  renderStatus({storage: {id: 7}});

  await hover(await screen.findByText(INDEXED_LINE));
  expect(await screen.findByText('An update of the search index is requested')).toBeTruthy();
});

test('reloads the status when its version changes', async () => {
  const api = stubApi({'/datastorage/7/index/status': INDEXED});
  const {rerender} = renderStatus({storage: {id: 7}, version: 0});
  await screen.findByText(INDEXED_LINE);

  rerender(<StorageIndexStatus storage={{id: 7}} version={1} />);

  await waitFor(() => {
    expect(api.calls.filter(call => call.path === '/datastorage/7/index/status')).toHaveLength(2);
  });
});

test('shows nothing and requests nothing when the search is disabled', async () => {
  const api = stubApi({'/datastorage/7/index/status': INDEXED});

  const {container} = renderStatus({storage: {id: 7}}, false);
  await flushPromises();

  expect(api.calls).toHaveLength(0);
  expect(container.textContent).toBe('');
});
