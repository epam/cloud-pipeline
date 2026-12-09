/*
 * Copyright 2017-2021 EPAM Systems, Inc. (https://www.epam.com/)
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
import classNames from 'classnames';
import moment from 'moment-timezone';
import {Icon, message, Popover} from 'antd';
import {inject, observer} from 'mobx-react';
import Markdown from '../../../markdown';
import displayDate from '../../../../../utils/displayDate';
import roleModel from '../../../../../utils/roleModel';
import DSWebDavAccessEnable from '../../../../../models/dataStorage/DataStorageWebDavAccessEnable';
import DSWebDavAccessRemove from '../../../../../models/dataStorage/DataStorageWebDavAccessRemove';
import styles from './request-dav-access.css';

const METADATA_KEY = 'dav-mount';

// Wordings can be customized (globally or per user / group / role)
// with the `ui.controls.settings` preference, using the keys below
const WORDINGS = {
  request: ['dav.access.request', 'Request file system access'],
  disabled: ['dav.access.disabled', 'File system access disabled'],
  enabled: ['dav.access.enabled', 'File system access enabled'],
  enabledTill: ['dav.access.enabled.till', 'File system access enabled till {date}'],
  enabling: ['dav.access.enabling', 'Enabling file system access...'],
  disabling: ['dav.access.disabling', 'Disabling file system access...']
};

function InfoTooltip ({tooltip}) {
  if (!tooltip) {
    return null;
  }
  return (
    <Popover
      content={(<Markdown md={tooltip} />)}
      mouseEnterDelay={1}
    >
      <Icon
        type="info-circle"
        className="cp-text"
      />
    </Popover>
  );
}

function davAccessInfo (value) {
  if (!value) {
    return undefined;
  }
  if (
    (typeof value === 'string' && !Number.isNaN(Number(value))) ||
    typeof value === 'number'
  ) {
    const time = moment.utc(new Date(Number(value) * 1000));
    const now = moment.utc();
    return {
      available: now < time,
      expiresAt: displayDate(time, 'D MMM YYYY, HH:mm')
    };
  }
  if (typeof value === 'boolean') {
    return {
      available: Boolean(value)
    };
  }
  return {
    available: /^true$/i.test(value)
  };
}

function RequestDavAccess (
  {
    metadata = {},
    info,
    reload,
    preferences,
    localization,
    showOnlySummary
  }
) {
  const wording = ([key, defaultValue], parameters) =>
    localization.localizedTemplate(key, defaultValue, parameters);
  const {
    start_request: startRequest,
    done_request: doneRequest
  } = preferences.requestFileSystemAccessTooltip || {};
  const {
    storageId,
    storageMask = 0
  } = info || {};
  const readOnly = !roleModel.writeAllowed({mask: storageMask}) ||
    !storageId ||
    showOnlySummary;
  const {value = undefined} = metadata;
  const accessInfo = davAccessInfo(value);
  let infoString = wording(WORDINGS.request);
  if (readOnly) {
    infoString = wording(WORDINGS.disabled);
  }
  if (accessInfo && accessInfo.available) {
    infoString = wording(WORDINGS.enabled);
    if (accessInfo.expiresAt) {
      infoString = wording(WORDINGS.enabledTill, {date: accessInfo.expiresAt});
    }
    if (!readOnly && !infoString.endsWith('.')) {
      infoString = infoString.concat('.');
    }
  }
  const enabled = accessInfo && accessInfo.available;
  const hint = enabled ? doneRequest : startRequest;
  const enableAccess = () => {
    const hide = message.loading(wording(WORDINGS.enabling), 0);
    const request = new DSWebDavAccessEnable();
    preferences
      .fetchIfNeededOrWait()
      .then(() => {
        const duration = preferences.webdavStorageAccessDurationSeconds;
        const payload = {
          id: storageId,
          time: duration
        };
        return request.send(payload);
      })
      .then(() => {
        if (request.error) {
          throw new Error(request.error);
        }
      })
      .catch(e => message.error(e.message, 5))
      .then(hide)
      .then(() => reload ? reload() : undefined);
  };
  const disableAccess = () => {
    const hide = message.loading(wording(WORDINGS.disabling), 0);
    const request = new DSWebDavAccessRemove(storageId);
    request
      .send()
      .then(() => {
        if (request.error) {
          throw new Error(request.error);
        }
      })
      .catch(e => message.error(e.message, 5))
      .then(hide)
      .then(() => reload ? reload() : undefined);
  };
  return (
    <div
      className={
        classNames(
          styles.container,
          {
            'cp-primary': !enabled && !readOnly,
            'cp-text-not-important': !showOnlySummary && (enabled || readOnly),
            [styles.enabled]: enabled,
            [styles.readOnly]: readOnly
          }
        )
      }
    >
      <span
        style={{marginRight: 5}}
        onClick={!readOnly && !enabled ? enableAccess : undefined}
      >
        {infoString}
      </span>
      <InfoTooltip tooltip={hint} />
      {
        enabled && !readOnly && (
          <a
            className={classNames(styles.disableButton, 'cp-danger')}
            onClick={disableAccess}
          >
            Disable
          </a>
        )
      }
    </div>
  );
}

RequestDavAccess.propTypes = {
  metadata: PropTypes.object,
  readOnly: PropTypes.bool,
  onChange: PropTypes.func,
  info: PropTypes.object,
  reload: PropTypes.func,
  localization: PropTypes.object,
  showOnlySummary: PropTypes.bool
};

export {METADATA_KEY};

// observer: the wordings are loaded after the first render
const RequestDavAccessContainer = inject('preferences', 'localization')(
  observer(RequestDavAccess)
);

// Set here rather than on RequestDavAccess: observer() does not keep the statics
// of a function component
RequestDavAccessContainer.metatadaKey = METADATA_KEY;

export default RequestDavAccessContainer;
