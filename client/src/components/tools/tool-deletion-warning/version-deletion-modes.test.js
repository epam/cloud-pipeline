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
  VersionDeletionModes,
  imageDeletionRemovesAllVersions,
  versionDeletionAllowed
} from './version-deletion-modes';

test('the modes are the values of the API mode parameter', () => {
  expect(VersionDeletionModes).toEqual({tag: 'TAG', digest: 'DIGEST'});
});

test('an image shared by every version would remove all the versions', () => {
  expect(imageDeletionRemovesAllVersions(['latest'], 2)).toBe(true);
  expect(imageDeletionRemovesAllVersions(['latest'], 3)).toBe(false);
  expect(imageDeletionRemovesAllVersions([], 1)).toBe(true);
  expect(imageDeletionRemovesAllVersions(undefined, 2)).toBe(false);
});

test('the only version of a tool cannot be deleted in any mode', () => {
  expect(versionDeletionAllowed(undefined, [], 1)).toBe(false);
  expect(versionDeletionAllowed(VersionDeletionModes.tag, [], 1)).toBe(false);
  expect(versionDeletionAllowed(VersionDeletionModes.digest, [], 1)).toBe(false);
});

test('a tag shared by every version may be deleted, its image may not', () => {
  expect(versionDeletionAllowed(VersionDeletionModes.tag, ['latest'], 2)).toBe(true);
  expect(versionDeletionAllowed(VersionDeletionModes.digest, ['latest'], 2)).toBe(false);
  expect(versionDeletionAllowed(VersionDeletionModes.digest, ['latest'], 3)).toBe(true);
});

test('a version that shares no image is deleted as before', () => {
  expect(versionDeletionAllowed(undefined, [], 2)).toBe(true);
});
