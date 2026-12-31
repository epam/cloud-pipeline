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

import moment from 'moment-timezone';
import {setSystemTime, useFakeTimers, useRealTimers} from '@test';
import {
  displayDurationMs,
  displayRelativeTime,
  displaySyncType,
  getIndexStatus,
  getIndexStatusDescription,
  getIndexStatusLine,
  getStorageDuration
} from './statuses';

afterEach(() => {
  useRealTimers();
});

test('getIndexStatus describes the known statuses and falls back for an unknown one', () => {
  expect(getIndexStatus('UP_TO_DATE'))
    .toEqual(expect.objectContaining({label: 'Indexed', tag: 'success'}));
  expect(getIndexStatus('FAILED').tag).toBe('critical');
  expect(getIndexStatus('SOMETHING_NEW')).toEqual({label: 'SOMETHING_NEW', tag: 'disabled'});
  expect(getIndexStatus(undefined).label).toBe('Unknown');
});

test('displayRelativeTime shows how long ago a UTC date was', () => {
  useFakeTimers();
  setSystemTime(new Date('2026-12-10T12:00:00Z'));

  expect(displayRelativeTime('2026-12-10T09:00:00Z')).toBe('3 hours ago');
  expect(displayRelativeTime('2026-12-10T12:01:00Z')).toBe('a few seconds ago');
  expect(displayRelativeTime(undefined)).toBe('');
});

test('displayDurationMs shows a duration in milliseconds in words', () => {
  expect(displayDurationMs(3723000)).toBe('1 hour');
  expect(displayDurationMs(42000)).toBe('42 seconds');
  expect(displayDurationMs(null)).toBe('');
});

test('displaySyncType names the sync types in words', () => {
  expect(displaySyncType('PIPELINE_RUN')).toBe('Runs');
  expect(displaySyncType('NFS_FILE_OBSERVER')).toBe('NFS file events');
  expect(displaySyncType('NEW_TYPE')).toBe('NEW_TYPE');
});

test('getIndexStatusLine shows each status in one line, colored for a problem only', () => {
  useFakeTimers();
  setSystemTime(new Date('2026-12-10T12:00:00Z'));
  const success = '2026-12-10T09:00:00Z';
  const finished = '2026-12-10T11:55:00Z';
  const line = (displayStatus, times = {}) => getIndexStatusLine({displayStatus, ...times});

  expect(line('UP_TO_DATE', {lastSuccess: success}))
    .toEqual({text: 'Indexed 3 hours ago'});
  expect(line('UP_TO_DATE')).toEqual({text: 'Indexed'});
  expect(line('OUTDATED', {lastSuccess: success}))
    .toEqual({text: 'Indexed 3 hours ago', className: 'cp-warning'});
  expect(line('INDEXING', {lastSuccess: success}))
    .toEqual({text: 'Indexing now (last indexed 3 hours ago)'});
  expect(line('INDEXING')).toEqual({text: 'Indexing now'});
  expect(line('FAILED', {lastSuccess: success, lastFinished: finished}))
    .toEqual({text: 'Indexing failed 5 minutes ago', className: 'cp-error'});
  expect(line('NEVER_INDEXED')).toEqual({text: 'Not indexed yet', className: 'cp-warning'});
  expect(line('INCREMENTAL', {lastSuccess: success, lastUpdate: finished}))
    .toEqual({text: 'Updated by events 5 minutes ago'});
  expect(line('INCREMENTAL', {lastSuccess: success}))
    .toEqual({text: 'Updated by events 3 hours ago'});
  expect(line('EXCLUDED')).toEqual({text: 'Excluded from search'});
  expect(line('SERVICE_DOWN')).toEqual({text: 'Search service is down', className: 'cp-error'});
  expect(line('NO_SERVICE')).toBeUndefined();
  expect(line('SOMETHING_NEW')).toEqual({text: 'SOMETHING_NEW'});
});

test('getIndexStatusDescription tells when no successful indexing is recorded', () => {
  expect(getIndexStatusDescription({displayStatus: 'FAILED'}))
    .toBe('The indexing of the storage failed, and no successful indexing is recorded for it yet.');
  expect(getIndexStatusDescription({displayStatus: 'FAILED', lastSuccess: '2026-12-10T09:00:00Z'}))
    .toBe(getIndexStatus('FAILED').description);
  expect(getIndexStatusDescription({displayStatus: 'UP_TO_DATE'}))
    .toBe(getIndexStatus('UP_TO_DATE').description);
  expect(getIndexStatusDescription(undefined)).toBeUndefined();
});

test('getStorageDuration shows how long an indexing has been running, and the previous one',
  () => {
    useFakeTimers();
    setSystemTime(new Date('2026-12-10T12:00:00Z'));

    const duration = getStorageDuration({
      displayStatus: 'INDEXING',
      lastStarted: '2026-12-10T08:00:00Z',
      durationMs: 248000
    });

    expect(duration.text).toBe('running for 4 hours');
    expect(duration.tooltip).toMatch(/^Started .+\. The previous indexing took 4 minutes\.$/);
  });

test('getStorageDuration of a first indexing has no previous duration', () => {
  useFakeTimers();
  setSystemTime(new Date('2026-12-10T12:00:00Z'));

  const duration = getStorageDuration({
    displayStatus: 'INDEXING',
    lastStarted: '2026-12-10T11:59:18Z'
  });

  expect(duration.text).toBe('running for 42 seconds');
  expect(duration.tooltip).toMatch(/^Started .+\.$/);
});

test('getStorageDuration of a start ahead of the browser clock is not negative', () => {
  useFakeTimers();
  setSystemTime(new Date('2026-12-10T12:00:00Z'));

  const duration = getStorageDuration({
    displayStatus: 'INDEXING',
    lastStarted: '2026-12-10T12:01:00Z'
  });

  expect(duration.text).toBe(`running for ${displayDurationMs(0)}`);
});

test('getStorageDuration shows the last duration of a storage that is not being indexed', () => {
  const lastStarted = '2026-12-10T08:00:00Z';
  expect(getStorageDuration({displayStatus: 'FAILED', lastStarted, durationMs: 248000}))
    .toEqual({text: '4 minutes'});
  expect(getStorageDuration({displayStatus: 'UP_TO_DATE', durationMs: 42000}))
    .toEqual({text: '42 seconds'});
  // an indexing with no start recorded keeps the last duration
  expect(getStorageDuration({displayStatus: 'INDEXING', durationMs: 42000}))
    .toEqual({text: '42 seconds'});
  expect(getStorageDuration(undefined)).toEqual({text: ''});
});

test('getStorageDuration reads the start the API sends, with no zone, as UTC', () => {
  useFakeTimers();
  setSystemTime(new Date('2026-12-10T12:00:00Z'));
  // a browser that is not in UTC: read as local time, the start would be ahead of the clock
  const testTimezone = moment.defaultZone && moment.defaultZone.name;
  moment.tz.setDefault('America/New_York');
  try {
    expect(getStorageDuration({displayStatus: 'INDEXING', lastStarted: '2026-12-10T08:00:00'}).text)
      .toBe('running for 4 hours');
  } finally {
    moment.tz.setDefault(testTimezone);
  }
});
