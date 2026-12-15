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

import {
  adminSettingsReadOnly,
  canViewAdminSettings,
  getAuthenticatedUser
} from './settings-access';

const READER = {admin: false, roles: [{name: 'ROLE_SETTINGS_READER'}]};
const ADMIN = {admin: true, roles: [{name: 'ROLE_ADMIN'}]};
const USER = {admin: false, roles: [{name: 'ROLE_USER'}]};

test('shows the admin settings to an admin and to a settings reader only', () => {
  expect(canViewAdminSettings(ADMIN)).toBe(true);
  expect(canViewAdminSettings(READER)).toBe(true);
  expect(canViewAdminSettings(USER)).toBe(false);
  expect(canViewAdminSettings(undefined)).toBe(false);
});

test('makes the admin settings read-only for a settings reader, never for an admin', () => {
  expect(adminSettingsReadOnly(READER)).toBe(true);
  expect(adminSettingsReadOnly(ADMIN)).toBe(false);
  expect(adminSettingsReadOnly({...ADMIN, roles: [...ADMIN.roles, ...READER.roles]})).toBe(false);
  expect(adminSettingsReadOnly(USER)).toBe(false);
});

test('gives the user of a loaded store only', () => {
  expect(getAuthenticatedUser({loaded: true, value: READER})).toBe(READER);
  expect(getAuthenticatedUser({loaded: false, pending: true})).toBeUndefined();
  expect(getAuthenticatedUser(undefined)).toBeUndefined();
});
