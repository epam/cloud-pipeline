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
import {renderWithStores, screen, stubApi} from '@test';
import EditEmailNotification from './EditEmailNotification';

const TEMPLATE = {
  id: 1,
  type: 'LONG_RUNNING',
  enabled: true,
  keepInformedAdmins: true,
  keepInformedOwner: false,
  threshold: 3600,
  resendDelay: 600,
  informedUserIds: [],
  subject: 'Run is long',
  body: '<p>Run is long</p>'
};

// jsdom lays nothing out, and the body editor (CodeMirror) measures its text through a Range
const createRange = document.createRange;

beforeAll(() => {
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
  document.createRange = createRange;
});

function renderForm (readOnly) {
  stubApi({}).reply(/\/preferences\/.*/, {name: 'x', value: '1', type: 'INTEGER', visible: false});
  return renderWithStores(
    <EditEmailNotification template={TEMPLATE} users={[]} readOnly={readOnly} />,
    {}
  );
}

test('shows a notification to a settings reader, with nothing to change it', async () => {
  renderForm(true);

  expect(await screen.findByDisplayValue('Run is long')).toBeTruthy();
  expect(screen.getByDisplayValue('Run is long').disabled).toBe(true);
  expect(screen.getByDisplayValue('3600').disabled).toBe(true);
  screen.getAllByRole('checkbox').forEach(checkbox => expect(checkbox.disabled).toBe(true));
  expect(screen.queryByText('Save')).toBeNull();
  expect(screen.queryByText('Revert')).toBeNull();
});

test('lets an admin change a notification', async () => {
  renderForm(false);

  expect(await screen.findByDisplayValue('Run is long')).toBeTruthy();
  expect(screen.getByDisplayValue('Run is long').disabled).toBe(false);
  expect(screen.getByText('Save')).toBeTruthy();
});

function renderIdleRunForm (readOnly) {
  const excluded = JSON.stringify({CP_CAP_TEST: {value: 'true', operator: '=='}});
  stubApi({})
    .reply('/preferences/system.notifications.exclude.params',
      {name: 'system.notifications.exclude.params', value: excluded, type: 'OBJECT'})
    .reply(/\/preferences\/.*/, {name: 'x', value: '1', type: 'INTEGER', visible: false});
  return renderWithStores(
    <EditEmailNotification
      template={{...TEMPLATE, type: 'IDLE_RUN'}}
      users={[]}
      readOnly={readOnly}
    />,
    {}
  );
}

test('shows the excluded parameters to a settings reader, with no way to add or remove them',
  async () => {
    renderIdleRunForm(true);

    expect(await screen.findByDisplayValue('CP_CAP_TEST')).toBeTruthy();
    expect(screen.getByDisplayValue('CP_CAP_TEST').disabled).toBe(true);
    expect(screen.queryByText('Add parameter')).toBeNull();
  });

test('lets an admin add an excluded parameter', async () => {
  renderIdleRunForm(false);

  expect(await screen.findByDisplayValue('CP_CAP_TEST')).toBeTruthy();
  expect(screen.getByText('Add parameter')).toBeTruthy();
});
