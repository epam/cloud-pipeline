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

import React from 'react';
import {click, flushPromises, renderWithStores, screen, stubApi} from '@test';
import EstimatedDiskSizeWarning from './estimated-disk-size-warning';

const GB = 1024 ** 3;

const warning = (props) => (
  <EstimatedDiskSizeWarning
    hddSize={20}
    nodeCount={0}
    parameters={{input: {type: 'input', value: 's3://bucket/data'}}}
    onDiskSizeChanged={() => {}}
    {...props}
  />
);

beforeEach(() => {
  stubApi({
    '/datastorage/path/size': [{path: 's3://bucket/data', completed: true, size: 100 * GB}]
  });
});

describe('EstimatedDiskSizeWarning', () => {
  it('offers the suggested disk size, and sets it on click', async () => {
    const onDiskSizeChanged = jest.fn();
    renderWithStores(warning({onDiskSizeChanged}));
    await flushPromises();

    await click(screen.getByText(/^Set suggested disk size/));

    expect(onDiskSizeChanged).toHaveBeenCalledWith(300);
    expect(screen.getByText(/The disk size is set to 300 Gb/)).toBeInTheDocument();
  });

  it('only warns, with no offer, when the disk cannot be resized', async () => {
    renderWithStores(warning({resizable: false}));
    await flushPromises();

    expect(screen.getByText(/This may cause run to fail/)).toBeInTheDocument();
    expect(screen.queryByText(/^Set suggested disk size/)).toBeNull();
    expect(screen.queryByText(/Do you want to use/)).toBeNull();
  });

  it('drops an accepted suggestion once the disk cannot be resized', async () => {
    const {rerender} = renderWithStores(warning());
    await flushPromises();
    await click(screen.getByText(/^Set suggested disk size/));

    rerender(warning({resizable: false, hddSize: 50}));
    await flushPromises();

    expect(screen.queryByText(/The disk size is set to/)).toBeNull();
    expect(screen.getByText(/This may cause run to fail/)).toBeInTheDocument();
  });
});
