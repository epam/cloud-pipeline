/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.execution;

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.config.Constants;
import com.epam.pipeline.entity.cluster.EnvVarsSettings;
import com.epam.pipeline.entity.cluster.container.ImagePullPolicy;
import com.epam.pipeline.entity.configuration.PipeConfValueVO;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.execution.OSSpecificLaunchCommandTemplate;
import com.epam.pipeline.entity.git.GitCredentials;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec;
import com.epam.pipeline.entity.pipeline.run.parameter.RunSid;
import com.epam.pipeline.entity.scan.ToolOSVersion;
import com.epam.pipeline.entity.scan.ToolVersionScanResult;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.user.Role;
import com.epam.pipeline.manager.cloud.CloudFacade;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.pipeline.ToolScanInfoManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.user.UserManager;
import com.epam.pipeline.security.UserContext;
import com.epam.pipeline.utils.CommonUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.fabric8.kubernetes.api.model.EnvVar;
import lombok.Getter;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.collections4.ListUtils;
import org.apache.commons.collections4.MapUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;


@Service
public class PipelineLauncher {

    private static final Logger LOGGER = LoggerFactory.getLogger(PipelineLauncher.class);

    private static final String EMPTY_PARAMETER = "";
    private static final String DEFAULT_CLUSTER_NAME = "CLOUD_PIPELINE";
    private static final String ENV_DELIMITER = ",";
    private static final String CP_POD_PULL_POLICY = "CP_POD_PULL_POLICY";

    /**
     * The node selector labels the platform sets itself, and the only ones a run may be placed by without the
     * privilege to choose a node.
     *
     * <p>{@code runid} is what it builds for a run that owns its node, and for {@code parentNodeId}/
     * {@code useRunId}; {@code pool_id} is what a node pool's own {@code kubeAssignPolicy} carries. A cluster
     * worker inherits whichever of the two its master had.
     */
    private static final Set<String> PLATFORM_ASSIGN_LABELS = Collections.unmodifiableSet(new HashSet<>(
            Arrays.asList(KubernetesConstants.RUN_ID_LABEL, KubernetesConstants.NODE_POOL_ID_LABEL)));

    /**
     * The taints the platform tolerates on every run's behalf, and the only ones a run may be placed by without
     * the privilege to choose where it lands.
     *
     * <p>{@code PipelineRunManager}'s default pod assign policy attaches exactly these two, so they appear on
     * every launch and cannot be treated as a caller's choice. Any other toleration puts the pod on a node that
     * was tainted to keep ordinary work off it, which is the same kind of decision as naming an unusual selector.
     */
    private static final Set<String> PLATFORM_TOLERATION_LABELS = Collections.unmodifiableSet(new HashSet<>(
            Arrays.asList(KubernetesConstants.KUBE_UNREACHABLE_NODE_LABEL,
                    KubernetesConstants.KUBE_NOT_READY_NODE_LABEL)));

    @Getter
    public enum LinuxLaunchScriptParams {
        LINUX_LAUNCH_SCRIPT_URL_PARAM("linuxLaunchScriptUrl"),
        INIT_LINUX_SCRIPT_URL_PARAM("linuxInitScriptUrl"),
        GIT_CLONE_URL_PARAM("gitCloneUrl"),
        GIT_REVISION_NAME_PARAM("gitRevisionName"),
        PIPELINE_COMMAND_PARAM("pipelineCommand");

        private final String value;

        LinuxLaunchScriptParams(String value) {
            this.value = value;
        }
    }

    @Autowired
    private PipelineExecutor executor;

    @Autowired
    private CommandBuilder commandBuilder;

    @Autowired
    private PreferenceManager preferenceManager;

    @Autowired
    private UserManager userManager;

    @Autowired
    private ToolScanInfoManager toolScanInfoManager;

    @Value("${kube.namespace:default}")
    private String kubeNamespace;

    @Value("${launch.script.url.linux}")
    private String linuxLaunchScriptUrl;

    @Value("${init.script.url.linux}")
    private String linuxInitScriptUrl;

    @Value("${launch.script.url.windows}")
    private String windowsLaunchScriptUrl;

    @Autowired
    private AuthManager authManager;

    @Autowired
    private CloudFacade cloudFacade;

    @Autowired
    private MessageHelper messageHelper;

    private final SimpleDateFormat dateFormat = new SimpleDateFormat(Constants.SIMPLE_DATE_FORMAT);
    private final SimpleDateFormat timeFormat = new SimpleDateFormat(Constants.SIMPLE_TIME_FORMAT);

    public String launch(final PipelineRun run, final PipelineConfiguration configuration,
                         final List<String> endpoints, final String clusterId) {
        return launch(run, configuration, endpoints, true, run.getPodId(), clusterId);
    }

    public String launch(final PipelineRun run, final PipelineConfiguration configuration, final List<String> endpoints,
                         final boolean useLaunch, final String pipelineId, final String clusterId) {
        return launch(run, configuration, endpoints, useLaunch, pipelineId,
                clusterId, getImagePullPolicy(configuration), true);
    }

    /**
     * Launches a pod of a run.
     *
     * @param pinImageDigest whether the pod shall be created with the run's docker image digest, if the run
     *                       has one, rather than with the docker image tag. A paused run is resumed from the image,
     *                       which the pause committed under the tag, so it is never resumed by the digest.
     */
    public String launch(final PipelineRun run, final PipelineConfiguration configuration,
                         final List<String> endpoints, final boolean useLaunch, final String pipelineId,
                         final String clusterId, final ImagePullPolicy imagePullPolicy,
                         final boolean pinImageDigest) {
        validateLaunchConfiguration(configuration);
        final GitCredentials gitCredentials = configuration.getGitCredentials();
        //TODO: AZURE fix
        final Map<SystemParams, String> systemParams = matchSystemParams(
                run,
                preferenceManager.getPreference(SystemPreferences.BASE_API_HOST),
                kubeNamespace,
                preferenceManager.getPreference(SystemPreferences.CLUSTER_ENABLE_AUTOSCALING),
                configuration, gitCredentials);
        markRunOnParentNode(run, configuration.getPodAssignPolicy(), systemParams);
        final List<EnvVar> envVars = EnvVarsBuilder.buildEnvVars(run, configuration, systemParams,
                buildRegionSpecificEnvVars(run.getInstance().getCloudRegionId(), run.getSensitive(),
                        configuration.getKubeLabels()));

        Assert.isTrue(!StringUtils.isEmpty(configuration.getCmdTemplate()), messageHelper.getMessage(
                MessageConstants.ERROR_CMD_TEMPLATE_NOT_RESOLVED));
        final String pipelineCommand = commandBuilder.build(configuration, systemParams);
        final String gitCloneUrl = Optional.ofNullable(gitCredentials).map(GitCredentials::getUrl)
                .orElse(run.getRepository());
        final String rootPodCommand;
        final OSSpecificLaunchCommandTemplate commandTemplate;
        if (!useLaunch) {
            rootPodCommand = pipelineCommand;
            commandTemplate = null;
        } else {
            if (KubernetesConstants.WINDOWS.equals(run.getPlatform())) {
                rootPodCommand = String.format(
                        preferenceManager.getPreference(SystemPreferences.LAUNCH_POD_CMD_TEMPLATE_WINDOWS),
                        windowsLaunchScriptUrl, pipelineCommand);
                commandTemplate = null;
            } else {
                final ToolOSVersion toolOSVersion = toolScanInfoManager
                        .loadToolVersionScanInfoByImageName(configuration.getDockerImage())
                        .map(ToolVersionScanResult::getToolOSVersion).orElse(null);
                commandTemplate = PodLaunchCommandHelper.pickLaunchCommandTemplate(
                        preferenceManager.getPreference(SystemPreferences.LAUNCH_POD_CMD_TEMPLATE_LINUX),
                        toolOSVersion, configuration.getDockerImage());
                final String effectiveLaunchCommand = commandTemplate.command();
                Assert.notNull(effectiveLaunchCommand, "Fail to evaluate pod launch command.");
                rootPodCommand = PodLaunchCommandHelper.evaluateLaunchCommandTemplate(
                        effectiveLaunchCommand,
                        new HashMap<String, String>() {{
                            put(LinuxLaunchScriptParams.LINUX_LAUNCH_SCRIPT_URL_PARAM.getValue(), linuxLaunchScriptUrl);
                            put(LinuxLaunchScriptParams.INIT_LINUX_SCRIPT_URL_PARAM.getValue(), linuxInitScriptUrl);
                            put(LinuxLaunchScriptParams.GIT_CLONE_URL_PARAM.getValue(), gitCloneUrl);
                            put(LinuxLaunchScriptParams.GIT_REVISION_NAME_PARAM.getValue(), run.getRevisionName());
                            put(LinuxLaunchScriptParams.PIPELINE_COMMAND_PARAM.getValue(), pipelineCommand);
                        }});
            }

        }
        LOGGER.debug("Start script command: {}", rootPodCommand);
        executor.launchRootPod(rootPodCommand, run, envVars, endpoints, pipelineId,
                configuration.getPodAssignPolicy(), configuration.getSecretName(),
                clusterId, imagePullPolicy, configuration.getKubeLabels(),
                configuration.getKubeServiceAccount(), commandTemplate, pinImageDigest);
        return pipelineCommand;
    }


    void validateLaunchConfiguration(final PipelineConfiguration configuration) {
        final PipelineUser user = authManager.getCurrentUser();
        validateRunAssignPolicy(configuration);
        validateConfigurationOnAdvancedAssignPolicy(configuration, user);
        validateConfigurationOnKubernetesServiceAccount(configuration, user);
    }

    private void validateRunAssignPolicy(final PipelineConfiguration configuration) {
        Optional.ofNullable(configuration.getPodAssignPolicy()).ifPresent(assignPolicy -> {
            if (!assignPolicy.isValid()) {
                throw new IllegalArgumentException(
                        messageHelper.getMessage(MessageConstants.ERROR_RUN_ASSIGN_POLICY_MALFORMED,
                                assignPolicy.toString()));
            }
        });
    }

    private void validateConfigurationOnKubernetesServiceAccount(final PipelineConfiguration configuration,
                                                                 final PipelineUser user) {
        if (!user.isAdmin() && configuration.getKubeServiceAccount() != null) {
            final List<String> userRoles = ListUtils.emptyIfNull(user.getRoles()).stream()
                    .map(Role::getName).collect(Collectors.toList());
            if (userRoles.contains(DefaultRoles.ROLE_ADVANCED_RUN_POLICY_MANAGER.getName())) {
                return;
            }
            throw new IllegalStateException(
                    messageHelper.getMessage(
                            MessageConstants.ERROR_RUN_WITH_SERVICE_ACCOUNT_FORBIDDEN, user.getUserName())
            );
        }
    }

    /**
     * Refuses a run whose effective pod assign policy would place its pod by a node selector the platform did not
     * set itself, unless the user is an administrator or holds
     * {@link DefaultRoles#ROLE_ADVANCED_RUN_POLICY_MANAGER}.
     *
     * <p>{@link #PLATFORM_ASSIGN_LABELS} is the pair it accepts. Anything else was supplied rather than built, and
     * {@code PipelineConfigurationManager} has already refused it at the request level - the only layer that can
     * tell the two apart. This is the net under that check, and the only one that sees a cluster worker, whose
     * configuration is cloned from its master's and never passes through the request level at all.
     *
     * <p><b>Tolerations are examined too</b>, and only {@link #PLATFORM_TOLERATION_LABELS} pass. Those two are
     * the pair {@code PipelineRunManager}'s own default policy attaches to every run, so they have to be let
     * through - a blanket "no tolerations" rule would refuse every launch on the platform, which is what makes
     * the allowlist the only workable shape. Every other toleration lets the pod onto a node tainted against
     * ordinary work, so it takes the same privilege as an unusual selector.
     *
     * <p>A consequence worth knowing: a node pool whose {@code kubeAssignPolicy} carries a toleration outside
     * that pair becomes privileged to launch onto, exactly as a pool with a pinned selector does.
     * {@code NodePoolValidator} makes setting a pool's tolerations an administrator's act for that reason. Note
     * the allowlist is matched per label, so a pool given nothing but the platform's own two is still launched
     * onto by anyone - the narrowing follows from what the tolerations are, not from their presence.
     *
     * <p>What is <b>not</b> guarded on a pool is the rest of its {@code kubeAssignPolicy}: its security context
     * and {@code skipContainerRequests} are whatever a pool editor configured. Neither affects placement, which
     * is all this method decides, so do not extend the trust above to them.
     *
     * <p>{@code getSelector()} is non-null only because {@link #validateRunAssignPolicy} runs first and refuses a
     * policy without one. <b>Keep that order</b> - reversing it turns this into an NPE.
     */
    private void validateConfigurationOnAdvancedAssignPolicy(final PipelineConfiguration configuration,
                                                             final PipelineUser user) {
        if (user.isAdmin()) {
            return;
        }
        final RunContainerSpec policy = configuration.getPodAssignPolicy();
        if (policy == null) {
            return;
        }
        final String selectorLabel = policy.getSelector().getLabel();
        final boolean platformOwned = PLATFORM_ASSIGN_LABELS.contains(selectorLabel)
                && ListUtils.emptyIfNull(policy.getTolerances()).stream()
                        .map(RunContainerSpec.PodAssignTolerance::getLabel)
                        // a blank label tolerates nothing - RunContainerSpec#loadTolerances drops such an entry
                        // when the pod is built, so refusing a launch over it would refuse one over nothing
                        .filter(StringUtils::hasText)
                        .allMatch(PLATFORM_TOLERATION_LABELS::contains);
        if (platformOwned) {
            return;
        }
        final List<String> userRoles = ListUtils.emptyIfNull(user.getRoles()).stream()
                .map(Role::getName).collect(Collectors.toList());
        if (userRoles.contains(DefaultRoles.ROLE_ADVANCED_RUN_POLICY_MANAGER.getName())) {
            return;
        }
        throw new IllegalStateException(messageHelper.getMessage(
                MessageConstants.ERROR_RUN_ASSIGN_POLICY_SELECTOR_FORBIDDEN, user.getUserName(), selectorLabel));
    }

    private Map<String, String> buildRegionSpecificEnvVars(final Long cloudRegionId,
                                                           final boolean sensitiveRun,
                                                           final Map<String, String> kubeLabels) {
        final Map<String, String> externalProperties = getExternalProperties(cloudRegionId, sensitiveRun, kubeLabels);
        final Map<String, String> cloudEnvVars = cloudFacade.buildContainerCloudEnvVars(cloudRegionId);
        return CommonUtils.mergeMaps(externalProperties, cloudEnvVars);
    }

    private Map<String, String> getExternalProperties(final Long regionId,
                                                      final boolean sensitiveRun,
                                                      final Map<String, String> kubeLabels) {
        final EnvVarsSettings podEnvVarsFileMap =
                preferenceManager.getPreference(SystemPreferences.LAUNCH_ENV_PROPERTIES);
        if (podEnvVarsFileMap == null) {
            return Collections.emptyMap();
        }
        final Map<String, Object> mergedEnvVars = new HashMap<>(
                MapUtils.emptyIfNull(podEnvVarsFileMap.getDefaultEnvVars()));
        if (sensitiveRun) {
            mergedEnvVars.putAll(MapUtils.emptyIfNull(podEnvVarsFileMap.getSensitiveEnvVars()));
        }
        if (MapUtils.isNotEmpty(kubeLabels)) {
            final Map<String, Map<String, Object>> labelEnvVars =
                    MapUtils.emptyIfNull(podEnvVarsFileMap.getLabelEnvVars());
            kubeLabels.keySet()
                    .forEach(label -> mergedEnvVars.putAll(MapUtils.emptyIfNull(labelEnvVars.get(label))));
        }
        ListUtils.emptyIfNull(podEnvVarsFileMap.getRegionEnvVars())
                .stream()
                .filter(region -> regionId.equals(region.getRegionId()))
                .findFirst()
                .ifPresent(region -> {
                    mergedEnvVars.putAll(MapUtils.emptyIfNull(region.getEnvVars()));
                    if (sensitiveRun) {
                        mergedEnvVars.putAll(MapUtils.emptyIfNull(region.getSensitiveEnvVars()));
                    }
                    if (MapUtils.isNotEmpty(kubeLabels)) {
                        final Map<String, Map<String, Object>> labelEnvVars =
                                MapUtils.emptyIfNull(region.getLabelEnvVars());
                        kubeLabels.keySet()
                                .forEach(label -> mergedEnvVars.putAll(MapUtils.emptyIfNull(labelEnvVars.get(label))));
                    }
                });
        return new ObjectMapper().convertValue(mergedEnvVars, new TypeReference<Map<String, String>>() {});
    }

    private void markRunOnParentNode(final PipelineRun run, final RunContainerSpec assignPolicy,
                                     final Map<SystemParams, String> systemParams) {
        if (assignPolicy != null && assignPolicy.isValid()) {
            assignPolicy.ifMatchThenMapValue(KubernetesConstants.RUN_ID_LABEL, Long::valueOf)
                    .ifPresent(parentNodeId -> {
                        if (!run.getId().equals(parentNodeId)) {
                            systemParams.put(SystemParams.RUN_ON_PARENT_NODE, EMPTY_PARAMETER);
                        }
                    });
        }
    }

    public Map<SystemParams, String> matchSystemParams(PipelineRun run, String apiHost, String kubeNamespace,
                                                       boolean enableAutoscaling, PipelineConfiguration configuration,
                                                       GitCredentials gitCredentials) {
        EnumMap<SystemParams, String> systemParamsWithValue = matchCommonParams(run, apiHost, gitCredentials);

        systemParamsWithValue.put(SystemParams.NAMESPACE, kubeNamespace);
        systemParamsWithValue.put(SystemParams.CLUSTER_NAME, DEFAULT_CLUSTER_NAME);
        systemParamsWithValue.put(SystemParams.SSH_PASS, run.getSshPassword());
        putIfStringValuePresent(systemParamsWithValue, SystemParams.RUN_CONFIG_NAME, run.getConfigName());
        if (enableAutoscaling) {
            systemParamsWithValue.put(SystemParams.AUTOSCALING_ENABLED, "");
        }
        if (CollectionUtils.isNotEmpty(run.getRunSids())) {
            Predicate<RunSid> principalFilter = RunSid::getIsPrincipal;
            collectSids(systemParamsWithValue, SystemParams.ALLOWED_USERS,
                    run.getRunSids(), principalFilter);
            collectSids(systemParamsWithValue, SystemParams.ALLOWED_GROUPS,
                    run.getRunSids(), principalFilter.negate());
        }
        systemParamsWithValue.put(SystemParams.CONTAINER_CPU_RESOURCE, String.valueOf(
                preferenceManager.getPreference(SystemPreferences.LAUNCH_CONTAINER_CPU_RESOURCE)));
        String securedEnvVars = Arrays
                .stream(SystemParams.values())
                .filter(SystemParams::isSecure)
                .map(SystemParams::getEnvName)
                .collect(Collectors.joining(ENV_DELIMITER));

        systemParamsWithValue.put(SystemParams.SECURE_ENV_VARS, securedEnvVars);
        if (!MapUtils.emptyIfNull(configuration.getEnvironmentParams())
                .containsKey(SystemParams.RESUMED_RUN.getEnvName())) {
            systemParamsWithValue.put(SystemParams.RESUMED_RUN, "false");
        }
        if (run.getSensitive()) {
            systemParamsWithValue.put(SystemParams.CP_SENSITIVE_RUN, "true");
        }
        if (run.getTimeout() != null && run.getTimeout() > 0) {
            systemParamsWithValue.put(SystemParams.CP_EXEC_TIMEOUT, String.valueOf(run.getTimeout()));
        }
        return systemParamsWithValue;
    }

    public EnumMap<SystemParams, String> matchCommonParams(PipelineRun run,
                                                           String apiHost,
                                                           GitCredentials gitCredentials) {
        EnumMap<SystemParams, String> systemParamsWithValue = new EnumMap<>(SystemParams.class);

        if (run.getPipelineId() == null || run.getVersion() == null) {
            systemParamsWithValue.put(SystemParams.PIPELINE_VERSION, EMPTY_PARAMETER);
            systemParamsWithValue.put(SystemParams.PIPELINE_ID, EMPTY_PARAMETER);
        } else {
            systemParamsWithValue.put(SystemParams.PIPELINE_VERSION, run.getVersion());
            systemParamsWithValue.put(SystemParams.PIPELINE_ID, String.valueOf(run.getPipelineId()));
        }

        systemParamsWithValue.put(SystemParams.API, apiHost);
        systemParamsWithValue.put(SystemParams.API_EXTERNAL, preferenceManager.getPreference(
                SystemPreferences.BASE_API_HOST_EXTERNAL));
        systemParamsWithValue.put(SystemParams.DISTRIBUTION_URL, preferenceManager.getPreference(
                SystemPreferences.BASE_PIPE_DISTR_URL));
        systemParamsWithValue.put(SystemParams.PARENT, run.getPodId());
        systemParamsWithValue.put(SystemParams.PIPELINE_NAME,
                Optional.ofNullable(run.getPipelineName())
                        .orElse(PipelineRun.DEFAULT_PIPELINE_NAME)
                        .replaceAll("\\s+", ""));
        systemParamsWithValue
                .put(SystemParams.RUN_DATE, dateFormat.format(run.getStartDate()));
        systemParamsWithValue
                .put(SystemParams.RUN_TIME, timeFormat.format(run.getStartDate()));
        systemParamsWithValue.put(SystemParams.RUN_ID, run.getId().toString());

        final PipelineUser user = userManager.loadByNameOrId(run.getOwner());
        // the token is always issued for the run owner, not for the caller: a run can be launched
        // by a scheduler (as an admin) or by another user (e.g. admin resuming a run).
        // The caller context is reused only if it is the owner, to keep its token claims (e.g. external)
        final UserContext owner = Optional.ofNullable(authManager.getUserContext())
                .filter(caller -> user.getUserName().equalsIgnoreCase(caller.getUsername()))
                .orElseGet(() -> new UserContext(user));
        systemParamsWithValue.put(SystemParams.API_TOKEN, authManager
                .issueToken(owner, null).getToken());

        systemParamsWithValue.put(SystemParams.OWNER, run.getOwner());
        systemParamsWithValue.put(SystemParams.OWNER_ID, String.valueOf(user.getId()));
        if (StringUtils.hasText(user.getEmail())) {
            systemParamsWithValue.put(SystemParams.OWNER_EMAIL, user.getEmail());
        }

        if (gitCredentials != null) {
            putIfStringValuePresent(systemParamsWithValue,
                    SystemParams.GIT_USER, gitCredentials.getUserName());
            putIfStringValuePresent(systemParamsWithValue,
                    SystemParams.GIT_TOKEN, gitCredentials.getToken());
        }
        if (run.getParentRunId() != null) {
            systemParamsWithValue.put(SystemParams.PARENT_ID, String.valueOf(run.getParentRunId()));
        }

        systemParamsWithValue.put(SystemParams.FSBROWSER_ENABLED,
                preferenceManager.getSystemPreference(SystemPreferences.STORAGE_FSBROWSER_ENABLED).getValue());
        putIfStringValuePresent(systemParamsWithValue,
                SystemParams.FSBROWSER_PORT,
                preferenceManager.getSystemPreference(SystemPreferences.STORAGE_FSBROWSER_PORT).getValue());
        putIfStringValuePresent(systemParamsWithValue,
                SystemParams.FSBROWSER_WD,
                preferenceManager.getSystemPreference(SystemPreferences.STORAGE_FSBROWSER_WD).getValue());
        putIfStringValuePresent(systemParamsWithValue,
                SystemParams.FSBROWSER_TMP,
                preferenceManager.getSystemPreference(SystemPreferences.STORAGE_FSBROWSER_TMP).getValue());
        putIfStringValuePresent(systemParamsWithValue,
                SystemParams.FSBROWSER_STORAGE,
                preferenceManager.getSystemPreference(SystemPreferences.STORAGE_FSBROWSER_TRANSFER).getValue());
        putIfStringValuePresent(systemParamsWithValue,
                SystemParams.FSBROWSER_BLACK_LIST,
                preferenceManager.getSystemPreference(SystemPreferences.STORAGE_FSBROWSER_BLACK_LIST).getValue());
        return systemParamsWithValue;
    }

    private void collectSids(EnumMap<SystemParams, String> params, SystemParams parameter,
                             List<RunSid> sids, Predicate<RunSid> filter) {
        String filtered = sids.stream()
                .filter(filter::test)
                .map(RunSid::getName)
                .collect(Collectors.joining(ENV_DELIMITER));
        params.put(parameter, filtered);

    }

    private void putIfStringValuePresent(EnumMap<SystemParams, String> params,
                                         SystemParams parameter,
                                         String value) {
        if (StringUtils.hasText(value)) {
            params.put(parameter, value);
        }
    }

    private ImagePullPolicy getImagePullPolicy(final PipelineConfiguration configuration) {
        final PipeConfValueVO value = MapUtils.emptyIfNull(configuration.getParameters())
                .get(CP_POD_PULL_POLICY);
        if (value == null) {
            return ImagePullPolicy.ALWAYS;
        }
        return ImagePullPolicy.getByNameOrDefault(value.getValue());
    }
}
