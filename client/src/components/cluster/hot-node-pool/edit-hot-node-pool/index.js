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
import JsonInput from './controls/JsonInput';
import PermissionsForm from '../../../roleModel/PermissionsForm';
import {
  getValidationErrors as computeValidationErrors,
  isModified as checkModified,
  buildPoolPayload,
  buildSchedulePayload,
  buildRunOwnerFilter,
  formatJson,
  getReservationDisplayInstanceCount,
  getReservationMinNodeCount,
  getCapacityReservationStatus,
  canSearchCapacityBlockOfferings,
  buildCapacityBlockOfferingRequest,
  getSelectedOffering,
  getCompleteMlBlockCandidates,
  getOfferingsForCandidate,
  offeringBelongsToCandidate
} from './helpers';
import {mapFilters} from '../filters-control';
import * as hints from '../hot-node-pool-hints';
import AllowedInstanceTypes from '../../../../models/utils/AllowedInstanceTypes';
import Roles from '../../../../models/user/Roles';
import CapacityBlockInstanceTypes from '../../../../models/cluster/CapacityBlockInstanceTypes';
import CapacityBlockOfferings from '../../../../models/cluster/CapacityBlockOfferings';
import {mlBlockCreationDisabledInDevelopment} from '../../../../utils/ml-block-development-guard';
import {
  MODE_DEFAULT,
  MODE_FUTURE_DATED,
  MODE_ML_BLOCK,
  POOL_TYPE_STANDARD,
  POOL_TYPE_SHAREABLE,
  SECONDS_PER_DAY,
  ML_BLOCK_OFFERINGS_FETCH_DELAY_MS,
  ML_BLOCK_OFFERINGS_ERROR_MESSAGE,
  RESERVATION_TYPE_CAPACITY_BLOCK
} from './constants';
import styles from '../edit-hot-node-pool.css';

const TAB_INFO = 'info';
const TAB_LAUNCH_CONFIG = 'launchConfig';
const TAB_AMI_CONFIGURATION = 'amiConfiguration';
const TAB_PERMISSIONS = 'permissions';

@inject('awsRegions', 'preferences')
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
    mlBlockCandidates: [],
    mlBlockInstanceTypes: [],
    mlBlockInstanceTypesPending: false,
    mlBlockInstanceTypesError: undefined,
    // The region the catalogue was last fetched for; `prevRegion` drives a different fetch.
    mlBlockInstanceTypesRegion: undefined,
    // Keyed by candidate id: {offerings, pending, error, searched}. `pending` covers the
    // whole debounce window, not just the request.
    mlBlockOfferingsByCandidate: {},
    // True for a whole window/duration/region refetch of every candidate, as opposed to
    // one row's own `pending`.
    mlBlockOfferingsFullRefetchPending: false,
    mlBlockOfferingId: undefined,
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
    // `undefined` until a load succeeds: the ML Block catalogue is then left unfiltered.
    allowedToolInstanceTypes: undefined,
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
      commitmentDurationDays: undefined,
      mlBlockCandidates: undefined,
      mlBlockOffering: undefined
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
      commitmentDurationDays: undefined,
      mlBlockCandidates: false,
      mlBlockOffering: false
    }
  };

  roles = new Roles();

  // Plain instance fields, not state: plumbing for the offering search, never rendered.
  mlBlockOfferingsTimers = {};
  mlBlockOfferingsFullRefetchTimer = undefined;
  // Bumped on every dispatch; a row applies only a higher id, so responses may land in any order.
  mlBlockOfferingsRequestId = 0;
  mlBlockOfferingsAppliedRequestId = {};
  // Second staleness guard, bumped only by a window/duration/region change - a row's own
  // `requestId` cannot see that the criteria moved.
  mlBlockOfferingsGeneration = 0;

  componentDidMount () {
    this.updateFromProps();
  }

  componentDidUpdate (prevProps, prevState, snapshot) {
    if (prevProps.visible !== this.props.visible) {
      if (this.props.visible) {
        this.roles.fetch();
        this.updateFromProps();
      } else {
        this.clearAllMlBlockOfferingsTimers();
      }
    }
    this.updateInstanceTypes();
    this.updateMlBlockInstanceTypes();
    // The limit comes from a store that may load after the form opened.
    if (this.validatedMlBlockCandidatesMaxCount !== this.mlBlockCandidatesMaxCount) {
      this.validatedMlBlockCandidatesMaxCount = this.mlBlockCandidatesMaxCount;
      this.onChange();
    }
  }

  componentWillUnmount () {
    this.clearAllMlBlockOfferingsTimers();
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
      // `poolType` applies to every pool, not only a reservation one, so it is read whatever
      // the mode. The wire values and the client constants agree.
      const poolType = [POOL_TYPE_STANDARD, POOL_TYPE_SHAREABLE].includes(poolPoolTypeRaw)
        ? poolPoolTypeRaw
        : POOL_TYPE_STANDARD;
      // Used as loaded: rebuilding it from `currentUserName` would rewrite another user's pool.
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
      const isCapacityBlockReservation = matchedReservation &&
        matchedReservation.reservationType === RESERVATION_TYPE_CAPACITY_BLOCK;
      // The matched record's `reservationType` tells the two reservation modes apart; with no
      // record matched, future-dated is the fallback.
      const mode = isCapacityReservation
        ? (isCapacityBlockReservation ? MODE_ML_BLOCK : MODE_FUTURE_DATED)
        : MODE_DEFAULT;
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
        reservationStatus: getCapacityReservationStatus(pool, matchedReservation),
        mlBlockCandidates: [],
        mlBlockInstanceTypes: [],
        mlBlockInstanceTypesPending: false,
        mlBlockInstanceTypesError: undefined,
        mlBlockInstanceTypesRegion: undefined,
        mlBlockOfferingsByCandidate: {},
        mlBlockOfferingsFullRefetchPending: false,
        mlBlockOfferingId: undefined,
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
        allowedToolInstanceTypes: undefined,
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
          commitmentDurationDays: false,
          mlBlockCandidates: false,
          mlBlockOffering: false
        }
      }, this.onChange);
    } else {
      // The Create path takes `allowedModes`'s first entry: Default where it is offered,
      // Future dated otherwise.
      const mode = pool ? MODE_DEFAULT : this.defaultMode;
      // Setting the initial mode fires no `onChange`, so a preselected reservation mode seeds
      // this filter here - and only where the login is known.
      const seededFilters = (mode === MODE_FUTURE_DATED || mode === MODE_ML_BLOCK) &&
        currentUserName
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
        // Reset without flooring the old ids - safe only because `allowedModes` never lists
        // ML Block first; if that changes, this must floor them too.
        mlBlockCandidates: [],
        mlBlockInstanceTypes: [],
        mlBlockInstanceTypesPending: false,
        mlBlockInstanceTypesError: undefined,
        mlBlockInstanceTypesRegion: undefined,
        mlBlockOfferingsByCandidate: {},
        mlBlockOfferingsFullRefetchPending: false,
        mlBlockOfferingId: undefined,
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
        allowedToolInstanceTypes: undefined,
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
          commitmentDurationDays: false,
          mlBlockCandidates: false,
          mlBlockOffering: false
        }
      }, this.onChange);
    }
  };

  // Never fetched for an existing reservation pool: its candidates control never renders,
  // so nothing would consume the catalogue.
  updateMlBlockInstanceTypes = () => {
    const {mode, region, mlBlockInstanceTypesRegion, isExistingReservation} = this.state;
    if (
      mode !== MODE_ML_BLOCK ||
      !region ||
      region === mlBlockInstanceTypesRegion ||
      isExistingReservation
    ) {
      return;
    }
    this.setState({
      mlBlockInstanceTypesRegion: region,
      mlBlockInstanceTypesPending: true,
      mlBlockInstanceTypesError: undefined
    }, () => {
      CapacityBlockInstanceTypes.forRegion(region)
        .then((request) => {
          if (this.state.region !== region || this.state.mode !== MODE_ML_BLOCK) {
            return;
          }
          if (request.loaded) {
            this.setState({
              mlBlockInstanceTypes: request.value || [],
              mlBlockInstanceTypesPending: false,
              mlBlockInstanceTypesError: undefined
            });
          } else {
            console.error(request.error || 'Error fetching capacity block instance types');
            this.setState({
              mlBlockInstanceTypes: [],
              mlBlockInstanceTypesPending: false,
              mlBlockInstanceTypesError: request.error ||
                'Error fetching the capacity block instance type catalogue'
            });
          }
        })
        .catch((e) => {
          console.error(e);
          if (this.state.region !== region || this.state.mode !== MODE_ML_BLOCK) {
            return;
          }
          this.setState({
            mlBlockInstanceTypes: [],
            mlBlockInstanceTypesPending: false,
            mlBlockInstanceTypesError: e.message
          });
        });
    });
  };

  // A timer cancel only; ordering and staleness are `requestId`/`generation`'s job.
  clearMlBlockOfferingsTimer = (id) => {
    if (this.mlBlockOfferingsTimers[id]) {
      clearTimeout(this.mlBlockOfferingsTimers[id]);
      delete this.mlBlockOfferingsTimers[id];
    }
  };

  clearAllMlBlockOfferingsTimers = () => {
    Object.keys(this.mlBlockOfferingsTimers).forEach(this.clearMlBlockOfferingsTimer);
    if (this.mlBlockOfferingsFullRefetchTimer) {
      clearTimeout(this.mlBlockOfferingsFullRefetchTimer);
      this.mlBlockOfferingsFullRefetchTimer = undefined;
    }
  };

  bumpMlBlockOfferingsGeneration = () => {
    this.mlBlockOfferingsGeneration += 1;
  };

  // Floors at schedule time, not at dispatch time where the id is minted: that asymmetry is
  // what makes an out-of-order response safe even if the id is later reused.
  reserveMlBlockOfferingsId = (id) => {
    this.mlBlockOfferingsAppliedRequestId[id] = Math.max(
      this.mlBlockOfferingsAppliedRequestId[id] || 0,
      this.mlBlockOfferingsRequestId
    );
  };

  // `.searched` goes false on every criteria change, so a settled empty result reads as such.
  scheduleMlBlockOfferingsSearchForCandidate = (id) => {
    if (this.state.mode !== MODE_ML_BLOCK) {
      return;
    }
    this.clearMlBlockOfferingsTimer(id);
    // Floors this id too: a response in flight from before this edit must not apply under
    // the row's changed criteria.
    this.reserveMlBlockOfferingsId(id);
    const {mlBlockCandidates, mlBlockOfferingId, mlBlockOfferingsByCandidate} = this.state;
    const candidate = (mlBlockCandidates || []).find(c => c.id === id);
    // Dropped now rather than when the response lands, closing the window where CREATE
    // could still buy an offering for a row already changed.
    const entry = mlBlockOfferingsByCandidate[id];
    const ownsSelection = mlBlockOfferingId && entry &&
      (entry.offerings || []).some(o => o.offeringId === mlBlockOfferingId);
    const clearSelection = ownsSelection
      ? {mlBlockOfferingId: undefined, instanceType: undefined, count: undefined}
      : {};
    const canSearch = Boolean(candidate) && canSearchCapacityBlockOfferings({
      ...this.state,
      mlBlockCandidates: [candidate]
    });
    if (!canSearch) {
      this.setState({
        ...clearSelection,
        mlBlockOfferingsByCandidate: {
          ...mlBlockOfferingsByCandidate,
          [id]: {offerings: [], pending: false, error: undefined, searched: false}
        }
      }, this.onChange);
      return;
    }
    // Clears this row's cards at once rather than leaving stale ones on screen.
    this.setState({
      ...clearSelection,
      mlBlockOfferingsByCandidate: {
        ...mlBlockOfferingsByCandidate,
        [id]: {offerings: [], pending: true, error: undefined, searched: false}
      }
    }, this.onChange);
    const generation = this.mlBlockOfferingsGeneration;
    this.mlBlockOfferingsTimers[id] = setTimeout(() => {
      delete this.mlBlockOfferingsTimers[id];
      this.runMlBlockOfferingsSearch([id], generation, false);
    }, ML_BLOCK_OFFERINGS_FETCH_DELAY_MS);
  };

  // One request for every complete candidate: a window/duration/region change invalidates
  // them all, so the selection and every row's cards go too.
  scheduleMlBlockOfferingsSearchForAll = () => {
    if (this.state.mode !== MODE_ML_BLOCK) {
      return;
    }
    // Supersedes any per-candidate debounce still pending; this refetch covers the same rows.
    this.clearAllMlBlockOfferingsTimers();
    const {mlBlockOfferingId, mlBlockCandidates} = this.state;
    const clearSelection = mlBlockOfferingId
      ? {mlBlockOfferingId: undefined, instanceType: undefined, count: undefined}
      : {};
    const complete = getCompleteMlBlockCandidates(mlBlockCandidates);
    // A complete candidate is not enough: without a searchable window and duration, the
    // request body would carry a literal "Invalid date".
    if (!canSearchCapacityBlockOfferings(this.state)) {
      this.setState({
        ...clearSelection,
        mlBlockOfferingsByCandidate: {},
        mlBlockOfferingsFullRefetchPending: false
      }, this.onChange);
      return;
    }
    const byCandidate = {};
    complete.forEach(({id}) => {
      byCandidate[id] = {offerings: [], pending: true, error: undefined, searched: false};
    });
    this.setState({
      ...clearSelection,
      mlBlockOfferingsByCandidate: byCandidate,
      mlBlockOfferingsFullRefetchPending: true
    }, this.onChange);
    const generation = this.mlBlockOfferingsGeneration;
    const ids = complete.map(({id}) => id);
    this.mlBlockOfferingsFullRefetchTimer = setTimeout(() => {
      this.mlBlockOfferingsFullRefetchTimer = undefined;
      this.runMlBlockOfferingsSearch(ids, generation, true);
    }, ML_BLOCK_OFFERINGS_FETCH_DELAY_MS);
  };

  // Shared dispatch for both fetch paths, stamped with a fresh requestId and the generation
  // it was scheduled under.
  runMlBlockOfferingsSearch = (candidateIds, generation, isFullRefetch) => {
    const {region, mlBlockCandidates} = this.state;
    // Re-filtered against the row's current data: a row complete at schedule time may have
    // gone incomplete inside the same debounce window.
    const candidates = getCompleteMlBlockCandidates(
      candidateIds
        .map(id => (mlBlockCandidates || []).find(c => c.id === id))
        .filter(Boolean)
    );
    if (candidates.length === 0) {
      if (isFullRefetch && generation === this.mlBlockOfferingsGeneration) {
        this.setState({mlBlockOfferingsFullRefetchPending: false});
      }
      return;
    }
    this.mlBlockOfferingsRequestId += 1;
    const requestId = this.mlBlockOfferingsRequestId;
    const request = new CapacityBlockOfferings();
    const body = buildCapacityBlockOfferingRequest({...this.state, mlBlockCandidates: candidates});
    const stale = () => this.state.region !== region || this.state.mode !== MODE_ML_BLOCK;
    request.send(body)
      .then(() => {
        if (stale()) {
          return;
        }
        if (request.loaded) {
          this.applyMlBlockOfferingsResponse(
            candidates, request.value || [], undefined, requestId, generation, isFullRefetch
          );
        } else {
          console.error(request.error || ML_BLOCK_OFFERINGS_ERROR_MESSAGE);
          this.applyMlBlockOfferingsResponse(
            candidates,
            [],
            request.error || ML_BLOCK_OFFERINGS_ERROR_MESSAGE,
            requestId,
            generation,
            isFullRefetch
          );
        }
      })
      .catch((e) => {
        console.error(e);
        if (stale()) {
          return;
        }
        this.applyMlBlockOfferingsResponse(
          candidates,
          [],
          e.message || ML_BLOCK_OFFERINGS_ERROR_MESSAGE,
          requestId,
          generation,
          isFullRefetch
        );
      });
  };

  // Applies a row's result only where `requestId` beats its last applied one, and reads each
  // row's type as of dispatch rather than its current one.
  applyMlBlockOfferingsResponse = (
    dispatchedCandidates, offeringsFlat, error, requestId, generation, isFullRefetch
  ) => {
    if (generation !== this.mlBlockOfferingsGeneration) {
      return;
    }
    const {mlBlockCandidates, mlBlockOfferingId, mlBlockOfferingsByCandidate} = this.state;
    const nextByCandidate = {...mlBlockOfferingsByCandidate};
    let changed = false;
    let clearSelection = false;
    dispatchedCandidates.forEach((candidate) => {
      const {id} = candidate;
      const stillExists = (mlBlockCandidates || []).some(c => c.id === id);
      if (!stillExists || requestId <= (this.mlBlockOfferingsAppliedRequestId[id] || 0)) {
        return;
      }
      this.mlBlockOfferingsAppliedRequestId[id] = requestId;
      const previousEntry = mlBlockOfferingsByCandidate[id] || {};
      const rowOfferings = error ? [] : getOfferingsForCandidate(offeringsFlat, candidate);
      nextByCandidate[id] = {offerings: rowOfferings, pending: false, error, searched: true};
      changed = true;
      if (
        mlBlockOfferingId &&
        (previousEntry.offerings || []).some(o => o.offeringId === mlBlockOfferingId) &&
        !rowOfferings.some(o => o.offeringId === mlBlockOfferingId)
      ) {
        clearSelection = true;
      }
    });
    if (!changed && !isFullRefetch) {
      return;
    }
    this.setState({
      ...(changed ? {mlBlockOfferingsByCandidate: nextByCandidate} : {}),
      // Settled in this same `setState`: React 15 does not batch a `setState` from a promise
      // callback, so a split call would flash `pending: true` rows.
      ...(isFullRefetch ? {mlBlockOfferingsFullRefetchPending: false} : {}),
      ...(clearSelection
        ? {mlBlockOfferingId: undefined, instanceType: undefined, count: undefined}
        : {})
    }, this.onChange);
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
                const toolTypesKey = 'cluster.allowed.instance.types.docker';
                const priceTypesKey = 'cluster.allowed.price.types';
                const payload = request.value || {};
                const types = payload[typesKey] || [];
                const typeNames = new Set(types.map(type => type.name));
                const priceTypes = (payload[priceTypesKey] || ['SPOT', 'ON_DEMAND'])
                  .map(o => o.toUpperCase());
                let {instanceType, spot} = this.state;
                const {mode, isExistingReservation} = this.state;
                // ML Block's `instanceType` comes from the picked offering and need not be on
                // this allowed list, so a late response must leave it alone.
                if (mode !== MODE_ML_BLOCK && !typeNames.has(instanceType)) {
                  instanceType = undefined;
                }
                // `validateReservationPoolUpdate` requires an existing reservation's `priceType`
                // to round-trip unchanged, even if the allowed list drops it.
                if (!isExistingReservation && !(new Set(priceTypes)).has(spot)) {
                  if (mode === MODE_FUTURE_DATED || mode === MODE_ML_BLOCK) {
                    // `NodePoolValidator` rejects SPOT for either reservation mode, so a region
                    // offering nothing else leaves this unset.
                    spot = priceTypes.find(p => !/^spot$/i.test(p));
                  } else {
                    spot = priceTypes[0];
                  }
                }
                this.setState({
                  allowedInstanceTypes: types,
                  allowedToolInstanceTypes: payload[toolTypesKey],
                  allowedPriceTypes: priceTypes,
                  spot,
                  instanceType,
                  allowedInstanceTypesPending: false
                }, this.onChange);
              } else {
                console.error(request.error || 'Error fetching allowed instance types');
                this.setState({
                  allowedToolInstanceTypes: undefined,
                  allowedInstanceTypesPending: false
                }, this.onChange);
              }
            }
          })
          .catch((e) => {
            console.error(e);
            if (this.state.region === region && this.state.spot === spot) {
              this.setState({
                allowedToolInstanceTypes: undefined,
                allowedInstanceTypesPending: false
              }, this.onChange);
            }
          });
      });
    }
  };

  get mlBlockCandidatesMaxCount () {
    return this.props.preferences.capacityBlockOfferingCandidatesMaxCount;
  }

  getValidationErrors = () => computeValidationErrors({
    ...this.state,
    mlBlockCandidatesMaxCount: this.mlBlockCandidatesMaxCount
  });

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

  // Any error outside the two JSON tabs opens Info, which holds the required fields a refused
  // save is usually about; otherwise the first JSON tab that failed, in tab order.
  tabHoldingValidationError = () => {
    const {validation, activeTab} = this.state;
    const failed = Object.keys(validation).filter((key) => validation[key]);
    if (failed.some((key) => key !== 'launchConfig' && key !== 'amiConfiguration')) {
      return TAB_INFO;
    }
    if (validation.amiConfiguration) {
      return TAB_AMI_CONFIGURATION;
    }
    if (validation.launchConfig) {
      return TAB_LAUNCH_CONFIG;
    }
    return activeTab;
  };

  // Awaits the caller's answer: the modal stays open on a refusal, so the form the user
  // filled in survives it, and closing is the caller's own job on success.
  onSave = async () => {
    const {onSave} = this.props;
    const {valid} = this.state;
    if (!valid) {
      this.setState({
        // A refused validation raises no notification, so an error behind another tab
        // would make the button look dead.
        activeTab: this.tabHoldingValidationError(),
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
          commitmentDurationDays: true,
          mlBlockCandidates: true,
          mlBlockOffering: true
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

  // Every control's `onChange` goes through here; the compound fields dispatch to a helper.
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
      case 'region':
        this.onRegionChange(value);
        return;
      case 'instanceType':
        this.onInstanceTypeChange(value);
        return;
      case 'mlBlockCandidates':
        this.onMlBlockCandidatesChange(value);
        return;
      case 'mlBlockOffering':
        this.onMlBlockOfferingChange(value);
        return;
      case 'mlBlockInstanceTypesRetry':
        // `componentDidUpdate` fetches again once the region no longer counts as fetched.
        this.setState({mlBlockInstanceTypesRegion: undefined});
        return;
      case 'commitmentStart':
      case 'commitmentEnd':
      case 'commitmentDurationDays':
        this.onCommitmentWindowChange(key, value);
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

  onPoolKindChange = (key, value) => {
    const {currentUserName} = this.props;
    const {mode, spot, touched, initialFilters, initialLaunchConfig} = this.state;
    const nextMode = key === 'mode' ? value : mode;
    const newState = {
      [key]: value,
      touched: {...touched, [key]: true}
    };
    if (key === 'poolType' && value === POOL_TYPE_SHAREABLE) {
      newState.autoscaled = false;
    }
    // A reservation pool holds a fixed block of capacity, so it can never be autoscaled.
    if (nextMode === MODE_FUTURE_DATED || nextMode === MODE_ML_BLOCK) {
      newState.autoscaled = false;
      // `NodePoolValidator` rejects SPOT for either reservation mode, so leaving Default mode
      // with Spot selected would carry an instantly-invalid price type in.
      if (spot && /^spot$/i.test(spot)) {
        newState.spot = 'ON_DEMAND';
      }
    }
    // Back to what the pool loaded with, not to empty: a blank field on a pool that has a
    // stored configuration is refused, the API answering an absent key by keeping it.
    if (key === 'poolType') {
      newState.launchConfig = initialLaunchConfig;
      newState.touched = {...newState.touched, launchConfig: false};
      // A safety net: Pool type sits on the Info tab, so nobody reaches this from the
      // Launch configuration tab today, and antd 2 would render an empty body if they did.
      if (value !== POOL_TYPE_SHAREABLE && this.state.activeTab === TAB_LAUNCH_CONFIG) {
        newState.activeTab = TAB_INFO;
      }
    }
    if (key === 'mode' && value !== mode) {
      // Only a real mode switch touches filters: entering a reservation mode seeds the
      // run-owner criterion, leaving it restores what the form started with.
      if ((value === MODE_FUTURE_DATED || value === MODE_ML_BLOCK) && currentUserName) {
        newState.filters = buildRunOwnerFilter(currentUserName);
      } else if (mode === MODE_FUTURE_DATED || mode === MODE_ML_BLOCK) {
        newState.filters = initialFilters;
      }
      // Either direction leaves no selected offering, so nothing sources type/count.
      if (value === MODE_ML_BLOCK || mode === MODE_ML_BLOCK) {
        this.clearAllMlBlockOfferingsTimers();
        // Floors every existing id: a mode round-trip reaches ML Block again without bumping
        // the generation, so that guard alone would miss it.
        (this.state.mlBlockCandidates || []).forEach(({id}) => this.reserveMlBlockOfferingsId(id));
        Object.assign(newState, {
          mlBlockCandidates: [],
          mlBlockInstanceTypes: [],
          mlBlockInstanceTypesPending: false,
          mlBlockInstanceTypesError: undefined,
          mlBlockInstanceTypesRegion: undefined,
          mlBlockOfferingsByCandidate: {},
          mlBlockOfferingsFullRefetchPending: false,
          mlBlockOfferingId: undefined,
          instanceType: undefined,
          count: undefined,
          // Cleared too, or these now-empty read-only fields would show a stale required error.
          touched: {...newState.touched, instanceType: false, count: false}
        });
      }
      // A value typed while Future dated must not survive into an ML Block payload: the
      // control itself no longer offers "Search until" in this mode.
      if (value === MODE_ML_BLOCK) {
        newState.commitmentEnd = undefined;
        newState.touched = {...newState.touched, commitmentEnd: false};
      }
    }
    this.setState(newState, this.onChange);
  };

  // `{action: 'add'}`, `{action: 'remove', id}` or `{action: 'update', id, field, value}` -
  // each only searches the row it touched; a window/duration/region change does the rest.
  onMlBlockCandidatesChange = (action) => {
    const {mlBlockCandidates, touched} = this.state;
    touched.mlBlockCandidates = true;
    if (action.action === 'add') {
      if (mlBlockCandidates.length >= this.mlBlockCandidatesMaxCount) {
        return;
      }
      const id = Math.max(...mlBlockCandidates.map(o => o.id), 0) + 1;
      mlBlockCandidates.push({id, instanceType: undefined, instanceCount: 1});
      // A new row has no instance type yet, so it is one field short of searchable.
      this.setState({mlBlockCandidates, touched}, this.onChange);
      return;
    }
    const index = mlBlockCandidates.findIndex(o => o.id === action.id);
    if (index < 0) {
      return;
    }
    if (action.action === 'remove') {
      const [removed] = mlBlockCandidates.splice(index, 1);
      this.clearMlBlockOfferingsTimer(removed.id);
      // Floors the removed id: a response in flight for it must never land on a row later
      // given the same numeric id.
      this.reserveMlBlockOfferingsId(removed.id);
      const {[removed.id]: removedEntry, ...mlBlockOfferingsByCandidate} =
        this.state.mlBlockOfferingsByCandidate;
      const {mlBlockOfferingId} = this.state;
      const clearSelection = offeringBelongsToCandidate(
        {[removed.id]: removedEntry}, removed.id, mlBlockOfferingId
      ) ? {mlBlockOfferingId: undefined, instanceType: undefined, count: undefined} : {};
      this.setState({
        ...clearSelection,
        mlBlockCandidates,
        touched,
        mlBlockOfferingsByCandidate
      }, this.onChange);
      return;
    }
    const before = mlBlockCandidates[index];
    const after = {...before, [action.field]: action.value};
    mlBlockCandidates.splice(index, 1, after);
    this.setState({mlBlockCandidates, touched}, () => {
      this.onChange();
      // Skip the request when this edit changes nothing the search would see.
      const completeBefore = getCompleteMlBlockCandidates([before]);
      const completeAfter = getCompleteMlBlockCandidates([after]);
      if (JSON.stringify(completeBefore) !== JSON.stringify(completeAfter)) {
        this.scheduleMlBlockOfferingsSearchForCandidate(action.id);
      }
    });
  };

  // Selecting nothing, or an offering no longer in the list, clears both fields again.
  onMlBlockOfferingChange = (offeringId) => {
    const {touched, mlBlockOfferingsByCandidate} = this.state;
    touched.mlBlockOffering = true;
    const offering = getSelectedOffering({
      mlBlockOfferingsByCandidate,
      mlBlockOfferingId: offeringId
    });
    this.setState({
      mlBlockOfferingId: offering ? offeringId : undefined,
      instanceType: offering ? offering.instanceType : undefined,
      count: offering ? offering.instanceCount : undefined,
      touched
    }, this.onChange);
  };

  // Shared by both reservation modes; only ML Block has offerings to search for.
  onCommitmentWindowChange = (key, value) => {
    const {touched} = this.state;
    this.setState({
      [key]: value,
      touched: {...touched, [key]: true}
    }, () => {
      this.onChange();
      // Harmless outside ML Block mode: `scheduleMlBlockOfferingsSearchForAll` guards on the
      // mode itself, read live rather than from this closure.
      this.bumpMlBlockOfferingsGeneration();
      this.scheduleMlBlockOfferingsSearchForAll();
    });
  };

  // Bumps the generation too: an old-region request could otherwise collide with a row
  // added after the change.
  onRegionChange = (value) => {
    const {touched, mode, mlBlockCandidates} = this.state;
    const newState = {
      region: value,
      touched: {...touched, region: true}
    };
    if (mode === MODE_ML_BLOCK) {
      this.bumpMlBlockOfferingsGeneration();
      this.clearAllMlBlockOfferingsTimers();
      (mlBlockCandidates || []).forEach(({id}) => this.reserveMlBlockOfferingsId(id));
      Object.assign(newState, {
        mlBlockCandidates: [],
        mlBlockOfferingsByCandidate: {},
        mlBlockOfferingsFullRefetchPending: false,
        mlBlockOfferingId: undefined,
        instanceType: undefined,
        count: undefined
      });
    }
    this.setState(newState, this.onChange);
  };

  // A future-dated pool's count has to clear the vCPU floor, so every type change resets it to
  // the floor for the type just picked: a count worked out for another type is not a size to keep.
  onInstanceTypeChange = (value) => {
    const {touched, mode, allowedInstanceTypes, isExistingReservation} = this.state;
    const newState = {
      instanceType: value,
      touched: {...touched, instanceType: true}
    };
    if (mode === MODE_FUTURE_DATED && !isExistingReservation && value) {
      newState.count = getReservationMinNodeCount(value, allowedInstanceTypes);
      newState.touched = {...newState.touched, count: true};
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

  // `action` is `{action: 'add'}`, `{action: 'remove', key}` or `{action: 'update', key,
  // field, value}`, `field` one of `name`/`value`/`monitored`.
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
      mlBlockCandidates,
      mlBlockInstanceTypes,
      mlBlockInstanceTypesPending,
      mlBlockInstanceTypesError,
      mlBlockOfferingsByCandidate,
      mlBlockOfferingsFullRefetchPending,
      mlBlockOfferingId,
      validation,
      touched,
      saveError,
      allowedInstanceTypes,
      allowedToolInstanceTypes,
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
          commitmentStart,
          commitmentEnd,
          commitmentDurationDays,
          mlBlockCandidates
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
        allowedToolInstanceTypes={allowedToolInstanceTypes}
        allowedInstanceTypesPending={allowedInstanceTypesPending}
        mlBlockCandidatesMaxCount={this.mlBlockCandidatesMaxCount}
        priceTypes={this.priceTypes}
        currentProvider={this.currentProvider}
        roles={this.roles}
        allowedModes={this.props.allowedModes}
        saveError={saveError}
        mlBlockInstanceTypes={mlBlockInstanceTypes}
        mlBlockInstanceTypesPending={mlBlockInstanceTypesPending}
        mlBlockInstanceTypesError={mlBlockInstanceTypesError}
        mlBlockOfferingsByCandidate={mlBlockOfferingsByCandidate}
        mlBlockOfferingsFullRefetchPending={mlBlockOfferingsFullRefetchPending}
        mlBlockOfferingId={mlBlockOfferingId}
        mlBlockCreationDisabledInDevelopment={mlBlockCreationDisabledInDevelopment()}
        onChange={this.onChangeField}
      />
    );
  }

  renderLaunchConfigurationTab () {
    const {disabled, viewOnly} = this.props;
    const {launchConfig, validation, touched} = this.state;
    return (
      <JsonInput
        label="Launch configuration:"
        value={launchConfig}
        onChange={value => this.onChangeField('launchConfig', value)}
        disabled={disabled || viewOnly}
        hint={hints.launchConfigHint}
        error={validation.launchConfig}
        touched={touched.launchConfig}
      />
    );
  }

  // `isExistingReservation` locks it: the API accepts an AMI update on a Default pool but
  // refuses one on a reservation pool.
  renderAmiConfigurationTab () {
    const {disabled, viewOnly} = this.props;
    const {amiConfiguration, isExistingReservation, validation, touched} = this.state;
    return (
      <JsonInput
        label="AMI Configuration:"
        value={amiConfiguration}
        onChange={value => this.onChangeField('amiConfiguration', value)}
        disabled={disabled || viewOnly || isExistingReservation}
        hint={hints.amiConfigurationHint}
        error={validation.amiConfiguration}
        touched={touched.amiConfiguration}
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
      canEditPermissions,
      canEditConfiguration
    } = this.props;
    const {activeTab, mode, poolType, mlBlockOfferingId} = this.state;
    const isNew = !pool;
    // Create has no pool id to grant on. The pool's mode is no condition: its grants live on
    // the platform's generic ACL endpoints, which know nothing of it.
    const permissionsAvailable = !isNew && !!canEditPermissions;
    // `resolveLaunchConfig` keeps a launch configuration for SHAREABLE_NODE alone.
    const launchConfigAvailable = canEditConfiguration &&
      (poolType || POOL_TYPE_STANDARD) === POOL_TYPE_SHAREABLE;
    const onPermissionsTab = permissionsAvailable && activeTab === TAB_PERMISSIONS;
    // PermissionsForm applies its own changes, and a viewer without WRITE has nothing to save.
    const saveAvailable = !onPermissionsTab && !viewOnly;
    // ML Block mode has no instance type or count until an offering is picked, so CREATE is
    // blocked up front rather than letting `onSave` reject the click afterwards.
    const createBlockedByOffering = isNew && mode === MODE_ML_BLOCK && !mlBlockOfferingId;
    return (
      <Modal
        title={`${isNew ? 'Create' : 'Edit'} hot node pool`}
        visible={visible}
        onCancel={disabled ? undefined : onCancel}
        closable={!disabled}
        maskClosable={!disabled}
        width="80vw"
        bodyStyle={{maxHeight: 'calc(80vh - 130px)', paddingTop: 8}}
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
                  disabled={disabled || createBlockedByOffering}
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
        <Tabs
          className={styles.tabs}
          size="small"
          activeKey={activeTab}
          onChange={this.onTabChange}
        >
          <Tabs.TabPane key={TAB_INFO} tab="Info">
            {this.renderForm()}
          </Tabs.TabPane>
          {
            canEditConfiguration ? (
              <Tabs.TabPane key={TAB_AMI_CONFIGURATION} tab="AMI Configuration">
                {this.renderAmiConfigurationTab()}
              </Tabs.TabPane>
            ) : null
          }
          {
            launchConfigAvailable ? (
              <Tabs.TabPane key={TAB_LAUNCH_CONFIG} tab="Launch configuration">
                {this.renderLaunchConfigurationTab()}
              </Tabs.TabPane>
            ) : null
          }
          {
            permissionsAvailable ? (
              <Tabs.TabPane key={TAB_PERMISSIONS} tab="Permissions">
                <div className={styles.permissionsTab}>
                  <PermissionsForm
                    objectIdentifier={pool.id}
                    objectType="NODE_POOL"
                  />
                </div>
              </Tabs.TabPane>
            ) : null
          }
        </Tabs>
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
  canEditConfiguration: PropTypes.bool,
  currentUserName: PropTypes.string,
  allowedModes: PropTypes.arrayOf(PropTypes.string),
  reservations: PropTypes.array
};

EditHotNodePool.defaultProps = {
  allowedModes: [MODE_DEFAULT, MODE_FUTURE_DATED, MODE_ML_BLOCK]
};

export default EditHotNodePool;
