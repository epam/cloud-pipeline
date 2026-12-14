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

import {decodeInstanceTypeValue} from '../../../../../models/cluster/capacity-blocks/utilities';
import {ADVANCED, EXEC_ENVIRONMENT} from './launch-form-sections';

export const POOL_OVERRIDE_KEYS = {
  instanceType: 'instanceType',
  disk: 'disk',
  isSpot: 'isSpot',
  cloudRegionId: 'cloudRegionId'
};

export const POOL_SELECTION_FIELDS = {
  [POOL_OVERRIDE_KEYS.instanceType]: `${EXEC_ENVIRONMENT}.type`,
  [POOL_OVERRIDE_KEYS.disk]: `${EXEC_ENVIRONMENT}.disk`,
  [POOL_OVERRIDE_KEYS.isSpot]: `${ADVANCED}.is_spot`,
  [POOL_OVERRIDE_KEYS.cloudRegionId]: `${EXEC_ENVIRONMENT}.cloudRegionId`,
  fallbackInstanceTypes: `${EXEC_ENVIRONMENT}.fallbackInstanceTypes`
};

export function isSet (value) {
  return value !== undefined && value !== null && `${value}`.trim() !== '';
}

function poolDisk (pool) {
  const disk = Number(pool && pool.instanceDisk);
  return Number.isFinite(disk) && disk > 0 ? disk : undefined;
}

/**
 * The launch form values a pool sets, each in the form field's own format:
 * `isSpot` and `cloudRegionId` are strings, as their selects hold them.
 * A setting the pool does not carry is left out.
 *
 * @param {Object} pool
 * @returns {{instanceType?: string, disk?: number, isSpot?: string, cloudRegionId?: string}}
 */
export function getPoolSettings (pool) {
  if (!pool) {
    return {};
  }
  const settings = {};
  if (isSet(pool.instanceType)) {
    settings[POOL_OVERRIDE_KEYS.instanceType] = pool.instanceType;
  }
  const disk = poolDisk(pool);
  if (disk !== undefined) {
    settings[POOL_OVERRIDE_KEYS.disk] = disk;
  }
  if (isSet(pool.priceType)) {
    settings[POOL_OVERRIDE_KEYS.isSpot] = `${/^spot$/i.test(pool.priceType)}`;
  }
  if (isSet(pool.regionId)) {
    settings[POOL_OVERRIDE_KEYS.cloudRegionId] = `${pool.regionId}`;
  }
  return settings;
}

function sameValue (key, a, b) {
  if (!isSet(a) || !isSet(b)) {
    return !isSet(a) && !isSet(b);
  }
  if (key === POOL_OVERRIDE_KEYS.disk) {
    return Number(a) === Number(b);
  }
  return `${a}` === `${b}`;
}

/**
 * The settings of `pool` that differ from the form's `current` values, in
 * `POOL_OVERRIDE_KEYS` order.
 *
 * @param {Object} pool
 * @param {{instanceType?: string, disk?: *, isSpot?: *, cloudRegionId?: *}} current
 * @returns {{key: string, from: *, to: *}[]}
 */
export function getPoolOverrides (pool, current = {}) {
  const settings = getPoolSettings(pool);
  const values = current || {};
  return Object.values(POOL_OVERRIDE_KEYS)
    .filter((key) => settings[key] !== undefined && !sameValue(key, values[key], settings[key]))
    .map((key) => ({key, from: values[key], to: settings[key]}));
}

/**
 * What selecting the node type `value` over `previousValue` does to the launch form.
 * `acceptValues` and `cancelValues` are `setFieldsValue` arguments; `restoreValues` must wait
 * until the fallback types control remounts, as rc-form ignores a value for an unmounted field.
 *
 * @param {string} value - the node type field's new raw value
 * @param {string} previousValue - its value before the change
 * @param {Object} options
 * @param {Object[]} options.pools
 * @param {Function} options.getFieldValue - the form's own
 * @returns {{
 *   previousValue: string,
 *   involvesPool: boolean,
 *   overrides: {key: string, from: *, to: *}[],
 *   acceptValues: Object,
 *   cancelValues: Object,
 *   restoreValues: Object
 * }}
 */
export function getPoolSelection (value, previousValue, options = {}) {
  const {pools = [], getFieldValue = () => undefined} = options;
  const {pool} = decodeInstanceTypeValue(value, pools);
  const previous = decodeInstanceTypeValue(previousValue, pools);
  const fields = POOL_SELECTION_FIELDS;
  const overrides = pool
    ? getPoolOverrides(pool, {
      [POOL_OVERRIDE_KEYS.instanceType]: previous.instanceType,
      [POOL_OVERRIDE_KEYS.disk]: getFieldValue(fields.disk),
      [POOL_OVERRIDE_KEYS.isSpot]: getFieldValue(fields.isSpot),
      [POOL_OVERRIDE_KEYS.cloudRegionId]: getFieldValue(fields.cloudRegionId)
    })
    : [];
  const acceptValues = overrides
    .filter(({key}) => key !== POOL_OVERRIDE_KEYS.instanceType)
    .reduce((values, {key, to}) => ({...values, [fields[key]]: `${to}`}), {});
  const fallbackInstanceTypes = getFieldValue(fields.fallbackInstanceTypes);
  return {
    previousValue,
    involvesPool: !!pool || !!previous.pool,
    overrides,
    acceptValues,
    cancelValues: {[fields.instanceType]: previousValue},
    restoreValues: fallbackInstanceTypes !== undefined
      ? {[fields.fallbackInstanceTypes]: fallbackInstanceTypes}
      : {}
  };
}

/**
 * @param {*} disk - the Disk field's value
 * @param {Object} [pool] - the selected pool, if any
 * @returns {string|undefined} the error, or `undefined` when the disk fits
 */
export function getPoolDiskLimitError (disk, pool) {
  const limit = poolDisk(pool);
  if (limit === undefined || !isSet(disk) || Number.isNaN(Number(disk))) {
    return undefined;
  }
  if (Number(disk) > limit) {
    return `Maximum value is ${limit} for the selected pool`;
  }
  return undefined;
}
