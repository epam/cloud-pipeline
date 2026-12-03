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

import React from 'react';
import PropTypes from 'prop-types';
import {observer} from 'mobx-react';
import {Alert, Select} from 'antd';
import classNames from 'classnames';
import StringInput from './controls/StringInput';
import JsonInput from './controls/JsonInput';
import SelectInput from './controls/SelectInput';
import CheckboxControl from './controls/CheckboxControl';
import ModeControl from './controls/ModeControl';
import PoolTypeControl from './controls/PoolTypeControl';
import ReservationScheduleControl from './controls/ReservationScheduleControl';
import ReservationSummary, {isReservationScheduled} from './controls/ReservationSummary';
import ScheduleControls from './controls/ScheduleControls';
import DockerImagesControl from './controls/DockerImagesControl';
import LabelsControl from './controls/LabelsControl';
import FiltersControl from './controls/FiltersControl';
import InstanceDetails from '../instance-details';
import * as hints from '../hot-node-pool-hints';
import AWSRegionTag from '../../../special/AWSRegionTag';
import {getSpotTypeName} from '../../../special/spot-instance-names';
import {
  DISK_MIN_SIZE,
  DISK_MAX_SIZE,
  COUNT_MIN_SIZE,
  MODE_DEFAULT,
  MODE_FUTURE_DATED,
  POOL_TYPE_STANDARD,
  POOL_TYPE_SHAREABLE
} from './constants';
import styles from '../edit-hot-node-pool.css';

function RegionSelect ({regions, value, onChange, disabled, error, touched}) {
  const providers = [...(new Set(regions.map(r => r.provider)))];
  const data = providers.map(provider => ({
    provider,
    regions: regions.filter(r => r.provider === provider)
  }));
  return (
    <SelectInput
      label="Region:"
      showSearch
      value={value ? `${value}` : undefined}
      onChange={onChange}
      disabled={disabled}
      placeholder="Region"
      filterOption={(input, option) =>
        option.props.title.toLowerCase().indexOf(input.toLowerCase()) >= 0
      }
      error={error}
      touched={touched}
    >
      {
        data.map(({provider, regions: providerRegions}) => (
          <Select.OptGroup key={provider} label={provider}>
            {
              providerRegions.map(region => (
                <Select.Option
                  key={region.id}
                  value={`${region.id}`}
                  title={region.name}
                >
                  <AWSRegionTag regionId={region.id} />
                  <span>{region.name}</span>
                </Select.Option>
              ))
            }
          </Select.OptGroup>
        ))
      }
    </SelectInput>
  );
}

function InstanceTypeSelect ({
  instanceTypes,
  allowedInstanceTypes,
  value,
  onChange,
  disabled,
  error,
  touched
}) {
  return (
    <SelectInput
      label="Instance Type:"
      showSearch
      value={value}
      onChange={onChange}
      disabled={disabled}
      placeholder="Instance type"
      filterOption={(input, option) =>
        option.props.value.toLowerCase().indexOf(input.toLowerCase()) >= 0
      }
      error={error}
      touched={touched}
    >
      {
        instanceTypes.map(group => (
          <Select.OptGroup key={group.family} label={group.family}>
            {
              group.instances.map(instance => (
                <Select.Option
                  key={instance.sku}
                  value={instance.name}
                  title={instance.name}
                >
                  <InstanceDetails
                    instance={instance.name}
                    instances={allowedInstanceTypes}
                  />
                </Select.Option>
              ))
            }
          </Select.OptGroup>
        ))
      }
    </SelectInput>
  );
}

function PriceTypeSelect ({priceTypes, currentProvider, value, onChange, disabled, futureDated}) {
  // `NodePoolValidator` rejects a `SPOT` price type for a capacity reservation, so the
  // option is not offered in future-dated mode.
  const availablePriceTypes = futureDated ? priceTypes.filter(pt => !pt) : priceTypes;
  return (
    <SelectInput
      label="Price type:"
      showSearch
      value={value}
      onChange={onChange}
      disabled={disabled}
      placeholder="Price type"
      filterOption={(input, option) =>
        option.props.value.toLowerCase().indexOf(input.toLowerCase()) >= 0
      }
    >
      {
        availablePriceTypes.map(priceType => (
          <Select.Option
            key={priceType ? 'SPOT' : 'ON_DEMAND'}
            value={priceType ? 'SPOT' : 'ON_DEMAND'}
            title={getSpotTypeName(priceType, currentProvider)}
          >
            {getSpotTypeName(priceType, currentProvider)}
          </Select.Option>
        ))
      }
    </SelectInput>
  );
}

// `values` is a fresh inline literal on every render of index.js, which is what stops
// mobx-react's shallow-prop check from skipping a re-render after an in-place array mutation.
function EditHotNodePoolForm ({
  values,
  validation,
  touched,
  disabled,
  readOnly,
  isExistingReservation,
  reservationStartDate,
  reservationEndDate,
  reservationRequestedStartDate,
  reservationRequestedEndDate,
  reservationCommitmentDurationDays,
  reservationInstanceCount,
  reservationStatus,
  regions,
  instanceTypes,
  allowedInstanceTypes,
  allowedInstanceTypesPending,
  priceTypes,
  currentProvider,
  roles,
  allowedModes,
  saveError,
  onChange
}) {
  const modes = allowedModes && allowedModes.length > 0
    ? allowedModes
    : [MODE_DEFAULT, MODE_FUTURE_DATED];
  const {
    mode,
    poolType,
    name,
    autoscaled,
    count,
    minSize,
    maxSize,
    scaleUpThreshold,
    scaleDownThreshold,
    scaleStep,
    region,
    spot,
    instanceType,
    disk,
    dockerImages,
    labels,
    schedule,
    filters,
    amiConfiguration,
    launchConfig,
    commitmentStart,
    commitmentEnd,
    commitmentDurationDays
  } = values;
  const currentMode = mode || MODE_DEFAULT;
  const futureDated = currentMode === MODE_FUTURE_DATED;
  // An existing pool's mode may be one the caller does not offer - a NODE_POOL_MANAGER is
  // offered future-dated alone, yet edits the Default pools it owns. Without an option of
  // its own the Select falls back to showing the raw wire value.
  const modeOptions = modes.includes(currentMode) ? modes : [currentMode, ...modes];
  const shareable = (poolType || POOL_TYPE_STANDARD) === POOL_TYPE_SHAREABLE;
  return (
    <div>
      <StringInput
        label="Pool name:"
        value={name}
        onChange={value => onChange('name', value)}
        disabled={disabled}
        error={validation.name}
        touched={touched.name}
      />
      {/* `updateNodePoolQuery` sets `pool_type`, and `validateReservationPoolUpdate` does not
          freeze it, so an existing pool's type is editable - hence no `readOnly` here. */}
      <PoolTypeControl
        value={poolType || POOL_TYPE_STANDARD}
        disabled={disabled}
        hint={hints.poolTypeHint}
        onChange={value => onChange('poolType', value)}
      />
      {/* Shown even where there is nothing to choose: the pool's kind is invisible without it. */}
      <ModeControl
        modes={modeOptions}
        value={currentMode}
        disabled={disabled || readOnly || modes.length === 1}
        hint={hints.modeHint}
        onChange={value => onChange('mode', value)}
      />
      <div className={classNames(styles.sectionHeader, 'cp-divider', 'bottom')}>
        <h2>Schedule</h2>
      </div>
      {
        futureDated ? (
          isExistingReservation ? (
            isReservationScheduled(reservationStartDate, reservationEndDate) ? (
              // Granted window: show as read-only text.
              <ReservationSummary
                start={reservationStartDate}
                end={reservationEndDate}
              />
            ) : (
              // Not yet scheduled: the requested window, read-only. The control itself
              // carries the notice for the reservation's status.
              <ReservationScheduleControl
                start={reservationRequestedStartDate}
                end={reservationRequestedEndDate}
                durationDays={reservationCommitmentDurationDays}
                disabled
                reservationStatus={reservationStatus}
                onChangeStart={() => {}}
                onChangeEnd={() => {}}
                onChangeDuration={() => {}}
              />
            )
          ) : (
            // New pool: editable controls.
            <ReservationScheduleControl
              start={commitmentStart}
              end={commitmentEnd}
              durationDays={commitmentDurationDays}
              disabled={disabled}
              startError={validation.commitmentStart}
              endError={validation.commitmentEnd}
              durationError={validation.commitmentDurationDays}
              touched={
                touched.commitmentStart || touched.commitmentEnd ||
                touched.commitmentDurationDays
              }
              startHint={hints.searchFromHint}
              endHint={hints.searchUntilHint}
              durationHint={hints.commitmentDurationHint}
              onChangeStart={value => onChange('commitmentStart', value)}
              onChangeEnd={value => onChange('commitmentEnd', value)}
              onChangeDuration={value => onChange('commitmentDurationDays', value)}
            />
          )
        ) : (
          <ScheduleControls
            schedule={schedule}
            error={validation.schedule}
            touched={touched.schedule}
            disabled={disabled}
            onAdd={() => onChange('schedule', {action: 'add'})}
            onChange={id => payload => onChange('schedule', {action: 'update', id, payload})}
            onRemove={id => () => onChange('schedule', {action: 'remove', id})}
          />
        )
      }
      {
        // The refusal the API answered the last CREATE/SAVE with. Here rather than as a
        // toast, so it stays on screen while the user corrects the form and tries again.
        saveError ? (
          <Alert
            className={styles.saveError}
            type="error"
            message={saveError}
          />
        ) : null
      }
      <div className={classNames(styles.sectionHeader, 'cp-divider', 'bottom')}>
        <h2>Configuration</h2>
      </div>
      {
        futureDated ? null : (
          <CheckboxControl
            label="Autoscaled:"
            checked={autoscaled}
            onChange={e => onChange('autoscaled', e.target.checked)}
            disabled={disabled}
            hint={hints.autoScaledHint}
          />
        )
      }
      {
        autoscaled ? null : (
          isExistingReservation && !count && reservationInstanceCount != null ? (
            // The pool's `count` stays 0 until the reservation activates, so the reserved
            // amount comes from the reservation record until the pool reports nodes.
            <div className={styles.formRow}>
              <span className={styles.label}>Nodes count:</span>
              <span>{`${count || 0} out of ${reservationInstanceCount}`}</span>
            </div>
          ) : (
            <StringInput
              type="number"
              label="Nodes count:"
              value={count}
              onChange={value => onChange('count', value)}
              // `validateReservationPoolUpdate` rejects a changed `count` on a reservation
              // pool. Narrower than `readOnly={!isNew}`, so not foldable into it.
              disabled={disabled || isExistingReservation}
              min={COUNT_MIN_SIZE}
              error={validation.count}
              touched={touched.count}
            />
          )
        )
      }
      {
        autoscaled && !futureDated ? (
          <StringInput
            type="number"
            label="Min Size:"
            value={minSize}
            onChange={value => onChange('minSize', value)}
            disabled={disabled}
            min={1}
            hint={hints.minSizeHint}
            error={validation.minSize}
            touched={touched.minSize}
            style={{paddingLeft: 10}}
          />
        ) : null
      }
      {
        autoscaled && !futureDated ? (
          <StringInput
            type="number"
            label="Max Size:"
            value={maxSize}
            onChange={value => onChange('maxSize', value)}
            disabled={disabled}
            min={1}
            hint={hints.maxSizeHint}
            error={validation.maxSize}
            touched={touched.maxSize}
            style={{paddingLeft: 10}}
          />
        ) : null
      }
      {
        autoscaled && !futureDated ? (
          <StringInput
            type="number"
            label="Scale Up Threshold:"
            value={scaleUpThreshold}
            onChange={value => onChange('scaleUpThreshold', value)}
            disabled={disabled}
            min={0}
            max={100}
            hint={hints.scaleUpThresholdHint}
            error={validation.scaleUpThreshold}
            touched={touched.scaleUpThreshold}
            style={{paddingLeft: 10}}
          />
        ) : null
      }
      {
        autoscaled && !futureDated ? (
          <StringInput
            type="number"
            label="Scale Down Threshold:"
            value={scaleDownThreshold}
            onChange={value => onChange('scaleDownThreshold', value)}
            disabled={disabled}
            min={0}
            max={100}
            hint={hints.scaleDownThresholdHint}
            error={validation.scaleDownThreshold}
            touched={touched.scaleDownThreshold}
            style={{paddingLeft: 10}}
          />
        ) : null
      }
      {
        autoscaled && !futureDated ? (
          <StringInput
            type="number"
            label="Scale Step:"
            value={scaleStep}
            onChange={value => onChange('scaleStep', value)}
            disabled={disabled}
            min={0}
            max={100}
            hint={hints.scaleStepHint}
            error={validation.scaleStep}
            touched={touched.scaleStep}
            style={{paddingLeft: 10}}
          />
        ) : null
      }
      <RegionSelect
        regions={regions}
        value={region}
        onChange={value => onChange('region', value)}
        disabled={disabled || readOnly}
        error={validation.region}
        touched={touched.region}
      />
      <PriceTypeSelect
        priceTypes={priceTypes}
        currentProvider={currentProvider}
        value={spot}
        onChange={value => onChange('spot', value)}
        // `validateReservationPoolUpdate` rejects a changed `priceType` on a reservation
        // pool, and `NodePoolValidator` rejects SPOT for one at all - leaving On-demand as
        // the only legal value in future-dated mode, hence both conjuncts.
        disabled={
          disabled || allowedInstanceTypesPending || readOnly ||
          isExistingReservation || futureDated
        }
        futureDated={futureDated}
      />
      <InstanceTypeSelect
        instanceTypes={instanceTypes}
        allowedInstanceTypes={allowedInstanceTypes}
        value={instanceType}
        onChange={value => onChange('instanceType', value)}
        disabled={disabled || allowedInstanceTypesPending || readOnly}
        error={validation.instanceType}
        touched={touched.instanceType}
      />
      <StringInput
        type="number"
        label="Disk:"
        value={disk}
        onChange={value => onChange('disk', value)}
        disabled={disabled || readOnly}
        min={DISK_MIN_SIZE}
        max={DISK_MAX_SIZE}
        error={validation.disk}
        touched={touched.disk}
      />
      <DockerImagesControl
        dockerImages={dockerImages}
        disabled={disabled}
        readOnly={readOnly}
        error={validation.dockerImages}
        touched={touched.dockerImages}
        onChange={id => image => onChange('dockerImages', {action: 'update', id, image})}
        onRemove={id => () => onChange('dockerImages', {action: 'remove', id})}
        onAdd={() => onChange('dockerImages', {action: 'add'})}
      />
      <LabelsControl
        labels={labels}
        disabled={disabled}
        readOnly={readOnly}
        error={validation.labelsError}
        onAdd={() => onChange('labels', {action: 'add'})}
        onRemove={key => () => onChange('labels', {action: 'remove', key})}
        onChangeName={key => event => onChange('labels', {
          action: 'update', key, field: 'name', value: event.target.value
        })}
        onChangeValue={key => event => onChange('labels', {
          action: 'update', key, field: 'value', value: event.target.value
        })}
        onChangeMonitored={key => event => onChange('labels', {
          action: 'update', key, field: 'monitored', value: event.target.checked
        })}
      />
      <JsonInput
        label="AMI Configuration:"
        value={amiConfiguration}
        onChange={value => onChange('amiConfiguration', value)}
        // `validateReservationPoolUpdate` rejects a changed `amiConfiguration` on a
        // reservation pool, but an update of a Default pool's is accepted - so this is
        // `isExistingReservation` rather than `readOnly`, as `count` and `priceType` are.
        disabled={disabled || isExistingReservation}
        hint={hints.amiConfigurationHint}
        error={validation.amiConfiguration}
        touched={touched.amiConfiguration}
      />
      {
        // `resolveLaunchConfig` returns null for any pool type but SHAREABLE_NODE, so what
        // another type sent would be accepted and then discarded. Offered in every mode, and
        // on an existing pool - the backend accepts an update of it.
        shareable ? (
          <JsonInput
            label="Launch configuration:"
            value={launchConfig}
            onChange={value => onChange('launchConfig', value)}
            disabled={disabled}
            hint={hints.launchConfigHint}
            error={validation.launchConfig}
            touched={touched.launchConfig}
          />
        ) : null
      }
      <div className={classNames(styles.sectionHeader, 'cp-divider', 'bottom')}>
        <h2>Filters</h2>
      </div>
      <FiltersControl
        roles={roles}
        disabled={disabled}
        filters={filters}
        error={validation.filters}
        touched={touched.filters}
        onChange={value => onChange('filters', value)}
      />
    </div>
  );
}

EditHotNodePoolForm.propTypes = {
  values: PropTypes.object,
  validation: PropTypes.object,
  touched: PropTypes.object,
  disabled: PropTypes.bool,
  readOnly: PropTypes.bool,
  isExistingReservation: PropTypes.bool,
  reservationStartDate: PropTypes.string,
  reservationEndDate: PropTypes.string,
  reservationRequestedStartDate: PropTypes.string,
  reservationRequestedEndDate: PropTypes.string,
  reservationCommitmentDurationDays: PropTypes.oneOfType([PropTypes.string, PropTypes.number]),
  reservationInstanceCount: PropTypes.number,
  reservationStatus: PropTypes.string,
  regions: PropTypes.array,
  instanceTypes: PropTypes.array,
  // MobX wraps a Remote's resolved value in an ObservableArray, which fails a
  // strict PropTypes.array (Array.isArray) check despite behaving as one.
  allowedInstanceTypes: PropTypes.oneOfType([PropTypes.array, PropTypes.object]),
  allowedInstanceTypesPending: PropTypes.bool,
  priceTypes: PropTypes.array,
  currentProvider: PropTypes.string,
  roles: PropTypes.object,
  allowedModes: PropTypes.arrayOf(PropTypes.string),
  saveError: PropTypes.string,
  onChange: PropTypes.func
};

export default observer(EditHotNodePoolForm);
