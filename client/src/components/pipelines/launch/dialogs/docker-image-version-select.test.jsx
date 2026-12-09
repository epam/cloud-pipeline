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

/* eslint-env jest */

import React from 'react';
import {render, screen} from '@test';
import DockerImageVersionSelect from './docker-image-version-select';

describe('DockerImageVersionSelect', () => {
  it('notes that a tool has no versions', () => {
    render(<DockerImageVersionSelect tags={[]} />);

    expect(screen.getByText('No versions')).toBeInTheDocument();
  });

  it('notes no versions when there are no tags at all', () => {
    render(<DockerImageVersionSelect />);

    expect(screen.getByText('No versions')).toBeInTheDocument();
  });

  it('offers the versions of a tool', () => {
    render(<DockerImageVersionSelect tags={['latest', '1.0']} value="latest" />);

    expect(screen.queryByText('No versions')).not.toBeInTheDocument();
    expect(screen.getByRole('combobox')).toBeInTheDocument();
    expect(screen.getByText('latest')).toBeInTheDocument();
  });

  it('reports an error over the versions', () => {
    render(<DockerImageVersionSelect error="Registry is not available" tags={['latest']} />);

    expect(screen.getByText('Error loading tags')).toBeInTheDocument();
    expect(screen.queryByText('latest')).not.toBeInTheDocument();
  });

  it('shows nothing but the progress while the versions load', () => {
    render(<DockerImageVersionSelect pending tags={['latest']} />);

    expect(screen.queryByText('No versions')).not.toBeInTheDocument();
    expect(screen.queryByRole('combobox')).not.toBeInTheDocument();
  });
});
