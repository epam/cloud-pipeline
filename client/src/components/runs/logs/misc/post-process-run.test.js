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

import {sortRunParameters} from './post-process-run';

const names = (parameters) => parameters.map((parameter) => parameter.name);

it('lists the user parameters first and the system ones after them, by name', () => {
  const parameters = [
    {name: 'CP_CAP_SGE', value: 'true'},
    {name: 'sample', value: 's1'},
    {name: 'CP_RUN_ENGINE_TYPE', value: 'NEXTFLOW'},
    {name: 'input', value: 's3://bucket/in'}
  ];

  expect(names(sortRunParameters(parameters)))
    .toEqual(['input', 'sample', 'CP_CAP_SGE', 'CP_RUN_ENGINE_TYPE']);
});

it('keeps the parameters of the run as they are', () => {
  const parameters = [{name: 'b'}, {name: 'a'}];

  sortRunParameters(parameters);

  expect(names(parameters)).toEqual(['b', 'a']);
});

it('accepts no parameters and a parameter without a name', () => {
  expect(sortRunParameters(undefined)).toEqual([]);
  expect(names(sortRunParameters([{name: 'b'}, {}]))).toEqual([undefined, 'b']);
});
