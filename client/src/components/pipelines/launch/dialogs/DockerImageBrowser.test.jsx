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
import {render, screen, click, waitFor, stubApi} from '@test';
import DockerImageBrowser from './DockerImageBrowser';

const TOOL_TAGS = /\/tool\/7\/tags$/;

const registries = [{
  id: 1,
  path: 'registry:443',
  groups: [{id: 1, name: 'library', tools: [{id: 7, image: 'library/centos'}]}]
}];

// The browser is opened by its parent, which passes the current image of the launch form:
// the tool of that image is selected and its versions are loaded
class Parent extends React.Component {
  state = {visible: false};

  render () {
    return (
      <div>
        <button onClick={() => this.setState({visible: true})}>open</button>
        <DockerImageBrowser
          visible={this.state.visible}
          dockerImage="registry:443/library/centos:latest"
          registries={registries}
          onCancel={() => {}}
          onChange={() => {}}
        />
      </div>
    );
  }
}

function openTheBrowser () {
  render(<Parent />);
  click(screen.getByText('open'));
}

describe('DockerImageBrowser versions of the selected tool', () => {
  // antd renders a modal into document.body, outside the root the harness unmounts,
  // so a dialog of a previous test would stay and be found again
  afterEach(() => {
    document.body.innerHTML = '';
  });

  it('notes no versions when the API sends no payload', async () => {
    stubApi().envelope(TOOL_TAGS, {status: 'OK'});

    openTheBrowser();

    await waitFor(() => expect(screen.getByText('No versions')).toBeInTheDocument());
  });

  it('offers the versions of the tool', async () => {
    stubApi().reply(TOOL_TAGS, ['1.0', 'latest']);

    openTheBrowser();

    await waitFor(() => expect(screen.getByRole('combobox')).toBeInTheDocument());
    expect(screen.queryByText('No versions')).not.toBeInTheDocument();
  });

  it('reports an error of the API', async () => {
    stubApi().fail(TOOL_TAGS, 'Registry is not available');

    openTheBrowser();

    await waitFor(() => expect(screen.getByText('Error loading tags')).toBeInTheDocument());
  });
});
