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

import roleModel from './roleModel';

const role = (name) => ({name});
const user = (...roles) => ({admin: false, roles: roles.map(role)});
const ADMIN = {admin: true, roles: [role('ROLE_ADMIN')]};

test('tells a settings reader by the role', () => {
  expect(roleModel.userIs.settingsReader(user('ROLE_SETTINGS_READER'))).toBeTruthy();
  expect(roleModel.userIs.settingsReader(user('ROLE_USER_READER'))).toBeFalsy();
  expect(roleModel.userIs.settingsReader(ADMIN)).toBeTruthy();
});

test('reads the users with either the users reader or the settings reader role', () => {
  expect(roleModel.userIs.usersReader(user('ROLE_USER_READER'))).toBe(true);
  expect(roleModel.userIs.usersReader(user('ROLE_SETTINGS_READER'))).toBe(true);
  expect(roleModel.userIs.usersReader(user('ROLE_USER'))).toBe(false);
  expect(roleModel.userIs.usersReader(undefined)).toBe(false);
});

test('reads the users for a component whose user has the settings reader role', () => {
  const component = (value) => ({props: {authenticatedUserInfo: {loaded: true, value}}});

  expect(roleModel.isManager.usersReader(component(user('ROLE_SETTINGS_READER')))).toBe(true);
  expect(roleModel.isManager.usersReader(component(user('ROLE_USER_READER')))).toBe(true);
  expect(roleModel.isManager.usersReader(component(user('ROLE_USER')))).toBe(false);
  expect(roleModel.isManager.settingsReader(component(user('ROLE_SETTINGS_READER')))).toBe(true);
});
