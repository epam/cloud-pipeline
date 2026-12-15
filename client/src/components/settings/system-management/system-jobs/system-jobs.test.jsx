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
import {renderWithRouter, screen, stubApi, fn} from '@test';
import SystemJobs from './index';

function store (value = []) {
  return observable({loaded: true, pending: false, value, fetch: fn(), fetchIfNeededOrWait: fn()});
}

function renderJobs (readOnly) {
  stubApi({}).reply(/.*/, []);
  const stores = {
    systemJobs: observable({
      loaded: true,
      pending: false,
      jobs: [{identifier: 'cleanup.sh', name: 'cleanup.sh'}],
      update: fn(),
      fetchJobParameters: fn(() => Promise.resolve({}))
    }),
    authenticatedUserInfo: observable({loaded: true, pending: false, value: {admin: !readOnly}}),
    preferences: store(),
    awsRegions: store(),
    dataStorageAvailable: store(),
    dataStorages: store(),
    runDefaultParameters: store(),
    systemDictionaries: store(),
    cloudCredentialProfiles: store(),
    hiddenObjects: store(),
    pipelines: store(),
    dockerRegistries: store(),
    users: store(),
    localization: {localizedString: (text) => text},
    routing: {location: {pathname: '/settings/system/jobs', search: ''}}
  };
  return renderWithRouter(<SystemJobs readOnly={readOnly} />, {stores});
}

test('shows a system job to a settings reader, with no launch', async () => {
  renderJobs(true);

  expect((await screen.findAllByText('cleanup.sh')).length).toBeGreaterThan(0);
  expect(screen.getByText('REFRESH')).toBeTruthy();
  expect(screen.queryByText('LAUNCH')).toBeNull();
});

test('lets an admin launch a system job', async () => {
  renderJobs(false);

  expect((await screen.findAllByText('cleanup.sh')).length).toBeGreaterThan(0);
  expect(screen.getByText('LAUNCH')).toBeTruthy();
});
