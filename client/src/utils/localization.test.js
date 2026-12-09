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

import {stubApi, waitFor} from '@test';
import AppLocalization from './localization';

const {Localization} = AppLocalization;

async function loadLocalization (controls) {
  stubApi({'/user/controls': controls});
  const localization = new Localization();
  await waitFor(() => expect(localization.dictionary).toHaveLength(controls.length));
  return localization;
}

describe('Localization.localizedTemplate', () => {
  it('returns the default value when the key is not customized', async () => {
    const localization = await loadLocalization([]);

    expect(localization.localizedTemplate('dav.access.enabled', 'File system access enabled'))
      .toBe('File system access enabled');
  });

  it('returns the customized value as is, keeping its letter case', async () => {
    const localization = await loadLocalization([
      {key: 'dav.access.enabled', value: 'Data accessible through Cloud Data'}
    ]);

    expect(localization.localizedTemplate('dav.access.enabled', 'File system access enabled'))
      .toBe('Data accessible through Cloud Data');
  });

  it('matches the key in any case', async () => {
    const localization = await loadLocalization([
      {key: 'DAV.Access.Enabled', value: 'Data accessible through Cloud Data'}
    ]);

    expect(localization.localizedTemplate('dav.access.enabled', 'File system access enabled'))
      .toBe('Data accessible through Cloud Data');
  });

  it('falls back to the default value when the customized value is empty', async () => {
    const localization = await loadLocalization([{key: 'dav.access.enabled', value: ''}]);

    expect(localization.localizedTemplate('dav.access.enabled', 'File system access enabled'))
      .toBe('File system access enabled');
  });

  it('replaces every occurrence of a placeholder', async () => {
    const localization = await loadLocalization([
      {key: 'dav.access.enabled.till', value: 'Till {date} (expires {date})'}
    ]);

    expect(localization.localizedTemplate('dav.access.enabled.till', '', {date: '1 Jan'}))
      .toBe('Till 1 Jan (expires 1 Jan)');
  });

  it('replaces placeholders in the default value too', async () => {
    const localization = await loadLocalization([]);

    expect(localization.localizedTemplate('dav.access.enabled.till', 'Enabled till {date}', {
      date: '1 Jan'
    }))
      .toBe('Enabled till 1 Jan');
  });

  it('leaves the localizedString case transformation as it was', async () => {
    const localization = await loadLocalization([{key: 'pipeline', value: 'Workflow'}]);

    expect(localization.localizedString('pipeline')).toBe('workflow');
    expect(localization.localizedString('Pipeline')).toBe('Workflow');
  });
});
