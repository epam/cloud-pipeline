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

import React from 'react';
import {pipelineRun, renderWithStores, screen, stubApi} from '@test';
import preferences from '../../../models/preferences/PreferencesLoad';
import LogsRedirect from './logs-redirect';

// The subject is which view LogsRedirect picks for a run. The two views are replaced
// by stubs, which show the view and the modes they are given: rendering the real ones
// would need every request of both forms
jest.mock('../run-details', () => (props) => (
  <div>{`nextflow view: ${props.currentMode} of ${props.modes.join(',')}`}</div>
));
jest.mock('./Log', () => (props) => (
  <div>{`basic view: ${props.currentMode} of ${props.modes.join(',')}`}</div>
));

async function renderRun (run) {
  stubApi({
    '/preferences': [],
    [`/run/${run.id}`]: run
  });
  preferences.invalidateCache();
  renderWithStores(<LogsRedirect params={{runId: `${run.id}`, mode: 'plain'}} />, {preferences});
}

it('opens a Nextflow run in the Nextflow view, with the basic one to switch to', async () => {
  await renderRun(pipelineRun({
    pipelineRunParameters: [{name: 'CP_RUN_ENGINE_TYPE', value: 'NEXTFLOW'}]
  }));

  expect(await screen.findByText('nextflow view: nextflow of nextflow,basic')).toBeInTheDocument();
});

it('opens other runs in the basic view only', async () => {
  await renderRun(pipelineRun());

  expect(await screen.findByText('basic view: basic of basic')).toBeInTheDocument();
});

it('opens a run of another engine in the basic view', async () => {
  await renderRun(pipelineRun({
    pipelineRunParameters: [{name: 'CP_RUN_ENGINE_TYPE', value: 'MLFLOW'}]
  }));

  expect(await screen.findByText('basic view: basic of basic')).toBeInTheDocument();
});

it('reports a run that is not found', async () => {
  stubApi({'/preferences': [], '/run/404': null});
  preferences.invalidateCache();
  renderWithStores(<LogsRedirect params={{runId: '404'}} />, {preferences});

  expect(await screen.findByText('Run #404 not found')).toBeInTheDocument();
});
