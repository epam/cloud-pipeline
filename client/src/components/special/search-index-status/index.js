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
import {Tooltip, message} from 'antd';
import {observable} from 'mobx';
import {inject, observer} from 'mobx-react';
import DataStorageIndexStatus from '../../../models/dataStorage/DataStorageIndexStatus';
import DataStorageReindex from '../../../models/dataStorage/DataStorageReindex';
import roleModel from '../../../utils/roleModel';
import {
  NOT_REINDEXABLE_STATUSES,
  displayRelativeTime,
  displayTime,
  getIndexStatus
} from './statuses';
import styles from './search-index-status.css';

const REINDEX_REQUESTED_MESSAGE =
  'The storage will be indexed first in the next pass of the search service.';

function Details ({status, description}) {
  const rows = [
    description,
    status.lastSuccess ? `Last indexed: ${displayTime(status.lastSuccess)}` : undefined,
    status.lastFinished && status.lastFinished !== status.lastSuccess
      ? `Last attempt: ${displayTime(status.lastFinished)}`
      : undefined,
    status.lastUpdate ? `Last event update: ${displayTime(status.lastUpdate)}` : undefined,
    status.documents !== undefined && status.documents !== null
      ? `Files: ${status.documents}`
      : undefined,
    status.lastError ? `Error: ${status.lastError}` : undefined
  ].filter(Boolean);
  return (
    <div>
      {rows.map((row, index) => (<div key={index}>{row}</div>))}
    </div>
  );
}

/**
 * When the files of a storage were last indexed for the search, shown beside the storage size.
 */
@inject('preferences')
@observer
class StorageIndexStatus extends React.Component {
  static propTypes = {
    storage: PropTypes.object,
    className: PropTypes.string,
    style: PropTypes.object
  };

  @observable status = undefined;
  @observable requesting = false;

  componentDidMount () {
    this.load();
  }

  componentWillUnmount () {
    this.unmounted = true;
  }

  componentDidUpdate (prevProps) {
    if (this.getStorageId(prevProps) !== this.getStorageId(this.props)) {
      this.load();
    }
  }

  getStorageId (props) {
    const {storage} = props;
    return storage ? storage.id : undefined;
  }

  get canRequestReindex () {
    return roleModel.isOwner(this.props.storage);
  }

  load = async () => {
    const {preferences} = this.props;
    const storageId = this.getStorageId(this.props);
    await preferences.fetchIfNeededOrWait();
    if (storageId === undefined || !preferences.searchEnabled) {
      this.status = undefined;
      return;
    }
    const request = new DataStorageIndexStatus(storageId);
    await request.fetch();
    if (this.unmounted || storageId !== this.getStorageId(this.props)) {
      return;
    }
    this.status = request.error ? undefined : request.value;
  };

  requestReindex = async () => {
    if (this.requesting) {
      return;
    }
    const storageId = this.getStorageId(this.props);
    this.requesting = true;
    const request = new DataStorageReindex(storageId);
    await request.send({});
    if (this.unmounted) {
      return;
    }
    this.requesting = false;
    if (request.error) {
      message.error(request.error, 5);
    } else {
      message.success(REINDEX_REQUESTED_MESSAGE, 5);
      this.status = request.value || this.status;
    }
  };

  renderAction () {
    const {status} = this;
    if (!this.canRequestReindex || NOT_REINDEXABLE_STATUSES.includes(status.displayStatus)) {
      return null;
    }
    if (status.reindexRequested) {
      return (
        <span className={classNames(styles.action, 'cp-text-not-important')}>
          Update requested
        </span>
      );
    }
    return (
      <a
        className={styles.action}
        onClick={this.requestReindex}
        disabled={this.requesting}
      >
        Update search index
      </a>
    );
  }

  render () {
    const {status} = this;
    if (!status) {
      return null;
    }
    const {className, style} = this.props;
    const indexStatus = getIndexStatus(status.displayStatus);
    const time = status.lastSuccess || status.lastUpdate;
    return (
      <div className={classNames(styles.container, 'cp-text', className)} style={style}>
        <span className={styles.label}>Search index:</span>
        <Tooltip
          title={(<Details status={status} description={indexStatus.description} />)}
          placement="top"
        >
          <span className={classNames('cp-tag', indexStatus.tag)}>{indexStatus.label}</span>
        </Tooltip>
        {time ? (
          <span className="cp-text-not-important">{displayRelativeTime(time)}</span>
        ) : null}
        {this.renderAction()}
      </div>
    );
  }
}

export default StorageIndexStatus;
