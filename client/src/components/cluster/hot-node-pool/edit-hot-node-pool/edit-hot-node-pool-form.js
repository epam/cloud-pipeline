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
import SelectInput from './controls/SelectInput';
import CheckboxControl from './controls/CheckboxControl';
import ModeControl from './controls/ModeControl';
import PoolTypeControl from './controls/PoolTypeControl';
import ReservationScheduleControl from './controls/ReservationScheduleControl';
import ReservationSummary from './controls/ReservationSummary';
import ScheduleControls from './controls/ScheduleControls';
import DockerImagesControl from './controls/DockerImagesControl';
import LabelsControl from './controls/LabelsControl';
import FiltersControl from './controls/FiltersControl';
import CapacityBlockCandidatesControl from './controls/CapacityBlockCandidatesControl';
import InstanceDetails from '../instance-details';
import * as hints from '../hot-node-pool-hints';
import AWSRegionTag from '../../../special/AWSRegionTag';
import {getSpotTypeName} from '../../../special/spot-instance-names';
import {
  isReservationScheduled,
  getAllowedMlBlockInstanceTypes,
  sortByCoreCount,
  isCommitmentStartDayAllowed,
  isCommitmentEndDayAllowed,
  getMlBlockDurationSuggestions
} from './helpers';
import {ML_BLOCK_DEVELOPMENT_MODE_ERROR} from '../../../../utils/ml-block-development-guard';
import {
  DISK_MIN_SIZE,
  DISK_MAX_SIZE,
  COUNT_MIN_SIZE,
  MODE_DEFAULT,
  MODE_FUTURE_DATED,
  MODE_ML_BLOCK,
  POOL_TYPE_STANDARD,
  POOL_TYPE_SHAREABLE
} from './constants';
import styles from '../edit-hot-node-pool.css';

function RegionSelect ({regions, value, onChange, disabled, error, touched, label}) {
  const providers = [...(new Set(regions.map(r => r.provider)))];
  const data = providers.map(provider => ({
    provider,
    regions: regions.filter(r => r.provider === provider)
  }));
  return (
    <SelectInput
      label={label}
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

RegionSelect.defaultProps = {
  label: 'Region:'
};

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
              sortByCoreCount(group.instances, i => i.vcpu, i => i.name).map(instance => (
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

function PriceTypeSelect ({priceTypes, currentProvider, value, onChange, disabled, reservation}) {
  // `NodePoolValidator` rejects SPOT for either reservation mode. A `priceTypes` entry is a
  // boolean, `true` meaning spot, so dropping spot is `filter(pt => !pt)`.
  const availablePriceTypes = reservation ? priceTypes.filter(pt => !pt) : priceTypes;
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

// `index.js` passes a fresh inline `values` literal every render; that is what keeps
// mobx-react's shallow-prop check from skipping a re-render after an in-place mutation.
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
  allowedToolInstanceTypes,
  allowedInstanceTypesPending,
  mlBlockCandidatesMaxCount,
  priceTypes,
  currentProvider,
  roles,
  allowedModes,
  saveError,
  mlBlockInstanceTypes,
  mlBlockInstanceTypesPending,
  mlBlockInstanceTypesError,
  mlBlockOfferingsByCandidate,
  mlBlockOfferingsFullRefetchPending,
  mlBlockOfferingId,
  mlBlockCreationDisabledInDevelopment,
  onChange
}) {
  const providedModes = allowedModes && allowedModes.length > 0
    ? allowedModes
    : [MODE_DEFAULT, MODE_FUTURE_DATED, MODE_ML_BLOCK];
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
    commitmentStart,
    commitmentEnd,
    commitmentDurationDays,
    mlBlockCandidates
  } = values;
  const normalizedMode = mode || MODE_DEFAULT;
  const futureDated = normalizedMode === MODE_FUTURE_DATED;
  const mlBlock = normalizedMode === MODE_ML_BLOCK;
  // Both reservation modes reserve an absolute window rather than Default's weekly schedule.
  const reservation = futureDated || mlBlock;
  // A new ML Block pool's count/region/price type/instance type all come from the offering
  // it buys; an existing one has no offering card, so these are its only place to see them.
  const hideMlBlockConfigurationFields = mlBlock && !isExistingReservation;
  // The backend refuses a pool whose instance type is not on the user's allowed list.
  const allowedMlBlockInstanceTypes = mlBlock
    ? getAllowedMlBlockInstanceTypes(mlBlockInstanceTypes, allowedToolInstanceTypes)
    : [];
  // ML Block's duration error carries the nearest valid values as links, so it is a node rather
  // than the plain string every other field's error is.
  const mlBlockDurationError = mlBlock ? validation.commitmentDurationDays : undefined;
  const mlBlockDurationSuggestions = mlBlockDurationError
    ? getMlBlockDurationSuggestions(commitmentDurationDays)
    : {};
  const mlBlockDurationLinks = [
    mlBlockDurationSuggestions.previous,
    mlBlockDurationSuggestions.next
  ].filter(value => value !== undefined);
  const mlBlockDurationErrorNode = mlBlockDurationError ? (
    <span>
      {mlBlockDurationError}
      {
        mlBlockDurationLinks.map(value => (
          <a
            key={value}
            className={styles.mlBlockDurationSuggestion}
            onClick={() => onChange('commitmentDurationDays', value)}
          >
            {`Set it to ${value}`}
          </a>
        ))
      }
    </span>
  ) : undefined;
  // A loaded pool's mode may not be one `allowedModes` offers - a NODE_POOL_MANAGER edits the
  // Default pools it owns; without an option of its own the Select would show the wire value.
  const modes = providedModes.includes(normalizedMode)
    ? providedModes
    : [...providedModes, normalizedMode];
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
      {/* `updateNodePoolQuery` sets `pool_type`, and `validateReservationPoolUpdate` does
          not freeze it, so an existing pool's type is editable. */}
      <PoolTypeControl
        value={poolType || POOL_TYPE_STANDARD}
        disabled={disabled}
        hint={hints.poolTypeHint}
        onChange={value => onChange('poolType', value)}
      />
      {/* Shown even where there is nothing to choose: the pool's kind is invisible without it. */}
      <ModeControl
        modes={modes}
        value={normalizedMode}
        disabled={disabled || readOnly || modes.length === 1}
        hint={hints.modeHint}
        onChange={value => onChange('mode', value)}
      />
      <div className={classNames(styles.sectionHeader, 'cp-divider', 'bottom')}>
        <h2>{mlBlock ? 'ML Block' : 'Schedule'}</h2>
      </div>
      {
        mlBlock && mlBlockCreationDisabledInDevelopment && !isExistingReservation ? (
          <Alert
            className={styles.developmentNotice}
            type="info"
            message={ML_BLOCK_DEVELOPMENT_MODE_ERROR}
            description={
              'A capacity block is bought whole and its up-front fee is non-refundable, ' +
              'so a development or test build never sends the purchase.'
            }
          />
        ) : null
      }
      {
        reservation ? (
          isExistingReservation ? (
            isReservationScheduled(reservationStartDate, reservationEndDate) ? (
              <ReservationSummary
                start={reservationStartDate}
                end={reservationEndDate}
              />
            ) : (
              // Shows the originally-requested window; the control itself carries the notice
              // for the reservation's current status.
              <ReservationScheduleControl
                mode={mode}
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
            <ReservationScheduleControl
              mode={mode}
              start={commitmentStart}
              end={commitmentEnd}
              durationDays={commitmentDurationDays}
              disabled={disabled}
              startError={validation.commitmentStart}
              endError={validation.commitmentEnd}
              durationError={mlBlock ? mlBlockDurationErrorNode : validation.commitmentDurationDays}
              touched={
                touched.commitmentStart || touched.commitmentEnd ||
                touched.commitmentDurationDays
              }
              startHint={mlBlock ? hints.mlBlockSearchFromHint : hints.searchFromHint}
              endHint={mlBlock ? undefined : hints.searchUntilHint}
              durationHint={
                mlBlock ? hints.mlBlockCommitmentDurationHint : hints.commitmentDurationHint
              }
              disabledStartDate={day => !isCommitmentStartDayAllowed(day, mode)}
              disabledEndDate={
                day => !isCommitmentEndDayAllowed(day, commitmentStart, commitmentDurationDays)
              }
              onChangeStart={value => onChange('commitmentStart', value)}
              onChangeEnd={value => onChange('commitmentEnd', value)}
              onChangeDuration={value => onChange('commitmentDurationDays', value)}
            >
              {
                mlBlock ? (
                  // One wrapper: React 15 has no `Fragment` to hold both controls.
                  <div>
                    <RegionSelect
                      label="Search in region:"
                      regions={regions}
                      value={region}
                      onChange={value => onChange('region', value)}
                      disabled={disabled || readOnly}
                      error={validation.region}
                      touched={touched.region}
                    />
                    <CapacityBlockCandidatesControl
                      candidates={mlBlockCandidates}
                      instanceTypes={allowedMlBlockInstanceTypes}
                      instanceTypesPending={
                        mlBlockInstanceTypesPending || allowedInstanceTypesPending
                      }
                      noAllowedInstanceTypes={
                        (mlBlockInstanceTypes || []).length > 0 &&
                        allowedMlBlockInstanceTypes.length === 0
                      }
                      maxCandidates={mlBlockCandidatesMaxCount}
                      instanceTypesError={mlBlockInstanceTypesError}
                      offeringsByCandidate={mlBlockOfferingsByCandidate}
                      fullRefetchPending={mlBlockOfferingsFullRefetchPending}
                      selectedOfferingId={mlBlockOfferingId}
                      disabled={disabled}
                      readOnly={readOnly}
                      // One error slot: a candidate problem comes first, since it blocks
                      // picking an offering at all.
                      error={validation.mlBlockCandidates || validation.mlBlockOffering}
                      touched={touched.mlBlockCandidates || touched.mlBlockOffering}
                      onAdd={() => onChange('mlBlockCandidates', {action: 'add'})}
                      onRemove={id => onChange('mlBlockCandidates', {action: 'remove', id})}
                      onChange={(id, field, value) => onChange(
                        'mlBlockCandidates', {action: 'update', id, field, value}
                      )}
                      onSelectOffering={offeringId => onChange('mlBlockOffering', offeringId)}
                      onRetryInstanceTypes={() => onChange('mlBlockInstanceTypesRetry')}
                    />
                  </div>
                ) : null
              }
            </ReservationScheduleControl>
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
        // The refusal the API answered the last CREATE/SAVE with, kept on screen while
        // the user corrects the form and tries again.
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
        reservation ? null : (
          <CheckboxControl
            label="Autoscaled:"
            checked={autoscaled}
            onChange={e => onChange('autoscaled', e.target.checked)}
            // A shareable pool cannot be autoscaled; one stored that way may still be unchecked.
            disabled={disabled || (poolType === POOL_TYPE_SHAREABLE && !autoscaled)}
            hint={hints.autoScaledHint}
          />
        )
      }
      {
        hideMlBlockConfigurationFields ? null : (
          <RegionSelect
            regions={regions}
            value={region}
            onChange={value => onChange('region', value)}
            // In ML Block mode the "Search in region" control above sets this value instead - but
            // only for a new pool, which is where that control renders and why the next two lines
            // test `!isExistingReservation`.
            disabled={disabled || readOnly || mlBlock}
            error={mlBlock && !isExistingReservation ? undefined : validation.region}
            touched={mlBlock && !isExistingReservation ? undefined : touched.region}
          />
        )
      }
      {
        hideMlBlockConfigurationFields ? null : (
          <InstanceTypeSelect
            instanceTypes={instanceTypes}
            allowedInstanceTypes={allowedInstanceTypes}
            value={instanceType}
            onChange={value => onChange('instanceType', value)}
            // ML Block mode fills this from the selected offering, never from the user.
            disabled={disabled || allowedInstanceTypesPending || readOnly || mlBlock}
            error={validation.instanceType}
            touched={touched.instanceType}
          />
        )
      }
      {
        autoscaled || hideMlBlockConfigurationFields ? null : (
          isExistingReservation && !count && reservationInstanceCount != null ? (
            // `count` stays 0 until the reservation is activated, so the reserved amount comes
            // from the matched record, as the pool card does.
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
              // `validateReservationPoolUpdate` rejects a `count` change on a reservation pool -
              // narrower than `readOnly={!isNew}`, so do not fold it in. An ML Block pool's
              // count comes from the offering it bought.
              // A new future-dated pool has no vCPU floor to honour until a type is chosen.
              disabled={
                disabled || isExistingReservation || mlBlock ||
                (futureDated && !instanceType)
              }
              // Deliberately not the vCPU floor: `rc-input-number` clamps its own display to a
              // raised `min` without firing `onChange`, so the box would disagree with `count`.
              min={COUNT_MIN_SIZE}
              error={validation.count}
              touched={touched.count}
            />
          )
        )
      }
      {
        autoscaled && !reservation ? (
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
        autoscaled && !reservation ? (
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
        autoscaled && !reservation ? (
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
        autoscaled && !reservation ? (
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
        autoscaled && !reservation ? (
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
      {
        hideMlBlockConfigurationFields ? null : (
          <PriceTypeSelect
            priceTypes={priceTypes}
            currentProvider={currentProvider}
            value={spot}
            onChange={value => onChange('spot', value)}
            // `validateReservationPoolUpdate` rejects a `priceType` change on a reservation pool,
            // and SPOT being rejected outright leaves On-demand the only value in either mode.
            disabled={
              disabled || allowedInstanceTypesPending || readOnly ||
              isExistingReservation || reservation
            }
            reservation={reservation}
          />
        )
      }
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
  // MobX wraps a `Remote`'s value in an ObservableArray, which fails `PropTypes.array`.
  allowedInstanceTypes: PropTypes.oneOfType([PropTypes.array, PropTypes.object]),
  allowedToolInstanceTypes: PropTypes.oneOfType([PropTypes.array, PropTypes.object]),
  allowedInstanceTypesPending: PropTypes.bool,
  mlBlockCandidatesMaxCount: PropTypes.number,
  priceTypes: PropTypes.array,
  currentProvider: PropTypes.string,
  roles: PropTypes.object,
  allowedModes: PropTypes.arrayOf(PropTypes.string),
  saveError: PropTypes.string,
  // MobX wraps a `Remote`'s value in an ObservableArray, which fails `PropTypes.array`.
  mlBlockInstanceTypes: PropTypes.oneOfType([PropTypes.array, PropTypes.object]),
  mlBlockInstanceTypesPending: PropTypes.bool,
  mlBlockInstanceTypesError: PropTypes.string,
  mlBlockOfferingsByCandidate: PropTypes.object,
  mlBlockOfferingsFullRefetchPending: PropTypes.bool,
  mlBlockOfferingId: PropTypes.oneOfType([PropTypes.string, PropTypes.number]),
  mlBlockCreationDisabledInDevelopment: PropTypes.bool,
  onChange: PropTypes.func
};

export default observer(EditHotNodePoolForm);
