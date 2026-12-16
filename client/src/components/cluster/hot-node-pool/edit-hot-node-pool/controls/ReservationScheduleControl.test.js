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
import moment from 'moment-timezone';
import {render, screen, within, change, click, hover, fn} from '@test';
import ReservationScheduleControl from './ReservationScheduleControl';
import {MODE_FUTURE_DATED, MODE_ML_BLOCK} from '../constants';

// The label span's closest `div` is the `formRow` div holding both the label and its control.
function row (labelText) {
  return screen.getByText(labelText).closest('div');
}

test('renders the three date/duration labels', () => {
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.getByText('Search from:')).toBeInTheDocument();
  expect(screen.getByText('Search until:')).toBeInTheDocument();
  expect(screen.getByText('Duration (days):')).toBeInTheDocument();
});

test('Search from and Search until show their own values independently, as a day', () => {
  render(
    <ReservationScheduleControl
      start="2026-01-01"
      end="2026-02-01"
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(
    within(row('Search from:')).getByRole('textbox').value
  ).toBe('2026-01-01');
  expect(
    within(row('Search until:')).getByRole('textbox').value
  ).toBe('2026-02-01');
});

test('a value carrying a time (an existing reservation\'s granted window) still ' +
  'renders as a day only, and offers no time to pick', () => {
  render(
    <ReservationScheduleControl
      start="2026-01-01 10:00:00.000"
      end="2026-02-01 18:30:00.000"
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(
    within(row('Search from:')).getByRole('textbox').value
  ).toBe('2026-01-01');
  expect(
    within(row('Search until:')).getByRole('textbox').value
  ).toBe('2026-02-01');
});

// The harness pins the zone to UTC, where a true instant and the viewer's day coincide,
// so these set a real offset.
describe('a true-instant echo (an unscheduled reservation\'s requested window)', () => {
  afterEach(() => {
    moment.tz.setDefault('UTC');
  });

  test('renders the viewer\'s own local day, not the UTC literal one', () => {
    moment.tz.setDefault('Asia/Tokyo');
    render(
      <ReservationScheduleControl
        start="2026-12-25 20:00:00.000"
        end="2026-12-26 20:00:00.000"
        durationDays={undefined}
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(
      within(row('Search from:')).getByRole('textbox').value
    ).toBe('2026-12-26');
    expect(
      within(row('Search until:')).getByRole('textbox').value
    ).toBe('2026-12-27');
  });
});

test('disabled disables all three inputs', () => {
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      disabled
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );

  expect(within(row('Search from:')).getByRole('textbox')).toBeDisabled();
  expect(within(row('Search until:')).getByRole('textbox')).toBeDisabled();
  expect(within(row('Duration (days):')).getByRole('textbox')).toBeDisabled();
});

test('startError and endError each show only when touched, independently', () => {
  const {rerender} = render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      startError="Start date is required"
      endError="End date is required"
      touched={false}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.queryByText('Start date is required')).not.toBeInTheDocument();
  expect(screen.queryByText('End date is required')).not.toBeInTheDocument();

  rerender(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      endError="End date is required"
      touched
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.getByText('End date is required')).toBeInTheDocument();
  expect(screen.queryByText('Start date is required')).not.toBeInTheDocument();

  rerender(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      startError="Start date is required"
      endError="End date is required"
      touched
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.getByText('Start date is required')).toBeInTheDocument();
  expect(screen.getByText('End date is required')).toBeInTheDocument();
});

test('changing Duration calls onChangeDuration', async () => {
  const onChangeDuration = fn();
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={onChangeDuration}
    />
  );

  const durationInput = within(row('Duration (days):')).getByRole('textbox');
  await change(durationInput, '30');

  expect(onChangeDuration).toHaveBeenCalledWith(30);
});

test('the Search from picker shows a day in ML Block mode too, and Search until is absent', () => {
  render(
    <ReservationScheduleControl
      mode={MODE_ML_BLOCK}
      start="2026-01-01"
      end="2026-02-01"
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(
    within(row('Search from:')).getByRole('textbox').value
  ).toBe('2026-01-01');
  expect(screen.queryByText('Search until:')).not.toBeInTheDocument();
});

test('Search until renders for future dated, and not for ML Block', () => {
  const {rerender} = render(
    <ReservationScheduleControl
      mode={MODE_FUTURE_DATED}
      start={undefined}
      end={undefined}
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.getByText('Search until:')).toBeInTheDocument();

  rerender(
    <ReservationScheduleControl
      mode={MODE_ML_BLOCK}
      start={undefined}
      end={undefined}
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.queryByText('Search until:')).not.toBeInTheDocument();
});

test('the Search until error row is absent in ML Block mode, even when touched and set', () => {
  render(
    <ReservationScheduleControl
      mode={MODE_ML_BLOCK}
      start={undefined}
      end={undefined}
      durationDays={undefined}
      endError="End date is required"
      touched
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.queryByText('End date is required')).not.toBeInTheDocument();
});

test('the duration minimum is 14 in future-dated mode and 1 in ML Block mode', () => {
  const {rerender} = render(
    <ReservationScheduleControl
      mode={MODE_FUTURE_DATED}
      start={undefined}
      end={undefined}
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(
    within(row('Duration (days):')).getByRole('textbox')
  ).toHaveAttribute('min', '14');

  rerender(
    <ReservationScheduleControl
      mode={MODE_ML_BLOCK}
      start={undefined}
      end={undefined}
      durationDays={undefined}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(
    within(row('Duration (days):')).getByRole('textbox')
  ).toHaveAttribute('min', '1');
});

describe('disabledStartDate and disabledEndDate', () => {
  test('with no predicate given, the Search from calendar disables nothing', async () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    await click(within(row('Search from:')).getByRole('textbox'));
    expect(document.querySelectorAll('.ant-calendar-disabled-cell').length).toBe(0);
  });

  test('disabledStartDate\'s own day cells carry antd\'s disabled-cell class', async () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        disabledStartDate={() => true}
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    await click(within(row('Search from:')).getByRole('textbox'));
    expect(document.querySelectorAll('.ant-calendar-disabled-cell').length).toBeGreaterThan(0);
  });

  test('disabledEndDate\'s own day cells carry antd\'s disabled-cell class, future dated',
    async () => {
      render(
        <ReservationScheduleControl
          mode={MODE_FUTURE_DATED}
          start={undefined}
          end={undefined}
          durationDays={undefined}
          disabledEndDate={() => true}
          onChangeStart={fn()}
          onChangeEnd={fn()}
          onChangeDuration={fn()}
        />
      );
      await click(within(row('Search until:')).getByRole('textbox'));
      expect(document.querySelectorAll('.ant-calendar-disabled-cell').length).toBeGreaterThan(0);
    });
});

test('a node durationError renders in the field\'s own error row, before children', () => {
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={16}
      durationError={<span>Rule text<a>Set it to 14</a></span>}
      touched
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    >
      <div>Candidates placeholder</div>
    </ReservationScheduleControl>
  );
  const durationLabel = screen.getByText('Duration (days):');
  const link = screen.getByText('Set it to 14');
  const child = screen.getByText('Candidates placeholder');
  expect(screen.getByText('Rule text')).toBeInTheDocument();
  expect(
    durationLabel.compareDocumentPosition(link) & Node.DOCUMENT_POSITION_FOLLOWING
  ).toBeTruthy();
  expect(
    link.compareDocumentPosition(child) & Node.DOCUMENT_POSITION_FOLLOWING
  ).toBeTruthy();
});

test('an untouched duration field renders no error row', () => {
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={16}
      durationError={<span>Rule text</span>}
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  expect(screen.queryByText('Rule text')).not.toBeInTheDocument();
});

test('children render between the Duration (days) row and the status notice', () => {
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      reservationStatus="ACTIVE"
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    >
      <div>Candidates placeholder</div>
    </ReservationScheduleControl>
  );
  const durationLabel = screen.getByText('Duration (days):');
  const child = screen.getByText('Candidates placeholder');
  const notice = screen.getByText('This reservation is active.');
  expect(
    durationLabel.compareDocumentPosition(child) & Node.DOCUMENT_POSITION_FOLLOWING
  ).toBeTruthy();
  expect(
    child.compareDocumentPosition(notice) & Node.DOCUMENT_POSITION_FOLLOWING
  ).toBeTruthy();
});

// "Search until" is never driven through the UI here: under antd 2.13.14 and React 15, a
// `change` on its textbox never reaches `onChangeEnd`, blur or no blur.

describe('the reservation status notice', () => {
  test('no reservationStatus renders no alert at all', () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(document.querySelector('.ant-alert')).not.toBeInTheDocument();
  });

  test('REQUIRED_APPROVE shows the approval sentence', () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        reservationStatus="REQUIRED_APPROVE"
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(
      screen.getByText('This reservation is waiting for an administrator\'s approval.')
    ).toBeInTheDocument();
  });

  test('the client-only PENDING fallback shows the "waiting to be scheduled" sentence', () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        reservationStatus="PENDING"
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(screen.getByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).toBeInTheDocument();
  });

  test('SCHEDULED shows its own sentence, not the "waiting to be scheduled" one', () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        reservationStatus="SCHEDULED"
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(screen.getByText(
      'This reservation is scheduled. Its granted window is not available here yet.'
    )).toBeInTheDocument();
    expect(screen.queryByText(
      'This pool is waiting to be scheduled by the capacity reservation service.'
    )).not.toBeInTheDocument();
  });

  // Rule 6 exception: antd 2 carries an alert's severity as a class, with no accessible
  // attribute at this version.
  test('CANCELLED shows the cancelled sentence at warning severity', () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        reservationStatus="CANCELLED"
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(screen.getByText('This reservation was cancelled.')).toBeInTheDocument();
    expect(document.querySelector('.ant-alert-warning')).toBeInTheDocument();
  });

  // Same antd 2 gap: severity is a class, not an accessible attribute.
  test('FAILED shows the failed sentence at error severity', () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        reservationStatus="FAILED"
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(screen.getByText('This reservation failed.')).toBeInTheDocument();
    expect(document.querySelector('.ant-alert-error')).toBeInTheDocument();
  });

  test('an unknown status falls back to the humanised sentence', () => {
    render(
      <ReservationScheduleControl
        start={undefined}
        end={undefined}
        durationDays={undefined}
        reservationStatus="SOME_NEW_STATUS"
        onChangeStart={fn()}
        onChangeEnd={fn()}
        onChangeDuration={fn()}
      />
    );
    expect(screen.getByText('Reservation status: Some new status.')).toBeInTheDocument();
  });
});

test('each of the three rows renders a hint trigger', () => {
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      startHint="Explains Search from"
      endHint="Explains Search until"
      durationHint="Explains Duration"
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );
  // antd's Icon exposes no role, so this class is the only selector for a hint trigger.
  const triggers = document.querySelectorAll('.anticon-question-circle');
  expect(triggers.length).toBe(3);
});

test('hovering each row\'s hint trigger shows its own content', async () => {
  render(
    <ReservationScheduleControl
      start={undefined}
      end={undefined}
      durationDays={undefined}
      startHint="Explains Search from"
      endHint="Explains Search until"
      durationHint="Explains Duration"
      onChangeStart={fn()}
      onChangeEnd={fn()}
      onChangeDuration={fn()}
    />
  );

  const [startTrigger, endTrigger, durationTrigger] = Array.from(
    document.querySelectorAll('.anticon-question-circle')
  );

  await hover(startTrigger);
  expect(await screen.findByText('Explains Search from')).toBeInTheDocument();

  await hover(endTrigger);
  expect(await screen.findByText('Explains Search until')).toBeInTheDocument();

  await hover(durationTrigger);
  expect(await screen.findByText('Explains Duration')).toBeInTheDocument();
});
