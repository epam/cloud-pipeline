/*
 * Copyright 2017-2022 EPAM Systems, Inc. (https://www.epam.com/)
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
import {inject, observer, Provider} from 'mobx-react';
import {computed, isObservableArray} from 'mobx';
import PropTypes from 'prop-types';
import {
  Alert,
  Button,
  message,
  Row,
  Select,
  Tooltip
} from 'antd';
import EstimatedDiskSizeWarning from './estimated-disk-size-warning';
import PipelineRunner from '../../../models/pipelines/PipelineRunner';
import PipelineRunKubeServices from '../../../models/pipelines/PipelineRunKubeServices';
import {names} from '../../../models/utils/ContextualPreference';
import {autoScaledClusterEnabled} from '../../pipelines/launch/form/utilities/launch-cluster';
import {CP_CAP_LIMIT_MOUNTS} from '../../pipelines/launch/form/utilities/parameters';
import AllowedInstancesCountWarning from
'../../pipelines/launch/form/utilities/allowed-instances-count-warning';
import RunName from '../run-name';
import '../../../staticStyles/tooltip-nowrap.css';
import AWSRegionTag from '../../special/AWSRegionTag';
import {getSpotTypeName} from '../../special/spot-instance-names';
import awsRegions from '../../../models/cloudRegions/CloudRegions';
import {
  getInputPaths,
  getOutputPaths,
  performAsyncCheck,
  PermissionErrors,
  PermissionErrorsTitle
} from './execution-allowed-check';
import CreateRunSchedules from '../../../models/runSchedule/CreateRunSchedules';
import SensitiveBucketsWarning from './sensitive-buckets-warning';
import OOMCheck from '../../pipelines/launch/form/utilities/oom-check';
import {filterNFSStorages} from '../../pipelines/launch/dialogs/AvailableStoragesBrowser';
import RunCapabilities, {
  RUN_CAPABILITIES_MODE,
  getEnabledCapabilities,
  updateCapabilities,
  applyCustomCapabilitiesParameters,
  CapabilitiesDisclaimer,
  checkRequiredCapabilitiesErrors
} from '../../pipelines/launch/form/utilities/run-capabilities';
import ToolLayersCheckWarning from './check/tool-layers/warning';
import DiskSizeWarning from './warnings/disk-size-warning';
import PersonalToolWarning from './warnings/personal-tool-warning';
import CudaWarning from './warnings/cuda-warning';
import {getSelectOptions} from '../../special/instance-type-info';
import {
  getLimitMountsStorages,
  getLimitMountsParameterValue,
  getStoragesForLimitMountsString
} from '../../../utils/limit-mounts/get-limit-mounts-storages';
import RunModal from '../../main/RunModal';
import checkToolVersionErrors from '../utilities/check-tool-version-errors';
import CustomTagsControl from '../../pipelines/launch/form/components/custom-tags/control';
import RunPayloadEstimatedPriceAlert from './run-payload-estimated-price-alert';
import {
  getAllowedStoragesForCloudRegion
} from '../../../utils/limit-mounts/check-cloud-region-rules';
import {
  filterVisibleTagsSync,
  getUserTagsValidationResult,
  getVisibleUserTags
} from '../run-tags/utilities';
import {applyRunNameAliasTag} from '../run-tags/alias';
import {
  ensureValidReservationParametersForLaunchPayloads,
  readReservationParameters,
  writeReservationParameters
} from '../../pipelines/launch/form/components/reservation-parameters/utilities';
import ReservationParameters from '../../pipelines/launch/form/components/reservation-parameters';
import capacityBlocks from '../../../models/cluster/capacity-blocks';
import {
  decodeInstanceTypeValue,
  getCapacityBlockOptions,
  getPoolRunDiskSize,
  seedInstanceTypeValue
} from '../../../models/cluster/capacity-blocks/utilities';

// Mark class with @submitsRun if it may launch pipelines / tools
export const submitsRun = (...opts) => {
  return inject('spotInstanceTypes', 'onDemandInstanceTypes')(...opts);
};

export function run (parent, callback) {
  if (!parent) {
    console.warn('"run" function should be called with parent component passed to arguments:');
    console.warn('"run(parent)"');
    console.warn('Parent component should be marked with @runPipelineActions');
    throw new Error('"run" function should be called with parent component passed to arguments:');
  }
  return function (
    payload,
    confirm = true,
    title,
    warning,
    allowedInstanceTypesRequest,
    hostedApplicationConfiguration,
    platform,
    skipCheck = false
  ) {
    return runFn(
      payload,
      confirm,
      title,
      warning,
      parent.props,
      callback,
      allowedInstanceTypesRequest,
      hostedApplicationConfiguration,
      platform,
      skipCheck
    );
  };
}

export function openReRunForm (run, props) {
  const {
    router,
    routing,
    pipelines
  } = props;
  let push;
  if (router && typeof router.push === 'function') {
    push = router.push.bind(router);
  }
  if (routing && typeof routing.push === 'function') {
    push = routing.push.bind(routing);
  }
  if (!run || !push) {
    return Promise.resolve();
  }
  const wrapPipelineInfoPromise = (pipelineRequest, callback) => new Promise((resolve, reject) => {
    pipelineRequest
      .fetch()
      .then(() => {
        if (pipelineRequest.error || !pipelineRequest.loaded) {
          throw new Error();
        }
        resolve(pipelineRequest.value);
      })
      .catch(reject)
      .then(() => callback && callback());
  });
  return new Promise((resolve) => {
    const {
      pipelineId,
      version: runVersion,
      id,
      configName
    } = run;
    Promise.resolve()
      .then(() => {
        if (pipelines && pipelineId) {
          const hide = message.loading('Fetching pipeline info...', 0);
          return wrapPipelineInfoPromise(
            pipelines.getPipeline(pipelineId),
            hide
          );
        } else {
          return Promise.resolve();
        }
      })
      .then((pipelineInfo) => {
        if (pipelineInfo) {
          return Promise.resolve({
            pipelineInfo,
            versionedStorage: /^versioned_storage$/i.test(pipelineInfo.pipelineType)
          });
        }
        return Promise.resolve();
      })
      .catch(() => Promise.resolve())
      .then((options) => {
        const {
          versionedStorage = false,
          pipelineInfo
        } = options || {};
        let link;
        const version = versionedStorage && pipelineInfo?.currentVersion?.name
          ? pipelineInfo.currentVersion.name
          : runVersion;
        const query = versionedStorage ? `?vs=true` : '';
        if (pipelineId && version && id) {
          link = `/launch/${pipelineId}/${version}/${configName || 'default'}/${id}${query}`;
        } else if (pipelineId && version && configName) {
          link = `/launch/${pipelineId}/${version}/${configName}${query}`;
        } else if (pipelineId && version) {
          link = `/launch/${pipelineId}/${version}/default${query}`;
        } else if (id) {
          link = `/launch/${id}${query}`;
        }
        if (link) {
          push(link);
        }
        resolve(link);
      });
  });
}

export function modifyPayloadForAllowedInstanceTypes (payload, allowedInstanceTypesRequest) {
  if (allowedInstanceTypesRequest && allowedInstanceTypesRequest.loaded) {
    let availableInstanceTypes = [];
    if (payload.dockerImage) {
      availableInstanceTypes = (
        allowedInstanceTypesRequest.value[names.allowedToolInstanceTypes] || []
      ).map(i => i.name);
    } else {
      availableInstanceTypes = (
        allowedInstanceTypesRequest.value[names.allowedInstanceTypes] || []
      ).map(i => i.name);
    }
    const availablePriceTypes = (
      allowedInstanceTypesRequest.value[names.allowedPriceTypes] || []
    ).map(p => {
      if (p === 'spot') {
        return true;
      } else if (p === 'on_demand') {
        return false;
      }
      return undefined;
    }).filter(p => p !== undefined);
    const getAvailableValue = (value, values, chooseDefault = true) => {
      const [v] = values.filter(v => v === value);
      if (v !== undefined) {
        return v;
      } else if (values.length > 0 && chooseDefault) {
        return values[0];
      }
      return null;
    };
    payload.instanceType = getAvailableValue(payload.instanceType, availableInstanceTypes, false);
    payload.isSpot = getAvailableValue(`${payload.isSpot}` === 'true', availablePriceTypes);
    return payload;
  }
  return payload;
}

async function saveRunSchedule (runId, scheduleRules) {
  const payload = scheduleRules.filter(r => !r.removed)
    .map(({scheduleId, action, cronExpression, timeZone}) => (
      {scheduleId, action, cronExpression, timeZone}
    ));

  const request = new CreateRunSchedules(runId);
  await request.send(payload);

  if (request.error) {
    message.error(request.error);
  }
}

async function runHostedApp (runId, configuration) {
  if (configuration) {
    const {service, ports = []} = configuration;
    const request = new PipelineRunKubeServices(runId, service);
    await request.send(ports);
    if (request.error) {
      message.error(request.error);
    }
  }
}

function runFn (
  payloads,
  confirm,
  title,
  warning,
  stores,
  callbackFn,
  allowedInstanceTypesRequest,
  hostedApplicationConfiguration,
  platform,
  skipCheck
) {
  const payloadsArray = Array.isArray(payloads) || isObservableArray(payloads)
    ? payloads
    : [payloads];
  const setPayloadParameter = (parameterName, value) => {
    for (const payload of payloadsArray) {
      if (!payload.params) {
        payload.params = {};
      }
      const v = payload.params[parameterName] || {type: 'string', value: undefined};
      v.value = value;
      payload.params[parameterName] = v;
    }
  };
  const [payload] = payloadsArray;
  return new Promise(async (resolve) => {
    let launchName;
    let launchVersion;
    let availableInstanceTypes = [];
    let availablePriceTypes = [true, false];
    const {
      dataStorageAvailable,
      authenticatedUserInfo
    } = stores;
    allowedInstanceTypesRequest && await allowedInstanceTypesRequest.fetchIfNeededOrWait();
    if (allowedInstanceTypesRequest && allowedInstanceTypesRequest.loaded) {
      if (payload.dockerImage) {
        availableInstanceTypes = (
          allowedInstanceTypesRequest.value[names.allowedToolInstanceTypes] || []
        ).map(i => i);
      } else {
        availableInstanceTypes = (
          allowedInstanceTypesRequest.value[names.allowedInstanceTypes] || []
        ).map(i => i);
      }
      availablePriceTypes = (
        allowedInstanceTypesRequest.value[names.allowedPriceTypes] || []
      ).map(p => {
        if (p === 'spot') {
          return true;
        } else if (p === 'on_demand') {
          return false;
        }
        return undefined;
      }).filter(p => p !== undefined);
    } else if (stores && (stores.spotInstanceTypes || stores.onDemandInstanceTypes)) {
      let storeName = 'onDemandInstanceTypes';
      if (payload.isSpot) {
        storeName = 'spotInstanceTypes';
      }
      await stores[storeName].fetchIfNeededOrWait();
      if (stores[storeName].loaded) {
        availableInstanceTypes = (stores[storeName].value || []).map(i => i);
      }
    }
    if (stores.preferences) {
      await stores.preferences.fetchIfNeededOrWait();
    }
    if (
      dataStorageAvailable &&
      stores.preferences &&
      stores.preferences.loaded &&
      /^skip$/i.test(stores.preferences.nfsSensitivePolicy) &&
      payload &&
      payload.params &&
      payload.params[CP_CAP_LIMIT_MOUNTS] &&
      payload.params[CP_CAP_LIMIT_MOUNTS].value &&
      !/^none$/i.test(payload.params[CP_CAP_LIMIT_MOUNTS].value)
    ) {
      dataStorageAvailable && await dataStorageAvailable.fetchIfNeededOrWait();
      if (dataStorageAvailable.loaded) {
        const cpCapLimitMountsParameter = payload.params[CP_CAP_LIMIT_MOUNTS].value || '';
        const selection = getLimitMountsStorages(
          cpCapLimitMountsParameter,
          dataStorageAvailable.value || []
        );
        const hasSensitive = !!selection.find(s => s.sensitive);
        const filtered = selection
          .filter(
            filterNFSStorages(
              stores.preferences.nfsSensitivePolicy,
              hasSensitive
            )
          );
        if (filtered.length) {
          setPayloadParameter(CP_CAP_LIMIT_MOUNTS, getLimitMountsParameterValue(
            filtered,
            cpCapLimitMountsParameter
          ));
        } else {
          setPayloadParameter(CP_CAP_LIMIT_MOUNTS, 'None');
        }
      }
    }
    if (stores.awsRegions) {
      await stores.awsRegions.fetchIfNeededOrWait();
    }
    if (payload.pipelineId) {
      const {pipelines} = stores;
      await pipelines.fetchIfNeededOrWait();
      const [pipeline] = (pipelines.value || []).filter(p => `${p.id}` === `${payload.pipelineId}`);
      if (pipeline) {
        launchName = pipeline.name;
      }
    } else {
      const [, , imageName] = payload.dockerImage.split('/');
      const parts = imageName.split(':');
      if (parts.length === 2) {
        launchName = parts[0];
        launchVersion = parts[1];
      } else {
        launchName = imageName;
      }
    }
    let scheduleRules = null;
    if (payload.scheduleRules && payload.scheduleRules.length > 0) {
      scheduleRules = payload.scheduleRules;
      delete payload.scheduleRules;
    }
    for (const p of payloadsArray) {
      p.params = applyCustomCapabilitiesParameters(p.params, stores.preferences);
    }
    // Captured before the call below, which deletes `capacityBlockPoolId`
    // from every payload it touches (it is not a run API field) - the
    // confirmation dialog still needs it, to seed its own notion of the
    // chosen pool further down, for a launch that asks to confirm first.
    const capacityBlockPoolId = payload.capacityBlockPoolId;
    await ensureValidReservationParametersForLaunchPayloads(payloadsArray);
    const launchFn = async () => {
      const messageVersion = payload.runNameAlias
        ? `${launchName}:${launchVersion}`
        : launchVersion;
      const hide = message
        .loading(`Launching ${payload.runNameAlias || launchName} (${messageVersion})...`, -1);
      for (const p of payloadsArray) {
        applyRunNameAliasTag(p, p.runNameAlias);
        await PipelineRunner.send({...p, force: true});
      }
      hide();
      if (PipelineRunner.error) {
        message.error(PipelineRunner.error);
        resolve(undefined);
        callbackFn && callbackFn(false);
      } else {
        if (scheduleRules && scheduleRules.length > 0) {
          await saveRunSchedule(PipelineRunner.value.id, scheduleRules);
        }
        await runHostedApp(PipelineRunner.value.id, hostedApplicationConfiguration);
        resolve(PipelineRunner.value);
        callbackFn && callbackFn(true);
      }
    };
    if (!confirm) {
      await launchFn();
    } else {
      // todo: permission errors for input / output paths
      const inputs = getInputPaths(payload.params);
      const outputs = getOutputPaths(payload.params);
      const {errors: permissionErrors} = await performAsyncCheck({
        ...stores,
        dataStorages: dataStorageAvailable,
        inputs,
        outputs,
        dockerImage: payload.dockerImage,
        skipCheck
      });
      let dataStorages;
      if (dataStorageAvailable) {
        await dataStorageAvailable.fetchIfNeededOrWait();
        if (dataStorageAvailable.loaded) {
          dataStorages = (dataStorageAvailable.value || []).map(d => d);
        }
      }
      let component;
      const ref = (element) => {
        component = element;
      };
      const hide = message.loading('Checking tool size...', 0);
      const versionErrors = await checkToolVersionErrors(
        payload.dockerImage,
        stores.preferences,
        stores.dockerRegistries
      );
      hide();
      RunModal.open({
        title: null,
        width: '50%',
        okDisabled: versionErrors.size.hard,
        content: (
          <RunSpotConfirmationWithPrice
            runInfo={{
              name: launchName,
              alias: payload.runNameAlias,
              version: launchVersion,
              title,
              payload
            }}
            ref={ref}
            platform={platform}
            warning={warning}
            versionErrors={versionErrors}
            instanceType={payload.instanceType}
            capacityBlockPoolId={capacityBlockPoolId}
            hddSize={payload.hddSize}
            isSpot={payload.isSpot}
            isCluster={payload.nodeCount > 0 || autoScaledClusterEnabled(payload.params)}
            onDemandSelectionAvailable={availablePriceTypes.indexOf(false) >= 0}
            pipelineId={payload.pipelineId}
            pipelineVersion={payload.version}
            pipelineConfiguration={payload.configurationName}
            nodeCount={(+payload.nodeCount) || 0}
            cloudRegionId={payload.cloudRegionId}
            cloudRegions={(stores.awsRegions.value || []).map(p => p)}
            availableInstanceTypes={availableInstanceTypes}
            dataStorages={dataStorages}
            parameters={payload.params}
            permissionErrors={permissionErrors}
            limitMounts={
              payload.params && payload.params[CP_CAP_LIMIT_MOUNTS]
                ? payload.params[CP_CAP_LIMIT_MOUNTS].value
                : undefined
            }
            preferences={stores.preferences}
            dockerRegistries={stores.dockerRegistries}
            usersInfo={stores.usersInfo}
            skipCheck={skipCheck}
            dockerImage={payload.dockerImage}
            authenticatedUserInfo={authenticatedUserInfo}
            tags={payload.tags}
          />
        ),
        style: {
          wordWrap: 'break-word'
        },
        closable: false,
        okText: 'Launch',
        onOk: async function () {
          const runSinglePayload = async (idx = 0, runs = []) => {
            if (idx >= payloadsArray.length) {
              return runs;
            }
            const singlePayload = payloadsArray[idx];
            const launchPostfix = payloadsArray.length > 1
              ? `${idx + 1} / ${payloadsArray.length}`
              : undefined;
            console.log(`launch payload ${launchPostfix || ''}:`, singlePayload);
            let runNameAlias = singlePayload.runNameAlias;
            if (component) {
              if (component.state.runCapabilities) {
                singlePayload.params = updateCapabilities(
                  singlePayload.params,
                  component.state.runCapabilities,
                  stores.preferences
                );
              }
              singlePayload.params = applyCustomCapabilitiesParameters(
                singlePayload.params,
                stores.preferences
              );
              if (
                checkRequiredCapabilitiesErrors(
                  getEnabledCapabilities(singlePayload.params),
                  stores.preferences
                )
              ) {
                const error = 'You need to specify required capabilities';
                message.error(error, 5);
                return Promise.reject(new Error(error));
              }
              if (component.state.tagsValidation && component.state.tagsValidation.length > 0) {
                const error = 'You need to specify required tags';
                message.error(error, 5);
                return Promise.reject(new Error(error));
              }
              singlePayload.isSpot = component.state.isSpot;
              // `component.state.instanceType` is the dialog's own raw node-type
              // value, which may be a capacity-block pool encoded as `pool:<id>` -
              // either because the user changed it in `RunConfirmation`'s own
              // Select (`RunConfirmation#setInstanceType`), or because
              // `RunSpotConfirmationWithPrice#seededInstanceTypeValue` encoded it
              // that way from the pool the launch form itself chose. Decode it
              // here, the one place this payload's `instanceType` is set, so the
              // encoded form never reaches the run API. The pool itself still has
              // to reach `ensureValidReservationParametersForLaunchPayloads`
              // below, which is why it goes onto `capacityBlockPoolId` rather
              // than being dropped.
              singlePayload.instanceType = component.selectedInstanceTypeName;
              singlePayload.capacityBlockPoolId = component.selectedCapacityBlockPool
                ? component.selectedCapacityBlockPool.id
                : undefined;
              singlePayload.params = writeReservationParameters(
                singlePayload.params,
                component.reservationParameters
              );
              singlePayload.hddSize = component.state.hddSize;
              singlePayload.tags = filterVisibleTagsSync(
                component.state.tags,
                component.state.tagsVisibility
              );
              if (component.state.limitMounts !== component.props.limitMounts) {
                const {limitMounts} = component.state;
                if (limitMounts) {
                  if (!singlePayload.params) {
                    singlePayload.params = {};
                  }
                  singlePayload.params[CP_CAP_LIMIT_MOUNTS] = {
                    type: 'string',
                    required: false,
                    value: limitMounts
                  };
                } else if (singlePayload.params && singlePayload.params[CP_CAP_LIMIT_MOUNTS]) {
                  delete singlePayload.params[CP_CAP_LIMIT_MOUNTS];
                }
              }
              runNameAlias = component.state.runNameAlias;
            }
            let launchedRun;
            if (!singlePayload.instanceType) {
              throw new Error('You should select instance type');
            } else {
              const version = runNameAlias
                ? `${launchName}:${launchVersion}`
                : launchVersion;
              let details = [
                version,
                launchPostfix
              ].filter(Boolean).join(' ');
              if (details.length > 0) {
                details = ` (${details})`;
              }
              const hide = message
                .loading(
                  `Launching ${runNameAlias || launchName}${details}...`,
                  0
                );
              applyRunNameAliasTag(singlePayload, runNameAlias);
              // `capacityBlockPoolId`, set just above, is this handler's own
              // way of telling the call below which pool to use; that call
              // deletes it before it can ride along in the request body
              // `PipelineRunner.send` builds next.
              await ensureValidReservationParametersForLaunchPayloads([singlePayload]);
              try {
                await PipelineRunner.send({...singlePayload, force: true});
                if (PipelineRunner.error) {
                  message.error(PipelineRunner.error);
                  throw new Error(PipelineRunner.error);
                } else {
                  launchedRun = PipelineRunner.value;
                  if (scheduleRules && scheduleRules.length > 0) {
                    await saveRunSchedule(PipelineRunner.value.id, scheduleRules);
                  }
                  await runHostedApp(PipelineRunner.value.id, hostedApplicationConfiguration);
                }
              } finally {
                hide();
              }
            }
            if (launchedRun) {
              runs.push(launchedRun);
            }
            return runSinglePayload(idx + 1, runs);
          };
          try {
            const runs = await runSinglePayload();
            resolve(runs.pop());
            callbackFn && callbackFn(true);
          } catch (error) {
            resolve(undefined);
            callbackFn && callbackFn(false);
          }
        },
        onCancel () {
          resolve(undefined);
          callbackFn && callbackFn(false);
        }
      });
    }
  });
}

function getConflictingMountPointsSet (mountPoints) {
  const conflictingMountPoints = new Set();
  const processedMountPoints = new Set();
  for (const mountPoint of mountPoints) {
    if (mountPoint) {
      if (processedMountPoints.has(mountPoint)) {
        conflictingMountPoints.add(mountPoint);
      }
      processedMountPoints.add(mountPoint);
    }
  }
  return conflictingMountPoints;
}

@observer
export class RunConfirmation extends React.Component {
  state = {
    isSpot: false,
    instanceType: null,
    limitMounts: null,
    selectedDataStorages: [],
    hasStorageConflicts: false
  };

  static propTypes = {
    warning: PropTypes.oneOfType([PropTypes.string, PropTypes.node]),
    versionErrors: PropTypes.shape({
      size: PropTypes.shape({
        soft: PropTypes.bool,
        hard: PropTypes.bool
      }),
      allowedWarning: PropTypes.string
    }),
    allowedWarning: PropTypes.string,
    platform: PropTypes.string,
    isSpot: PropTypes.bool,
    cloudRegionId: PropTypes.oneOfType([PropTypes.number, PropTypes.string]),
    cloudRegions: PropTypes.array,
    isCluster: PropTypes.bool,
    onDemandSelectionAvailable: PropTypes.bool,
    onChangePriceType: PropTypes.func,
    instanceType: PropTypes.string,
    instanceTypes: PropTypes.array,
    showInstanceTypeSelection: PropTypes.bool,
    onChangeInstanceType: PropTypes.func,
    reservationParameters: PropTypes.object,
    onChangeReservationParameters: PropTypes.func,
    dataStorages: PropTypes.array,
    limitMounts: PropTypes.string,
    onChangeLimitMounts: PropTypes.func,
    onChangeHddSize: PropTypes.func,
    nodeCount: PropTypes.number,
    hddSize: PropTypes.number,
    parameters: PropTypes.object,
    permissionErrors: PropTypes.array,
    preferences: PropTypes.object,
    skipCheck: PropTypes.bool,
    dockerImage: PropTypes.string,
    dockerRegistries: PropTypes.object,
    usersInfo: PropTypes.object,
    runCapabilities: PropTypes.array,
    onChangeRunCapabilities: PropTypes.func,
    showRunCapabilities: PropTypes.bool,
    tags: PropTypes.object,
    tagsPayload: PropTypes.object,
    tagsValidation: PropTypes.oneOfType([PropTypes.object, PropTypes.array]),
    tagsVisibility: PropTypes.oneOfType([PropTypes.object, PropTypes.array]),
    onChangeTags: PropTypes.func,
    pipelineId: PropTypes.oneOfType([PropTypes.string, PropTypes.number]),
    pipelineVersion: PropTypes.string,
    pipelineConfiguration: PropTypes.string
  };

  static defaultProps = {
    onDemandSelectionAvailable: true
  };

  @computed
  get currentRegion () {
    const [currentRegion] = (this.props.cloudRegions || [])
      .filter(p => +p.id === +this.props.cloudRegionId);
    return currentRegion;
  }

  @computed
  get currentCloudProvider () {
    const [currentProvider] = (this.props.cloudRegions || [])
      .filter(p => +p.id === +this.props.cloudRegionId);
    return currentProvider ? currentProvider.provider : null;
  }

  get capacityBlockRegionId () {
    const {cloudRegionId} = this.props;
    return cloudRegionId !== undefined && cloudRegionId !== null
      ? +cloudRegionId
      : undefined;
  }

  // `state.instanceType` is the Select's own raw value - a plain instance type
  // name, or a capacity-block pool encoded by `encodeCapacityBlockValue`
  // (`pool:<id>`, see `setInstanceType` below). These two getters are the
  // single place this class reads "what is selected" for display and payload
  // purposes; the raw, possibly-encoded value itself stays touched only by the
  // `Select` and by `setInstanceType`.
  get selectedInstanceTypeName () {
    return decodeInstanceTypeValue(this.state.instanceType, capacityBlocks.pools).instanceType;
  }

  get selectedCapacityBlockPool () {
    return decodeInstanceTypeValue(this.state.instanceType, capacityBlocks.pools).pool;
  }

  @computed
  get gpuEnabled () {
    const [currentInstanceType] = (this.props.instanceTypes || [])
      .filter(i => i.name === this.selectedInstanceTypeName);
    return currentInstanceType && currentInstanceType.hasOwnProperty('gpu') &&
      +currentInstanceType.gpu > 0;
  }

  @computed
  get dataStorages () {
    const {cloudRegions = []} = this.props;
    const cloudRegion = this.currentRegion;
    const storages = (this.props.dataStorages || []).map(d => d);
    return getAllowedStoragesForCloudRegion(storages, cloudRegion, cloudRegions);
  }

  @computed
  get initialSelectedDataStorages () {
    const {limitMounts} = this.props;
    return this.getStoragesByIdentifiersString(limitMounts);
  }

  @computed
  get conflicting () {
    const {initialSelectedDataStorages} = this;
    const mountPoints = initialSelectedDataStorages.map((s) => s.mountPoint);
    const conflictingMountPoints = getConflictingMountPointsSet(mountPoints);
    return initialSelectedDataStorages
      .filter((d) => !!d.mountPoint && conflictingMountPoints.has(d.mountPoint));
  }

  @computed
  get notConflictingIndecis () {
    const {initialSelectedDataStorages} = this;
    const mountPoints = initialSelectedDataStorages.map((s) => s.mountPoint);
    const conflictingMountPoints = getConflictingMountPointsSet(mountPoints);
    return this.initialSelectedDataStorages
      .filter((d) =>
        !d.mountPoint || !conflictingMountPoints.has(d.mountPoint)
      )
      .map(d => +d.id);
  }

  @computed
  get initialLimitMountsHaveConflicts () {
    const {initialSelectedDataStorages} = this;
    const mountPoints = initialSelectedDataStorages.map((s) => s.mountPoint);
    const conflictingMountPoints = getConflictingMountPointsSet(mountPoints);
    return conflictingMountPoints.size > 0;
  }

  getStoragesByIdentifiersString (identifiersString) {
    if (/^none$/i.test(identifiersString)) {
      return [];
    }
    const {dataStorages} = this;
    if (identifiersString) {
      return getStoragesForLimitMountsString(dataStorages, identifiersString);
    }
    return dataStorages.filter(d => !d.sensitive && !d.sourceStorageId);
  }

  getInstanceTypes = () => {
    if (!this.props.instanceTypes) {
      return [];
    }
    const instanceTypes = [];
    for (let i = 0; i < this.props.instanceTypes.length; i++) {
      const instanceType = this.props.instanceTypes[i];
      if (!instanceTypes.find(t => t.name === instanceType.name)) {
        instanceTypes.push(instanceType);
      }
    }
    return instanceTypes.sort((typeA, typeB) => {
      const vcpuCompared = typeA.vcpu - typeB.vcpu;
      const skuCompare = (a, b) => {
        return a.instanceFamily > b.instanceFamily
          ? 1
          : a.instanceFamily < b.instanceFamily ? -1 : 0;
      };
      return vcpuCompared === 0 ? skuCompare(typeA, typeB) : vcpuCompared;
    });
  };

  get currentInstanceType () {
    const name = this.selectedInstanceTypeName;
    if (!this.props.instanceTypes || !name) {
      return undefined;
    }
    return this.getInstanceTypes().find(t => t.name === name);
  }

  get runCapabilitiesErrorSolved () {
    if (this.props.runCapabilities && this.props.preferences) {
      return !checkRequiredCapabilitiesErrors(
        this.props.runCapabilities,
        this.props.preferences
      );
    }
    return false;
  }

  // True when the chosen node type is a pool option.
  get isInstanceTypeWithReservation () {
    return !!this.selectedCapacityBlockPool;
  }

  get hddSize () {
    return getPoolRunDiskSize(this.selectedCapacityBlockPool, this.props.hddSize);
  }

  setOnDemand = (onDemand) => {
    this.setState({
      isSpot: !onDemand
    }, () => {
      this.props.onChangePriceType && this.props.onChangePriceType(this.state.isSpot);
    });
  };

  setInstanceType = (instanceType) => {
    this.setState({
      instanceType
    }, () => {
      this.props.onChangeInstanceType && this.props.onChangeInstanceType(this.state.instanceType);
    });
  };

  getSelectStructure = () => {
    const groups = [];
    const {conflicting} = this;
    for (let i = 0; i < conflicting.length; i++) {
      const dataStorage = conflicting[i];
      if (dataStorage.mountPoint) {
        let [group] = groups.filter(g => g.key === dataStorage.mountPoint);
        if (!group) {
          group = {
            key: dataStorage.mountPoint,
            storages: []
          };
          groups.push(group);
        }
        group.storages.push(dataStorage);
      }
    }
    return groups.map(g => (
      <Select.OptGroup key={g.key} label={g.key}>
        {
          g.storages.map(s => (
            <Select.Option key={s.id} value={s.id.toString()} name={s.name} pathMask={s.pathMask}>
              <Tooltip
                overlayClassName="limit-mounts-warning"
                title={s.pathMask}>
                <div
                  style={{
                    height: 30,
                    display: 'flex',
                    flexDirection: 'column',
                    position: 'relative'
                  }}
                >
                  <b style={{height: 20, lineHeight: '20px'}}>
                    <AWSRegionTag regionId={s.regionId} regionUID={s.regionName} /> {s.name}
                  </b>
                  <span
                    style={{
                      position: 'absolute',
                      height: 12,
                      lineHeight: '12px',
                      top: 20,
                      left: 5
                    }}
                  >
                    {s.pathMask}
                  </span>
                </div>
              </Tooltip>
            </Select.Option>
          ))
        }
      </Select.OptGroup>
    ));
  };

  onSelect = (selectedConflictingIds) => {
    const selectedIds = [...this.notConflictingIndecis, ...selectedConflictingIds];
    if (selectedIds.length > 0) {
      const limitMounts = selectedIds.join(',');
      this.updateSelectedDataStorages(limitMounts, () => {
        this.props.onChangeLimitMounts && this.props.onChangeLimitMounts(this.state.limitMounts);
      });
    }
  };

  renderLimitMountsSelector = () => {
    const {selectedDataStorages} = this.state;
    const {notConflictingIndecis} = this;
    const indecis = new Set(notConflictingIndecis);
    const value = selectedDataStorages
      .filter(s => !indecis.has(s.id))
      .map(s => s.id.toString());
    return (
      <Provider awsRegions={awsRegions}>
        <Select
          style={{width: '100%'}}
          mode="multiple"
          onChange={this.onSelect}
          notFoundContent="Mounts not found"
          filterOption={
            (input, option) =>
              option.props.name.toLowerCase().indexOf(input.toLowerCase()) >= 0 ||
              option.props.pathMask.toLowerCase().indexOf(input.toLowerCase()) >= 0}
          value={value}
        >
          {this.getSelectStructure()}
        </Select>
      </Provider>
    );
  };

  renderCapabilitiesDisclaimer = () => {
    const {
      preferences,
      parameters
    } = this.props;
    return (
      <Provider preferences={preferences}>
        <CapabilitiesDisclaimer
          style={{margin: 2}}
          showIcon
          parameters={parameters}
        />
      </Provider>
    );
  };

  onChangeRunCapabilities = (capabilities) => {
    const {onChangeRunCapabilities} = this.props;
    onChangeRunCapabilities && onChangeRunCapabilities(capabilities);
  };

  render () {
    const {size, allowedWarning} = this.props.versionErrors || {};
    const {soft, hard} = size || {};
    const {hasStorageConflicts} = this.state;
    const {isInstanceTypeWithReservation} = this;
    return (
      <div>
        {allowedWarning ? (
          <Alert
            style={{marginBottom: 4}}
            key="allowed-warning"
            type="warning"
            showIcon
            message={allowedWarning}
          />
        ) : null}
        {!hard && soft ? (
          <Alert
            style={{marginBottom: 4}}
            key="warning"
            type="warning"
            showIcon
            // eslint-disable-next-line max-len
            message="Сontainer size is too large and may lead to unpredictable run behavior."
          />
        ) : null}
        {hard ? (
          <Alert
            style={{marginBottom: 4}}
            key="error"
            type="error"
            showIcon
            message="Container size exceeds limit."
          />
        ) : null}
        {
          this.props.warning &&
          <Alert
            style={{margin: 2}}
            key="general-warning"
            type="warning"
            showIcon
            message={this.props.warning} />
        }
        {
          this.props.onDemandSelectionAvailable &&
          this.props.isSpot &&
          this.state.isSpot &&
          !isInstanceTypeWithReservation &&
          <Alert
            style={{margin: 2}}
            key="spot warning"
            type="info"
            showIcon
            message={
              <div>
                <Row style={{marginBottom: 5}}>
                  <b>
                    {`You are going to launch a job using a ${
                      getSpotTypeName(true, this.currentCloudProvider)
                        .toUpperCase()
                    } instance.`}
                  </b>
                </Row>
                <Row style={{marginBottom: 5}}>
                  <b>
                    While this is much cheaper, this type of instance may be OCCASIONALLY STOPPED,
                    without a notification and you will NOT be able to PAUSE this run, only STOP.
                    Consider {
                      getSpotTypeName(true, this.currentCloudProvider)
                        .toUpperCase()
                    } instance for batch jobs and short living runs.
                  </b>
                </Row>
                <Row style={{marginBottom: 5}}>
                  To change this setting
                  use <b>ADVANCED {'->'} PRICE TYPE</b> option
                  within a launch form.
                </Row>
                <Row type="flex" justify="center" style={{marginBottom: 5}}>
                  <Button
                    onClick={() => this.setOnDemand(true)}
                    type="primary"
                    size="small"
                  >
                    Set {getSpotTypeName(false, this.currentCloudProvider)
                      .toUpperCase()
                    } price type
                  </Button>
                </Row>
              </div>
            } />
        }
        {
          this.props.isSpot && !this.state.isSpot &&
          <Alert
            style={{margin: 2}}
            key="spot warning"
            type="info"
            showIcon
            message={
              <div>
                <Row style={{marginBottom: 5}}>
                  <b>
                    You are going to launch a job using a {
                      getSpotTypeName(false, this.currentCloudProvider)
                        .toUpperCase()
                    } instance.
                  </b>
                </Row>
                <Row style={{marginBottom: 5}}>
                  You will be able to PAUSE this run.
                </Row>
                <Row type="flex" justify="center" style={{marginBottom: 5}}>
                  <Button
                    onClick={() => this.setOnDemand(false)}
                    size="small"
                  >
                    Set {getSpotTypeName(true, this.currentCloudProvider)
                      .toUpperCase()
                    } price type
                  </Button>
                </Row>
              </div>
            } />
        }
        {
          this.props.isCluster && !this.state.isSpot &&
          <Alert
            type="info"
            style={{margin: 2}}
            showIcon
            message={
              <Row>
                Note that clusters cannot be paused, even
                if {getSpotTypeName(false, this.currentCloudProvider)
                  .toLowerCase()
                } price is selected
              </Row>
            } />
        }
        {
          this.props.isCluster &&
          <Alert
            type="info"
            style={{margin: 2}}
            showIcon
            message={
              <Row>
                {/* eslint-disable-next-line max-len */}
                Note that you will not be able to commit a cluster. Commit feature is only available for single-node runs
              </Row>
            } />
        }
        {
          !this.props.isCluster &&
          this.gpuEnabled &&
          !/^windows$/i.test(this.props.platform) &&
          <Alert
            type="info"
            style={{margin: 2}}
            showIcon
            message={
              <Row>
                <Row style={{marginBottom: 5}}>
                  {/* eslint-disable-next-line max-len */}
                  <b>You are going to launch a job using GPU-enabled instance</b> - <b>{this.selectedInstanceTypeName}.</b>
                </Row>
                <Row style={{marginBottom: 5}}>
                  {/* eslint-disable-next-line max-len */}
                  Note that if you install any <b>NVIDIA packages</b> manually and commit it, that may produce an unusable image.
                </Row>
                <Row>
                  {/* eslint-disable-next-line max-len */}
                  All cuda-based dockers shall be built using <b><a target="_blank" href="https://hub.docker.com/r/nvidia/cuda/">nvidia/cuda</a></b> base image instead.
                </Row>
              </Row>
            } />
        }
        {
          this.props.showInstanceTypeSelection && this.getInstanceTypes().length > 0 &&
          <Alert
            style={{margin: 2}}
            key="instance type warning"
            type="info"
            showIcon
            message={
              <div>
                <Row>
                  <b>You should select instance type:</b>
                </Row>
                <Select
                  value={this.state.instanceType}
                  style={{width: '100%'}}
                  showSearch
                  allowClear={false}
                  placeholder="Instance type"
                  optionFilterProp="children"
                  notFoundContent="Instance types not found"
                  onChange={this.setInstanceType}
                  filterOption={(input, option) => (option.props.searchValue || option.props.value)
                    .toLowerCase()
                    .indexOf(input.toLowerCase()) >= 0
                  }
                >
                  {
                    getSelectOptions(
                      this.getInstanceTypes(),
                      {
                        capacityBlockPools: getCapacityBlockOptions(
                          capacityBlocks.pools,
                          this.getInstanceTypes(),
                          {regionId: this.capacityBlockRegionId}
                        )
                      }
                    )
                  }
                </Select>
                <ReservationParameters
                  style={{marginTop: 5}}
                  instanceType={
                    this.getInstanceTypes().find((t) => t.name === this.selectedInstanceTypeName)
                  }
                  poolId={
                    this.selectedCapacityBlockPool ? this.selectedCapacityBlockPool.id : undefined
                  }
                  parameters={this.props.reservationParameters}
                  onChange={this.props.onChangeReservationParameters}
                />
              </div>
            } />
        }
        {
          this.props.showInstanceTypeSelection && this.getInstanceTypes().length === 0 &&
          <Alert
            style={{margin: 2}}
            key="instance type missing warning"
            type="warning"
            showIcon
            message={
              <div>
                <Row>
                  <b>You have no instance types available.</b>
                </Row>
              </div>
            } />
        }
        {
          this.initialLimitMountsHaveConflicts && (
            <Alert
              style={{margin: 2}}
              type={hasStorageConflicts ? 'warning' : 'success'}
              showIcon
              message={
                <div>
                  <Row style={{marginBottom: 5}}>
                    {/* eslint-disable-next-line max-len */}
                    There is a number of data storages, that are going to be mounted to the same location within the compute node. This may lead to unexpected behavior.
                  </Row>
                  <Row style={{marginBottom: 5, fontWeight: 'bold'}}>
                    {/* eslint-disable-next-line max-len */}
                    Please review the list of the mount points below and choose the data storage to be mounted:
                  </Row>
                  <Row style={{width: '100%'}}>
                    {this.renderLimitMountsSelector()}
                  </Row>
                </div>
              }
            />
          )
        }
        <OOMCheck
          style={{margin: 2}}
          limitMounts={this.state.limitMounts}
          dataStorages={this.props.dataStorages}
          preferences={this.props.preferences}
          instance={this.currentInstanceType}
          platform={this.props.platform}
        />
        {
          this.props.permissionErrors && this.props.permissionErrors.length > 0
            ? (
              <Alert
                type="error"
                style={{margin: 2}}
                message={
                  <div>
                    <PermissionErrorsTitle />
                    <PermissionErrors errors={this.props.permissionErrors} />
                  </div>
                }
              />
            )
            : undefined
        }
        {
          !this.currentRegion && (
            <Alert
              type="error"
              style={{margin: 2}}
              showIcon
              message={
                <div>
                  <b>Cloud region not available.</b>
                </div>
              }
            />
          )
        }
        <EstimatedDiskSizeWarning
          skipCheck={this.props.skipCheck}
          nodeCount={this.props.nodeCount}
          parameters={this.props.parameters}
          hddSize={this.hddSize}
          resizable={!this.isInstanceTypeWithReservation}
          onDiskSizeChanged={this.props.onChangeHddSize}
        />
        <DiskSizeWarning
          disk={this.hddSize}
          style={{margin: 2}}
          showIcon
        />
        <SensitiveBucketsWarning
          parameters={this.props.parameters}
          style={{margin: 2}}
        />
        <Provider
          dockerRegistries={this.props.dockerRegistries}
        >
          <CudaWarning
            style={{margin: 2}}
            showIcon
            docker={this.props.dockerImage}
            gpuEnabledRun={this.gpuEnabled}
            instanceType={this.selectedInstanceTypeName}
          />
        </Provider>
        {
          this.renderCapabilitiesDisclaimer()
        }
        {this.props.showRunCapabilities ? (
          <Alert
            type={this.runCapabilitiesErrorSolved ? 'info' : 'error'}
            style={{margin: 2}}
            showIcon
            message={
              <div style={{display: 'flex', flexDirection: 'column'}}>
                <span style={{marginBottom: 5}}>
                  {this.runCapabilitiesErrorSolved
                    ? 'All required run capabilities are selected.'
                    : 'Some of the required run capabilities are missing.'
                  }
                </span>
                <Provider
                  awsRegions={awsRegions}
                  preferences={this.props.preferences}
                  dockerRegistries={this.props.dockerRegistries}
                >
                  <RunCapabilities
                    values={this.props.runCapabilities}
                    onChange={this.onChangeRunCapabilities}
                    platform={this.props.platform}
                    dockerImage={this.props.dockerImage}
                    provider={this.currentCloudProvider}
                    region={this.currentRegion}
                    mode={RUN_CAPABILITIES_MODE.launch}
                    tagStyle={{height: '20px'}}
                    style={{padding: '2px'}}
                    showError={false}
                    getPopupContainer={node => node}
                    instanceType={this.state.instanceType?.name}
                  />
                </Provider>
              </div>
            }
          />
        ) : null}
        <ToolLayersCheckWarning
          style={{margin: 2}}
          toolId={this.props.dockerImage}
          showIcon
        />
        <Provider
          preferences={this.props.preferences}
          dockerRegistries={this.props.dockerRegistries}
          usersInfo={this.props.usersInfo}
        >
          <PersonalToolWarning
            docker={this.props.dockerImage}
            style={{margin: 2}}
            showIcon
          />
        </Provider>
        {
          !isInstanceTypeWithReservation && (
            <RunPayloadEstimatedPriceAlert
              style={{margin: 2}}
              pipelineId={this.props.pipelineId}
              pipelineVersion={this.props.pipelineVersion}
              pipelineConfiguration={this.props.pipelineConfiguration}
              instanceType={this.selectedInstanceTypeName}
              instanceDisk={this.props.hddSize}
              spot={this.state.isSpot}
              regionId={this.props.cloudRegionId}
            />
          )
        }
        <div
          style={{margin: 2, padding: '10px 0'}}
        >
          <CustomTagsControl
            tags={this.props.tags}
            payload={this.props.tagsPayload}
            validation={this.props.tagsValidation}
            visibleTags={this.props.tagsVisibility}
            onChange={this.props.onChangeTags}
          />
        </div>
      </div>
    );
  }

  componentDidMount () {
    this.updateState();
  }

  componentDidUpdate (prevProps, prevState, snapshot) {
    if (
      prevProps.isSpot !== this.props.isSpot ||
      prevProps.instanceType !== this.props.instanceType ||
      prevProps.limitMounts !== this.props.limitMounts ||
      prevProps.dataStorages !== this.props.dataStorages
    ) {
      this.updateState();
    }
  }

  updateState = () => {
    this.setState({
      isSpot: this.props.isSpot,
      instanceType: this.props.instanceType
    });
    this.updateSelectedDataStorages(this.props.limitMounts);
  };

  updateSelectedDataStorages = (limitMounts, callback) => {
    const selectedDataStorages = this.getStoragesByIdentifiersString(limitMounts);
    const mountPoints = selectedDataStorages.map((s) => s.mountPoint);
    const conflictingMountPoints = getConflictingMountPointsSet(mountPoints);
    const hasStorageConflicts = conflictingMountPoints.size > 0;
    this.setState({
      limitMounts,
      selectedDataStorages,
      hasStorageConflicts
    }, () => {
      if (callback && typeof callback === 'function') {
        callback();
      }
    });
  }
}

@observer
export class RunSpotConfirmationWithPrice extends React.Component {
  static propTypes = {
    versionErrors: PropTypes.shape({
      size: PropTypes.shape({
        soft: PropTypes.bool,
        hard: PropTypes.bool
      }),
      allowedWarning: PropTypes.string
    }),
    warning: PropTypes.oneOfType([PropTypes.string, PropTypes.node]),
    platform: PropTypes.string,
    isSpot: PropTypes.bool,
    isCluster: PropTypes.bool,
    onDemandSelectionAvailable: PropTypes.bool,
    onChangePriceType: PropTypes.func,
    pipelineId: PropTypes.oneOfType([PropTypes.number, PropTypes.string]),
    pipelineVersion: PropTypes.string,
    pipelineConfiguration: PropTypes.string,
    instanceType: PropTypes.string,
    capacityBlockPoolId: PropTypes.oneOfType([PropTypes.number, PropTypes.string]),
    availableInstanceTypes: PropTypes.array,
    hddSize: PropTypes.oneOfType([PropTypes.number, PropTypes.string]),
    nodeCount: PropTypes.number,
    cloudRegionId: PropTypes.oneOfType([PropTypes.number, PropTypes.string]),
    cloudRegions: PropTypes.array,
    dataStorages: PropTypes.array,
    limitMounts: PropTypes.string,
    onChangeHddSize: PropTypes.func,
    onChangeLimitMounts: PropTypes.func,
    parameters: PropTypes.object,
    permissionErrors: PropTypes.array,
    preferences: PropTypes.object,
    dockerRegistries: PropTypes.object,
    usersInfo: PropTypes.object,
    runInfo: PropTypes.shape({
      name: PropTypes.string,
      alias: PropTypes.string,
      version: PropTypes.string,
      title: PropTypes.oneOfType([PropTypes.string, PropTypes.func]),
      payload: PropTypes.object
    }),
    skipCheck: PropTypes.bool,
    authenticatedUserInfo: PropTypes.object,
    dockerImage: PropTypes.string,
    tags: PropTypes.object
  };

  static defaultProps = {
    onDemandSelectionAvailable: true
  };

  state = {
    isSpot: false,
    hddSize: 0,
    instanceType: null,
    limitMounts: null,
    runNameAlias: null,
    runCapabilities: null,
    tags: {},
    tagsPayload: {},
    tagsValidation: [],
    tagsVisibility: []
  };

  get runCapabilitiesError () {
    if (this.props.parameters && this.props.preferences) {
      return checkRequiredCapabilitiesErrors(
        Object.keys(this.props.parameters),
        this.props.preferences
      );
    }
    return false;
  }

  // Mirrors `RunConfirmation`'s own pair: `state.instanceType` here is that
  // inner dialog's raw value, forwarded as-is through `onChangeInstanceType`,
  // so it may be a capacity-block pool encoded as `pool:<id>` too - either
  // because the user changed it there, or because `updateFromProps` seeded
  // it that way below (`seededInstanceTypeValue`).
  get selectedInstanceTypeName () {
    return decodeInstanceTypeValue(this.state.instanceType, capacityBlocks.pools).instanceType;
  }

  get selectedCapacityBlockPool () {
    return decodeInstanceTypeValue(this.state.instanceType, capacityBlocks.pools).pool;
  }

  // `props.instanceType` is always the plain name: the launch form never
  // puts the encoded `pool:<id>` form into a payload (see its own
  // `generateLaunchPayload`). `props.capacityBlockPoolId` is how that form
  // tells this dialog which pool backed the choice anyway, the same way
  // `onOk` (in `runFn`, above) later reads the pool back off
  // `selectedCapacityBlockPool`. Seeding `updateFromProps`'s `state.instanceType`
  // with this is what makes that getter resolve to the chosen pool before the
  // user has touched anything in this dialog - rather than silently reporting
  // "no pool chosen" merely because nothing here decoded one.
  get seededInstanceTypeValue () {
    const {instanceType, capacityBlockPoolId} = this.props;
    return seedInstanceTypeValue(instanceType, capacityBlockPoolId, capacityBlocks.pools);
  }

  getUserTagsLaunchPayload () {
    const {
      parameters,
      dockerImage,
      nodeCount
    } = this.props;
    return {
      dockerImage,
      instanceType: this.selectedInstanceTypeName,
      nodeCount,
      params: parameters
    };
  }

  updateUserTagsValidationInfo = async () => {
    const info = await this.getUserTagsValidationInfo();
    const {
      validation = [],
      visible = [],
      payload
    } = info || {};
    this.setState({
      tagsValidation: validation,
      tagsVisibility: visible,
      tagsPayload: payload
    });
  };

  getUserTagsValidationInfo = async () => {
    const {tags} = this.state;
    const payload = this.getUserTagsLaunchPayload();
    if (payload) {
      const validation = await getUserTagsValidationResult(tags, {launchPayload: payload});
      const visible = await getVisibleUserTags(payload);
      return {
        validation,
        visible,
        payload
      };
    }
    return undefined;
  };

  onChangeSpotType = (isSpot) => {
    this.setState({
      isSpot
    }, this.updateUserTagsValidationInfo);
  };

  onChangeInstanceType = (instanceType) => {
    this.setState({
      instanceType
    }, this.updateUserTagsValidationInfo);
  };

  get reservationParameters () {
    return this.state.reservationParameters || readReservationParameters(this.props.parameters);
  }

  onChangeReservationParameters = (reservationParameters) => {
    this.setState({reservationParameters});
  };

  onChangeLimitMounts = (limitMounts) => {
    this.setState({
      limitMounts
    }, async () => {
      this.props.onChangeLimitMounts && this.props.onChangeLimitMounts(limitMounts);
      await this.updateUserTagsValidationInfo();
    });
  };

  onChangeHddSize = (hddSize) => {
    this.setState({
      hddSize
    }, this.updateUserTagsValidationInfo);
  };

  onChangeRunNameAlias = (alias) => {
    this.setState(
      {runNameAlias: alias},
      this.updateUserTagsValidationInfo
    );
  };

  onChangeRunCapabilities = (capabilities) => {
    this.setState(
      {runCapabilities: (capabilities || []).slice()},
      this.updateUserTagsValidationInfo
    );
  };

  onChangeTags = (tags) => this.setState(
    {tags},
    this.updateUserTagsValidationInfo
  );

  renderModalTitle = () => {
    const {
      name,
      version,
      title
    } = this.props.runInfo || {};
    const {runNameAlias} = this.state;
    let titleFn = (runName) => ([
      (<span key="launch">Launch</span>),
      runName,
      (<span key="question">?</span>)
    ]);
    if (title && typeof title === 'function') {
      titleFn = title;
    }
    if (title && typeof title === 'string') {
      titleFn = () => title;
    }
    return (
      <div
        className="cp-run-name-title"
        style={{
          marginTop: '-16px',
          marginBottom: '6px',
          fontWeight: 700,
          fontSize: '14px',
          display: 'flex',
          flexWrap: 'wrap',
          lineHeight: '32px'
        }}
      >
        {
          titleFn((
            <RunName
              key="run name"
              alias={runNameAlias}
              onChange={this.onChangeRunNameAlias}
              editable
            >
              {name}
              {version && `:${version}`}
            </RunName>
          ))
        }
      </div>
    );
  };

  render () {
    return (
      <div>
        {this.renderModalTitle()}
        <Row>
          <RunConfirmation
            warning={this.props.warning}
            versionErrors={this.props.versionErrors}
            platform={this.props.platform}
            onChangePriceType={this.onChangeSpotType}
            isSpot={this.props.isSpot}
            isCluster={this.props.isCluster}
            cloudRegionId={this.props.cloudRegionId}
            cloudRegions={this.props.cloudRegions}
            onDemandSelectionAvailable={this.props.onDemandSelectionAvailable}
            showInstanceTypeSelection={!this.props.instanceType}
            onChangeInstanceType={this.onChangeInstanceType}
            // The seeded value, not the plain `props.instanceType`: it names
            // the chosen pool (`pool:<id>`), which is what tells the inner
            // dialog the run is reserved.
            instanceType={this.seededInstanceTypeValue}
            instanceTypes={this.props.availableInstanceTypes}
            reservationParameters={this.reservationParameters}
            onChangeReservationParameters={this.onChangeReservationParameters}
            dataStorages={this.props.dataStorages}
            limitMounts={this.props.limitMounts}
            onChangeLimitMounts={this.onChangeLimitMounts}
            onChangeHddSize={this.onChangeHddSize}
            runCapabilities={this.state.runCapabilities}
            onChangeRunCapabilities={this.onChangeRunCapabilities}
            nodeCount={this.props.nodeCount}
            hddSize={this.props.hddSize}
            parameters={this.props.parameters}
            permissionErrors={this.props.permissionErrors}
            showRunCapabilities={this.runCapabilitiesError}
            preferences={this.props.preferences}
            skipCheck={this.props.skipCheck}
            dockerImage={this.props.dockerImage}
            dockerRegistries={this.props.dockerRegistries}
            usersInfo={this.props.usersInfo}
            tags={this.state.tags}
            tagsPayload={this.state.tagsPayload}
            tagsValidation={this.state.tagsValidation}
            tagsVisibility={this.state.tagsVisibility}
            onChangeTags={this.onChangeTags}
            pipelineId={this.props.pipelineId}
            pipelineVersion={this.props.pipelineVersion}
            pipelineConfiguration={this.props.pipelineConfiguration}
          />
        </Row>
        <Provider authenticatedUserInfo={this.props.authenticatedUserInfo}>
          <AllowedInstancesCountWarning
            payload={this.props.runInfo.payload}
            style={{margin: '4px 2px'}}
          />
        </Provider>
      </div>
    );
  }

  componentDidMount () {
    this.updateFromProps();
  }

  componentDidUpdate (prevProps, prevState, snapshot) {
    if (
      prevProps.runInfo !== this.props.runInfo ||
      prevProps.isSpot !== this.props.isSpot ||
      prevProps.instanceType !== this.props.instanceType ||
      prevProps.capacityBlockPoolId !== this.props.capacityBlockPoolId ||
      prevProps.hddSize !== this.props.hddSize ||
      prevProps.limitMounts !== this.props.limitMounts ||
      prevProps.parameters !== this.props.parameters ||
      prevProps.tags !== this.props.tags
    ) {
      this.updateFromProps();
    }
  }

  updateFromProps = () => {
    this.setState({
      runNameAlias: (this.props.runInfo || {}).alias,
      isSpot: this.props.isSpot,
      instanceType: this.seededInstanceTypeValue,
      hddSize: this.props.hddSize,
      limitMounts: this.props.limitMounts,
      runCapabilities: getEnabledCapabilities(this.props.parameters),
      reservationParameters: undefined,
      tags: this.props.tags || {}
    }, this.updateUserTagsValidationInfo);
  }
}
