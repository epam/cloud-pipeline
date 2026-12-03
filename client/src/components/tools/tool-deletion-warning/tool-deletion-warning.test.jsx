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
import {render, screen, click, act} from '@test';
import {ToolDeletionWarning} from './index';

// antd's Modal portals to `document.body` and detaches on unmount only when
// `visible` is already false, so each test closes the dialog it opened by
// answering it.
let instance;

function renderDialog () {
  render(<ToolDeletionWarning onInitialized={(dialog) => { instance = dialog; }} />);
}

// Resolves once the dialog is shown, with the promise of its answer wrapped: returning the
// answer itself from an async function would wait for the dialog to be answered.
async function display (opts) {
  let answer;
  await act(async () => {
    answer = instance.display('Are you sure you want to delete version \'1.0\'?', [], opts);
  });
  return {answer};
}

const TAG_ONLY = 'Delete tag only';

function modeRadio (name) {
  return screen.queryByRole('radio', {name});
}

function button (name) {
  return screen.getByRole('button', {name});
}

test('a version that shares no image is confirmed without a mode choice', async () => {
  renderDialog();
  const {answer} = await display({name: '1.0', sharingVersions: [], versionsCount: 3});

  expect(modeRadio(TAG_ONLY)).toBeNull();
  await click(button('Delete'));

  await expect(answer).resolves.toBe(true);
});

test('a shared image lists the other tags and deletes the tag only by default', async () => {
  renderDialog();
  const {answer} = await display({
    name: '1.0',
    sharingVersions: ['latest', 'stable'],
    versionsCount: 4
  });

  expect(modeRadio('Delete image (also removes tags: latest, stable)')).not.toBeNull();
  expect(modeRadio(TAG_ONLY).checked).toBe(true);
  await click(button('Delete'));

  await expect(answer).resolves.toBe('TAG');
});

test('the image deletion may be selected instead', async () => {
  renderDialog();
  const {answer} = await display({name: '1.0', sharingVersions: ['latest'], versionsCount: 3});

  await click(modeRadio('Delete image (also removes tags: latest)'));
  await click(button('Delete'));

  await expect(answer).resolves.toBe('DIGEST');
});

test('the image every version points to cannot be selected for deletion', async () => {
  renderDialog();
  const {answer} = await display({name: '1.0', sharingVersions: ['latest'], versionsCount: 2});

  expect(modeRadio('Delete image (also removes tags: latest)').disabled).toBe(true);
  expect(screen.getByText('Every version of the tool points to this image, it cannot be deleted.'))
    .toBeTruthy();
  await click(button('Cancel'));

  await expect(answer).resolves.toBe(false);
});
