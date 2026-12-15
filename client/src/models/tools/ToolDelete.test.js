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
import ToolDelete from './ToolDelete';

test('ToolDelete sends the version deletion mode to /tool/delete', async () => {
  const api = stubApi({'/tool/delete?image=7&version=1.0&mode=TAG': {id: 7}});
  const model = new ToolDelete(7, null, '1.0', 'TAG');

  await model.fetch();

  expect(api.calls).toHaveLength(1);
  expect(api.calls[0]).toEqual(expect.objectContaining({
    method: 'DELETE',
    path: '/tool/delete?image=7&version=1.0&mode=TAG'
  }));
  expect(model.value).toEqual({id: 7});
});

test('ToolDelete leaves the mode to the API default if none is selected', async () => {
  const api = stubApi({'/tool/delete?image=7&version=1.0': {id: 7}});

  await new ToolDelete(7, null, '1.0').fetch();

  expect(api.calls[0].path).toBe('/tool/delete?image=7&version=1.0');
});

test('ToolDelete sends no mode for a whole tool deletion', async () => {
  const api = stubApi({'/tool/delete?image=7&registry=registry:443': {id: 7}});

  await new ToolDelete(7, 'registry:443', undefined, 'TAG').fetch();

  expect(api.calls[0].path).toBe('/tool/delete?image=7&registry=registry:443');
});
