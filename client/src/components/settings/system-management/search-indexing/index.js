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
import SubSettings from '../../sub-settings';
import StoragesTable from './storages-table';
import {
  ErrorModal,
  FILE_SYNC_STORAGE_TYPES,
  PassFailuresModal,
  hasFailureList
} from './failures-modal';
import {
  INDEX_STATUS_ORDER,
  displayDurationMs,
  displayRelativeTime,
  displaySyncType,
  displayTime,
  getIndexStatus
} from '../../../special/search-index-status/statuses';
import styles from './search-indexing.css';
import {
  adminSettingsReadOnly,
  canViewAdminSettings,
  getAuthenticatedUser
} from '../../utilities/settings-access';

const FILE_SYNC_TYPES = Object.keys(FILE_SYNC_STORAGE_TYPES);
const INDEXES_MAX_LENGTH = 100;
const PASS_STATUS_TAGS = {
  SUCCESS: 'success',
  FAILED: 'critical',
  RUNNING: 'primary',
  EXCLUDED: 'disabled'
};

function Tag ({type, children}) {
  return (
    <span className={classNames('cp-tag', type, styles.tag)}>{children}</span>
  );
}

/**
 * The sync types a service indexes, cut after the last whole type within INDEXES_MAX_LENGTH
 * characters, with the full list in a tooltip.
 */
export function Indexes ({synchronizers}) {
  const text = (synchronizers || []).slice().map(displaySyncType).join(', ');
  if (text.length <= INDEXES_MAX_LENGTH) {
    return (<span>{text}</span>);
  }
  // a separator right after the limit still ends a whole type within it
  const lastType = text.slice(0, INDEXES_MAX_LENGTH + 2).lastIndexOf(', ');
  const cut = text.slice(0, lastType > 0 ? lastType : INDEXES_MAX_LENGTH);
  return (
    <Tooltip title={text} overlayClassName={styles.errorTooltip}>
      <span>{`${cut}, ...`}</span>
    </Tooltip>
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

/** Green while the service reports its heartbeat within the timeout, red after it. */
function Heartbeat ({service}) {
  const {alive, heartbeat} = service;
  return (
    <Tooltip
      title={heartbeat
        ? `Last heartbeat: ${displayTime(heartbeat)} (${displayRelativeTime(heartbeat)})`
        : 'No heartbeat received'}
    >
      <span
        className={classNames(styles.indicator, alive ? 'cp-success' : 'cp-error')}
        aria-label={alive ? 'Running' : 'Down'}
      />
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

function displayCount (count) {
  return Number(count).toLocaleString('en-US');
}

/**
 * The storages of its file types a service takes, or null for all of them.
 */
export function displayStorageFilter (filter) {
  if (!filter) {
    return null;
  }
  const {minDocuments = 0, maxDocuments, include, exclude, unsized} = filter;
  const parts = [];
  if (maxDocuments !== undefined && maxDocuments !== null) {
    parts.push(`${displayCount(minDocuments)} to ${displayCount(maxDocuments - 1)} documents`);
  } else if (minDocuments > 0) {
    parts.push(`${displayCount(minDocuments)} documents or more`);
  }
  if (parts.length > 0) {
    parts.push(unsized ? 'or not indexed yet' : 'indexed before');
  } else if (!unsized) {
    parts.push('indexed before');
  }
  if (include) {
    parts.push(`with ${include}`);
  }
  if (exclude) {
    parts.push(`without ${exclude}`);
  }
  return `Storages: ${parts.join(', ')}`;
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
    if (item.duplicated && item.split) {
      warnings.push({
        type: 'warning',
        message: `${name}: some storages are taken by more than one running pod ` +
          `(${item.services.join(', ')}): they are indexed twice.`
      });
    } else if (item.duplicated) {
      warnings.push({
        type: 'warning',
        message: `${name} are indexed by more than one running pod ` +
          `(${item.services.join(', ')}): the work is done twice.`
      });
    }
    if (item.uncovered) {
      warnings.push({
        type: 'warning',
        message: `${name}: the storage filters of the running pods ` +
          `(${item.services.join(', ')}) leave some storages to none of them: they are not indexed.`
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
    pending: false,
    failuresType: undefined,
    errorEntity: undefined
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

  /** Refresh, the load error, and a note; the left panel names the section. */
  renderSectionHeader (note) {
    const {error, pending} = this.state;
    return (
      <div>
        <div className={styles.header}>
          <span>{note}</span>
          <Button size="small" icon="reload" onClick={this.refresh} disabled={pending}>
            Refresh
          </Button>
        </div>
        {error ? (<Alert className={styles.alert} type="error" message={error} />) : null}
      </div>
    );
  }

  renderServices () {
    const {services = []} = this.state.summary;
    const columns = [
      {
        key: 'heartbeat',
        title: '',
        render: (service) => (<Heartbeat service={service} />)
      },
      {
        key: 'service',
        title: 'Service',
        className: styles.nowrap,
        render: (service) => (
          <div>
            <div>{service.serviceName}</div>
            <div>{service.podName}</div>
          </div>
        )
      },
      {
        key: 'synchronizers',
        title: 'Indexes',
        render: (service) => (
          <div>
            <Indexes synchronizers={service.synchronizers} />
            {service.storageFilter ? (
              <div className="cp-text-not-important">
                {displayStorageFilter(service.storageFilter)}
              </div>
            ) : null}
          </div>
        )
      },
      {
        key: 'schedule',
        title: 'Cycle',
        className: styles.nowrap,
        render: (service) => displayDurationMs(service.schedulerDelay)
      },
      {key: 'activity', title: 'Doing now', dataIndex: 'activity'},
      {
        key: 'cycle',
        title: 'Last cycle',
        className: styles.nowrap,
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
      }
    ];
    return (
      <div key="services" className={styles.section}>
        {this.renderSectionHeader()}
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
          className={styles.servicesTable}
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
            className={classNames(
              'cp-tag',
              'link',
              getIndexStatus(status).tag,
              styles.tag,
              styles.count
            )}
            onClick={() => this.onStatusClick(status)}
          >
            {getIndexStatus(status).label}: {storageCounts[status]}
          </a>
        ))}
      </div>
    );
  }

  renderStorages () {
    // the table is unmounted when another section is shown: its filters and page are kept here
    return (
      <div key="storages" className={styles.section}>
        {this.renderSectionHeader()}
        {this.renderCounts()}
        <StoragesTable
          ref={(table) => { this.storagesTable = table; }}
          onReindexRequested={this.loadSummary}
          readOnly={adminSettingsReadOnly(getAuthenticatedUser(this.props.authenticatedUserInfo))}
          initialQuery={this.storagesQuery}
          onQueryChange={(query) => { this.storagesQuery = query; }}
        />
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
          <span className={styles.nowrap}>
            <Tag type={PASS_STATUS_TAGS[type.status]}>{type.status}</Tag>
            {' '}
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
      {
        key: 'error',
        title: 'Error',
        render: (type) => {
          if (!hasFailureList(type.syncType)) {
            return (<ErrorText error={type.lastError} />);
          }
          return type.lastError || type.failed > 0 ? (
            <a
              className={classNames(styles.error, 'cp-error')}
              onClick={() => this.setState({failuresType: type})}
            >
              {type.lastError || `${type.failed} failed`}
            </a>
          ) : null;
        }
      }
    ];
    return (
      <div key="passes" className={styles.section}>
        {this.renderSectionHeader()}
        <PassFailuresModal
          type={this.state.failuresType}
          entities={this.state.summary.failedEntities}
          onClose={() => this.setState({failuresType: undefined})}
        />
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
      {
        key: 'error',
        title: 'Error',
        render: (entity) => entity.lastError ? (
          <a
            className={classNames(styles.error, 'cp-error')}
            onClick={() => this.setState({errorEntity: entity})}
          >
            {entity.lastError}
          </a>
        ) : null
      }
    ];
    const {errorEntity} = this.state;
    return (
      <div key="failed" className={styles.section}>
        {this.renderSectionHeader(failedEntitiesCount > failedEntities.length
          ? `The latest ${failedEntities.length} of ${failedEntitiesCount}`
          : undefined)}
        <Table
          size="small"
          rowKey={(entity) => `${entity.objectType}-${entity.objectId}`}
          columns={columns}
          dataSource={(failedEntities || []).slice()}
          pagination={false}
          locale={{emptyText: 'No entities failed to be indexed'}}
        />
        <ErrorModal
          title={errorEntity
            ? `Indexing error: ${displaySyncType(errorEntity.objectType)} ${errorEntity.objectId}`
            : undefined}
          timeLabel="Last failed"
          time={errorEntity ? errorEntity.lastFailed : undefined}
          error={errorEntity ? errorEntity.lastError : undefined}
          onClose={() => this.setState({errorEntity: undefined})}
        />
      </div>
    );
  }

  render () {
    const {authenticatedUserInfo} = this.props;
    if (!authenticatedUserInfo.loaded && authenticatedUserInfo.pending) {
      return null;
    }
    if (!canViewAdminSettings(getAuthenticatedUser(authenticatedUserInfo))) {
      return (
        <Alert type="error" message="Access is denied" />
      );
    }
    const {summary, error} = this.state;
    if (!summary && !error) {
      return (<LoadingView />);
    }
    if (!summary) {
      return this.renderSectionHeader();
    }
    const {failedEntitiesCount = 0} = summary;
    const sections = [
      {key: 'services', title: 'Search services', render: () => this.renderServices()},
      {key: 'storages', title: 'Storages', render: () => this.renderStorages()},
      {key: 'passes', title: 'Last pass per type', render: () => this.renderTypes()},
      {
        key: 'failed',
        title: `Failed entities (${failedEntitiesCount})`,
        render: () => this.renderFailedEntities()
      }
    ];
    return (
      <SubSettings className={styles.container} sections={sections} />
    );
  }
}

export default inject('authenticatedUserInfo')(observer(SearchIndexing));
