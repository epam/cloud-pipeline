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
import {renderWithStores, screen, click, waitFor, stubApi} from '@test';
import StorageSize from './index';

const STORAGE = {id: 7, type: 'S3'};
const USAGE = {size: 2048, effective: 2048, previous: 0};
const INDEXED = {storageId: 7, displayStatus: 'UP_TO_DATE', lastSuccess: '2026-12-10T09:00:00Z'};

function preferences () {
  return {
    searchEnabled: true,
    storageSizeRequestDisclaimer: undefined,
    fetchIfNeededOrWait: () => Promise.resolve()
  };
}

function renderSize (props = {}) {
  return renderWithStores(
    <StorageSize storage={STORAGE} {...props} />,
    {preferences: preferences()}
  );
}

const INDEXED_LINE = /^Indexed .+ ago$/;

test('shows the search index status on top of the size and the Re-index link', async () => {
  stubApi({
    '/datastorage/path/usage?id=7': USAGE,
    '/datastorage/7/index/status': INDEXED
  });

  renderSize();

  const status = await screen.findByText(INDEXED_LINE);
  const size = screen.getByText(/Standard size:/);
  const reindex = screen.getByText('Re-index');
  // eslint-disable-next-line no-bitwise
  expect(status.compareDocumentPosition(size) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  // eslint-disable-next-line no-bitwise
  expect(size.compareDocumentPosition(reindex) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
});

test('shows the status on top of the size, and no controls, when storage operations are off',
  async () => {
    stubApi({
      '/datastorage/path/usage?id=7': USAGE,
      '/datastorage/7/index/status': INDEXED
    });

    renderSize({storageOperationsEnabled: false});

    const status = await screen.findByText(INDEXED_LINE);
    const size = screen.getByText(/Standard size:/);
    // eslint-disable-next-line no-bitwise
    expect(status.compareDocumentPosition(size) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.queryByText('Re-index')).toBeNull();
  });

test('shows the status on top of the size for an NFS storage, whose controls are inline',
  async () => {
    stubApi({
      '/datastorage/path/usage?id=7': USAGE,
      '/datastorage/7/index/status': INDEXED
    });

    renderSize({storage: {id: 7, type: 'NFS'}});

    const status = await screen.findByText(INDEXED_LINE);
    const size = screen.getByText(/Standard size:/);
    const reindex = screen.getByText('Re-index');
    // eslint-disable-next-line no-bitwise
    expect(status.compareDocumentPosition(size) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    // eslint-disable-next-line no-bitwise
    expect(size.compareDocumentPosition(reindex) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

test('Re-index requests the size refresh as before, then reloads the index status', async () => {
  const api = stubApi({
    '/datastorage/path/usage?id=7': USAGE,
    '/datastorage/7/index/status': INDEXED
  });
  renderSize();
  await screen.findByText(INDEXED_LINE);

  await click(screen.getByText('Re-index'));

  await waitFor(() => {
    expect(api.calls.some(call => call.method === 'PUT' &&
      call.path === '/datastorage/path/usage?id=7')).toBe(true);
  });
  await waitFor(() => {
    expect(api.calls.filter(call => call.path === '/datastorage/7/index/status')).toHaveLength(2);
  });
  expect(api.calls.some(call => call.path === '/datastorage/7/index/reindex')).toBe(false);
});

test('shows the status on top of "Request storage re-index" when the size is unknown', async () => {
  stubApi({
    '/datastorage/path/usage?id=7': {},
    '/datastorage/7/index/status': {storageId: 7, displayStatus: 'NEVER_INDEXED'}
  });

  renderSize();

  const status = await screen.findByText('Not indexed yet');
  const request = screen.getByText('Request storage re-index');
  // eslint-disable-next-line no-bitwise
  expect(status.compareDocumentPosition(request) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
});

test('shows the status, and no re-index link, when storage operations are off', async () => {
  stubApi({
    '/datastorage/path/usage?id=7': {},
    '/datastorage/7/index/status': {storageId: 7, displayStatus: 'NEVER_INDEXED'}
  });

  renderSize({storageOperationsEnabled: false});

  expect(await screen.findByText('Not indexed yet')).toBeTruthy();
  expect(screen.queryByText('Request storage re-index')).toBeNull();
});
