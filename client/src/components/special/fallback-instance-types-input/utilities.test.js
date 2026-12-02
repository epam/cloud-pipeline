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

import {fallbackInstanceTypesAvailable} from './utilities';

describe('fallbackInstanceTypesAvailable', () => {
  it('is true for an on-demand run on a plain node type', () => {
    expect(fallbackInstanceTypesAvailable({maximumCount: 3, isSpot: false})).toBe(true);
  });

  it('is false for a spot run', () => {
    expect(fallbackInstanceTypesAvailable({maximumCount: 3, isSpot: true})).toBe(false);
  });

  it('is false for a run on a node pool', () => {
    expect(fallbackInstanceTypesAvailable({maximumCount: 3, isSpot: false, pool: 42}))
      .toBe(false);
    expect(fallbackInstanceTypesAvailable({maximumCount: 3, isSpot: false, pool: {id: 42}}))
      .toBe(false);
  });

  it('treats a pool id of 0 as no pool, the way a run with no pool comes back', () => {
    expect(fallbackInstanceTypesAvailable({maximumCount: 3, isSpot: false, pool: 0})).toBe(true);
  });

  it('is true when no pool is selected', () => {
    expect(fallbackInstanceTypesAvailable({maximumCount: 3, isSpot: false, pool: undefined}))
      .toBe(true);
    expect(fallbackInstanceTypesAvailable({maximumCount: 3, isSpot: false, pool: null}))
      .toBe(true);
  });

  it('is false when the maximum count allows nothing', () => {
    expect(fallbackInstanceTypesAvailable({maximumCount: 0, isSpot: false})).toBe(false);
    expect(fallbackInstanceTypesAvailable({maximumCount: -1, isSpot: false})).toBe(false);
    expect(fallbackInstanceTypesAvailable({isSpot: false})).toBe(false);
  });

  it('is false without any options', () => {
    expect(fallbackInstanceTypesAvailable()).toBe(false);
  });
});
