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
import {
  renderWithRouter,
  screen,
  click,
  change,
  keyDown,
  hover,
  waitFor,
  stubApi
} from '@test';
import SearchIndexing, {Indexes, coverageWarnings, displayStorageFilter} from './index';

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

// the left panel lists a section first, before its own header repeats the title
async function openSection (title) {
  await click((await screen.findAllByText(title))[0]);
}

test('denies the section to a user who is not an admin', async () => {
  const api = stubApi({});

  renderSection(false);

  expect(screen.getByText('Access is denied')).toBeTruthy();
  expect(api.calls).toHaveLength(0);
});

test('lists the sections on the left and shows the search services first, alone', async () => {
  const api = stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });

  renderSection();

  expect(await screen.findByText('cp-search-srv-1')).toBeTruthy();
  expect(screen.getByLabelText('Running')).toBeTruthy();
  expect(screen.getByLabelText('Down')).toBeTruthy();
  expect(screen.getByText('S3_FILE: storage 12 of 3400, project-a')).toBeTruthy();
  expect(screen.getByText('NFS files: the search service cp-search-srv-nfs-only is down.'))
    .toBeTruthy();
  expect(screen.getByText('Not indexed by any running search service: GCS files.')).toBeTruthy();
  ['Storages', 'Last pass per type', 'Failed entities (1)'].forEach(title => {
    expect(screen.getByText(title)).toBeTruthy();
  });
  expect(screen.queryByText(/outdated after/)).toBeNull();
  expect(screen.queryByText('1 of 2 documents are not indexed')).toBeNull();
  expect(screen.queryByText('Broken pipe')).toBeNull();
  // the storages are loaded once their section is shown
  expect(api.calls.some(call => call.path === '/search/index/status/storages')).toBe(false);
});

test('shows the passes and the failed entities each in a section of its own', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await screen.findByText('cp-search-srv-1');

  await openSection('Last pass per type');

  expect(await screen.findByText('1 of 2 documents are not indexed')).toBeTruthy();
  expect(screen.queryByText('cp-search-srv-1')).toBeNull();
  expect(screen.queryByText('Broken pipe')).toBeNull();

  await openSection('Failed entities (1)');

  expect(await screen.findByText('Broken pipe')).toBeTruthy();
  expect(screen.getByText('Dropped')).toBeTruthy();
  expect(screen.queryByText('1 of 2 documents are not indexed')).toBeNull();
});

test('shows an empty failed entities section when nothing failed', async () => {
  stubApi({
    '/search/index/status': {...SUMMARY, failedEntities: [], failedEntitiesCount: 0},
    '/search/index/status/storages': STORAGES
  });
  renderSection();

  await openSection('Failed entities (0)');

  expect(await screen.findByText('No entities failed to be indexed')).toBeTruthy();
});

test('shows how many of the failed entities it lists', async () => {
  stubApi({
    '/search/index/status': {...SUMMARY, failedEntitiesCount: 5},
    '/search/index/status/storages': STORAGES
  });
  renderSection();

  await openSection('Failed entities (5)');

  expect(await screen.findByText('The latest 1 of 5')).toBeTruthy();
});

test('Refresh reloads the summary from any section, and the storages where they are shown',
  async () => {
    const api = stubApi({
      '/search/index/status': SUMMARY,
      '/search/index/status/storages': STORAGES
    });
    const count = (path) => api.calls.filter(call => call.path === path).length;
    renderSection();
    await screen.findByText('cp-search-srv-1');

    await click(screen.getByText('Refresh'));
    await waitFor(() => expect(count('/search/index/status')).toBe(2));
    expect(count('/search/index/status/storages')).toBe(0);

    await openSection('Storages');
    await screen.findByText('project-a');
    await click(screen.getByText('Refresh'));

    await waitFor(() => expect(count('/search/index/status')).toBe(3));
    await waitFor(() => expect(count('/search/index/status/storages')).toBe(2));
  });

test('keeps the filters and the page of the storages when another section is shown', async () => {
  const api = stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': {...STORAGES, totalCount: 45}
  });
  const storagePosts = () => api.calls.filter(call => call.path === '/search/index/status/storages');
  const lastQuery = () => JSON.parse(storagePosts()[storagePosts().length - 1].body);
  renderSection();
  await openSection('Storages');
  await screen.findByText('project-a');
  await click(screen.getByText('Indexing failed: 1'));
  await waitFor(() => expect(lastQuery().statuses).toEqual(['FAILED']));
  const name = screen.getByPlaceholderText('Storage name');
  await change(name, 'project');
  await keyDown(name, {key: 'Enter', keyCode: 13, which: 13});
  await waitFor(() => expect(lastQuery().name).toBe('project'));
  await click(screen.getByTitle('2'));
  await waitFor(() => expect(lastQuery().page).toBe(2));

  await openSection('Last pass per type');
  await screen.findByText('1 of 2 documents are not indexed');
  const posts = storagePosts().length;
  await openSection('Storages');

  await waitFor(() => expect(storagePosts()).toHaveLength(posts + 1));
  expect(lastQuery()).toEqual(expect.objectContaining({
    statuses: ['FAILED'],
    name: 'project',
    page: 2
  }));
  expect(screen.getByPlaceholderText('Storage name').value).toBe('project');
});

test('shows the storages filters in one row with labels, and the statuses as run labels',
  async () => {
    stubApi({
      '/search/index/status': SUMMARY,
      '/search/index/status/storages': STORAGES
    });
    renderSection();
    await openSection('Storages');
    await screen.findByText('project-a');

    const labels = ['Index status:', 'Storage type:', 'Storage name:']
      .map(text => screen.getByText(text));
    // a divider between the filters, none after the last one
    expect(labels.map(label => label.parentElement.classList.contains('cp-divider')))
      .toEqual([true, true, false]);
    expect(screen.getByText('Indexing failed: 1').classList.contains('tag')).toBe(true);
    const statusTags = document.querySelectorAll('.ant-table-tbody .cp-tag');
    expect(statusTags.length).toBeGreaterThan(0);
    statusTags.forEach(tag => expect(tag.classList.contains('tag')).toBe(true));
  });

test('shows Refresh beside the error when the status fails to load at first', async () => {
  const api = stubApi({}).fail('/search/index/status', 'Search is not available');
  renderSection();

  expect(await screen.findByText('Search is not available')).toBeTruthy();
  await click(screen.getByText('Refresh'));

  await waitFor(() => {
    expect(api.calls.filter(call => call.path === '/search/index/status')).toHaveLength(2);
  });
});

test('filters the storages by the status a count is clicked for', async () => {
  const api = stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await openSection('Storages');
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
  await openSection('Storages');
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

function renderForSettingsReader () {
  const authenticatedUserInfo = observable({
    loaded: true,
    pending: false,
    value: {admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]}
  });
  return renderWithRouter(<SearchIndexing />, {stores: {authenticatedUserInfo}});
}

test('shows the storages to a settings reader, with no index to request', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });
  renderForSettingsReader();
  await openSection('Storages');
  await screen.findByText('project-a');

  expect(screen.getByText('Requested')).toBeTruthy();
  expect(screen.queryByText('Index first')).toBeNull();
});

// antd's Modal stays in document.body after its test (see download-archive-modal.test.jsx):
// the popups render their content only while open, so a test closes its popup to leave none
async function closePopup () {
  const buttons = document.querySelectorAll('.ant-modal-close');
  await click(buttons[buttons.length - 1]);
}

const LONG_ERROR = 'AmazonS3Exception: not authorized to perform s3:ListBucket '.repeat(20).trim();

test('opens the failed storages of a file type pass, with their full errors', async () => {
  const api = stubApi({
    '/search/index/status': {
      ...SUMMARY,
      types: [{syncType: 'S3_FILE', status: 'FAILED', lastError: '1 of 2 storages failed', failed: 1}]
    },
    '/search/index/status/storages': {
      elements: [{...STORAGES.elements[0], lastError: LONG_ERROR}],
      totalCount: 21
    }
  });
  renderSection();
  await openSection('Last pass per type');

  await click(await screen.findByText('1 of 2 storages failed'));

  expect(await screen.findByText('Failed storages: S3 files')).toBeTruthy();
  expect(await screen.findByText(LONG_ERROR)).toBeTruthy();
  expect(screen.getByText('project-a').getAttribute('href')).toContain('/storage/7');
  const posts = api.calls.filter(call => call.path === '/search/index/status/storages');
  expect(JSON.parse(posts[0].body)).toEqual({
    statuses: ['FAILED'],
    storageTypes: ['S3'],
    page: 1,
    pageSize: 20
  });
  await click(document.querySelector('.ant-modal [title="2"]'));
  await waitFor(() => {
    const pages = api.calls.filter(call => call.path === '/search/index/status/storages');
    expect(JSON.parse(pages[pages.length - 1].body).page).toBe(2);
  });
  await closePopup();
});

test('opens the failed entities of an object type pass, and of that type only', async () => {
  stubApi({
    '/search/index/status': {
      ...SUMMARY,
      failedEntities: [
        {objectType: 'PIPELINE_RUN', objectId: 42, attempts: 3, dropped: true, lastError: LONG_ERROR},
        {objectType: 'TOOL,PIPELINE_RUN', objectId: 43, attempts: 1, lastError: 'Timeout'},
        {objectType: 'TOOL', objectId: 44, attempts: 1, lastError: 'Tool error'}
      ]
    },
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await openSection('Last pass per type');

  await click(await screen.findByText('1 of 2 documents are not indexed'));

  expect(await screen.findByText('Failed entities: Runs')).toBeTruthy();
  expect(screen.getByText(LONG_ERROR)).toBeTruthy();
  expect(screen.getByText('Timeout')).toBeTruthy();
  expect(screen.queryByText('Tool error')).toBeNull();
  expect(screen.getByText('Dropped')).toBeTruthy();
  expect(screen.getByText('Retrying')).toBeTruthy();
  await closePopup();
});

test('links the failures of a pass that failed some documents without an error', async () => {
  stubApi({
    '/search/index/status': {
      ...SUMMARY,
      types: [{syncType: 'TOOL', status: 'SUCCESS', failed: 2}, {syncType: 'PIPELINE', status: 'SUCCESS'}]
    },
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await openSection('Last pass per type');

  await click(await screen.findByText('2 failed'));

  expect(await screen.findByText('Failed entities: Tools')).toBeTruthy();
  expect(screen.getByText('No failed entities of this type are listed')).toBeTruthy();
  // a pass with nothing failed has no link
  expect(document.querySelectorAll('.ant-table-tbody a')).toHaveLength(1);
  await closePopup();
});

test('lists the pipeline code failures in the pipelines popup', async () => {
  stubApi({
    '/search/index/status': {
      ...SUMMARY,
      types: [{syncType: 'PIPELINE', status: 'FAILED', lastError: '1 documents are not indexed'}],
      failedEntities: [{objectType: 'PIPELINE_CODE', objectId: 5, attempts: 1, lastError: 'Git timeout'}]
    },
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await openSection('Last pass per type');

  await click(await screen.findByText('1 documents are not indexed'));

  expect(await screen.findByText('Failed entities: Pipelines')).toBeTruthy();
  expect(screen.getByText('Git timeout')).toBeTruthy();
  await closePopup();
});

test('shows the error of the NFS file events pass as text: it records no failed entities',
  async () => {
    stubApi({
      '/search/index/status': {
        ...SUMMARY,
        types: [{
          syncType: 'NFS_FILE_OBSERVER',
          status: 'FAILED',
          lastError: '2 of 5 event files failed',
          failed: 2
        }]
      },
      '/search/index/status/storages': STORAGES
    });
    renderSection();
    await openSection('Last pass per type');

    expect((await screen.findByText('2 of 5 event files failed')).tagName).toBe('SPAN');
  });

test('shows the error of the failed storages request in the popup', async () => {
  stubApi({
    '/search/index/status': {
      ...SUMMARY,
      types: [{syncType: 'S3_FILE', status: 'FAILED', lastError: '1 of 2 storages failed', failed: 1}]
    }
  }).fail('/search/index/status/storages', 'Database is not available');
  renderSection();
  await openSection('Last pass per type');

  await click(await screen.findByText('1 of 2 storages failed'));

  expect(await screen.findByText('Database is not available')).toBeTruthy();
  await closePopup();
});

test('links the status of a failed storage only, not the old error of another status',
  async () => {
    stubApi({
      '/search/index/status': SUMMARY,
      '/search/index/status/storages': {
        elements: [{...STORAGES.elements[0], displayStatus: 'INDEXING', lastError: 'Old error'}],
        totalCount: 1
      }
    });
    renderSection();
    await openSection('Storages');
    await screen.findByText('project-a');

    expect(screen.getByText('Indexing').tagName).toBe('SPAN');
  });

test('shows how long a storage being indexed has been running, not its previous duration',
  async () => {
    const twoHoursAgo = new Date(Date.now() - 2 * 60 * 60 * 1000).toISOString();
    stubApi({
      '/search/index/status': SUMMARY,
      '/search/index/status/storages': {
        elements: [{
          ...STORAGES.elements[1],
          displayStatus: 'INDEXING',
          lastStarted: twoHoursAgo,
          durationMs: 248368,
          consecutiveFailures: 8
        }],
        totalCount: 1
      }
    });
    renderSection();
    await openSection('Storages');

    const duration = await screen.findByText('running for 2 hours');
    expect(screen.queryByText('4 minutes')).toBeNull();
    await hover(duration);
    expect(await screen.findByText(/The previous indexing took 4 minutes\./)).toBeTruthy();
  });

test('shows the duration of the last indexing of a storage that is not being indexed', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': {
      elements: [{...STORAGES.elements[1], durationMs: 248368}],
      totalCount: 1
    }
  });
  renderSection();
  await openSection('Storages');

  expect(await screen.findByText('4 minutes')).toBeTruthy();
});

test('opens the full error of a failed entity from its error, and closes it', async () => {
  stubApi({
    '/search/index/status': {
      ...SUMMARY,
      failedEntities: [{
        objectType: 'FOLDER',
        objectId: 3,
        attempts: 2,
        lastFailed: '2026-12-10 11:59:00.000',
        lastError: LONG_ERROR
      }]
    },
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await openSection('Failed entities (1)');

  await click(await screen.findByText(LONG_ERROR));

  expect(await screen.findByText('Indexing error: Folders 3')).toBeTruthy();
  expect(screen.getByText('Last failed:')).toBeTruthy();
  // the cut text in the table and the full one in the popup
  expect(screen.getAllByText(LONG_ERROR)).toHaveLength(2);
  await closePopup();
  await waitFor(() => expect(screen.queryByText('Indexing error: Folders 3')).toBeNull());
});

test('opens the full error of a storage from its index status, and closes it', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': {
      ...STORAGES,
      elements: [{...STORAGES.elements[0], lastError: LONG_ERROR}, ...STORAGES.elements.slice(1)]
    }
  });
  renderSection();
  await openSection('Storages');
  await screen.findByText('project-a');
  // a status without an error is no link
  expect(screen.getByText('Indexed').tagName).toBe('SPAN');

  await click(screen.getByText('Indexing failed'));

  expect(await screen.findByText('Indexing error: project-a')).toBeTruthy();
  expect(screen.getByText(LONG_ERROR)).toBeTruthy();
  await closePopup();
  await waitFor(() => expect(screen.queryByText('Indexing error: project-a')).toBeNull());
  expect(screen.queryByText(LONG_ERROR)).toBeNull();
});

test('names the cycle column "Cycle", and has no State column beside the indicator', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await screen.findByText('cp-search-srv-1');

  expect(screen.getByText('Cycle')).toBeTruthy();
  expect(screen.queryByText('Pause between cycles')).toBeNull();
  expect(screen.queryByText('State')).toBeNull();
  expect(screen.queryByText('Running')).toBeNull();
});

test('shows the service and its pod in one column, after a heartbeat indicator', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await screen.findByText('cp-search-srv-1');

  const table = document.querySelector('.servicesTable');
  const headers = Array.from(table.querySelectorAll('.ant-table-thead th'))
    .map(th => th.textContent);
  expect(headers.slice(0, 2)).toEqual(['', 'Service']);
  expect(headers).not.toContain('Pod');
  expect(headers).not.toContain('Heartbeat');
  const rows = table.querySelectorAll('.ant-table-tbody tr');
  expect(rows[0].cells[1].textContent).toBe('cp-search-srvcp-search-srv-1');
  const [alive, down] = Array.from(rows).map(row => row.cells[0].querySelector('.indicator'));
  expect(alive.classList.contains('cp-success')).toBe(true);
  expect(down.classList.contains('cp-error')).toBe(true);

  await hover(alive);

  expect(await screen.findByText(/^Last heartbeat: .+ \(.+ ago\)$/)).toBeTruthy();
});

test('shows no section title above the views: the left panel names them', async () => {
  stubApi({
    '/search/index/status': SUMMARY,
    '/search/index/status/storages': STORAGES
  });
  renderSection();
  await screen.findByText('cp-search-srv-1');

  for (const title of ['Search services', 'Storages', 'Last pass per type', 'Failed entities (1)']) {
    await openSection(title);
    expect(screen.getAllByText(title)).toHaveLength(1);
  }
  expect(document.querySelector('h3')).toBeNull();
});

test('Indexes cuts a list longer than 100 characters after a whole type, with all in a tooltip',
  async () => {
    const many = ['S3_FILE', 'AZ_BLOB_FILE', 'GS_FILE', 'NFS_FILE', 'NFS_FILE_OBSERVER',
      'S3_STORAGE', 'AZ_BLOB_STORAGE', 'GS_STORAGE', 'NFS_STORAGE', 'PIPELINE_RUN', 'TOOL'];
    const full = 'S3 files, Azure blob files, GCS files, NFS files, NFS file events, S3 storages, ' +
      'Azure storages, GCS storages, NFS storages, Runs, Tools';
    const {container, unmount} = renderWithRouter(<Indexes synchronizers={many} />);

    expect(container.textContent).toBe('S3 files, Azure blob files, GCS files, NFS files, ' +
      'NFS file events, S3 storages, Azure storages, ...');
    await hover(container.querySelector('span'));
    expect(await screen.findByText(full)).toBeTruthy();
    unmount();
  });

test('Indexes shows a list of 100 characters in full, and cuts one of 101', () => {
  // unknown types are shown as they are: 'A'.repeat(n) is n characters
  const {container, unmount} = renderWithRouter(
    <Indexes synchronizers={['A'.repeat(50), 'B'.repeat(48)]} />
  );
  expect(container.textContent).toBe(`${'A'.repeat(50)}, ${'B'.repeat(48)}`);
  unmount();

  const {container: longer} = renderWithRouter(
    <Indexes synchronizers={['A'.repeat(50), 'B'.repeat(49)]} />
  );
  expect(longer.textContent).toBe(`${'A'.repeat(50)}, ...`);
});

test('Indexes keeps a whole type that ends at the 100th character', () => {
  const {container} = renderWithRouter(
    <Indexes synchronizers={['A'.repeat(50), 'B'.repeat(48), 'C']} />
  );
  expect(container.textContent).toBe(`${'A'.repeat(50)}, ${'B'.repeat(48)}, ...`);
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

test('coverageWarnings reports the overlaps and the gaps of the storage filters of a split type', () => {
  const services = [{serviceName: 'a'}, {serviceName: 'b'}];
  expect(coverageWarnings({
    services,
    coverage: [{syncType: 'S3_FILE', services: ['a', 'b'], split: true}]
  })).toEqual([]);
  expect(coverageWarnings({
    services,
    coverage: [{syncType: 'S3_FILE', services: ['a', 'b'], split: true, duplicated: true, uncovered: true}]
  })).toEqual([{
    type: 'warning',
    message: 'S3 files: some storages are taken by more than one running pod (a, b): they are indexed twice.'
  }, {
    type: 'warning',
    message: 'S3 files: the storage filters of the running pods (a, b) leave some storages to none of them: ' +
      'they are not indexed.'
  }]);
});

test('displayStorageFilter describes the storages a service takes', () => {
  expect(displayStorageFilter(null)).toBeNull();
  expect(displayStorageFilter({minDocuments: 0, maxDocuments: 20000000, unsized: true}))
    .toEqual('Storages: 0 to 19,999,999 documents, or not indexed yet');
  expect(displayStorageFilter({minDocuments: 20000000, unsized: false}))
    .toEqual('Storages: 20,000,000 documents or more, indexed before');
  expect(displayStorageFilter({minDocuments: 0, include: 'tier=large', unsized: true}))
    .toEqual('Storages: with tier=large');
  expect(displayStorageFilter({minDocuments: 0, exclude: 'tier=large', unsized: false}))
    .toEqual('Storages: indexed before, without tier=large');
});

test('shows the storage filter of a service under its indexes', async () => {
  const [main] = SUMMARY.services;
  stubApi({
    '/search/index/status': {
      ...SUMMARY,
      services: [main, {...main, podName: 'large-1', storageFilter: {minDocuments: 20000000, unsized: false}}]
    },
    '/search/index/status/storages': STORAGES
  });
  renderSection();

  expect(await screen.findByText('Storages: 20,000,000 documents or more, indexed before')).toBeTruthy();
  expect(screen.getAllByText(/^Storages: /)).toHaveLength(1);
});
