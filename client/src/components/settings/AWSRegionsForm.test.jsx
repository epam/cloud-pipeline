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
import {renderWithStores, screen, stubApi, fn, click, waitFor, flushPromises} from '@test';
import AWSRegionsForm from './AWSRegionsForm';

const REGION = {
  id: 1,
  regionId: 'eu-central-1',
  name: 'Frankfurt',
  provider: 'AWS',
  default: false,
  kmsKeyId: 'kms-key',
  versioningEnabled: true,
  backupDuration: 7,
  fileShareMounts: [{id: 5, regionId: 1, mountRoot: 'nfs.host:2049', mountType: 'NFS'}]
};

const READER = {admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]};
const ADMIN = {admin: true, roles: [{name: 'ROLE_ADMIN'}]};
const USER = {admin: false, roles: [{name: 'ROLE_USER'}]};

// jsdom lays nothing out: the split panel renders its panes only once its container has a
// width, and the JSON editors (CodeMirror) measure their text through a Range
const offsetWidth = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetWidth');
const createRange = document.createRange;

beforeAll(() => {
  Object.defineProperty(HTMLElement.prototype, 'offsetWidth', {
    configurable: true,
    get: () => 1000
  });
  document.createRange = function () {
    const range = createRange.call(document);
    range.getBoundingClientRect = () => ({
      top: 0, left: 0, right: 0, bottom: 0, width: 0, height: 0
    });
    range.getClientRects = () => ({length: 0, item: () => null});
    return range;
  };
});

afterAll(() => {
  Object.defineProperty(HTMLElement.prototype, 'offsetWidth', offsetWidth);
  document.createRange = createRange;
});

function loaded (value) {
  return observable({loaded: true, pending: false, error: undefined, value, fetch: fn()});
}

function renderRegions (user, cloudCredentialProfiles = loaded([])) {
  const api = stubApi({})
    .reply(/^\/grant\?id=1&aclClass=CLOUD_REGION/, {
      permissions: [{mask: 1, sid: {name: 'ROLE_BILLING', principal: false}}]
    })
    .reply(/.*/, []);
  // The regions arrive after the first render, the way a real load does:
  // that update is what selects the default region
  const awsRegions = observable({
    loaded: false,
    pending: true,
    error: undefined,
    value: [],
    fetch: fn(),
    getRegion: (id) => awsRegions.value.find(r => r.id === id),
    getRegionByUID: (uid) => awsRegions.value.find(r => r.regionId === uid)
  });
  const stores = {
    awsRegions,
    availableCloudRegions: {
      load: fn(() => observable({
        loaded: true,
        pending: false,
        value: [REGION.regionId],
        fetchIfNeededOrWait: fn()
      })),
      invalidateCache: fn()
    },
    cloudProviders: loaded(['AWS']),
    cloudCredentialProfiles,
    usersInfo: loaded([]),
    router: {push: fn(), setRouteLeaveHook: fn()},
    authenticatedUserInfo: observable({loaded: true, pending: false, value: user})
  };
  renderWithStores(<AWSRegionsForm />, stores);
  awsRegions.value = [REGION];
  awsRegions.loaded = true;
  awsRegions.pending = false;
  return api;
}

// The region form is shown once its permissions and its contextual settings have been read
async function regionShown (api) {
  const name = await screen.findByDisplayValue('Frankfurt');
  await screen.findByText('ROLE_BILLING');
  await waitFor(() => {
    expect(api.calls.some(call => /^\/contextual\/preference\/load/.test(call.path))).toBe(true);
  });
  await flushPromises();
  return name;
}

test('shows a settings reader the cloud regions, with nothing to change them', async () => {
  const name = await regionShown(renderRegions(READER));

  expect(screen.queryByText('Access is denied')).toBeNull();
  expect(name.disabled).toBe(true);
  expect(screen.getByDisplayValue('kms-key').disabled).toBe(true);
  expect(screen.getByDisplayValue('nfs.host:2049').disabled).toBe(true);
  screen.getAllByRole('checkbox').forEach(checkbox => {
    expect(checkbox.disabled).toBe(true);
  });
  expect(screen.getByText('ROLE_BILLING')).toBeTruthy();
  expect(screen.queryByText('Add new region')).toBeNull();
  expect(screen.queryByText('Add file share mount')).toBeNull();
  expect(screen.queryByText('Save')).toBeNull();
  expect(screen.queryByText('Revert')).toBeNull();
  expect(screen.queryByText('Remove')).toBeNull();
});

test('lets an admin change the cloud regions', async () => {
  const name = await regionShown(renderRegions(ADMIN));

  expect(name.disabled).toBe(false);
  expect(screen.getByDisplayValue('kms-key').disabled).toBe(false);
  expect(screen.getByText('ROLE_BILLING')).toBeTruthy();
  expect(screen.getByText('Add new region')).toBeTruthy();
  expect(screen.getByText('Add file share mount')).toBeTruthy();
  expect(screen.getByText('Save')).toBeTruthy();
  expect(screen.getByText('Revert')).toBeTruthy();
  expect(screen.getByText('Remove')).toBeTruthy();
});

test('shows a settings reader the provider, its credentials profiles closed', async () => {
  const forbidden = observable({
    loaded: false,
    pending: false,
    error: 'Forbidden',
    value: undefined,
    fetch: fn()
  });
  await regionShown(renderRegions(READER, forbidden));
  await click(screen.getByText('AWS'));

  expect(await screen.findByText('Cloud credentials profiles are not available')).toBeTruthy();
  expect(screen.queryByText('Create profile')).toBeNull();
});

test('denies the cloud regions to a plain user', () => {
  renderRegions(USER);

  expect(screen.getByText('Access is denied')).toBeTruthy();
});
