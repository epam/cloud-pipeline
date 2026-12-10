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
import {renderWithRouter, screen, click, waitFor, stubApi} from '@test';
import SearchIndexing, {coverageWarnings} from './index';

const SUMMARY = {
  now: '2026-12-10T12:00:00Z',
  staleThresholdHours: 72,
  heartbeatTimeoutSec: 300,
  services: [
    {
      serviceName: 'cp-search-srv',
      podName: 'cp-search-srv-1',
      alive: true,
      synchronizers: ['S3_FILE', 'PIPELINE_RUN'],
      schedulerDelay: 30000,
      activity: 'S3_FILE: storage 12 of 3400, project-a',
      heartbeat: '2026-12-10T11:59:50Z'
    },
    {
      serviceName: 'cp-search-srv-nfs-only',
      podName: 'cp-search-srv-nfs-only-1',
      alive: false,
      synchronizers: ['NFS_FILE'],
      heartbeat: '2026-12-09T11:59:50Z'
    }
  ],
  coverage: [
    {
      syncType: 'S3_FILE',
      services: ['cp-search-srv'],
      incrementalServices: [],
      downServices: [],
      duplicated: false
    },
    {
      syncType: 'NFS_FILE',
      services: [],
      incrementalServices: [],
      downServices: ['cp-search-srv-nfs-only']
    },
    {syncType: 'GS_FILE', services: [], incrementalServices: [], downServices: []}
  ],
  types: [
    {
      syncType: 'PIPELINE_RUN',
      status: 'FAILED',
      lastError: '1 of 2 documents are not indexed',
      eventsLoaded: 1000
    }
  ],
  storageCounts: {UP_TO_DATE: 3, FAILED: 1},
  failedEntities: [
    {objectType: 'PIPELINE_RUN', objectId: 42, attempts: 3, dropped: true, lastError: 'Broken pipe'}
  ],
  failedEntitiesCount: 1
};

const STORAGES = {
  elements: [
    {
      storageId: 7,
      storageName: 'project-a',
      storageType: 'S3',
      displayStatus: 'FAILED',
      lastError: 'Access Denied',
      serviceName: 'cp-search-srv'
    },
    {
      storageId: 8,
      storageName: 'project-b',
      storageType: 'S3',
      displayStatus: 'UP_TO_DATE',
      reindexRequested: true
    },
    {
      storageId: 9,
      storageName: 'project-excluded',
      storageType: 'S3',
      displayStatus: 'EXCLUDED'
    }
  ],
  totalCount: 3
};

function userInfo (admin) {
  return observable({loaded: true, pending: false, value: {admin}});
}

function renderSection (admin = true) {
  return renderWithRouter(<SearchIndexing />, {stores: {authenticatedUserInfo: userInfo(admin)}});
}

test('denies the section to a user who is not an admin', async () => {
  const api = stubApi({});

  renderSection(false);

  expect(screen.getByText('Access is denied')).toBeTruthy();
  expect(api.calls).toHaveLength(0);
});

test('shows the services, the coverage warnings, the passes and the failed entities', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });

  renderSection();

  expect(await screen.findByText('cp-search-srv-1')).toBeTruthy();
  expect(screen.getByText('Running')).toBeTruthy();
  expect(screen.getByText('Down')).toBeTruthy();
  expect(screen.getByText('S3_FILE: storage 12 of 3400, project-a')).toBeTruthy();
  expect(screen.getByText('NFS files: the search service cp-search-srv-nfs-only is down.'))
    .toBeTruthy();
  expect(screen.getByText('Not indexed by any running search service: GCS files.')).toBeTruthy();
  expect(screen.getByText('1 of 2 documents are not indexed')).toBeTruthy();
  expect(screen.getByText('Broken pipe')).toBeTruthy();
  expect(screen.getByText('Dropped')).toBeTruthy();
  expect(await screen.findByText('project-a')).toBeTruthy();
});

test('filters the storages by the status a count is clicked for', async () => {
  const api = stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await screen.findByText('project-a');

  await click(screen.getByText('Indexing failed: 1'));

  await waitFor(() => {
    const posts = api.calls.filter(call => call.path === '/search/index/status/storages');
    expect(JSON.parse(posts[posts.length - 1].body)).toEqual(expect.objectContaining({
      statuses: ['FAILED'],
      page: 1
    }));
  });
});

test('requests a storage to be indexed first', async () => {
  const api = stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES,
    '/datastorage/7/index/reindex': {storageId: 7, reindexRequested: true}
  });
  renderSection();
  await screen.findByText('project-a');

  expect(screen.getByText('Requested')).toBeTruthy();
  // one button only: project-b is requested already, and nothing indexes the excluded storage
  expect(screen.getAllByText('Index first')).toHaveLength(1);
  await click(screen.getByText('Index first'));

  await waitFor(() => {
    expect(api.calls.some(call => call.method === 'POST' &&
      call.path === '/datastorage/7/index/reindex')).toBe(true);
  });
  await waitFor(() => {
    expect(api.calls.filter(call => call.path === '/search/index/status')).toHaveLength(2);
  });
});

test('coverageWarnings reports a type indexed by more than one pod, and no services at all', () => {
  expect(coverageWarnings({services: [], coverage: []})).toEqual([
    {type: 'warning', message: 'No search service has reported its status yet.'}
  ]);
  expect(coverageWarnings({
    services: [{serviceName: 'a'}],
    coverage: [{syncType: 'S3_FILE', services: ['a'], duplicated: true}]
  })).toEqual([{
    type: 'warning',
    message: 'S3 files are indexed by more than one running pod (a): the work is done twice.'
  }]);
});
