/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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
import PropTypes from 'prop-types';
import {Link} from 'react-router';
import {Alert, Modal, Table} from 'antd';
import SearchIndexStorages from '../../../../models/search/SearchIndexStorages';
import {displaySyncType, displayTime} from '../../../special/search-index-status/statuses';
import styles from './search-indexing.css';

const PAGE_SIZE = 20;

/** The storage type of each file sync type: its failures are the failed storages of that type. */
export const FILE_SYNC_STORAGE_TYPES = {
  S3_FILE: 'S3',
  AZ_BLOB_FILE: 'AZ',
  GS_FILE: 'GS',
  NFS_FILE: 'NFS'
};

/** The entity types a pass of a sync type records its failures as, when not its own name. */
const SYNC_TYPE_ENTITY_TYPES = {
  PIPELINE: ['PIPELINE', 'PIPELINE_CODE']
};

/** The observer counts the event files it failed to process, and records no entities. */
export function hasFailureList (syncType) {
  return syncType !== 'NFS_FILE_OBSERVER';
}

function FullError ({error}) {
  return (<div className={styles.fullError}>{error}</div>);
}

/** A full error: of a storage's last indexing, or of a failed entity. Open while `error` is set. */
export function ErrorModal ({title, timeLabel, time, error, onClose}) {
  return (
    <Modal
      visible={!!error}
      title={error ? title : undefined}
      footer={false}
      width={700}
      onCancel={onClose}
    >
      {error && time ? (
        <div className={styles.modalRow}>
          <b>{timeLabel}:</b> {displayTime(time)}
        </div>
      ) : null}
      {error ? (<FullError error={error} />) : null}
    </Modal>
  );
}

ErrorModal.propTypes = {
  title: PropTypes.string,
  timeLabel: PropTypes.string,
  time: PropTypes.string,
  error: PropTypes.string,
  onClose: PropTypes.func
};

/** The storages of a file sync type whose last indexing failed, with their errors. */
class FailedStorages extends React.Component {
  static propTypes = {
    syncType: PropTypes.string
  };

  state = {page: 1, pending: false, error: undefined, elements: [], total: 0};

  componentDidMount () {
    this.load();
  }

  componentWillUnmount () {
    this.unmounted = true;
  }

  load = async () => {
    const {page} = this.state;
    this.setState({pending: true});
    const request = new SearchIndexStorages();
    await request.send({
      statuses: ['FAILED'],
      storageTypes: [FILE_SYNC_STORAGE_TYPES[this.props.syncType]],
      page,
      pageSize: PAGE_SIZE
    });
    if (this.unmounted) {
      return;
    }
    const {elements = [], totalCount = 0} = request.value || {};
    this.setState({
      pending: false,
      error: request.error,
      elements: request.error ? [] : elements.slice(),
      total: request.error ? 0 : totalCount
    });
  };

  render () {
    const {page, pending, error, elements, total} = this.state;
    const columns = [
      {
        key: 'storage',
        title: 'Storage',
        className: styles.nowrap,
        render: (storage) => (
          <Link to={`/storage/${storage.storageId}`}>{storage.storageName}</Link>
        )
      },
      {
        key: 'attempt',
        title: 'Last attempt',
        className: styles.nowrap,
        render: (storage) => displayTime(storage.lastFinished)
      },
      {
        key: 'error',
        title: 'Error',
        render: (storage) => (<FullError error={storage.lastError} />)
      }
    ];
    return (
      <div>
        {error ? (<Alert className={styles.alert} type="error" message={error} />) : null}
        <Table
          size="small"
          rowKey="storageId"
          columns={columns}
          dataSource={elements}
          loading={pending}
          // a failed storage indexed again now, or whose service is down, has another status
          locale={{emptyText: 'No storage has the "Indexing failed" status now'}}
          pagination={total > PAGE_SIZE ? {
            current: page,
            pageSize: PAGE_SIZE,
            total,
            onChange: (newPage) => this.setState({page: newPage}, this.load)
          } : false}
        />
      </div>
    );
  }
}

/** The failed entities of a sync type, from the latest ones the summary holds. */
function FailedEntities ({syncType, entities}) {
  const types = SYNC_TYPE_ENTITY_TYPES[syncType] || [syncType];
  const matching = (entities || [])
    .filter(entity => (entity.objectType || '').split(',').some(type => types.includes(type)));
  const columns = [
    {key: 'id', title: 'ID', dataIndex: 'objectId', className: styles.nowrap},
    {
      key: 'state',
      title: 'State',
      className: styles.nowrap,
      render: (entity) => entity.dropped ? 'Dropped' : 'Retrying'
    },
    {key: 'attempts', title: 'Attempts', dataIndex: 'attempts'},
    {
      key: 'last',
      title: 'Last failed',
      className: styles.nowrap,
      render: (entity) => displayTime(entity.lastFailed)
    },
    {key: 'error', title: 'Error', render: (entity) => (<FullError error={entity.lastError} />)}
  ];
  return (
    <Table
      size="small"
      rowKey={(entity) => `${entity.objectType}-${entity.objectId}`}
      columns={columns}
      dataSource={matching}
      pagination={false}
      locale={{emptyText: 'No failed entities of this type are listed'}}
    />
  );
}

/**
 * The failures of the last pass of a sync type: the failed storages of a file type, or the
 * failed entities of another type.
 */
export function PassFailuresModal ({type, entities, onClose}) {
  const fileType = !!type && !!FILE_SYNC_STORAGE_TYPES[type.syncType];
  return (
    <Modal
      visible={!!type}
      title={type
        ? `${fileType ? 'Failed storages' : 'Failed entities'}: ${displaySyncType(type.syncType)}`
        : undefined}
      footer={false}
      width={900}
      onCancel={onClose}
    >
      {type && type.lastError ? (
        <div className={styles.modalRow}>
          <b>Last pass:</b> <FullError error={type.lastError} />
        </div>
      ) : null}
      {type && fileType ? (<FailedStorages syncType={type.syncType} />) : null}
      {type && !fileType ? (<FailedEntities syncType={type.syncType} entities={entities} />) : null}
    </Modal>
  );
}

PassFailuresModal.propTypes = {
  type: PropTypes.object,
  entities: PropTypes.oneOfType([PropTypes.array, PropTypes.object]),
  onClose: PropTypes.func
};
