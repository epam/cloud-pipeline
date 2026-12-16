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

package com.epam.pipeline.manager.pipeline;

import com.epam.pipeline.acl.folder.FolderApiService;
import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.config.JsonMapper;
import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.controller.vo.PagingRunFilterVO;
import com.epam.pipeline.controller.vo.PipelineRunFilterVO;
import com.epam.pipeline.controller.vo.PipelineRunServiceUrlVO;
import com.epam.pipeline.controller.vo.TagsVO;
import com.epam.pipeline.controller.vo.run.RunChartFilterVO;
import com.epam.pipeline.dao.pipeline.PipelineRunDao;
import com.epam.pipeline.dao.pipeline.PipelineRunMetricsDao;
import com.epam.pipeline.entity.AbstractSecuredEntity;
import com.epam.pipeline.entity.BaseEntity;
import com.epam.pipeline.entity.cluster.InstanceDisk;
import com.epam.pipeline.entity.cluster.InstanceOffer;
import com.epam.pipeline.entity.cluster.InstancePrice;
import com.epam.pipeline.entity.cluster.PriceType;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolLaunchConfig;
import com.epam.pipeline.entity.configuration.ConfigurationEntry;
import com.epam.pipeline.entity.configuration.ExecutionEnvironment;
import com.epam.pipeline.entity.configuration.PipeConfValueVO;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.contextual.ContextualPreferenceExternalResource;
import com.epam.pipeline.entity.contextual.ContextualPreferenceLevel;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.docker.ToolVersion;
import com.epam.pipeline.entity.metadata.FolderWithMetadata;
import com.epam.pipeline.entity.metadata.MetadataEntity;
import com.epam.pipeline.entity.metadata.PipeConfValue;
import com.epam.pipeline.entity.metadata.PipeConfValueType;
import com.epam.pipeline.entity.metadata.RunStatusMetadata;
import com.epam.pipeline.entity.pipeline.CommitStatus;
import com.epam.pipeline.entity.pipeline.DiskAttachRequest;
import com.epam.pipeline.entity.pipeline.DockerRegistry;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.PipelineRunWithTool;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.pipeline.run.ExecutionPreferences;
import com.epam.pipeline.entity.pipeline.run.PipeRunCmdStartVO;
import com.epam.pipeline.entity.pipeline.run.PipelineStart;
import com.epam.pipeline.entity.pipeline.run.RunInstanceConfigVO;
import com.epam.pipeline.entity.pipeline.run.PipelineStartNotificationRequest;
import com.epam.pipeline.entity.pipeline.run.RestartRun;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec;
import com.epam.pipeline.entity.pipeline.run.RunChartInfo;
import com.epam.pipeline.entity.pipeline.run.RunInfo;
import com.epam.pipeline.entity.pipeline.run.RunStatus;
import com.epam.pipeline.entity.pipeline.run.parameter.PipelineRunParameter;
import com.epam.pipeline.entity.pipeline.run.parameter.RunAccessType;
import com.epam.pipeline.entity.pipeline.run.parameter.RunSid;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.run.PipelineRunPerformanceMetrics;
import com.epam.pipeline.entity.run.RunChartInfoEntity;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.exception.git.GitClientException;
import com.epam.pipeline.manager.audit.CommonAuditClient;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.cluster.NodesManager;
import com.epam.pipeline.manager.cluster.performancemonitoring.monitor.RunMonitor;
import com.epam.pipeline.manager.cluster.pool.NodePoolManager;
import com.epam.pipeline.manager.cluster.pool.NodePoolUtils;
import com.epam.pipeline.manager.datastorage.DataStorageManager;
import com.epam.pipeline.manager.docker.DockerRegistryManager;
import com.epam.pipeline.manager.docker.scan.ToolSecurityPolicyCheck;
import com.epam.pipeline.manager.execution.PipelineLauncher;
import com.epam.pipeline.manager.git.GitManager;
import com.epam.pipeline.manager.metadata.MetadataEntityManager;
import com.epam.pipeline.manager.metadata.MetadataManager;
import com.epam.pipeline.dao.notification.MonitoringNotificationDao;
import com.epam.pipeline.entity.notification.NotificationType;
import com.epam.pipeline.manager.notification.ContextualNotificationRegistrationManager;
import com.epam.pipeline.manager.pipeline.runner.ConfigurationProviderManager;
import com.epam.pipeline.manager.pipeline.runner.PipeRunCmdBuilder;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.credits.PlatformUsageCreditsLaunchService;
import com.epam.pipeline.manager.quota.RunLimitsService;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.CheckPermissionHelper;
import com.epam.pipeline.manager.security.run.RunPermissionManager;
import com.epam.pipeline.utils.CommonUtils;
import com.epam.pipeline.utils.PasswordGenerator;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.epam.pipeline.entity.configuration.RunConfigurationUtils.getNodeCount;
import static com.epam.pipeline.manager.pipeline.ToolUtils.REPOSITORY_AND_IMAGE;
import static com.epam.pipeline.manager.pipeline.ToolUtils.getImageWithoutTag;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;

@Slf4j
@Service
public class PipelineRunManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(PipelineRunManager.class);

    private static final int POD_ID_LENGTH = 63;
    private static final String EMPTY_STRING = "";
    private static final Long EMPTY_PIPELINE_ID = null;
    private static final int MILLS_IN_SEC = 1000;
    private static final int DIVIDER_TO_GB = 1024 * 1024 * 1024;
    private static final int USER_PRICE_SCALE = 2;
    private static final int BILLING_PRICE_SCALE = 5;
    private static final String LIMIT_MOUNTS_NONE = "none";
    private static final String CP_REPORT_RUN_STATUS = "CP_REPORT_RUN_STATUS";
    private static final String CP_REPORT_RUN_PROCESSED_DATE = "CP_REPORT_RUN_PROCESSED_DATE";
    private static final String CP_GPU_AVAILABLE = "CP_GPU_AVAILABLE";

    public static final String CP_CAP_LIMIT_MOUNTS = "CP_CAP_LIMIT_MOUNTS";
    public static final String NETWORK_LIMIT = "NETWORK_LIMIT";
    public static final String CP_CAP_REQUESTS_CPU = "CP_CAP_REQUESTS_CPU";
    public static final String CP_CAP_REQUESTS_GPU = "CP_CAP_REQUESTS_GPU";
    public static final String CP_CAP_REQUESTS_RAM = "CP_CAP_REQUESTS_RAM";
    public static final long BYTES_PER_GIB = 1024L * 1024L * 1024L;
    public static final String GIB_UNIT = "GiB";
    private static final String RESOLVE_ACTION_MSG =
            "Please consider selecting a different node type which provides the requested resources.";


    private static final Map<String, ToLongFunction<InstanceOffer>> CAPACITY_CHECKS;
    static {
        final Map<String, ToLongFunction<InstanceOffer>> checks = new LinkedHashMap<>();
        checks.put(CP_CAP_REQUESTS_CPU, InstanceOffer::getVCPU);
        checks.put(CP_CAP_REQUESTS_GPU, InstanceOffer::getGpu);
        checks.put(CP_CAP_REQUESTS_RAM, o -> {
            Assert.isTrue(GIB_UNIT.equalsIgnoreCase(o.getMemoryUnit()),
                    String.format("Can't validate %s for instance %s: memory unit %s is not supported, expected GiB",
                            CP_CAP_REQUESTS_RAM, o.getInstanceType(), o.getMemoryUnit()));
            return Math.round(o.getMemory() * BYTES_PER_GIB);
        });
        CAPACITY_CHECKS = Collections.unmodifiableMap(checks);
    }

    @Autowired
    private PipelineRunDao pipelineRunDao;

    @Autowired
    private PipelineManager pipelineManager;

    @Autowired
    private PipelineVersionManager versionManager;

    @Autowired
    private MessageHelper messageHelper;

    @Autowired
    private PipelineLauncher pipelineLauncher;

    @Autowired
    private GitManager gitManager;

    @Autowired
    private DataStorageManager dataStorageManager;

    @Autowired
    private InstanceOfferManager instanceOfferManager;

    @Autowired
    private ToolManager toolManager;

    @Autowired
    private RunPermissionManager permissionManager;

    @Autowired
    private PipelineConfigurationManager configurationManager;

    @Autowired
    private FolderApiService folderApiService;

    @Autowired
    private PreferenceManager preferenceManager;

    @Autowired
    private CloudRegionManager cloudRegionManager;

    @Autowired
    private AuthManager authManager;

    @Autowired
    private ConfigurationProviderManager configurationProviderManager;

    @Autowired
    private RestartRunManager restartRunManager;

    @Autowired
    private RunStatusManager runStatusManager;

    @Autowired
    private NodesManager nodesManager;
    
    @Autowired
    private CheckPermissionHelper permissionHelper;

    @Autowired
    private PipelineRunCRUDService runCRUDService;

    @Autowired
    private StopServerlessRunManager stopServerlessRunManager;

    @Autowired
    private DockerRegistryManager dockerRegistryManager;

    @Autowired
    private PipelineRunServiceUrlManager pipelineRunServiceUrlManager;

    @Autowired
    private ContextualNotificationRegistrationManager contextualNotificationRegistrationManager;

    @Autowired
    private NodePoolManager nodePoolManager;

    @Autowired
    private RunLimitsService runLimitsService;

    @Autowired
    private PlatformUsageCreditsLaunchService platformUsageCreditsLaunchService;

    @Autowired
    private MetadataEntityManager metadataEntityManager;

    @Autowired
    private MetadataManager metadataManager;

    @Autowired
    private CloudFacade cloudFacade;

    @Autowired
    private CommonAuditClient auditClient;

    @Autowired
    private PipelineRunMetricsDao runMetricsDao;

    @Autowired
    private MonitoringNotificationDao monitoringNotificationDao;

    /**
     * Launches cmd command execution, uses Tool as ACL identity
     * @param runVO
     * @return
     */
    @ToolSecurityPolicyCheck
    public PipelineRun runCmd(final PipelineStart runVO) {
        LOGGER.debug("Tool '{}' will be launched on behalf of '{}'", runVO.getDockerImage(),
                authManager.getAuthorizedUser());
        Assert.notNull(runVO.getInstanceType(),
                messageHelper.getMessage(MessageConstants.SETTING_IS_NOT_PROVIDED, "instance_type"));
        Assert.notNull(runVO.getHddSize(),
                messageHelper.getMessage(MessageConstants.SETTING_IS_NOT_PROVIDED, "instance_disk"));

        final int maxRunsNumber = preferenceManager.getPreference(SystemPreferences.LAUNCH_MAX_SCHEDULED_NUMBER);

        LOGGER.debug("Allowed runs count - {}, actual - {}", maxRunsNumber, getNodeCount(runVO.getNodeCount(), 1));
        Assert.isTrue(getNodeCount(runVO.getNodeCount(), 1) <= maxRunsNumber, messageHelper.getMessage(
                MessageConstants.ERROR_EXCEED_MAX_RUNS_COUNT, maxRunsNumber, getNodeCount(runVO.getNodeCount(), 1)));
        checkRunLaunchLimits(runVO);
        final Tool tool = toolManager.loadByNameOrId(runVO.getDockerImage());
        final PipelineConfiguration configuration = configurationManager.getPipelineConfiguration(runVO, tool);
        runVO.setRunSids(mergeRunSidsWithParent(configuration, runVO.getRunSids(), resolveOriginalOwner(runVO)));
        final boolean clusterRun = configurationManager.initClusterConfiguration(configuration, true);

        platformUsageCreditsLaunchService.checkCreditsForRun(configuration);

        final PipelineRun run = launchPipeline(configuration, null, null,
                runVO.getInstanceType(), runVO.getConfigurationName(), null,
                runVO.getParentRunId(), null, null, runVO.getRunSids(),
                configuration.getNotifications());
        run.setParent(tool);
        run.setAclClass(AclClass.TOOL);

        if (clusterRun) {
            runClusterWorkers(run, runVO, null, null, configuration);
        }
        return run;
    }

    /**
     * Creates a new pod with a given run_id, doesn't create a new pipeline run
     * @param runVO
     * @return
     */
    //TODO: refactoring
    @ToolSecurityPolicyCheck
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun runPod(final PipelineStart runVO) {
        Assert.notNull(runVO.getCmdTemplate(),
                messageHelper.getMessage(MessageConstants.SETTING_IS_NOT_PROVIDED, "cmd_template"));
        final PipelineRun parentRun = loadPipelineRun(runVO.getUseRunId(), false);
        Assert.state(parentRun.getStatus() == TaskStatus.RUNNING,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_RUN_NOT_RUNNING, runVO.getUseRunId()));
        checkRunLaunchLimits(runVO);
        final PipelineConfiguration configuration = configurationManager.getPipelineConfiguration(runVO);
        final Tool tool = getToolForRun(configuration);
        configuration.setSecretName(tool.getSecretName());
        final List<String> endpoints = tool.getEndpoints();
        final PipelineRun run = new PipelineRun();
        run.setInstance(parentRun.getInstance());
        run.setId(runVO.getUseRunId());
        run.setStartDate(DateUtils.now());
        run.setStatus(TaskStatus.RUNNING);
        run.setPipelineName(PipelineRun.DEFAULT_PIPELINE_NAME);
        run.setPodId(getRootPodIDFromTool(tool.getImage(), run.getId()));
        run.setDockerImage(configuration.getDockerImage());
        run.setActualDockerImage(tool.getImage());
        run.setCmdTemplate(determinateCmdTemplateForRun(configuration));
        run.setTimeout(runVO.getTimeout());
        run.setCommitStatus(CommitStatus.NOT_COMMITTED);
        run.setLastChangeCommitTime(DateUtils.now());
        run.setRunSids(mergeRunSidsWithParent(configuration, runVO.getRunSids(), resolveOriginalOwner(runVO)));
        run.setOwner(parentRun.getOwner());
        final String launchedCommand = pipelineLauncher.launch(
                run, configuration, endpoints, false, parentRun.getPodId(), null
        );
        run.setActualCmd(launchedCommand);
        return run;
    }

    /**
     * Runs specified pipeline version, uses Pipeline as ACL identity
     *
     * @param runVO
     * @return
     */
    @ToolSecurityPolicyCheck
    public PipelineRun runPipeline(final PipelineStart runVO) {
        final Long pipelineId = runVO.getPipelineId();
        LOGGER.debug("Pipeline '{}' will be launched on behalf of '{}'", pipelineId, authManager.getAuthorizedUser());
        final String version = runVO.getVersion();
        final int maxRunsNumber = preferenceManager.getPreference(SystemPreferences.LAUNCH_MAX_SCHEDULED_NUMBER);

        LOGGER.debug("Allowed runs count - {}, actual - {}", maxRunsNumber, getNodeCount(runVO.getNodeCount(), 1));
        Assert.isTrue(getNodeCount(runVO.getNodeCount(), 1) <= maxRunsNumber, messageHelper.getMessage(
                MessageConstants.ERROR_EXCEED_MAX_RUNS_COUNT, maxRunsNumber, getNodeCount(runVO.getNodeCount(), 1)));
        checkRunLaunchLimits(runVO);
        final Pipeline pipeline = pipelineManager.load(pipelineId);
        final PipelineConfiguration configuration = configurationManager
                .getPipelineConfigurationForPipeline(pipeline, runVO);
        runVO.setRunSids(mergeRunSidsWithParents(configuration, runVO.getRunSids(), resolveOriginalOwner(runVO)));
        final boolean isClusterRun = configurationManager.initClusterConfiguration(configuration, true);

        platformUsageCreditsLaunchService.checkCreditsForRun(configuration);

        permissionManager.checkToolRunPermission(configuration.getDockerImage());
        final PipelineRun run = launchPipeline(configuration, pipeline, version,
                runVO.getInstanceType(), runVO.getConfigurationName(), null,
                runVO.getParentRunId(), null, null, runVO.getRunSids(),
                configuration.getNotifications());
        run.setParent(pipeline);

        if (isClusterRun) {
            runClusterWorkers(run, runVO, version, pipeline, configuration);
        }
        return run;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void prolongIdleRun(Long runId) {
        PipelineRun run = loadPipelineRun(runId, false);
        run.setProlongedAtTime(DateUtils.nowUTC());
        removeIdleTags(run);
        updateProlongedAtTime(run);
        pipelineRunDao.updateRunTags(run);
        monitoringNotificationDao.deleteNotificationTimestampsForIdAndType(runId, NotificationType.LONG_RUNNING);
        monitoringNotificationDao.deleteNotificationTimestampsForIdAndType(runId, NotificationType.LONG_INIT);
    }

    private void removeIdleTags(final PipelineRun run) {
        final String suffix = preferenceManager.getPreference(SystemPreferences.SYSTEM_RUN_TAG_DATE_SUFFIX);
        RunMonitor.IDLE_TAGS.stream()
                .flatMap(tag -> StringUtils.isEmpty(suffix)
                        ? Stream.of(tag)
                        : Stream.of(tag, tag + suffix))
                .filter(run::hasTag)
                .forEach(run::removeTag);
    }

    /**
     * Internal method for creating a pipeline run,
     * it assumes that ACL filtering was already applied to input arguments
     * @param configuration
     * @param pipeline - null in case of CMD launch
     * @param version - null in case of CMD launch
     * @param instanceType
     * @param configurationName
     * @param runSids - a list of identities (user names or groups) that have access to run
     * @return
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun launchPipeline(final PipelineConfiguration configuration, final Pipeline pipeline,
                                      final String version, final String instanceType, final String configurationName,
                                      final String clusterId, final Long parentRunId, final List<Long> entityIds,
                                      final Long configurationId, final List<RunSid> runSids,
                                      final List<PipelineStartNotificationRequest> notificationRequests) {
        final Optional<PipelineRun> parentRun = resolveParentRun(parentRunId, configuration);
        final Tool tool = getToolForRun(configuration);
        final Optional<ToolVersion> toolVersion = toolManager.findToolVersion(tool);
        final PipelineConfiguration toolConfiguration = configurationManager
                .getConfigurationForTool(tool, configuration);
        final Optional<String> pipelineVersion = versionManager.resolvePipelineVersion(pipeline, version);
        final AbstractCloudRegion region = resolveCloudRegion(
                parentRun.orElse(null), configuration, toolConfiguration);
        validateCloudRegion(toolConfiguration, region);
        validateInstanceAndPriceTypes(configuration, pipeline, region, instanceType);
        final String instanceDisk = configuration.getInstanceDisk();
        if (StringUtils.isNotBlank(instanceDisk)) {
            Assert.isTrue(NumberUtils.isNumber(instanceDisk) &&
                Integer.parseInt(instanceDisk) > 0,
                    messageHelper.getMessage(MessageConstants.ERROR_INSTANCE_DISK_IS_INVALID, instanceDisk));
        }

        final Optional<NodePool> targetNodePool = checkCapacityPoolCompatibility(configuration);
        calculateDynamicParameterValues(configuration);
        adjustInstanceDisk(configuration);
        final Optional<InstanceOffer> instance = instanceOfferManager.findOffer(instanceType, region.getId());
        checkGPUInstance(configuration, instance);
        checkCapacityRequirements(configuration, instance);

        final List<String> endpoints = configuration.isEraseRunEndpoints()
                ? Collections.emptyList() : tool.getEndpoints();
        configuration.setSecretName(tool.getSecretName());
        final boolean sensitive = checkRunForSensitivity(configuration.getParameters());
        Assert.isTrue(!sensitive || tool.isAllowSensitive(),
                messageHelper.getMessage(
                        MessageConstants.ERROR_SENSITIVE_RUN_NOT_ALLOWED_FOR_TOOL, tool.getImage()));

        final PipelineRun run = createPipelineRun(pipelineVersion.orElse(null), configuration, pipeline,
                tool, toolVersion.orElse(null),
                region, parentRun.orElse(null), entityIds, configurationId, sensitive);
        run.setActualDockerImageDigest(findDigestToPin(run.getActualDockerImage(), tool));

        // If there is no podAssignPolicy, then run is scheduled to a dedicated node
        if (configuration.getPodAssignPolicy() == null || !configuration.getPodAssignPolicy().isValid()) {
            log.debug(String.format("Configuring default pod assign policy for run #%d", run.getId()));
            configuration.setPodAssignPolicy(getDefaultPodAssignPolicy(run));
        }

        configuration.getPodAssignPolicy()
                .ifMatchThenMapValue(KubernetesConstants.RUN_ID_LABEL, Long::parseLong)
                .ifPresent(parentNodeId -> {
                    if (!parentNodeId.equals(run.getId())) {
                        setParentInstance(run, parentNodeId);
                    }
                });

        if (isPauseDisabled(run, configuration, targetNodePool)) {
            run.setPauseDisabled(true);
            run.setNonPause(true);
        }

        run.setConfigName(configurationName);
        run.setRunSids(runSids);
        final String launchedCommand = pipelineLauncher.launch(run, configuration, endpoints, clusterId);
        //update instance info according to evaluated command
        run.setActualCmd(launchedCommand);
        save(run);
        dataStorageManager.analyzePipelineRunsParameters(Collections.singletonList(run));
        contextualNotificationRegistrationManager.register(notificationRequests, run);
        if (MapUtils.isNotEmpty(configuration.getTags())) {
            run.setTags(configuration.getTags());
            pipelineRunDao.updateRunTags(run);
        }
        run.parseParameters();
        updateMetadataEntities(run);
        return run;
    }

    private void checkCapacityRequirements(final PipelineConfiguration configuration,
                                           final Optional<InstanceOffer> instance) {
        final Map<String, PipeConfValueVO> params = MapUtils.emptyIfNull(configuration.getParameters());
        if (params.isEmpty() || CAPACITY_CHECKS.keySet().stream().noneMatch(params::containsKey)) {
            return;
        }

        instance.ifPresent(offer -> {
            final List<String> violations = CAPACITY_CHECKS.entrySet().stream()
                    .filter(e -> params.containsKey(e.getKey()))
                    .map(e -> check(params, e.getKey(), e.getValue().applyAsLong(offer), offer.getInstanceType()))
                    .filter(Optional::isPresent)
                    .map(Optional::get)
                    .collect(Collectors.toList());

            if (!violations.isEmpty()) {
                violations.add(RESOLVE_ACTION_MSG);
            }
            Assert.isTrue(violations.isEmpty(), String.join("; ", violations));
        });
    }

    /**
     * Rejects a run that names a pool with {@link PipelineRun#CP_CAP_POOL_ID} right away, for the things that are
     * known without a live free node: the pool id is not a number, the pool does not exist, or the run asks for
     * an instance type, a region, a bigger disk or a node image that the pool's nodes do not provide - its own
     * values, or the defaults of its tool or pipeline.
     * Every node of a pool is created the same way, from the static config of the pool, so no live node is needed
     * to check this.
     *
     * <p>These are plain field comparisons. The default-filling of {@code AutoscalerService}
     * ({@code configurationToInstance}) is not reused on purpose: a run that did not ask for a type or a region
     * has nothing concrete to compare, and it must not be rejected because of a platform default it never
     * requested.
     *
     * <p>Two things are not checked here: a pool that has no free node right now, and a pool whose filter the
     * run does not match. Both stay the job of the autoscaler ({@code ReassignHandler}), which works
     * asynchronously and limits the retries. "No free node yet" is often temporary - a reservation pool is
     * legitimately empty before its window starts - and filter matching lives there, not here.
     *
     * <p>Once the pool passes every check above, the launch configuration of the pool is applied to
     * {@code configuration}. Only a shareable pool has one, see {@code NodePoolLaunchConfigBuilder}. Every
     * other pool type has no launch configuration, so this step does nothing for them and the caller's own
     * policy and parameters stay as they are.
     *
     * <p>Its two parts are applied with opposite precedence. {@code kubeAssignPolicy} names the node selector
     * of the pool ({@code pool_id}) and is the authoritative source for it, so it overrides any
     * {@code podAssignPolicy} the caller sent - the launch form works the same way for a pool it offers.
     * {@code additionalParameters} are defaults instead: a parameter the request already carries keeps the
     * value the request gave it, so a caller can still override what the pool suggests. An entry with no value
     * is skipped, on the same rule {@code PipelineConfigurationManager} applies to an empty-valued parameter
     * the request sent, so the two paths agree on what an empty entry means.
     *
     * <p>This runs ahead of {@code calculateDynamicParameterValues} and {@code checkCapacityRequirements} so
     * that a parameter the pool supplies is resolved and validated like one the request sent. The one step it
     * cannot reach is custom-capability expansion: {@code PipelineConfigurationLaunchCapabilitiesProcessor}
     * runs in {@code PipelineConfigurationManager}, before the configuration arrives here, so a
     * {@code CP_CAP_CUSTOM_*} flag coming from a pool does not pull in that capability's declared
     * {@code params}. Its {@code commands} still run - the job container reads {@code launch.capabilities}
     * itself, in {@code workflows/pipe-common/shell/custom_cap_setup} - and every other {@code CP_CAP_*}
     * parameter, handled inside the container, is unaffected.
     */
    private Optional<NodePool> checkCapacityPoolCompatibility(final PipelineConfiguration configuration) {
        final Map<String, PipeConfValueVO> parameters = MapUtils.emptyIfNull(configuration.getParameters());
        final PipeConfValueVO poolIdParam = parameters.get(PipelineRun.CP_CAP_POOL_ID);
        if (poolIdParam == null || StringUtils.isBlank(poolIdParam.getValue())) {
            return Optional.empty();
        }
        final String poolIdValue = poolIdParam.getValue();
        final Long poolId = parsePoolId(poolIdValue);
        Assert.notNull(poolId, messageHelper.getMessage(MessageConstants.ERROR_CAPACITY_POOL_ID_INVALID, poolIdValue));
        final NodePool pool = nodePoolManager.find(poolId)
                .orElseThrow(() -> new IllegalArgumentException(
                        messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_NOT_FOUND, poolId)));
        final String instanceType = configuration.getInstanceType();
        Assert.isTrue(StringUtils.isBlank(instanceType) || StringUtils.equals(instanceType, pool.getInstanceType()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_INSTANCE_MISMATCH, pool.getName()));
        final Long regionId = configuration.getCloudRegionId();
        Assert.isTrue(regionId == null || pool.getRegionId() == null || regionId.equals(pool.getRegionId()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_REGION_MISMATCH, pool.getName()));
        // the run takes the pool's node as it is, so it must not need more disk or another image than the node has
        final String instanceDisk = configuration.getInstanceDisk();
        Assert.isTrue(StringUtils.isBlank(instanceDisk) || Integer.parseInt(instanceDisk) <= pool.getInstanceDisk(),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_DISK_MISMATCH, pool.getName(),
                        instanceDisk, String.valueOf(pool.getInstanceDisk())));
        final String instanceImage = configuration.getInstanceImage();
        Assert.isTrue(StringUtils.isBlank(instanceImage)
                        || StringUtils.equals(instanceImage, pool.resolveInstanceImage()),
                messageHelper.getMessage(MessageConstants.ERROR_NODE_POOL_IMAGE_MISMATCH, pool.getName(),
                        instanceImage));
        final NodePoolLaunchConfig launchConfig = pool.getLaunchConfig();
        if (launchConfig == null) {
            return Optional.of(pool);
        }
        Optional.ofNullable(launchConfig.getKubeAssignPolicy()).ifPresent(configuration::setPodAssignPolicy);
        final Map<String, String> additionalParameters = MapUtils.emptyIfNull(
                launchConfig.getAdditionalParameters());
        if (additionalParameters.isEmpty()) {
            return Optional.of(pool);
        }
        final Map<String, PipeConfValueVO> merged = new LinkedHashMap<>(parameters);
        additionalParameters.entrySet().stream()
                .filter(entry -> StringUtils.isNotEmpty(entry.getValue()))
                .forEach(entry -> merged.putIfAbsent(entry.getKey(), new PipeConfValueVO(entry.getValue())));
        configuration.setParameters(merged);
        return Optional.of(pool);
    }

    private Long parsePoolId(final String value) {
        if (!NumberUtils.isDigits(value)) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Whether the run may never be paused.
     *
     * <p>A run that does not own its node may not: its container is placed by a selector other than its own run id,
     * so the node keeps serving other runs and a pause would stop it under them.
     *
     * <p>A run bound to a pool that launches its nodes into a capacity reservation may not either. A pause stops
     * the instance, which gives the reserved capacity back - the pool launches a replacement node into that
     * capacity, and the run is then left with none to resume into. The mark is for the run's whole life, whatever
     * the pool's launch configuration does later, the same way the policy mark above is. The pause a run is
     * refused at the moment it asks is the narrower test - {@code PipelineRunDockerOperationManager} asks it of
     * the node the run ended up holding, and of the pool as it is then.
     *
     * @param targetNodePool the pool the run is bound to, as {@link #checkCapacityPoolCompatibility} resolved
     *                       and validated it earlier in this launch
     */
    private boolean isPauseDisabled(final PipelineRun run, final PipelineConfiguration configuration,
                                    final Optional<NodePool> targetNodePool) {
        if (!configuration.getPodAssignPolicy().isMatch(KubernetesConstants.RUN_ID_LABEL)) {
            log.debug("Pod assign policy for run #{} doesn't match RUN_ID_LABEL policy. " +
                    "Pause functionality will be disabled.", run.getId());
            return true;
        }
        if (targetNodePool.map(NodePoolUtils::targetsCapacityReservation).orElse(false)) {
            log.debug("Run #{} is bound to a node pool that launches into a capacity reservation. " +
                    "Pause functionality will be disabled.", run.getId());
            return true;
        }
        return false;
    }

    private static void calculateDynamicParameterValues(final PipelineConfiguration configuration) {
        final Map<String, PipeConfValueVO> parameters = configuration.getParameters();
        for (final PipeConfValueVO parameter : parameters.values()) {
            if (!parameter.getType().equals(PipeConfValueVO.DEFAULT_TYPE)) {
                continue;
            }
            final String resolvedValue = DynamicPipelineRunParameterUtils.applyDynamicValue(parameter.getValue());
            if (resolvedValue != null) {
                parameter.setValue(resolvedValue);
            }
        }
    }

    private void checkGPUInstance(final PipelineConfiguration configuration, final Optional<InstanceOffer> instance) {
        final String instanceType = configuration.getInstanceType();
        if (StringUtils.isNotBlank(instanceType) && instance.isPresent()) {
            final InstanceOffer offer = instance.get();
            if (offer.getGpu() > 0) {
                configuration.setParameters(CommonUtils.mergeMaps(
                        Collections.singletonMap(CP_GPU_AVAILABLE, new PipeConfValueVO(Boolean.TRUE.toString())),
                        configuration.getParameters()));
                return;
            }
        }
        MapUtils.emptyIfNull(configuration.getParameters()).remove(CP_GPU_AVAILABLE);
    }

    private RunContainerSpec getDefaultPodAssignPolicy(final PipelineRun run) {
        return RunContainerSpec.builder()
                .selector(
                        RunContainerSpec.PodAssignSelector.builder()
                                .label(KubernetesConstants.RUN_ID_LABEL)
                                .value(run.getId().toString()).build())
                .tolerances(Arrays.asList(
                        RunContainerSpec.PodAssignTolerance.builder()
                                .label(KubernetesConstants.KUBE_UNREACHABLE_NODE_LABEL)
                                .value(StringUtils.EMPTY)
                                .build(),
                        RunContainerSpec.PodAssignTolerance.builder()
                                .label(KubernetesConstants.KUBE_NOT_READY_NODE_LABEL)
                                .value(StringUtils.EMPTY)
                                .build()))
                .build();
    }

    private AbstractCloudRegion resolveCloudRegion(final PipelineRun parentRun,
                                                   final PipelineConfiguration configuration, 
                                                   final PipelineConfiguration toolConfiguration) {
        final Optional<Long> configurationRegionId = Optional.ofNullable(configuration)
                .map(PipelineConfiguration::getCloudRegionId);
        final Optional<Long> toolConfigurationRegionId = Optional.ofNullable(toolConfiguration)
                .map(PipelineConfiguration::getCloudRegionId);
        final Optional<Long> parentRunRegionId = Optional.ofNullable(parentRun)
                .map(PipelineRun::getInstance)
                .map(RunInstance::getCloudRegionId);
        return configurationRegionId.map(Optional::of)
                .orElse(parentRunRegionId).map(Optional::of)
                .orElse(toolConfigurationRegionId)
                .map(cloudRegionManager::load)
                .orElseGet(cloudRegionManager::loadDefaultRegion);
    }

    private void validateCloudRegion(final PipelineConfiguration toolConfiguration,
                                     final AbstractCloudRegion region) {
        if (!permissionHelper.isAdmin()) {
            if (toolConfiguration.getCloudRegionId() != null) {
                Assert.isTrue(toolConfiguration.getCloudRegionId().equals(region.getId()),
                        messageHelper.getMessage(MessageConstants.ERROR_TOOL_CLOUD_REGION_NOT_ALLOWED,
                                cloudRegionManager.load(toolConfiguration.getCloudRegionId()).getName(), 
                                region.getName()));
            }
            Assert.isTrue(permissionHelper.isAllowed("READ", region),
                    messageHelper.getMessage(MessageConstants.ERROR_RUN_CLOUD_REGION_NOT_ALLOWED, region.getName()));
        }
    }

    private void validateInstanceAndPriceTypes(final PipelineConfiguration configuration,
                                               final Pipeline pipeline,
                                               final AbstractCloudRegion region,
                                               final String instanceType) {
        final PriceType priceType = configuration.getIsSpot() != null && configuration.getIsSpot()
                ? PriceType.SPOT
                : PriceType.ON_DEMAND;
        final boolean isMaster = PipelineConfigurationManager.isClusterConfiguration(configuration);
        validateInstanceAndPriceTypes(instanceType, configuration.getFallbackInstanceTypes(), priceType,
                region.getId(), configuration.getDockerImage(), pipeline != null, isMaster);
    }

    private void validateInstanceAndPriceTypes(final String instanceType,
                                               final List<String> fallbackInstanceTypes,
                                               final PriceType priceType,
                                               final Long regionId,
                                               final String dockerImage,
                                               final boolean isPipeline,
                                               final boolean isMasterNode) {
        configurationManager.validateFallbackInstanceTypesCount(fallbackInstanceTypes);
        if (isPipeline) {
            validatePipelineInstanceAndPriceTypes(instanceType, fallbackInstanceTypes, priceType, regionId,
                    isMasterNode);
        } else {
            validateToolInstanceAndPriceTypes(instanceType, fallbackInstanceTypes, priceType, regionId, dockerImage,
                    isMasterNode);
        }
    }

    private void validatePipelineInstanceAndPriceTypes(final String instanceType,
                                                       final List<String> fallbackInstanceTypes,
                                                       final PriceType priceType,
                                                       final Long regionId,
                                                       final boolean isMasterNode) {
        final List<ContextualPreferenceExternalResource> resources = Collections.singletonList(
                getRegionContextualPreference(regionId));
        final boolean isSpot = priceType == PriceType.SPOT;
        Stream.concat(Stream.of(instanceType), CollectionUtils.emptyIfNull(fallbackInstanceTypes).stream())
                .filter(StringUtils::isNotBlank)
                .forEach(type -> Assert.isTrue(instanceOfferManager.isInstanceAllowed(type, resources, regionId,
                        isSpot), messageHelper.getMessage(MessageConstants.ERROR_INSTANCE_TYPE_IS_NOT_ALLOWED, type)));
        Assert.isTrue(instanceOfferManager.isPriceTypeAllowed(priceType.getLiteral(), resources, isMasterNode),
                messageHelper.getMessage(MessageConstants.ERROR_PRICE_TYPE_IS_NOT_ALLOWED, priceType));
    }

    private void validateToolInstanceAndPriceTypes(final String instanceType,
                                                   final List<String> fallbackInstanceTypes,
                                                   final PriceType priceType,
                                                   final Long regionId,
                                                   final String dockerImage,
                                                   final boolean isMasterNode) {
        final Tool tool = toolManager.loadByNameOrId(dockerImage);
        final ContextualPreferenceExternalResource toolResource =
                new ContextualPreferenceExternalResource(ContextualPreferenceLevel.TOOL, tool.getId().toString());
        final ContextualPreferenceExternalResource regionResource = getRegionContextualPreference(regionId);
        final List<ContextualPreferenceExternalResource> resources = Arrays.asList(toolResource, regionResource);
        final boolean isSpot = priceType == PriceType.SPOT;
        Stream.concat(Stream.of(instanceType), CollectionUtils.emptyIfNull(fallbackInstanceTypes).stream())
                .filter(StringUtils::isNotBlank)
                .forEach(type -> Assert.isTrue(instanceOfferManager.isToolInstanceAllowed(type, resources, regionId,
                        isSpot), messageHelper.getMessage(MessageConstants.ERROR_INSTANCE_TYPE_IS_NOT_ALLOWED, type)));
        Assert.isTrue(instanceOfferManager.isPriceTypeAllowed(priceType.getLiteral(), resources, isMasterNode),
                messageHelper.getMessage(MessageConstants.ERROR_PRICE_TYPE_IS_NOT_ALLOWED, priceType));
    }

    private Optional<PipelineRun> resolveParentRun(final Long parentRunId, final PipelineConfiguration configuration) {
        return resolveParentRunId(parentRunId, configuration).map(id -> loadPipelineRun(id, false));
    }

    private Optional<Long> resolveParentRunId(final Long parentRunId, final PipelineConfiguration configuration) {
        return Optional.ofNullable(parentRunId).map(Optional::of)
                .orElseGet(() -> resolveParentRunIdFromConfiguration(configuration));
    }

    private Optional<Long> resolveParentRunIdFromConfiguration(final PipelineConfiguration configuration) {
        return Optional.ofNullable(configuration)
                .map(PipelineConfiguration::getParameters)
                .filter(MapUtils::isNotEmpty)
                .map(map -> map.get(PipelineRun.PARENT_ID_PARAM))
                .map(PipeConfValueVO::getValue)
                .filter(NumberUtils::isDigits)
                .map(Long::parseLong);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PipelineRun loadPipelineRun(Long id) {
        return loadPipelineRun(id, true);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PipelineRun loadPipelineRun(Long id, boolean withLinks) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(id);
        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, id));
        setParent(pipelineRun);
        checkCommitRunStatus(pipelineRun);
        if (permissionManager.isRunSshAllowed(pipelineRun)) {
            pipelineRun.setSshPassword(pipelineRunDao.loadSshPassword(id));
        }
        pipelineRun.setPipelineRunParameters(
                replaceParametersWithEnvVars(pipelineRun.getPipelineRunParameters(), pipelineRun.getEnvVars()));
        if (withLinks) {
            dataStorageManager.analyzePipelineRunsParameters(Collections.singletonList(pipelineRun));
        }
        return pipelineRun;
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public Optional<PipelineRun> findRun(final Long id) {
        return Optional.ofNullable(pipelineRunDao.loadPipelineRun(id));
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public AbstractSecuredEntity loadRunParent(Long runId) {
        PipelineRun run = loadPipelineRun(runId, false);
        return loadRunParent(run);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public AbstractSecuredEntity loadRunParent(PipelineRun run) {
        if (run.getPipelineId() != null && run.getPipelineId() != 0) {
            return pipelineManager.load(run.getPipelineId(), false, false);
        } else {
            return null;
        }
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<PipelineRun> loadPipelineRuns(List<Long> ids) {
        List<PipelineRun> pipelineRuns = pipelineRunDao.loadPipelineRuns(ids);
        Assert.notNull(pipelineRuns,
                messageHelper.getMessage(MessageConstants.ERROR_RUN_PIPELINES_NOT_FOUND,
                        ids.stream().map(Object::toString).collect(Collectors.joining(", "))));
        return pipelineRuns;
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PipelineConfiguration loadRunConfiguration(Long id) throws GitClientException {
        PipelineRun pipelineRun = loadPipelineRun(id, false);
        return versionManager
                .loadParametersFromScript(pipelineRun.getPipelineId(),
                        pipelineRun.getVersion(), pipelineRun.getConfigName());
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateRunInstance(Long id, RunInstance instance) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(id);
        if (!instance.isEmpty()) {
            pipelineRun.setInstance(instance);
            pipelineRunDao.updateRunInstance(pipelineRun);
        }
        return pipelineRun;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateRunInstanceAndPrices(Long id, RunInstance instance) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(id);
        if (!instance.isEmpty()) {
            pipelineRun.setInstance(instance);
            setRunPrice(instance, pipelineRun);
            pipelineRunDao.updateRunInstanceAndPrices(pipelineRun);
        }
        return pipelineRun;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void applyRunInstanceConfig(final Long runId, final RunInstanceConfigVO vo) {
        Assert.notNull(vo, "RunInstanceConfigVO must not be null");
        final PipelineRun pipelineRun = loadPipelineRun(runId);
        final RunInstance instance = pipelineRun.getInstance();
        validateCPURunIsNotUpgradedToGPU(instance, vo);
        if (StringUtils.isNotEmpty(vo.getInstanceType())) {
            instance.setNodeType(vo.getInstanceType());
        }
        if (vo.getFallbackInstanceTypes() != null) {
            instance.setFallbackInstanceTypes(vo.getFallbackInstanceTypes());
        }
        validateInstanceAndPriceTypes(
                instance.getNodeType(),
                instance.getFallbackInstanceTypes(),
                Boolean.TRUE.equals(instance.getSpot()) ? PriceType.SPOT : PriceType.ON_DEMAND,
                instance.getCloudRegionId(),
                pipelineRun.getDockerImage(),
                pipelineRun.getPipelineId() != null,
                true
        );
        updateRunInstanceAndPrices(pipelineRun.getId(), instance);
    }

    private void validateCPURunIsNotUpgradedToGPU(final RunInstance instance, final RunInstanceConfigVO vo) {
        final String originalInstanceType = instance.getNodeType();
        if (isGpuInstance(originalInstanceType, instance.getCloudRegionId())) {
            return;
        }

        final List<String> requestedTypes = new ArrayList<>();
        if (StringUtils.isNotEmpty(vo.getInstanceType())) {
            requestedTypes.add(vo.getInstanceType());
        }

        if (CollectionUtils.isNotEmpty(vo.getFallbackInstanceTypes())) {
            requestedTypes.addAll(vo.getFallbackInstanceTypes());
        }

        final String gpuType = requestedTypes.stream()
                .filter(type -> isGpuInstance(type, instance.getCloudRegionId()))
                .findFirst().orElse(null);

        Assert.isNull(
                gpuType,
                messageHelper.getMessage(
                        MessageConstants.ERROR_GPU_INSTANCE_NOT_ALLOWED_FOR_CPU_RUN,
                        originalInstanceType, gpuType
                )
        );
    }

    private boolean isGpuInstance(final String instanceType, final Long regionId) {
        return instanceOfferManager.findOffer(instanceType, regionId)
                .map(offer -> offer.getGpu() > 0)
                .orElse(false);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void updateRunInstanceStartDate(Long id, LocalDateTime date) {
        pipelineRunDao.updateRunInstanceStartDate(id, date);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updatePipelineStatusIfNotFinalExternal(Long runId, TaskStatus status) {
        return updatePipelineStatusIfNotFinal(runId, status);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updatePipelineStatusIfNotFinal(Long runId, TaskStatus status) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(runId);
        if (pipelineRun.getStatus().isFinal()) {
            LOGGER.debug("Pipeline run {} is already in the final status: {}.",
                    pipelineRun.getId(), pipelineRun.getStatus());
            return pipelineRun;
        }
        if (status.isFinal()) {
            tryRemoveInstanceTags(pipelineRun);
        }
        if (pipelineRun.getExecutionPreferences().getEnvironment() == ExecutionEnvironment.DTS
                && status == TaskStatus.STOPPED) {
            configurationProviderManager.stop(runId, pipelineRun.getExecutionPreferences());
        }
        return updatePipelineStatus(runId, status, pipelineRun);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updatePipelineStatus(final PipelineRun run) {
        try {
            updateMetadataEntities(run);
        } catch (Exception e) {
            LOGGER.error("An error occurred during metadata run status processing", e);
        }
        return runCRUDService.updateRunStatus(run);
    }

    /**
     * A shorthand method to stop a Pipeline Run
     * @param runId ID of a Pipeline Run
     * @return stopped run
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun stop(Long runId) {
        return updatePipelineStatusIfNotFinal(runId, TaskStatus.STOPPED);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updatePipelineCommitStatus(PipelineRun run) {
        pipelineRunDao.updateRunCommitStatus(run);
        return run;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updatePodIP(PipelineRun run) {
        pipelineRunDao.updatePodIP(run);
        return run;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateProlongedAtTime(PipelineRun run) {
        pipelineRunDao.updateProlongedAtTime(run);
        return run;
    }

    public List<PipelineRun> loadAllRunsByPipeline(Long id) {
        pipelineManager.load(id);
        return pipelineRunDao.loadAllRunsForPipeline(id);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<PipelineRun> loadAllRunsByPipeline(Long pipelineId, String version) {
        return pipelineRunDao.loadAllRunsForPipeline(pipelineId, version);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<PipelineRun> loadRunningAndTerminatedPipelineRuns() {
        return pipelineRunDao.loadRunningAndTerminatedPipelineRuns();
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<PipelineRun> loadRunningPipelineRuns() {
        return pipelineRunDao.loadRunningPipelineRuns();
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun loadPipelineRunWithRestartedRuns(Long id) {
        PipelineRun run = loadPipelineRun(id);
        List<RestartRun> restartedRuns = restartRunManager.loadRestartedRunsForInitialRun(id);
        if (CollectionUtils.isNotEmpty(restartedRuns)) {
            addRegionsToRestartedRuns(restartedRuns);
        }
        run.setRestartedRuns(restartedRuns);
        run.setRunStatuses(runStatusManager.loadRunStatus(id));
        return run;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun loadPipelineRunWithStatuses(final Long id) {
        final PipelineRun run = loadPipelineRun(id);
        run.setRunStatuses(runStatusManager.loadRunStatus(id));
        return run;
    }

    /**
     * Method that will return all active runs for which current users is owner or is listed in run sids - a list of
     * identities (user names or groups) that have access to run
     * @param filter - filter containing a page and page size
     * @return list of active runs which available for current user
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public PagedResult<List<PipelineRun>> loadActiveSharedRuns(PagingRunFilterVO filter) {
        Assert.isTrue(filter.getPage() > 0,
                messageHelper.getMessage(MessageConstants.ERROR_PAGE_INDEX));
        Assert.isTrue(filter.getPageSize() > 0,
                messageHelper.getMessage(MessageConstants.ERROR_PAGE_SIZE));
        PipelineUser user = authManager.getCurrentUser();
        List<PipelineRun> runs = pipelineRunDao.loadActiveSharedRuns(filter, user);
        int count = pipelineRunDao.countActiveSharedRuns(user);
        return new PagedResult<>(runs, count);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PagedResult<List<PipelineRun>> searchPipelineRuns(PagingRunFilterVO filter, boolean loadStorageLinks) {
        return searchPipelineRuns(filter, loadStorageLinks, true);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PagedResult<List<PipelineRun>> searchPipelineRuns(PagingRunFilterVO filter,
                                                             boolean loadStorageLinks,
                                                             boolean checkMaxPageSize) {
        Assert.isTrue(filter.getPage() > 0,
                messageHelper.getMessage(MessageConstants.ERROR_PAGE_INDEX));
        Assert.isTrue(filter.getPageSize() > 0,
                messageHelper.getMessage(MessageConstants.ERROR_PAGE_SIZE));
        if (checkMaxPageSize) {
            final Integer maxPageSize = preferenceManager.getPreference(
                    SystemPreferences.SYSTEM_RUN_FILTER_MAX_PAGE_SIZE);
            Assert.isTrue(filter.getPageSize() <= maxPageSize,
                    messageHelper.getMessage(MessageConstants.ERROR_MAX_PAGE_SIZE_EXCEEDED));
        }
        PipelineRunFilterVO.ProjectFilter projectFilter = resolveProjectFiltering(filter);
        if (projectFilter != null && projectFilter.isEmpty()) {
            return new PagedResult<>(Collections.emptyList(), 0);
        }
        PagedResult<List<PipelineRun>> result;
        // todo: Use grouping request if parentId is specified. Otherwise use non grouping request.
        //  Non grouping requests return both parent and child runs in plain list (no nested runs).
        //  Grouping requests return only parent runs.
        // todo: Get rid of userModified and eagerGrouping flags
        if (filter.useGrouping()) {
            if (filter.isEagerGrouping()) {
                result = eagerSearchParentRuns(filter, projectFilter);
            } else {
                result = searchParentRuns(filter, projectFilter);
            }
        } else {
            result = searchRuns(filter, projectFilter);
        }
        if (loadStorageLinks && CollectionUtils.isNotEmpty(result.getElements())) {
            dataStorageManager.analyzePipelineRunsParameters(result.getElements());
        }
        if (CollectionUtils.isNotEmpty(result.getElements())) {
            Map<Long, List<RunStatus>> runStatuses = runStatusManager.loadRunStatus(result.getElements().stream()
                    .map(PipelineRun::getId).collect(Collectors.toList()), false);
            for (final PipelineRun run : result.getElements()) {
                run.setRunStatuses(runStatuses.get(run.getId()));
            }
        }
        return result;
    }

    public byte[] exportPipelineRuns(final PagingRunFilterVO filter,
                                     final String delimiter,
                                     final String fieldDelimiter) {
        final PagedResult<List<PipelineRun>> runs = searchPipelineRuns(filter, false);
        return new PipelineRunExporter().export(runs.getElements(), delimiter, fieldDelimiter)
                .getBytes(Charset.defaultCharset());
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public Integer countPipelineRuns(PipelineRunFilterVO filter) {
        PipelineRunFilterVO.ProjectFilter projectFilter = resolveProjectFiltering(filter);
        if (projectFilter!= null && projectFilter.isEmpty()) {
            return 0;
        }
        return filter.useGrouping() ?
                pipelineRunDao.countRootRuns(filter, projectFilter) :
                pipelineRunDao.countFilteredPipelineRuns(filter, projectFilter);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateServiceUrl(final Long runId, final String region,
                                        final PipelineRunServiceUrlVO serviceUrl) {
        final PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(pipelineRun, messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, runId));

        pipelineRunServiceUrlManager.update(runId, region, serviceUrl);
        pipelineRun.setServiceUrl(pipelineRunServiceUrlManager.loadByRunId(runId));

        //TODO: check if we need it
        setParent(pipelineRun);
        return pipelineRun;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updatePrettyUrl(Long runId, String url) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, runId));
        if (Objects.equals(pipelineRun.getPrettyUrl(), url)) {
            LOGGER.debug("Url '{}' is already assigned to run {}", url, runId);
            return pipelineRun;
        }
        validatePrettyUrlFree(url);
        pipelineRun.setPrettyUrl(url);
        pipelineRunDao.updateRun(pipelineRun);
        //TODO: check if we need it
        setParent(pipelineRun);
        return pipelineRun;
    }

    public PipelineRun loadRunByPrettyUrl(final String url) {
        final PagingRunFilterVO filter = new PagingRunFilterVO();
        filter.setPage(1);
        filter.setPageSize(1);
        filter.setPrettyUrl(url);
        final PipelineRun run = pipelineRunDao.searchPipelineRuns(filter, null).stream().findFirst()
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                messageHelper.getMessage(MessageConstants.ERROR_RUN_PRETTY_NOT_FOUND, url)));
        pipelineRunDao.loadRunFields(run);
        if (permissionManager.isRunSshAllowed(run)) {
            run.setSshPassword(pipelineRunDao.loadSshPassword(run.getId()));
        }
        return run;
    }

    /**
     * Commits docker image and push it to a docker registry from specified run
     * @param id {@link PipelineRun} id for pipeline run which commit status should be updated
     * @param commitStatus new {@link CommitStatus} of the pipeline run
     * @return updated {@link PipelineRun}
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateCommitRunStatus(Long id, CommitStatus commitStatus) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(id);
        toolManager.validateCommitOperationAllowed(pipelineRun.getActualDockerImage());

        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, id));
        pipelineRun.setCommitStatus(commitStatus);
        pipelineRun.setLastChangeCommitTime(DateUtils.now());
        return updatePipelineCommitStatus(pipelineRun);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updatePodStatus(Long id, String status) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(id);
        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, id));
        pipelineRun.setPodStatus(status);
        pipelineRunDao.updatePodStatus(pipelineRun);
        return pipelineRun;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun createPipelineRun(String version, PipelineConfiguration configuration, Pipeline pipeline,
                                         Tool tool, ToolVersion toolVersion, AbstractCloudRegion region, 
                                         PipelineRun parentRun, List<Long> entityIds, Long configurationId, 
                                         boolean sensitive) {
        validateRunParameters(configuration, pipeline);

        RunInstance instance = configureRunInstance(configuration, region);

        PipelineRun run = new PipelineRun();
        Long runId = pipelineRunDao.createRunId();
        run.setId(runId);
        run.setStartDate(DateUtils.now());
        run.setProlongedAtTime(DateUtils.nowUTC());
        if (pipeline == null || version == null) {
            fillMissingPipelineFields(run);
        } else {
            run.setPipelineName(pipeline.getName());
            run.setRepository(pipeline.getRepository());
            run.setPipelineId(pipeline.getId());
            run.setVersion(version);
            run.setRevisionName(gitManager.getRevisionName(version));
            run.setProjectId(getPipelineProjectId(pipeline));
        }
        run.setStatus(TaskStatus.RUNNING);
        run.setCommitStatus(CommitStatus.NOT_COMMITTED);
        run.setLastChangeCommitTime(DateUtils.now());
        run.setPodId(getRootPodIDFromPipeline(run));
        Optional.ofNullable(parentRun).map(PipelineRun::getId).ifPresent(run::setParentRunId);
        run.setPipelineRunParameters(mapPipeConfValuesToRunParameters(configuration));
        run.setTimeout(configuration.getTimeout());
        run.setDockerImage(configuration.getDockerImage());
        run.setActualDockerImage(Optional.ofNullable(tool).map(Tool::getImage).orElse(configuration.getDockerImage()));
        run.setPlatform(Optional.ofNullable(toolVersion).map(ToolVersion::getPlatform).orElse("linux"));
        instance.setNodePlatform(run.getPlatform());
        run.setCmdTemplate(determinateCmdTemplateForRun(configuration));
        run.setNodeCount(configuration.getNodeCount());
        setRunPrice(instance, run);
        run.setSshPassword(PasswordGenerator.generatePassword());
        run.setOwner(authManager.getAuthorizedUser());
        run.setOriginalOwner(calculateOriginalOwner(configuration, parentRun));

        if (CollectionUtils.isNotEmpty(entityIds)) {
            run.setEntitiesIds(entityIds);
        }
        run.setSensitive(sensitive);
        run.setConfigurationId(configurationId);
        run.setExecutionPreferences(Optional.ofNullable(configuration.getExecutionPreferences())
                .orElse(ExecutionPreferences.getDefault()));
        if (StringUtils.isNotBlank(configuration.getPrettyUrl())) {
            validatePrettyUrlFree(configuration.getPrettyUrl());
            run.setPrettyUrl(configuration.getPrettyUrl());
        }
        if (instance.getSpot() != null &&!instance.getSpot()) {
            run.setNonPause(configuration.isNonPause());
        }
        return run;
    }

    private List<PipelineRunParameter> mapPipeConfValuesToRunParameters(final PipelineConfiguration configuration) {
        return MapUtils.emptyIfNull(configuration.getParameters()).entrySet()
                .stream()
                .filter(parameter -> Objects.nonNull(parameter.getValue()))
                .map(parameter ->
                        new PipelineRunParameter(
                                parameter.getKey(),
                                parameter.getValue().getValue(),
                                parameter.getValue().getType()
                        )
                ).collect(Collectors.toList());
    }

    private String calculateOriginalOwner(final PipelineConfiguration configuration, final PipelineRun parentRun) {
        final String originalOwnerParam = preferenceManager.getPreference(
                SystemPreferences.LAUNCH_ORIGINAL_OWNER_PARAMETER);
        return Optional.ofNullable(
                configuration.getParameters().get(originalOwnerParam)
                ).map(PipeConfValueVO::getValue)
                .orElseGet(() -> {
                    if (parentRun != null && StringUtils.isNotBlank(parentRun.getOriginalOwner())) {
                        return parentRun.getOriginalOwner();
                    }
                    return authManager.getAuthorizedUser();
                });
    }

    private boolean checkRunForSensitivity(final Map<String, PipeConfValueVO> parameters) {
        final List<String> datastorageIdentifiers = MapUtils.emptyIfNull(parameters).entrySet().stream()
                .filter(v -> v.getKey().equals(CP_CAP_LIMIT_MOUNTS))
                .map(Map.Entry::getValue)
                .flatMap(pipeConfValueVO -> {
                            String limitMounts = pipeConfValueVO.getValue();
                            if (LIMIT_MOUNTS_NONE.equalsIgnoreCase(limitMounts)) {
                                return Stream.empty();
                            }
                            return Arrays.stream(commaDelimitedListToStringArray(limitMounts));
                        }
                )
                .collect(Collectors.toList());
        if (datastorageIdentifiers.isEmpty()) {
            return false;
        }
        return dataStorageManager.getDatastoragesByIds(datastorageIdentifiers.stream()
                        .filter(StringUtils::isNumeric)
                        .map(Long::parseLong)
                        .collect(Collectors.toList()))
                .stream().anyMatch(AbstractDataStorage::isSensitive)
                || dataStorageManager.getDatastoragesByPaths(datastorageIdentifiers.stream()
                        .filter(identifier -> !StringUtils.isNumeric(identifier))
                        .collect(Collectors.toList()))
                .stream().anyMatch(AbstractDataStorage::isSensitive);
    }

    private String[] commaDelimitedListToStringArray(final String limitMounts) {
        return org.springframework.util.StringUtils.commaDelimitedListToStringArray(limitMounts);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun save(PipelineRun pipelineRun) {
        pipelineRunDao.createPipelineRun(pipelineRun);
        return pipelineRun;
    }

    public Tool getToolForRun(PipelineConfiguration configuration) {
        return toolManager.resolveSymlinks(configuration.getDockerImage());
    }

    /**
     * Updates pipeline run sids
     * @param runId {@link PipelineRun} id for pipeline run which run sids should be updated
     * @param runSids - a list of identities (user names or groups) that have access to run
     * @return updated pipeline {@link RunSid}
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateRunSids(Long runId, List<RunSid> runSids) {
        PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, runId));

        // Validate that parent entities don't have shared users/roles
        // If so, update shall be forbidden for this run
        validateParentEntitiesSharing(pipelineRun);

        pipelineRunDao.deleteRunSids(runId);
        pipelineRunDao.createRunSids(runId, runSids);
        ListUtils.emptyIfNull(runSids).forEach(entry -> auditClient.log(String.format(
                "Run #%s shared with %s %s with access type %s.", runId,
                entry.getIsPrincipal() ? "user" : "group", entry.getName(), entry.getAccessType())));
        pipelineRun.setRunSids(runSids);
        return pipelineRun;
    }

    /**
     * Update whole pipeline info (use instead of calling few specific update methods if need).
     * @param run {@link PipelineRun} which will be updated
     * @return updated pipeline run
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateRunInfo(final PipelineRun run) {
        final Long runId = run.getId();
        final PipelineRun loadedRun = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(loadedRun,
                       messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, runId));
        pipelineRunDao.updateRun(run);
        return run;
    }

    /**
     * Updates run's tags
     * @param runId is ID of pipeline run which tags should be updated
     * @param newTags object, containing a map with tags to set for a pipeline
     * @param overwrite
     * @return
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateTags(final Long runId, final TagsVO newTags, final boolean overwrite) {
        final PipelineRun run = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(run,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, runId));
        if (overwrite) {
            run.setTags(newTags.tags());
        } else {
            final Map<String, String> currentTags = new HashMap<>(MapUtils.emptyIfNull(run.getTags()));
            currentTags.putAll(MapUtils.emptyIfNull(newTags.tags()));
            run.setTags(currentTags);
        }
        pipelineRunDao.updateRunTags(run);
        return run;
    }

    /**
     * Returns list of runs, that possibly produced spending during the given period
     *
     * @param start beginning of evaluating period
     * @param end ending of evaluating period
     * @param archive optional archived runs loading
     * @return run with statuses adjusted
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public List<PipelineRun> loadRunsActivityStats(final LocalDateTime start, final LocalDateTime end,
                                                   final boolean archive) {
        final List<PipelineRun> runs = pipelineRunDao.loadPipelineRunsActiveInPeriod(start, end, archive);
        final List<Long> runIds = runs.stream()
            .map(BaseEntity::getId)
            .collect(Collectors.toList());

        if (CollectionUtils.isEmpty(runIds)) {
            return Collections.emptyList();
        }

        final Map<Long, List<RunStatus>> runStatuses = runStatusManager.loadRunStatus(runIds, archive);

        return runs.stream()
            .peek(run -> run.setRunStatuses(runStatuses.get(run.getId())))
            .collect(Collectors.toList());
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void updateRunsTags(final Collection<PipelineRun> runs) {
        pipelineRunDao.updateRunsTags(runs);
    }

    /**
     * Updates run state reason message which was retrieved from instance {@StateReason}
     * @param run {@link PipelineRun} for pipeline run which state reason message should be updated
     * @param stateReasonMessage message that should be updated
     * @return
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateStateReasonMessage(PipelineRun run, String stateReasonMessage) {
        run.setStateReasonMessage(stateReasonMessage);
        pipelineRunDao.updateRun(run);
        return run;
    }

    /**
     * Updates run state reason message which was retrieved from instance
     * @param runId - the ID of pipeline run which state reason message should be updated
     * @param stateReasonMessage message that should be updated
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun updateStateReasonMessageById(final Long runId, final String stateReasonMessage) {
        final PipelineRun run = pipelineRunDao.loadPipelineRun(runId);
        run.setStateReasonMessage(stateReasonMessage);
        pipelineRunDao.updateRun(run);
        return run;
    }

    /**
     * Restarts spot run
     * @param run {@link PipelineRun} which will be restart
     * @return Restarted pipeline run
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun restartRun(final PipelineRun run) {
        final PipelineConfiguration configuration = configurationManager.getConfigurationFromRun(run);
        final PipelineRun restartedRun = createRestartRun(run);
        final Tool tool = getToolForRun(configuration);
        restartedRun.setActualDockerImageDigest(findDigestToInherit(run));
        final List<String> endpoints = configuration.isEraseRunEndpoints() ?
                Collections.emptyList() : tool.getEndpoints();
        configuration.setSecretName(tool.getSecretName());
        configuration.setPodAssignPolicy(
            RunContainerSpec.builder()
                .selector(
                    RunContainerSpec.PodAssignSelector.builder()
                            .label(KubernetesConstants.RUN_ID_LABEL)
                            .value(restartedRun.getId().toString()).build())
                .build()
        );
        final String launchedCommand = pipelineLauncher.launch(restartedRun, configuration, endpoints, null);
        restartedRun.setActualCmd(launchedCommand);
        save(restartedRun);

        final RestartRun restartRun = new RestartRun();
        restartRun.setParentRunId(run.getId());
        restartRun.setRestartedRunId(restartedRun.getId());
        restartRun.setDate(DateUtils.now());
        restartRunManager.createRestartRun(restartRun);
        return restartedRun;
    }

    /**
     * Terminates paused run.
     *
     * It terminates the run cloud instance if it exists and stops the run.
     *
     * @param runId {@link PipelineRun} id for pipeline run.
     * @return Terminated pipeline run.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun terminateRun(final Long runId) {
        final PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_RUN_PIPELINES_NOT_FOUND, runId));
        Assert.state(pipelineRun.getStatus() == TaskStatus.PAUSED,
                messageHelper.getMessage(MessageConstants.ERROR_RUN_TERMINATION_WRONG_STATUS, runId,
                        pipelineRun.getStatus()));
        pipelineRun.setStatus(TaskStatus.STOPPED);
        pipelineRun.setEndDate(DateUtils.now());
        runCRUDService.updateRunStatus(pipelineRun);
        nodesManager.terminateRun(pipelineRun);
        return pipelineRun;
    }

    /**
     * Creates and attaches new disk by the given request to the run.
     *
     * @param runId {@link PipelineRun} id for pipeline run.
     * @param request Attaching disk request.
     * @return Updated pipeline run.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun attachDisk(final Long runId, final DiskAttachRequest request) {
        final PipelineRun pipelineRun = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_RUN_PIPELINES_NOT_FOUND, runId));
        Assert.state(pipelineRun.getStatus() == TaskStatus.RUNNING || pipelineRun.getStatus().isPause(),
                messageHelper.getMessage(MessageConstants.ERROR_RUN_DISK_ATTACHING_WRONG_STATUS, runId,
                        pipelineRun.getStatus()));
        Assert.notNull(request.size(),
                messageHelper.getMessage(MessageConstants.ERROR_RUN_DISK_SIZE_NOT_FOUND));
        Assert.isTrue(request.size() > 0,
                messageHelper.getMessage(MessageConstants.ERROR_INSTANCE_DISK_IS_INVALID, request.size()));
        final Map<String, String> resourceTags = metadataManager.prepareCloudResourceTags(pipelineRun);
        nodesManager.attachDisk(pipelineRun, request, resourceTags);
        return pipelineRun;
    }

    /**
     * Generates launch command for 'pipe run' CLI method.
     * Note: runParameters should be at the end of the command.
     *
     * @param runVO {@link PipeRunCmdStartVO} contains input arguments for launch command
     * @return launch command
     */
    public String generateLaunchCommand(final PipeRunCmdStartVO runVO) {
        Assert.notNull(runVO.getPipelineStart(), "Pipeline start must be specified");
        return new PipeRunCmdBuilder(runVO)
                .name()
                .config()
                .parameters()
                .yes()
                .instanceDisk()
                .instanceType()
                .fallbackInstanceTypes()
                .dockerImage()
                .cmdTemplate()
                .timeout()
                .quite()
                .instanceCount()
                .sync()
                .priceType()
                .regionId()
                .parentNode()
                .nonPause()
                .runParameters()
                .build();
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<PipelineRun> loadRunsByStatuses(final List<TaskStatus> statuses) {
        return pipelineRunDao.loadRunsByStatuses(statuses);
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun adjustRunPricePerHourToDisks(final Long runId, final List<InstanceDisk> disks) {
        final PipelineRun run = loadPipelineRun(runId, false);
        final RunInstance instance = run.getInstance();
        if (disks.isEmpty()) {
            LOGGER.warn("Run #{} price per hour won't be adjusted since no disks are provided.", runId);
            return run;
        }
        final BigDecimal pricePerHour = Optional.ofNullable(instance)
                .filter(runInstance -> !runInstance.isEmpty())
                .map(runInstance -> instanceOfferManager.getInstanceEstimatedPrice(runInstance.getNodeType(),
                        getTotalSize(disks), runInstance.getSpot(), runInstance.getCloudRegionId()))
                .map(price ->
                    BigDecimal.valueOf(price.getPricePerHour())
                            .add(Optional.ofNullable(run.getFsPricePerHour()).orElse(BigDecimal.ZERO))
                            .setScale(USER_PRICE_SCALE, RoundingMode.HALF_EVEN))
                .orElse(run.getPricePerHour());
        run.setPricePerHour(pricePerHour);
        LOGGER.debug("Adjusted price per hour for run #{} to {}", runId, run.getPricePerHour());
        return updateRunInfo(run);
    }

    /**
     * Adjusts run price per hour including provided file system price per hour.
     *
     * @param runId of {@link PipelineRun} to update price for.
     * @param fsPricePerHour file system price per hour (including size)
     * @return Updated pipeline run.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public PipelineRun adjustRunPricePerHourToFs(final Long runId, final BigDecimal fsPricePerHour) {
        final PipelineRun run = loadPipelineRun(runId, false);

        // new total price = current total price - current FS price + new FS price
        final BigDecimal pricePerHour = run.getPricePerHour()
                .subtract(Optional.ofNullable(run.getFsPricePerHour()).orElse(BigDecimal.ZERO))
                .add(fsPricePerHour)
                .setScale(USER_PRICE_SCALE, RoundingMode.HALF_EVEN);

        run.setPricePerHour(pricePerHour);
        run.setFsPricePerHour(fsPricePerHour);
        LOGGER.debug("Adjusted price per hour and FS price per hour for run #{}", runId);
        return updateRunInfo(run);
    }

    public Optional<PipelineRun> loadActiveRunsByPodIP(final String ip) {
        return pipelineRunDao.loadRunByPodIP(ip, Arrays.stream(TaskStatus.values())
                .filter(status -> !status.isFinal())
                .collect(Collectors.toList()));
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void stopServerlessRun(final Long runId) {
        stop(runId);
        stopServerlessRunManager.deleteByRunId(runId);
    }

    public List<PipelineRunWithTool> loadRunsWithTools(final List<Long> runIds) {
        final List<PipelineRun> runs = runCRUDService.loadRunsByIds(runIds);
        if (CollectionUtils.isEmpty(runs)) {
            return Collections.emptyList();
        }
        final Map<String, DockerRegistry> allRegistries = ListUtils.emptyIfNull(
                dockerRegistryManager.loadAllDockerRegistry()).stream()
                .collect(Collectors.toMap(DockerRegistry::getPath, Function.identity()));
        final Map<String, Set<String>> imagesByRegistries = runs.stream()
                .map(PipelineRun::getDockerImage)
                .map(this::parseDockerImage)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Pair::getKey, mapping(Pair::getValue, toSet())));
        final Map<String, Tool> tools = imagesByRegistries.entrySet().stream()
                .flatMap(entry -> ListUtils.emptyIfNull(toolManager.loadAllByRegistryAndImageIn(
                        parseRegistryId(entry.getKey(), allRegistries), entry.getValue())).stream())
                .collect(Collectors.toMap(this::buildRegistryPath, Function.identity()));
        return runs.stream()
                .map(run -> PipelineRunWithTool.builder()
                        .pipelineRun(run)
                        .tool(tools.get(trimToolVersion(run.getDockerImage())))
                        .build())
                .collect(Collectors.toList());
    }

    public List<PipelineRun> loadRunsByPoolId(final Long poolId) {
        nodePoolManager.load(poolId);
        return runCRUDService.loadRunsByPoolId(poolId);
    }

    public List<RunInfo> loadRunsByParentId(final Long parentId) {
        return ListUtils.emptyIfNull(pipelineRunDao.loadRunsByParentRuns(Collections.singletonList(parentId))).stream()
                .map(run -> RunInfo.builder()
                        .runId(run.getId())
                        .status(run.getStatus())
                        .startDate(run.getStartDate())
                        .endDate(run.getEndDate())
                        .build())
                .collect(Collectors.toList());
    }

    public RunChartInfo loadActiveRunsCharts(final RunChartFilterVO filter) {
        if (CollectionUtils.isEmpty(filter.getStatuses())) {
            filter.setStatuses(Arrays.stream(TaskStatus.values())
                    .filter(status -> !status.isFinal())
                    .collect(Collectors.toList()));
        }
        final Map<RunChartInfoEntity.ColumnName, Map<TaskStatus, Map<String, Long>>> charts =
                pipelineRunDao.loadRunsCharts(filter).stream()
                        .filter(entity -> Objects.nonNull(entity.getValue()))
                        .collect(Collectors.groupingBy(RunChartInfoEntity::getColumnName,
                                Collectors.groupingBy(RunChartInfoEntity::getStatus,
                                        Collectors.toMap(RunChartInfoEntity::getValue, RunChartInfoEntity::getCount))));
        return RunChartInfo.builder()
                .owners(charts.get(RunChartInfoEntity.ColumnName.owner))
                .dockerImages(charts.get(RunChartInfoEntity.ColumnName.docker_image))
                .instanceTypes(charts.get(RunChartInfoEntity.ColumnName.node_type))
                .tags(charts.get(RunChartInfoEntity.ColumnName.tags))
                .build();
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void setLimitBoundary(final Long runId, final Boolean enable, final Integer boundary) {
        Assert.isTrue(!enable || boundary != null, "Boundary value should be specified to limit network bandwidth");
        final PipelineRun run = pipelineRunDao.loadPipelineRun(runId);
        Assert.notNull(run,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, runId));
        final Map<String, String> tags = new HashMap<>(MapUtils.emptyIfNull(run.getTags()));
        if (enable) {
            tags.put(NETWORK_LIMIT, String.valueOf(boundary));
            // Clear tag with timestamp of applied limit, to re-enable it with a new bound.
            final String timestampTagSuffix = preferenceManager.getPreference(
                    SystemPreferences.SYSTEM_RUN_TAG_DATE_SUFFIX
            );
            tags.remove(String.format("%s%s", NETWORK_LIMIT, timestampTagSuffix));
        } else {
            tags.remove(NETWORK_LIMIT);
        }
        run.setTags(tags);
        pipelineRunDao.updateRunTags(run);
    }

    public boolean runExists(final Long runId) {
        return pipelineRunDao.runExists(runId);
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PipelineRunPerformanceMetrics loadPipelineRunPerformanceMetrics(final long runId) {
        final PipelineRun run = loadPipelineRun(runId);
        return runMetricsDao.loadRunMetrics(run.getId());
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void savePipelineRunPerformanceMetrics(
            final PipelineRunPerformanceMetrics metrics) {
        Assert.notNull(metrics.getRunId(), "RunId isn't provided!");
        loadPipelineRun(metrics.getRunId());
        runMetricsDao.createRunMetrics(metrics);
    }

    private int getTotalSize(final List<InstanceDisk> disks) {
        return (int) disks.stream().mapToLong(InstanceDisk::size).sum();
    }

    private void adjustInstanceDisk(final PipelineConfiguration configuration) {
        final Boolean launchDockerPreflightChecks = preferenceManager.getPreference(
                SystemPreferences.LAUNCH_DOCKER_PREFLIGHT_CHECKS);
        if (BooleanUtils.isFalse(launchDockerPreflightChecks)) {
            return;
        }
        long imageSizeBytes = toolManager.getCurrentImageSize(configuration.getDockerImage());
        long requiredDiskForImageBytes = imageSizeBytes
                * preferenceManager.getPreference(SystemPreferences.CLUSTER_DOCKER_EXTRA_MULTI)
                * preferenceManager.getPreference(SystemPreferences.CLUSTER_INSTANCE_HDD_EXTRA_MULTI);
        long requiredDiskSizeGb = (long)Math.ceil((double)requiredDiskForImageBytes / DIVIDER_TO_GB);
        long requestedDiskSize = NumberUtils.createLong(configuration.getInstanceDisk());
        LOGGER.debug("Retrieved image size: {} b, image size on disk: {} Gb, total disk size: {} Gb",
                imageSizeBytes, requiredDiskSizeGb, requiredDiskSizeGb + requestedDiskSize);
        configuration.setEffectiveDiskSize(Math.toIntExact(requiredDiskSizeGb + requestedDiskSize));
    }


    /**
     * @deprecated because its underlying method is deprecated.
     * @see PipelineRunDao#eagerSearchPipelineParentRuns(PagingRunFilterVO, PipelineRunFilterVO.ProjectFilter)
     */
    @Deprecated
    private PagedResult<List<PipelineRun>> eagerSearchParentRuns(PagingRunFilterVO filter,
                                                                 PipelineRunFilterVO.ProjectFilter projectFilter) {
        log.debug("Executing deprecated eager search parent runs request...");
        List<PipelineRun> runs = pipelineRunDao.eagerSearchPipelineParentRuns(filter, projectFilter);
        Integer totalCount = pipelineRunDao.countRootRuns(filter, projectFilter);
        return new PagedResult<>(runs, totalCount);
    }

    private PagedResult<List<PipelineRun>> searchParentRuns(PagingRunFilterVO filter,
                                                            PipelineRunFilterVO.ProjectFilter projectFilter) {
        List<PipelineRun> runs = pipelineRunDao.searchPipelineParentRuns(filter, projectFilter);
        Integer totalCount = pipelineRunDao.countRootRuns(filter, projectFilter);
        return new PagedResult<>(runs, totalCount);
    }

    private PagedResult<List<PipelineRun>> searchRuns(PagingRunFilterVO filter,
                                                      PipelineRunFilterVO.ProjectFilter projectFilter) {
        List<PipelineRun> runs = pipelineRunDao.searchPipelineRuns(filter, projectFilter);
        int totalCount = pipelineRunDao.countFilteredPipelineRuns(filter, projectFilter);
        return new PagedResult<>(runs, totalCount);
    }

    /**
     * Resolves the digest to pin a run's pod to, if the pinning is enabled.
     * <p>
     * The digest is resolved for the very image the pod is created with, so the pinned image always names
     * the repository the digest belongs to. A digest, which cannot be resolved, is not a launch error:
     * such a run is launched with the docker image tag, just as it is launched while the pinning is disabled.
     *
     * @param dockerImage the run's docker image, in the registry/group/tool:tag form
     * @param tool object corresponded to dockerImage
     * @return the digest, or {@code null} if the pinning is disabled or the digest cannot be resolved
     */
    private String findDigestToPin(final String dockerImage, Tool tool) {
        if (!isImageDigestPinningEnabled()) {
            return null;
        }
        final Optional<String> digest = toolManager.resolveImageDigest(
                dockerImage,  toolManager.resolveDefaultVersion(tool)
        );
        if (!digest.isPresent()) {
            log.warn("Docker image {} will be pulled by the tag: its digest is not resolved.", dockerImage);
        }
        return digest.orElse(null);
    }

    /**
     * Resolves the digest to pin a restarted run's pod to, if the pinning is enabled.
     *
     * A restarted run continues the run it restarts, so it keeps the very digest that run was pinned to,
     * rather than the digest its image tag points to now. A restarted run, whose parent run carries no digest,
     * is launched with the docker image tag.
     *
     * @param parentRun the run being restarted
     * @return the digest, or {@code null} if the pinning is disabled or the parent run carries no digest
     */
    private String findDigestToInherit(final PipelineRun parentRun) {
        if (!isImageDigestPinningEnabled()) {
            return null;
        }
        final String digest = parentRun.getActualDockerImageDigest();
        if (StringUtils.isBlank(digest)) {
            log.debug("Docker image {} will be pulled by the tag: run {}, which is being restarted, "
                    + "is not pinned to a digest.", parentRun.getActualDockerImage(), parentRun.getId());
            return null;
        }
        return digest;
    }

    private boolean isImageDigestPinningEnabled() {
        return Boolean.TRUE.equals(preferenceManager.getPreference(SystemPreferences.LAUNCH_DOCKER_IMAGE_PIN_DIGEST));
    }

    private void setParentInstance(PipelineRun run, Long parentNodeId) {
        PipelineRun parentRun = runCRUDService.loadRunById(parentNodeId);
        run.setInstance(parentRun.getInstance());
    }

    private void runClusterWorkers(PipelineRun run, PipelineStart runVO, String version, Pipeline pipeline,
                                   PipelineConfiguration configuration) {
        String parentId = Long.toString(run.getId());
        Integer nodeCount = configuration.getNodeCount();
        final PipelineConfiguration workerConfigurationTemplate = configurationManager.generateWorkerConfiguration(
                parentId, runVO, configuration, false, true);
        for (int i = 0; i < nodeCount; i++) {
            final PipelineConfiguration workerConfiguration = workerConfigurationTemplate.clone();
            launchPipeline(
                    workerConfiguration, pipeline, version, runVO.getInstanceType(), runVO.getConfigurationName(),
                    parentId, run.getId(), null, null, runVO.getRunSids(),
                    workerConfiguration.getNotifications()
            );
        }
    }

    private String determinateCmdTemplateForRun(PipelineConfiguration configuration) {
        if (StringUtils.isEmpty(configuration.getCmdTemplate())) {
            String defaultToolCommand = getToolForRun(configuration).getDefaultCommand();
            Assert.isTrue(!StringUtils.isEmpty(defaultToolCommand),
                    messageHelper.getMessage(MessageConstants.SETTING_IS_NOT_PROVIDED, "cmd_template"));
            return defaultToolCommand;
        } else {
            return configuration.getCmdTemplate();
        }
    }

    private void validateRunParameters(PipelineConfiguration configuration, Pipeline pipeline) {
        for (Map.Entry<String, PipeConfValueVO> param : configuration.getParameters().entrySet()) {
            boolean ifRequiredThenNotEmpty = !param.getValue().isRequired()
                    || !StringUtils.isEmpty(param.getValue().getValue());
            String pipelineName = pipeline == null ? "CMD" : pipeline.getName();
            Assert.isTrue(
                    ifRequiredThenNotEmpty,
                    messageHelper.getMessage(
                            MessageConstants.ERROR_RUN_PARAMETER_IS_REQUIRED,
                            param.getKey(),
                            pipelineName
                    )
            );
        }
    }

    private String getRootPodIDFromPipeline(PipelineRun run) {
        String runId = String.valueOf(run.getId());
        return normalizePodName(run.getPipelineName(), runId);
    }

    private String getRootPodIDFromTool(String image, Long id) {
        String runId = String.valueOf(id);
        int suffixLength = POD_ID_LENGTH - (image.length() + runId.length() + 1);
        String name = image;
        if (suffixLength > 1) {
            String suffix = PasswordGenerator.generateRandomString(suffixLength);
            name = String.format("%s-%s", image, suffix);
        }
        return normalizePodName(name, runId);
    }
    // PodId should contain only a-z 0-9 and -, it also should be smaller then 63 characters

    private String normalizePodName(String name, String runId) {
        String podName = name.trim().toLowerCase();
        podName = podName.replaceAll(KubernetesConstants.KUBE_NAME_REGEXP, "-");
        if (podName.length() + runId.length() + 1 > POD_ID_LENGTH) {
            podName = podName.substring(0, POD_ID_LENGTH - runId.length() - 1);
        }
        return String.format("%s-%s", podName, runId);
    }

    private RunInstance configureRunInstance(PipelineConfiguration configuration, AbstractCloudRegion region) {
        RunInstance instance = new RunInstance();
        instance.setNodeDisk(Optional.ofNullable(configuration.getInstanceDisk())
                .map(disk -> Integer.parseInt(configuration.getInstanceDisk()))
                .orElse(null));
        instance.setEffectiveNodeDisk(Optional.ofNullable(configuration.getEffectiveDiskSize())
                .orElse(instance.getNodeDisk()));
        instance.setNodeType(configuration.getInstanceType());
        final int maxFallbackCount = preferenceManager.getPreference(
                SystemPreferences.CLUSTER_FALLBACK_INSTANCE_TYPES_MAX_COUNT);
        if (maxFallbackCount == -1) {
            if (CollectionUtils.isNotEmpty(configuration.getFallbackInstanceTypes())) {
                log.warn("Fallback instance types are provided but will not be applied: " +
                        "'cluster.fallback.instance.types.max.count' is set to -1 (feature is disabled).");
            }
        } else {
            instance.setFallbackInstanceTypes(configuration.getFallbackInstanceTypes());
        }
        instance.setNodeImage(configuration.getInstanceImage());
        Optional.ofNullable(region).map(AbstractCloudRegion::getId).ifPresent(instance::setCloudRegionId);
        Optional.ofNullable(region).map(AbstractCloudRegion::getProvider).ifPresent(instance::setCloudProvider);
        boolean defaultUseSpot = preferenceManager.getPreference(SystemPreferences.CLUSTER_SPOT);
        instance.setSpot(Optional.ofNullable(configuration.getIsSpot()).orElse(defaultUseSpot));
        return instance;
    }

    private PipelineRun updatePipelineStatus(Long id, TaskStatus status, PipelineRun pipelineRun) {
        Assert.notNull(pipelineRun,
                messageHelper.getMessage(MessageConstants.ERROR_PIPELINE_NOT_FOUND, id));
        Assert.notNull(status, messageHelper
                .getMessage(MessageConstants.ERROR_PARAMETER_REQUIRED, "status",
                        PipelineRun.class.getSimpleName()));
        Assert.isTrue(status != TaskStatus.RUNNING,
                messageHelper.getMessage(MessageConstants.ERROR_WRONG_RUN_STATUS_UPDATE, status));
        if (status.isFinal()) {
            pipelineRun.setEndDate(DateUtils.now());
        }
        pipelineRun.setStatus(status);
        pipelineRun.setTerminating(status.isFinal());

        dataStorageManager.analyzePipelineRunsParameters(Arrays.asList(pipelineRun));
        runCRUDService.updateRunStatus(pipelineRun);
        setParent(pipelineRun);
        return pipelineRun;
    }

    private void setParent(PipelineRun run) {
        if (run.getPipelineId() != null && run.getPipelineId() != 0L) {
            run.setParent(pipelineManager.load(run.getPipelineId(), false, false));
        }
    }

    private void checkCommitRunStatus(PipelineRun run) {
        Date currentTime = DateUtils.now();
        long secsFromLastChange = (currentTime.getTime() - run.getLastChangeCommitTime().getTime()) / MILLS_IN_SEC;
        int commitTimeout = preferenceManager.getPreference(SystemPreferences.COMMIT_TIMEOUT);
        if (run.getCommitStatus() == CommitStatus.COMMITTING && secsFromLastChange > commitTimeout) {
            LOGGER.warn(messageHelper.getMessage(
                    MessageConstants.WARN_COMMIT_TIMEOUT_HAS_EXPIRED,
                    run.getCommitStatus(),
                    secsFromLastChange,
                    CommitStatus.FAILURE));
            run.setCommitStatus(CommitStatus.FAILURE);
            run.setLastChangeCommitTime(currentTime);
            updatePipelineCommitStatus(run);
        }
    }

    public List<PipelineRunParameter> replaceParametersWithEnvVars(List<PipelineRunParameter> params,
                                                            Map<String, String> envVars) {
        if (CollectionUtils.isEmpty(params) || MapUtils.isEmpty(envVars)) {
            return params;
        }
        params.forEach(p -> p.setResolvedValue(p.getValue()));
        final List<PipelineRunParameter> paramsWithPossibleEnvVars = params.stream()
                .filter(p -> StringUtils.isNotBlank(p.getValue()) &&
                        p.getValue().contains("$"))
                .collect(Collectors.toList());
        if (CollectionUtils.isEmpty(paramsWithPossibleEnvVars)) {
            return params;
        }
        envVars.forEach((key, value) -> {
            Pattern pattern = Pattern.compile("[$]" + key + "[^a-zA-Z0-9_]");
            Pattern patternWithBraces = Pattern.compile("[$]" + key + "$|[$][{]" + key + "[}]");
            paramsWithPossibleEnvVars.forEach(param ->
                    param.setResolvedValue(
                        replaceEnvVarInParameter(pattern, patternWithBraces, key, value, param.getResolvedValue())));
        });
        return params;
    }

    private String replaceEnvVarInParameter(final Pattern pattern,
                                            final Pattern patternWithBraces,
                                            final String envVarName,
                                            final String envVarValue,
                                            final String parameter) {
        if (StringUtils.isBlank(parameter) || StringUtils.isBlank(envVarName)
                || StringUtils.isBlank(envVarValue)) {
            return parameter;
        }
        try {
            String resolvedParameter = parameter;
            Matcher matcher = pattern.matcher(resolvedParameter);
            while (matcher.find()) {
                char lastSymbol = matcher.group().toCharArray()[matcher.group().length() - 1];
                resolvedParameter = matcher.replaceAll(envVarValue + lastSymbol);
            }
            return patternWithBraces.matcher(resolvedParameter).replaceAll(envVarValue);
        } catch (IllegalArgumentException e) {
            LOGGER.trace(e.getMessage(), e);
            return parameter;
        }
    }

    PipelineRunFilterVO.ProjectFilter resolveProjectFiltering(PipelineRunFilterVO filter) {
        if (CollectionUtils.isEmpty(filter.getProjectIds())) {
            return null;
        }
        List<Long> pipelineIds = new ArrayList<>();
        List<Long> configurationIds = new ArrayList<>();
        filter.getProjectIds().stream()
                .map(id -> folderApiService.load(id))
                .forEach(folder -> collectChildren(folder, pipelineIds, configurationIds));
        return new PipelineRunFilterVO.ProjectFilter(pipelineIds, configurationIds);
    }

    private void collectChildren(Folder folder, List<Long> pipelineIds, List<Long> configurationIds) {
        Map<AclClass, List<Long>> projectChildren = folder.collectChildren();
        if (projectChildren.containsKey(AclClass.PIPELINE)) {
            pipelineIds.addAll(projectChildren.get(AclClass.PIPELINE));
        }
        if (projectChildren.containsKey(AclClass.CONFIGURATION)) {
            configurationIds.addAll(projectChildren.get(AclClass.CONFIGURATION));
        }
    }

    private void validatePrettyUrlFree(String url) {
        pipelineRunDao.loadRunByPrettyUrl(url).ifPresent(r -> {
            throw new IllegalArgumentException(
                    messageHelper.getMessage(MessageConstants.ERROR_RUN_PRETTY_URL_IN_USE, url, r.getId()));
        });
    }

    private void setRunPrice(final RunInstance instance, final PipelineRun run) {
        if (!instance.isEmpty()) {
            run.setInstance(instance);
            InstancePrice runPrice = instanceOfferManager.getInstanceEstimatedPrice(
                    instance.getNodeType(), instance.getEffectiveNodeDisk(), instance.getSpot(),
                    instance.getCloudRegionId());
            LOGGER.debug("Expected price per hour: {}", runPrice.getPricePerHour());
            run.setPricePerHour(scaledForUser(runPrice.getPricePerHour()));
            run.setComputePricePerHour(scaledForBilling(runPrice.getComputePricePerHour()));
            run.setDiskPricePerHour(scaledForBilling(runPrice.getDiskPricePerHour()));
        }
    }

    private BigDecimal scaledForUser(final double price) {
        return scaled(price, USER_PRICE_SCALE);
    }

    private BigDecimal scaledForBilling(final double price) {
        return scaled(price, BILLING_PRICE_SCALE);
    }

    private BigDecimal scaled(final double price, final int scale) {
        return BigDecimal.valueOf(price).setScale(scale, RoundingMode.HALF_EVEN);
    }

    private PipelineRun createRestartRun(final PipelineRun run) {
        PipelineRun restartedRun = new PipelineRun();
        Long runId = pipelineRunDao.createRunId();
        restartedRun.setId(runId);
        restartedRun.setStartDate(DateUtils.now());
        restartedRun.setProlongedAtTime(DateUtils.nowUTC());

        Optional<Pipeline> pipeline = Optional.ofNullable(run.getPipelineId())
                .map(pipelineId -> pipelineManager.load(pipelineId));

        pipeline.ifPresent(p -> {
            restartedRun.setPipelineName(p.getName());
            restartedRun.setRepository(p.getRepository());
            restartedRun.setPipelineId(p.getId());
            restartedRun.setVersion(run.getVersion());
            restartedRun.setRevisionName(gitManager.getRevisionName(run.getVersion()));
        });

        if (!pipeline.isPresent()) {
            fillMissingPipelineFields(restartedRun);
        }

        restartedRun.setStatus(TaskStatus.RUNNING);
        restartedRun.setCommitStatus(CommitStatus.NOT_COMMITTED);
        restartedRun.setLastChangeCommitTime(DateUtils.now());
        restartedRun.setPodId(getRootPodIDFromPipeline(restartedRun));
        restartedRun.setPipelineRunParameters(copyParameters(run.getPipelineRunParameters()));
        restartedRun.setParams(run.getParams());
        restartedRun.parseParameters();
        restartedRun.setTimeout(run.getTimeout());
        restartedRun.setDockerImage(run.getDockerImage());
        restartedRun.setActualDockerImage(run.getActualDockerImage());
        restartedRun.setPlatform(run.getPlatform());
        restartedRun.setCmdTemplate(run.getCmdTemplate());
        restartedRun.setNodeCount(run.getNodeCount());
        RunInstance instance = copyInstance(run.getInstance());
        restartedRun.setInstance(instance);
        setRunPrice(instance, restartedRun);
        restartedRun.setSshPassword(PasswordGenerator.generatePassword());
        restartedRun.setOwner(run.getOwner());
        restartedRun.setEntitiesIds(run.getEntitiesIds());
        restartedRun.setSensitive(run.getSensitive());
        restartedRun.setConfigurationId(run.getConfigurationId());
        restartedRun.setExecutionPreferences(run.getExecutionPreferences());
        restartedRun.setRunSids(run.getRunSids());
        restartedRun.setPrettyUrl(run.getPrettyUrl());
        restartedRun.setNonPause(run.isNonPause());
        Optional.ofNullable(run.getParentRunId()).ifPresent(restartedRun::setParentRunId);
        return restartedRun;
    }

    private void fillMissingPipelineFields(final PipelineRun restartedRun) {
        restartedRun.setPipelineName(PipelineRun.DEFAULT_PIPELINE_NAME);
        restartedRun.setRepository(EMPTY_STRING);
        restartedRun.setPipelineId(EMPTY_PIPELINE_ID);
        restartedRun.setVersion(EMPTY_STRING);
        restartedRun.setRevisionName(EMPTY_STRING);
    }

    private RunInstance copyInstance(final RunInstance instance) {
        return Optional.ofNullable(instance).map(i -> {
            RunInstance runInstance = new RunInstance();
            runInstance.setCloudRegionId(i.getCloudRegionId());
            runInstance.setNodeDisk(i.getNodeDisk());
            runInstance.setEffectiveNodeDisk(i.getEffectiveNodeDisk());
            runInstance.setNodeImage(i.getNodeImage());
            runInstance.setNodeType(i.getNodeType());
            runInstance.setFallbackInstanceTypes(i.getFallbackInstanceTypes());
            runInstance.setSpot(i.getSpot());
            runInstance.setCloudProvider(i.getCloudProvider());
            runInstance.setNodePlatform(i.getNodePlatform());
            return runInstance;
        }).orElse(new RunInstance());
    }

    private List<PipelineRunParameter> copyParameters(final List<PipelineRunParameter> parameters) {
        return ListUtils.emptyIfNull(parameters).stream()
                .map(parameter -> {
                    final PipelineRunParameter copy = new PipelineRunParameter(
                            parameter.getName(), parameter.getValue(), parameter.getType());
                    copy.setResolvedValue(parameter.getResolvedValue());
                    return copy;
                })
                .collect(Collectors.toList());
    }

    private Pair<String, String> parseDockerImage(final String dockerImage) {
        final Matcher matcher = REPOSITORY_AND_IMAGE.matcher(dockerImage);

        if (!matcher.find()) {
            LOGGER.error("Failed to parse docker image ['{}']", dockerImage);
            return null;
        }

        final String repository = matcher.group(1);
        final String imageWithTag = matcher.group(2);
        final String imageName = getImageWithoutTag(imageWithTag);

        return Pair.of(repository, imageName);
    }

    private Long parseRegistryId(final String registry, final Map<String, DockerRegistry> allRegistries) {
        return allRegistries.getOrDefault(registry, new DockerRegistry()).getId();
    }

    private String buildRegistryPath(final Tool tool) {
        return formatRegistryPath(tool.getRegistry(), tool.getImage());
    }

    private String formatRegistryPath(final String registry, final String image) {
        return String.format("%s/%s", registry, image);
    }

    private String trimToolVersion(final String docketImage) {
        final Pair<String, String> parsedImage = parseDockerImage(docketImage);
        return Objects.isNull(parsedImage)
                ? null
                : formatRegistryPath(parsedImage.getKey(), parsedImage.getValue());
    }

    private void checkRunLaunchLimits(final PipelineStart runVO) {
        final int totalStaticNodesCount = Optional.of(runVO)
                                              .map(PipelineStart::getNodeCount)
                                              .orElse(0) + 1;
        runLimitsService.checkRunLaunchLimits(totalStaticNodesCount);
    }

    private void updateMetadataEntities(final PipelineRun run) {
        final List<Long> entitiesIds = run.getEntitiesIds();
        if (CollectionUtils.isEmpty(entitiesIds)) {
            return;
        }
        final Optional<PipelineRunParameter> runStatusParameter = ListUtils
                .emptyIfNull(run.getPipelineRunParameters()).stream()
                .filter(runParameter -> CP_REPORT_RUN_STATUS.equals(runParameter.getName()))
                .findFirst();
        if (!runStatusParameter.isPresent()) {
            return;
        }
        final String dataKey = runStatusParameter.get().getValue();
        if (StringUtils.isBlank(dataKey)) {
            LOGGER.error("Parameter {} was specified for pipeline run {} but empty", CP_REPORT_RUN_STATUS, run.getId());
            return;
        }
        final RunStatusMetadata runStatusMetadata = RunStatusMetadata.builder()
                .runId(run.getId())
                .status(run.getStatus().name())
                .message(run.getStateReasonMessage())
                .startDate(run.getStartDate())
                .endDate(run.getEndDate())
                .build();

        final Optional<String> reportEndDateParameter = run.getParameterValue(CP_REPORT_RUN_PROCESSED_DATE);

        final List<MetadataEntity> metadataEntities = metadataEntityManager
                .loadEntitiesByIds(new HashSet<>(entitiesIds)).stream()
                .peek(metadataEntity -> {
                    if (Objects.isNull(metadataEntity.getData())) {
                        metadataEntity.setData(new HashMap<>());
                    }
                    addRunStatusMetadata(metadataEntity.getData(), dataKey, runStatusMetadata);
                    if (run.getStatus().isFinal() && Objects.nonNull(run.getEndDate()) &&
                            reportEndDateParameter.isPresent()) {
                        addProcessedDate(metadataEntity.getData(), reportEndDateParameter.get(),
                                run.getEndDate());
                    }
                })
                .collect(Collectors.toList());
        metadataEntityManager.updateMetadataEntities(metadataEntities);
    }

    private void addProcessedDate(final Map<String, PipeConfValue> data,
                                  final String key,
                                  final Date endDate) {
        final PipeConfValue value = new PipeConfValue(PipeConfValueType.DATE.toString(),
                DateUtils.formatDate(endDate));
        data.put(key, value);
    }

    private void addRunStatusMetadata(final Map<String, PipeConfValue> currentData,
                                      final String dataKey,
                                      final RunStatusMetadata runStatusMetadata) {
        final List<RunStatusMetadata> runStatuses = currentData.containsKey(dataKey)
                ? prepareExistingRunStatusMetadata(currentData.get(dataKey), runStatusMetadata)
                : Collections.singletonList(runStatusMetadata);
        final PipeConfValue value = new PipeConfValue(PipeConfValueType.JSON.toString(),
                JsonMapper.convertDataToJsonStringForQuery(runStatuses));
        currentData.put(dataKey, value);
    }

    private List<RunStatusMetadata> prepareExistingRunStatusMetadata(final PipeConfValue currentMetadata,
                                                                     final RunStatusMetadata runStatusMetadata) {
        if (Objects.isNull(currentMetadata)) {
            return Collections.emptyList();
        }
        final List<RunStatusMetadata> runStatuses = JsonMapper.parseData(currentMetadata.getValue(),
                new TypeReference<List<RunStatusMetadata>>() {});
        final Map<Long, RunStatusMetadata> statusesByRunId = ListUtils.emptyIfNull(runStatuses).stream()
                .collect(Collectors.toMap(RunStatusMetadata::getRunId, Function.identity()));
        statusesByRunId.put(runStatusMetadata.getRunId(), runStatusMetadata);
        return new ArrayList<>(statusesByRunId.values());
    }

    private void addRegionsToRestartedRuns(final List<RestartRun> restartedRuns) {
        final Map<Long, PipelineRun> runsById = ListUtils.emptyIfNull(
                pipelineRunDao.loadRunByIdIn(restartedRuns.stream()
                        .flatMap(restartRun -> Stream.of(restartRun.getRestartedRunId(), restartRun.getParentRunId()))
                        .distinct()
                        .filter(Objects::nonNull)
                        .collect(Collectors.toList()))).stream()
                .collect(Collectors.toMap(PipelineRun::getId, Function.identity()));
        restartedRuns.forEach(restartRun -> {
            restartRun.setParentRunRegionId(
                    findRegionIdFromPipelineRun(runsById.get(restartRun.getParentRunId())));
            restartRun.setRestartedRunRegionId(
                    findRegionIdFromPipelineRun(runsById.get(restartRun.getRestartedRunId())));
        });
    }

    private Long findRegionIdFromPipelineRun(final PipelineRun run) {
        return Optional.ofNullable(run)
                .flatMap(pipelineRun -> Optional.ofNullable(pipelineRun.getInstance()))
                .map(RunInstance::getCloudRegionId)
                .orElse(null);

    }

    private ContextualPreferenceExternalResource getRegionContextualPreference(final Long regionId) {
        final String regionIdStr = Objects.isNull(regionId)
                ? cloudRegionManager.loadDefaultRegion().getId().toString()
                : regionId.toString();
        return new ContextualPreferenceExternalResource(ContextualPreferenceLevel.REGION, regionIdStr);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void tryRemoveInstanceTags(final PipelineRun run) {
        try {
            final Map<String, String> tags = metadataManager.prepareCloudResourceTags(run);
            if (MapUtils.isNotEmpty(tags)) {
                final RunInstance instance = run.getInstance();
                cloudFacade.deleteInstanceTags(instance.getCloudRegionId(), run.getId().toString(), tags.keySet());
            }
        } catch (Exception e) {
            log.error("An error occurred during cloud resource tags removal for run '{}'", run.getId(), e);
        }
    }

    private Long getPipelineProjectId(final Pipeline pipeline) {
        if (pipeline == null || pipeline.getId() == null) {
            return null;
        }
        final FolderWithMetadata project = folderApiService.getProject(pipeline.getId(), AclClass.PIPELINE);
        return project != null ? project.getId() : null;
    }

    private Optional<String> check(final Map<String, PipeConfValueVO> params,
                                   final String paramName,
                                   final long available,
                                   final String instanceType) {
        final Optional<String> raw = Optional.ofNullable(params.get(paramName))
                .map(PipeConfValueVO::getValue)
                .filter(StringUtils::isNotBlank);
        if (!raw.isPresent()) {
            return Optional.empty();
        }
        final long requested;
        try {
            requested = Long.parseLong(raw.get().trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(String.format("%s='%s' is not a valid number", paramName, raw.get()));
        }
        if (requested > available) {
            return Optional.of(String.format(
                    "%s=%d exceeds capacity of instance '%s' (%d available)",
                    paramName, requested, instanceType, available));
        }
        return Optional.empty();
    }

    private void validateParentEntitiesSharing(final PipelineRun run) {
        if (Objects.nonNull(run.getPipelineId())) {
            validatePipelineSharing(run.getPipelineId(), run.getVersion(), run.getDockerImage(), run.getConfigName());
            return;
        }
        validateToolSharing(run.getDockerImage());
    }

    private String resolveOriginalOwner(final PipelineStart runVO) {
        final String originalOwnerParam = preferenceManager.getPreference(
                SystemPreferences.LAUNCH_ORIGINAL_OWNER_PARAMETER);
        return Optional.ofNullable(runVO.getParams())
                .map(params -> params.get(originalOwnerParam))
                .map(PipeConfValueVO::getValue)
                .filter(StringUtils::isNotBlank)
                .orElse(null);
    }

    private List<RunSid> mergeRunSidsWithParent(final PipelineConfiguration configuration,
                                                final List<RunSid> externalRunSids,
                                                final String originalOwner) {
        if (hasNotSharedUsersOrRoles(configuration)) {
            return new ArrayList<>(ListUtils.emptyIfNull(externalRunSids));
        }
        final List<RunSid> allowedExternalRunSids = validateAndFilterExternalRunSids(externalRunSids, originalOwner);
        return configuration.mergeRunSids(allowedExternalRunSids);
    }

    private List<RunSid> validateAndFilterExternalRunSids(final List<RunSid> externalRunSids,
                                                          final String originalOwner) {
        if (CollectionUtils.isEmpty(externalRunSids)) {
            return Collections.emptyList();
        }
        final List<RunSid> disallowedRunSids = externalRunSids.stream()
                .filter(runSid -> !isOriginalOwnerRunSid(runSid, originalOwner))
                .collect(Collectors.toList());
        Assert.state(disallowedRunSids.isEmpty(),
                messageHelper.getMessage(MessageConstants.ERROR_RUN_SIDS_NOT_ALLOWED_FOR_CONFIGURATION));
        return new ArrayList<>(externalRunSids);
    }

    private boolean isOriginalOwnerRunSid(final RunSid runSid, final String originalOwner) {
        return StringUtils.isNotBlank(originalOwner)
                && Boolean.TRUE.equals(runSid.getIsPrincipal())
                && StringUtils.equalsIgnoreCase(runSid.getName(), originalOwner);
    }

    /**
     * Merges RunSids from pipeline configuration and parent tool configuration.
     * Logic:
     * - If tool or pipeline contains shared roles/users, raise an error when runSids other than the original
     *   owner are provided to run VO (original owner is allowed for run-as launches)
     * - If no tool or pipeline contains shared roles/users, apply runSids from run VO if present
     * - If user is present in both configurations with different access types, use SSH
     *
     * @param configuration       Current pipeline configuration
     * @param externalRunSids     RunSids from the launch request
     * @param originalOwner       User who initiated the launch (for run-as), or null
     * @return Merged list of RunSids
     */
    List<RunSid> mergeRunSidsWithParents(final PipelineConfiguration configuration,
                                         final List<RunSid> externalRunSids,
                                         final String originalOwner) {
        final List<RunSid> pipelineSids = mergeRunSidsWithParent(configuration, externalRunSids, originalOwner);

        final Tool tool = getToolForRun(configuration);
        final PipelineConfiguration toolConfiguration = configurationManager
                .getConfigurationForTool(tool, configuration);

        final List<RunSid> toolSids = mergeRunSidsWithParent(toolConfiguration, externalRunSids, originalOwner);

        if (CollectionUtils.isNotEmpty(externalRunSids)
                && hasNotSharedUsersOrRoles(configuration)
                && hasNotSharedUsersOrRoles(toolConfiguration)) {
            return externalRunSids;
        }

        return new ArrayList<>(Stream.concat(pipelineSids.stream(), toolSids.stream())
                .collect(Collectors.toMap(
                    runSid -> Pair.of(runSid.getName(), runSid.getIsPrincipal()),
                    Function.identity(),
                    this::mergeRunSid
                )).values());
    }

    private boolean hasNotSharedUsersOrRoles(final PipelineConfiguration configuration) {
        return Objects.isNull(configuration) ||
                (CollectionUtils.isEmpty(configuration.getSharedWithUsers()) &&
                        CollectionUtils.isEmpty(configuration.getSharedWithRoles()));
    }

    private RunSid mergeRunSid(final RunSid existing, final RunSid replacement) {
        return Objects.equals(RunAccessType.SSH, existing.getAccessType()) ? existing : replacement;
    }

    private void validatePipelineSharing(final Long pipelineId, final String version, final String dockerImage,
                                         final String configName) {
        final PipelineConfiguration pipelineConfig = versionManager
                .loadParametersFromScript(pipelineId, version, configName);
        validateEntitySharing(pipelineConfig);

        // For pipeline, also check the tool
        validateToolSharing(dockerImage);
    }

    private void validateToolSharing(final String dockerImage) {
        if (StringUtils.isBlank(dockerImage)) {
            return;
        }
        final Tool tool = toolManager.loadByNameOrId(dockerImage);
        // tool version setting has single default configuration
        final ConfigurationEntry toolConfiguration = configurationManager
                .getConfigurationForToolVersion(tool, dockerImage, null);
        if (Objects.isNull(toolConfiguration)) {
            return;
        }
        validateEntitySharing(toolConfiguration.getConfiguration());
    }

    private void validateEntitySharing(final PipelineConfiguration configuration) {
        if (Objects.isNull(configuration)) {
            return;
        }

        if (CollectionUtils.isNotEmpty(configuration.getSharedWithUsers()) ||
                CollectionUtils.isNotEmpty(configuration.getSharedWithRoles())) {
            throw new IllegalStateException(messageHelper.getMessage(
                    MessageConstants.ERROR_RUN_SIDS_UPDATE_NOT_ALLOWED_FOR_CONFIGURATION));
        }
    }
}
