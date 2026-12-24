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
import {inject, observer} from 'mobx-react';
import {
  Alert,
  Button,
  Icon,
  message
} from 'antd';
import {computed} from 'mobx';
import LoadingView from '../../special/LoadingView';
import EditHotNodePool from './edit-hot-node-pool';
import clusterNodes from '../../../models/cluster/ClusterNodes';
import pools from '../../../models/cluster/HotNodePools';
import reservations from '../../../models/cluster/CapacityReservations';
import capacityBlocks from '../../../models/cluster/capacity-blocks';
import HotNodePoolUpdate from '../../../models/cluster/HotNodePoolUpdate';
import HotNodePoolDelete from '../../../models/cluster/HotNodePoolDelete';
import PoolCard from './pool-card';
import DeletePoolModal from './delete-pool-modal';
import styles from './hot-node-pool.css';
import roleModel from '../../../utils/roleModel';
import {
  getPoolPermissions,
  canReadPool,
  canEditPool,
  canDeletePool,
  canChangePoolPermissions,
  canEditPoolConfiguration,
  canViewPoolUsage
} from './permissions';
import {MODE_DEFAULT, MODE_FUTURE_DATED, MODE_ML_BLOCK} from './edit-hot-node-pool/constants';

@roleModel.authenticationInfo
@inject(() => ({
  pools,
  clusterNodes,
  reservations
}))
@observer
class HotCluster extends React.Component {
  state = {
    createNewPool: false,
    editablePool: undefined,
    poolToRemove: undefined,
    pending: false
  };

  // Resolves to what `fn` returned - the modal reads the save's answer. A rejection is
  // absorbed: `DeletePoolModal` does not await its `onConfirm`.
  operationWrapper = (fn) => async (...opts) => {
    await new Promise((resolve) => this.setState({pending: true}, resolve));
    try {
      return await fn(...opts);
    } catch (error) {
      console.error(error);
      return undefined;
    } finally {
      this.setState({pending: false});
    }
  };

  @computed
  get permissions () {
    const {authenticatedUserInfo} = this.props;
    return getPoolPermissions(authenticatedUserInfo);
  }

  @computed
  get currentUserName () {
    const {authenticatedUserInfo} = this.props;
    if (authenticatedUserInfo.loaded && authenticatedUserInfo.value) {
      return authenticatedUserInfo.value.userName;
    }
    return undefined;
  }

  openEditPoolModal = (options) => (e) => {
    if (e) {
      e.stopPropagation();
      e.preventDefault();
    }
    const {
      isNew,
      pool
    } = options || {};
    if (isNew) {
      this.setState({
        createNewPool: true,
        editablePool: undefined
      });
    } else if (pool) {
      // READ, not WRITE: the modal opens read-only for a user who may not write.
      if (!canReadPool(pool, this.props.authenticatedUserInfo)) {
        return;
      }
      this.setState({
        createNewPool: false,
        editablePool: pool
      });
    }
  };

  onRemovePool = (pool) => (e) => {
    if (e) {
      e.stopPropagation();
      e.preventDefault();
    }
    if (pool && canDeletePool(pool, this.props.authenticatedUserInfo)) {
      this.setState({poolToRemove: pool});
    }
  };

  closeRemovePoolModal = () => {
    this.setState({poolToRemove: undefined});
  };

  removePool = async (force) => {
    const {poolToRemove} = this.state;
    if (!poolToRemove) {
      return;
    }
    const {pools, clusterNodes: nodes} = this.props;
    const hide = message.loading('Removing pool...', -1);
    const request = new HotNodePoolDelete(poolToRemove.id, force);
    await request.fetch();
    if (request.error) {
      hide();
      message.error(request.error, 5);
      return;
    }
    // The pool's schedule goes with the pool itself - `NodePoolManager#delete` removes it.
    await Promise.all([pools.fetch(), nodes.fetch(), capacityBlocks.refresh()]);
    hide();
    this.closeRemovePoolModal();
  };

  closeEditPoolModal = () => {
    this.setState({
      createNewPool: false,
      editablePool: undefined
    });
  };

  // The error text on a refusal, nothing on success - the modal shows it and stays open, so
  // the form the user filled in is not lost. Closing on success is this method's own job.
  onSaveEditablePool = async (pool, schedule) => {
    const {createNewPool, editablePool} = this.state;
    const {pools, clusterNodes: nodes, reservations: res} = this.props;
    const loadingTitle = createNewPool ? 'Creating new pool...' : 'Update pool...';
    const hide = message.loading(loadingTitle, -1);
    try {
      const {id} = editablePool || {};
      // The schedule travels with the pool: `NodePoolManager` writes the pool's own schedule from
      // it, and removes the schedule the pool had when the request carries none. So one request
      // saves both, and a refused one leaves neither half-applied.
      const hasSchedule = schedule &&
        schedule.scheduleEntries &&
        schedule.scheduleEntries.length > 0;
      const request = new HotNodePoolUpdate();
      await request.send({
        id: createNewPool ? undefined : id,
        schedule: hasSchedule ? schedule : undefined,
        ...pool
      });
      if (request.error) {
        const errorTitle = createNewPool ? 'Error creating pool' : 'Error updating pool';
        const message = `${errorTitle}: ${request.error}`;
        throw new Error(message);
      }
      await Promise.all([pools.fetch(), nodes.fetch(), res.fetch(), capacityBlocks.refresh()]);
    } catch (error) {
      // Reported twice on purpose: the form's own alert sits in the modal's scrollable
      // body, so it can be off-screen when the footer's button is clicked.
      message.error(error.message, 5);
      return error.message;
    } finally {
      hide();
    }
    this.closeEditPoolModal();
    return undefined;
  };

  refresh = async () => {
    const {pools: poolsRequest, clusterNodes: nodes, reservations: res} = this.props;
    await Promise.all([
      poolsRequest.fetch(),
      nodes.fetch(),
      res.fetch(),
      capacityBlocks.refresh()
    ]);
  };

  onPoolClick = (pool) => {
    const {router} = this.props;
    router.push(`/cluster?pool_id=${pool.id}`);
  }

  render () {
    const {
      pools: poolsRequest,
      clusterNodes: nodes,
      reservations: res,
      router
    } = this.props;
    if (
      (poolsRequest.pending && !poolsRequest.loaded) ||
      (nodes.pending && !nodes.loaded)
    ) {
      return (
        <LoadingView />
      );
    }
    if (poolsRequest.error || !poolsRequest.loaded) {
      return (
        <Alert
          type="error"
          message={poolsRequest.error || 'Error fetching hot node pools'}
        />
      );
    }
    if (nodes.error || !nodes.loaded) {
      return (
        <Alert
          type="error"
          message={nodes.error || 'Error fetching cluster nodes'}
        />
      );
    }
    const {value: pools = []} = poolsRequest;
    // A failed fetch counts as no reservations. The map copies the value out of MobX's
    // ObservableArray, which fails `PropTypes.array`.
    const reservationsList = res && res.loaded
      ? (res.value || []).map(reservation => reservation)
      : [];
    // The edit dialog picks a reservation pool's mode from this list when it opens.
    const reservationsPending = Boolean(res && res.pending && !res.loaded);
    const {
      createNewPool,
      editablePool,
      poolToRemove,
      pending
    } = this.state;
    const reservationToRemove = poolToRemove
      ? reservationsList.find(r => r.nodePoolId === poolToRemove.id)
      : undefined;
    const {authenticatedUserInfo} = this.props;
    const {canCreate, canCreateAnyMode} = this.permissions;
    return (
      <div
        className="cp-panel cp-panel-transparent"
      >
        <div
          className={styles.header}
        >
          <span className={styles.title}>Hot Node Pools</span>
          <div
            className={styles.actions}
          >
            {canCreate && (
              <Button
                disabled={pending}
                type="primary"
                onClick={this.openEditPoolModal({isNew: true})}
              >
                <Icon type="plus" />
                Create
              </Button>
            )}
            <Button
              disabled={pending}
              onClick={this.refresh}
            >
              Refresh
            </Button>
          </div>
        </div>
        <div>
          {
            pools.map(pool => {
              const canEdit = canEditPool(pool, authenticatedUserInfo);
              return (
                <PoolCard
                  disabled={pending}
                  editDisabled={reservationsPending}
                  canEdit={canEdit}
                  canView={canReadPool(pool, authenticatedUserInfo)}
                  canDelete={canDeletePool(pool, authenticatedUserInfo)}
                  canViewUsage={canViewPoolUsage(authenticatedUserInfo)}
                  key={pool.id}
                  pool={pool}
                  onEdit={this.openEditPoolModal({pool})}
                  onRemove={this.onRemovePool(pool)}
                  // The node list behind this is `NODE_READ_FILTER`, which denies a run-less
                  // node to anyone but an admin, a RUN_ADMIN or a cluster reader.
                  onClick={() => this.onPoolClick(pool)}
                  nodes={(nodes.value || []).map(node => node)}
                  reservations={reservationsList}
                  router={router}
                />
              );
            })
          }
        </div>
        <EditHotNodePool
          disabled={pending}
          visible={!!editablePool || createNewPool}
          pool={editablePool}
          viewOnly={!!editablePool && !canEditPool(editablePool, authenticatedUserInfo)}
          canEditPermissions={canChangePoolPermissions(editablePool, authenticatedUserInfo)}
          canEditConfiguration={canEditPoolConfiguration(authenticatedUserInfo)}
          currentUserName={this.currentUserName}
          // Never put MODE_ML_BLOCK first: `edit-hot-node-pool/index.js` relies on a
          // reopened dialog not defaulting to it.
          allowedModes={canCreateAnyMode
            ? [MODE_DEFAULT, MODE_FUTURE_DATED, MODE_ML_BLOCK]
            : [MODE_FUTURE_DATED, MODE_ML_BLOCK]}
          reservations={reservationsList}
          onCancel={this.closeEditPoolModal}
          onSave={this.operationWrapper(this.onSaveEditablePool)}
        />
        <DeletePoolModal
          disabled={pending}
          visible={!!poolToRemove}
          pool={poolToRemove}
          reservation={reservationToRemove}
          onCancel={this.closeRemovePoolModal}
          onConfirm={this.operationWrapper(this.removePool)}
        />
      </div>
    );
  }
}

export default HotCluster;
