/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

function compareRunParameters (parameter1, parameter2) {
  const {name: p1Name = ''} = parameter1 || {};
  const {name: p2Name = ''} = parameter2 || {};
  if (p1Name.startsWith('CP_') && !p2Name.startsWith('CP_')) {
    return 1;
  }
  if (!p1Name.startsWith('CP_') && p2Name.startsWith('CP_')) {
    return -1;
  }
  return p1Name.localeCompare(p2Name);
}

/**
 * The parameters of a run as the run logs form lists them: the user parameters first, then the
 * system (CP_*) ones, by name within each group
 */
export function sortRunParameters (runParameters) {
  return (runParameters || []).slice().sort(compareRunParameters);
}
