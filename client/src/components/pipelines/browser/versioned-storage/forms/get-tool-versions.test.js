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

import getToolVersions from './get-tool-versions';

describe('getToolVersions', () => {
  it('gives the versions of the tool', () => {
    expect(getToolVersions({loaded: true, value: ['latest', '1.0']})).toEqual(['latest', '1.0']);
  });

  it('reports no versions if the API sends no payload', () => {
    expect(() => getToolVersions({loaded: true, value: undefined})).toThrow('No versions found');
  });

  it('reports no versions for an empty list', () => {
    expect(() => getToolVersions({loaded: true, value: []})).toThrow('No versions found');
  });

  it('reports the error of the API', () => {
    expect(() => getToolVersions({loaded: false, error: 'Registry is not available'}))
      .toThrow('Registry is not available');
  });

  it('reports a request that has not loaded', () => {
    expect(() => getToolVersions({loaded: false})).toThrow('Error fetching tool versions');
  });
});
