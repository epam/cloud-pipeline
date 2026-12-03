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

export {
  VersionDeletionModes,
  imageDeletionRemovesAllVersions,
  versionDeletionAllowed
};
