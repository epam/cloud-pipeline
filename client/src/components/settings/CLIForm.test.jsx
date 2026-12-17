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

/* eslint-env jest */
import React from 'react';
import {renderWithStores, screen, click} from '@test';
import HiddenObjects from '../../utils/hidden-objects';
import CLIForm from './CLIForm';

const URL_FULL = 'https://cp.example.com:443/pipeline/my-brand-remote.0.16.0.1111.abc.vsix';
const URL_SHORT = 'https://cp.example.com:443/pipeline/my-brand-remote.vsix';
// a preference placeholder of PreferencesLoad.replacePlaceholders, not a template literal
// eslint-disable-next-line no-template-curly-in-string
const PREFERENCE_PLACEHOLDER = '${base.platform.name}';
const TEMPLATE = 'Download [this build]({vscode.extension.url.full}), ' +
  `or always the latest: {vscode.extension.url.short}. Platform: ${PREFERENCE_PLACEHOLDER}`;

async function renderVscodeSection (applicationInfo) {
  const preferences = {
    loaded: true,
    getPreferenceValue: () => undefined,
    uiVscodeExtensionInstallTemplate: {Linux: TEMPLATE},
    replacePlaceholders: (text) => text.replace(PREFERENCE_PLACEHOLDER, 'CP')
  };
  renderWithStores(<CLIForm />, {
    preferences,
    applicationInfo,
    authenticatedUserInfo: {loaded: true, value: {userName: 'USER'}},
    dataStorages: {loaded: false},
    // what the Markdown component injects for its Cloud Pipeline links
    pipelinesLibrary: {},
    dockerRegistries: {},
    [HiddenObjects.injectionName]: {}
  });
  click(screen.getByText('VSCode extension'));
  // SubSettings switches the section once its canNavigate promise resolves
  return screen.findByText(/always the latest/);
}

describe('CLIForm: VSCode extension', () => {
  test('resolves the extension URLs reported by the platform', async () => {
    const paragraph = await renderVscodeSection({
      loaded: true,
      value: {vscodeExtensionUrlFull: URL_FULL, vscodeExtensionUrlShort: URL_SHORT}
    });

    expect(screen.getByText('this build').closest('a').getAttribute('href')).toBe(URL_FULL);
    expect(paragraph.textContent).toContain(URL_SHORT);
    expect(paragraph.textContent).toContain('Platform: CP');
  });

  test('leaves no placeholder text when the platform reports no extension', async () => {
    const {textContent: text} = await renderVscodeSection({loaded: true, value: {}});

    expect(text).not.toContain('{vscode.extension.url');
    expect(text).toContain('always the latest: .');
  });
});
