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

import {pipelineRun} from '@test';
import {getRunTabs} from './tabs';

const engine = (type) => ({pipelineRunParameters: [{name: 'CP_RUN_ENGINE_TYPE', value: type}]});
const tabNames = (run) => getRunTabs(run).map((tab) => tab.tab);

it('shows the tasks of a Nextflow run first', () => {
  expect(tabNames(pipelineRun(engine('NEXTFLOW'))))
    .toEqual(['engine', 'config', 'logs', 'launchCommand']);
});

it('shows the logs first for other runs', () => {
  expect(tabNames(pipelineRun())).toEqual(['logs', 'config', 'launchCommand']);
});

it('has no MLflow or reports tab', () => {
  // Neither is a part of this platform version: the run of another engine gets the common tabs
  expect(tabNames(pipelineRun(engine('MLFLOW')))).toEqual(['logs', 'config', 'launchCommand']);
});

it('shows the logs only while the run is not loaded', () => {
  expect(tabNames(undefined)).toEqual(['logs']);
});
