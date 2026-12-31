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
import {Tooltip} from 'antd';
import {observable} from 'mobx';
import {inject, observer} from 'mobx-react';
import DataStorageIndexStatus from '../../../models/dataStorage/DataStorageIndexStatus';
import {
  displayTime,
  getIndexStatusDescription,
  getIndexStatusLine
} from './statuses';
import styles from './search-index-status.css';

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
    status.reindexRequested ? 'An update of the search index is requested' : undefined,
    status.lastError ? `Error: ${status.lastError}` : undefined
  ].filter(Boolean);
  return (
    <div className={styles.details}>
      {rows.map((row, index) => (<div key={index}>{row}</div>))}
    </div>
  );
}

/**
 * When the files of a storage were last indexed for the search, in one line such as
 * "Indexed 5 minutes ago", with the details in a tooltip. Shown on top of the storage size
 * widget, which the search index feeds.
 */
@inject('preferences')
@observer
class StorageIndexStatus extends React.Component {
  static propTypes = {
    storage: PropTypes.object,
    /** Changing it reloads the status, e.g. after a re-index request. */
    version: PropTypes.number,
    /** Called with the loaded status, or with undefined when there is none to show. */
    onStatusLoaded: PropTypes.func,
    className: PropTypes.string,
    style: PropTypes.object
  };

  @observable status = undefined;

  componentDidMount () {
    this.load();
  }

  componentDidUpdate (prevProps) {
    if (
      this.getStorageId(prevProps) !== this.getStorageId(this.props) ||
      prevProps.version !== this.props.version
    ) {
      this.load();
    }
  }

  componentWillUnmount () {
    this.unmounted = true;
  }

  getStorageId (props) {
    const {storage} = props;
    return storage ? storage.id : undefined;
  }

  load = async () => {
    const {preferences} = this.props;
    const storageId = this.getStorageId(this.props);
    // only the latest load sets the status: an earlier one may answer after it
    this.loadToken = (this.loadToken || 0) + 1;
    const token = this.loadToken;
    await preferences.fetchIfNeededOrWait();
    if (this.unmounted || token !== this.loadToken) {
      return;
    }
    if (storageId === undefined || !preferences.searchEnabled) {
      this.setStatus(undefined);
      return;
    }
    const request = new DataStorageIndexStatus(storageId);
    await request.fetch();
    if (this.unmounted || token !== this.loadToken) {
      return;
    }
    this.setStatus(request.error ? undefined : request.value);
  };

  setStatus = (status) => {
    const {onStatusLoaded} = this.props;
    this.status = status;
    if (onStatusLoaded) {
      onStatusLoaded(status);
    }
  };

  render () {
    const {status} = this;
    if (!status) {
      return null;
    }
    const line = getIndexStatusLine(status);
    if (!line) {
      return null;
    }
    const {className, style} = this.props;
    return (
      <div className={classNames(styles.container, className)} style={style}>
        <Tooltip
          title={(<Details status={status} description={getIndexStatusDescription(status)} />)}
          placement="top"
        >
          <span className={line.className || 'cp-text-not-important'}>{line.text}</span>
        </Tooltip>
      </div>
    );
  }
}

export default StorageIndexStatus;
