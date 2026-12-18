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

import {getToolDefaultVersion} from '../../../utils/tool-default-version';

/**
 * What a tool version deletion removes from a docker registry,
 * the values of the API `mode` parameter
 */
const VersionDeletionModes = {
  /**
   * Only the version tag; other versions that point to the same image,
   * and the image itself, are kept
   */
  tag: 'TAG',
  /**
   * The image the version points to, and with it every other version that points to the same image
   */
  digest: 'DIGEST'
};

/**
 * Checks whether the deletion of a version image would delete every version of a tool
 * @param {string[]} sharingVersions other versions that point to the same image
 * @param {number} versionsCount the number of all the tool versions
 * @returns {boolean}
 */
function imageDeletionRemovesAllVersions (sharingVersions = [], versionsCount = 0) {
  return (sharingVersions || []).length + 1 >= versionsCount;
}

/**
 * Checks whether a version may be deleted with the given mode: the only version of a tool,
 * or an image every version points to, cannot be deleted
 * @param {string} mode
 * @param {string[]} sharingVersions other versions that point to the same image
 * @param {number} versionsCount the number of all the tool versions
 * @returns {boolean}
 */
function versionDeletionAllowed (mode, sharingVersions = [], versionsCount = 0) {
  if (versionsCount <= 1) {
    return false;
  }
  if (mode === VersionDeletionModes.digest) {
    return !imageDeletionRemovesAllVersions(sharingVersions, versionsCount);
  }
  return true;
}

/**
 * The versions a deletion removes: the tag only, or the tag along with the versions
 * of the same image.
 * A deletion without a mode deletes the image, as the API does by default
 * @param {string} version
 * @param {string[]} sharingVersions other versions that point to the same image
 * @param {string} [mode]
 * @returns {string[]}
 */
function getDeletedVersions (version, sharingVersions = [], mode) {
  if (!version) {
    return [];
  }
  if (mode === VersionDeletionModes.tag) {
    return [version];
  }
  return [version, ...(sharingVersions || [])];
}

/**
 * The default version a deletion removes, and the version a user gets instead of it
 * @param {Object} options
 * @param {string} options.version a deleted version
 * @param {string[]} [options.sharingVersions] other versions that point to the same image
 * @param {string} [options.mode]
 * @param {string} [options.defaultVersion] the default version of the tool
 * @param {string[]} [options.versions] all the versions of the tool
 * @returns {{deletedDefaultVersion: string, replacementVersion: string}|undefined} nothing,
 * if the default version is kept
 */
function getDeletedDefaultVersion (options = {}) {
  const {
    version,
    sharingVersions = [],
    mode,
    defaultVersion,
    versions = []
  } = options;
  const deletedVersions = getDeletedVersions(version, sharingVersions, mode);
  if (!defaultVersion || !deletedVersions.includes(defaultVersion)) {
    return undefined;
  }
  return {
    deletedDefaultVersion: defaultVersion,
    replacementVersion: getToolDefaultVersion(
      undefined,
      (versions || []).filter(v => !deletedVersions.includes(v))
    )
  };
}

export {
  VersionDeletionModes,
  getDeletedDefaultVersion,
  getDeletedVersions,
  imageDeletionRemovesAllVersions,
  versionDeletionAllowed
};
