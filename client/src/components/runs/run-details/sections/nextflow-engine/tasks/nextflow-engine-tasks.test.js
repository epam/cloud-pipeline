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
import {pipelineRun, renderWithStores, screen, stubApi, waitFor} from '@test';
import NextflowEngineTasks from './index';

// The answers are shaped as the API answers them: the task groups of
// GET /run/{id}/engine/NEXTFLOW/tasks/stats, and the page of
// POST /run/{id}/engine/NEXTFLOW/tasks/filter
const STARTED = '2026-12-21 10:00:00.000';

function task (taskId, status) {
  return {
    taskId,
    taskKey: `3f/1a2b${taskId}`,
    taskGroup: 'ALIGN',
    taskName: `ALIGN (sample${taskId})`,
    taskTag: `sample${taskId}`,
    engineType: 'NEXTFLOW',
    status,
    runId: 42,
    startDateTime: STARTED,
    attributes: JSON.stringify({hash: `3f/1a2b${taskId}`, process: 'ALIGN'})
  };
}

it('shows the task groups of a Nextflow run and their tasks', async () => {
  const run = pipelineRun({
    id: 42,
    pipelineRunParameters: [{name: 'CP_RUN_ENGINE_TYPE', value: 'NEXTFLOW'}]
  });
  const api = stubApi({
    '/run/42/engine/NEXTFLOW/tasks/stats': {
      ALIGN: {taskGroup: 'ALIGN', startDateTime: STARTED, statusCounts: {COMPLETED: 1, RUNNING: 1}}
    },
    '/run/42/engine/NEXTFLOW/tasks/filter': {
      elements: [task('1', 'COMPLETED'), task('2', 'RUNNING')],
      totalCount: 2
    }
  });

  renderWithStores(<NextflowEngineTasks run={run} />, {});

  expect((await screen.findAllByText('ALIGN')).length).toBeGreaterThan(0);
  // The tag of a task is in its row twice: the tag column and the name
  expect((await screen.findAllByText('sample1')).length).toBeGreaterThan(0);
  expect((await screen.findAllByText('sample2')).length).toBeGreaterThan(0);
  await waitFor(() => expect(api.calls.map((call) => call.path))
    .toEqual(expect.arrayContaining([
      '/run/42/engine/NEXTFLOW/tasks/stats',
      '/run/42/engine/NEXTFLOW/tasks/filter'
    ])));
});
