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
import {inject, observer} from 'mobx-react';
import {computed} from 'mobx';
import {Button, Modal, Tabs} from 'antd';
import EditHotNodePoolForm from './edit-hot-node-pool-form';
import PermissionsForm from '../../../roleModel/PermissionsForm';
import {
  getValidationErrors as computeValidationErrors,
  isModified as checkModified,
  buildPoolPayload,
  buildSchedulePayload,
  buildRunOwnerFilter,
  formatJson,
  getReservationDisplayInstanceCount,
  getCapacityReservationStatus
} from './helpers';
import {mapFilters} from '../filters-control';
import AllowedInstanceTypes from '../../../../models/utils/AllowedInstanceTypes';
import Roles from '../../../../models/user/Roles';
import {
  MODE_DEFAULT,
  MODE_FUTURE_DATED,
  POOL_TYPE_STANDARD,
  POOL_TYPE_SHAREABLE,
  SECONDS_PER_DAY
} from './constants';
import styles from '../edit-hot-node-pool.css';

const TAB_INFO = 'info';
const TAB_PERMISSIONS = 'permissions';

@inject('awsRegions')
@observer
class EditHotNodePool extends React.Component {
  state = {
    activeTab: TAB_INFO,
    mode: MODE_DEFAULT,
    poolType: POOL_TYPE_STANDARD,
    initialPoolType: POOL_TYPE_STANDARD,
    commitmentStart: undefined,
    commitmentEnd: undefined,
    commitmentDurationDays: undefined,
    isExistingReservation: false,
    reservationStartDate: undefined,
    reservationEndDate: undefined,
    reservationRequestedStartDate: undefined,
    reservationRequestedEndDate: undefined,
    reservationCommitmentDurationDays: undefined,
    reservationInstanceCount: undefined,
    reservationStatus: undefined,
    modified: false,
    valid: true,
    saveError: undefined,
    disk: undefined,
    initialDisk: undefined,
    instanceType: undefined,
    initialInstanceType: undefined,
    dockerImages: [],
    initialDockerImages: [],
    labels: [],
    schedule: [],
    initialSchedule: [],
    count: undefined,
    initialCount: undefined,
    spot: undefined,
    initialSpot: undefined,
    prevSpot: undefined,
    amiConfiguration: undefined,
    initialAmiConfiguration: undefined,
    launchConfig: undefined,
    initialLaunchConfig: undefined,
    name: undefined,
    initialName: undefined,
    region: undefined,
    initialRegion: undefined,
    prevRegion: undefined,
    filters: undefined,
    initialFilters: undefined,
    allowedInstanceTypes: [],
    allowedPriceTypes: ['SPOT', 'ON_DEMAND'],
    allowedInstanceTypesPending: false,
    autoscaled: false,
    initialAutoScaled: false,
    minSize: undefined,
    initialMinSize: undefined,
    maxSize: undefined,
    initialMaxSize: undefined,
    scaleDownThreshold: undefined,
    initialScaleDownThreshold: undefined,
    scaleUpThreshold: undefined,
    initialScaleUpThreshold: undefined,
    scaleStep: undefined,
    initialScaleStep: undefined,
    validation: {
      amiConfiguration: undefined,
      launchConfig: undefined,
      disk: undefined,
      instanceType: undefined,
      dockerImages: undefined,
      schedule: undefined,
      count: undefined,
      name: undefined,
      region: undefined,
      filters: undefined,
      minSize: undefined,
      maxSize: undefined,
      scaleDownThreshold: undefined,
      scaleUpThreshold: undefined,
      scaleStep: undefined,
      commitmentStart: undefined,
      commitmentEnd: undefined,
      commitmentDurationDays: undefined
    },
    touched: {
      amiConfiguration: false,
      launchConfig: false,
      disk: false,
      instanceType: false,
      dockerImages: false,
      schedule: false,
      count: false,
      name: false,
      region: false,
      filters: false,
      minSize: false,
      maxSize: false,
      scaleDownThreshold: undefined,
      scaleUpThreshold: undefined,
      scaleStep: undefined,
      commitmentStart: undefined,
      commitmentEnd: undefined,
      commitmentDurationDays: undefined
    }
  };

  roles = new Roles();

  componentDidMount () {
    this.updateFromProps();
  }

  componentDidUpdate (prevProps, prevState, snapshot) {
    if (prevProps.visible !== this.props.visible && this.props.visible) {
      this.roles.fetch();
      this.updateFromProps();
    }
    this.updateInstanceTypes();
  }

  onTabChange = (activeTab) => this.setState({activeTab});

  get instanceTypes () {
    const {allowedInstanceTypes} = this.state;
    const families = [...(new Set(allowedInstanceTypes.map(i => i.instanceFamily)))];
    return families.map(family => ({
      family,
      instances: allowedInstanceTypes.filter(i => i.instanceFamily === family)
    }));
  }

  get priceTypes () {
    const {allowedPriceTypes} = this.state;
    return allowedPriceTypes.map(p => /^spot$/i.test(p));
  }

  @computed
  get regions () {
    const {awsRegions} = this.props;
    if (awsRegions.loaded) {
      return (awsRegions.value || []).map(r => r);
    }
    return [];
  }

  get currentRegion () {
    const {region} = this.state;
    if (region) {
      return this.regions.find(r => r.id === Number(region));
    }
    return undefined;
  }

  get currentProvider () {
    if (this.currentRegion) {
      return this.currentRegion.provider;
    }
    return undefined;
  }

  get defaultMode () {
    const {allowedModes} = this.props;
    return (allowedModes || [])[0] || MODE_DEFAULT;
  }

  updateFromProps = () => {
    const {pool, currentUserName} = this.props;
    if (pool) {
      const {
        instanceDisk: disk,
        instanceType,
        dockerImages = [],
        schedule: scheduleObj = {},
        count,
        priceType,
        amiConfiguration,
        launchConfig,
        instanceImage,
        name,
        regionId,
        filter: filters,
        autoscaled,
        minSize,
        maxSize,
        scaleDownThreshold,
        scaleUpThreshold,
        scaleStep,
        kubeLabels: labels = {},
        isCapacityReservation,
        poolType: poolPoolTypeRaw,
        startDate: reservationStartDate,
        endDate: reservationEndDate
      } = pool;
      const {
        scheduleEntries: schedule = []
      } = scheduleObj;
      // `isCapacityReservation` is the backend entity's own flag and the only
      // reliable signal that a loaded pool is a reservation pool.
      const mode = isCapacityReservation ? MODE_FUTURE_DATED : MODE_DEFAULT;
      // `poolType` applies to every pool, so it is read regardless of mode. The wire value
      // and the client constant are the same literal, so this is a validated passthrough.
      const poolType = [POOL_TYPE_STANDARD, POOL_TYPE_SHAREABLE].includes(poolPoolTypeRaw)
        ? poolPoolTypeRaw
        : POOL_TYPE_STANDARD;
      // Used as loaded: rebuilding it from `currentUserName` would rewrite another user's
      // pool to whoever opened it.
      const mappedFilters = mapFilters(filters);
      // A legacy pool's image arrives in the deprecated `instanceImage`, shown as the `ami`
      // key. `instance_image` survives every update, so this is the stored value too.
      const amiConfigurationText = amiConfiguration || !instanceImage
        ? formatJson(amiConfiguration)
        : formatJson({ami: instanceImage});
      const {reservations} = this.props;
      const matchedReservation = isCapacityReservation && reservations
        ? reservations.find(r => r.nodePoolId === pool.id)
        : undefined;
      this.setState({
        // Reopening the modal returns to the form, whichever tab was left showing.
        activeTab: TAB_INFO,
        saveError: undefined,
        mode,
        poolType,
        initialPoolType: poolType,
        commitmentStart: undefined,
        commitmentEnd: undefined,
        commitmentDurationDays: undefined,
        isExistingReservation: !!isCapacityReservation,
        reservationStartDate,
        reservationEndDate,
        reservationRequestedStartDate: matchedReservation
          ? matchedReservation.requestedStartDate
          : undefined,
        reservationRequestedEndDate: matchedReservation
          ? matchedReservation.requestedEndDate
          : undefined,
        reservationCommitmentDurationDays: matchedReservation &&
          matchedReservation.commitmentDuration != null
          ? Math.round(matchedReservation.commitmentDuration / SECONDS_PER_DAY)
          : undefined,
        reservationInstanceCount: getReservationDisplayInstanceCount(matchedReservation),
        // The record owns its lifecycle: it may equally be cancelled, failed, finished or
        // already scheduled, so the notice cannot assume the pool is still waiting.
        reservationStatus: getCapacityReservationStatus(pool, matchedReservation),
        disk,
        initialDisk: disk,
        instanceType,
        initialInstanceType: instanceType,
        dockerImages: dockerImages.slice().map((image, id) => ({image, id, removed: false})),
        initialDockerImages: dockerImages.slice(),
        labels: Object.entries(labels || {}).map(([key, value]) => ({
          key,
          name: key,
          ...value
        })),
        schedule: schedule.slice().map((s, i) => ({...s, id: i})),
        initialSchedule: schedule.slice().map(sc => ({...sc})),
        count,
        initialCount: count,
        spot: priceType,
        initialSpot: priceType,
        amiConfiguration: amiConfigurationText,
        initialAmiConfiguration: amiConfigurationText,
        launchConfig: formatJson(launchConfig),
        initialLaunchConfig: formatJson(launchConfig),
        name,
        initialName: name,
        region: regionId,
        initialRegion: regionId,
        filters: mappedFilters,
        initialFilters: mappedFilters,
        prevRegion: -1,
        prevSpot: -1,
        allowedInstanceTypes: [],
        allowedPriceTypes: ['SPOT', 'ON_DEMAND'],
        autoscaled,
        initialAutoScaled: autoscaled,
        minSize,
        initialMinSize: minSize,
        maxSize,
        initialMaxSize: maxSize,
        scaleDownThreshold,
        initialScaleDownThreshold: scaleDownThreshold,
        scaleUpThreshold,
        initialScaleUpThreshold: scaleUpThreshold,
        scaleStep,
        initialScaleStep: scaleStep,
        touched: {
          disk: false,
          instanceType: false,
          dockerImages: false,
          schedule: false,
          count: false,
          name: false,
          region: false,
          amiConfiguration: false,
          launchConfig: false,
          autoscaled: false,
          minSize: false,
          maxSize: false,
          scaleDownThreshold: false,
          scaleUpThreshold: false,
          scaleStep: false,
          commitmentStart: false,
          commitmentEnd: false,
          commitmentDurationDays: false
        }
      }, this.onChange);
    } else {
      // The Create path, so `mode` resolves to `this.defaultMode` - `allowedModes`'s first
      // entry, future-dated where the caller forces it.
      const mode = pool ? MODE_DEFAULT : this.defaultMode;
      // Seeded here rather than on a Mode change, which a forced-mode caller never makes.
      // Only with a known login: an empty criterion fails validation with nothing to show.
      const seededFilters = mode === MODE_FUTURE_DATED && currentUserName
        ? buildRunOwnerFilter(currentUserName)
        : undefined;
      this.setState({
        activeTab: TAB_INFO,
        saveError: undefined,
        mode,
        poolType: POOL_TYPE_STANDARD,
        initialPoolType: POOL_TYPE_STANDARD,
        commitmentStart: undefined,
        commitmentEnd: undefined,
        commitmentDurationDays: undefined,
        isExistingReservation: false,
        reservationStartDate: undefined,
        reservationEndDate: undefined,
        reservationRequestedStartDate: undefined,
        reservationRequestedEndDate: undefined,
        reservationCommitmentDurationDays: undefined,
        reservationInstanceCount: undefined,
        reservationStatus: undefined,
        disk: undefined,
        initialDisk: undefined,
        instanceType: undefined,
        initialInstanceType: undefined,
        dockerImages: [],
        initialDockerImages: [],
        labels: [],
        schedule: [],
        initialSchedule: [],
        count: undefined,
        initialCount: undefined,
        spot: undefined,
        initialSpot: undefined,
        amiConfiguration: undefined,
        initialAmiConfiguration: undefined,
        launchConfig: undefined,
        initialLaunchConfig: undefined,
        name: undefined,
        initialName: undefined,
        region: undefined,
        initialRegion: undefined,
        filters: seededFilters,
        initialFilters: undefined,
        prevRegion: -1,
        prevSpot: -1,
        allowedInstanceTypes: [],
        allowedPriceTypes: ['SPOT', 'ON_DEMAND'],
        autoscaled: false,
        initialAutoScaled: false,
        minSize: undefined,
        initialMinSize: undefined,
        maxSize: undefined,
        initialMaxSize: undefined,
        scaleDownThreshold: undefined,
        initialScaleDownThreshold: undefined,
        scaleUpThreshold: undefined,
        initialScaleUpThreshold: undefined,
        scaleStep: undefined,
        initialScaleStep: undefined,
        touched: {
          disk: false,
          instanceType: false,
          dockerImages: false,
          schedule: false,
          count: false,
          name: false,
          region: false,
          filters: false,
          amiConfiguration: false,
          launchConfig: false,
          autoscaled: false,
          minSize: false,
          maxSize: false,
          scaleDownThreshold: false,
          scaleUpThreshold: false,
          scaleStep: false,
          commitmentStart: false,
          commitmentEnd: false,
          commitmentDurationDays: false
        }
      }, this.onChange);
    }
  };

  updateInstanceTypes = () => {
    const {region, spot, prevRegion, prevSpot} = this.state;
    if (prevRegion !== region || prevSpot !== spot) {
      this.setState({
        prevRegion: region,
        prevSpot: spot,
        allowedInstanceTypesPending: true
      }, () => {
        const request = new AllowedInstanceTypes({
          regionId: region,
          spot: spot ? /^spot$/i.test(spot) : undefined
        });
        request.fetchIfNeededOrWait()
          .then(() => {
            if (this.state.region === region && this.state.spot === spot) {
              if (request.loaded) {
                const typesKey = 'cluster.allowed.instance.types';
                const priceTypesKey = 'cluster.allowed.price.types';
                const payload = request.value || {};
                const types = payload[typesKey] || [];
                const typeNames = new Set(types.map(type => type.name));
                const priceTypes = (payload[priceTypesKey] || ['SPOT', 'ON_DEMAND'])
                  .map(o => o.toUpperCase());
                let {instanceType, spot} = this.state;
                const {mode, isExistingReservation} = this.state;
                if (!typeNames.has(instanceType)) {
                  instanceType = undefined;
                }
                // `validateReservationPoolUpdate` rejects a changed `priceType`, so this
                // auto-correction must leave an existing reservation's alone.
                if (!isExistingReservation && !(new Set(priceTypes)).has(spot)) {
                  // `NodePoolValidator` rejects SPOT for a capacity reservation, so the
                  // auto-picked default skips it rather than defaulting to a refused value.
                  spot = mode === MODE_FUTURE_DATED
                    ? (priceTypes.find(p => !/^spot$/i.test(p)) || priceTypes[0])
                    : priceTypes[0];
                }
                this.setState({
                  allowedInstanceTypes: types,
                  allowedPriceTypes: priceTypes,
                  spot,
                  instanceType,
                  allowedInstanceTypesPending: false
                }, this.onChange);
              } else {
                console.error(request.error || 'Error fetching allowed instance types');
                this.setState({
                  allowedInstanceTypesPending: false
                });
              }
            }
          })
          .catch((e) => {
            console.error(e);
            this.setState({
              allowedInstanceTypesPending: false
            });
          });
      });
    }
  };

  getValidationErrors = () => computeValidationErrors(this.state);

  isModified = () => checkModified(this.state);

  onChange = () => {
    const {errors: validation, valid} = this.getValidationErrors();
    const modified = this.isModified();
    this.setState({
      valid,
      modified,
      validation
    });
  };

  // Awaits the caller's answer: the modal stays open on a refusal, so the form the user
  // filled in survives it, and closing is the caller's own job on success.
  onSave = async () => {
    const {onSave} = this.props;
    const {valid} = this.state;
    if (!valid) {
      this.setState({
        touched: {
          instanceType: true,
          disk: true,
          dockerImages: true,
          schedule: true,
          count: true,
          name: true,
          region: true,
          filters: true,
          amiConfiguration: true,
          launchConfig: true,
          minSize: true,
          maxSize: true,
          scaleDownThreshold: true,
          scaleUpThreshold: true,
          scaleStep: true,
          labels: true,
          commitmentStart: true,
          commitmentEnd: true,
          commitmentDurationDays: true
        }
      });
    } else if (onSave) {
      this.setState({saveError: undefined});
      const saveError = await onSave(
        buildPoolPayload(this.state),
        buildSchedulePayload(this.state)
      );
      if (saveError) {
        this.setState({saveError});
      }
    }
  };

  // Every control's `onChange`. A scalar field sets itself and its `touched` flag; the
  // compound fields dispatch to their own helper, keyed by `value.action`.
  onChangeField = (key, value) => {
    switch (key) {
      case 'autoscaled':
        this.onAutoscaledChange(value);
        return;
      case 'dockerImages':
        this.onDockerImagesChange(value);
        return;
      case 'schedule':
        this.onScheduleChange(value);
        return;
      case 'labels':
        this.onLabelsChange(value);
        return;
      case 'mode':
      case 'poolType':
        this.onPoolKindChange(key, value);
        return;
      default: {
        const {touched} = this.state;
        this.setState({
          [key]: value,
          touched: {...touched, [key]: true}
        }, this.onChange);
      }
    }
  };

  // A mode switch into future-dated seeds the creator's run-owner criterion; a `poolType`
  // switch never touches filters.
  onPoolKindChange = (key, value) => {
    const {currentUserName} = this.props;
    const {mode, spot, touched, initialFilters, initialLaunchConfig} = this.state;
    const nextMode = key === 'mode' ? value : mode;
    const newState = {
      [key]: value,
      touched: {...touched, [key]: true}
    };
    // A future-dated pool reserves a fixed block of capacity, so it can never be
    // autoscaled.
    if (nextMode === MODE_FUTURE_DATED) {
      newState.autoscaled = false;
      // A capacity reservation cannot use spot pricing, so leaving Default mode with
      // Spot selected would carry an instantly-invalid price type into future-dated mode.
      if (spot && /^spot$/i.test(spot)) {
        newState.spot = 'ON_DEMAND';
      }
    }
    // Back to what the pool loaded with, not to empty: a blank field on a pool that has a
    // stored configuration is refused, the API answering an absent key by keeping it.
    if (key === 'poolType') {
      newState.launchConfig = initialLaunchConfig;
      newState.touched = {...newState.touched, launchConfig: false};
    }
    // Only a real mode switch touches filters - leaving future-dated restores what the form
    // started with - so a Pool type switch cannot discard edits the user has made.
    if (key === 'mode' && value !== mode) {
      if (value === MODE_FUTURE_DATED && currentUserName) {
        newState.filters = buildRunOwnerFilter(currentUserName);
      } else if (mode === MODE_FUTURE_DATED) {
        newState.filters = initialFilters;
      }
    }
    this.setState(newState, this.onChange);
  };

  onAutoscaledChange = (autoscaled) => {
    const {
      count,
      touched,
      scaleDownThreshold,
      scaleUpThreshold,
      scaleStep
    } = this.state;
    const newState = {
      autoscaled
    };
    if (autoscaled) {
      newState.minSize = count;
      newState.scaleDownThreshold = scaleDownThreshold == null ? 20 : scaleDownThreshold;
      newState.scaleUpThreshold = scaleUpThreshold == null ? 80 : scaleUpThreshold;
      newState.scaleStep = scaleStep == null ? 2 : scaleStep;
    }
    newState.touched = touched;
    this.setState(newState, this.onChange);
  };

  // `action` is `{action: 'add'}`, `{action: 'remove', id}` or
  // `{action: 'update', id, image}`.
  onDockerImagesChange = (action) => {
    const {dockerImages, touched} = this.state;
    touched.dockerImages = true;
    if (action.action === 'add') {
      const id = Math.max(...dockerImages.map(o => o.id), 0) + 1;
      dockerImages.push({id, image: '', removed: false});
      this.setState({dockerImages, touched}, this.onChange);
      return;
    }
    const dockerImage = dockerImages.find(o => o.id === action.id);
    if (!dockerImage) {
      return;
    }
    if (action.action === 'remove') {
      dockerImage.removed = true;
    } else if (action.action === 'update') {
      dockerImage.image = action.image;
    }
    this.setState({dockerImages, touched}, this.onChange);
  };

  // `action` is `{action: 'add'}`, `{action: 'remove', id}` or
  // `{action: 'update', id, payload}`.
  onScheduleChange = (action) => {
    const {schedule, touched} = this.state;
    touched.schedule = true;
    if (action.action === 'add') {
      const id = Math.max(...schedule.map(s => s.id), 0) + 1;
      schedule.push({id});
      this.setState({schedule, touched}, this.onChange);
      return;
    }
    const index = schedule.findIndex(o => o.id === action.id);
    if (index < 0) {
      return;
    }
    if (action.action === 'remove') {
      schedule.splice(index, 1);
    } else if (action.action === 'update') {
      schedule.splice(index, 1, {...action.payload, id: action.id});
    }
    this.setState({schedule, touched}, this.onChange);
  };

  // `action` is `{action: 'add'}`, `{action: 'remove', key}` or
  // `{action: 'update', key, field, value}`, `field` one of
  // `name`/`value`/`monitored`.
  onLabelsChange = (action) => {
    const {labels} = this.state;
    if (action.action === 'add') {
      let idx = 0;
      const existing = [...new Set(labels.map((lb) => lb.key))];
      const generate = () => {
        idx += 1;
        return `node-label-${idx}`;
      };
      let nodeLabelKey = generate();
      while (existing.includes(nodeLabelKey)) {
        nodeLabelKey = generate();
      }
      this.setState({
        labels: [...labels, {key: nodeLabelKey, name: '', value: '', monitored: false}]
      }, this.onChange);
      return;
    }
    if (action.action === 'remove') {
      this.setState({labels: labels.filter(o => o.key !== action.key)}, this.onChange);
      return;
    }
    const result = labels.slice();
    const idx = result.findIndex(o => o.key === action.key);
    if (idx < 0) {
      return;
    }
    result.splice(idx, 1, {
      ...result[idx],
      [action.field]: action.value
    });
    this.setState({labels: result}, this.onChange);
  };

  renderForm () {
    const {
      pool,
      disabled,
      viewOnly
    } = this.props;
    const isNew = !pool;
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
      commitmentDurationDays,
      isExistingReservation,
      reservationStartDate,
      reservationEndDate,
      reservationRequestedStartDate,
      reservationRequestedEndDate,
      reservationCommitmentDurationDays,
      reservationInstanceCount,
      reservationStatus,
      validation,
      touched,
      saveError,
      allowedInstanceTypes,
      allowedInstanceTypesPending
    } = this.state;
    return (
      <EditHotNodePoolForm
        values={{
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
        }}
        validation={validation}
        touched={touched}
        // A viewer without WRITE goes through `disabled`, which reaches every control;
        // `readOnly` below locks only the fields a created pool fixes.
        disabled={disabled || viewOnly}
        readOnly={!isNew}
        isExistingReservation={isExistingReservation}
        reservationStartDate={reservationStartDate}
        reservationEndDate={reservationEndDate}
        reservationRequestedStartDate={reservationRequestedStartDate}
        reservationRequestedEndDate={reservationRequestedEndDate}
        reservationCommitmentDurationDays={reservationCommitmentDurationDays}
        reservationInstanceCount={reservationInstanceCount}
        reservationStatus={reservationStatus}
        regions={this.regions}
        instanceTypes={this.instanceTypes}
        allowedInstanceTypes={allowedInstanceTypes}
        allowedInstanceTypesPending={allowedInstanceTypesPending}
        priceTypes={this.priceTypes}
        currentProvider={this.currentProvider}
        roles={this.roles}
        allowedModes={this.props.allowedModes}
        saveError={saveError}
        onChange={this.onChangeField}
      />
    );
  }

  render () {
    const {
      onCancel,
      pool,
      visible,
      disabled,
      viewOnly,
      canEditPermissions
    } = this.props;
    const {activeTab} = this.state;
    const isNew = !pool;
    // Create has no pool id to grant on. The pool's mode is no condition: its grants live on
    // the platform's generic ACL endpoints, which know nothing of it.
    const permissionsAvailable = !isNew && !!canEditPermissions;
    const onPermissionsTab = permissionsAvailable && activeTab === TAB_PERMISSIONS;
    // PermissionsForm applies its own changes, and a viewer without WRITE has nothing to save.
    const saveAvailable = !onPermissionsTab && !viewOnly;
    return (
      <Modal
        title={`${isNew ? 'Create' : 'Edit'} hot node pool`}
        visible={visible}
        onCancel={disabled ? undefined : onCancel}
        closable={!disabled}
        maskClosable={!disabled}
        width="80vw"
        bodyStyle={{maxHeight: 'calc(80vh - 130px)', overflowY: 'auto'}}
        footer={(
          <div className={styles.modalFooter}>
            <Button
              disabled={disabled}
              onClick={onCancel}
            >
              {saveAvailable ? 'CANCEL' : 'CLOSE'}
            </Button>
            {
              saveAvailable && (
                <Button
                  disabled={disabled}
                  loading={disabled}
                  onClick={this.onSave}
                  type="primary"
                >
                  {isNew ? 'CREATE' : 'SAVE'}
                </Button>
              )
            }
          </div>
        )}
      >
        {
          permissionsAvailable ? (
            <Tabs
              size="small"
              activeKey={activeTab}
              onChange={this.onTabChange}
            >
              <Tabs.TabPane key={TAB_INFO} tab="Info">
                {this.renderForm()}
              </Tabs.TabPane>
              <Tabs.TabPane key={TAB_PERMISSIONS} tab="Permissions">
                <PermissionsForm
                  objectIdentifier={pool.id}
                  objectType="NODE_POOL"
                />
              </Tabs.TabPane>
            </Tabs>
          ) : this.renderForm()
        }
      </Modal>
    );
  }
}

EditHotNodePool.propTypes = {
  disabled: PropTypes.bool,
  onSave: PropTypes.func,
  onCancel: PropTypes.func,
  pool: PropTypes.object,
  visible: PropTypes.bool,
  // The viewer has no WRITE on this pool, as opposed to the form's own `readOnly`, which
  // locks the fields any created pool fixes.
  viewOnly: PropTypes.bool,
  canEditPermissions: PropTypes.bool,
  currentUserName: PropTypes.string,
  allowedModes: PropTypes.arrayOf(PropTypes.string),
  reservations: PropTypes.array
};

EditHotNodePool.defaultProps = {
  allowedModes: [MODE_DEFAULT, MODE_FUTURE_DATED]
};

export default EditHotNodePool;
