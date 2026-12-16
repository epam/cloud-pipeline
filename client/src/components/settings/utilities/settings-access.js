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

import roleModel from '../../../utils/roleModel';

/**
 * The user of an `authenticatedUserInfo` store, once it is loaded
 * @param {{loaded: boolean, value: Object}} authenticatedUserInfo
 * @returns {Object|undefined}
 */
export function getAuthenticatedUser (authenticatedUserInfo) {
  if (authenticatedUserInfo && authenticatedUserInfo.loaded) {
    return authenticatedUserInfo.value;
  }
  return undefined;
}

/**
 * Whether the user sees the admin sections of the Settings: an admin, or a settings reader
 * @param {Object} user
 * @returns {boolean}
 */
export function canViewAdminSettings (user) {
  return !!user && (!!user.admin || !!roleModel.userIs.settingsReader(user));
}

/**
 * Whether the admin sections of the Settings are read-only for the user:
 * a settings reader, who is not an admin
 * @param {Object} user
 * @returns {boolean}
 */
export function adminSettingsReadOnly (user) {
  return !!user && !user.admin && canViewAdminSettings(user);
}
