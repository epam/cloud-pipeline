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
import {observable} from 'mobx';
import {renderWithStores, screen, click, fn} from '@test';
import MyDataPanel from './MyDataPanel';
import {setStorageFavourite} from '../utils/favourites';

const storage = (id, name) => ({
  id,
  name,
  type: 'S3',
  pathMask: `s3://${name}`,
  mask: 1,
  owner: 'me'
});

function stores (value = [storage(1, 'alpha')]) {
  return {
    dataStorages: observable({
      loaded: true,
      pending: false,
      value,
      fetch: fn()
    }),
    authenticatedUserInfo: observable({loaded: true, value: {userName: 'me'}}),
    hiddenObjects: {loaded: true, isStorageHidden: () => false, isParentHidden: () => false},
    pipelinesLibrary: {loaded: true, folders: []},
    awsRegions: {loaded: false}
  };
}

describe('MyDataPanel favourite folders', () => {
  beforeEach(() => localStorage.clear());

  test('shows a favourite folder as a card that opens the folder', async () => {
    setStorageFavourite(1, 'data/x', true);
    const router = {push: fn()};
    renderWithStores(<MyDataPanel panelKey="data" router={router} />, stores());
    expect(screen.getByText('alpha')).toBeInTheDocument();
    expect(screen.getByText('s3://alpha/data/x')).toBeInTheDocument();
    await click(screen.getByText('x'));
    expect(router.push).toHaveBeenCalledWith('/storage/1?path=data%2Fx');
  });

  test('shows no folder card without a favourite folder', () => {
    renderWithStores(<MyDataPanel panelKey="data" router={{push: fn()}} />, stores());
    expect(screen.getByText('alpha')).toBeInTheDocument();
    expect(screen.queryByText(/alpha\/./)).toBeNull();
  });

  test('shows a favourite storage that is past the first page', () => {
    const many = Array.from({length: 12}, (_, i) => storage(i + 1, `storage-${i + 1}`));
    setStorageFavourite(12, '', true);
    renderWithStores(<MyDataPanel panelKey="data" router={{push: fn()}} />, stores(many));
    expect(screen.getByText('storage-12')).toBeInTheDocument();
    expect(screen.queryByText('storage-10')).toBeNull();
  });
});
