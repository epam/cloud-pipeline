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

import {SettingsTabs} from './index';

const READER = {admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]};
const USER = {admin: false, roles: [{name: 'ROLE_USER'}]};

function available (user) {
  return SettingsTabs
    .filter(tab => tab.available(user, {}, [], []))
    .map(tab => tab.key);
}

test('shows every settings tab to a settings reader', () => {
  expect(available(READER)).toEqual(SettingsTabs.map(tab => tab.key));
});

test('keeps the admin tabs hidden from a plain user', () => {
  expect(available(USER)).toEqual(['cli', 'profile']);
});
