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
import {Icon, Modal} from 'antd';
import classNames from 'classnames';
import {getSpotTypeName} from '../../../../../special/spot-instance-names';
import {isSet, POOL_OVERRIDE_KEYS} from '../../utilities/pool-overrides';
import styles from './pool-overrides.css';

export const POOL_OVERRIDES_TITLE =
  'The following parameters will be overridden by the pool settings';

const LABELS = {
  [POOL_OVERRIDE_KEYS.instanceType]: 'Node type',
  [POOL_OVERRIDE_KEYS.disk]: 'Disk',
  [POOL_OVERRIDE_KEYS.isSpot]: 'Price type',
  [POOL_OVERRIDE_KEYS.cloudRegionId]: 'Cloud Region',
  [POOL_OVERRIDE_KEYS.rescheduleRun]: 'Region reschedule'
};

function formatValue (key, value, {regions = [], provider} = {}) {
  if (!isSet(value)) {
    return undefined;
  }
  switch (key) {
    case POOL_OVERRIDE_KEYS.disk:
      return `${value} Gb`;
    case POOL_OVERRIDE_KEYS.isSpot:
      return getSpotTypeName(`${value}` === 'true', provider) || `${value}`;
    case POOL_OVERRIDE_KEYS.rescheduleRun:
      return value ? 'Enabled' : 'Disabled';
    case POOL_OVERRIDE_KEYS.cloudRegionId: {
      const region = (regions || []).find((r) => r && `${r.id}` === `${value}`);
      return region ? region.name : `${value}`;
    }
    default:
      return `${value}`;
  }
}

// The pool name stays on the value's line, cut short when the cell is too narrow.
function Value ({text, pool}) {
  return (
    <span className={styles.value}>
      <span className={styles.part}>{text}</span>
      {
        pool && pool.name && (
          <span
            className={classNames(styles.poolName, 'cp-text-not-important')}
            title={pool.name}
          >
            ({pool.name})
          </span>
        )
      }
    </span>
  );
}

/**
 * @param {Object} props
 * @param {{key: string, from: *, to: *}[]} props.overrides - from `getPoolOverrides`
 * @param {Object} [props.pool] - the pool being selected
 * @param {Object} [props.previousPool] - the pool the form had before, if any
 * @param {Object[]} [props.regions] - the cloud regions, to name a region id
 * @param {string} [props.provider] - the cloud provider, to name a price type
 */
export function PoolOverridesList ({overrides = [], pool, previousPool, regions, provider}) {
  const options = {regions, provider};
  return (
    <table className={styles.table}>
      <tbody>
        {
          overrides.map(({key, from, to}) => {
            const fromText = formatValue(key, from, options);
            const isInstanceType = key === POOL_OVERRIDE_KEYS.instanceType;
            return (
              <tr key={key} className={styles.row}>
                <td className={styles.label}>{LABELS[key] || key}:</td>
                <td
                  className={classNames(
                    styles.from,
                    {'cp-text-not-important': !fromText}
                  )}
                >
                  <Value
                    text={fromText || 'not set'}
                    pool={isInstanceType && fromText ? previousPool : undefined}
                  />
                </td>
                <td className={styles.arrow}>
                  <Icon type="arrow-right" />
                </td>
                <td>
                  <Value
                    text={formatValue(key, to, options)}
                    pool={isInstanceType ? pool : undefined}
                  />
                </td>
              </tr>
            );
          })
        }
      </tbody>
    </table>
  );
}

/**
 * Asks the user to accept the pool settings that differ from the form.
 *
 * @param {Object} options
 * @param {{key: string, from: *, to: *}[]} options.overrides
 * @param {Object} [options.pool]
 * @param {Object} [options.previousPool]
 * @param {Object[]} [options.regions]
 * @param {string} [options.provider]
 * @param {Function} options.onOk
 * @param {Function} [options.onCancel]
 */
export default function confirmPoolOverrides (options = {}) {
  const {overrides, pool, previousPool, regions, provider, onOk, onCancel} = options;
  return Modal.confirm({
    title: POOL_OVERRIDES_TITLE,
    width: 650,
    content: (
      <PoolOverridesList
        overrides={overrides}
        pool={pool}
        previousPool={previousPool}
        regions={regions}
        provider={provider}
      />
    ),
    okText: 'Accept',
    cancelText: 'Cancel',
    onOk,
    onCancel
  });
}
