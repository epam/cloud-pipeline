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

import {ItemTypes} from '../model/treeStructureFunctions';
import {
  isStorageFavourite,
  sortStoragesByFavourites,
  storageFolderUrl
} from '../../main/home/utils/favourites';

export function isFavouriteRow (item) {
  return !!item.favouriteFolder || isStorageFavourite(item.id);
}

/**
 * The "All storages" rows: favourite folders, then favourite storages, then the rest.
 */
export function storageRows (storages, onlyFavourites = false) {
  const {folders, storages: sorted} = sortStoragesByFavourites(storages);
  const rows = [
    ...folders.map(({storage, path}) => ({
      key: `favourite_${storage.key}_${path}`,
      favouriteFolder: true,
      storage,
      path,
      name: `${storage.name}/${path}`,
      owner: storage.owner,
      regionId: storage.regionId,
      url: () => storageFolderUrl(storage.id, path)
    })),
    ...sorted
  ];
  return onlyFavourites ? rows.filter(isFavouriteRow) : rows;
}

export function matchesFilter (item, filter) {
  if (!filter) {
    return true;
  }
  const search = filter.toLowerCase();
  if (item.name.toLowerCase().includes(search)) {
    return true;
  }
  // a favourite folder row also matches its storage's bucket path
  const storagePath = item.favouriteFolder
    ? item.storage.path
    : item.type === ItemTypes.storage && item.path;
  return !!storagePath && storagePath.toLowerCase().includes(search);
}
