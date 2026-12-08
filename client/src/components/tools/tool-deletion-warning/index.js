/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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
import ReactDOM from 'react-dom';
import PropTypes from 'prop-types';
import {Button, Checkbox, Icon, Modal, message, Radio, Row} from 'antd';
import LoadTool from '../../../models/tools/LoadTool';
import dockerRegistries from '../../../models/tools/DockerRegistriesTree';
import PipelineRunSingleFilter from '../../../models/pipelines/PipelineRunSingleFilter';
import registryName from '../registryName';
import {LATEST_VERSION} from '../../../utils/tool-default-version';
import {
  VersionDeletionModes,
  getDeletedDefaultVersion,
  imageDeletionRemovesAllVersions
} from './version-deletion-modes';

class ToolDeletionWarning extends React.Component {
  constructor (props) {
    super(props);
    this.state = {
      showGroupAlert: false,
      groupAlertConfirmed: true,
      error: undefined,
      visible: false,
      resolve: undefined,
      runs: [],
      sharingVersions: [],
      versions: [],
      deletionMode: VersionDeletionModes.tag
    };
  }

  componentDidMount () {
    const {onInitialized} = this.props;
    onInitialized && onInitialized(this);
  }

  display (title, runs, opts = {}) {
    if (this.displayPromise) {
      return this.displayPromise;
    }
    const {
      showGroupAlert,
      error,
      name,
      total,
      onNavigateToRuns,
      defaultVersion,
      sharingVersions = [],
      versions = []
    } = opts;
    this.displayPromise = new Promise((resolve) => {
      const resolveFn = async (...opts) => {
        this.displayPromise = null;
        await resolve(...opts);
        this.setState({
          showGroupAlert: false,
          groupAlertConfirmed: true,
          visible: false,
          runs: [],
          total: 0,
          error: undefined,
          resolve: undefined,
          onNavigateToRuns: undefined,
          defaultVersion: undefined,
          sharingVersions: [],
          versions: [],
          deletionMode: VersionDeletionModes.tag
        });
      };
      this.setState({
        showGroupAlert,
        groupAlertConfirmed: !showGroupAlert,
        visible: true,
        title,
        total,
        name,
        runs,
        error,
        resolve: resolveFn,
        onNavigateToRuns,
        defaultVersion,
        sharingVersions,
        versions,
        deletionMode: VersionDeletionModes.tag
      });
    });
    return this.displayPromise;
  }

  renderGroupAlert = () => {
    const {
      name,
      groupAlertConfirmed
    } = this.state;
    const onConfirmChanged = (e) => {
      this.setState({groupAlertConfirmed: e.target.checked});
    };
    return (
      <Row>
        <Row>
          Group <b>{name || ''}</b> has child tools, do you want to delete
          them?
        </Row>
        <Row style={{
          fontSize: 12,
          marginTop: 8,
          marginBottom: 8
        }}>
          <Checkbox
            checked={groupAlertConfirmed}
            onChange={onConfirmChanged}>Delete child tools</Checkbox>
        </Row>
      </Row>
    );
  };

  renderActiveRunsWarning = () => {
    const {runs, total, onNavigateToRuns, resolve} = this.state;
    if (runs && runs.length > 0) {
      const onClick = () => {
        if (onNavigateToRuns && resolve) {
          resolve(false);
          onNavigateToRuns();
        }
      };
      return (
        <Row style={{marginTop: 5, marginBottom: 5}}>
          <Row>
            <b>You are going to delete a tool/version, which is currently in use</b>
            <div style={{display: 'inline-block', marginLeft: 5}}>
              (
              {
                runs
                  .map(({id}, index) =>
                    (<span key={id} style={{marginLeft: index > 0 ? 5 : 0}}>#{id}</span>)
                  )
              }
              {
                total > runs.length
                  ? (
                    <span
                      style={{marginLeft: 5}}
                    >
                      <a onClick={onClick}>and {total - runs.length} more</a>
                    </span>
                  )
                  : undefined
              }
              ).
            </div>
          </Row>
          <Row>
            While the operation will succeed - this may cause unexpected behavior for the users running the jobs.
          </Row>
        </Row>
      );
    }
    return null;
  };

  /**
   * The mode the deletion is confirmed with, or nothing for a version, that shares its image with
   * no other version: the API deletes such a version by its image
   */
  get selectedDeletionMode () {
    const {sharingVersions = [], deletionMode} = this.state;
    return sharingVersions.length ? deletionMode : undefined;
  }

  renderVersionDeletionModes = () => {
    const {
      name,
      sharingVersions = [],
      versions = [],
      deletionMode
    } = this.state;
    if (!sharingVersions.length) {
      return null;
    }
    const onModeChanged = (e) => {
      this.setState({deletionMode: e.target.value});
    };
    const imageDeletionDisabled = imageDeletionRemovesAllVersions(sharingVersions, versions.length);
    const radioStyle = {display: 'block', lineHeight: '24px'};
    return (
      <Row style={{marginTop: 5, marginBottom: 10}}>
        <Row style={{marginBottom: 5}}>
          Version <b>{name}</b> points to the same image as
          {sharingVersions.length > 1 ? ' versions ' : ' version '}
          <b>{sharingVersions.join(', ')}</b>.
        </Row>
        <Radio.Group
          value={deletionMode}
          onChange={onModeChanged}
        >
          <Radio
            style={radioStyle}
            value={VersionDeletionModes.tag}
          >
            Delete tag only
          </Radio>
          <Radio
            style={radioStyle}
            value={VersionDeletionModes.digest}
            disabled={imageDeletionDisabled}
          >
            Delete image (also removes tags: {sharingVersions.join(', ')})
          </Radio>
        </Radio.Group>
        {
          imageDeletionDisabled && (
            <Row className="cp-text-not-important" style={{fontSize: 'smaller'}}>
              Every version of the tool points to this image, it cannot be deleted.
            </Row>
          )
        }
      </Row>
    );
  };

  onConfirm = () => {
    const {resolve} = this.state;
    if (resolve) {
      resolve(this.selectedDeletionMode || true);
    }
  };

  renderDefaultVersionWarning = () => {
    const {name, defaultVersion, sharingVersions, versions} = this.state;
    const {
      deletedDefaultVersion,
      replacementVersion
    } = getDeletedDefaultVersion({
      version: name,
      sharingVersions,
      mode: this.selectedDeletionMode,
      defaultVersion,
      versions
    }) || {};
    if (deletedDefaultVersion) {
      return (
        <Row style={{marginTop: 5, marginBottom: 5}}>
          <b>You are going to delete the default version of the tool.</b>
          {' '}
          {
            deletedDefaultVersion !== name && (
              <span>
                The default version <i>{deletedDefaultVersion}</i> refers to the same image,
                so the registry deletes it as well.
                {' '}
              </span>
            )
          }
          {
            replacementVersion === LATEST_VERSION && (
              <span>
                Once it is deleted, the tool has no default version,
                and the <i>latest</i> version is used instead.
              </span>
            )
          }
          {
            replacementVersion && replacementVersion !== LATEST_VERSION && (
              <span>
                Once it is deleted, the tool has no default version,
                and the only version <i>{replacementVersion}</i> is used instead.
              </span>
            )
          }
          {
            !replacementVersion && (
              <span>
                Once it is deleted, the tool has no default version,
                and no <i>latest</i> version either.
              </span>
            )
          }
        </Row>
      );
    }
    return null;
  };

  render () {
    const {visible, title, resolve, showGroupAlert, groupAlertConfirmed} = this.state;
    return (
      <Modal
        visible={visible}
        closable={false}
        title={false}
        bodyStyle={{wordWrap: 'break-word'}}
        zIndex={1001}
        footer={(
          <Row type="flex" align="center" justify="end">
            <Button
              id="remove-button-cancel"
              onClick={resolve ? () => resolve(false) : undefined}
            >
              Cancel
            </Button>
            <Button
              disabled={!groupAlertConfirmed}
              id="remove-button-delete"
              type="danger"
              onClick={resolve ? this.onConfirm : undefined}
              style={{marginLeft: 5}}
            >
              Delete
            </Button>
          </Row>
        )}
      >
        <h2 style={{margin: 20}}>
          <Icon
            type="exclamation-circle"
            className="cp-warning"
            style={{marginRight: 10}}
          />
          {title}
        </h2>
        {showGroupAlert && this.renderGroupAlert()}
        {this.renderVersionDeletionModes()}
        {this.renderDefaultVersionWarning()}
        {this.renderActiveRunsWarning()}
        <Row>
          This operation cannot be undone.
        </Row>
      </Modal>
    );
  }
}

ToolDeletionWarning.propTypes = {
  onInitialized: PropTypes.func
};

ToolDeletionWarning.defaultProps = {
  onInitialized: undefined
};

let toolDeletionWarningDialog;

const initializeToolDeletionWarningDialog = (dialog) => {
  toolDeletionWarningDialog = dialog;
};

const toolDeletionWarningDialogContainer = document.createElement('div');
document.body.appendChild(toolDeletionWarningDialogContainer);

ReactDOM.render(
  <ToolDeletionWarning onInitialized={initializeToolDeletionWarningDialog} />,
  toolDeletionWarningDialogContainer
);

const PAGE_SIZE = 5;

async function fetchActiveRuns (dockerImages = []) {
  if (!dockerImages.length) {
    return {
      runs: [],
      total: 0,
      error: null
    };
  }
  const request = new PipelineRunSingleFilter({
    page: 1,
    pageSize: PAGE_SIZE,
    userModified: false,
    statuses: ['RUNNING', 'PAUSING', 'PAUSED', 'RESUMING'],
    dockerImages
  }, false);
  await request.filter();
  if (request.loaded) {
    return {
      runs: (request.value || []).map((r) => ({id: r.id, dockerImage: r.dockerImage})),
      total: request.total
    };
  } else {
    return {error: (request.error ? request.error : 'Error fetching active runs')};
  }
}

const STATUSES_SEARCH_STRING =
  'run.status=RUNNING or run.status=PAUSING or run.status=PAUSED or run.status=RESUMING';

/**
 * Asks to confirm a deletion of a tool registry, group, tool or tool version.
 *
 * If a deleted version shares its image with other versions (`aliases`), the dialog also asks
 * whether to delete only the version tag or the whole image.
 * @returns {Promise<boolean|string>} false if the deletion is cancelled; for a version, that shares
 * its image, a selected deletion mode (see VersionDeletionModes); true otherwise
 */
function deleteToolConfirm (
  {registry, group, tool: toolId, version, aliases = [], versions = [], link},
  router
) {
  return new Promise(async (resolve) => {
    const dockerImages = [];
    const hide = message.loading('Fetching active jobs info...', 0);
    let showGroupAlert = false;
    let toolDefaultVersion;
    let advancedSearchString;
    if (toolId) {
      const toolInfo = new LoadTool(toolId);
      await toolInfo.fetch();
      if (toolInfo.loaded) {
        const {registry: toolRegistry, image, defaultVersion} = toolInfo.value;
        // whether the deletion removes the default version depends on the selected deletion mode,
        // so the dialog decides it
        toolDefaultVersion = defaultVersion;
        dockerImages.push(`${toolRegistry}/${image}${version ? `:${version}` : ''}`);
        advancedSearchString = `docker.image="${toolRegistry}/${image}${version ? `:${version}` : '*'}"`;
      }
    } else if (group) {
      const {id, name: groupName} = group;
      await dockerRegistries.fetchIfNeededOrWait();
      if (dockerRegistries.loaded) {
        const registries = dockerRegistries.value.registries || [];
        for (let r = 0; r < registries.length; r++) {
          const reg = registries[r];
          const groups = reg.groups || [];
          for (let g = 0; g < groups.length; g++) {
            const groupInfo = groups[g];
            if (+groupInfo.id === +id) {
              showGroupAlert = (groupInfo.tools || []).length > 0;
              advancedSearchString = `docker.image="${reg.path}/${groupName}/*"`;
              const tools = groupInfo.tools || [];
              for (let t = 0; t < tools.length; t++) {
                const tool = tools[t];
                const {image} = tool;
                dockerImages.push(`${reg.path}/${image}`);
              }
              break;
            }
          }
        }
      }
    } else if (registry) {
      const {groups, path} = registry;
      advancedSearchString = `docker.image="${path}/*"`;
      for (let g = 0; g < (groups || []).length; g++) {
        const groupInfo = groups[g];
        const tools = groupInfo.tools || [];
        for (let t = 0; t < tools.length; t++) {
          const tool = tools[t];
          const {image} = tool;
          dockerImages.push(`${path}/${image}`);
        }
      }
    }
    if (advancedSearchString) {
      advancedSearchString = `${advancedSearchString} and (${STATUSES_SEARCH_STRING})`;
    } else {
      advancedSearchString = STATUSES_SEARCH_STRING;
    }
    const {error, runs, total} = await fetchActiveRuns(dockerImages);
    hide();
    let title = `Are you sure you want to delete the tool${link ? ' link' : ''}?`;
    let name;
    if (version) {
      title = `Are you sure you want to delete version '${version}'?`;
      name = version;
    } else if (group) {
      title = `Are you sure you want to delete tool group '${group.name}'?`;
      name = group.name;
    } else if (registry) {
      name = registryName(registry);
      title = `Are you sure you want to delete tool registry '${registryName(registry)}'?`;
    }
    const navigate = () => {
      router.push(`/runs/filter?search=${advancedSearchString}`);
    };
    const success = await toolDeletionWarningDialog.display(
      title,
      runs,
      {
        error,
        showGroupAlert,
        name,
        total,
        onNavigateToRuns: navigate,
        defaultVersion: version ? toolDefaultVersion : undefined,
        sharingVersions: version ? aliases : [],
        versions: version ? versions : []
      }
    );
    resolve(success);
  });
}

export {ToolDeletionWarning};
export default deleteToolConfirm;
