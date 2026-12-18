/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

import moment from 'moment-timezone';
import {getFiltersError, filtersAreEqual} from '../filters-control';
import {compareSchedulesArray, scheduleIsValid} from './controls/ScheduleControl';
import {
  DISK_MIN_SIZE,
  DISK_MAX_SIZE,
  COUNT_MIN_SIZE,
  MODE_FUTURE_DATED,
  MODE_ML_BLOCK,
  POOL_TYPE_SHAREABLE,
  COMMITMENT_DATE_TIME_FORMAT,
  COMMITMENT_DATE_ONLY_FORMAT,
  RESERVATION_COUNT_MIN_SIZE,
  SECONDS_PER_DAY,
  MIN_COMMITMENT_DURATION_DAYS,
  MIN_RESERVATION_LEAD_DAYS,
  MAX_RESERVATION_LEAD_DAYS,
  MAX_ML_BLOCK_START_LEAD_WEEKS,
  DAYS_PER_WEEK,
  RESERVATION_TYPE_FUTURE_DATED,
  MIN_RESERVATION_VCPUS,
  RESERVATION_TYPE_CAPACITY_BLOCK,
  CAPACITY_BLOCK_RESOURCE_TYPE_INSTANCE,
  MIN_ML_BLOCK_DURATION_DAYS,
  ML_BLOCK_ONE_DAY_STEP_MAX_DAYS,
  ML_BLOCK_SEVEN_DAY_STEP_DAYS,
  ML_BLOCK_MAX_DURATION_DAYS,
  ML_BLOCK_MAX_INSTANCE_COUNT,
  HOURS_PER_DAY,
  SECONDS_PER_HOUR,
  RESERVATION_STATUS_PENDING,
  RESERVATION_STATUS_APPROVED,
  RESERVATION_STATUS_REQUIRED_APPROVE,
  RESERVATION_TERMINAL_STATUSES
} from './constants';

// The backend's own RUN_OWNER/EQUAL criterion, sent like a hand-made filter - a default
// the user may edit or remove, not an enforced value.
export function buildRunOwnerFilter (userName) {
  return {
    operator: 'AND',
    filters: [{type: 'RUN_OWNER', operator: 'EQUAL', value: userName}]
  };
}

// Ascending by name, sizes compared as numbers so `2xlarge` precedes `12xlarge`. The locale is
// pinned: a small-ICU Node has only `en`, and the order must not differ between it and a browser.
export function sortByInstanceTypeName (items, nameOf) {
  return (items || []).slice().sort((a, b) => `${nameOf(a) || ''}`
    .localeCompare(`${nameOf(b) || ''}`, 'en', {numeric: true}));
}

// Ascending by core count, the name as tie-break; an item with no positive core count sorts last.
// The tie-break collates as `sortByInstanceTypeName` does, locale pinned for the same reason.
export function sortByCoreCount (items, coresOf, nameOf) {
  const hasCores = (item) => {
    const cores = Number(coresOf(item));
    return Number.isFinite(cores) && cores > 0;
  };
  return (items || []).slice().sort((a, b) => {
    const aHasCores = hasCores(a);
    const bHasCores = hasCores(b);
    if (aHasCores !== bHasCores) {
      return aHasCores ? -1 : 1;
    }
    if (aHasCores && Number(coresOf(a)) !== Number(coresOf(b))) {
      return Number(coresOf(a)) - Number(coresOf(b));
    }
    return `${nameOf(a) || ''}`.localeCompare(`${nameOf(b) || ''}`, 'en', {numeric: true});
  });
}

export function arraysAreEqual (a, b) {
  if (!a && !b) {
    return true;
  }
  if (!a || !b) {
    return false;
  }
  const sA = new Set(a);
  const sB = new Set(b);
  if (sA.size !== sB.size) {
    return false;
  }
  for (let aa of sA) {
    if (!sB.has(aa)) {
      return false;
    }
  }
  return true;
}

// Re-serialized for the textarea so an object from the API arrives readable, and a pool
// with no configuration gets an empty field rather than the text "null".
export function formatJson (value) {
  if (value === undefined || value === null) {
    return undefined;
  }
  return JSON.stringify(value, null, 2);
}

// `{value}` for a blank or well-formed object, `{error}` otherwise. The API's field is a
// JSON object, so an array or a scalar is refused here rather than sent.
export function parseJsonObject (text) {
  if (!text || !`${text}`.trim()) {
    return {value: undefined};
  }
  let parsed;
  try {
    parsed = JSON.parse(text);
  } catch (e) {
    return {error: 'Invalid JSON'};
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    return {error: 'A JSON object is expected'};
  }
  return {value: parsed};
}

// `NodePoolManager.resolveAmiConfiguration`/`resolveLaunchConfig` keep the current value when the
// field is absent, so emptying the textarea cannot remove a configuration - refuse it here.
function removedConfigurationError (value, stored) {
  const blank = !value || !`${value}`.trim();
  return blank && stored
    ? 'Cannot be emptied - the stored configuration would be kept. Replace it instead'
    : undefined;
}

// The one place a picked day becomes the UTC instant the backend receives. Plain `moment()`,
// not `.local()`, which ignores `moment.tz.setDefault`.
function getCommitmentDayStart (day) {
  const parsed = moment(day, COMMITMENT_DATE_ONLY_FORMAT, true);
  return parsed.isValid() ? parsed.startOf('day').utc() : parsed;
}

// Same parsing as `getCommitmentDayStart`, anchored to the day's end instead.
function getCommitmentDayEnd (day) {
  const parsed = moment(day, COMMITMENT_DATE_ONLY_FORMAT, true);
  return parsed.isValid() ? parsed.endOf('day').utc() : parsed;
}

// Windows arrive as a zone-less UTC wall time (`AwsCapacityReservationService.toLocalDateTime`),
// so they are parsed as UTC and rendered in the viewer's own zone.
export function formatCloudCommitmentDate (value, format) {
  if (!value) {
    return undefined;
  }
  // Non-strict: the backend's formatting may differ slightly from the wire format sent.
  const parsed = moment.utc(value, COMMITMENT_DATE_TIME_FORMAT);
  if (!parsed.isValid()) {
    return undefined;
  }
  // `.local()` reads the OS zone, not `moment.tz.setDefault`, so this converts through a
  // plain `Date` instead - the same workaround `displayDate.js` uses.
  return moment(parsed.toDate()).format(format);
}

// The two fields the offering search sends per candidate.
function isCompleteMlBlockCandidate (candidate) {
  const {instanceType, instanceCount} = candidate || {};
  return Boolean((instanceType || '').trim()) &&
    Number.isInteger(Number(instanceCount)) &&
    Number(instanceCount) >= 1 &&
    Number(instanceCount) <= ML_BLOCK_MAX_INSTANCE_COUNT;
}

// `allowedToolInstanceTypes` is `cluster.allowed.instance.types.docker`, the list
// `NodePoolValidator` checks a pool's instance type against.
export function isMlBlockInstanceTypeAllowed (instanceType, allowedToolInstanceTypes) {
  const type = (instanceType || '').toLowerCase();
  return (allowedToolInstanceTypes || []).some(i => (i.name || '').toLowerCase() === type);
}

// With no list loaded, the catalogue is returned whole and CREATE's own check decides.
export function getAllowedMlBlockInstanceTypes (catalogue, allowedToolInstanceTypes) {
  if (!allowedToolInstanceTypes) {
    return catalogue || [];
  }
  return (catalogue || [])
    .filter(info => isMlBlockInstanceTypeAllowed(info.instanceType, allowedToolInstanceTypes));
}

export function getCompleteMlBlockCandidates (candidates) {
  return (candidates || []).filter(isCompleteMlBlockCandidate);
}

// The response is one flat list, which `getOfferingsForCandidate` attributes back to a row
// by this same `instanceType` string.
export function buildCapacityBlockOfferingRequest (values) {
  const {
    region,
    commitmentStart,
    commitmentDurationDays,
    mlBlockCandidates
  } = values;
  return {
    regionId: Number(region),
    resourceType: CAPACITY_BLOCK_RESOURCE_TYPE_INSTANCE,
    candidates: getCompleteMlBlockCandidates(mlBlockCandidates)
      .map(({instanceType, instanceCount}) => ({
        instanceType,
        instanceCount: Number(instanceCount)
      })),
    startDateRange: getCommitmentDayStart(commitmentStart).format(COMMITMENT_DATE_TIME_FORMAT),
    capacityDurationHours: Number(commitmentDurationDays) * HOURS_PER_DAY
  };
}

// Only what the request needs to be built; the backend checks the rest and its message is
// shown on each candidate row.
export function canSearchCapacityBlockOfferings (values) {
  const {
    region,
    commitmentStart,
    commitmentDurationDays,
    mlBlockCandidates
  } = values;
  if (!region) {
    return false;
  }
  const start = getCommitmentDayStart(commitmentStart);
  if (!commitmentStart || !start.isValid()) {
    return false;
  }
  const durationDays = Number(commitmentDurationDays);
  if (!Number.isInteger(durationDays) || durationDays < MIN_ML_BLOCK_DURATION_DAYS) {
    return false;
  }
  return getCompleteMlBlockCandidates(mlBlockCandidates).length > 0;
}

export function getOfferingsForCandidate (offerings, candidate) {
  const type = ((candidate || {}).instanceType || '').toLowerCase();
  if (!type) {
    return [];
  }
  return (offerings || []).filter(o => (o.instanceType || '').toLowerCase() === type);
}

// The selection is one value shared by the whole form, so finding it spans every row.
export function getAllMlBlockOfferings (offeringsByCandidate) {
  return Object.values(offeringsByCandidate || {})
    .reduce((all, entry) => all.concat((entry || {}).offerings || []), []);
}

// A selection is dropped when its owning row is searched again; this is that ownership check.
export function offeringBelongsToCandidate (offeringsByCandidate, id, offeringId) {
  if (!offeringId) {
    return false;
  }
  const entry = (offeringsByCandidate || {})[id];
  return Boolean(entry && (entry.offerings || []).some(o => o.offeringId === offeringId));
}

export function getSelectedOffering (values) {
  const {mlBlockOfferingsByCandidate, mlBlockOfferingId} = values;
  if (!mlBlockOfferingId) {
    return undefined;
  }
  return getAllMlBlockOfferings(mlBlockOfferingsByCandidate)
    .find(o => o.offeringId === mlBlockOfferingId);
}

// The catalogue reports memory in MiB; this line shows it in GB.
export function formatCapacityBlockInstanceType (info) {
  const {instanceType, vCPU, memoryInMiB, gpuCount, gpuDeviceName} = info || {};
  const parts = [instanceType];
  if (gpuCount) {
    parts.push(gpuDeviceName ? `${gpuCount} x ${gpuDeviceName}` : `${gpuCount} GPU`);
  }
  if (vCPU !== undefined && vCPU !== null) {
    parts.push(`${vCPU} vCPU`);
  }
  if (memoryInMiB !== undefined && memoryInMiB !== null) {
    const memoryInGb = (memoryInMiB / 1024).toFixed(1).replace(/\.0$/, '');
    parts.push(`${memoryInGb} GB`);
  }
  return parts.filter(Boolean).join(', ');
}

// The calendar and `getCommitmentWindowErrors` share this one predicate for `mode`'s own
// start-date rule, so a day one allows can never be the day the other refuses.
export function isCommitmentStartDayAllowed (day, mode) {
  const start = getCommitmentDayStart(day);
  if (!day || !start.isValid()) {
    return false;
  }
  const now = moment.utc();
  if (!start.isAfter(now)) {
    return false;
  }
  if (mode === MODE_ML_BLOCK) {
    const maxStart = moment.utc(now).add(MAX_ML_BLOCK_START_LEAD_WEEKS * DAYS_PER_WEEK, 'days');
    return !start.isAfter(maxStart);
  }
  // Matches the backend's `ChronoUnit.DAYS.between`: floor of the fractional diff, not
  // `diff(now, 'days')`, which truncates toward zero.
  const leadDays = Math.floor(start.diff(now, 'days', true));
  return leadDays >= MIN_RESERVATION_LEAD_DAYS && leadDays <= MAX_RESERVATION_LEAD_DAYS;
}

// Future-dated only. With no start day picked yet, only "after now" applies - the calendar
// still needs to grey out the past before a start exists to measure against.
export function isCommitmentEndDayAllowed (day, startDay, durationDays) {
  const end = getCommitmentDayEnd(day);
  if (!day || !end.isValid()) {
    return false;
  }
  const start = getCommitmentDayStart(startDay);
  const reference = start.isValid() ? start : moment.utc();
  if (!end.isAfter(reference)) {
    return false;
  }
  const duration = Number(durationDays);
  if (start.isValid() && Number.isInteger(duration) && duration > 0) {
    return end.diff(start, 'seconds') >= duration * SECONDS_PER_DAY;
  }
  return true;
}

// Matched on `name`, the same catalogue key `instance-details.js` uses.
function findAllowedInstanceType (instanceType, allowedInstanceTypes) {
  return (allowedInstanceTypes || []).find(i => i.name === instanceType);
}

// `NodePoolValidator.MIN_RESERVATION_VCPUS`: a future-dated pool must reserve at least this
// many vCPU in total, so a low-vCPU type needs more nodes to clear it.
export function getReservationMinNodeCount (instanceType, allowedInstanceTypes) {
  const entry = findAllowedInstanceType(instanceType, allowedInstanceTypes);
  const vcpu = entry ? Number(entry.vcpu) : NaN;
  if (!entry || !Number.isFinite(vcpu) || vcpu <= 0) {
    return RESERVATION_COUNT_MIN_SIZE;
  }
  return Math.max(RESERVATION_COUNT_MIN_SIZE, Math.ceil(MIN_RESERVATION_VCPUS / vcpu));
}

// `AwsCapacityReservationService.isValidCapacityBlockDurationDays`: AWS sells a capacity block
// in 1-day steps up to 14 days, and in 7-day steps above that, up to 182.
export function isValidMlBlockDurationDays (days) {
  const value = Number(days);
  if (!Number.isInteger(value) || value < 1) {
    return false;
  }
  if (value <= ML_BLOCK_ONE_DAY_STEP_MAX_DAYS) {
    return true;
  }
  return value <= ML_BLOCK_MAX_DURATION_DAYS && value % ML_BLOCK_SEVEN_DAY_STEP_DAYS === 0;
}

// The nearest valid duration below and above `days`, either `undefined` where none exists.
// `ceil - 1` and `floor + 1` so a fraction keeps the whole days either side of it: 2.5 gives 2
// and 3.
export function getMlBlockDurationSuggestions (days) {
  const value = Number(days);
  if (!Number.isFinite(value)) {
    return {previous: undefined, next: undefined};
  }
  let previous;
  for (
    let candidate = Math.min(Math.ceil(value) - 1, ML_BLOCK_MAX_DURATION_DAYS);
    candidate >= 1;
    candidate -= 1
  ) {
    if (isValidMlBlockDurationDays(candidate)) {
      previous = candidate;
      break;
    }
  }
  let next;
  for (
    let candidate = Math.max(Math.floor(value) + 1, 1);
    candidate <= ML_BLOCK_MAX_DURATION_DAYS;
    candidate += 1
  ) {
    if (isValidMlBlockDurationDays(candidate)) {
      next = candidate;
      break;
    }
  }
  return {previous, next};
}

// The one message for every non-conforming positive integer; a blank or fractional value
// keeps the shared "positive"/"whole number" message instead.
export function getMlBlockDurationError (days) {
  return `Duration must be 1 to ${ML_BLOCK_ONE_DAY_STEP_MAX_DAYS} days, or a ` +
    `${ML_BLOCK_SEVEN_DAY_STEP_DAYS}-day step up to ${ML_BLOCK_MAX_DURATION_DAYS} days.`;
}

// Shared by the future-dated and ML Block rules, which differ only in these options.
function getCommitmentWindowErrors (values, {minDurationDays, leadTime, endUsed = true} = {}) {
  const {mode, commitmentStart, commitmentEnd, commitmentDurationDays} = values;
  // Checked on the true instants the payload carries, as the backend re-checks them
  // against `DateUtils.nowUTC()`.
  const start = getCommitmentDayStart(commitmentStart);
  const end = getCommitmentDayEnd(commitmentEnd);
  const now = moment.utc();
  let commitmentStartError, commitmentEndError, commitmentDurationError;
  // A value carrying a time fails this day-only strict parse, so it counts as missing.
  if (!commitmentStart || !start.isValid()) {
    commitmentStartError = 'Search from date is required';
  } else if (!start.isAfter(now)) {
    commitmentStartError = 'Search from date should be in the future';
  } else if (mode === MODE_ML_BLOCK) {
    if (!isCommitmentStartDayAllowed(commitmentStart, mode)) {
      commitmentStartError = 'Search from date should be within ' +
        `${MAX_ML_BLOCK_START_LEAD_WEEKS} weeks from now`;
    }
  } else if (leadTime && !isCommitmentStartDayAllowed(commitmentStart, mode)) {
    // The calendar boundary a user hits is one day later than `leadTime`'s own min/max:
    // `isCommitmentStartDayAllowed` floors the lead time against a start pinned to 00:00.
    commitmentStartError = 'Search from date should be between ' +
      `${leadTime.min + 1} and ${leadTime.max + 1} days from now`;
  }
  if (endUsed) {
    if (!commitmentEnd) {
      commitmentEndError = 'Search until date is required';
    } else if (!end.isValid()) {
      commitmentEndError = 'Search until date is required';
    } else if (start.isValid() && !isCommitmentEndDayAllowed(commitmentEnd, commitmentStart)) {
      commitmentEndError = 'Search until date should be after the search from date';
    }
  }
  if (
    commitmentDurationDays === undefined ||
    commitmentDurationDays === null ||
    commitmentDurationDays === '' ||
    Number.isNaN(Number(commitmentDurationDays)) ||
    Number(commitmentDurationDays) <= 0
  ) {
    commitmentDurationError = 'Duration should be a positive number of days';
  } else if (!Number.isInteger(Number(commitmentDurationDays))) {
    commitmentDurationError = 'Duration should be a whole number of days';
  } else if (mode === MODE_ML_BLOCK) {
    if (!isValidMlBlockDurationDays(commitmentDurationDays)) {
      commitmentDurationError = getMlBlockDurationError(commitmentDurationDays);
    }
  } else if (Number(commitmentDurationDays) < minDurationDays) {
    commitmentDurationError = 'Duration should be at least ' +
      `${minDurationDays} day${minDurationDays === 1 ? '' : 's'}`;
  } else if (
    endUsed &&
    start.isValid() &&
    end.isValid() &&
    end.isAfter(start) &&
    end.diff(start, 'seconds') < Number(commitmentDurationDays) * SECONDS_PER_DAY
  ) {
    commitmentDurationError = 'Duration should fit between "Search from" and "Search until"';
  }
  return {commitmentStartError, commitmentEndError, commitmentDurationError};
}

export function getValidationErrors (values) {
  const {
    disk,
    instanceType,
    dockerImages,
    schedule,
    count,
    name,
    region,
    filters,
    amiConfiguration,
    initialAmiConfiguration,
    launchConfig,
    initialLaunchConfig,
    autoscaled,
    minSize,
    maxSize,
    scaleDownThreshold,
    scaleUpThreshold,
    scaleStep,
    labels = [],
    mode,
    poolType,
    mlBlockCandidates,
    mlBlockCandidatesMaxCount = Infinity,
    isExistingReservation,
    allowedInstanceTypes,
    allowedToolInstanceTypes,
    allowedInstanceTypesPending
  } = values;
  let diskError,
    instanceTypeError,
    dockerImagesError,
    scheduleError,
    countError,
    nameError,
    regionError,
    filtersError,
    minSizeError,
    maxSizeError,
    scaleDownThresholdError,
    scaleUpThresholdError,
    scaleStepError,
    labelsError,
    commitmentStartError,
    commitmentEndError,
    commitmentDurationError,
    mlBlockCandidatesError,
    mlBlockOfferingError;
  const amiConfigurationError = parseJsonObject(amiConfiguration).error ||
    removedConfigurationError(amiConfiguration, initialAmiConfiguration);
  // The field is shown for a shareable pool alone, so any other type must carry no error on
  // it: nothing on screen would explain why SAVE is refused.
  const launchConfigError = poolType === POOL_TYPE_SHAREABLE
    ? parseJsonObject(launchConfig).error ||
      removedConfigurationError(launchConfig, initialLaunchConfig)
    : undefined;
  if (
    Number.isNaN(Number(disk)) ||
    Number(disk) < DISK_MIN_SIZE ||
    Number(disk) > DISK_MAX_SIZE
  ) {
    diskError = `Disk should be a positive integer (${DISK_MIN_SIZE}...${DISK_MAX_SIZE})`;
  }
  if (!instanceType) {
    instanceTypeError = 'Instance type is required';
  }
  const images = (dockerImages || [])
    .filter(o => !o.removed)
    .map(o => (o.image || '').trim())
    .filter(Boolean);
  if ((new Set(images)).size < images.length) {
    dockerImagesError = 'Duplicates are not allowed';
  }
  // A reservation mode hides the schedule and never sends it (`buildSchedulePayload`).
  const reservation = mode === MODE_FUTURE_DATED || mode === MODE_ML_BLOCK;
  if (!reservation && schedule.map(scheduleIsValid).filter(o => !o).length > 0) {
    scheduleError = 'Invalid schedule';
  }
  if (!name) {
    nameError = 'Name is required';
  }
  if (!region) {
    regionError = 'Region is required';
  }
  filtersError = getFiltersError(filters);
  if (autoscaled) {
    if (
      !minSize ||
      Number.isNaN(minSize) ||
      Number(minSize) < 1
    ) {
      minSizeError = 'Min Size should be a positive integer larger than or equal 1';
    }
    if (
      !maxSize ||
      Number.isNaN(maxSize) ||
      Number(maxSize) < 1
    ) {
      maxSizeError = 'Max Size should be a positive integer larger than or equal 1';
    }
    if (
      !Number.isNaN(minSize) &&
      !Number.isNaN(maxSize) &&
      Number(minSize) > Number(maxSize)
    ) {
      if (!minSizeError) {
        minSizeError = 'Min Size should not be greater than Max Size';
      }
      if (!maxSizeError) {
        maxSizeError = 'Min Size should not be greater than Max Size';
      }
    }
    if (
      Number.isNaN(scaleUpThreshold) ||
      Number(scaleUpThreshold) < 0 ||
      Number(scaleUpThreshold) > 100
    ) {
      scaleUpThresholdError = 'Scale Up Threshold should be a positive (0..100%)';
    }
    if (
      Number.isNaN(scaleDownThreshold) ||
      Number(scaleDownThreshold) < 0 ||
      Number(scaleDownThreshold) > 100
    ) {
      scaleDownThresholdError = 'Scale Down Threshold should be a positive (0..100%)';
    }
    if (
      !Number.isNaN(scaleDownThreshold) &&
      !Number.isNaN(scaleUpThreshold) &&
      Number(scaleDownThreshold) >= Number(scaleUpThreshold)
    ) {
      if (!scaleDownThresholdError) {
        scaleDownThresholdError = 'Scale Up Threshold should be larger than Scale Down Threshold';
      }
      if (!scaleUpThresholdError) {
        scaleUpThresholdError = 'Scale Up Threshold should be larger than Scale Down Threshold';
      }
    }
    if (
      Number.isNaN(scaleStep) ||
      Number(scaleStep) < 1
    ) {
      scaleStepError = 'Scale Step should be a positive integer larger than or equal 1';
    }
  } else {
    if (
      Number.isNaN(Number(count)) ||
      Number(count) < COUNT_MIN_SIZE
    ) {
      countError = `Count should be a positive value or zero (pool is disabled)`;
    }
  }
  // Pre-validates `NodePoolValidator`'s window and vCPU-floor rules. Its allowed-family rule
  // is left to the backend - it needs a lookup this form does not have.
  if (mode === MODE_FUTURE_DATED) {
    // This endpoint cannot change an existing reservation's window, so SAVE must not be
    // blocked by fields the form leaves empty (the duration GET never echoes).
    if (!isExistingReservation) {
      ({commitmentStartError, commitmentEndError, commitmentDurationError} =
        getCommitmentWindowErrors(values, {
          minDurationDays: MIN_COMMITMENT_DURATION_DAYS,
          leadTime: {
            min: MIN_RESERVATION_LEAD_DAYS,
            max: MAX_RESERVATION_LEAD_DAYS
          }
        }));
    }
    // The backend stores a reservation pool with count 0 until activated, so an existing
    // future-dated pool legitimately loads with 0.
    if (!isExistingReservation && (Number.isNaN(Number(count)) ||
        Number(count) < RESERVATION_COUNT_MIN_SIZE)) {
      countError = 'Count should be at least 1 for a Future dated pool';
    }
    // Only once a type is picked: with none chosen there is no vCPU to floor against, and the
    // plain `instanceType` error above already explains the refusal. `countError` wins where it
    // is already set - an empty count has no vCPU total to report.
    if (!isExistingReservation && instanceType && !countError) {
      const entry = findAllowedInstanceType(instanceType, allowedInstanceTypes);
      const vcpu = entry ? Number(entry.vcpu) : NaN;
      if (entry && Number.isFinite(vcpu) && vcpu > 0) {
        const minNodeCount = getReservationMinNodeCount(instanceType, allowedInstanceTypes);
        const countValue = Number(count);
        if (Number.isFinite(countValue) && countValue < minNodeCount) {
          countError = `${countValue} node${countValue === 1 ? '' : 's'} of ` +
            `${instanceType} (${vcpu} vCPU) reserve ${countValue * vcpu} vCPU; at least ` +
            `${MIN_RESERVATION_VCPUS} are required. Minimum node count is ${minNodeCount}.`;
        }
      }
    }
  }
  // Nothing about a purchased block is editable.
  if (mode === MODE_ML_BLOCK && !isExistingReservation) {
    ({commitmentStartError, commitmentEndError, commitmentDurationError} =
      getCommitmentWindowErrors(values, {
        minDurationDays: MIN_ML_BLOCK_DURATION_DAYS,
        endUsed: false
      }));
    const candidates = mlBlockCandidates || [];
    const hasIncompleteTypedRow = candidates.some(c =>
      (c.instanceType || '').trim() && !isCompleteMlBlockCandidate(c)
    );
    // Checked only against a loaded list, so a row is not flagged while it is on its way.
    const notAllowed = allowedInstanceTypesPending || !allowedToolInstanceTypes
      ? undefined
      : candidates.find(c =>
        (c.instanceType || '').trim() &&
        !isMlBlockInstanceTypeAllowed(c.instanceType, allowedToolInstanceTypes)
      );
    if (candidates.length > mlBlockCandidatesMaxCount) {
      mlBlockCandidatesError = `Specify at most ${mlBlockCandidatesMaxCount} instance ` +
        `type${mlBlockCandidatesMaxCount === 1 ? '' : 's'}`;
    } else if (candidates.some(c => Number(c.instanceCount) > ML_BLOCK_MAX_INSTANCE_COUNT)) {
      mlBlockCandidatesError = 'A capacity block holds at most ' +
        `${ML_BLOCK_MAX_INSTANCE_COUNT} nodes`;
    } else if (notAllowed) {
      mlBlockCandidatesError = `Instance type ${notAllowed.instanceType} is not allowed`;
    } else if (hasIncompleteTypedRow) {
      mlBlockCandidatesError = 'Specify the nodes count for every instance type';
    } else if (getCompleteMlBlockCandidates(candidates).length === 0) {
      mlBlockCandidatesError = 'Add at least one instance type';
    }
    if (!getSelectedOffering(values)) {
      mlBlockOfferingError = 'Select one of the offerings';
    }
    // `count`/`instanceType` come from the selected offering, so this only fails with
    // nothing selected.
    if (Number.isNaN(Number(count)) || Number(count) < RESERVATION_COUNT_MIN_SIZE) {
      countError = 'Count should be at least 1 for an ML Block pool';
    }
  }
  const labelsNames = [...new Set(labels.map((lb) => (lb.name || '').trim().toLowerCase()))];
  if (labels.some((lb) => (lb.name || '').trim().length === 0)) {
    labelsError = 'There are invalid node labels';
  } else if (labelsNames.length < labels.length) {
    labelsError = 'There are duplicate node labels';
  }
  const valid = !diskError &&
    !amiConfigurationError &&
    !launchConfigError &&
    !instanceTypeError &&
    !dockerImagesError &&
    !scheduleError &&
    !countError &&
    !nameError &&
    !regionError &&
    !filtersError &&
    !minSizeError &&
    !maxSizeError &&
    !scaleDownThresholdError &&
    !scaleUpThresholdError &&
    !scaleStepError &&
    !labelsError &&
    !commitmentStartError &&
    !commitmentEndError &&
    !commitmentDurationError &&
    !mlBlockCandidatesError &&
    !mlBlockOfferingError;
  return {
    valid,
    errors: {
      disk: diskError,
      amiConfiguration: amiConfigurationError,
      launchConfig: launchConfigError,
      instanceType: instanceTypeError,
      dockerImages: dockerImagesError,
      schedule: scheduleError,
      count: countError,
      name: nameError,
      region: regionError,
      filters: filtersError,
      minSize: minSizeError,
      maxSize: maxSizeError,
      scaleDownThreshold: scaleDownThresholdError,
      scaleUpThreshold: scaleUpThresholdError,
      scaleStep: scaleStepError,
      labelsError,
      commitmentStart: commitmentStartError,
      commitmentEnd: commitmentEndError,
      commitmentDurationDays: commitmentDurationError,
      mlBlockCandidates: mlBlockCandidatesError,
      mlBlockOffering: mlBlockOfferingError
    }
  };
}

export function isModified (values) {
  const {
    poolType,
    initialPoolType,
    disk,
    initialDisk,
    instanceType,
    initialInstanceType,
    dockerImages,
    initialDockerImages,
    schedule,
    initialSchedule,
    count,
    initialCount,
    spot,
    initialSpot,
    amiConfiguration,
    initialAmiConfiguration,
    launchConfig,
    initialLaunchConfig,
    name,
    initialName,
    region,
    initialRegion,
    filters,
    initialFilters,
    autoscaled,
    initialAutoScaled,
    minSize,
    initialMinSize,
    maxSize,
    initialMaxSize,
    scaleDownThreshold,
    initialScaleDownThreshold,
    scaleUpThreshold,
    initialScaleUpThreshold,
    scaleStep,
    initialScaleStep
  } = values;
  return poolType !== initialPoolType ||
    Number(disk) !== Number(initialDisk) ||
    Number(count) !== Number(initialCount) ||
    instanceType !== initialInstanceType ||
    !arraysAreEqual(
      dockerImages.filter(o => !o.removed).map(o => o.image),
      initialDockerImages
    ) ||
    !compareSchedulesArray(schedule, initialSchedule) ||
    spot !== initialSpot ||
    amiConfiguration !== initialAmiConfiguration ||
    launchConfig !== initialLaunchConfig ||
    name !== initialName ||
    region !== initialRegion ||
    !filtersAreEqual(filters, initialFilters) ||
    autoscaled !== initialAutoScaled ||
    (autoscaled && Number(minSize) !== Number(initialMinSize)) ||
    (autoscaled && Number(maxSize) !== Number(initialMaxSize)) ||
    (autoscaled && Number(scaleDownThreshold) !== Number(initialScaleDownThreshold)) ||
    (autoscaled && Number(scaleUpThreshold) !== Number(initialScaleUpThreshold)) ||
    (autoscaled && Number(scaleStep) !== Number(initialScaleStep));
}

// The form's duration is whole days and the backend's `commitmentDuration` is seconds, so this
// is the single conversion point. `instancePlatform` is omitted: it defaults to `Linux/UNIX`.
export function buildCapacityReservationRequest (values) {
  const {mode} = values;
  if (mode === MODE_ML_BLOCK) {
    const offering = getSelectedOffering(values) || {};
    const {offeringId, availabilityZone, startDate, endDate, capacityDurationHours} = offering;
    return {
      reservationType: RESERVATION_TYPE_CAPACITY_BLOCK,
      capacityBlockOfferingId: offeringId,
      availabilityZone,
      // Sent raw: the backend reads these back as UTC (`toInstant(ZoneOffset.UTC)`), so
      // converting them the way the card display does would corrupt the buy.
      requestedStartDate: startDate,
      requestedEndDate: endDate,
      commitmentDuration: Number(capacityDurationHours) * SECONDS_PER_HOUR
    };
  }
  const {commitmentStart, commitmentEnd, commitmentDurationDays} = values;
  return {
    reservationType: RESERVATION_TYPE_FUTURE_DATED,
    // The viewer's picked day, converted to the UTC instant it denotes - the backend reads
    // this zone-less string as UTC.
    requestedStartDate: getCommitmentDayStart(commitmentStart).format(COMMITMENT_DATE_TIME_FORMAT),
    requestedEndDate: getCommitmentDayEnd(commitmentEnd).format(COMMITMENT_DATE_TIME_FORMAT),
    commitmentDuration: Number(commitmentDurationDays) * SECONDS_PER_DAY
  };
}

export function buildPoolPayload (values) {
  const {
    mode,
    poolType,
    isExistingReservation,
    count,
    disk: instanceDisk,
    dockerImages,
    instanceType,
    name,
    spot: priceType,
    region: regionId,
    amiConfiguration,
    initialAmiConfiguration,
    launchConfig,
    initialLaunchConfig,
    filters,
    autoscaled,
    minSize,
    maxSize,
    scaleDownThreshold,
    scaleUpThreshold,
    scaleStep,
    labels
  } = values;
  const payload = {
    count: autoscaled ? minSize : count,
    instanceDisk,
    dockerImages: dockerImages
      .filter(image => !image.removed)
      .map(image => image.image),
    instanceType,
    name,
    priceType,
    regionId,
    filter: filters,
    autoscaled,
    minSize: autoscaled ? minSize : undefined,
    maxSize: autoscaled ? maxSize : undefined,
    scaleDownThreshold: autoscaled ? scaleDownThreshold : undefined,
    scaleUpThreshold: autoscaled ? scaleUpThreshold : undefined,
    scaleStep: autoscaled ? scaleStep : undefined,
    kubeLabels: labels.reduce((acc, label) => ({
      ...acc,
      [label.name]: {
        value: label.value,
        monitored: label.monitored || false
      }
    }), {})
  };
  // Only a changed field is sent: sending an untouched one would make
  // `validateReservationPoolUpdate` refuse a reservation pool the form merely displays.
  const ami = amiConfiguration !== initialAmiConfiguration
    ? parseJsonObject(amiConfiguration).value
    : undefined;
  if (ami) {
    payload.amiConfiguration = ami;
  }
  const launch = poolType === POOL_TYPE_SHAREABLE && launchConfig !== initialLaunchConfig
    ? parseJsonObject(launchConfig).value
    : undefined;
  if (launch) {
    payload.launchConfig = launch;
  }
  // The backend's UPDATE sets `pool_type`, so an edit that left this out would reset the
  // pool's type to the VO's default.
  payload.poolType = poolType;
  if (mode === MODE_FUTURE_DATED || mode === MODE_ML_BLOCK) {
    // `NodePoolManager.update()` never reads `capacityReservationRequest`: the window is
    // changed through a separate "extend" flow, so this is only ever sent on create.
    if (!isExistingReservation) {
      payload.capacityReservationRequest = buildCapacityReservationRequest(values);
    }
  }
  return payload;
}

// A window counts as granted once both dates parse. Shared with `ReservationSummary` so the
// pool-card badge and that summary never disagree.
export function isReservationScheduled (start, end) {
  return Boolean(
    formatCloudCommitmentDate(start, 'YYYY-MM-DD HH:mm:ss') &&
    formatCloudCommitmentDate(end, 'YYYY-MM-DD HH:mm:ss')
  );
}

// The record is the source of truth for its own lifecycle, so its `status` is returned verbatim.
// With no record yet, Approved/Pending is inferred from the pool's dates so nothing goes blank.
export function getCapacityReservationStatus (pool, reservation) {
  const {isCapacityReservation, startDate, endDate} = pool || {};
  if (!isCapacityReservation) {
    return undefined;
  }
  if (reservation) {
    return reservation.status;
  }
  return isReservationScheduled(startDate, endDate)
    ? RESERVATION_STATUS_APPROVED
    : RESERVATION_STATUS_PENDING;
}

// An older client against a newer backend meets statuses its presentation maps lack, so an
// unknown one reads as its humanised enum value: `SOME_NEW_STATUS` -> "Some new status".
export function humanizeReservationStatus (status) {
  const words = `${status}`.toLowerCase().split('_').filter(Boolean);
  if (!words.length) {
    return status;
  }
  return `${words[0][0].toUpperCase()}${words[0].substring(1)} ${words.slice(1).join(' ')}`
    .trim();
}

// A reservation's `instanceCount` is only real while it still holds capacity.
export function getReservationDisplayInstanceCount (reservation) {
  if (!reservation || RESERVATION_TERMINAL_STATUSES.includes(reservation.status)) {
    return undefined;
  }
  const {instanceCount} = reservation.candidate || {};
  return instanceCount === null || instanceCount === undefined ? undefined : instanceCount;
}

// Backend `CapacityReservationService#onPoolDeletion`: deleting a pool gives up its reservation.
// A terminal status has nothing left to give up, `REQUIRED_APPROVE` nothing committed yet.
const RESERVATION_SAFE_TO_DELETE_STATUSES = [
  ...RESERVATION_TERMINAL_STATUSES,
  RESERVATION_STATUS_REQUIRED_APPROVE
];

// At any other status, `ACTIVE` included, giving up the capacity may still cost money, so the
// backend refuses to do it implicitly.
export function needsForceToDeletePool (pool, reservation) {
  const {isCapacityReservation} = pool || {};
  if (!isCapacityReservation || !reservation) {
    return false;
  }
  return !RESERVATION_SAFE_TO_DELETE_STATUSES.includes(reservation.status);
}

// `NodePoolValidator` rejects a schedule on a reservation pool, so entries left from Default
// mode are dropped.
export function buildSchedulePayload (values) {
  const {schedule, name, mode} = values;
  if (mode === MODE_FUTURE_DATED || mode === MODE_ML_BLOCK) {
    return undefined;
  }
  return schedule.length > 0 ? {
    scheduleEntries: schedule.map(({id, ...s}) => s),
    name
  } : undefined;
}
