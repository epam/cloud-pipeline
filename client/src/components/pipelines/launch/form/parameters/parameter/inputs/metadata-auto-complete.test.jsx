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
import {render, screen, change} from '@test';
import MetadataAutoComplete from './metadata-auto-complete.jsx';

// SampleSet.Samples is a link field to Sample: completing a path through it
// ("this.Samples.<field>") has to offer Sample's own fields, one level past the trigger - the case
// handleSearch's own
// top-level regex used to swallow by being anchored at the end ($), matching only the bare "this."/
// "project." trigger and never a longer, in-progress path, so the real lookup a few lines below it
// never ran for one (SamplesMetadataTest's EPMCMBIBPC-1624, PR #4973).
// The fields are shaped as the API sends them (EntityTypeField): a link field's `type` is the name
// of the class it points to, never its id ("membership:Samples:Sample:ID" in the e2e CSV).
const sampleSet = {
  metadataClass: {id: 1, name: 'SampleSet'},
  fields: [
    {name: 'Samples', type: 'Sample', reference: false, multiValue: true},
    {name: 'Name', type: 'string', reference: false, multiValue: false}
  ]
};
const sample = {
  metadataClass: {id: 2, name: 'Sample'},
  fields: [
    {name: 'R1_Fastq', type: 'Path'},
    {name: 'R2_Fastq', type: 'Path'},
    {name: 'SampleName', type: 'string'}
  ]
};

// MetadataAutoComplete only re-runs its lookup on a `value` prop change (componentDidUpdate), and
// antd's combobox Select only opens its option list once it has seen a real input event - a fixed
// `value` prop with no onChange loop behind it does neither. This harness supplies the one field
// does: it echoes `onChange` back as the next `value`, exactly as LaunchPipelineForm does.
class Harness extends React.Component {
  state = {value: this.props.value};

  handleChange = (value) => this.setState({value});

  render () {
    return (
      <MetadataAutoComplete
        rootEntityId="1"
        currentMetadataEntity={[sampleSet, sample]}
        {...this.props}
        value={this.state.value}
        onChange={this.handleChange}
      />
    );
  }
}

// Types `value` into the field as a whole: the component only cares about the final string, not the
// keystrokes that built it (rule 7: always await after the interaction that drives it).
async function typeInto (value) {
  render(<Harness value="" />);
  const input = screen.getByRole('textbox');
  await change(input, value);
  return input;
}

test('offers the root entity\'s own fields for the bare trigger', async () => {
  await typeInto('this.');

  expect(screen.getByText('Samples')).toBeInTheDocument();
  expect(screen.getByText('Name')).toBeInTheDocument();
});

test('offers the linked entity\'s own fields, one level past the trigger', async () => {
  await typeInto('this.Samples.');

  expect(screen.getByText('R1_Fastq')).toBeInTheDocument();
  expect(screen.getByText('R2_Fastq')).toBeInTheDocument();
  expect(screen.getByText('SampleName')).toBeInTheDocument();
});

test('narrows the one-level-past-the-trigger fields by what follows the last dot', async () => {
  await typeInto('this.Samples.R1');

  expect(screen.getByText('R1_Fastq')).toBeInTheDocument();
  expect(screen.queryByText('SampleName')).not.toBeInTheDocument();
});

test('offers nothing once the path runs through a field that is not a link', async () => {
  await typeInto('this.Name.');

  expect(screen.queryByText('R1_Fastq')).not.toBeInTheDocument();
  expect(screen.queryByText('SampleName')).not.toBeInTheDocument();
});

// LaunchPipelineForm passes currentProjectMetadata={null} until the project of the
// configuration has loaded. A saved "project.<key>" value mounts straight into handleSearch's
// project branch, and Object.keys(null) there threw from componentDidMount
// (SamplesMetadataTest's EPMCMBIBPC-1595/1624: the throw aborted React's mount queue, so the
// inputs mounted after it never got their change listeners).
test('mounts with a saved project value before the project metadata has loaded', () => {
  expect(() => render(
    <Harness value="project.GRCh38_BWA" currentProjectMetadata={null} />
  )).not.toThrow();
  expect(screen.getByRole('textbox')).toBeInTheDocument();
});

test('offers the project metadata keys once it has loaded', async () => {
  render(<Harness value="" currentProjectMetadata={{GRCh38_BWA: {}, Exome_Panel: {}}} />);
  await change(screen.getByRole('textbox'), 'project.');

  expect(screen.getByText('GRCh38_BWA')).toBeInTheDocument();
  expect(screen.getByText('Exome_Panel')).toBeInTheDocument();
});
