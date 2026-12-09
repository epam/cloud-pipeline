/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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
 * The versions of a tool from a fetched `LoadToolTags` request.
 * The API sends no payload for a tool without versions, so a missing value means no versions.
 * @param {{error: string, loaded: boolean, value: string[]}} request
 * @returns {string[]}
 * @throws {Error} with the message to show, if the versions cannot be loaded or there are none
 */
export default function getToolVersions (request) {
  if (request.error) {
    throw new Error(request.error);
  }
  if (!request.loaded) {
    throw new Error('Error fetching tool versions');
  }
  const versions = request.value || [];
  if (!versions.length) {
    throw new Error('No versions found');
  }
  return versions;
}
