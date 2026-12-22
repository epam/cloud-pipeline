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

import {matchesFilter, storageRows} from './storage-rows';
import {setStorageFavourite} from '../../main/home/utils/favourites';

const storage = (id, name, path) => ({
  id,
  key: `storage_${id}`,
  name,
  path,
  type: 'storage',
  owner: 'me'
});

describe('All storages rows', () => {
  const storages = [storage(1, 'alpha', 'bucket-a'), storage(2, 'beta', 'bucket-b')];

  beforeEach(() => localStorage.clear());

  test('lists favourite folders, then favourite storages, then the rest', () => {
    setStorageFavourite(1, 'a b/c', true);
    setStorageFavourite(2, '', true);
    const rows = storageRows(storages);
    expect(rows.map(row => row.name)).toEqual(['alpha/a b/c', 'beta', 'alpha']);
    expect(rows[0].url()).toBe('/storage/1?path=a%20b%2Fc');
  });

  test('keeps only favourites when asked', () => {
    setStorageFavourite(1, 'data', true);
    expect(storageRows(storages, true).map(row => row.name)).toEqual(['alpha/data']);
    expect(storageRows([storage(3, 'gamma', 'c')], true)).toEqual([]);
  });

  test('a folder row matches its own name and its storage path', () => {
    setStorageFavourite(1, 'results', true);
    const [folder] = storageRows(storages);
    expect(matchesFilter(folder, 'RESULTS')).toBe(true);
    expect(matchesFilter(folder, 'bucket-a')).toBe(true);
    expect(matchesFilter(folder, 'bucket-b')).toBe(false);
    expect(matchesFilter(storages[1], 'bucket-b')).toBe(true);
    expect(matchesFilter(storages[1], '')).toBe(true);
  });
});
