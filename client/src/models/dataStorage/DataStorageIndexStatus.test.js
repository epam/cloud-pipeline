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

import {stubApi} from '@test';
import DataStorageIndexStatus from './DataStorageIndexStatus';
import DataStorageReindex from './DataStorageReindex';

test('DataStorageIndexStatus requests /datastorage/{id}/index/status', async () => {
  const api = stubApi({'/datastorage/7/index/status': {storageId: 7, displayStatus: 'UP_TO_DATE'}});
  const model = new DataStorageIndexStatus(7);

  await model.fetch();

  expect(api.calls[0]).toEqual(expect.objectContaining({
    method: 'GET',
    path: '/datastorage/7/index/status'
  }));
  expect(model.value).toEqual({storageId: 7, displayStatus: 'UP_TO_DATE'});
});

test('DataStorageReindex posts to /datastorage/{id}/index/reindex', async () => {
  const api = stubApi({'/datastorage/7/index/reindex': {storageId: 7, reindexRequested: true}});
  const model = new DataStorageReindex(7);

  await model.send({});

  expect(api.calls[0]).toEqual(expect.objectContaining({
    method: 'POST',
    path: '/datastorage/7/index/reindex'
  }));
  expect(model.value).toEqual({storageId: 7, reindexRequested: true});
  expect(model.error).toBeUndefined();
});
