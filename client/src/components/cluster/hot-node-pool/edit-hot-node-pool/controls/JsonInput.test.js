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
import {render, screen, change, fn} from '@test';
import JsonInput from './JsonInput';

test('renders the label text verbatim, including the colon', () => {
  render(<JsonInput label="AMI Configuration:" value="{}" onChange={fn()} />);
  expect(screen.getByText('AMI Configuration:')).toBeInTheDocument();
});

test('renders a textarea carrying the value', () => {
  render(<JsonInput label="AMI Configuration:" value={'{\n  "ami": "ami-1"\n}'} onChange={fn()} />);
  expect(screen.getByRole('textbox').tagName).toBe('TEXTAREA');
  expect(screen.getByRole('textbox')).toHaveValue('{\n  "ami": "ami-1"\n}');
});

// The text is reported as typed: malformed JSON reaches the caller, which is what lets
// the error be shown without throwing the draft away.
test('onChange receives the raw text, malformed JSON included', async () => {
  const onChange = fn();
  render(<JsonInput label="AMI Configuration:" value="" onChange={onChange} />);

  await change(screen.getByRole('textbox'), '{"ami":');

  expect(onChange).toHaveBeenLastCalledWith('{"ami":');
});

test('an emptied textarea is normalized to undefined', async () => {
  const onChange = fn();
  render(<JsonInput label="AMI Configuration:" value="{}" onChange={onChange} />);

  await change(screen.getByRole('textbox'), '');

  expect(onChange).toHaveBeenLastCalledWith(undefined);
});

test('disabled disables the textarea', () => {
  render(<JsonInput label="AMI Configuration:" value="{}" onChange={fn()} disabled />);
  expect(screen.getByRole('textbox')).toBeDisabled();
});

test('the error row shows only when both error and touched are truthy', () => {
  const props = {label: 'AMI Configuration:', value: '{', onChange: fn()};
  const {rerender} = render(<JsonInput {...props} error="Invalid JSON" touched={false} />);
  expect(screen.queryByText('Invalid JSON')).not.toBeInTheDocument();

  rerender(<JsonInput {...props} error={undefined} touched />);
  expect(screen.queryByText('Invalid JSON')).not.toBeInTheDocument();

  rerender(<JsonInput {...props} error="Invalid JSON" touched />);
  expect(screen.getByText('Invalid JSON')).toBeInTheDocument();
});

test('rows sets the minimum height, and defaults to 5', () => {
  const {rerender} = render(<JsonInput label="AMI Configuration:" onChange={fn()} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '5');

  rerender(<JsonInput label="AMI Configuration:" onChange={fn()} rows={2} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '2');
});

test('a value shorter than rows keeps the minimum height', () => {
  render(<JsonInput label="AMI Configuration:" value={'{\n  "ami": "ami-1"\n}'} onChange={fn()} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '5');
});

test('a taller value grows the textarea to its line count', () => {
  const value = JSON.stringify({a: 1, b: 2, c: 3, d: 4, e: 5}, null, 2);
  render(<JsonInput label="Launch configuration:" value={value} onChange={fn()} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '7');
});

test('the height stops growing at 20 rows', () => {
  const value = new Array(50).fill('"line"').join('\n');
  render(<JsonInput label="Launch configuration:" value={value} onChange={fn()} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '20');
});

// Lines, not wrapped text: a stored configuration always arrives pretty-printed, and only
// minified JSON a user pastes themselves is affected.
test('a single long line keeps the minimum height', () => {
  const value = `{${new Array(40).fill('"key": "value"').join(', ')}}`;
  render(<JsonInput label="Launch configuration:" value={value} onChange={fn()} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '5');
});

test('a changed value grows the textarea', () => {
  const props = {label: 'Launch configuration:', value: '{}', onChange: fn()};
  const {rerender} = render(<JsonInput {...props} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '5');

  rerender(<JsonInput {...props} value={'{\n"a":1,\n"b":2,\n"c":3,\n"d":4\n}'} />);
  expect(screen.getByRole('textbox')).toHaveAttribute('rows', '6');
});

test('shows a hint when given', () => {
  render(<JsonInput label="AMI Configuration:" onChange={fn()} hint="Explains the field" />);
  expect(document.querySelector('.anticon-question-circle')).not.toBeNull();
});
