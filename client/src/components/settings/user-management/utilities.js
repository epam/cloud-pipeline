/*
 * Copyright 2017-2021 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

export function alphabeticSorter (a, b) {
  if (a === b) {
    return 0;
  } else if (a > b) {
    return 1;
  } else {
    return -1;
  }
}

export function splitRoleName (role) {
  if (!role) {
    return '';
  }
  if (role.predefined) {
    return role.name;
  }
  const {name} = role;
  if (name && name.toLowerCase().indexOf('role_') === 0) {
    return name.substring('role_'.length);
  }
  return name;
}

/**
 * The name to grant a permission to, for a group picked by the name `splitRoleName` displays:
 * a custom role is displayed without its `ROLE_` prefix, and a grant made for that shortened name
 * matches nobody. Any other name (a predefined role, a group found by search) is kept.
 * The name is returned in upper case, as the API stores every name, so it can be compared
 * with the names of existing grants.
 * @param {string} displayName
 * @param {{name: string, predefined: boolean}[]} roles
 * @returns {string}
 */
export function getRoleSidName (displayName, roles = []) {
  if (!displayName) {
    return displayName;
  }
  const upperName = displayName.toUpperCase();
  const role = (roles || [])
    .find(r => r && !r.predefined && splitRoleName(r).toUpperCase() === upperName);
  return role ? role.name.toUpperCase() : upperName;
}

export function getRoleType (role) {
  if (!role || role.predefined) {
    return 'role';
  }
  return 'group';
}

export function capitalized (string) {
  if (!string) {
    return string;
  }
  return string.slice(0, 1).toUpperCase().concat(string.slice(1));
}
