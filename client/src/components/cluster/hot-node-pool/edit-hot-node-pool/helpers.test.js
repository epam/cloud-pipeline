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

import moment from 'moment-timezone';
import {useFakeTimers, useRealTimers, setSystemTime} from '@test';
import {
  arraysAreEqual,
  getValidationErrors,
  isModified,
  buildPoolPayload,
  buildSchedulePayload,
  buildCapacityReservationRequest,
  buildRunOwnerFilter,
  getCapacityReservationStatus,
  getReservationDisplayInstanceCount,
  humanizeReservationStatus,
  needsForceToDeletePool,
  formatJson,
  parseJsonObject,
  getCompleteMlBlockCandidates,
  getAllowedMlBlockInstanceTypes,
  isMlBlockInstanceTypeAllowed,
  buildCapacityBlockOfferingRequest,
  canSearchCapacityBlockOfferings,
  getOfferingsForCandidate,
  getAllMlBlockOfferings,
  offeringBelongsToCandidate,
  getSelectedOffering,
  formatCapacityBlockInstanceType,
  formatCloudCommitmentDate,
  sortByCoreCount,
  sortByInstanceTypeName,
  isCommitmentStartDayAllowed,
  isCommitmentEndDayAllowed,
  getReservationMinNodeCount,
  isValidMlBlockDurationDays,
  getMlBlockDurationSuggestions,
  getMlBlockDurationError
} from './helpers';
import {
  COMMITMENT_DATE_TIME_FORMAT,
  COMMITMENT_DATE_ONLY_FORMAT,
  RESERVATION_STATUS_PENDING,
  RESERVATION_STATUS_APPROVED,
  MODE_FUTURE_DATED,
  MODE_ML_BLOCK
} from './constants';

const validSchedule = {from: 'MONDAY', fromTime: '09:00:00', to: 'FRIDAY', toTime: '18:00:00'};
const invalidSchedule = {from: 'MONDAY', fromTime: '09:00:00', to: undefined, toTime: undefined};

function baseValues (overrides = {}) {
  return {
    disk: 50,
    instanceType: 'm5.xlarge',
    dockerImages: [{id: 1, image: 'library/image:1', removed: false}],
    schedule: [],
    count: 1,
    name: 'pool',
    region: 1,
    filters: undefined,
    autoscaled: false,
    minSize: undefined,
    maxSize: undefined,
    scaleDownThreshold: undefined,
    scaleUpThreshold: undefined,
    scaleStep: undefined,
    labels: [],
    commitmentEnd: undefined,
    ...overrides
  };
}

// The backend's lead-time and duration rules are relative to "now", so fixtures use offsets.
const fmt = (m) => m.format(COMMITMENT_DATE_TIME_FORMAT);
const inDays = (days) => moment().add(days, 'days').format(COMMITMENT_DATE_ONLY_FORMAT);
const futureDatedValues = (overrides = {}) => baseValues({
  mode: 'FUTURE_DATED',
  poolType: 'STANDARD',
  count: 1,
  commitmentStart: inDays(30),
  commitmentEnd: inDays(90),
  commitmentDurationDays: 14,
  ...overrides
});

const sampleOffering = (overrides = {}) => ({
  offeringId: 'offering-1',
  resourceType: 'INSTANCE',
  instanceType: 'p5.48xlarge',
  availabilityZone: 'us-east-1a',
  instanceCount: 4,
  startDate: fmt(moment().add(31, 'days')),
  endDate: fmt(moment().add(32, 'days')),
  capacityDurationHours: 24,
  upfrontFeeAmount: 1234.5,
  upfrontFeeCurrency: 'USD',
  tenancy: 'default',
  ...overrides
});

// Keyed by candidate id, the shape `index.js` holds.
const offeringsByCandidate = (id, offerings) => ({
  [id]: {offerings, pending: false, error: undefined, searched: true}
});

// A valid ML Block values object needs a selected offering, plus the instanceType and count
// it filled onto the form.
const mlBlockValues = (overrides = {}) => {
  const offering = sampleOffering();
  return baseValues({
    mode: 'ML_BLOCK',
    poolType: 'STANDARD',
    instanceType: offering.instanceType,
    count: offering.instanceCount,
    commitmentStart: inDays(1),
    commitmentDurationDays: 1,
    mlBlockCandidates: [{id: 1, instanceType: offering.instanceType, instanceCount: 4}],
    mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
    mlBlockOfferingId: offering.offeringId,
    ...overrides
  });
};

// A fixed instant, so a day offset always lands exactly on the fencepost under test.
const FIXED_NOW = '2026-11-20T15:00:00.000Z';
const dayAt = (offsetDays) => moment.utc(FIXED_NOW)
  .add(offsetDays, 'days')
  .format(COMMITMENT_DATE_ONLY_FORMAT);

describe('getCompleteMlBlockCandidates', () => {
  it('keeps a row with a type and a whole count of at least 1', () => {
    const candidates = [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 4}];
    expect(getCompleteMlBlockCandidates(candidates)).toEqual(candidates);
  });

  it.each([
    ['missing type', {id: 1, instanceType: undefined, instanceCount: 4}],
    ['missing count', {id: 1, instanceType: 'p5.48xlarge', instanceCount: undefined}],
    ['zero count', {id: 1, instanceType: 'p5.48xlarge', instanceCount: 0}],
    ['fractional count', {id: 1, instanceType: 'p5.48xlarge', instanceCount: 1.5}],
    ['count above 64', {id: 1, instanceType: 'p5.48xlarge', instanceCount: 65}]
  ])('drops an incomplete row (%s)', (name, candidate) => {
    expect(getCompleteMlBlockCandidates([candidate])).toEqual([]);
  });

  it('keeps a count of exactly 64, the most a capacity block holds', () => {
    const candidates = [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 64}];
    expect(getCompleteMlBlockCandidates(candidates)).toEqual(candidates);
  });

  it('accepts a count given as a numeric string', () => {
    const candidates = [{id: 1, instanceType: 'p5.48xlarge', instanceCount: '4'}];
    expect(getCompleteMlBlockCandidates(candidates)).toEqual(candidates);
  });

  it('is an empty array for undefined or empty input', () => {
    expect(getCompleteMlBlockCandidates(undefined)).toEqual([]);
    expect(getCompleteMlBlockCandidates([])).toEqual([]);
  });
});

describe('formatCloudCommitmentDate', () => {
  afterEach(() => {
    // Restores the harness's UTC pin, which the other tests here rely on.
    moment.tz.setDefault('UTC');
  });

  test('formats a UTC wall time unchanged while the viewer\'s zone is UTC', () => {
    expect(formatCloudCommitmentDate('2026-12-25 11:30:00.000', 'YYYY-MM-DD HH:mm'))
      .toBe('2026-12-25 11:30');
  });

  test('converts a UTC wall time to the viewer\'s local zone, not the UTC one', () => {
    moment.tz.setDefault('Asia/Tokyo');
    expect(formatCloudCommitmentDate('2026-12-25 11:30:00.000', 'YYYY-MM-DD HH:mm'))
      .toBe('2026-12-25 20:30');
  });

  test.each([undefined, null, ''])('is undefined for %p', (value) => {
    expect(formatCloudCommitmentDate(value, 'YYYY-MM-DD HH:mm')).toBeUndefined();
  });

  test('is undefined for an unparseable value', () => {
    expect(formatCloudCommitmentDate('not-a-date', 'YYYY-MM-DD HH:mm')).toBeUndefined();
  });
});

describe('buildCapacityBlockOfferingRequest', () => {
  function values (overrides = {}) {
    return {
      region: 2,
      commitmentStart: inDays(1),
      commitmentDurationDays: 1,
      mlBlockCandidates: [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 4}],
      ...overrides
    };
  }

  it('sends regionId as a number and the fixed resourceType', () => {
    const request = buildCapacityBlockOfferingRequest(values({region: '2'}));
    expect(request.regionId).toBe(2);
    expect(request.resourceType).toBe('INSTANCE');
  });

  it('sends only the complete candidates, with instanceCount as a number', () => {
    const request = buildCapacityBlockOfferingRequest(values({
      mlBlockCandidates: [
        {id: 1, instanceType: 'p5.48xlarge', instanceCount: '4'},
        {id: 2, instanceType: 'p4d.24xlarge', instanceCount: undefined}
      ]
    }));
    expect(request.candidates).toEqual([{instanceType: 'p5.48xlarge', instanceCount: 4}]);
  });

  it('converts the duration in days to hours', () => {
    const request = buildCapacityBlockOfferingRequest(values({commitmentDurationDays: 3}));
    expect(request.capacityDurationHours).toBe(72);
  });

  it('sends the chosen start day at its start of day', () => {
    const request = buildCapacityBlockOfferingRequest(values({commitmentStart: '2026-11-26'}));
    expect(request.startDateRange).toBe('2026-11-26 00:00:00.000');
  });

  // An end limit finds no extra capacity, so the request never carries one.
  it('never sends endDateRange, even when the values carry a commitmentEnd', () => {
    const request = buildCapacityBlockOfferingRequest(values({commitmentEnd: inDays(10)}));
    expect(Object.keys(request)).not.toContain('endDateRange');
  });

  // The harness pins the zone to UTC, where the viewer's day and its UTC instant coincide,
  // so this sets a real offset.
  describe('the picked day converts to its true UTC instant, not a literal UTC reading', () => {
    afterEach(() => {
      moment.tz.setDefault('UTC');
    });

    it('sends a viewer-at-UTC+3 day as that day\'s own UTC-shifted start', () => {
      moment.tz.setDefault('Etc/GMT-3');
      const request = buildCapacityBlockOfferingRequest(values({
        commitmentStart: '2026-12-21'
      }));
      expect(request.startDateRange).toBe('2026-12-20 21:00:00.000');
    });

    it('sends a viewer-at-UTC-8 day as that day\'s own UTC-shifted start', () => {
      moment.tz.setDefault('Etc/GMT+8');
      const request = buildCapacityBlockOfferingRequest(values({
        commitmentStart: '2026-12-21'
      }));
      expect(request.startDateRange).toBe('2026-12-21 08:00:00.000');
    });
  });
});

describe('buildCapacityReservationRequest sends the future-dated window as a true instant too',
  () => {
    afterEach(() => {
      moment.tz.setDefault('UTC');
    });

    it('converts a viewer-at-UTC+3 day the same way the offering search does', () => {
      moment.tz.setDefault('Etc/GMT-3');
      const request = buildCapacityReservationRequest(futureDatedValues({
        commitmentStart: '2026-12-21',
        commitmentEnd: '2026-12-21'
      }));
      expect(request.requestedStartDate).toBe('2026-12-20 21:00:00.000');
      expect(request.requestedEndDate).toBe('2026-12-21 20:59:59.999');
    });
  });

describe('canSearchCapacityBlockOfferings', () => {
  function values (overrides = {}) {
    return {
      region: 2,
      commitmentStart: inDays(1),
      commitmentDurationDays: 1,
      mlBlockCandidates: [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 4}],
      ...overrides
    };
  }

  it('is true for a region, a valid start date, a sufficient duration and a ' +
    'complete candidate', () => {
    expect(canSearchCapacityBlockOfferings(values())).toBe(true);
  });

  it('is false without a region', () => {
    expect(canSearchCapacityBlockOfferings(values({region: undefined}))).toBe(false);
  });

  it.each([undefined, 'not-a-date'])('is false with an invalid commitmentStart (%s)', (start) => {
    expect(canSearchCapacityBlockOfferings(values({commitmentStart: start}))).toBe(false);
  });

  it.each([0, 0.5])('is false when the duration is below the 1-day floor (%s)', (days) => {
    expect(canSearchCapacityBlockOfferings(values({commitmentDurationDays: days}))).toBe(false);
  });

  it('is false with no complete candidate', () => {
    expect(canSearchCapacityBlockOfferings(values({mlBlockCandidates: []}))).toBe(false);
  });

  // The form no longer carries a Search until field for ML Block; a leftover value in the
  // state must not affect whether a search is allowed.
  it.each([inDays(5), inDays(-5), 'not-a-date'])(
    'ignores commitmentEnd entirely (%s)',
    (commitmentEnd) => {
      expect(canSearchCapacityBlockOfferings(values({commitmentEnd}))).toBe(true);
    }
  );

  // The backend owns these limits and reports them on each candidate row.
  it.each([
    ['a 20-day duration', {commitmentDurationDays: 20}],
    ['a start 10 weeks away', {commitmentStart: inDays(70)}]
  ])('leaves %s to the backend', (_, overrides) => {
    expect(canSearchCapacityBlockOfferings(values(overrides))).toBe(true);
  });

  it('does not search a nodes count above 64, which AWS refuses', () => {
    expect(canSearchCapacityBlockOfferings(values({
      mlBlockCandidates: [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 100}]
    }))).toBe(false);
  });
});

describe('isMlBlockInstanceTypeAllowed', () => {
  const allowed = [{name: 'p5.48xlarge'}];

  it('matches a type on the list, case-insensitively', () => {
    expect(isMlBlockInstanceTypeAllowed('P5.48XLARGE', allowed)).toBe(true);
  });

  it('refuses a type missing from the list, and anything against no list', () => {
    expect(isMlBlockInstanceTypeAllowed('p4d.24xlarge', allowed)).toBe(false);
    expect(isMlBlockInstanceTypeAllowed('p5.48xlarge', undefined)).toBe(false);
  });
});

describe('getAllowedMlBlockInstanceTypes', () => {
  it('keeps only the catalogue entries on the allowed list', () => {
    const catalogue = [{instanceType: 'p5.48xlarge'}, {instanceType: 'p4d.24xlarge'}];
    expect(getAllowedMlBlockInstanceTypes(catalogue, [{name: 'p5.48xlarge'}]))
      .toEqual([{instanceType: 'p5.48xlarge'}]);
  });

  it('is empty for no catalogue', () => {
    expect(getAllowedMlBlockInstanceTypes(undefined, [{name: 'p5.48xlarge'}])).toEqual([]);
  });

  it('returns the catalogue whole while no allowed list has loaded', () => {
    const catalogue = [{instanceType: 'p5.48xlarge'}, {instanceType: 'p4d.24xlarge'}];
    expect(getAllowedMlBlockInstanceTypes(catalogue, undefined)).toEqual(catalogue);
  });
});

describe('getOfferingsForCandidate', () => {
  const offerings = [
    sampleOffering({offeringId: 'a', instanceType: 'p5.48xlarge'}),
    sampleOffering({offeringId: 'b', instanceType: 'P5.48XLARGE'}),
    sampleOffering({offeringId: 'c', instanceType: 'p4d.24xlarge'})
  ];

  it('matches an offering\'s instanceType to the candidate\'s, case-insensitively', () => {
    const matched = getOfferingsForCandidate(offerings, {instanceType: 'p5.48xlarge'});
    expect(matched.map(o => o.offeringId).sort()).toEqual(['a', 'b']);
  });

  it('is an empty array when nothing matches', () => {
    expect(getOfferingsForCandidate(offerings, {instanceType: 'm5.xlarge'})).toEqual([]);
  });

  it('is an empty array for a candidate with no instanceType', () => {
    expect(getOfferingsForCandidate(offerings, {instanceType: undefined})).toEqual([]);
  });

  it('is an empty array when there are no offerings to search', () => {
    expect(getOfferingsForCandidate(undefined, {instanceType: 'p5.48xlarge'})).toEqual([]);
  });
});

describe('getAllMlBlockOfferings', () => {
  it('flattens every candidate\'s own offerings into one list', () => {
    const a = sampleOffering({offeringId: 'a'});
    const b = sampleOffering({offeringId: 'b'});
    const map = {
      ...offeringsByCandidate(1, [a]),
      ...offeringsByCandidate(2, [b])
    };
    expect(getAllMlBlockOfferings(map).map(o => o.offeringId).sort()).toEqual(['a', 'b']);
  });

  it('is an empty array for an empty or missing map', () => {
    expect(getAllMlBlockOfferings({})).toEqual([]);
    expect(getAllMlBlockOfferings(undefined)).toEqual([]);
  });
});

describe('offeringBelongsToCandidate', () => {
  const offering = sampleOffering();
  const map = offeringsByCandidate(1, [offering]);

  it('is true when the offering id is among that candidate\'s own offerings', () => {
    expect(offeringBelongsToCandidate(map, 1, offering.offeringId)).toBe(true);
  });

  it('is false for a different candidate\'s id', () => {
    expect(offeringBelongsToCandidate(map, 2, offering.offeringId)).toBe(false);
  });

  it('is false with no offering id', () => {
    expect(offeringBelongsToCandidate(map, 1, undefined)).toBe(false);
  });

  it('is false for a candidate with no entry', () => {
    expect(offeringBelongsToCandidate({}, 1, offering.offeringId)).toBe(false);
  });
});

describe('getSelectedOffering', () => {
  const offering = sampleOffering();

  it('is undefined when nothing is selected', () => {
    expect(getSelectedOffering({
      mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
      mlBlockOfferingId: undefined
    })).toBeUndefined();
  });

  it('is undefined when the selected id is no longer in the list', () => {
    expect(getSelectedOffering({
      mlBlockOfferingsByCandidate: offeringsByCandidate(1, []),
      mlBlockOfferingId: offering.offeringId
    })).toBeUndefined();
  });

  it('returns the offering matching the selected id', () => {
    expect(getSelectedOffering({
      mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
      mlBlockOfferingId: offering.offeringId
    })).toEqual(offering);
  });

  it('finds the offering across every candidate\'s own entry, not only the first', () => {
    expect(getSelectedOffering({
      mlBlockOfferingsByCandidate: {
        ...offeringsByCandidate(1, []),
        ...offeringsByCandidate(2, [offering])
      },
      mlBlockOfferingId: offering.offeringId
    })).toEqual(offering);
  });
});

describe('sortByInstanceTypeName', () => {
  const nameOf = (i) => i.instanceType;
  const names = (items) => sortByInstanceTypeName(items, nameOf).map(nameOf);

  it('keeps a family together and in generation order', () => {
    expect(names([
      {instanceType: 'trn1.32xlarge'},
      {instanceType: 'p5en.48xlarge'},
      {instanceType: 'p4d.24xlarge'},
      {instanceType: 'p5.48xlarge'},
      {instanceType: 'p4de.24xlarge'},
      {instanceType: 'p5e.48xlarge'}
    ])).toEqual([
      'p4d.24xlarge',
      'p4de.24xlarge',
      'p5.48xlarge',
      'p5e.48xlarge',
      'p5en.48xlarge',
      'trn1.32xlarge'
    ]);
  });

  it('compares a size as a number, not as text', () => {
    expect(names([
      {instanceType: 'p5.12xlarge'},
      {instanceType: 'p5.2xlarge'},
      {instanceType: 'p5.48xlarge'}
    ])).toEqual(['p5.2xlarge', 'p5.12xlarge', 'p5.48xlarge']);
  });

  it('treats a missing name as empty rather than throwing', () => {
    expect(names([{instanceType: 'p5.48xlarge'}, {}])).toEqual([undefined, 'p5.48xlarge']);
  });

  it('does not mutate the array it is given', () => {
    const items = [{instanceType: 'p5.48xlarge'}, {instanceType: 'p4d.24xlarge'}];
    sortByInstanceTypeName(items, nameOf);
    expect(items.map(nameOf)).toEqual(['p5.48xlarge', 'p4d.24xlarge']);
  });
});

describe('sortByCoreCount', () => {
  const coresOf = (i) => i.cores;
  const nameOf = (i) => i.name;

  it('sorts ascending by core count', () => {
    const items = [{name: 'c', cores: 8}, {name: 'a', cores: 2}, {name: 'b', cores: 4}];
    expect(sortByCoreCount(items, coresOf, nameOf).map(nameOf)).toEqual(['a', 'b', 'c']);
  });

  it('breaks a tie in core count by name', () => {
    const items = [{name: 'b', cores: 4}, {name: 'a', cores: 4}];
    expect(sortByCoreCount(items, coresOf, nameOf).map(nameOf)).toEqual(['a', 'b']);
  });

  it('compares a tie-break name\'s size as a number, not character by character', () => {
    const items = [{name: 'm5.12xlarge', cores: 4}, {name: 'm5.2xlarge', cores: 4}];
    expect(sortByCoreCount(items, coresOf, nameOf).map(nameOf))
      .toEqual(['m5.2xlarge', 'm5.12xlarge']);
  });

  it('tie-breaks an item with no name, rather than throwing on it', () => {
    const items = [{name: 'a', cores: 4}, {cores: 4}];
    expect(sortByCoreCount(items, coresOf, nameOf).map(nameOf))
      .toEqual([undefined, 'a']);
  });

  it('puts an item with no positive core count last, ahead of nothing', () => {
    const items = [
      {name: 'b', cores: 4}, {name: 'zero', cores: 0}, {name: 'a', cores: 2},
      {name: 'missing', cores: undefined}
    ];
    expect(sortByCoreCount(items, coresOf, nameOf).map(nameOf)).toEqual([
      'a', 'b', 'missing', 'zero'
    ]);
  });

  it('does not mutate the array passed in', () => {
    const items = [{name: 'b', cores: 4}, {name: 'a', cores: 2}];
    const copy = items.slice();
    sortByCoreCount(items, coresOf, nameOf);
    expect(items).toEqual(copy);
  });
});

describe('formatCapacityBlockInstanceType', () => {
  it('renders the type, GPU, vCPU and memory (in GB) when every field is present', () => {
    expect(formatCapacityBlockInstanceType({
      instanceType: 'p5.48xlarge',
      vCPU: 192,
      memoryInMiB: 2097152,
      gpuCount: 8,
      gpuDeviceName: 'H100'
    })).toBe('p5.48xlarge, 8 x H100, 192 vCPU, 2048 GB');
  });

  it('keeps a fractional memory value instead of rounding it off', () => {
    expect(formatCapacityBlockInstanceType({
      instanceType: 'p5.48xlarge',
      memoryInMiB: 1180160
    })).toBe('p5.48xlarge, 1152.5 GB');
  });

  it('omits the GPU device name but keeps the count when the name is missing', () => {
    expect(formatCapacityBlockInstanceType({
      instanceType: 'p5.48xlarge',
      gpuCount: 8
    })).toBe('p5.48xlarge, 8 GPU');
  });

  it('leaves out GPU, vCPU and memory entirely when the entry carries none of them', () => {
    expect(formatCapacityBlockInstanceType({instanceType: 'm5.xlarge'})).toBe('m5.xlarge');
  });

  it('never prints "undefined" for a missing field', () => {
    const formatted = formatCapacityBlockInstanceType({instanceType: 'm5.xlarge', vCPU: 4});
    expect(formatted).not.toContain('undefined');
  });

  it('does not throw for an absent entry', () => {
    expect(formatCapacityBlockInstanceType(undefined)).toBe('');
  });
});

describe('getReservationMinNodeCount', () => {
  it.each([
    [2, 16],
    [16, 2],
    [32, 1],
    [64, 1]
  ])('rounds up to the 32-vCPU floor for %i vCPU (%i nodes)', (vcpu, expected) => {
    const allowedInstanceTypes = [{name: 'm5.large', vcpu}];
    expect(getReservationMinNodeCount('m5.large', allowedInstanceTypes)).toBe(expected);
  });

  it('is 1 with no catalogue entry for the type', () => {
    expect(getReservationMinNodeCount('m5.large', [])).toBe(1);
  });

  it('is 1 with no instance type chosen', () => {
    expect(getReservationMinNodeCount(undefined, [{name: 'm5.large', vcpu: 2}])).toBe(1);
  });

  it('is 1 when the catalogue entry has no positive vcpu', () => {
    expect(getReservationMinNodeCount('m5.large', [{name: 'm5.large', vcpu: 0}])).toBe(1);
  });
});

describe('isValidMlBlockDurationDays', () => {
  it.each([
    [1, true],
    [14, true],
    [15, false],
    [16, false],
    [21, true],
    [100, false],
    [182, true],
    [183, false],
    [0, false],
    [-1, false],
    [1.5, false]
  ])('%i is valid: %s', (days, expected) => {
    expect(isValidMlBlockDurationDays(days)).toBe(expected);
  });
});

describe('getMlBlockDurationSuggestions', () => {
  it('offers the step below and above a value that fits neither', () => {
    expect(getMlBlockDurationSuggestions(16)).toEqual({previous: 14, next: 21});
  });

  it('offers no next past the 182-day cap', () => {
    expect(getMlBlockDurationSuggestions(183)).toEqual({previous: 182, next: undefined});
  });

  it('keeps the whole days either side of a fractional value', () => {
    expect(getMlBlockDurationSuggestions(2.5)).toEqual({previous: 2, next: 3});
  });

  it('offers 1 as the next value for a fraction below it', () => {
    expect(getMlBlockDurationSuggestions(0.5)).toEqual({previous: undefined, next: 1});
  });

  it('offers no previous below the 1-day floor', () => {
    expect(getMlBlockDurationSuggestions(0)).toEqual({previous: undefined, next: 1});
  });
});

describe('getMlBlockDurationError', () => {
  it('names both steps and the 182-day cap', () => {
    expect(getMlBlockDurationError())
      .toBe('Duration must be 1 to 14 days, or a 7-day step up to 182 days.');
  });
});

describe('getValidationErrors', () => {
  it('reports no errors for a fully valid, non-autoscaled pool', () => {
    const {valid, errors} = getValidationErrors(baseValues());
    expect(valid).toBe(true);
    expect(errors.disk).toBeUndefined();
    expect(errors.instanceType).toBeUndefined();
    expect(errors.name).toBeUndefined();
    expect(errors.region).toBeUndefined();
    expect(errors.count).toBeUndefined();
  });

  it.each([14, 15361])('rejects disk size %i as out of range', (disk) => {
    const {valid, errors} = getValidationErrors(baseValues({disk}));
    expect(valid).toBe(false);
    expect(errors.disk).toEqual(expect.stringContaining('positive integer'));
  });

  it.each([15, 15360])('accepts disk size %i at the boundary', (disk) => {
    const {errors} = getValidationErrors(baseValues({disk}));
    expect(errors.disk).toBeUndefined();
  });

  it('requires an instance type', () => {
    const {errors} = getValidationErrors(baseValues({instanceType: undefined}));
    expect(errors.instanceType).toBe('Instance type is required');
  });

  it('rejects duplicate (non-removed) docker images', () => {
    const {errors} = getValidationErrors(baseValues({
      dockerImages: [
        {id: 1, image: 'library/image:1', removed: false},
        {id: 2, image: 'library/image:1', removed: false}
      ]
    }));
    expect(errors.dockerImages).toBe('Duplicates are not allowed');
  });

  it('ignores a removed duplicate', () => {
    const {errors} = getValidationErrors(baseValues({
      dockerImages: [
        {id: 1, image: 'library/image:1', removed: false},
        {id: 2, image: 'library/image:1', removed: true}
      ]
    }));
    expect(errors.dockerImages).toBeUndefined();
  });

  it('rejects an invalid schedule entry', () => {
    const {errors} = getValidationErrors(baseValues({schedule: [invalidSchedule]}));
    expect(errors.schedule).toBe('Invalid schedule');
  });

  it('accepts a fully specified schedule entry', () => {
    const {errors} = getValidationErrors(baseValues({schedule: [validSchedule]}));
    expect(errors.schedule).toBeUndefined();
  });

  it('requires a name', () => {
    const {errors} = getValidationErrors(baseValues({name: undefined}));
    expect(errors.name).toBe('Name is required');
  });

  it('requires a region', () => {
    const {errors} = getValidationErrors(baseValues({region: undefined}));
    expect(errors.region).toBe('Region is required');
  });

  it('passes filters through getFiltersError', () => {
    const {errors} = getValidationErrors(baseValues({
      filters: {operator: undefined, filters: [{operator: 'EQUAL', type: 'x', value: '1'}]}
    }));
    expect(errors.filters).toBe('You must specify a condition');
  });

  it('rejects a negative count when not autoscaled', () => {
    const {errors} = getValidationErrors(baseValues({count: -1}));
    expect(errors.count).toEqual(expect.stringContaining('positive value or zero'));
  });

  it('accepts a zero count when not autoscaled (pool disabled)', () => {
    const {errors} = getValidationErrors(baseValues({count: 0}));
    expect(errors.count).toBeUndefined();
  });

  it('never checks count while autoscaled, even if it is negative', () => {
    const {errors} = getValidationErrors(baseValues({
      autoscaled: true,
      count: -1,
      minSize: 1,
      maxSize: 2,
      scaleDownThreshold: 20,
      scaleUpThreshold: 80,
      scaleStep: 1
    }));
    expect(errors.count).toBeUndefined();
  });

  describe('autoscaled branch', () => {
    function autoscaledValues (overrides = {}) {
      return baseValues({
        autoscaled: true,
        minSize: 1,
        maxSize: 2,
        scaleDownThreshold: 20,
        scaleUpThreshold: 80,
        scaleStep: 1,
        ...overrides
      });
    }

    it('requires minSize >= 1', () => {
      const {errors} = getValidationErrors(autoscaledValues({minSize: 0}));
      expect(errors.minSize).toEqual(expect.stringContaining('larger than or equal 1'));
    });

    it('requires maxSize >= 1', () => {
      const {errors} = getValidationErrors(autoscaledValues({maxSize: 0}));
      expect(errors.maxSize).toEqual(expect.stringContaining('larger than or equal 1'));
    });

    it('puts the same message on both fields when minSize > maxSize', () => {
      const {errors} = getValidationErrors(autoscaledValues({minSize: 5, maxSize: 2}));
      expect(errors.minSize).toBe('Min Size should not be greater than Max Size');
      expect(errors.maxSize).toBe('Min Size should not be greater than Max Size');
    });

    it('rejects a scaleUpThreshold outside 0..100', () => {
      const {errors} = getValidationErrors(autoscaledValues({scaleUpThreshold: 101}));
      expect(errors.scaleUpThreshold).toEqual(expect.stringContaining('0..100%'));
    });

    it('rejects a scaleDownThreshold outside 0..100', () => {
      const {errors} = getValidationErrors(autoscaledValues({scaleDownThreshold: -1}));
      expect(errors.scaleDownThreshold).toEqual(expect.stringContaining('0..100%'));
    });

    it('puts the same message on both thresholds when scaleDown >= scaleUp', () => {
      const {errors} = getValidationErrors(autoscaledValues({
        scaleDownThreshold: 80,
        scaleUpThreshold: 80
      }));
      expect(errors.scaleDownThreshold).toEqual(expect.stringContaining('larger than Scale Down'));
      expect(errors.scaleUpThreshold).toEqual(expect.stringContaining('larger than Scale Down'));
    });

    it('requires scaleStep >= 1', () => {
      const {errors} = getValidationErrors(autoscaledValues({scaleStep: 0}));
      expect(errors.scaleStep).toEqual(expect.stringContaining('larger than or equal 1'));
    });

    it('is valid at the boundaries', () => {
      const {valid} = getValidationErrors(autoscaledValues());
      expect(valid).toBe(true);
    });
  });

  describe('future-dated commitment window', () => {
    it('is valid, every commitment error undefined, for a fully valid future-dated values object',
      () => {
        const {valid, errors} = getValidationErrors(futureDatedValues());
        expect(valid).toBe(true);
        expect(errors.commitmentStart).toBeUndefined();
        expect(errors.commitmentEnd).toBeUndefined();
        expect(errors.commitmentDurationDays).toBeUndefined();
      });

    it.each([
      ['missing', undefined],
      ['unparseable', 'tomorrow'],
      ['a full datetime, not a day', '2026-01-01 10:00:00.000']
    ])('requires a valid, strictly-formatted start date (%s)', (name, commitmentStart) => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentStart}));
      expect(errors.commitmentStart).toBe('Search from date is required');
    });

    it('requires an end date', () => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentEnd: undefined}));
      expect(errors.commitmentEnd).toBe('Search until date is required');
    });

    it('rejects a start date in the past', () => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentStart: inDays(-1)}));
      expect(errors.commitmentStart).toBe('Search from date should be in the future');
    });

    it('rejects a start date with too little lead time', () => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentStart: inDays(3)}));
      expect(errors.commitmentStart)
        .toBe('Search from date should be between 6 and 121 days from now');
    });

    it('rejects a start date with too much lead time', () => {
      const {errors} = getValidationErrors(futureDatedValues({
        commitmentStart: inDays(150),
        commitmentEnd: inDays(200)
      }));
      expect(errors.commitmentStart)
        .toBe('Search from date should be between 6 and 121 days from now');
    });

    // `leadDays` floors against a start pinned to 00:00, so the boundary a user hits is one
    // calendar day later than the backend's own 5/120.
    describe('the lead-time boundary, pinned to a fixed "now"', () => {
      afterEach(() => {
        useRealTimers();
      });

      it('refuses the day exactly 5 calendar days out and accepts the day 6 days out', () => {
        useFakeTimers();
        setSystemTime(new Date(FIXED_NOW));
        const refused = getValidationErrors(futureDatedValues({
          commitmentStart: dayAt(5),
          commitmentEnd: dayAt(40),
          commitmentDurationDays: 14
        }));
        expect(refused.errors.commitmentStart)
          .toBe('Search from date should be between 6 and 121 days from now');

        const accepted = getValidationErrors(futureDatedValues({
          commitmentStart: dayAt(6),
          commitmentEnd: dayAt(40),
          commitmentDurationDays: 14
        }));
        expect(accepted.errors.commitmentStart).toBeUndefined();
      });

      it('accepts the day 121 calendar days out and refuses the day 122 days out', () => {
        useFakeTimers();
        setSystemTime(new Date(FIXED_NOW));
        const accepted = getValidationErrors(futureDatedValues({
          commitmentStart: dayAt(121),
          commitmentEnd: dayAt(140),
          commitmentDurationDays: 14
        }));
        expect(accepted.errors.commitmentStart).toBeUndefined();

        const refused = getValidationErrors(futureDatedValues({
          commitmentStart: dayAt(122),
          commitmentEnd: dayAt(140),
          commitmentDurationDays: 14
        }));
        expect(refused.errors.commitmentStart)
          .toBe('Search from date should be between 6 and 121 days from now');
      });
    });

    // `commitmentEnd` is sent at 23:59:59.999 of its day, so an N-day duration needs a span
    // of N calendar days plus one.
    describe('the exact-fit duration boundary', () => {
      afterEach(() => {
        useRealTimers();
      });

      it('refuses a duration that exactly spans the window, and accepts one day more', () => {
        useFakeTimers();
        setSystemTime(new Date(FIXED_NOW));
        const exact = getValidationErrors(futureDatedValues({
          commitmentStart: dayAt(30),
          commitmentEnd: dayAt(43),
          commitmentDurationDays: 14
        }));
        expect(exact.errors.commitmentDurationDays)
          .toBe('Duration should fit between "Search from" and "Search until"');

        const fits = getValidationErrors(futureDatedValues({
          commitmentStart: dayAt(30),
          commitmentEnd: dayAt(44),
          commitmentDurationDays: 14
        }));
        expect(fits.errors.commitmentDurationDays).toBeUndefined();
      });
    });

    it('rejects an end date that is not after the start date', () => {
      const {errors} = getValidationErrors(futureDatedValues({
        commitmentStart: inDays(30),
        commitmentEnd: inDays(10)
      }));
      expect(errors.commitmentEnd).toBe('Search until date should be after the search from date');
    });

    it.each([0, -5])('rejects a non-positive duration %i', (commitmentDurationDays) => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentDurationDays}));
      expect(errors.commitmentDurationDays)
        .toBe('Duration should be a positive number of days');
    });

    it('rejects a non-integer duration', () => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentDurationDays: 14.5}));
      expect(errors.commitmentDurationDays)
        .toBe('Duration should be a whole number of days');
    });

    it('rejects a duration shorter than the 14-day minimum', () => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentDurationDays: 7}));
      expect(errors.commitmentDurationDays)
        .toBe('Duration should be at least 14 days');
    });

    it('accepts a duration given as a numeric string', () => {
      const {errors} = getValidationErrors(futureDatedValues({commitmentDurationDays: '14'}));
      expect(errors.commitmentDurationDays).toBeUndefined();
    });

    it('rejects a duration that does not fit between the search-from and search-until dates',
      () => {
        const {errors} = getValidationErrors(futureDatedValues({
          commitmentStart: inDays(30),
          commitmentEnd: inDays(40),
          commitmentDurationDays: 30
        }));
        expect(errors.commitmentDurationDays)
          .toBe('Duration should fit between "Search from" and "Search until"');
      });

    it('requires count to be at least 1 when creating a future-dated pool', () => {
      const {valid, errors} = getValidationErrors(
        futureDatedValues({count: 0, isExistingReservation: false})
      );
      expect(errors.count).toBe('Count should be at least 1 for a Future dated pool');
      expect(valid).toBe(false);
    });

    it(
      'does not block an existing future-dated pool whose count legitimately loads as 0',
      () => {
        // `NodePoolManager.create` stores a reservation pool with count 0 until activated.
        const {valid, errors} = getValidationErrors(
          futureDatedValues({count: 0, isExistingReservation: true})
        );
        expect(errors.count).toBeUndefined();
        expect(valid).toBe(true);
      }
    );

    it('Default-mode regression: a count of 0 means a disabled pool, not an error', () => {
      const {errors} = getValidationErrors(baseValues({mode: 'DEFAULT', count: 0}));
      expect(errors.count).toBeUndefined();
    });

    it('Default-mode regression: commitment fields are never validated', () => {
      const {valid, errors} = getValidationErrors(baseValues({
        mode: 'DEFAULT',
        commitmentStart: 'tomorrow',
        commitmentEnd: 'whenever',
        commitmentDurationDays: -5
      }));
      expect(errors.commitmentStart).toBeUndefined();
      expect(errors.commitmentEnd).toBeUndefined();
      expect(errors.commitmentDurationDays).toBeUndefined();
      expect(valid).toBe(true);
    });
  });

  describe('the vCPU floor, reported on the count field', () => {
    it('reports the error, in its agreed shape, when count is below the floor', () => {
      const {valid, errors} = getValidationErrors(futureDatedValues({
        instanceType: 'm5.large',
        count: 2,
        allowedInstanceTypes: [{name: 'm5.large', vcpu: 2}]
      }));
      expect(valid).toBe(false);
      expect(errors.count).toBe(
        '2 nodes of m5.large (2 vCPU) reserve 4 vCPU; at least 32 are required. ' +
        'Minimum node count is 16.'
      );
    });

    it('is absent once count meets the minimum', () => {
      const {valid, errors} = getValidationErrors(futureDatedValues({
        instanceType: 'm5.large',
        count: 16,
        allowedInstanceTypes: [{name: 'm5.large', vcpu: 2}]
      }));
      expect(errors.count).toBeUndefined();
      expect(valid).toBe(true);
    });

    it('is absent above the minimum', () => {
      const {errors} = getValidationErrors(futureDatedValues({
        instanceType: 'm5.large',
        count: 20,
        allowedInstanceTypes: [{name: 'm5.large', vcpu: 2}]
      }));
      expect(errors.count).toBeUndefined();
    });

    it('is absent with no instance type chosen', () => {
      const {errors} = getValidationErrors(futureDatedValues({
        instanceType: undefined,
        count: 1,
        allowedInstanceTypes: [{name: 'm5.large', vcpu: 2}]
      }));
      expect(errors.count).toBeUndefined();
    });

    it('is absent for an existing reservation, even below the floor', () => {
      const {errors} = getValidationErrors(futureDatedValues({
        instanceType: 'm5.large',
        count: 1,
        isExistingReservation: true,
        allowedInstanceTypes: [{name: 'm5.large', vcpu: 2}]
      }));
      expect(errors.count).toBeUndefined();
    });

    it('is absent with no catalogue entry for the chosen type', () => {
      const {errors} = getValidationErrors(futureDatedValues({
        instanceType: 'unknown.type',
        count: 1,
        allowedInstanceTypes: []
      }));
      expect(errors.count).toBeUndefined();
    });

    it('leaves the empty-count message in place rather than replacing it', () => {
      const {errors} = getValidationErrors(futureDatedValues({
        instanceType: 'm5.large',
        count: 0,
        allowedInstanceTypes: [{name: 'm5.large', vcpu: 2}]
      }));
      expect(errors.count).toBe('Count should be at least 1 for a Future dated pool');
    });
  });

  describe('ML Block commitment window, candidates and offering', () => {
    it('ignores an invalid schedule entry left from Default mode', () => {
      const {valid, errors} = getValidationErrors(mlBlockValues({schedule: [invalidSchedule]}));
      expect(errors.schedule).toBeUndefined();
      expect(valid).toBe(true);
    });

    it('is valid, every ML Block error undefined, for a fully valid ML Block values object',
      () => {
        const {valid, errors} = getValidationErrors(mlBlockValues());
        expect(valid).toBe(true);
        expect(errors.commitmentStart).toBeUndefined();
        expect(errors.commitmentEnd).toBeUndefined();
        expect(errors.commitmentDurationDays).toBeUndefined();
        expect(errors.mlBlockCandidates).toBeUndefined();
        expect(errors.mlBlockOffering).toBeUndefined();
        expect(errors.count).toBeUndefined();
        expect(errors.instanceType).toBeUndefined();
      });

    it('requires a start date', () => {
      const {errors} = getValidationErrors(mlBlockValues({commitmentStart: undefined}));
      expect(errors.commitmentStart).toBe('Search from date is required');
    });

    it('has no lead-time rule: one day out is enough, unlike future-dated\'s 5-day floor', () => {
      const {errors} = getValidationErrors(mlBlockValues({
        commitmentStart: inDays(1),
        commitmentEnd: inDays(2)
      }));
      expect(errors.commitmentStart).toBeUndefined();
    });

    it('rejects a start date in the past', () => {
      const {errors} = getValidationErrors(mlBlockValues({commitmentStart: inDays(-1)}));
      expect(errors.commitmentStart).toBe('Search from date should be in the future');
    });

    // The payload sends 00:00 of the picked day, and ML Block has no lead-time rule to
    // mask that today's own start is already past.
    it('rejects today as a start date: its start of day is already past', () => {
      const {errors} = getValidationErrors(mlBlockValues({commitmentStart: inDays(0)}));
      expect(errors.commitmentStart).toBe('Search from date should be in the future');
    });

    // The backend reads the wire string as UTC, so the flip happens at UTC midnight.
    describe('a chosen day flips from valid to refused at its own UTC midnight', () => {
      afterEach(() => {
        useRealTimers();
      });

      it('is valid a minute before that midnight and refused a second after it', () => {
        useFakeTimers();
        setSystemTime(new Date('2026-11-25T23:59:00.000Z'));
        const beforeMidnight = getValidationErrors(mlBlockValues({commitmentStart: '2026-11-26'}));
        expect(beforeMidnight.errors.commitmentStart).toBeUndefined();

        setSystemTime(new Date('2026-11-26T00:00:01.000Z'));
        const afterMidnight = getValidationErrors(mlBlockValues({commitmentStart: '2026-11-26'}));
        expect(afterMidnight.errors.commitmentStart)
          .toBe('Search from date should be in the future');
      });
    });

    // West of UTC, near the viewer's own midnight, is where a literal-as-UTC reading of
    // "tomorrow" could still land in the past.
    describe('a local "tomorrow" is always a future start, even west of UTC near midnight',
      () => {
        afterEach(() => {
          useRealTimers();
          moment.tz.setDefault('UTC');
        });

        it('is valid where a literal-as-UTC reading of the same picked day would not be', () => {
          moment.tz.setDefault('Etc/GMT+11');
          useFakeTimers();
          setSystemTime(new Date('2026-11-26T09:00:00.000Z'));
          const tomorrow = moment().add(1, 'day').format(COMMITMENT_DATE_ONLY_FORMAT);
          const {errors} = getValidationErrors(mlBlockValues({commitmentStart: tomorrow}));
          expect(errors.commitmentStart).toBeUndefined();
        });
      });

    // The form carries no Search until field for ML Block; the search never needs an end
    // of window, and the purchase carries the offering's own.
    it('never reports a commitmentEnd error, and the search omits endDateRange', () => {
      const values = mlBlockValues({commitmentEnd: inDays(5)});
      const {valid, errors} = getValidationErrors(values);
      expect(errors.commitmentEnd).toBeUndefined();
      expect(valid).toBe(true);
      const request = buildCapacityBlockOfferingRequest(values);
      expect(Object.keys(request)).not.toContain('endDateRange');
    });

    // A leftover value from Future dated must not resurrect the end-after-start rule.
    it('never reports a commitmentEnd error even where the leftover end is before the start',
      () => {
        const {errors} = getValidationErrors(mlBlockValues({
          commitmentStart: inDays(10),
          commitmentEnd: inDays(5)
        }));
        expect(errors.commitmentEnd).toBeUndefined();
      });

    it('accepts the 1-day duration floor', () => {
      expect(getValidationErrors(mlBlockValues({commitmentDurationDays: 1}))
        .errors.commitmentDurationDays).toBeUndefined();
    });

    it('rejects a non-positive duration', () => {
      expect(getValidationErrors(mlBlockValues({commitmentDurationDays: 0}))
        .errors.commitmentDurationDays).toBe('Duration should be a positive number of days');
    });

    it('rejects a fractional duration', () => {
      expect(getValidationErrors(mlBlockValues({commitmentDurationDays: 0.5}))
        .errors.commitmentDurationDays).toBe('Duration should be a whole number of days');
    });

    it('rejects a positive integer that fits neither step, with the rule message', () => {
      expect(getValidationErrors(mlBlockValues({commitmentDurationDays: 16}))
        .errors.commitmentDurationDays).toBe(getMlBlockDurationError());
    });

    it('accepts a 7-day step above 14', () => {
      expect(getValidationErrors(mlBlockValues({commitmentDurationDays: 21}))
        .errors.commitmentDurationDays).toBeUndefined();
    });

    it('rejects a duration above the 182-day cap, even on a 7-day step', () => {
      expect(getValidationErrors(mlBlockValues({commitmentDurationDays: 189}))
        .errors.commitmentDurationDays).toBe(getMlBlockDurationError());
    });

    // The window-fit rule belongs to future-dated's own end date; ML Block has none to fit.
    it('never applies the window-fit rule, even with a leftover end shorter than the duration',
      () => {
        const {errors} = getValidationErrors(mlBlockValues({
          commitmentStart: inDays(1),
          commitmentEnd: inDays(2),
          commitmentDurationDays: 5
        }));
        expect(errors.commitmentDurationDays).toBeUndefined();
      });

    it('requires at least one complete candidate', () => {
      const {errors, valid} = getValidationErrors(mlBlockValues({mlBlockCandidates: []}));
      expect(errors.mlBlockCandidates).toBe('Add at least one instance type');
      expect(valid).toBe(false);
    });

    it('flags a row with a type but no usable count', () => {
      const {errors} = getValidationErrors(mlBlockValues({
        mlBlockCandidates: [{id: 1, instanceType: 'p5.48xlarge', instanceCount: undefined}]
      }));
      expect(errors.mlBlockCandidates).toBe('Specify the nodes count for every instance type');
    });

    it('flags a nodes count above 64', () => {
      const {errors, valid} = getValidationErrors(mlBlockValues({
        mlBlockCandidates: [{id: 1, instanceType: 'p5.48xlarge', instanceCount: 65}]
      }));
      expect(errors.mlBlockCandidates).toBe('A capacity block holds at most 64 nodes');
      expect(valid).toBe(false);
    });

    it('flags more rows than the candidates limit', () => {
      const {errors, valid} = getValidationErrors(mlBlockValues({
        mlBlockCandidatesMaxCount: 1,
        mlBlockCandidates: [
          {id: 1, instanceType: 'p5.48xlarge', instanceCount: 4},
          {id: 2, instanceType: 'p4d.24xlarge', instanceCount: 4}
        ]
      }));
      expect(errors.mlBlockCandidates).toBe('Specify at most 1 instance type');
      expect(valid).toBe(false);
    });

    it('accepts rows up to the candidates limit', () => {
      const {errors} = getValidationErrors(mlBlockValues({mlBlockCandidatesMaxCount: 1}));
      expect(errors.mlBlockCandidates).toBeUndefined();
    });

    it('flags a row whose type is not on the allowed list', () => {
      const {errors, valid} = getValidationErrors(mlBlockValues({
        allowedToolInstanceTypes: [{name: 'p4d.24xlarge'}]
      }));
      expect(errors.mlBlockCandidates).toBe('Instance type p5.48xlarge is not allowed');
      expect(valid).toBe(false);
    });

    it('accepts a row whose type is on the allowed list', () => {
      const {errors} = getValidationErrors(mlBlockValues({
        allowedToolInstanceTypes: [{name: 'p5.48xlarge'}]
      }));
      expect(errors.mlBlockCandidates).toBeUndefined();
    });

    it('does not judge a row against an allowed list still loading', () => {
      const {errors} = getValidationErrors(mlBlockValues({
        allowedToolInstanceTypes: [],
        allowedInstanceTypesPending: true
      }));
      expect(errors.mlBlockCandidates).toBeUndefined();
    });

    it('is invalid with candidates but no offering selected', () => {
      const {errors, valid} = getValidationErrors(mlBlockValues({
        instanceType: undefined,
        count: undefined,
        mlBlockOfferingId: undefined
      }));
      expect(errors.mlBlockOffering).toBe('Select one of the offerings');
      expect(valid).toBe(false);
    });

    it('is invalid when the selected offering id is no longer in the list', () => {
      const {errors, valid} = getValidationErrors(
        mlBlockValues({mlBlockOfferingsByCandidate: offeringsByCandidate(1, [])})
      );
      expect(errors.mlBlockOffering).toBe('Select one of the offerings');
      expect(valid).toBe(false);
    });

    it('skips every ML Block check on an existing reservation pool, count 0 included', () => {
      // The backend stores a purchased block with count 0 until it is activated.
      const {valid, errors} = getValidationErrors(mlBlockValues({
        isExistingReservation: true,
        commitmentStart: undefined,
        commitmentEnd: undefined,
        commitmentDurationDays: undefined,
        mlBlockCandidates: [],
        mlBlockOfferingsByCandidate: {},
        mlBlockOfferingId: undefined,
        instanceType: 'p5.48xlarge',
        count: 0
      }));
      expect(errors.commitmentStart).toBeUndefined();
      expect(errors.commitmentEnd).toBeUndefined();
      expect(errors.commitmentDurationDays).toBeUndefined();
      expect(errors.mlBlockCandidates).toBeUndefined();
      expect(errors.mlBlockOffering).toBeUndefined();
      expect(errors.count).toBeUndefined();
      expect(valid).toBe(true);
    });

    it('Future-dated-mode regression: an ML Block-only field never errors in that mode', () => {
      const {errors, valid} = getValidationErrors(futureDatedValues());
      expect(errors.mlBlockCandidates).toBeUndefined();
      expect(errors.mlBlockOffering).toBeUndefined();
      expect(valid).toBe(true);
    });

    it('Default-mode regression: ML Block fields are never validated', () => {
      const {errors, valid} = getValidationErrors(baseValues({mode: 'DEFAULT'}));
      expect(errors.mlBlockCandidates).toBeUndefined();
      expect(errors.mlBlockOffering).toBeUndefined();
      expect(valid).toBe(true);
    });
  });

  describe('labels', () => {
    it('flags a label with an empty name as invalid', () => {
      const {errors} = getValidationErrors(baseValues({
        labels: [{key: 'a', name: '', value: 'v', monitored: false}]
      }));
      expect(errors.labelsError).toBe('There are invalid node labels');
    });

    it('flags duplicate label names, preferring the invalid-name message first', () => {
      const {errors} = getValidationErrors(baseValues({
        labels: [
          {key: 'a', name: 'env', value: '1', monitored: false},
          {key: 'b', name: 'env', value: '2', monitored: false}
        ]
      }));
      expect(errors.labelsError).toBe('There are duplicate node labels');
    });

    it('is case-insensitive and trims when detecting duplicate names', () => {
      const {errors} = getValidationErrors(baseValues({
        labels: [
          {key: 'a', name: ' Env ', value: '1', monitored: false},
          {key: 'b', name: 'env', value: '2', monitored: false}
        ]
      }));
      expect(errors.labelsError).toBe('There are duplicate node labels');
    });

    it('has no label error for distinct, non-empty names', () => {
      const {errors, valid} = getValidationErrors(baseValues({
        labels: [
          {key: 'a', name: 'env', value: '1', monitored: false},
          {key: 'b', name: 'tier', value: '2', monitored: false}
        ]
      }));
      expect(errors.labelsError).toBeUndefined();
      expect(valid).toBe(true);
    });

    it('fails overall validity when there is a label error', () => {
      const {valid} = getValidationErrors(baseValues({
        labels: [{key: 'a', name: '', value: 'v', monitored: false}]
      }));
      expect(valid).toBe(false);
    });
  });
});

describe('isCommitmentStartDayAllowed', () => {
  afterEach(() => {
    useRealTimers();
  });

  it('refuses the day exactly 5 calendar days out and allows the day 6 days out, future dated',
    () => {
      useFakeTimers();
      setSystemTime(new Date(FIXED_NOW));
      expect(isCommitmentStartDayAllowed(dayAt(5), MODE_FUTURE_DATED)).toBe(false);
      expect(isCommitmentStartDayAllowed(dayAt(6), MODE_FUTURE_DATED)).toBe(true);
    });

  it('allows the day 121 calendar days out and refuses the day 122 days out, future dated',
    () => {
      useFakeTimers();
      setSystemTime(new Date(FIXED_NOW));
      expect(isCommitmentStartDayAllowed(dayAt(121), MODE_FUTURE_DATED)).toBe(true);
      expect(isCommitmentStartDayAllowed(dayAt(122), MODE_FUTURE_DATED)).toBe(false);
    });

  it('refuses today and allows tomorrow, ML Block', () => {
    useFakeTimers();
    setSystemTime(new Date(FIXED_NOW));
    expect(isCommitmentStartDayAllowed(dayAt(0), MODE_ML_BLOCK)).toBe(false);
    expect(isCommitmentStartDayAllowed(dayAt(1), MODE_ML_BLOCK)).toBe(true);
  });

  it('allows the last day inside 8 weeks and refuses the first day past it, ML Block', () => {
    useFakeTimers();
    setSystemTime(new Date(FIXED_NOW));
    expect(isCommitmentStartDayAllowed(dayAt(56), MODE_ML_BLOCK)).toBe(true);
    expect(isCommitmentStartDayAllowed(dayAt(57), MODE_ML_BLOCK)).toBe(false);
  });

  it('raises the 8-week cap as a real commitmentStartError on the ML Block branch', () => {
    useFakeTimers();
    setSystemTime(new Date(FIXED_NOW));
    const {errors} = getValidationErrors(mlBlockValues({commitmentStart: dayAt(57)}));
    expect(errors.commitmentStart).toBe('Search from date should be within 8 weeks from now');
  });
});

describe('isCommitmentEndDayAllowed', () => {
  afterEach(() => {
    useRealTimers();
  });

  it('refuses a day before the start, and allows the start day itself, with no duration given',
    () => {
      useFakeTimers();
      setSystemTime(new Date(FIXED_NOW));
      expect(isCommitmentEndDayAllowed(dayAt(29), dayAt(30))).toBe(false);
      expect(isCommitmentEndDayAllowed(dayAt(30), dayAt(30))).toBe(true);
    });

  it('with no start day picked, only "after now" applies', () => {
    useFakeTimers();
    setSystemTime(new Date(FIXED_NOW));
    expect(isCommitmentEndDayAllowed(dayAt(-1), undefined)).toBe(false);
    expect(isCommitmentEndDayAllowed(dayAt(1), undefined)).toBe(true);
  });

  it('refuses a duration that exactly spans the window, and allows one day more', () => {
    useFakeTimers();
    setSystemTime(new Date(FIXED_NOW));
    expect(isCommitmentEndDayAllowed(dayAt(43), dayAt(30), 14)).toBe(false);
    expect(isCommitmentEndDayAllowed(dayAt(44), dayAt(30), 14)).toBe(true);
  });
});

describe('isModified', () => {
  function unmodified (overrides = {}) {
    return {
      poolType: 'STANDARD',
      initialPoolType: 'STANDARD',
      disk: 50,
      initialDisk: 50,
      instanceType: 'm5.xlarge',
      initialInstanceType: 'm5.xlarge',
      dockerImages: [{id: 1, image: 'library/image:1', removed: false}],
      initialDockerImages: ['library/image:1'],
      schedule: [],
      initialSchedule: [],
      count: 1,
      initialCount: 1,
      spot: 'SPOT',
      initialSpot: 'SPOT',
      amiConfiguration: undefined,
      initialAmiConfiguration: undefined,
      launchConfig: undefined,
      initialLaunchConfig: undefined,
      name: 'pool',
      initialName: 'pool',
      region: 1,
      initialRegion: 1,
      filters: {},
      initialFilters: {},
      autoscaled: false,
      initialAutoScaled: false,
      minSize: 1,
      initialMinSize: 999,
      maxSize: 2,
      initialMaxSize: 999,
      scaleDownThreshold: 20,
      initialScaleDownThreshold: 999,
      scaleUpThreshold: 80,
      initialScaleUpThreshold: 999,
      scaleStep: 1,
      initialScaleStep: 999,
      ...overrides
    };
  }

  it('is false when nothing changed', () => {
    expect(isModified(unmodified())).toBe(false);
  });

  it.each([
    ['disk', 51],
    ['count', 2],
    ['instanceType', 'm5.2xlarge'],
    ['spot', 'ON_DEMAND'],
    ['amiConfiguration', '{"ami": "ami-1"}'],
    ['launchConfig', '{"cpuRequestsEnabled": true}'],
    ['name', 'renamed'],
    ['region', 2],
    ['poolType', 'SHAREABLE_NODE']
  ])('is true when %s changes', (field, value) => {
    expect(isModified(unmodified({[field]: value}))).toBe(true);
  });

  it('ignores minSize/maxSize/thresholds/scaleStep while not autoscaled', () => {
    // `unmodified()` already sets these to differ from their `initial*` counterparts.
    expect(isModified(unmodified())).toBe(false);
  });

  it('considers minSize/maxSize/thresholds/scaleStep once autoscaled', () => {
    expect(isModified(unmodified({autoscaled: true, initialAutoScaled: true}))).toBe(true);
  });

  it('detects a docker image added or removed', () => {
    expect(isModified(unmodified({
      dockerImages: [
        {id: 1, image: 'library/image:1', removed: false},
        {id: 2, image: 'library/image:2', removed: false}
      ]
    }))).toBe(true);
  });

  it('ignores a removed docker image that was never saved as initial', () => {
    expect(isModified(unmodified({
      dockerImages: [
        {id: 1, image: 'library/image:1', removed: false},
        {id: 2, image: 'library/image:2', removed: true}
      ]
    }))).toBe(false);
  });

  it('detects a schedule entry change', () => {
    expect(isModified(unmodified({schedule: [validSchedule]}))).toBe(true);
  });

  it('detects a filters change', () => {
    expect(isModified(unmodified({
      filters: {operator: 'AND', filters: [{operator: 'EQUAL', type: 'x', value: '1'}]}
    }))).toBe(true);
  });
});

describe('buildCapacityReservationRequest', () => {
  it('returns exactly the four backend-contract keys', () => {
    const request = buildCapacityReservationRequest({
      commitmentStart: inDays(30),
      commitmentEnd: inDays(90),
      commitmentDurationDays: 14
    });
    expect(Object.keys(request).sort()).toEqual([
      'commitmentDuration',
      'requestedEndDate',
      'requestedStartDate',
      'reservationType'
    ].sort());
  });

  it('always sends reservationType FUTURE_DATED', () => {
    const request = buildCapacityReservationRequest({
      commitmentStart: inDays(30),
      commitmentEnd: inDays(90),
      commitmentDurationDays: 14
    });
    expect(request.reservationType).toBe('FUTURE_DATED');
  });

  it('converts the 14 days to exactly 1209600 seconds, the backend minimum', () => {
    const request = buildCapacityReservationRequest({
      commitmentStart: inDays(30),
      commitmentEnd: inDays(90),
      commitmentDurationDays: 14
    });
    expect(request.commitmentDuration).toBe(1209600);
  });

  it('converts commitmentDurationDays to a number even when given as a string', () => {
    const request = buildCapacityReservationRequest({
      commitmentStart: inDays(30),
      commitmentEnd: inDays(90),
      commitmentDurationDays: '14'
    });
    expect(typeof request.commitmentDuration).toBe('number');
    expect(request.commitmentDuration).toBe(1209600);
  });

  it('formats requestedStartDate/requestedEndDate in the backend wire format', () => {
    const request = buildCapacityReservationRequest({
      commitmentStart: inDays(30),
      commitmentEnd: inDays(90),
      commitmentDurationDays: 14
    });
    const pattern = /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}$/;
    expect(request.requestedStartDate).toMatch(pattern);
    expect(request.requestedEndDate).toMatch(pattern);
    expect(request.requestedStartDate).not.toContain('T');
    expect(request.requestedStartDate).not.toContain('Z');
    expect(request.requestedEndDate).not.toContain('T');
    expect(request.requestedEndDate).not.toContain('Z');
  });

  it('sends the chosen start day at its start of day and the end day at its end of day',
    () => {
      const request = buildCapacityReservationRequest({
        commitmentStart: '2026-11-26',
        commitmentEnd: '2026-11-30',
        commitmentDurationDays: 14
      });
      expect(request.requestedStartDate).toBe('2026-11-26 00:00:00.000');
      expect(request.requestedEndDate).toBe('2026-11-30 23:59:59.999');
    });

  describe('ML Block mode', () => {
    it('returns the CAPACITY_BLOCK shape, from the selected offering', () => {
      const offering = sampleOffering();
      const request = buildCapacityReservationRequest({
        mode: 'ML_BLOCK',
        mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
        mlBlockOfferingId: offering.offeringId
      });
      expect(request).toEqual({
        reservationType: 'CAPACITY_BLOCK',
        capacityBlockOfferingId: offering.offeringId,
        availabilityZone: offering.availabilityZone,
        requestedStartDate: offering.startDate,
        requestedEndDate: offering.endDate,
        commitmentDuration: offering.capacityDurationHours * 3600
      });
    });

    it('carries the offering\'s own window, not the search window', () => {
      const offering = sampleOffering({
        startDate: fmt(moment().add(45, 'days')),
        endDate: fmt(moment().add(46, 'days'))
      });
      const request = buildCapacityReservationRequest({
        mode: 'ML_BLOCK',
        // A search window far from the offering's own granted window.
        commitmentStart: inDays(1),
        commitmentEnd: inDays(10),
        mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
        mlBlockOfferingId: offering.offeringId
      });
      expect(request.requestedStartDate).toBe(offering.startDate);
      expect(request.requestedEndDate).toBe(offering.endDate);
    });
  });
});

describe('buildPoolPayload', () => {
  function values (overrides = {}) {
    return {
      count: 3,
      disk: 50,
      dockerImages: [
        {id: 1, image: 'library/image:1', removed: false},
        {id: 2, image: 'library/image:2', removed: true}
      ],
      instanceType: 'm5.xlarge',
      name: 'pool',
      spot: 'SPOT',
      region: 1,
      filters: {operator: 'AND', filters: []},
      autoscaled: false,
      minSize: 2,
      maxSize: 5,
      scaleDownThreshold: 20,
      scaleUpThreshold: 80,
      scaleStep: 2,
      labels: [
        {key: 'a', name: 'env', value: 'prod', monitored: true},
        {key: 'b', name: 'tier', value: 'web', monitored: false}
      ],
      ...overrides
    };
  }

  it('uses count and omits every autoscaling field when not autoscaled', () => {
    const payload = buildPoolPayload(values());
    expect(payload.count).toBe(3);
    expect(payload.minSize).toBeUndefined();
    expect(payload.maxSize).toBeUndefined();
    expect(payload.scaleDownThreshold).toBeUndefined();
    expect(payload.scaleUpThreshold).toBeUndefined();
    expect(payload.scaleStep).toBeUndefined();
  });

  it('uses minSize as count and includes every autoscaling field when autoscaled', () => {
    const payload = buildPoolPayload(values({autoscaled: true}));
    expect(payload.count).toBe(2);
    expect(payload.minSize).toBe(2);
    expect(payload.maxSize).toBe(5);
    expect(payload.scaleDownThreshold).toBe(20);
    expect(payload.scaleUpThreshold).toBe(80);
    expect(payload.scaleStep).toBe(2);
  });

  it('renames disk/region/spot to the API field names', () => {
    const payload = buildPoolPayload(values());
    expect(payload.instanceDisk).toBe(50);
    expect(payload.regionId).toBe(1);
    expect(payload.priceType).toBe('SPOT');
    expect(payload.filter).toEqual({operator: 'AND', filters: []});
  });

  it('flattens non-removed docker images to a plain string array', () => {
    const payload = buildPoolPayload(values());
    expect(payload.dockerImages).toEqual(['library/image:1']);
  });

  it('builds kubeLabels keyed by label name', () => {
    const payload = buildPoolPayload(values());
    expect(payload.kubeLabels).toEqual({
      env: {value: 'prod', monitored: true},
      tier: {value: 'web', monitored: false}
    });
  });

  it.each(['FUTURE_DATED', 'DEFAULT', 'ML_BLOCK'])(
    'never includes mode: it has no backend slot (%s)',
    (mode) => {
      const payload = buildPoolPayload(values({mode}));
      expect(Object.keys(payload)).not.toContain('mode');
    });

  describe('future-dated mode', () => {
    function futureDatedPayloadValues (overrides = {}) {
      return values({
        mode: 'FUTURE_DATED',
        poolType: 'STANDARD',
        commitmentStart: inDays(30),
        commitmentEnd: inDays(90),
        commitmentDurationDays: 14,
        ...overrides
      });
    }

    it('sends poolType as given', () => {
      expect(buildPoolPayload(futureDatedPayloadValues()).poolType).toBe('STANDARD');
      expect(buildPoolPayload(futureDatedPayloadValues({poolType: 'SHAREABLE_NODE'})).poolType)
        .toBe('SHAREABLE_NODE');
    });

    it('sends capacityReservationRequest matching buildCapacityReservationRequest', () => {
      const input = futureDatedPayloadValues();
      const payload = buildPoolPayload(input);
      expect(payload.capacityReservationRequest).toEqual(buildCapacityReservationRequest(input));
    });

    it('its capacityReservationRequest.commitmentDuration is in seconds (14 days = 1209600)',
      () => {
        const payload = buildPoolPayload(futureDatedPayloadValues());
        expect(payload.capacityReservationRequest.commitmentDuration).toBe(14 * 86400);
        expect(payload.capacityReservationRequest.commitmentDuration).toBe(1209600);
      });

    it('never includes commitmentStart/commitmentEnd/commitmentDurationDays as top-level keys',
      () => {
        const payload = buildPoolPayload(futureDatedPayloadValues());
        expect(Object.keys(payload)).not.toContain('commitmentStart');
        expect(Object.keys(payload)).not.toContain('commitmentEnd');
        expect(Object.keys(payload)).not.toContain('commitmentDurationDays');
      });
  });

  // `validateReservationPoolUpdate` refuses an `amiConfiguration` that differs from the
  // pool's own, so a field the form only displays must not reach the payload. Omitting it
  // keeps the stored value either way - `resolveAmiConfiguration` does that for an absent
  // key.
  describe('the JSON fields are sent only when they changed', () => {
    it('omits both when the text equals what was loaded', () => {
      const payload = buildPoolPayload(values({
        amiConfiguration: '{"ami": "ami-1"}',
        initialAmiConfiguration: '{"ami": "ami-1"}',
        launchConfig: '{"cpuRequestsEnabled": true}',
        initialLaunchConfig: '{"cpuRequestsEnabled": true}'
      }));
      expect(Object.keys(payload)).not.toContain('amiConfiguration');
      expect(Object.keys(payload)).not.toContain('launchConfig');
    });

    it('sends each one once its text differs', () => {
      const payload = buildPoolPayload(values({
        poolType: 'SHAREABLE_NODE',
        amiConfiguration: '{"ami": "ami-2"}',
        initialAmiConfiguration: '{"ami": "ami-1"}',
        launchConfig: '{"cpuRequestsEnabled": false}',
        initialLaunchConfig: '{"cpuRequestsEnabled": true}'
      }));
      expect(payload.amiConfiguration).toEqual({ami: 'ami-2'});
      expect(payload.launchConfig).toEqual({cpuRequestsEnabled: false});
    });

    // `resolveLaunchConfig` answers every other type with null, so a changed text that the
    // form no longer shows must not be sent either.
    it('omits a changed launchConfig when the pool type is not shareable', () => {
      const payload = buildPoolPayload(values({
        poolType: 'STANDARD',
        launchConfig: '{"cpuRequestsEnabled": false}',
        initialLaunchConfig: '{"cpuRequestsEnabled": true}'
      }));
      expect(Object.keys(payload)).not.toContain('launchConfig');
    });

    it('sends what a create typed, there being nothing loaded to match', () => {
      const payload = buildPoolPayload(values({amiConfiguration: '{"ami": "ami-3"}'}));
      expect(payload.amiConfiguration).toEqual({ami: 'ami-3'});
    });

    // A legacy pool prefills the field from `instanceImage` and reports it as the loaded
    // text, so nothing is sent and `validateReservationPoolUpdate` has nothing to refuse.
    it('omits the prefilled image of a pool that stores none', () => {
      const payload = buildPoolPayload(values({
        amiConfiguration: '{\n  "ami": "ami-legacy"\n}',
        initialAmiConfiguration: '{\n  "ami": "ami-legacy"\n}'
      }));
      expect(Object.keys(payload)).not.toContain('amiConfiguration');
    });

    it('omits an emptied field rather than sending null', () => {
      const payload = buildPoolPayload(values({
        amiConfiguration: '',
        initialAmiConfiguration: '{"ami": "ami-1"}'
      }));
      expect(Object.keys(payload)).not.toContain('amiConfiguration');
    });
  });

  describe('ML Block mode', () => {
    function mlBlockPayloadValues (overrides = {}) {
      const offering = sampleOffering();
      return values({
        mode: 'ML_BLOCK',
        poolType: 'STANDARD',
        instanceType: offering.instanceType,
        count: offering.instanceCount,
        mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
        mlBlockOfferingId: offering.offeringId,
        ...overrides
      });
    }

    it('sends the CAPACITY_BLOCK capacityReservationRequest shape built from the offering', () => {
      const offering = sampleOffering();
      const payload = buildPoolPayload(mlBlockPayloadValues({
        mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
        mlBlockOfferingId: offering.offeringId
      }));
      expect(payload.capacityReservationRequest).toEqual({
        reservationType: 'CAPACITY_BLOCK',
        capacityBlockOfferingId: offering.offeringId,
        availabilityZone: offering.availabilityZone,
        requestedStartDate: offering.startDate,
        requestedEndDate: offering.endDate,
        commitmentDuration: offering.capacityDurationHours * 3600
      });
    });

    it('its capacityReservationRequest carries the offering\'s window, not the search one',
      () => {
        const offering = sampleOffering({
          startDate: fmt(moment().add(45, 'days')),
          endDate: fmt(moment().add(46, 'days'))
        });
        const payload = buildPoolPayload(mlBlockPayloadValues({
          commitmentStart: inDays(1),
          commitmentEnd: inDays(10),
          mlBlockOfferingsByCandidate: offeringsByCandidate(1, [offering]),
          mlBlockOfferingId: offering.offeringId
        }));
        expect(payload.capacityReservationRequest.requestedStartDate).toBe(offering.startDate);
        expect(payload.capacityReservationRequest.requestedEndDate).toBe(offering.endDate);
      });

    it('sends no capacityReservationRequest on an existing reservation pool', () => {
      const payload = buildPoolPayload(mlBlockPayloadValues({isExistingReservation: true}));
      expect(Object.keys(payload)).not.toContain('capacityReservationRequest');
    });

    // The form hides these four fields for a new ML Block pool, but they still ship: the
    // payload reads straight off `values`, not off what is on screen.
    it('still carries count, instanceType, regionId and priceType', () => {
      const offering = sampleOffering();
      const payload = buildPoolPayload(mlBlockPayloadValues());
      expect(payload.count).toBe(offering.instanceCount);
      expect(payload.instanceType).toBe(offering.instanceType);
      expect(payload.regionId).toBe(1);
      expect(payload.priceType).toBe('SPOT');
    });
  });

  it('Default mode sends poolType too (STANDARD by default, SHAREABLE_NODE when chosen), ' +
    'but no capacityReservationRequest even with every commitment field populated', () => {
    const standardPayload = buildPoolPayload(values({mode: 'DEFAULT', poolType: 'STANDARD'}));
    expect(standardPayload.poolType).toBe('STANDARD');
    expect(Object.keys(standardPayload)).not.toContain('capacityReservationRequest');

    const shareablePayload = buildPoolPayload(values({
      mode: 'DEFAULT',
      poolType: 'SHAREABLE_NODE',
      commitmentStart: inDays(30),
      commitmentEnd: inDays(90),
      commitmentDurationDays: 14
    }));
    expect(shareablePayload.poolType).toBe('SHAREABLE_NODE');
    expect(Object.keys(shareablePayload)).not.toContain('capacityReservationRequest');
  });
});

describe('buildRunOwnerFilter', () => {
  it('builds a single AND-ed RUN_OWNER/EQUAL criterion for the given user', () => {
    expect(buildRunOwnerFilter('USER1')).toEqual({
      operator: 'AND',
      filters: [{type: 'RUN_OWNER', operator: 'EQUAL', value: 'USER1'}]
    });
  });
});

describe('buildSchedulePayload', () => {
  it('is undefined when there is no schedule', () => {
    expect(buildSchedulePayload({schedule: [], name: 'pool'})).toBeUndefined();
  });

  it('carries the pool name and strips the id from every entry', () => {
    const payload = buildSchedulePayload({
      schedule: [{...validSchedule, id: 0}, {...validSchedule, id: 1}],
      name: 'pool'
    });
    expect(payload.name).toBe('pool');
    expect(payload.scheduleEntries).toEqual([validSchedule, validSchedule]);
    expect(payload.scheduleEntries.every(e => !('id' in e))).toBe(true);
  });

  // Pinned here rather than through the UI: antd 2.13.14's DatePickers cannot be driven to a
  // savable future-dated state.
  it('is undefined for a future-dated pool: nothing in the future-dated UI can add a schedule' +
    ' entry', () => {
    expect(buildSchedulePayload(futureDatedValues())).toBeUndefined();
  });

  it.each(['FUTURE_DATED', 'ML_BLOCK'])(
    'drops entries left from Default mode in %s mode', (mode) => {
      expect(buildSchedulePayload({
        mode,
        schedule: [{...validSchedule, id: 0}],
        name: 'pool'
      })).toBeUndefined();
    });
});

describe('arraysAreEqual', () => {
  it('treats absent and empty as equal', () => {
    expect(arraysAreEqual(undefined, undefined)).toBe(true);
    expect(arraysAreEqual([], [])).toBe(true);
  });

  it('treats one side absent as different', () => {
    expect(arraysAreEqual(undefined, [])).toBe(false);
    expect(arraysAreEqual(['a'], undefined)).toBe(false);
  });

  it('ignores order and duplicates (set comparison)', () => {
    expect(arraysAreEqual(['a', 'b'], ['b', 'a'])).toBe(true);
    expect(arraysAreEqual(['a', 'a'], ['a'])).toBe(true);
  });

  it('detects differing membership', () => {
    expect(arraysAreEqual(['a', 'b'], ['a', 'c'])).toBe(false);
  });
});

describe('getCapacityReservationStatus', () => {
  it('is undefined for a non-reservation pool', () => {
    expect(getCapacityReservationStatus({
      isCapacityReservation: false,
      startDate: '2026-03-01 10:00:00.000',
      endDate: '2026-04-01 10:00:00.000'
    })).toBeUndefined();
  });

  it('is undefined for an absent pool', () => {
    expect(getCapacityReservationStatus(undefined)).toBeUndefined();
  });

  it('is pending for a reservation pool with no granted window yet', () => {
    expect(getCapacityReservationStatus({
      isCapacityReservation: true,
      startDate: undefined,
      endDate: undefined
    })).toBe(RESERVATION_STATUS_PENDING);
  });

  it.each([
    ['startDate', 'endDate'],
    ['endDate', 'startDate']
  ])('is pending when only %s is granted', (present, missing) => {
    expect(getCapacityReservationStatus({
      isCapacityReservation: true,
      [present]: '2026-03-01 10:00:00.000',
      [missing]: undefined
    })).toBe(RESERVATION_STATUS_PENDING);
  });

  it('is approved for a reservation pool with a granted window', () => {
    expect(getCapacityReservationStatus({
      isCapacityReservation: true,
      startDate: '2026-03-01 10:00:00.000',
      endDate: '2026-04-01 10:00:00.000'
    })).toBe(RESERVATION_STATUS_APPROVED);
  });

  it.each([
    'REQUIRED_APPROVE',
    'APPROVED',
    'ASSESSING_BY_CLOUD_PROVIDER',
    'SCHEDULED',
    'ACTIVE',
    'FINALIZING',
    'FINISHED',
    'PURCHASE_FAILED',
    'FAILED',
    'CANCELLED'
  ])('returns the reservation record\'s own status verbatim (%s)', (status) => {
    expect(getCapacityReservationStatus(
      {isCapacityReservation: true},
      {status}
    )).toBe(status);
  });

  it('returns an unrecognised reservation status verbatim too - the record is the source ' +
    'of truth, not a value this helper validates', () => {
    expect(getCapacityReservationStatus(
      {isCapacityReservation: true},
      {status: 'SOME_NEW_STATUS'}
    )).toBe('SOME_NEW_STATUS');
  });

  it('falls back to pool field inference when reservation is undefined', () => {
    expect(getCapacityReservationStatus(
      {
        isCapacityReservation: true,
        startDate: '2026-03-01 10:00:00.000',
        endDate: '2026-04-01 10:00:00.000'
      },
      undefined
    )).toBe(RESERVATION_STATUS_APPROVED);
  });

  it('non-reservation pool returns undefined regardless of reservation arg', () => {
    expect(getCapacityReservationStatus(
      {isCapacityReservation: false},
      {status: 'SCHEDULED'}
    )).toBeUndefined();
  });
});

describe('humanizeReservationStatus', () => {
  it('humanises a multi-word status', () => {
    expect(humanizeReservationStatus('ASSESSING_BY_CLOUD_PROVIDER'))
      .toBe('Assessing by cloud provider');
  });

  it('humanises a single-word status', () => {
    expect(humanizeReservationStatus('CANCELLED')).toBe('Cancelled');
  });

  it('returns an empty string unchanged rather than throwing', () => {
    expect(humanizeReservationStatus('')).toBe('');
  });
});

describe('getReservationDisplayInstanceCount', () => {
  it.each([
    'REQUIRED_APPROVE',
    'APPROVED',
    'ASSESSING_BY_CLOUD_PROVIDER',
    'SCHEDULED',
    'ACTIVE',
    'FINALIZING'
  ])('returns the instance count while the reservation is still live (%s)', (status) => {
    expect(getReservationDisplayInstanceCount({status, candidate: {instanceCount: 4}})).toBe(4);
  });

  it.each([
    'PURCHASE_FAILED',
    'FINISHED',
    'FAILED',
    'CANCELLED'
  ])('is undefined once the reservation reaches a terminal status (%s)', (status) => {
    expect(getReservationDisplayInstanceCount({status, candidate: {instanceCount: 4}}))
      .toBeUndefined();
  });

  it('is undefined when there is no reservation record', () => {
    expect(getReservationDisplayInstanceCount(undefined)).toBeUndefined();
  });

  it.each([null, undefined])(
    'is undefined when the record has no usable instanceCount (%s)',
    (instanceCount) => {
      expect(getReservationDisplayInstanceCount({status: 'ACTIVE', candidate: {instanceCount}}))
        .toBeUndefined();
    }
  );
});

describe('needsForceToDeletePool', () => {
  const futureDatedPool = {isCapacityReservation: true};

  it('is false for a Default pool, whatever its reservation says', () => {
    expect(needsForceToDeletePool(
      {isCapacityReservation: false},
      {status: 'ACTIVE'}
    )).toBe(false);
  });

  it('is false when there is no reservation record to give up', () => {
    expect(needsForceToDeletePool(futureDatedPool, undefined)).toBe(false);
  });

  it.each([
    'PURCHASE_FAILED',
    'FINISHED',
    'FAILED',
    'CANCELLED',
    'REQUIRED_APPROVE'
  ])('is false once the reservation reaches a safe-to-delete status (%s)', (status) => {
    expect(needsForceToDeletePool(futureDatedPool, {status})).toBe(false);
  });

  it.each([
    'APPROVED',
    'ASSESSING_BY_CLOUD_PROVIDER',
    'SCHEDULED',
    'ACTIVE',
    'FINALIZING'
  ])('is true while the reservation still holds, or may hold, capacity (%s)', (status) => {
    expect(needsForceToDeletePool(futureDatedPool, {status})).toBe(true);
  });
});

describe('formatJson', () => {
  it('pretty-prints an object for the textarea', () => {
    expect(formatJson({ami: 'ami-1'})).toBe('{\n  "ami": "ami-1"\n}');
  });

  // An empty textarea rather than the text "null" or "undefined".
  it('leaves a missing configuration undefined', () => {
    expect(formatJson(undefined)).toBeUndefined();
    expect(formatJson(null)).toBeUndefined();
  });
});

describe('parseJsonObject', () => {
  it('parses an object', () => {
    expect(parseJsonObject('{"ami": "ami-1"}')).toEqual({value: {ami: 'ami-1'}});
  });

  it('treats blank text and whitespace as nothing to send', () => {
    expect(parseJsonObject(undefined)).toEqual({value: undefined});
    expect(parseJsonObject('')).toEqual({value: undefined});
    expect(parseJsonObject('   \n ')).toEqual({value: undefined});
  });

  it('reports malformed JSON', () => {
    expect(parseJsonObject('{"ami":').error).toBe('Invalid JSON');
    expect(parseJsonObject('not json').error).toBe('Invalid JSON');
  });

  // The API's field is an object, so these would be refused there.
  it('rejects valid JSON that is not an object', () => {
    expect(parseJsonObject('[1, 2]').error).toBe('A JSON object is expected');
    expect(parseJsonObject('"text"').error).toBe('A JSON object is expected');
    expect(parseJsonObject('42').error).toBe('A JSON object is expected');
    expect(parseJsonObject('null').error).toBe('A JSON object is expected');
  });
});

describe('getValidationErrors: the two JSON fields', () => {
  function base (overrides = {}) {
    return {
      disk: 50,
      instanceType: 'm5.xlarge',
      dockerImages: [],
      schedule: [],
      count: 1,
      name: 'pool',
      region: 1,
      labels: [],
      mode: 'DEFAULT',
      ...overrides
    };
  }

  it('accepts both blank', () => {
    const {valid, errors} = getValidationErrors(base());
    expect(errors.amiConfiguration).toBeUndefined();
    expect(errors.launchConfig).toBeUndefined();
    expect(valid).toBe(true);
  });

  it('blocks SAVE on malformed amiConfiguration', () => {
    const {valid, errors} = getValidationErrors(base({amiConfiguration: '{'}));
    expect(errors.amiConfiguration).toBe('Invalid JSON');
    expect(valid).toBe(false);
  });

  it('blocks SAVE on malformed launchConfig', () => {
    const {valid, errors} = getValidationErrors(base({
      poolType: 'SHAREABLE_NODE',
      launchConfig: '{'
    }));
    expect(errors.launchConfig).toBe('Invalid JSON');
    expect(valid).toBe(false);
  });

  // The field is hidden for any other type, so an error on it would refuse SAVE with
  // nothing on screen to explain why.
  it('ignores launchConfig entirely when the pool type is not shareable', () => {
    const {valid, errors} = getValidationErrors(base({
      poolType: 'STANDARD',
      launchConfig: '{',
      initialLaunchConfig: '{"cpuRequestsEnabled": true}'
    }));
    expect(errors.launchConfig).toBeUndefined();
    expect(valid).toBe(true);
  });

  // The API keeps the stored configuration when the field is absent, so the form must not
  // let a user believe emptying the textarea removed it.
  it('refuses a field emptied on a pool that carries a configuration', () => {
    const {valid, errors} = getValidationErrors(base({
      amiConfiguration: '',
      initialAmiConfiguration: '{"ami": "ami-1"}'
    }));
    expect(errors.amiConfiguration)
      .toBe('Cannot be emptied - the stored configuration would be kept. Replace it instead');
    expect(valid).toBe(false);
  });

  it('refuses an emptied launchConfig the same way', () => {
    const {errors} = getValidationErrors(base({
      poolType: 'SHAREABLE_NODE',
      launchConfig: '   ',
      initialLaunchConfig: '{"cpuRequestsEnabled": true}'
    }));
    expect(errors.launchConfig)
      .toBe('Cannot be emptied - the stored configuration would be kept. Replace it instead');
  });

  it('accepts a blank field on a pool that carries no configuration', () => {
    const {valid, errors} = getValidationErrors(base({amiConfiguration: ''}));
    expect(errors.amiConfiguration).toBeUndefined();
    expect(valid).toBe(true);
  });

  it('accepts a replacement for a configuration the pool already carries', () => {
    const {valid} = getValidationErrors(base({
      amiConfiguration: '{"ami": "ami-2"}',
      initialAmiConfiguration: '{"ami": "ami-1"}'
    }));
    expect(valid).toBe(true);
  });

  it('accepts any object, whatever keys it holds', () => {
    const {valid, errors} = getValidationErrors(base({
      amiConfiguration: '{"anything": {"nested": true}}',
      launchConfig: '{"whatever": 1}'
    }));
    expect(errors.amiConfiguration).toBeUndefined();
    expect(errors.launchConfig).toBeUndefined();
    expect(valid).toBe(true);
  });
});
