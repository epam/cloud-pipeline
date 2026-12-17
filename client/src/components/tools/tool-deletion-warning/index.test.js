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

import {click, screen, stubApi} from '@test';
import deleteToolConfirm from './index';

const DEFAULT_VERSION_WARNING = 'You are going to delete the default version of the tool.';

const router = {push: () => {}};

beforeEach(() => {
  stubApi({
    '/tool/load?image=1': {
      id: 1,
      registry: 'registry',
      image: 'library/tool',
      defaultVersion: '1.2'
    },
    '/run/filter': {totalCount: 0, elements: []}
  });
});

async function cancel (confirmation) {
  await click(await screen.findByRole('button', {name: 'Cancel'}));
  expect(await confirmation).toBe(false);
}

async function confirm (confirmation, expected) {
  await click(await screen.findByRole('button', {name: 'Delete'}));
  expect(await confirmation).toBe(expected);
}

const TAG_ONLY = 'Delete tag only';

function imageOption (...sharingVersions) {
  return `Delete image (also removes tags: ${sharingVersions.join(', ')})`;
}

async function selectImageDeletion (...sharingVersions) {
  await click(await screen.findByRole('radio', {name: imageOption(...sharingVersions)}));
}

it('warns that the default version of a tool is going to be deleted', async () => {
  const confirmation = deleteToolConfirm({tool: 1, version: '1.2'}, router);

  expect(await screen.findByText(DEFAULT_VERSION_WARNING)).toBeInTheDocument();
  await cancel(confirmation);
});

it('does not warn about another version', async () => {
  const confirmation = deleteToolConfirm({tool: 1, version: 'latest'}, router);

  expect(await screen.findByText(/Are you sure you want to delete version 'latest'/))
    .toBeInTheDocument();
  expect(screen.queryByText(DEFAULT_VERSION_WARNING)).not.toBeInTheDocument();
  await cancel(confirmation);
});

it('warns that deleting the image deletes the default version of the same image', async () => {
  const confirmation = deleteToolConfirm(
    {tool: 1, version: 'alias', aliases: ['1.2'], versions: ['alias', '1.2', '1.0']},
    router
  );

  await selectImageDeletion('1.2');
  expect(await screen.findByText(DEFAULT_VERSION_WARNING)).toBeInTheDocument();
  expect(screen.getByText(/refers to the same image/).textContent).toBe(
    'The default version 1.2 refers to the same image, so the registry deletes it as well. '
  );
  await cancel(confirmation);
});

it('tells that no latest version is left, if it is an image of the default version', async () => {
  const confirmation = deleteToolConfirm(
    {tool: 1, version: 'latest', aliases: ['1.2'], versions: ['latest', '1.2', '1.1', '1.0']},
    router
  );

  await selectImageDeletion('1.2');
  expect(await screen.findByText(/Once it is deleted/).then(e => e.textContent)).toBe(
    'Once it is deleted, the tool has no default version, and no latest version either.'
  );
  await cancel(confirmation);
});

it('does not warn about another version of another image', async () => {
  const confirmation = deleteToolConfirm({tool: 1, version: '1.0', aliases: ['1.1']}, router);

  expect(await screen.findByText(/Are you sure you want to delete version '1.0'/))
    .toBeInTheDocument();
  expect(screen.queryByText(DEFAULT_VERSION_WARNING)).not.toBeInTheDocument();
  await cancel(confirmation);
});

it('does not tell about the same image when the default version itself is deleted', async () => {
  const confirmation = deleteToolConfirm({tool: 1, version: '1.2', aliases: ['alias']}, router);

  expect(await screen.findByText(DEFAULT_VERSION_WARNING)).toBeInTheDocument();
  expect(screen.queryByText(/refers to the same image/)).not.toBeInTheDocument();
  await cancel(confirmation);
});

async function expectReplacement (versions, text) {
  const confirmation = deleteToolConfirm({tool: 1, version: '1.2', versions}, router);

  expect(await screen.findByText(/Once it is deleted/).then(e => e.textContent)).toBe(text);
  await cancel(confirmation);
}

it('tells that the latest version is used instead of the deleted default version', async () => {
  await expectReplacement(
    ['latest', '1.2', '1.1'],
    'Once it is deleted, the tool has no default version, and the latest version is used instead.'
  );
});

it('tells that the only version left is used instead of the deleted default version', async () => {
  await expectReplacement(
    ['1.2', '1.1'],
    'Once it is deleted, the tool has no default version, ' +
    'and the only version 1.1 is used instead.'
  );
});

it('tells that no version is used, if several versions are left without the latest', async () => {
  await expectReplacement(
    ['1.2', '1.1', '1.0'],
    'Once it is deleted, the tool has no default version, and no latest version either.'
  );
});

it('keeps the default version of the same image, if only the tag is deleted', async () => {
  const confirmation = deleteToolConfirm(
    {tool: 1, version: 'alias', aliases: ['1.2'], versions: ['alias', '1.2', '1.0']},
    router
  );

  expect(await screen.findByRole('radio', {name: TAG_ONLY})).toBeChecked();
  expect(screen.queryByText(DEFAULT_VERSION_WARNING)).not.toBeInTheDocument();
  await confirm(confirmation, 'TAG');
});

it('confirms a version, that shares no image, without a deletion mode', async () => {
  const confirmation = deleteToolConfirm(
    {tool: 1, version: '1.0', versions: ['1.2', '1.1', '1.0']},
    router
  );

  expect(await screen.findByText(/Are you sure you want to delete version '1.0'/))
    .toBeInTheDocument();
  expect(screen.queryByRole('radio')).not.toBeInTheDocument();
  await confirm(confirmation, true);
});

it('names the versions of the same image and deletes the tag only by default', async () => {
  const confirmation = deleteToolConfirm(
    {
      tool: 1,
      version: '1.0',
      aliases: ['1.1', 'stable'],
      versions: ['1.2', '1.1', '1.0', 'stable']
    },
    router
  );

  expect(await screen.findByText(/points to the same image as/).then(e => e.textContent))
    .toBe('Version 1.0 points to the same image as versions 1.1, stable.');
  expect(screen.getByRole('radio', {name: TAG_ONLY})).toBeChecked();
  expect(screen.getByRole('radio', {name: imageOption('1.1', 'stable')})).toBeEnabled();
  await confirm(confirmation, 'TAG');
});

it('deletes the image, if it is selected', async () => {
  const confirmation = deleteToolConfirm(
    {tool: 1, version: '1.0', aliases: ['1.1'], versions: ['1.2', '1.1', '1.0']},
    router
  );

  await selectImageDeletion('1.1');
  await confirm(confirmation, 'DIGEST');
});

it('does not let to delete the image every version of the tool points to', async () => {
  const confirmation = deleteToolConfirm(
    {tool: 1, version: '1.0', aliases: ['1.1'], versions: ['1.1', '1.0']},
    router
  );

  expect(await screen.findByRole('radio', {name: imageOption('1.1')})).toBeDisabled();
  expect(screen.getByText('Every version of the tool points to this image, it cannot be deleted.'))
    .toBeInTheDocument();
  await cancel(confirmation);
});
