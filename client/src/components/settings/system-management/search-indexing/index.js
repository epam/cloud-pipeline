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
import {inject, observer} from 'mobx-react';
import classNames from 'classnames';
import {Alert, Button, Table, Tooltip} from 'antd';
import SearchIndexStatus from '../../../../models/search/SearchIndexStatus';
import LoadingView from '../../../special/LoadingView';
import StoragesTable from './storages-table';
import {
  INDEX_STATUS_ORDER,
  displayDurationMs,
  displayRelativeTime,
  displaySyncType,
  displayTime,
  getIndexStatus
} from '../../../special/search-index-status/statuses';
import styles from './search-indexing.css';

const FILE_SYNC_TYPES = ['S3_FILE', 'AZ_BLOB_FILE', 'GS_FILE', 'NFS_FILE'];
const PASS_STATUS_TAGS = {
  SUCCESS: 'success',
  FAILED: 'critical',
  RUNNING: 'primary',
  EXCLUDED: 'disabled'
};

function Tag ({type, children}) {
  return (
    <span className={classNames('cp-tag', type)}>{children}</span>
  );
}

function RelativeTime ({date}) {
  if (!date) {
    return null;
  }
  return (
    <Tooltip title={displayTime(date)}>
      <span>{displayRelativeTime(date)}</span>
    </Tooltip>
  );
}

function ErrorText ({error}) {
  if (!error) {
    return null;
  }
  return (
    <Tooltip title={error} overlayClassName={styles.errorTooltip}>
      <span className={classNames(styles.error, 'cp-error')}>{error}</span>
    </Tooltip>
  );
}

/**
 * The warnings about the coverage of the sync types by the running search services.
 */
export function coverageWarnings (summary) {
  const {services = [], coverage = []} = summary || {};
  if (services.length === 0) {
    return [{
      type: 'warning',
      message: 'No search service has reported its status yet.'
    }];
  }
  const warnings = [];
  const notHandled = [];
  coverage.forEach(item => {
    const name = displaySyncType(item.syncType);
    const handled = (item.services || []).length > 0 || (item.incrementalServices || []).length > 0;
    if (item.duplicated) {
      warnings.push({
        type: 'warning',
        message: `${name} are indexed by more than one running pod ` +
          `(${item.services.join(', ')}): the work is done twice.`
      });
    }
    if (!handled && (item.downServices || []).length > 0) {
      warnings.push({
        type: 'error',
        message: `${name}: the search service ${item.downServices.join(', ')} is down.`
      });
    } else if (!handled && FILE_SYNC_TYPES.includes(item.syncType)) {
      notHandled.push(name);
    }
  });
  if (notHandled.length > 0) {
    warnings.push({
      type: 'info',
      message: `Not indexed by any running search service: ${notHandled.join(', ')}.`
    });
  }
  return warnings;
}

class SearchIndexing extends React.Component {
  state = {
    summary: undefined,
    error: undefined,
    pending: false
  };

  componentDidMount () {
    this.loadSummary();
  }

  componentWillUnmount () {
    this.unmounted = true;
  }

  loadSummary = async () => {
    if (this.unmounted) {
      return;
    }
    this.setState({pending: true});
    const request = new SearchIndexStatus();
    await request.fetch();
    if (this.unmounted) {
      return;
    }
    this.setState({
      pending: false,
      error: request.error,
      summary: request.error ? this.state.summary : request.value
    });
  };

  refresh = () => {
    this.loadSummary();
    this.storagesTable && this.storagesTable.reload();
  };

  onStatusClick = (status) => {
    this.storagesTable && this.storagesTable.filterByStatuses([status]);
  };

  renderHeader () {
    const {summary, pending} = this.state;
    return (
      <div className={styles.header}>
        <span className="cp-text">
          {summary
            ? `A storage index is outdated after ${summary.staleThresholdHours} hours; ` +
              `a search service is down after ${summary.heartbeatTimeoutSec} seconds ` +
              'without a heartbeat.'
            : null}
        </span>
        <Button size="small" icon="reload" onClick={this.refresh} disabled={pending}>
          Refresh
        </Button>
      </div>
    );
  }

  renderServices () {
    const {services = []} = this.state.summary;
    const columns = [
      {key: 'service', title: 'Service', dataIndex: 'serviceName'},
      {key: 'pod', title: 'Pod', dataIndex: 'podName'},
      {
        key: 'state',
        title: 'State',
        render: (service) => service.alive
          ? (<Tag type="success">Running</Tag>)
          : (<Tag type="critical">Down</Tag>)
      },
      {
        key: 'synchronizers',
        title: 'Indexes',
        render: (service) => (service.synchronizers || []).slice().map(displaySyncType).join(', ')
      },
      {
        key: 'schedule',
        title: 'Pause between cycles',
        render: (service) => displayDurationMs(service.schedulerDelay)
      },
      {key: 'activity', title: 'Doing now', dataIndex: 'activity'},
      {
        key: 'cycle',
        title: 'Last cycle',
        render: (service) => (
          <div>
            {service.cycleStarted ? (
              <div>Started <RelativeTime date={service.cycleStarted} /></div>
            ) : null}
            {service.cycleFinished ? (
              <div>Finished <RelativeTime date={service.cycleFinished} /></div>
            ) : null}
          </div>
        )
      },
      {
        key: 'heartbeat',
        title: 'Heartbeat',
        render: (service) => (<RelativeTime date={service.heartbeat} />)
      }
    ];
    return (
      <div className={styles.section}>
        <h3>Search services</h3>
        {coverageWarnings(this.state.summary).map((warning, index) => (
          <Alert
            key={index}
            className={styles.alert}
            type={warning.type}
            message={warning.message}
            showIcon
          />
        ))}
        <Table
          size="small"
          rowKey={(service) => `${service.serviceName}-${service.podName}`}
          columns={columns}
          dataSource={(services || []).slice()}
          pagination={false}
          locale={{emptyText: 'No search services'}}
        />
      </div>
    );
  }

  renderCounts () {
    const {storageCounts = {}} = this.state.summary;
    const statuses = INDEX_STATUS_ORDER.filter(status => storageCounts[status] > 0);
    return (
      <div className={styles.counts}>
        {statuses.map(status => (
          <a
            key={status}
            className={classNames('cp-tag', 'link', getIndexStatus(status).tag, styles.count)}
            onClick={() => this.onStatusClick(status)}
          >
            {getIndexStatus(status).label}: {storageCounts[status]}
          </a>
        ))}
      </div>
    );
  }

  renderTypes () {
    const {types = []} = this.state.summary;
    const columns = [
      {key: 'type', title: 'Type', render: (type) => displaySyncType(type.syncType)},
      {
        key: 'status',
        title: 'Last pass',
        render: (type) => (
          <span>
            <Tag type={PASS_STATUS_TAGS[type.status]}>{type.status}</Tag>
            <RelativeTime date={type.lastFinished} />
          </span>
        )
      },
      {
        key: 'success',
        title: 'Last success',
        render: (type) => (<RelativeTime date={type.lastSuccess} />)
      },
      {key: 'duration', title: 'Duration', render: (type) => displayDurationMs(type.durationMs)},
      {key: 'events', title: 'Events loaded', dataIndex: 'eventsLoaded'},
      {key: 'documents', title: 'Documents', dataIndex: 'documents'},
      {key: 'failed', title: 'Failed', dataIndex: 'failed'},
      {key: 'service', title: 'Service', dataIndex: 'serviceName'},
      {key: 'error', title: 'Error', render: (type) => (<ErrorText error={type.lastError} />)}
    ];
    return (
      <div className={styles.section}>
        <h3>Last pass per type</h3>
        <Table
          size="small"
          rowKey="syncType"
          columns={columns}
          dataSource={(types || []).slice()}
          pagination={false}
          locale={{emptyText: 'No passes recorded'}}
        />
      </div>
    );
  }

  renderFailedEntities () {
    const {failedEntities = [], failedEntitiesCount = 0} = this.state.summary;
    if (failedEntitiesCount === 0) {
      return null;
    }
    const columns = [
      {key: 'type', title: 'Type', render: (entity) => displaySyncType(entity.objectType)},
      {key: 'id', title: 'ID', dataIndex: 'objectId'},
      {
        key: 'state',
        title: 'State',
        render: (entity) => entity.dropped
          ? (<Tag type="critical">Dropped</Tag>)
          : (<Tag type="warning">Retrying</Tag>)
      },
      {key: 'attempts', title: 'Attempts', dataIndex: 'attempts'},
      {
        key: 'first',
        title: 'First failed',
        render: (entity) => (<RelativeTime date={entity.firstFailed} />)
      },
      {
        key: 'last',
        title: 'Last failed',
        render: (entity) => (<RelativeTime date={entity.lastFailed} />)
      },
      {key: 'error', title: 'Error', render: (entity) => (<ErrorText error={entity.lastError} />)}
    ];
    return (
      <div className={styles.section}>
        <h3>
          Entities that failed to be indexed
          {failedEntitiesCount > failedEntities.length
            ? ` (latest ${failedEntities.length} of ${failedEntitiesCount})`
            : ` (${failedEntitiesCount})`}
        </h3>
        <Table
          size="small"
          rowKey={(entity) => `${entity.objectType}-${entity.objectId}`}
          columns={columns}
          dataSource={(failedEntities || []).slice()}
          pagination={false}
        />
      </div>
    );
  }

  render () {
    const {authenticatedUserInfo} = this.props;
    if (!authenticatedUserInfo.loaded && authenticatedUserInfo.pending) {
      return null;
    }
    if (!authenticatedUserInfo.value || !authenticatedUserInfo.value.admin) {
      return (
        <Alert type="error" message="Access is denied" />
      );
    }
    const {summary, error} = this.state;
    if (!summary && !error) {
      return (<LoadingView />);
    }
    return (
      <div className={styles.container}>
        {error ? (<Alert className={styles.alert} type="error" message={error} />) : null}
        {this.renderHeader()}
        {summary ? this.renderServices() : null}
        {summary ? (
          <div className={styles.section}>
            <h3>Storages</h3>
            {this.renderCounts()}
            <StoragesTable
              ref={(table) => { this.storagesTable = table; }}
              onReindexRequested={this.loadSummary}
            />
          </div>
        ) : null}
        {summary ? this.renderTypes() : null}
        {summary ? this.renderFailedEntities() : null}
      </div>
    );
  }
}

export default inject('authenticatedUserInfo')(observer(SearchIndexing));
