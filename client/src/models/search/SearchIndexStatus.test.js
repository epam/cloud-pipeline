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

import {toJS} from 'mobx';
import {stubApi} from '@test';
import SearchIndexStatus from './SearchIndexStatus';
import SearchIndexStorages from './SearchIndexStorages';

test('SearchIndexStatus requests /search/index/status, the summary is .value', async () => {
  const api = stubApi({'/search/index/status': {services: [], storageCounts: {UP_TO_DATE: 2}}});
  const model = new SearchIndexStatus();

  await model.fetch();

  expect(api.calls).toHaveLength(1);
  expect(api.calls[0]).toEqual(expect.objectContaining({
    method: 'GET',
    path: '/search/index/status'
  }));
  expect(toJS(model.value)).toEqual({services: [], storageCounts: {UP_TO_DATE: 2}});
});

test('SearchIndexStorages posts the filter to /search/index/status/storages', async () => {
  const api = stubApi({
    '/search/index/status/storages': {elements: [{storageId: 7}], totalCount: 1}
  });
  const model = new SearchIndexStorages();

  await model.send({statuses: ['FAILED'], page: 1, pageSize: 20});

  expect(api.calls).toHaveLength(1);
  expect(api.calls[0]).toEqual(expect.objectContaining({
    method: 'POST',
    path: '/search/index/status/storages'
  }));
  expect(JSON.parse(api.calls[0].body)).toEqual({statuses: ['FAILED'], page: 1, pageSize: 20});
  expect(model.value).toEqual({elements: [{storageId: 7}], totalCount: 1});
});
