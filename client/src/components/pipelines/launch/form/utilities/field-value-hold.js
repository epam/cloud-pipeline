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
 * Lets a form field's onChange keep the value already stored. rc-form calls the control's
 * onChange and then the decorator's `getValueFromEvent`, and stores what the latter returns.
 *
 * @param {Function} getStoredValue - returns the field's current value
 * @returns {{hold: function(boolean): boolean, getValueFromEvent: function(*): *}}
 */
export default function createFieldValueHold (getStoredValue) {
  let held = false;
  return {
    hold: (shouldHold) => {
      held = !!shouldHold;
      return held;
    },
    getValueFromEvent: (value) => {
      if (held) {
        held = false;
        return getStoredValue();
      }
      return value;
    }
  };
}
