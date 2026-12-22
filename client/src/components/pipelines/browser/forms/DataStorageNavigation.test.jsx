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

import React from 'react';
import {render, screen, click, keyDown} from '@test';
import DataStorageNavigation from './DataStorageNavigation';
import {isStorageFavourite} from '../../../main/home/utils/favourites';

const storage = {id: 5, type: 'S3', path: 'bucket'};

describe('DataStorageNavigation favourite star', () => {
  beforeEach(() => localStorage.clear());

  test('is hidden unless asked for', () => {
    render(<DataStorageNavigation storage={storage} path="folder" />);
    expect(screen.queryByRole('button', {name: 'Add to favourites'})).toBeNull();
  });

  test('adds and removes the current folder', async () => {
    render(<DataStorageNavigation storage={storage} path="folder" showFavourite />);
    await click(screen.getByRole('button', {name: 'Add to favourites'}));
    expect(isStorageFavourite(5, 'folder')).toBe(true);
    expect(isStorageFavourite(5)).toBe(false);
    // the click must not switch the path into edit mode
    expect(screen.queryByRole('textbox')).toBeNull();
    await click(screen.getByRole('button', {name: 'Remove from favourites'}));
    expect(isStorageFavourite(5, 'folder')).toBe(false);
  });

  test('toggles from the keyboard', async () => {
    render(<DataStorageNavigation storage={storage} path="folder" showFavourite />);
    const star = screen.getByRole('button', {name: 'Add to favourites'});
    expect(star).toHaveAttribute('tabindex', '0');
    await keyDown(star, {key: 'Enter'});
    expect(screen.getByRole('button', {name: 'Remove from favourites'})).toBeInTheDocument();
    expect(isStorageFavourite(5, 'folder')).toBe(true);
  });

  test('at the root, marks the storage itself', async () => {
    render(<DataStorageNavigation storage={storage} showFavourite />);
    await click(screen.getByRole('button', {name: 'Add to favourites'}));
    expect(isStorageFavourite(5)).toBe(true);
  });
});
