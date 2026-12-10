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
import classNames from 'classnames';
import {Link} from 'react-router';
import {Alert, Button, Input, Select, Table, Tooltip, message} from 'antd';
import SearchIndexStorages from '../../../../models/search/SearchIndexStorages';
import DataStorageReindex from '../../../../models/dataStorage/DataStorageReindex';
import {
  INDEX_STATUS_ORDER,
  NOT_REINDEXABLE_STATUSES,
  displayDurationMs,
  displayRelativeTime,
  displayTime,
  getIndexStatus
} from '../../../special/search-index-status/statuses';
import styles from './search-indexing.css';

const PAGE_SIZE = 20;
const STORAGE_TYPES = ['S3', 'AZ', 'GS', 'NFS'];
const REINDEX_REQUESTED_MESSAGE =
  'The storage will be indexed first in the next pass of its search service.';

export default class StoragesTable extends React.Component {
  static propTypes = {
    onReindexRequested: PropTypes.func
  };

  state = {
    page: 1,
    statuses: [],
    name: undefined,
    storageTypes: [],
    pending: false,
    error: undefined,
    elements: [],
    total: 0
  };

  componentDidMount () {
    this.reload();
  }

  componentWillUnmount () {
    this.unmounted = true;
  }

  /**
   * Shows the storages of the statuses only, e.g. when a status count is clicked.
   */
  filterByStatuses = (statuses) => {
    this.onFiltersChange({statuses});
  };

  reload = async () => {
    const {page, statuses, name, storageTypes} = this.state;
    this.setState({pending: true});
    const request = new SearchIndexStorages();
    await request.send({
      statuses,
      storageTypes,
      name,
      page,
      pageSize: PAGE_SIZE
    });
    if (this.unmounted) {
      return;
    }
    if (request.error) {
      this.setState({pending: false, error: request.error});
    } else {
      const {elements = [], totalCount = 0} = request.value || {};
      this.setState({
        pending: false,
        error: undefined,
        elements: elements.slice(),
        total: totalCount
      });
    }
  };

  requestReindex = async (storage) => {
    const request = new DataStorageReindex(storage.storageId);
    await request.send({});
    if (this.unmounted) {
      return;
    }
    if (request.error) {
      message.error(request.error, 5);
    } else {
      message.success(REINDEX_REQUESTED_MESSAGE, 5);
      await this.reload();
      if (!this.unmounted && this.props.onReindexRequested) {
        this.props.onReindexRequested();
      }
    }
  };

  onFiltersChange = (filters) => {
    this.setState({...filters, page: 1}, this.reload);
  };

  renderFilters () {
    const {statuses} = this.state;
    return (
      <div className={styles.filters}>
        <Select
          mode="multiple"
          className={styles.filter}
          placeholder="Index status"
          value={statuses}
          onChange={(value) => this.onFiltersChange({statuses: value})}
        >
          {INDEX_STATUS_ORDER.map(status => (
            <Select.Option key={status} value={status}>
              {getIndexStatus(status).label}
            </Select.Option>
          ))}
        </Select>
        <Select
          mode="multiple"
          className={styles.filter}
          placeholder="Storage type"
          value={this.state.storageTypes}
          onChange={(storageTypes) => this.onFiltersChange({storageTypes})}
        >
          {STORAGE_TYPES.map(type => (
            <Select.Option key={type} value={type}>{type}</Select.Option>
          ))}
        </Select>
        <Input.Search
          className={styles.filter}
          placeholder="Storage name"
          onSearch={(name) => this.onFiltersChange({name: name || undefined})}
        />
      </div>
    );
  }

  render () {
    const {elements, total, page, pending, error} = this.state;
    const columns = [
      {
        key: 'name',
        title: 'Storage',
        render: (storage) => (
          <Link to={`/storage/${storage.storageId}`}>{storage.storageName}</Link>
        )
      },
      {key: 'type', title: 'Type', dataIndex: 'storageType'},
      {
        key: 'status',
        title: 'Index status',
        render: (storage) => {
          const status = getIndexStatus(storage.displayStatus);
          return (
            <Tooltip title={storage.lastError || status.description}>
              <span className={classNames('cp-tag', status.tag)}>{status.label}</span>
            </Tooltip>
          );
        }
      },
      {
        key: 'success',
        title: 'Last indexed',
        render: (storage) => storage.lastSuccess ? (
          <Tooltip title={displayTime(storage.lastSuccess)}>
            <span>{displayRelativeTime(storage.lastSuccess)}</span>
          </Tooltip>
        ) : null
      },
      {
        key: 'update',
        title: 'Last event update',
        render: (storage) => displayRelativeTime(storage.lastUpdate)
      },
      {
        key: 'duration',
        title: 'Duration',
        render: (storage) => displayDurationMs(storage.durationMs)
      },
      {key: 'documents', title: 'Files', dataIndex: 'documents'},
      {key: 'failures', title: 'Failures in a row', dataIndex: 'consecutiveFailures'},
      {key: 'service', title: 'Service', dataIndex: 'serviceName'},
      {
        key: 'actions',
        title: '',
        render: (storage) => {
          if (storage.reindexRequested) {
            return (<span className="cp-text-not-important">Requested</span>);
          }
          if (NOT_REINDEXABLE_STATUSES.includes(storage.displayStatus)) {
            return null;
          }
          return (
            <Button size="small" onClick={() => this.requestReindex(storage)}>
              Index first
            </Button>
          );
        }
      }
    ];
    return (
      <div>
        {this.renderFilters()}
        {error ? (<Alert className={styles.alert} type="error" message={error} />) : null}
        <Table
          size="small"
          rowKey="storageId"
          loading={pending}
          columns={columns}
          dataSource={elements}
          locale={{emptyText: 'No storages'}}
          pagination={{
            current: page,
            pageSize: PAGE_SIZE,
            total,
            onChange: (newPage) => this.setState({page: newPage}, this.reload)
          }}
        />
      </div>
    );
  }
}
