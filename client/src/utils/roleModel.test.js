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

// The role predicates, as a component reaches them (`isManager.x(this)` reads
// `this.props.authenticatedUserInfo`) and as a plain user object does (`userIs.x(user)`).
const withUser = (user) => ({props: {authenticatedUserInfo: {loaded: true, value: user}}});
const userWith = (...roleNames) => ({admin: false, roles: roleNames.map(name => ({name}))});

const libraryRoles = [
  'storageAdmin',
  'pipelineAdmin',
  'pipeline',
  'versionedStorage',
  'folder',
  'configuration',
  'storage',
  'storageTag',
  'entities',
  'archiveReader',
  'archiveManager'
];
const otherRoles = ['toolAdmin', 'userAdmin', 'runAdmin', 'billing', 'dtsManager', 'toolGroup'];

describe('roleModel role predicates for a library administrator', () => {
  const libraryAdmin = userWith('ROLE_USER', 'ROLE_LIBRARY_ADMIN');

  it.each(libraryRoles)('acts as %s, a role gating a Library object', (role) => {
    expect(roleModel.isManager[role](withUser(libraryAdmin))).toBe(true);
    expect(roleModel.userIs[role](libraryAdmin)).toBe(true);
  });

  it.each(otherRoles)('does not act as %s, a role outside the Library', (role) => {
    expect(roleModel.isManager[role](withUser(libraryAdmin))).toBe(false);
    expect(roleModel.userIs[role](libraryAdmin)).toBe(false);
  });

  it('is told apart by its own predicate', () => {
    expect(roleModel.isManager.libraryAdmin(withUser(libraryAdmin))).toBe(true);
    expect(roleModel.userIs.libraryAdmin(libraryAdmin)).toBe(true);
    expect(roleModel.userIs.libraryAdmin(userWith('ROLE_USER', 'ROLE_STORAGE_ADMIN'))).toBe(false);
  });
});

describe('roleModel role predicates for everyone else', () => {
  it('keeps a narrower administrator within its own role', () => {
    const storageAdmin = userWith('ROLE_STORAGE_ADMIN');
    expect(roleModel.isManager.storageAdmin(withUser(storageAdmin))).toBe(true);
    expect(roleModel.isManager.folder(withUser(storageAdmin))).toBe(false);
    expect(roleModel.isManager.libraryAdmin(withUser(storageAdmin))).toBe(false);
  });

  it('lets an admin act as any role', () => {
    const admin = {admin: true, roles: [{name: 'ROLE_ADMIN'}]};
    [...libraryRoles, ...otherRoles, 'libraryAdmin'].forEach(role => {
      expect(roleModel.isManager[role](withUser(admin))).toBe(true);
    });
  });

  it('grants nothing before the user is loaded', () => {
    const notLoaded = {props: {authenticatedUserInfo: {loaded: false}}};
    expect(roleModel.isManager.folder(notLoaded)).toBe(false);
    expect(roleModel.isManager.libraryAdmin(notLoaded)).toBe(false);
  });
});

describe('roleModel administersLibrary', () => {
  it('holds for an admin and for a library administrator', () => {
    expect(roleModel.administersLibrary({admin: true, roles: []})).toBe(true);
    expect(roleModel.administersLibrary(userWith('ROLE_USER', 'ROLE_LIBRARY_ADMIN'))).toBe(true);
  });

  it('does not hold for a narrower administrator or a manager of Library objects', () => {
    ['ROLE_STORAGE_ADMIN', 'ROLE_PIPELINE_ADMIN', 'ROLE_FOLDER_MANAGER'].forEach(role => {
      expect(roleModel.administersLibrary(userWith('ROLE_USER', role))).toBe(false);
    });
  });

  it('does not hold without a user', () => {
    expect(roleModel.administersLibrary(undefined)).toBe(false);
    expect(roleModel.administersLibrary(null)).toBe(false);
  });
});
