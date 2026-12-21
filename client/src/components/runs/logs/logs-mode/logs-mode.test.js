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
import {fn, hover, render, screen, click, waitFor} from '@test';
import LogsModeButton from './index';

it('is hidden while the run has one view', () => {
  render(<LogsModeButton current="basic" modes={['basic']} onChangeMode={fn()} />);

  expect(screen.queryByText('basic')).not.toBeInTheDocument();
});

it('switches to another view of the run', async () => {
  const onChangeMode = fn();
  render(
    <LogsModeButton current="nextflow" modes={['nextflow', 'basic']} onChangeMode={onChangeMode} />
  );

  expect(screen.getByText('nextflow')).toBeInTheDocument();
  await hover(screen.getByText('nextflow'));
  await click(await screen.findByText('basic'));

  await waitFor(() => expect(onChangeMode).toHaveBeenCalledWith('basic'));
});
