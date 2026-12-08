/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

/* eslint-env jest */

import React from 'react';
import {renderWithStores, screen, click, stubApi} from '@test';
import AppLocalization from '../../../../../utils/localization';
import RequestDavAccess from './index';

const {Localization} = AppLocalization;

// 1 Jan 2100, 00:00 UTC, in seconds - the format the 'dav-mount' attribute holds
const EXPIRES_AT = '4102444800';
const EXPIRES_AT_DISPLAYED = '1 Jan 2100, 00:00';
const WRITABLE = {storageId: 1, storageMask: 0b1111};
const READ_ONLY = {storageId: 1, storageMask: 0};

const CUSTOM_WORDINGS = [
  {key: 'dav.access.request', value: 'Request access through Cloud Data'},
  {key: 'dav.access.disabled', value: 'Cloud Data access disabled'},
  {key: 'dav.access.enabled', value: 'Data accessible through Cloud Data'},
  {key: 'dav.access.enabled.till', value: 'Data accessible through Cloud Data till {date}'},
  {key: 'dav.access.enabling', value: 'Enabling Cloud Data access...'},
  {key: 'dav.access.disabling', value: 'Disabling Cloud Data access...'}
];

function preferencesStore (overrides = {}) {
  return {
    requestFileSystemAccessTooltip: {},
    webdavStorageAccessDurationSeconds: 3600,
    fetchIfNeededOrWait: () => Promise.resolve(),
    ...overrides
  };
}

// Renders before the wordings are loaded, as the GUI does, so the tests also
// check that the labels change once /user/controls responds
function renderDavAccess (props, {controls = [], preferences = preferencesStore()} = {}) {
  const api = stubApi({'/user/controls': controls});
  const localization = new Localization();
  renderWithStores(
    <RequestDavAccess {...props} />,
    {localization, preferences}
  );
  return api;
}

describe('RequestDavAccess', () => {
  it('is registered in the metadata panel by the dav-mount attribute', () => {
    expect(RequestDavAccess.metatadaKey).toBe('dav-mount');
  });
});

describe('RequestDavAccess wording', () => {
  it('shows the default wording when nothing is customized', async () => {
    renderDavAccess({metadata: {value: EXPIRES_AT}, info: WRITABLE});

    expect(
      await screen.findByText(`File system access enabled till ${EXPIRES_AT_DISPLAYED}.`)
    ).toBeInTheDocument();
  });

  it('shows the customized wording with the expiration date, keeping its letter case', async () => {
    renderDavAccess(
      {metadata: {value: EXPIRES_AT}, info: WRITABLE},
      {controls: CUSTOM_WORDINGS}
    );

    expect(
      await screen.findByText(
        `Data accessible through Cloud Data till ${EXPIRES_AT_DISPLAYED}.`
      )
    ).toBeInTheDocument();
  });

  it('shows the customized wording for access with no expiration date', async () => {
    renderDavAccess(
      {metadata: {value: 'true'}, info: READ_ONLY},
      {controls: CUSTOM_WORDINGS}
    );

    expect(await screen.findByText('Data accessible through Cloud Data')).toBeInTheDocument();
  });

  it('shows the customized wording of the request link', async () => {
    renderDavAccess({metadata: {}, info: WRITABLE}, {controls: CUSTOM_WORDINGS});

    expect(await screen.findByText('Request access through Cloud Data')).toBeInTheDocument();
  });

  it('shows the customized wording when access cannot be requested', async () => {
    renderDavAccess({metadata: {}, info: READ_ONLY}, {controls: CUSTOM_WORDINGS});

    expect(await screen.findByText('Cloud Data access disabled')).toBeInTheDocument();
  });

  it('shows the customized wording while access is being enabled', async () => {
    // Never resolves, so the loading message stays on screen to be asserted on
    const preferences = preferencesStore({fetchIfNeededOrWait: () => new Promise(() => {})});
    renderDavAccess(
      {metadata: {}, info: WRITABLE},
      {controls: CUSTOM_WORDINGS, preferences}
    );

    await click(await screen.findByText('Request access through Cloud Data'));

    expect(await screen.findByText('Enabling Cloud Data access...')).toBeInTheDocument();
  });

  it('shows the customized wording while access is being disabled', async () => {
    const api = renderDavAccess(
      {metadata: {value: EXPIRES_AT}, info: WRITABLE},
      {controls: CUSTOM_WORDINGS}
    );
    // Never responds, so the loading message stays on screen to be asserted on
    api.handle('/datastorage/1/davmount', () => new Promise(() => {}));
    // The Disable link does not depend on the wordings: wait for them to load first
    await screen.findByText(`Data accessible through Cloud Data till ${EXPIRES_AT_DISPLAYED}.`);

    await click(screen.getByText('Disable'));

    expect(await screen.findByText('Disabling Cloud Data access...')).toBeInTheDocument();
  });

  it('does not add a second period to a customized wording that ends with one', async () => {
    renderDavAccess(
      {metadata: {value: EXPIRES_AT}, info: WRITABLE},
      {controls: [{key: 'dav.access.enabled.till', value: 'Accessible till {date}.'}]}
    );

    expect(
      await screen.findByText(`Accessible till ${EXPIRES_AT_DISPLAYED}.`)
    ).toBeInTheDocument();
  });
});
