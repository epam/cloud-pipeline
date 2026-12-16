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

import {rescheduleRunValue} from './reschedule-run-control';

describe('rescheduleRunValue', () => {
  it('turns rescheduling off for a node pool, whatever the user chose', () => {
    expect(rescheduleRunValue(true, true)).toBe(false);
    expect(rescheduleRunValue(undefined, true)).toBe(false);
    expect(rescheduleRunValue(false, true)).toBe(false);
  });

  it('keeps the user\'s choice for an ordinary node type', () => {
    expect(rescheduleRunValue(true, false)).toBe(true);
    expect(rescheduleRunValue(false, false)).toBe(false);
    expect(rescheduleRunValue(undefined, false)).toBeUndefined();
  });
});
