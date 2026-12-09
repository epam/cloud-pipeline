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
import {observable} from 'mobx';
import {renderWithStores, screen, click, waitFor, stubApi} from '@test';
import LaunchVSForm from './launch-vs-form';

const TOOL_TAGS = /\/tool\/7\/tags$/;

const dockerRegistries = () => observable({
  loaded: true,
  pending: false,
  value: {
    registries: [{
      id: 1,
      path: 'registry:443',
      groups: [{id: 1, name: 'library', tools: [{id: 7, image: 'library/centos'}]}]
    }]
  }
});

function openAndSelectTheTool () {
  renderWithStores(
    <LaunchVSForm visible onClose={() => {}} onLaunch={() => {}} />,
    {
      dockerRegistries: dockerRegistries(),
      authenticatedUserInfo: observable({loaded: false, pending: false, value: undefined})
    }
  );
  click(screen.getByText('centos'));
}

describe('LaunchVSForm versions of the selected tool', () => {
  // antd renders a modal into document.body, outside the root the harness unmounts,
  // so a dialog of a previous test would stay and be found again
  afterEach(() => {
    document.body.innerHTML = '';
  });

  it('reports no versions when the API sends no payload', async () => {
    stubApi().envelope(TOOL_TAGS, {status: 'OK'});

    openAndSelectTheTool();

    await waitFor(() => expect(screen.getByText('No versions found')).toBeInTheDocument());
    expect(screen.queryByText(/Cannot read properties/)).not.toBeInTheDocument();
  });

  it('offers the versions of the tool', async () => {
    stubApi().reply(TOOL_TAGS, ['1.0', 'latest']);

    openAndSelectTheTool();

    await waitFor(() => expect(screen.getByText('latest')).toBeInTheDocument());
    expect(screen.queryByText('No versions found')).not.toBeInTheDocument();
  });

  it('shows the error of the API', async () => {
    stubApi().fail(TOOL_TAGS, 'Registry is not available');

    openAndSelectTheTool();

    await waitFor(() => expect(screen.getByText('Registry is not available')).toBeInTheDocument());
  });
});
