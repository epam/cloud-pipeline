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

import {
  getFavouritesForPanel,
  getFavouriteStorageFolders,
  isStorageFavourite,
  setStorageFavourite,
  sortStoragesByFavourites,
  storageFolderUrl
} from './favourites';

describe('storage favourites', () => {
  beforeEach(() => localStorage.clear());

  test('a storage root is the Dashboard "My data" favourite', () => {
    setStorageFavourite('7', '', true);
    expect(getFavouritesForPanel('data')).toEqual([7]);
    expect(isStorageFavourite(7)).toBe(true);
    setStorageFavourite(7, undefined, false);
    expect(isStorageFavourite(7)).toBe(false);
  });

  test('a folder is a favourite of its own, slashes ignored', () => {
    setStorageFavourite(7, '/a/b c/', true);
    expect(isStorageFavourite(7, 'a/b c')).toBe(true);
    expect(isStorageFavourite(7)).toBe(false);
    expect(isStorageFavourite(8, 'a/b c')).toBe(false);
    expect(getFavouriteStorageFolders()).toEqual([{storageId: 7, path: 'a/b c'}]);
    setStorageFavourite(7, 'a/b c', false);
    expect(getFavouriteStorageFolders()).toEqual([]);
  });

  test('keeps a colon inside a folder path', () => {
    setStorageFavourite(7, 'x:y', true);
    expect(getFavouriteStorageFolders()).toEqual([{storageId: 7, path: 'x:y'}]);
  });

  test('encodes the folder path in its URL', () => {
    expect(storageFolderUrl(7, 'a b/c&d')).toBe('/storage/7?path=a%20b%2Fc%26d');
  });

  test('sorts favourite folders, then favourite storages, then the rest', () => {
    const storages = [{id: 1}, {id: 2}, {id: 3}];
    setStorageFavourite(3, '', true);
    setStorageFavourite(2, 'data', true);
    setStorageFavourite(99, 'gone', true);
    const {folders, storages: sorted} = sortStoragesByFavourites(storages);
    expect(folders).toEqual([{storage: storages[1], path: 'data'}]);
    expect(sorted.map(s => s.id)).toEqual([3, 1, 2]);
  });
});
