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

import moment from 'moment-timezone';
import displayDate from '../../../utils/displayDate';
import {displayDurationInSeconds} from '../../../utils/displayDuration';

/**
 * The index statuses of a storage, as the API resolves them (SearchIndexDisplayStatus).
 * `tag` is the modifier of the themed `cp-tag` class.
 */
export const INDEX_STATUSES = {
  UP_TO_DATE: {
    label: 'Indexed',
    tag: 'success',
    description: 'The files of the storage were indexed for search recently.'
  },
  OUTDATED: {
    label: 'Index outdated',
    tag: 'warning',
    description: 'The files were last indexed longer ago than the threshold: ' +
      'the search may miss recent changes.'
  },
  INDEXING: {
    label: 'Indexing',
    tag: 'primary',
    description: 'A search service is indexing the files of the storage now.'
  },
  FAILED: {
    label: 'Indexing failed',
    tag: 'critical',
    description: 'The last indexing of the storage failed: the search shows the files ' +
      'of the last successful indexing.'
  },
  EXCLUDED: {
    label: 'Excluded from search',
    tag: 'disabled',
    description: 'The storage is excluded from the search indexing by its attributes.'
  },
  NEVER_INDEXED: {
    label: 'Not indexed yet',
    tag: 'warning',
    description: 'The files of the storage were not indexed yet.'
  },
  INCREMENTAL: {
    label: 'Updated by events',
    tag: 'primary',
    description: 'The search index is updated by the file system events, ' +
      'without a full indexing of the storage.'
  },
  SERVICE_DOWN: {
    label: 'Search service down',
    tag: 'critical',
    description: 'The search service that indexes this storage type is not running.'
  },
  NO_SERVICE: {
    label: 'Not indexed',
    tag: 'disabled',
    description: 'No search service indexes this storage type.'
  }
};

/** No running search service would serve a request to index a storage with these statuses. */
export const NOT_REINDEXABLE_STATUSES = ['EXCLUDED', 'NO_SERVICE', 'SERVICE_DOWN'];

export const INDEX_STATUS_ORDER = [
  'FAILED',
  'SERVICE_DOWN',
  'OUTDATED',
  'NEVER_INDEXED',
  'INDEXING',
  'UP_TO_DATE',
  'INCREMENTAL',
  'EXCLUDED',
  'NO_SERVICE'
];

export function getIndexStatus (displayStatus) {
  return INDEX_STATUSES[displayStatus] || {label: displayStatus || 'Unknown', tag: 'disabled'};
}

/**
 * @param {string} date - a UTC date from the API
 * @returns {string} e.g. "3 hours ago", or an empty string
 */
export function displayRelativeTime (date) {
  if (!date) {
    return '';
  }
  // a server clock ahead of the browser's would read "in a few seconds"
  return moment.min(moment.utc(date), moment()).fromNow();
}

/**
 * The status of a storage in one line, e.g. "Indexed 5 minutes ago", as the storage size
 * widget shows it. `className` colors a problem only.
 * @param {object} status - the storage's index status from the API
 * @returns {{text: string, className: string|undefined}|undefined} undefined when
 * no search service indexes the storage
 */
export function getIndexStatusLine (status) {
  const {
    displayStatus,
    lastSuccess,
    lastFinished,
    lastUpdate
  } = status || {};
  const withTime = (text, time) => time ? `${text} ${displayRelativeTime(time)}` : text;
  switch (displayStatus) {
    case 'UP_TO_DATE':
      return {text: withTime('Indexed', lastSuccess)};
    case 'OUTDATED':
      return {text: withTime('Indexed', lastSuccess), className: 'cp-warning'};
    case 'INDEXING':
      return {
        text: lastSuccess
          ? `Indexing now (last indexed ${displayRelativeTime(lastSuccess)})`
          : 'Indexing now'
      };
    case 'FAILED':
      return {text: withTime('Indexing failed', lastFinished), className: 'cp-error'};
    case 'NEVER_INDEXED':
      return {text: 'Not indexed yet', className: 'cp-warning'};
    case 'INCREMENTAL':
      return {text: withTime('Updated by events', lastUpdate || lastSuccess)};
    case 'EXCLUDED':
      return {text: 'Excluded from search'};
    case 'SERVICE_DOWN':
      return {text: 'Search service is down', className: 'cp-error'};
    case 'NO_SERVICE':
      return undefined;
    default:
      return {text: getIndexStatus(displayStatus).label};
  }
}

/**
 * What a storage's index status means, for its tooltip. A failed indexing with no success
 * recorded may still have files in the search, from before the status was recorded.
 */
export function getIndexStatusDescription (status) {
  const {displayStatus, lastSuccess} = status || {};
  if (displayStatus === 'FAILED' && !lastSuccess) {
    return 'The indexing of the storage failed, and no successful indexing is recorded for it yet.';
  }
  return getIndexStatus(displayStatus).description;
}

export function displayTime (date) {
  return date ? displayDate(date) : '';
}

export function displayDurationMs (durationMs) {
  if (durationMs === undefined || durationMs === null) {
    return '';
  }
  return displayDurationInSeconds(Math.round(durationMs / 1000));
}

/**
 * The duration of a storage's indexing, as the storages table shows it. While the storage is
 * being indexed, the search service keeps the duration of its previous indexing until this one
 * ends: the table shows how long the current one has been running instead, and the previous
 * duration in the tooltip.
 * @param {object} storage - the storage's index status from the API
 * @returns {{text: string, tooltip: string|undefined}}
 */
export function getStorageDuration (storage) {
  const {displayStatus, lastStarted, durationMs} = storage || {};
  if (displayStatus !== 'INDEXING' || !lastStarted) {
    return {text: displayDurationMs(durationMs)};
  }
  // a server clock ahead of the browser's would give a negative duration
  const runningMs = Math.max(0, moment().diff(moment.utc(lastStarted)));
  const previous = displayDurationMs(durationMs);
  return {
    text: `running for ${displayDurationMs(runningMs)}`,
    tooltip: `Started ${displayTime(lastStarted)}.` +
      (previous ? ` The previous indexing took ${previous}.` : '')
  };
}

/** The sync types, as the search services name them, in words. */
const SYNC_TYPE_NAMES = {
  S3_FILE: 'S3 files',
  AZ_BLOB_FILE: 'Azure blob files',
  GS_FILE: 'GCS files',
  NFS_FILE: 'NFS files',
  NFS_FILE_OBSERVER: 'NFS file events',
  S3_STORAGE: 'S3 storages',
  AZ_BLOB_STORAGE: 'Azure storages',
  GS_STORAGE: 'GCS storages',
  NFS_STORAGE: 'NFS storages',
  PIPELINE_RUN: 'Runs',
  PIPELINE: 'Pipelines',
  TOOL: 'Tools',
  TOOL_GROUP: 'Tool groups',
  DOCKER_REGISTRY: 'Docker registries',
  FOLDER: 'Folders',
  CONFIGURATION: 'Configurations',
  ISSUE: 'Issues',
  METADATA_ENTITY: 'Metadata entities'
};

export function displaySyncType (syncType) {
  return SYNC_TYPE_NAMES[syncType] || syncType;
}
