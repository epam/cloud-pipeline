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
import {Form, Select} from 'antd';
import {render, screen, click, waitFor} from '@test';
import createFieldValueHold from './field-value-hold';

describe('createFieldValueHold', () => {
  it('passes a value through unless held', () => {
    const hold = createFieldValueHold(() => 'stored');
    expect(hold.getValueFromEvent('new')).toBe('new');
  });

  it('returns the stored value once per hold', () => {
    const hold = createFieldValueHold(() => 'stored');
    expect(hold.hold(true)).toBe(true);
    expect(hold.getValueFromEvent('new')).toBe('stored');
    expect(hold.getValueFromEvent('new')).toBe('new');
  });

  it('does not hold when told not to', () => {
    const hold = createFieldValueHold(() => 'stored');
    expect(hold.hold(false)).toBe(false);
    expect(hold.getValueFromEvent('new')).toBe('new');
  });
});

describe('createFieldValueHold on an antd form', () => {
  let form;

  class TypeForm extends React.Component {
    hold = createFieldValueHold(() => this.props.form.getFieldValue('type'));

    render () {
      form = this.props.form;
      const {getFieldDecorator, getFieldValue} = this.props.form;
      return (
        <div>
          {getFieldDecorator('type', {
            initialValue: 'a',
            getValueFromEvent: this.hold.getValueFromEvent
          })(
            <Select onChange={(value) => this.hold.hold(value === 'pool:1')}>
              <Select.Option value="a">Type A</Select.Option>
              <Select.Option value="b">Type B</Select.Option>
              <Select.Option value="pool:1">Pool 1</Select.Option>
            </Select>
          )}
          <span data-testid="stored">{getFieldValue('type')}</span>
        </div>
      );
    }
  }

  const WrappedTypeForm = Form.create()(TypeForm);

  async function pick (container, label) {
    await click(container.querySelector('.ant-select-selection'));
    const options = screen.getAllByText(label);
    await click(options[options.length - 1]);
  }

  function shown (container) {
    return container.querySelector('.ant-select-selection-selected-value').textContent;
  }

  it('keeps and shows the stored value for a held change', async () => {
    const {container} = render(<WrappedTypeForm />);
    await pick(container, 'Pool 1');
    expect(screen.getByTestId('stored').textContent).toBe('a');
    expect(shown(container)).toBe('Type A');
  });

  it('stores a change that is not held', async () => {
    const {container} = render(<WrappedTypeForm />);
    await pick(container, 'Type B');
    expect(screen.getByTestId('stored').textContent).toBe('b');
  });

  it('stores a held value once it is set by the form', async () => {
    const {container} = render(<WrappedTypeForm />);
    await pick(container, 'Pool 1');
    form.setFieldsValue({type: 'pool:1'});
    await waitFor(() => expect(screen.getByTestId('stored').textContent).toBe('pool:1'));
  });
});
