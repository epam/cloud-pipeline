/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import {
  findPersonalGroup,
  getPersonalGroupFilter,
  isPersonalGroupFilter
} from './extractTools';

test('treats only an entry with "personalGroup": true as the personal group', () => {
  expect(isPersonalGroupFilter({id: 'personal', personalGroup: true})).toBe(true);
  expect(isPersonalGroupFilter({id: 'personal', personalGroup: 'true'})).toBe(false);
  expect(isPersonalGroupFilter({id: 'personal', filters: {my: true}})).toBe(false);
  expect(isPersonalGroupFilter(undefined)).toBe(false);
});

test('finds the "personalGroup" entry among the entries', () => {
  const personal = {id: 'personal', personalGroup: true};
  expect(getPersonalGroupFilter({groups: [{id: 'all'}, personal]})).toBe(personal);
  expect(getPersonalGroupFilter({groups: [{id: 'all'}]})).toBeUndefined();
  expect(getPersonalGroupFilter(undefined)).toBeUndefined();
});

test('finds the private group among the tool groups', () => {
  const personal = {id: 2, name: 'user', privateGroup: true};
  expect(findPersonalGroup([{id: 1, name: 'library'}, personal])).toBe(personal);
  expect(findPersonalGroup([{id: 1, name: 'library'}])).toBeUndefined();
  expect(findPersonalGroup(undefined)).toBeUndefined();
});
