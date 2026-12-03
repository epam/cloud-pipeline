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
import {isReservationScheduled} from './controls/ReservationSummary';
import {
  DISK_MIN_SIZE,
  DISK_MAX_SIZE,
  COUNT_MIN_SIZE,
  MODE_FUTURE_DATED,
  POOL_TYPE_SHAREABLE,
  COMMITMENT_DATE_TIME_FORMAT,
  RESERVATION_COUNT_MIN_SIZE,
  SECONDS_PER_DAY,
  MIN_COMMITMENT_DURATION_DAYS,
  MIN_RESERVATION_LEAD_DAYS,
  MAX_RESERVATION_LEAD_DAYS,
  RESERVATION_TYPE_FUTURE_DATED,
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

// `NodePoolManager.resolveAmiConfiguration`/`resolveLaunchConfig` keep the pool's current
// value whenever the field is absent, and the DAO never nulls the column, so emptying the
// textarea cannot remove a configuration - it is refused here rather than silently ignored.
function removedConfigurationError (value, stored) {
  const blank = !value || !`${value}`.trim();
  return blank && stored
    ? 'Cannot be emptied - the stored configuration would be kept. Replace it instead'
    : undefined;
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
    commitmentStart,
    commitmentEnd,
    commitmentDurationDays,
    isExistingReservation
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
    commitmentDurationError;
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
  if (schedule.map(scheduleIsValid).filter(o => !o).length > 0) {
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
  // `NodePoolValidator`'s own rules for the one-time window, checked here so the user sees
  // them first. Its vCPU and instance-family rules stay there: both need async lookups.
  if (mode === MODE_FUTURE_DATED) {
    // The window cannot be changed through this endpoint, and GET never echoes the
    // requested duration back, so SAVE must not be blocked by three empty fields.
    if (!isExistingReservation) {
      const start = moment(commitmentStart, COMMITMENT_DATE_TIME_FORMAT, true);
      const end = moment(commitmentEnd, COMMITMENT_DATE_TIME_FORMAT, true);
      const now = moment();
      if (!commitmentStart || !start.isValid()) {
        commitmentStartError = 'Search from date is required';
      } else if (!start.isAfter(now)) {
        commitmentStartError = 'Search from date should be in the future';
      } else {
        // Matches `ChronoUnit.DAYS.between`: `Math.floor` on the fractional diff, not
        // `diff(now, 'days')`, which truncates toward zero.
        const leadDays = Math.floor(start.diff(now, 'days', true));
        if (leadDays < MIN_RESERVATION_LEAD_DAYS || leadDays > MAX_RESERVATION_LEAD_DAYS) {
          commitmentStartError = 'Search from date should be between ' +
            `${MIN_RESERVATION_LEAD_DAYS} and ${MAX_RESERVATION_LEAD_DAYS} days from now`;
        }
      }
      if (!commitmentEnd || !end.isValid()) {
        commitmentEndError = 'Search until date is required';
      } else if (start.isValid() && !end.isAfter(start)) {
        commitmentEndError = 'Search until date should be after the search from date';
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
      } else if (Number(commitmentDurationDays) < MIN_COMMITMENT_DURATION_DAYS) {
        commitmentDurationError = 'Duration should be at least ' +
          `${MIN_COMMITMENT_DURATION_DAYS} days`;
      } else if (
        start.isValid() &&
        end.isValid() &&
        end.isAfter(start) &&
        end.diff(start, 'seconds') < Number(commitmentDurationDays) * SECONDS_PER_DAY
      ) {
        commitmentDurationError = 'Duration should fit between "Search from" and "Search until"';
      }
    }
    // The backend stores the pool with count 0 until the reservation activates, so an
    // existing future-dated pool legitimately loads with 0 and SAVE must not block on it.
    if (!isExistingReservation && (Number.isNaN(Number(count)) ||
        Number(count) < RESERVATION_COUNT_MIN_SIZE)) {
      countError = 'Count should be at least 1 for a Future dated pool';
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
    !commitmentDurationError;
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
      commitmentDurationDays: commitmentDurationError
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

// The form's duration is whole days, the backend's `commitmentDuration` is seconds, and
// this is the single conversion point. `instancePlatform`/`originId` are left to default.
export function buildCapacityReservationRequest (values) {
  const {commitmentStart, commitmentEnd, commitmentDurationDays} = values;
  return {
    reservationType: RESERVATION_TYPE_FUTURE_DATED,
    // Normalizes the picker's output into the backend's pattern, `.SSS` included. Never
    // append a `Z` or call `.utc()`: the backend field is a zone-less local datetime.
    requestedStartDate: moment(commitmentStart, COMMITMENT_DATE_TIME_FORMAT, true)
      .format(COMMITMENT_DATE_TIME_FORMAT),
    requestedEndDate: moment(commitmentEnd, COMMITMENT_DATE_TIME_FORMAT, true)
      .format(COMMITMENT_DATE_TIME_FORMAT),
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
  // Only a field the user actually changed is sent. `resolveAmiConfiguration` and
  // `resolveLaunchConfig` keep the stored value when the key is absent, so an untouched
  // field needs nothing - and sending one would make `validateReservationPoolUpdate` refuse
  // a reservation pool whose configuration the form merely displays.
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
  if (mode === MODE_FUTURE_DATED) {
    // `NodePoolManager.update()` never reads `capacityReservationRequest`: the window is
    // changed through a separate "extend" flow, so this is only ever sent on create.
    if (!isExistingReservation) {
      payload.capacityReservationRequest = buildCapacityReservationRequest(values);
    }
  }
  return payload;
}

// The reservation record owns its lifecycle, so its `status` is returned verbatim for the
// caller to present. With no record - still loading, or none returned - Approved/Pending is
// inferred from `pool.startDate`/`endDate` so the badge never goes blank; `undefined` for a
// non-reservation pool.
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

// A terminal status (`RESERVATION_TERMINAL_STATUSES`) means the reservation will never hold
// capacity again, so its `instanceCount` must not be shown as currently reserved.
export function getReservationDisplayInstanceCount (reservation) {
  if (!reservation || RESERVATION_TERMINAL_STATUSES.includes(reservation.status)) {
    return undefined;
  }
  const {instanceCount} = reservation.candidate || {};
  return instanceCount === null || instanceCount === undefined ? undefined : instanceCount;
}

// Mirrors `CapacityReservationService#onPoolDeletion`: the backend refuses the implicit
// cancellation unless forced, except on a terminal status (nothing left to give up) or
// `REQUIRED_APPROVE` (nothing committed with the provider yet). Anywhere else, `ACTIVE`
// included, the capacity is still held and may still be charged for.
//
// A `Default` pool, and a reservation pool with no record to find, need no consent - the
// backend's own check returns early for both.
const RESERVATION_SAFE_TO_DELETE_STATUSES = [
  ...RESERVATION_TERMINAL_STATUSES,
  RESERVATION_STATUS_REQUIRED_APPROVE
];

export function needsForceToDeletePool (pool, reservation) {
  const {isCapacityReservation} = pool || {};
  if (!isCapacityReservation || !reservation) {
    return false;
  }
  return !RESERVATION_SAFE_TO_DELETE_STATUSES.includes(reservation.status);
}

export function buildSchedulePayload (values) {
  const {schedule, name} = values;
  return schedule.length > 0 ? {
    scheduleEntries: schedule.map(({id, ...s}) => s),
    name
  } : undefined;
}
