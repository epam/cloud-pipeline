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

package com.epam.pipeline.common;

public final class MessageConstants {

    //Common errors
    public static final String ERROR_PARAMETER_REQUIRED = "error.parameter.required";
    public static final String ERROR_PARAMETER_NULL_OR_EMPTY = "error.null.param";
    public static final String ERROR_PARENT_REQUIRED = "error.parent.required";
    public static final String ERROR_TOO_MANY_RESULTS = "error.too.many.results";
    public static final String ERROR_UNSUPPORTED_OPERATION = "error.unsupported.operation";
    public static final String ERROR_MECHANISM_ISNT_SUPPORTED_FOR_THIS_PROVIDER =
            "error.mechanism.isnt.supported";

    //Pipeline errors
    public static final String ERROR_PIPELINE_NOT_FOUND = "error.pipeline.not.found";
    public static final String ERROR_PIPELINE_NAME_IS_EMPTY = "error.pipeline.name.is.empty";
    public static final String ERROR_PIPELINE_WITH_URL_NOT_FOUND = "error.pipeline.with.url.not.found";
    public static final String ERROR_REPO_TOKEN_INVALID = "error.pipeline.token.is.invalid";
    public static final String ERROR_PIPELINE_DOCUMENT_PROPERTY_NOT_FOUND =
            "error.pipeline.document.property.not.found";
    public static final String ERROR_PIPELINE_REPO_EXISTS = "error.pipeline.name.exists";
    public static final String ERROR_INVALID_PIPELINE_NAME = "error.pipeline.name.invalid";
    public static final String ERROR_INVALID_PIPELINE_REVISION_NAME = "error.pipeline.revision.name.invalid";
    public static final String ERROR_REPOSITORY_PATH_DOESNT_EXIST = "error.repository.path.doesnt.exist";
    public static final String ERROR_REPOSITORY_SRC_NOT_FOUND = "error.repository.src.not.found";
    public static final String ERROR_REPOSITORY_DOCS_NOT_FOUND = "error.repository.docs.not.found";
    public static final String ERROR_ISSUE_PROJECT_NOT_SET = "error.issue.project.not.set";

    //Pipeline config
    public static final String ERROR_CONFIG_INVALID = "error.pipeline.config.invalid";
    public static final String ERROR_CONFIG_NAME_REQUIRED = "error.pipeline.config.name.required";
    public static final String ERROR_INVALID_CONFIG_NAME = "error.pipeline.config.name.invalid";
    public static final String ERROR_CONFIG_NOT_FOUND = "error.pipeline.config.not.found";
    public static final String ERROR_CONFIG_NAME_EXISTS = "error.pipeline.config.name.exists";
    public static final String INFO_CONFIG_UPDATE = "info.pipeline.config.update";
    public static final String INFO_CONFIG_DELETE = "info.pipeline.config.delete";
    public static final String INFO_CONFIG_RENAME = "info.pipeline.config.rename";
    public static final String ERROR_EXCEED_MAX_RUNS_COUNT = "error.exceed.max.runs.count";
    public static final String ERROR_PROXY_SECURITY_CONFIG_MISSING = "error.proxy.security.config.missing";

    //Run config
    public static final String ERROR_RUN_CONFIG_NOT_FOUND = "error.run.config.not.found";
    public static final String ERROR_RUN_CONFIG_DUPLICATES = "error.run.config.name.duplicates";

    //Folder errors
    public static final String ERROR_FOLDER_NOT_FOUND = "error.folder.not.found";
    public static final String ERROR_FOLDER_NAME_IS_EMPTY = "error.folder.name.empty";
    public static final String ERROR_INVALID_FOLDER_NAME = "error.invalid.folder.name";
    public static final String ERROR_FOLDER_NAME_EXISTS = "error.folder.name.exists";
    public static final String ERROR_FOLDER_IS_USED = "error.folder.is.used";
    public static final String ERROR_FOLDER_USED_IN_PIPELINES = "error.folder.used.pipelines";
    public static final String ERROR_FOLDER_USED_IN_FOLDERS = "error.folder.used.folders";
    public static final String ERROR_FOLDER_USED_IN_STORAGES = "error.folder.used.storages";
    public static final String ERROR_FOLDER_RECURSIVE_DEPENDENCY = "error.folder.recursive.deps";
    public static final String ERROR_PROJECT_FOLDER_NOT_FOUND = "folder.project.not.found";
    public static final String ERROR_FOLDER_TEMPLATE_NOT_FOUND = "error.folder.template.not.found";
    public static final String ERROR_TEMPLATE_FOLDER_NAME_IS_EMPTY = "error.template.folder.name.empty";
    public static final String ERROR_FOLDER_INVALID_TEMPLATE = "error.folder.template.invalid";
    public static final String ERROR_FOLDER_INVALID_ID = "error.invalid.folder.id";

    //Tools errors
    public static final String ERROR_TOOL_NOT_FOUND = "error.tool.not.found";
    public static final String ERROR_TOOL_ALREADY_EXIST = "error.tool.already.exists";
    public static final String ERROR_TOOL_ALREADY_EXIST_IN_REGISTRY = "error.tool.already.exists.in.registry";
    public static final String ERROR_NUMBER_OF_TOOLS_WITH_IMAGE_GREATER_THEN_ONE =
            "error.number.of.tools.with.image.greater.then.one";
    public static final String ERROR_REGISTRY_NOT_FOUND = "error.registry.not.found";
    public static final String ERROR_REGISTRY_ALREADY_EXISTS = "error.registry.already.exists";
    public static final String ERROR_TOOL_COPY_BETWEEN_REGISTRIES = "error.tool.copy.between.registries";
    public static final String ERROR_TOOL_IMAGE_UNAVAILABLE = "error.tool.image.unavailable";

    public static final String ERROR_REGISTRY_SCRIPT_TEMPLATE_UNAVAILABLE = "error.registry.script.unavailable";
    public static final String ERROR_REGISTRY_COULD_NOT_GET_MANIFEST = "error.registry.could.not.get.manifest";
    public static final String ERROR_TOOL_ICON_NOT_FOUND = "error.tool.icon.not.found";
    public static final String ERROR_TOOL_ICON_TOO_LARGE = "error.tool.icon.too.large";
    public static final String ERROR_TOOL_INVALID_IMAGE = "error.tool.invalid.image";
    public static final String ERROR_TOOL_VERSION_INVALID_SIZE = "error.tool.version.invalid.size";
    public static final String ERROR_TOOL_VERSION_DELETE_FAILED = "error.tool.version.delete.failed";
    public static final String ERROR_TOOL_DEFAULT_VERSION_NOT_FOUND = "error.tool.default.version.not.found";
    public static final String ERROR_TOOL_CLOUD_REGION_NOT_ALLOWED = "error.tool.cloud.region.not.allowed";

    public static final String ERROR_TOOL_SYMLINK_SOURCE_TOOL_ID_MISSING = "error.tool.symlink.source.tool.id.missing";
    public static final String ERROR_TOOL_SYMLINK_TARGET_GROUP_ID_MISSING =
            "error.tool.symlink.target.group.id.missing";
    public static final String ERROR_TOOL_SYMLINK_SOURCE_TOOL_NOT_FOUND = "error.tool.symlink.source.tool.not.found";
    public static final String ERROR_TOOL_SYMLINK_TARGET_GROUP_NOT_FOUND = "error.tool.symlink.target.group.not.found";
    public static final String ERROR_TOOL_SYMLINK_MODIFICATION_NOT_SUPPORTED =
            "error.tool.symlink.modification.not.supported";
    public static final String ERROR_TOOL_SYMLINK_TARGET_SYMLINK = "error.tool.symlink.target.symlink";

    // Registry messages
    public static final String DEBUG_DOCKER_REGISTRY_AUTO_ENABLE = "debug.docker.registry.auto.enable";
    public static final String DEBUG_DOCKER_REGISTRY_AUTO_ENABLE_SUCCESS = "debug.docker.registry.auto.enable.success";
    public static final String ERROR_DOCKER_REGISTRY_NO_EXTERNAL = "error.docker.registry.no.external";
    public static final String ERROR_DOCKER_REGISTRY_AUTHENTICATION_REQUIRED =
            "error.docker.registry.authentication.required";
    // Registry access
    public static final String ERROR_REGISTRY_IS_NOT_ALLOWED = "error.registry.not.allowed";
    public static final String ERROR_REGISTRY_ACTION_IS_NOT_ALLOWED = "error.registry.action.not.allowed";
    public static final String ERROR_REGISTRY_IMAGE_ACTION_IS_NOT_ALLOWED = "error.registry.image.action.not.allowed";

    // ToolGroup errors
    public static final String ERROR_TOOL_GROUP_ALREADY_EXIST = "error.tool.group.already.exists";
    public static final String ERROR_TOOL_GROUP_NOT_FOUND = "error.tool.group.not.found";
    public static final String ERROR_TOOL_GROUP_IS_NOT_PROVIDED = "error.tool.group.is.not.provided";
    public static final String ERROR_TOOL_GROUP_BY_NAME_NOT_FOUND = "error.tool.group.by.name.not.found";
    public static final String ERROR_PRIVATE_TOOL_GROUP_NOT_FOUND = "error.private.tool.group.not.found";
    public static final String ERROR_TOOL_GROUP_NOT_EMPTY = "error.tool.group.not.empty";

    //PipelineLauncher
    public static final String ERROR_INVALID_CMD_TEMPLATE = "error.invalid.cmd.template";

    //PipelineRunManager
    public static final String ERROR_INVALID_IMAGE_REPOSITORY = "error.invalid.image.repository";
    public static final String WARN_COMMIT_TIMEOUT_HAS_EXPIRED = "warn.commit.timeout.has.expired";
    public static final String ERROR_PIPELINE_RUN_FINISHED = "error.pipeline.run.finished";
    public static final String ERROR_PIPELINE_RUN_NOT_STOPPED = "error.pipeline.run.not.stopped";
    public static final String ERROR_INSTANCE_DISK_NOT_ENOUGH = "error.run.instance.disk.not.enough";
    public static final String ERROR_PIPELINE_RUN_NOT_RUNNING = "error.pipeline.run.not.running";
    public static final String ERROR_RUN_IS_FINAL_STATUS = "error.run.is.final.status";
    public static final String ERROR_INSTANCE_IMAGE_NOT_FOUND = "error.run.instance.image.not.found";
    public static final String ERROR_COMMIT_OPERATION_IS_FORBIDDEN = "error.run.commit.is.forbidden";
    public static final String ERROR_RUN_OPERATION_FORBIDDEN = "error.run.operation.forbidden";
    public static final String ERROR_RUN_REGION_RELAUNCH_FORBIDDEN = "error.run.region.relaunch.forbidden";
    public static final String ERROR_RUN_NEXT_REGION_NOT_FOUND = "error.run.next.region.not.found";
    public static final String ERROR_RUN_INSTANCE_TYPE_NOT_AVAILABLE_IN_REGIONS =
            "error.run.instance.type.not.available.in.regions";
    public static final String ERROR_RUN_PARAMETERS_CLOUD_DEPENDENT = "error.run.parameters.cloud.dependent";
    public static final String ERROR_RESTART_CLUSTER_FORBIDDEN = "error.restart.cluster.forbidden";
    public static final String ERROR_RESTART_WORKER_FORBIDDEN = "error.restart.worker.forbidden";
    public static final String ERROR_RUN_IS_NOT_CONFIGURED_FOR_RESTART = "error.restart.is.not.configured";
    public static final String ERROR_RESTART_RUN_FAILURE = "error.restart.run.failure";
    public static final String ERROR_RESTART_RUN_IN_REGION_FAILURE = "error.restart.run.in.region.failure";
    public static final String INFO_RESTART_RUN_SUCCESS = "info.restart.run.success";
    public static final String ERROR_RUN_START_FAILURE = "error.run.start.failure";

    //PipelineRun messages
    public static final String ERROR_WRONG_RUN_STATUS_UPDATE = "error.wrong.run.status.update";
    public static final String ERROR_RUN_PARAMETER_IS_REQUIRED = "error.run.parameter.required";
    public static final String ERROR_RUN_PIPELINES_NOT_FOUND = "error.run.pipelines.not.found";
    public static final String ERROR_RUN_PIPELINES_COMMIT_FAILED = "error.run.pipeline.commit.failed";
    public static final String ERROR_GET_CONTAINER_LAYERS_COUNT_FAILED = "error.container.layers.count.failed";
    public static final String ERROR_GET_CONTAINER_SIZE_FAILED = "error.container.size.failed";
    public static final String ERROR_LIMIT_NETWORK_BANDWIDTH_FAILED = "error.limit.network.bandwidth.failed";
    public static final String ERROR_CONTAINER_ID_FOR_RUN_NOT_FOUND = "error.container.id.for.run.not.found";
    public static final String INFO_EXECUTE_COMMIT_RUN_PIPELINES = "info.execute.ssh.run.pipeline.command";
    public static final String ERROR_RUN_PIPELINES_PAUSE_FAILED = "error.run.pipeline.pause.failed";
    public static final String ERROR_RUN_PIPELINES_RESUME_FAILED = "error.run.pipeline.resume.failed";
    public static final String ERROR_INSTANCE_NOT_FOUND = "error.instance.not.found";
    public static final String ERROR_INSTANCE_ID_NOT_FOUND = "error.instance.id.not.found";
    public static final String ERROR_POD_ID_NOT_FOUND = "error.pod.id.not.found";
    public static final String ERROR_DOCKER_IMAGE_NOT_FOUND = "error.docker.image.not.found";
    public static final String ERROR_PIPELINE_RUN_ID_NOT_FOUND = "error.pipeline.run.id.not.found";
    public static final String ERROR_ON_DEMAND_REQUIRED = "error.instance.on.demand.required";
    public static final String ERROR_RUN_CANNOT_BE_PAUSED = "error.run.cannot.be.paused";
    public static final String ERROR_RUN_CANNOT_BE_PAUSED_RESERVED_NODE =
            "error.run.cannot.be.paused.reserved.node";
    public static final String ERROR_CLUSTER_RUN_CANNOT_BE_COMMITTED = "error.cluster.run.cannot.be.committed";
    public static final String ERROR_INSTANCE_IP_NOT_FOUND = "error.instance.ip.not.found";
    public static final String ERROR_ACTUAL_CMD_NOT_FOUND = "error.actual.cmd.not.found";
    public static final String ERROR_PIPELINE_RUN_NOT_INITIALIZED = "error.pipeline.run.not.initialized";
    public static final String ERROR_RUN_PRETTY_URL_IN_USE = "error.pipeline.run.pretty.url.in.use";
    public static final String ERROR_RUN_PRETTY_NOT_FOUND = "error.pipeline.run.pretty.not.found";
    public static final String ERROR_EXCEED_MAX_RESTART_RUN_COUNT = "error.exceed.max.restart.run.count";
    public static final String ERROR_GET_NODE_STAT = "error.get.node.stat";
    public static final String ERROR_CMD_TEMPLATE_NOT_RESOLVED = "error.cmd.template.not.resolved";
    public static final String ERROR_RUN_TERMINATION_WRONG_STATUS = "error.run.termination.wrong.status";
    public static final String WARN_RESUME_RUN_FAILED = "warn.resume.run.failed";
    public static final String INFO_INSTANCE_STARTED = "info.instance.started";
    public static final String ERROR_RUN_DISK_ATTACHING_WRONG_STATUS = "error.run.disk.attaching.wrong.status";
    public static final String ERROR_RUN_DISK_ATTACHING_MISSING_NODE_ID = "error.run.disk.attaching.missing.node.id";
    public static final String ERROR_RUN_DISK_SIZE_NOT_FOUND = "error.run.disk.size.not.found";
    public static final String ERROR_BAD_STATS_FILE_ENCODING = "error.run.stats.file.bad.encoding";
    public static final String ERROR_UNSUPPORTED_STATS_FILE_TYPE = "error.run.stats.file.unsupported.type";
    public static final String ERROR_STATS_FILE_XLS_CONVERSION = "error.run.stats.file.xls";
    public static final String ERROR_STATS_EMPTY_XLS_TEMPLATE_PATH = "error.run.stats.xls.template.empty.path";
    public static final String ERROR_RUN_CLOUD_REGION_NOT_ALLOWED = "error.run.cloud.region.not.allowed";
    public static final String INFO_LOG_PAUSE_COMPLETED = "info.log.pause.completed";
    public static final String ERROR_STOP_START_INSTANCE_TERMINATED = "error.stop.start.instance.reason.terminated";
    public static final String WARN_INSTANCE_STOPPING = "warn.instance.stopping";
    public static final String INFO_ATTEMPT_START_INSTANCE = "info.attempt.start.instance";
    public static final String WARN_FAIL_START_INSTANCE = "warn.fail.start.instance";
    public static final String ERROR_RUN_ALLOWED_SID_NOT_FOUND = "error.run.allowed.sid.not.found";
    public static final String ERROR_RUN_AS_PIPELINES_NOT_ALLOWED = "error.run.as.pipelines.not.allowed";
    public static final String ERROR_RUN_AS_PIPELINE_NOT_ALLOWED = "error.run.as.pipeline.not.allowed";
    public static final String ERROR_RUN_AS_TOOLS_NOT_ALLOWED = "error.run.as.tools.not.allowed";
    public static final String ERROR_RUN_AS_TOOL_NOT_ALLOWED = "error.run.as.tool.not.allowed";
    public static final String ERROR_RUN_ALLOWED_SID_NAME_NOT_FOUND = "error.run.allowed.sid.name.not.found";
    public static final String ERROR_RUN_SIDS_NOT_ALLOWED_FOR_CONFIGURATION =
            "error.run.sids.not.allowed.for.configuration";
    public static final String ERROR_RUN_SIDS_UPDATE_NOT_ALLOWED_FOR_CONFIGURATION =
            "error.run.sids.update.not.allowed.for.configuration";
    public static final String ERROR_IMAGE_NOT_FOUND_FOR_VERSIONED_STORAGE =
            "error.image.not.found.for.versioned.storage";
    public static final String ERROR_ARCHIVE_RUN_METADATA_NOT_FOUND = "error.archive.run.metadata.not.found";
    public static final String ERROR_ARCHIVE_RUN_METADATA_NOT_NUMERIC = "error.archive.run.metadata.not.numeric";
    public static final String ERROR_MAX_PAGE_SIZE_EXCEEDED = "error.max.page.size.exceeded";
    public static final String ERROR_ENGINE_RUN_TASK_SETTING_NOT_FOUND = "error.engine.run.task.setting.not.found";

    //Run schedule
    public static final String CRON_EXPRESSION_IS_NOT_PROVIDED = "cron.expression.is.not.provided";
    public static final String CRON_EXPRESSION_IS_NOT_VALID = "cron.expression.is.not.valid";
    public static final String CRON_EXPRESSION_ALREADY_EXISTS = "cron.expression.already.exists";
    public static final String CRON_EXPRESSION_IDENTICAL = "cron.expression.identical";
    public static final String SCHEDULE_ACTION_IS_NOT_PROVIDED = "schedule.action.is.not.provided";
    public static final String SCHEDULE_ACTION_IS_NOT_ALLOWED = "schedule.action.is.not.allowed";
    public static final String SCHEDULE_ID_IS_NOT_PROVIDED = "schedule.id.is.not.provided";
    public static final String ERROR_RUN_SCHEDULE_NOT_FOUND = "error.run.schedule.not.found";
    public static final String ERROR_TIME_ZONE_IS_NOT_PROVIDED = "error.time.zone.is.not.provided";
    public static final String ERROR_SCHEDULABLE_ID_NOT_CORRESPONDING = "error.schedulable.id.not.corresponding";

    // PodMonitor messages
    public static final String DEBUG_MONITOR_CHECK_RUNNING = "debug.monitor.check.running";
    public static final String DEBUG_MONITOR_CHECK_FINISHED = "debug.monitor.check.finished";
    public static final String INFO_MONITOR_KILL_TASK = "info.monitor.kill.task";
    public static final String ERROR_POD_RELEASE_TASK = "error.pod.release.task";
    public static final String ERROR_RESTART_STATE_REASONS_NOT_FOUND = "error.instance.restart.state.reasons.not.found";
    public static final String ERROR_SAVE_RUN_METRICS = "error.save.run.metrics";

    // ResourceMonitoringManager messages
    public static final String INFO_RUN_IDLE_NOTIFY = "info.run.idle.notify";
    public static final String INFO_RUN_IDLE_ACTION = "info.run.idle.action";
    public static final String DEBUG_RUN_METRICS_RECEIVED = "debug.run.metrics.received";
    public static final String DEBUG_RUN_METRICS_REQUEST = "debug.run.metrics.request";
    public static final String DEBUG_RUN_IDLE_SKIP_CHECK = "debug.run.idle.skip.check";
    public static final String DEBUG_RUN_NOT_IDLED = "debug.run.not.idled";
    public static final String DEBUG_RUN_HAS_NOT_NODE_NAME = "debug.run.has.not.node.name";
    public static final String DEBUG_MEMORY_METRICS = "debug.memory.metrics.received";
    public static final String INFO_RUN_HIGH_NETWORK_CONSUMPTION_NOTIFY = "info.run.high.network.consumption.notify";
    public static final String INFO_RUN_HIGH_NETWORK_CONSUMPTION_ACTION = "info.run.high.network.consumption.action";
    public static final String DEBUG_NETWORK_RUN_METRICS_RECEIVED = "debug.network.run.metrics.received";
    public static final String DEBUG_RUN_NOT_NETWORK_CONSUMING = "debug.run.not.network.consuming";
    public static final String DEBUG_RUN_NOT_NETWORK_CONSUMING_DISABLED = "debug.run.network.consuming.disabled";

    // Kubernetes messages
    public static final String ERROR_NODE_NOT_FOUND = "error.node.not.found";
    public static final String ERROR_NODE_IS_PROTECTED = "error.node.is.protected";
    public static final String ERROR_KUBE_TOKEN_NOT_FOUND = "error.kube.token.not.found";
    public static final String ERROR_KUBE_MASTER_IP_NOT_FOUND = "error.kube.master.ip.not.found";
    public static final String ERROR_KUBE_SERVICE_IP_UNDEFINED = "error.kube.service.ip.undefined";
    public static final String ERROR_KUBE_SERVICE_PORT_UNDEFINED = "error.kube.service.port.undefined";
    public static final String ERROR_NODE_DOWN_TIMEOUT = "error.kube.node.down.timeout";
    public static final String LOG_WAS_TRUNCATED = "log.truncated";
    public static final String ERROR_KUBE_SERVICE_CREATE = "error.kube.service.create";
    public static final String ERROR_KUBE_ENDPOINTS_CREATE = "error.kube.endpoints.create";
    public static final String ERROR_KUBE_POD_NOT_FOUND = "error.kube.pod.not.found";
    public static final String ERROR_KUBE_DEPLOYMENT_REFRESH_FAILED = "error.kube.deployment.refresh.failed";
    public static final String ERROR_KUBE_NAMESPACE_NOT_SPECIFIED = "error.kube.namespace.not.specified";

    // Data storage messages
    public static final String ERROR_DATASTORAGE_NOT_FOUND = "error.datastorage.not.found";
    public static final String ERROR_DATASTORAGE_NOT_FOUND_BY_NAME = "error.datastorage.not.found.by.name";
    public static final String ERROR_DATASTORAGE_ALREADY_EXIST = "error.datastorage.already.exist";
    public static final String ERROR_DATASTORAGE_NAME_IS_EMPTY = "error.datastorage.name.is.empty";
    public static final String ERROR_DATASTORAGE_NOT_SUPPORTED = "error.datastorage.not.supported";
    public static final String ERROR_DATASTORAGE_PATH_IS_EMPTY = "error.datastorage.path.is.empty";
    public static final String ERROR_DATASTORAGE_ACCESS_POINT_ARN_INVALID =
            "error.datastorage.access.point.arn.invalid";
    public static final String ERROR_DATASTORAGE_RULE_NOT_FOUND = "error.datastorage.rule.not.found";
    public static final String ERROR_DATASTORAGE_RULE_STS_OR_LTS_REQUIRED =
            "error.datastorage.rule.sts.or.lts.required";
    public static final String ERROR_DATASTORAGE_ILLEGAL_DURATION =
            "error.datastorage.rule.illegal.duration";
    public static final String ERROR_DATASTORAGE_ILLEGAL_DURATION_COMBINATION =
            "error.datastorage.rule.illegal.duration.combination";
    public static final String ERROR_INVALID_CREDENTIALS_REQUEST = "error.datastorage.invalid.request";
    public static final String ERROR_DATASTORAGE_VERSIONING_REQUIRED = "error.datastorage.versioning.required";
    public static final String ERROR_DATASTORAGE_CREATE_FAILED = "error.datastorage.create.failed";
    public static final String ERROR_DATASTORAGE_DELETE_FAILED = "error.datastorage.delete.failed";
    public static final String ERROR_DATASTORAGE_HAS_SUBFOLDER_STORAGES =
            "error.datastorage.has.subfolder.storages";
    public static final String ERROR_DATASTORAGE_TYPE_NOT_SPECIFIED = "error.datastorage.type.not.specified";
    public static final String ERROR_DATASTORAGE_FORBIDDEN_MOUNT_POINT = "error.datastorage.forbidden.mount.point";
    public static final String ERROR_DATASTORAGE_IS_NOT_SHARED = "error.datastorage.is.not.shared";
    public static final String ERROR_SHARED_ROOT_URL_IS_NOT_SET = "error.shared.root.url.is.not.set";
    public static final String ERROR_DATASTORAGE_USED_AS_DEFAULT = "error.datastorage.is.used.default";
    public static final String ERROR_DATASTORAGE_FILE_TAG_NOT_EXIST = "error.datastorage.file.tag.not.exist";
    public static final String ERROR_DATASTORAGE_TAG_UPDATE_FAILED = "error.datastorage.tag.update.failed";
    public static final String ERROR_DATASTORAGE_PATH_NOT_FOUND = "error.datastorage.path.not.found";
    public static final String ERROR_DATASTORAGE_PATH_ALREADY_EXISTS = "error.datastorage.path.already.exists";
    public static final String ERROR_DATASTORAGE_FOLDER_CREATE_FAILED = "error.datastorage.folder.create.failed";
    public static final String ERROR_DATASTORAGE_BLOB_DELETE_FAILED = "error.datastorage.blob.delete.failed";
    public static final String ERROR_DATASTORAGE_BLOB_DOWNLOAD_FAILED = "error.datastorage.blob.download.failed";
    public static final String ERROR_DATASTORAGE_BLOB_UPLOAD_FAILED = "error.datastorage.blob.upload.failed";
    public static final String ERROR_DATASTORAGE_BLOB_COPY_FAILED = "error.datastorage.blob.copy.failed";
    public static final String ERROR_DATASTORAGE_PATH_INVALID_SCHEMA = "error.datastorage.path.invalid.schema";
    public static final String ERROR_DATASTORAGE_PATH_PROCESSING = "error.datastorage.path.processing.error";
    public static final String ERROR_DATASTORAGE_GET_CONTENT_FAILED = "error.datastorage.get.content.failed";
    public static final String ERROR_AZURE_STORAGE_CREDENTIAL_INVALID = "error.azure.storage.credentials.invalid";
    public static final String ERROR_SENSITIVE_DATASTORAGE_OPERATION =
        "error.sensitive.datastorage.forbidden.operation";
    public static final String ERROR_SENSITIVE_REQUEST_WRONG_CONTEXT =
            "error.sensitive.request.wrong.context";
    public static final String ERROR_SENSITIVE_WRITE_FORBIDDEN = "error.sensitive.datastorage.write.forbidden";
    public static final String ERROR_SENSITIVE_RUN_NOT_ALLOWED_FOR_TOOL = "error.sensitive.tool.forbidden";
    public static final String ERROR_SHARED_STORAGE_IS_NOT_CONFIGURED = "error.share.storage.not.configured";
    public static final String ERROR_DATASTORAGES_TYPES_NOT_SAME = "error.datastorages.types.not.same";
    public static final String ERROR_DATASTORAGES_NOT_FOUND = "error.datastorages.not.found";
    public static final String ERROR_DATASTORAGE_CONVERT_TARGET_TYPE_INVALID =
            "error.datastorage.convert.target.type.invalid";
    public static final String ERROR_DATASTORAGE_CONVERT_SOURCE_TYPE_INVALID =
            "error.datastorage.convert.source.type.invalid";
    public static final String ERROR_DATASTORAGE_CONVERT_FAILED = "error.datastorage.convert.failed";
    public static final String ERROR_DATASTORAGE_DAV_MOUNT_ILLEGAL_TIME = "error.datastorage.dav.mount.illegal.time";
    public static final String ERROR_DATASTORAGE_DAV_MOUNT_QUOTA_EXCEEDED =
            "error.datastorage.dav.mount.quota.exceeded";
    public static final String ERROR_DATASTORAGE_DAV_MOUNT_ALREADY_MOUNTED =
            "error.datastorage.dav.mount.already.mounted";
    public static final String INFO_DATASTORAGE_DAV_MOUNT_REQUEST = "info.datastorage.dav.mount.request";
    public static final String INFO_DATASTORAGE_DAV_MOUNT_REQUEST_ALLOWED =
            "info.datastorage.dav.mount.request.allowed";
    public static final String INFO_DATASTORAGE_DAV_MOUNT_REQUEST_CALLED_OFF =
            "info.datastorage.dav.mount.request.called.off";

    public static final String ERROR_DATASTORAGE_NEW_LINKING_MASKS_ILLEGAL_STATE =
            "error.datastorage.new.linking.masks.illegal.state";
    public static final String ERROR_DATASTORAGE_MIRROR_ILLEGAL_TYPE = "error.datastorage.new.mirror.type.mismatch";
    public static final String ERROR_DATASTORAGE_MIRROR_DELETION = "error.datastorage.mirror.deletion";

    // NFS
    public static final String ERROR_DATASTORAGE_NFS_MOUNT = "error.datastorage.nfs.mount";
    public static final String ERROR_DATASTORAGE_NFS_MOUNT_2 = "error.datastorage.nfs.mount.2";
    public static final String ERROR_DATASTORAGE_NFS_MOUNT_DIRECTORY_NOT_CREATED =
        "error.datastorage.nfs.mount.dir.not.created";
    public static final String ERROR_DATASTORAGE_NFS_UNMOUNT_ERROR_2 = "error.datastorage.nfs.unmount.2";
    public static final String ERROR_DATASTORAGE_NFS_CREATE_FOLDER = "error.datastorage.nfs.create.folder";
    public static final String ERROR_DATASTORAGE_NFS_CREATE_FILE = "error.datastorage.nfs.create.file";
    public static final String ERROR_DATASTORAGE_NFS_DELETE_DIRECTORY = "error.datastorage.nfs.delete.directory";

    public static final String ERROR_DATASTORAGE_NFS_PATH_NOT_FOUND = "error.datastorage.nfs.path.not.found";
    public static final String ERROR_DATASTORAGE_CANNOT_CREATE_FILE = "error.datastorage.cannot.set.file.permission";

    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_NOT_FOUND =
            "error.datastorage.lifecycle.rule.not.found";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_CANNOT_DEFINE_DAYS_TO_PROLONG =
            "error.datastorage.lifecycle.rule.cant.define.days.to.prolong";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_WRONG_DAYS_TO_PROLONG =
            "error.datastorage.lifecycle.rule.wrong.days.to.prolong";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_CANT_BE_PROLONGED =
        "error.datastorage.lifecycle.rule.cant.be.prolonged";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_WAS_PROLONGED_BEFORE =
            "error.datastorage.lifecycle.rule.was.prolong.before";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_DATASTORAGE_ID_NOT_SPECIFIED =
            "error.datastorage.lifecycle.rule.datastorage.id.not.specified";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_ROOT_PATH_NOT_SPECIFIED =
            "error.datastorage.lifecycle.root.path.not.specified";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_PATH_IS_NOT_ABSOLUTE =
            "error.datastorage.lifecycle.path.is.not.absolute";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_TRANSITIONS_NOT_SPECIFIED =
            "error.datastorage.lifecycle.transitions.not.specified";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_WRONG_NOTIFY_BEFORE_DAYS =
            "error.datastorage.lifecycle.wrong.notify.before.days";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_TRANSITION_METHOD_NOT_SPECIFIED =
            "error.datastorage.lifecycle.transition.method.not.specified";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_ALREADY_EXISTS =
            "error.datastorage.lifecycle.rule.already.exists";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_ASSIGNED_TO_ANOTHER_DATASTORAGE =
            "error.datastorage.lifecycle.rule.assigned.to.another.datastorage";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_ID_IS_NOT_SPECIFIED =
            "error.datastorage.lifecycle.rule.id.not.specified";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_PATH_NOT_MATCH_GLOB =
            "error.datastorage.lifecycle.rule.path.doesnt.match.glob";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_PATH_NOT_PROVIDED =
            "error.datastorage.lifecycle.rule.path.not.provided";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_EXECUTION_NOT_FOUND =
            "error.datastorage.lifecycle.rule.execution.not.found";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_EXECUTION_NOT_MATCH =
            "error.datastorage.lifecycle.rule.execution.not.match";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_CANNOT_PARSE_NOTIFICATION =
            "error.datastorage.lifecycle.rule.cant.parse.notification";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_ENABLE_FLAG_NOT_PROVIDED =
            "error.datastorage.lifecycle.rule.provide.enable.flag";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_TRANSITION_CRITERION_VALUE_NOT_PROVIDED =
            "error.datastorage.lifecycle.rule.transition.criterion.value.is.not.provided";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_ONE_BY_ONE_WRONG_CRITERION =
            "error.datastorage.lifecycle.rule.one.by.one.has.default.criterion";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_ONE_BY_ONE_NOTIFICATION_ENABLED =
            "error.datastorage.lifecycle.rule.one.by.one.notification.enabled";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RESTORE_PATH_IS_NOT_SPECIFIED =
            "error.datastorage.lifecycle.restore.path.not.specified";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RESTORE_CANNOT_BE_DONE =
            "error.datastorage.lifecycle.restore.cannot.be.done";
    public static final String DEBUG_DATASTORAGE_LIFECYCLE_EXISTING_RESTORE =
            "debug.datastorage.lifecycle.existing.restore";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_PATH_ALREADY_RESTORED =
            "error.datastorage.lifecycle.path.already.restored";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_CANNOT_FIND_RESTORE =
            "error.datastorage.lifecycle.restore.action.not.found";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RESTORE_IN_FINAL_STATUS =
            "error.datastorage.lifecycle.restore.in.final.status";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RESTORE_NOTIFICATION_CONFIGURED_INCORRECTLY =
            "error.datastorage.lifecycle.restore.rule.cant.parse.notification";
    public static final String ERROR_DATASTORAGE_LIFECYCLE_RULE_NOTIFICATION_RECIPIENTS_NOT_PROVIDED =
            "error.datastorage.lifecycle.rule.notification.recipients.not.provided";
    public static final String ERROR_DATASTORAGE_INTELLIGENT_TIERING_ARCHIVE_ACCESS =
            "error.datastorage.intelligent.tiering.archive.access";
    public static final String ERROR_DATASTORAGE_ARCHIVE_ACCESS =  "error.datastorage.archive.access";
    public static final String ERROR_DATASTORAGE_PATH_PERMISSIONS_NOT_ALLOWED =
            "error.datastorage.path.permissions.not.allowed";

    // Git messages
    public static final String ERROR_REPOSITORY_FILE_WAS_UPDATED = "error.repository.file.was.updated";
    public static final String ERROR_REPOSITORY_WAS_UPDATED = "error.repository.was.updated";
    public static final String ERROR_REPOSITORY_FOLDER_NOT_FOUND = "error.repository.folder.not.found";
    public static final String ERROR_REPOSITORY_FOLDER_ALREADY_EXISTS =
            "error.repository.folder.already.exists";
    public static final String ERROR_REPOSITORY_FILE_ALREADY_EXISTS = "error.repository.file.already.exists";
    public static final String ERROR_REPOSITORY_ROOT_FOLDER_CANNOT_BE_REMOVED =
            "error.repository.root.folder.cannot.be.removed";
    public static final String ERROR_REPOSITORY_FOLDER_CANNOT_BE_REMOVED =
            "error.repository.folder.cannot.be.removed";
    public static final String ERROR_INVALID_PIPELINE_FILE_NAME = "error.pipeline.file.name.invalid";
    public static final String ERROR_REPOSITORY_INDEXING_DISABLED = "error.repository.indexing.disabled";
    public static final String ERROR_REPOSITORY_PATH_PARSE = "error.repository.path.parse";
    public static final String ERROR_REPOSITORY_BRANCH_NOT_FOUND = "error.repository.branch.not.found";
    public static final String ERROR_REPOSITORY_CREATION_NOT_SUPPORTED = "error.repository.creation.not.supported";
    public static final String ERROR_REPOSITORY_TOKEN_NOT_FOUND = "error.repository.token.not.found";

    // Instance offers expiration check messages
    public static final String DEBUG_INSTANCE_OFFERS_EXPIRATION_CHECK_RUNNING =
            "instance.offers.expiration.check.running";
    public static final String DEBUG_INSTANCE_OFFERS_EXPIRATION_CHECK_DONE =
        "instance.offers.expiration.check.done";
    public static final String INFO_INSTANCE_OFFERS_EXPIRED = "instance.offers.expired";
    public static final String DEBUG_INSTANCE_OFFERS_UPDATE_STARTED = "instance.offers.update.started";
    public static final String DEBUG_INSTANCE_OFFERS_UPDATE_FINISHED = "instance.offers.update.finished";
    public static final String INFO_INSTANCE_OFFERS_UPDATED = "instance.offers.updated";
    public static final String SETTING_IS_NOT_PROVIDED = "setting.is.not.provided";
    public static final String ERROR_INSTANCE_TYPE_IS_NOT_ALLOWED = "instance.type.not.allowed";
    public static final String ERROR_GPU_INSTANCE_NOT_ALLOWED_FOR_CPU_RUN =
            "error.gpu.instance.not.allowed.for.cpu.run";
    public static final String ERROR_PRICE_TYPE_IS_NOT_ALLOWED = "price.type.not.allowed";
    public static final String ERROR_INSTANCE_DISK_IS_INVALID = "instance.disk.invalid";
    public static final String ERROR_FALLBACK_INSTANCE_TYPES_EXCEEDS_LIMIT =
            "fallback.instance.types.exceed.limit";

    // Cloud
    public static final String CLOUD_BUCKET_ALREADY_EXISTS = "cloud.bucket.already.exists";
    public static final String ERROR_SCALING_LOCAL_CLUSTER = "cluster.local.scaling.error";
    public static final String ERROR_DNS_LOCAL_CLUSTER = "cluster.local.dns.error";

    // Users
    public static final String ERROR_USER_ID_NOT_FOUND = "user.id.not.found";
    public static final String ERROR_USER_LIST_EMPTY = "user.list.is.empty";
    public static final String ERROR_ROLE_ID_NOT_FOUND = "role.id.not.found";
    public static final String ERROR_ROLE_NAME_NOT_FOUND = "role.name.not.found";
    public static final String USER_PREFIX_IS_REQUIRED = "user.prefix.required";
    public static final String ERROR_USER_NAME_NOT_FOUND = "user.name.not.found";
    public static final String ERROR_USER_NAME_REQUIRED = "user.name.required";
    public static final String ERROR_USER_NAME_EXISTS = "user.name.exists";
    public static final String ERROR_ROLE_NAME_REQUIRED = "role.name.is.required";
    public static final String ERROR_ROLE_NAME_EXISTS = "role.name.exists";
    public static final String USER_GROUP_IS_REQUIRED = "user.group.is.required";
    public static final String ERROR_MUTABLE_ACL_RETURN = "error.mutable.acl.return";
    public static final String ERROR_NO_GROUP_WAS_FOUND = "error.no.group.was.found";
    public static final String ERROR_GROUP_STATUS_EXISTS = "group.status.exists";
    public static final String INFO_ASSIGN_ROLE = "info.assign.role";
    public static final String INFO_UNASSIGN_ROLE = "info.unassign.role";
    public static final String INFO_CREATE_USER = "info.create.user";
    public static final String INFO_DELETE_USER = "info.delete.user";
    public static final String INFO_UPDATE_USER_ROLES = "info.update.user.roles";
    public static final String INFO_UPDATE_USER_DATASTORAGE = "info.update.user.datastorage";
    public static final String INFO_UPDATE_USER_BLOCK_STATUS= "info.update.user.block.status";
    public static final String INFO_UPDATE_USER_SAML_INFO = "info.update.user.saml.info";
    public static final String ERROR_DEFAULT_STORAGE_CREATION = "user.storage.home.auto.fails";
    public static final String DEFAULT_STORAGE_CREATION_CORRESPONDING_EXISTS = "user.storage.home.auto.exists";
    public static final String ERROR_SELF_IMPERSONATION_NOT_ALLOWED = "impersonation.self.not.allowed";
    public static final String ERROR_IMPERSONATION_EMPTY_USER = "impersonation.validation.empty.user";
    public static final String INFO_DEFAULT_USER_DOCKER_GROUP_CREATE = "info.user.docker.group.create";
    public static final String WARN_DEFAULT_USER_DOCKER_GROUP_CREATE = "warn.user.docker.group.create";

    // Security
    public static final String ERROR_PERMISSION_PARAM_REQUIRED = "permission.param.is.required";
    public static final String UNSUPPORTED_SECURITY_CLASS = "unsupported.security.class";
    public static final String ERROR_USER_PERMISSIONS_CLASS_NOT_SUPPORTED =
            "error.user.permissions.class.not.supported";
    public static final String ERROR_PERMISSION_IS_NOT_GRANTED = "error.permission.is.not.granted";
    public static final String ERROR_ENTITY_IS_LOCKED = "error.entity.is.locked";
    public static final String ERROR_USER_NOT_AUTHORIZED = "error.user.not.authorized";
    public static final String ERROR_USER_NOT_REGISTERED_EXPLICITLY = "user.not.registered.explicitly";
    public static final String ERROR_USER_NOT_REGISTERED_GROUP_EXPLICITLY = "user.not.registered.group.explicitly";

    // Metadata
    public static final String ERROR_METADATA_NOT_FOUND = "error.metadata.not.found";
    public static final String ERROR_INVALID_METADATA_ENTITY_ID = "error.invalid.metadata.entity.id";
    public static final String ERROR_INVALID_METADATA_ENTITY_CLASS = "error.invalid.metadata.entity.class";
    public static final String ERROR_INVALID_METADATA = "error.invalid.metadata";
    public static final String ERROR_METADATA_CLASS_NAME_IS_EMPTY = "error.metadata.class.name.empty";
    public static final String ERROR_INVALID_METADATA_ENTITY_CLASS_ID = "error.invalid.metadata.entity.class.id";
    public static final String ERROR_METADATA_ENTITY_CLASS_NOT_FOUND = "error.metadata.entity.class.not.found";
    public static final String ERROR_METADATA_ENTITY_NOT_FOUND = "error.metadata.entity.not.found";
    public static final String ERROR_METADATA_ENTITY_ALREADY_EXIST = "error.metadata.entity.already.exists";
    public static final String ERROR_METADATA_UPDATE_KEY_NOT_FOUND = "error.metadata.update.key.not.found";
    public static final String ERROR_INVALID_METADATA_FILTER = "error.invalid.metadata.filter";
    public static final String ERROR_METADATA_UPLOAD_CHANGED_TYPE = "error.metadata.upload.changed.type";
    public static final String ERROR_METADATA_ENTITIES_NOT_FOUND = "error.metadata.entities.not.found";
    public static final String ERROR_METADATA_ENTITY_WRITING_BAD_ENCODING =
            "error.metadata.entity.writing.bad.encoding";
    public static final String ERROR_METADATA_ENTITY_WRITING_UNSUPPORTED_FORMAT =
            "error.metadata.entity.writing.unsupported.format";
    public static final String ERROR_METADATA_ENTITY_CLASS_NOT_FOUND_IN_FOLDER =
            "error.metadata.entity.class.not.found.in.folder";
    public static final String ERROR_ENTITY_FOR_METADATA_NOT_FOUND = "error.entity.for.metadata.not.found";
    public static final String ERROR_ENTITY_FOR_METADATA_NOT_SPECIFIED = "error.entity.for.metadata.not.specified";
    public static final String ERROR_KEY_FOR_METADATA_UNIQUE_VALUES_REQUEST_NOT_SPECIFIED =
        "error.key.for.metadata.unique.values.not.specified";

    //Paging
    public static final String ERROR_PAGE_INDEX = "error.page.index";
    public static final String ERROR_PAGE_SIZE = "error.page.size";
    public static final String ERROR_INVALID_PAGE_INDEX_OR_SIZE = "error.invalid.page.index.size";
    public static final String ERROR_PAGINATION_IS_NOT_PROVIDED = "error.pagination.is.not.provided";

    //Entities
    public static final String ERROR_CLASS_NOT_SUPPORTED = "error.class.not.supported";
    public static final String ERROR_ENTITY_NOT_FOUND = "error.entity.not.found";
    public static final String ERROR_INVALID_ENTITY_CLASS = "error.invalid.entity.class";

    //System notifications
    public static final String ERROR_NOTIFICATION_NOT_FOUND = "error.notification.not.found";
    public static final String ERROR_NOTIFICATION_ID_REQUIRED = "error.notification.id.required";
    public static final String ERROR_NOTIFICATION_TITLE_REQUIRED = "error.notification.title.required";
    public static final String INFO_NOTIFICATION_SUBMITTED = "info.notification.submitted";

    //Pipeline notification
    public static final String ERROR_NOTIFICATION_SETTINGS_NOT_FOUND = "error.notification.settings.not.found";
    public static final String INFO_NOTIFICATION_TEMPLATE_NOT_CONFIGURED = "info.notification.template.not.configured";
    public static final String INFO_RUN_STATUS_NOT_CONFIGURED_FOR_NOTIFICATION =
            "info.run.status.not.configured.for.notification";
    public static final String ERROR_TEMPLATE_ID_SHOULD_BE_EQUAL_TO_TYPE = "error.template.id.should.be.equal.to.type";
    public static final String ERROR_NOTIFICATION_SUBJECT_NOT_SPECIFIED = "error.notification.subject.not.specified";
    public static final String ERROR_NOTIFICATION_BODY_NOT_SPECIFIED = "error.notification.body.not.specified";
    public static final String ERROR_NOTIFICATION_RECEIVER_NOT_SPECIFIED = "error.notification.receiver.not.specified";

    //Contextual notifications
    public static final String ERROR_CONTEXTUAL_NOTIFICATION_TYPE_MISSING =
            "error.contextual.notification.type.missing";
    public static final String ERROR_CONTEXTUAL_NOTIFICATION_TRIGGER_ID_MISSING =
            "error.contextual.notification.trigger.id.missing";
    public static final String ERROR_CONTEXTUAL_NOTIFICATION_RECIPIENTS_MISSING =
            "error.contextual.notification.recipients.missing";
    public static final String ERROR_CONTEXTUAL_NOTIFICATION_GLOBAL_TEMPLATE_NOT_FOUND =
            "error.contextual.notification.global.template.not.found";
    public static final String ERROR_CONTEXTUAL_NOTIFICATION_SUBJECT_MISSING =
            "error.contextual.notification.subject.missing";
    public static final String ERROR_CONTEXTUAL_NOTIFICATION_BODY_MISSING =
            "error.contextual.notification.body.missing";

    //Parameters mapping
    public static final String ERROR_PARAMETER_MISSING_REFERENCE = "error.parameter.missing.reference";
    public static final String ERROR_PARAMETER_MISSING_VALUE = "error.parameter.missing.value";
    public static final String ERROR_PARAMETER_NON_REFERENCE_TYPE = "error.parameter.non.reference.type";
    public static final String ERROR_PARAMETER_NON_SCALAR_TYPE = "error.parameter.non.scalar.type";
    public static final String ERROR_PARAMETER_INVALID_ARRAY = "error.parameter.invalid.array";
    public static final String ERROR_EXPRESSION_INVALID_FORMAT = "error.expression.invalid.format";

    // ToolScan messages
    public static final String ERROR_TOOL_SCAN_FAILED = "error.tool.scan.failed";
    public static final String ERROR_UPDATE_TOOL_VERSION_FAILED = "error.update.tool.version.failed";
    public static final String INFO_TOOL_SCAN_REGISTRY_STARTED = "info.tool.scan.registry.started";
    public static final String INFO_TOOL_SCAN_SCHEDULED_STARTED = "info.tool.scan.scheduled.started";
    public static final String INFO_TOOL_SCAN_SCHEDULED_DONE = "info.tool.scan.scheduled.done";
    public static final String INFO_TOOL_FORCE_SCAN_STARTED = "info.tool.scan.force.started";
    public static final String ERROR_TOOL_SCAN_DISABLED = "error.tool.scan.disabled";
    public static final String ERROR_TOOL_SECURITY_POLICY_VIOLATION = "error.tool.security.policy.violation";
    public static final String INFO_TOOL_SCAN_ALREADY_SCANNED = "info.tool.scan.already.scanned";
    public static final String INFO_TOOL_SCAN_NEW_LAYERS = "info.tool.scan.new.layers";


    //Issues
    public static final String ERROR_ISSUE_NOT_FOUND = "error.issue.not.found";
    public static final String ERROR_INVALID_ISSUE_PARAMETERS = "error.invalid.issue.parameters";
    public static final String ERROR_INVALID_ISSUE_NAME = "error.invalid.issue.name";
    public static final String ERROR_INVALID_ISSUE_STATUS = "error.invalid.issue.status";
    public static final String ERROR_INVALID_ISSUE_ENTITY_PARAMETERS = "error.invalid.issue.entity.parameters";
    public static final String ERROR_INVALID_ISSUE_ENTITY_ID = "error.invalid.issue.entity.id";
    public static final String ERROR_INVALID_ISSUE_ENTITY_CLASS = "error.invalid.issue.entity.class";
    public static final String ERROR_INVALID_ISSUE_TEXT = "error.invalid.issue.text";
    public static final String ERROR_ISSUE_STATUS_IS_CLOSED = "error.issue.status.is.closed";
    public static final String ERROR_COMMENT_NOT_FOUND = "error.comment.not.found";
    public static final String ERROR_INVALID_COMMENT_TEXT = "error.invalid.comment.text";
    public static final String ERROR_WRONG_ISSUE_ID_OR_COMMENT_ID = "error.wrong.issue.id.or.comment.id";

    // Attachments
    public static final String ERROR_ATTACHMENT_NOT_FOUND = "error.attachment.not.found";
    public static final String ERROR_ATTACHMENT_SYSTEM_DATA_STORAGE_NOT_CONFIGURED =
        "error.attachment.system.data.storage.not.configured";

    // Run Logs Storage
    public static final String WARN_RUN_LOG_STORAGE_NOT_CONFIGURED = "warn.run.log.storage.not.configured";
    public static final String ERROR_RUN_LOG_MIGRATION_FAILED = "error.run.log.migration.failed";
    public static final String INFO_RUN_LOG_MIGRATED = "info.run.log.migrated";
    public static final String WARN_RUN_LOG_MIGRATED = "warn.run.log.already.migrated";

    //Preferences
    public static final String ERROR_PREFERENCE_NAME_NOT_SPECIFIED = "error.preference.name.not.specified";
    public static final String ERROR_PREFERENCE_TYPE_NOT_SPECIFIED = "error.preference.type.not.specified";
    public static final String ERROR_PREFERENCE_WITH_NAME_NOT_FOUND = "error.preference.with.name.not.found";
    public static final String ERROR_PREFERENCE_WITH_NAME_HAS_DIFFERENT_TYPE =
            "error.preference.with.name.has.different.type";
    public static final String INFO_PREFERENCE_UPDATED_WITH_ADDITIONAL_TASKS =
        "info.preference.update.with.additional.tasks";

    public static final String ERROR_PREFERENCE_VALUE_INVALID = "error.preference.value.invalid";
    public static final String ERROR_PREFERENCE_REQUIREMENTS_NOT_MET = "error.preference.requirements.not.met";

    //DTS
    public static final String ERROR_DTS_REGISTRY_ID_DOES_NOT_EXIST = "error.dts.registry.id.does.not.exist";
    public static final String ERROR_DTS_REGISTRY_NAME_DOES_NOT_EXIST = "error.dts.registry.name.does.not.exist";
    public static final String ERROR_DTS_REGISTRY_IS_EMPTY = "error.dts.registry.is.empty";
    public static final String ERROR_DTS_REGISTRY_URL_IS_EMPTY = "error.dts.registry.url.is.empty";
    public static final String ERROR_DTS_REGISTRY_PREFIXES_ARE_EMPTY = "error.dts.registry.prefixes.are.empty";
    public static final String ERROR_DTS_REGISTRY_ID_IS_EMPTY = "error.dts.registry.id.is.empty";
    public static final String ERROR_DTS_REGISTRY_NAME_IS_EMPTY = "error.dts.registry.name.is.empty";
    public static final String ERROR_DTS_REGISTRY_NAME_CONSIST_OF_NUMBERS = "error.dts.registry.name.numbers.only";
    public static final String ERROR_DTS_REGISTRY_NAME_ALREADY_EXISTS = "error.dts.registry.name.already.exists";
    public static final String ERROR_DTS_NOT_SCHEDULABLE = "error.dts.registry.not.schedulable";
    public static final String ERROR_DTS_PREFERENCES_DOESNT_EXIST = "error.dts.preferences.not.exist";
    public static final String ERROR_DTS_PREFERENCES_UPDATE_EMPTY = "error.dts.preferences.update.empty";
    public static final String ERROR_DTS_PREFERENCES_DELETE_EMPTY = "error.dts.preferences.delete.empty";
    public static final String INFO_DTS_MONITORING_STATUS = "info.dts.monitoring.status";
    public static final String INFO_DTS_MONITORING_STATUS_MISSING_HEARTBEAT =
            "info.dts.monitoring.status.missing.heartbeat";

    //Cloud region
    public static final String ERROR_REGION_NOT_FOUND = "error.region.not.found";
    public static final String ERROR_REGION_CREDENTIALS_NOT_FOUND = "error.region.credentials.not.found";
    public static final String ERROR_REGION_DEFAULT_UNDEFINED = "error.region.default.undefined";
    public static final String ERROR_REGION_NAME_MISSING = "error.region.name.missing";
    public static final String ERROR_REGION_MOUNT_OBJECT_STORAGE_RULE_MISSING =
            "error.region.mount.object.storage.rule.missing";
    public static final String ERROR_REGION_MOUNT_FILE_STORAGE_RULE_MISSING =
            "error.region.mount.file.storage.rule.missing";
    public static final String ERROR_REGION_MOUNT_CREDENTIALS_RULE_MISSING =
            "error.region.mount.credentials.rule.missing";
    public static final String ERROR_REGION_PROVIDER_MISMATCH = "error.region.provider.mismatch";
    public static final String ERROR_REGION_REGIONID_MISSING = "error.region.regionid.missing";
    public static final String ERROR_REGION_REGIONID_INVALID = "error.region.regionid.invalid";
    public static final String ERROR_REGION_JSON_WRITING_FAILED = "error.region.json.writing.failed";
    public static final String ERROR_REGION_CORS_RULES_INVALID = "error.region.cors.rules.invalid";
    public static final String ERROR_REGION_POLICY_INVALID = "error.region.policy.invalid";
    public static final String ERROR_MISSING_IAM_ROLE = "error.missing.iam.role";

    //Contextual preferences
    public static final String ERROR_CONTEXTUAL_PREFERENCE_NOT_FOUND = "error.contextual.preference.not.found";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_NAME_MISSING = "error.contextual.preference.name.missing";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_NAMES_MISSING = "error.contextual.preference.names.missing";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_NAMES_EMPTY = "error.contextual.preference.names.empty";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_VALUE_MISSING = "error.contextual.preference.value.missing";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_VALUE_INVALID = "error.contextual.preference.value.invalid";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_TYPE_MISSING = "error.contextual.preference.type.missing";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_TYPE_INVALID = "error.contextual.preference.type.invalid";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_EXTERNAL_RESOURCE_MISSING =
            "error.contextual.preference.external.resource.missing";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_EXTERNAL_RESOURCE_LEVEL_MISSING =
            "error.contextual.preference.external.resource.level.missing";
    public static final String ERROR_SAVE_CONTEXTUAL_PREFERENCE_EXTERNAL_RESOURCE_LEVEL_INVALID =
            "error.save.contextual.preference.external.resource.level.invalid";
    public static final String ERROR_SEARCH_CONTEXTUAL_PREFERENCE_EXTERNAL_RESOURCE_LEVEL_INVALID =
            "error.search.contextual.preference.external.resource.level.invalid";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_EXTERNAL_RESOURCE_ID_MISSING =
            "error.contextual.preference.external.resource.id.missing";
    public static final String ERROR_CONTEXTUAL_PREFERENCE_EXTERNAL_RESOURCE_NOT_FOUND =
            "error.contextual.preference.external.resource.not.found";
    public static final String WARN_CONTEXTUAL_PREFERENCE_DIFFERENT_VALUES =
            "warn.contextual.preference.reducer.different.values";
    public static final String WARN_CONTEXTUAL_PREFERENCE_REDUCING_FAILED =
            "warn.contextual.preference.reducing.failed";

    //Common cloud messages
    public static final String ERROR_CLOUD_PROVIDER_NOT_SUPPORTED = "error.cloud.provider.not.supported";

    //Azure
    public static final String ERROR_AZURE_STORAGE_ACC_REQUIRED = "error.azure.storage.account.required";
    public static final String ERROR_AZURE_STORAGE_AUTH_INFO_REQUIRED = "error.azure.storage.auth.info.required";
    public static final String ERROR_AZURE_INSTANCE_NOT_FOUND = "error.azure.instance.not.found";
    public static final String ERROR_AZURE_RESOURCE_IS_NOT_VM_LIKE = "error.azure.resource.is.not.vm.like";
    public static final String ERROR_AZURE_SCALE_SET_DOESNT_CONTAIN_VMS = "error.azure.scale.set.doesnt.contain.vm";
    public static final String ERROR_AZURE_INSTANCE_NOT_RUNNING = "error.azure.instance.not.running";
    public static final String ERROR_DATASTORAGE_AZURE_INVALID_ACCOUNT_KEY =
            "error.datastorage.azure.invalid.account.key";
    public static final String ERROR_DATASTORAGE_AZURE_CREATE_FILE = "error.datastorage.azure.create.file";
    public static final String ERROR_AZURE_RESOURCE_GROUP_NOT_FOUND = "error.azure.resource.group.not.found";
    public static final String ERROR_AZURE_AUTHENTICATION_FAILED = "error.azure.auth.failed";
    public static final String ERROR_AZURE_IP_RANGE_IS_INVALID = "error.azure.policy.ip.range.invalid";
    public static final String ERROR_AZURE_IP_IS_INVALID = "error.azure.ip.policy.invalid";


    //GCP
    public static final String ERROR_GCP_PROJECT_REQUIRED = "error.gcp.project.required";
    public static final String ERROR_GCP_IMP_ACC_REQUIRED = "error.gcp.impersonate.account";
    public static final String ERROR_GCP_SSH_KEY_REQUIRED = "error.gcp.ssh.key.required";

    public static final String ERROR_GCP_INSTANCE_NOT_RUNNING = "error.gcp.instance.not.running";
    public static final String ERROR_GCP_INSTANCE_NOT_FOUND = "error.gcp.instance.not.found";
    public static final String ERROR_GCP_CUSTOM_INSTANCE_CPU_LOWER_LIMIT = "error.gcp.custom.instance.cpu.lower.limit";
    public static final String ERROR_GCP_CUSTOM_INSTANCE_FAMILY_NOT_SUPPORTED =
            "error.gcp.custom.instance.family.not.supported";
    public static final String ERROR_GCP_CUSTOM_INSTANCE_FAMILY_NOT_ALLOWED_WITH_GPU =
            "error.gcp.custom.instance.family.not.allowed.with.gpu";

    //AWS
    public static final String ERROR_AWS_PROFILE_UNIQUENESS = "error.aws.profile.uniqueness";
    public static final String ERROR_AWS_S3_ROLE_UNIQUENESS = "error.aws.s3.role.uniqueness";

    //Billing
    public static final String ERROR_BILLING_FIELD_DATE_GROUPING_NOT_SUPPORTED =
        "error.billing.date.field.grouping.not.supported";
    public static final String INFO_BILLING_ENTITY_FOR_DETAILS_NOT_FOUND =
        "error.billing.entity.for.grouping.not.found";
    public static final String ERROR_BILLING_DETAILS_NOT_SUPPORTED = "error.billing.details.not.supported";
    public static final String ERROR_BILLING_INTERVAL_NOT_SUPPORTED = "error.billing.interval.not.supported";
    public static final String ERROR_ILLEGAL_PAGING_PARAMETERS = "error.billing.invalid.paging";
    public static final String ERROR_BILLING_EXPORT_TYPE_NOT_SUPPORTED = "error.billing.export.type.not.supported";
    public static final String ERROR_BILLING_EXPORT_TYPES_MISSING = "error.billing.export.types.missing";

    //Disks
    public static final String ERROR_DISK_NODE_MISSING = "error.disk.node.missing";
    public static final String ERROR_DISK_DATE_MISSING = "error.disk.date.missing";
    public static final String ERROR_DISK_SIZE_MISSING = "error.disk.size.missing";
    public static final String ERROR_DISK_SIZE_INVALID = "error.disk.size.invalid";

    //System dictionaries
    public static final String ERROR_CATEGORICAL_ATTRIBUTE_KEY_DOESNT_EXIST = "categorical.attribute.key.not.exist";
    public static final String ERROR_CATEGORICAL_ATTRIBUTE_ID_DOESNT_EXIST = "categorical.attribute.id.not.exist";
    public static final String ERROR_CATEGORICAL_ATTRIBUTE_EXISTS_ALREADY = "categorical.attribute.exists.already";
    public static final String ERROR_CATEGORICAL_ATTRIBUTE_INVALID_LINK = "categorical.attribute.invalid.link";
    public static final String ERROR_CATEGORICAL_ATTRIBUTE_NULL_KEY_NAME = "categorical.attribute.null.name.key";
    //LDAP
    public static final String ERROR_LDAP_SEARCH_TYPE_MISSING = "error.ldap.search.type.missing";

    //Other
    public static final String ERROR_KEEP_ALIVE_POLICY_NOT_SUPPORTED = "error.keep.alive.policy.not.supported";

    //Lustre
    public static final String ERROR_LUSTRE_NOT_FOUND = "error.lustre.not.found.for.run";
    public static final String ERROR_LUSTRE_MOUNT_NOT_FOUND = "error.lustre.not.found.for.mount";
    public static final String ERROR_LUSTRE_NOT_CREATED = "error.lustre.not.created.for.run";
    public static final String ERROR_LUSTRE_REGION_NOT_SUPPORTED = "error.lustre.region.not.supported";
    public static final String ERROR_LUSTRE_MISSING_CONFIG = "error.lustre.missing.config";
    public static final String ERROR_LUSTRE_MISSING_INSTANCE = "error.lustre.missing.instance";
    public static final String ERROR_LUSTRE_MISSING_NETWORK = "error.lustre.missing.network";
    public static final String ERROR_LUSTRE_MISSING_THROUGHPUT = "error.lustre.missing.throughput";

    //Node Schedule
    public static final String ERROR_NODE_SCHEDULE_MISSING_ENTRIES = "error.node.schedule.missing.entries";
    public static final String ERROR_NODE_SCHEDULE_MISSING_FROM = "error.node.schedule.missing.from";
    public static final String ERROR_NODE_SCHEDULE_MISSING_FROM_TIME = "error.node.schedule.missing.from.time";
    public static final String ERROR_NODE_SCHEDULE_MISSING_TO = "error.node.schedule.missing.to";
    public static final String ERROR_NODE_SCHEDULE_MISSING_TO_TIME = "error.node.schedule.missing.to.time";
    public static final String ERROR_NODE_SCHEDULE_NOT_FOUND = "error.node.schedule.not.found";

    //Persistent Nodes
    public static final String ERROR_NODE_POOL_NOT_FOUND = "error.node.pool.not.found";

    public static final String ERROR_CAPACITY_RESERVATION_NOT_FOUND = "error.capacity.reservation.not.found";
    public static final String ERROR_CAPACITY_RESERVATION_POOL_IMMUTABLE =
            "error.capacity.reservation.pool.immutable";
    public static final String ERROR_CAPACITY_RESERVATION_PROVIDER_NOT_SUPPORTED =
            "error.capacity.reservation.provider.not.supported";
    public static final String ERROR_CAPACITY_RESERVATION_AUTOSCALING_NOT_SUPPORTED =
            "error.capacity.reservation.autoscaling.not.supported";
    public static final String ERROR_CAPACITY_RESERVATION_SCHEDULE_NOT_SUPPORTED =
            "error.capacity.reservation.schedule.not.supported";
    public static final String INFO_CAPACITY_RESERVATION_APPROVAL_INHERITED =
            "info.capacity.reservation.approval.inherited";
    public static final String INFO_CAPACITY_RESERVATION_APPROVED_AS_ADMIN =
            "info.capacity.reservation.approved.as.admin";
    public static final String INFO_CAPACITY_RESERVATION_APPROVED_BY_POLICY =
            "info.capacity.reservation.approved.by.policy";
    public static final String INFO_CAPACITY_RESERVATION_APPROVED_BY_USER =
            "info.capacity.reservation.approved.by.user";
    public static final String ERROR_CAPACITY_RESERVATION_DENIED_BY_POLICY =
            "error.capacity.reservation.denied.by.policy";
    public static final String ERROR_CAPACITY_RESERVATION_NOT_TERMINAL =
            "error.capacity.reservation.not.terminal";
    public static final String ERROR_CAPACITY_RESERVATION_ILLEGAL_TRANSITION =
            "error.capacity.reservation.illegal.transition";
    public static final String ERROR_CAPACITY_RESERVATION_BLOCK_NOT_CANCELLABLE =
            "error.capacity.reservation.block.not.cancellable";
    public static final String ERROR_CAPACITY_RESERVATION_SPOT_NOT_SUPPORTED =
            "error.capacity.reservation.spot.not.supported";
    public static final String ERROR_CAPACITY_RESERVATION_TYPE_REQUIRED =
            "error.capacity.reservation.type.required";
    public static final String ERROR_CAPACITY_RESERVATION_TYPE_NOT_SUPPORTED =
            "error.capacity.reservation.type.not.supported";
    public static final String ERROR_CAPACITY_RESERVATION_OFFERING_ID_REQUIRED =
            "error.capacity.reservation.offering.id.required";
    public static final String ERROR_CAPACITY_RESERVATION_OFFERING_MISMATCH =
            "error.capacity.reservation.offering.mismatch";
    public static final String ERROR_CAPACITY_RESERVATION_DATES_REQUIRED =
            "error.capacity.reservation.dates.required";
    public static final String ERROR_CAPACITY_RESERVATION_START_DATE_IN_PAST =
            "error.capacity.reservation.start.date.in.past";
    public static final String ERROR_CAPACITY_RESERVATION_WINDOW_INVALID =
            "error.capacity.reservation.window.invalid";
    public static final String ERROR_CAPACITY_RESERVATION_DURATION_INVALID =
            "error.capacity.reservation.duration.invalid";
    public static final String ERROR_CAPACITY_RESERVATION_WINDOW_TOO_NARROW =
            "error.capacity.reservation.window.too.narrow";
    public static final String ERROR_CAPACITY_RESERVATION_INSTANCE_COUNT_INVALID =
            "error.capacity.reservation.instance.count.invalid";
    public static final String ERROR_CAPACITY_RESERVATION_LEAD_TIME_INVALID =
            "error.capacity.reservation.lead.time.invalid";
    public static final String ERROR_CAPACITY_RESERVATION_TOO_FEW_VCPUS =
            "error.capacity.reservation.too.few.vcpus";
    public static final String ERROR_CAPACITY_RESERVATION_COMMITMENT_TOO_SHORT =
            "error.capacity.reservation.commitment.too.short";
    public static final String ERROR_CAPACITY_RESERVATION_PLATFORM_NOT_SUPPORTED =
            "error.capacity.reservation.platform.not.supported";
    public static final String ERROR_CAPACITY_RESERVATION_FAMILY_NOT_SUPPORTED =
            "error.capacity.reservation.family.not.supported";
    public static final String ERROR_CAPACITY_RESERVATION_FALLBACK_NOT_SUPPORTED =
            "error.capacity.reservation.fallback.not.supported";
    public static final String ERROR_CAPACITY_RESERVATION_FALLBACK_INSTANCE_TYPE_REQUIRED =
            "error.capacity.reservation.fallback.instance.type.required";
    public static final String ERROR_CAPACITY_RESERVATION_FALLBACK_INSTANCE_COUNT_REQUIRED =
            "error.capacity.reservation.fallback.instance.count.required";
    public static final String ERROR_CAPACITY_RESERVATION_FALLBACK_CANDIDATES_EXCEEDS_LIMIT =
            "error.capacity.reservation.fallback.candidates.exceeds.limit";
    public static final String ERROR_CAPACITY_RESERVATION_INSTANCE_TYPE_NOT_FOUND =
            "error.capacity.reservation.instance.type.not.found";
    public static final String ERROR_CAPACITY_BLOCK_OFFERING_REGION_REQUIRED =
            "error.capacity.block.offering.region.required";
    public static final String ERROR_CAPACITY_BLOCK_OFFERING_INSTANCE_TYPE_REQUIRED =
            "error.capacity.block.offering.instance.type.required";
    public static final String ERROR_CAPACITY_BLOCK_OFFERING_INSTANCE_COUNT_REQUIRED =
            "error.capacity.block.offering.instance.count.required";
    public static final String ERROR_CAPACITY_BLOCK_OFFERING_DURATION_REQUIRED =
            "error.capacity.block.offering.duration.required";
    public static final String ERROR_CAPACITY_BLOCK_OFFERING_START_DATE_REQUIRED =
            "error.capacity.block.offering.start.date.required";
    public static final String ERROR_CAPACITY_BLOCK_OFFERING_CANDIDATES_REQUIRED =
            "error.capacity.block.offering.candidates.required";
    public static final String ERROR_CAPACITY_BLOCK_OFFERING_CANDIDATES_EXCEEDS_LIMIT =
            "error.capacity.block.offering.candidates.exceeds.limit";
    public static final String ERROR_CAPACITY_BLOCK_RESOURCE_TYPE_NOT_SUPPORTED =
            "error.capacity.block.resource.type.not.supported";
    public static final String ERROR_CAPACITY_BLOCK_EXTENSION_NOT_FOUND =
            "error.capacity.block.extension.not.found";
    public static final String ERROR_CAPACITY_BLOCK_EXTENSION_TYPE_NOT_SUPPORTED =
            "error.capacity.block.extension.type.not.supported";
    public static final String ERROR_CAPACITY_BLOCK_EXTENSION_NOT_ACTIVE =
            "error.capacity.block.extension.not.active";
    public static final String ERROR_CAPACITY_BLOCK_EXTENSION_DURATION_INVALID =
            "error.capacity.block.extension.duration.invalid";
    public static final String ERROR_CAPACITY_BLOCK_EXTENSION_ILLEGAL_TRANSITION =
            "error.capacity.block.extension.illegal.transition";
    public static final String ERROR_CAPACITY_BLOCK_EXTENSION_DURATION_REQUIRED =
            "error.capacity.block.extension.duration.required";
    public static final String ERROR_CAPACITY_BLOCK_EXTENSION_OFFERING_ID_REQUIRED =
            "error.capacity.block.extension.offering.id.required";
    public static final String ERROR_NODE_POOL_MISSING_PRICE_TYPE = "error.node.pool.missing.price.type";
    public static final String ERROR_NODE_POOL_MISSING_REGION = "error.node.pool.missing.region";
    public static final String ERROR_NODE_POOL_MISSING_INSTANCE_TYPE = "error.node.pool.missing.instance.type";
    public static final String ERROR_NODE_POOL_MISSING_POOL_TYPE = "error.node.pool.missing.pool.type";
    public static final String ERROR_NODE_POOL_NAME_NOT_UNIQUE = "error.node.pool.name.not.unique";
    public static final String ERROR_NODE_POOL_PRICE_TYPE_NOT_ALLOWED = "error.node.pool.price.type.not.allowed";
    public static final String ERROR_NODE_POOL_INSTANCE_TYPE_NOT_ALLOWED = "error.node.pool.instance.type.not.allowed";
    public static final String ERROR_NODE_POOL_INVALID_DISK_SIZE = "error.node.pool.invalid.disk.size";
    public static final String ERROR_NODE_POOL_INVALID_COUNT = "error.node.pool.invalid.count";
    public static final String ERROR_NODE_POOL_POSITIVE_INT_REQUIRED = "error.node.pool.positive.int.required";
    public static final String ERROR_NODE_POOL_FIELDS_COMPARE = "error.node.pool.fields.compare";
    public static final String ERROR_NODE_POOL_INVALID_PERCENT = "error.node.pool.invalid.percent";
    public static final String ERROR_NODE_POOL_WIN_TOOLS_ARE_NOT_ALLOWED = "error.node.pool.win.tools.not.allowed";
    public static final String ERROR_NODE_POOL_WIN_INSTANCES_ARE_NOT_ALLOWED =
        "error.node.pool.win.instance.not.allowed";
    public static final String ERROR_NODE_POOL_SHAREABLE_AUTOSCALING_NOT_SUPPORTED =
        "error.node.pool.shareable.autoscaling.not.supported";
    public static final String ERROR_NODE_POOL_ZONE_NOT_CONFIGURED = "error.node.pool.zone.not.configured";
    public static final String ERROR_NODE_POOL_SUBNET_NOT_CONFIGURED = "error.node.pool.subnet.not.configured";
    public static final String ERROR_NODE_POOL_SUBNET_NOT_IN_NETWORKS = "error.node.pool.subnet.not.in.networks";
    public static final String ERROR_NODE_POOL_INSTANCE_MISMATCH = "error.node.pool.instance.mismatch";
    public static final String ERROR_NODE_POOL_REGION_MISMATCH = "error.node.pool.region.mismatch";
    public static final String ERROR_NODE_POOL_DISK_MISMATCH = "error.node.pool.disk.mismatch";
    public static final String ERROR_NODE_POOL_IMAGE_MISMATCH = "error.node.pool.image.mismatch";
    public static final String ERROR_CAPACITY_POOL_ID_INVALID = "error.capacity.pool.id.invalid";
    public static final String ERROR_NODE_POOL_RESERVATION_EXPIRED = "error.node.pool.reservation.expired";
    public static final String ERROR_NODE_POOL_FILTER_MISMATCH = "error.node.pool.filter.mismatch";
    public static final String ERROR_NODE_POOL_ASSIGN_POLICY_NOT_ALLOWED = "error.node.pool.assign.policy.not.allowed";
    public static final String ERROR_NODE_POOL_SELECTOR_FOREIGN_POOL = "error.node.pool.selector.foreign.pool";
    public static final String ERROR_NODE_POOL_ID_NO_LONGER_ACTIVE = "error.node.pool.id.no.longer.active";
    public static final String INFO_NODE_POOL_ID_WAITING = "info.node.pool.id.waiting";
    public static final String ERROR_NODE_POOL_ID_BUSY_WAIT_TIMEOUT = "error.node.pool.id.busy.wait.timeout";

    // Users import events
    public static final String EVENT_USER_CREATED = "user.import.event.user.created";
    public static final String EVENT_USER_CREATION_NOT_ALLOWED = "user.import.event.user.creation.not.allowed";
    public static final String EVENT_ROLE_CREATED = "user.import.event.role.created";
    public static final String EVENT_ROLE_CREATION_NOT_ALLOWED = "user.import.event.role.creation.not.allowed";
    public static final String EVENT_ROLE_ASSIGNED = "user.import.event.role.assigned";
    public static final String EVENT_METADATA_ASSIGNED = "user.import.event.metadata.assigned";

    // Cloud profiles
    public static final String ERROR_PROFILE_ID_NOT_FOUND = "error.profile.id.not.found";
    public static final String ERROR_PROFILE_HAS_LINKS = "error.profile.has.links";
    public static final String ERROR_PROFILE_ASSUMED_ROLE_NOT_FOUND = "error.profile.assumed.role.not.found";
    public static final String ERROR_PROFILE_NAME_NOT_FOUND = "error.profile.name.not.found";

    // Storage quotas
    public static final String STORAGE_QUOTA_NFS_PERCENTAGE_QUOTA_WARN = "storage.quota.nfs.percentage.warn";
    public static final String STORAGE_QUOTA_UNKNOWN_RESTRICTION = "storage.quota.unknown.restriction";
    public static final String STORAGE_QUOTA_UNKNOWN_TYPE = "storage.quota.unknown.type";
    public static final String STORAGE_QUOTA_PERCENTS_UNKNOWN_SHARE_TYPE =
        "storage.quota.unknown.share.type.for.percentage";

    // NAT configuration
    public static final String NAT_ADDRESS_RESOLVING_EXCEPTION = "nat.gateway.address.resolving.exception";
    public static final String NAT_ROUTE_CONFIG_TRANSFER_ROUTES_TO_KUBE = "nat.gateway.routes.transfer.to.kube";
    public static final String NAT_ROUTE_CONFIG_ROUTE_ON_SERVICE_PORT = "nat.gateway.route.creation.route.service.port";
    public static final String NAT_ROUTE_CONFIG_ROUTE_TRANSFER_SUMMARY = "nat.gateway.route.transfer.summary";
    public static final String NAT_ROUTE_CONFIG_ADD_ROUTE_TO_EXISTING_SERVICE_FAILED =
        "nat.gateway.route.creation.existing.service.add.port.failed";
    public static final String NAT_ROUTE_CONFIG_NEW_SERVICE_CREATION = "nat.gateway.route.creation.new.service";
    public static final String NAT_ROUTE_CONFIG_PORT_GENERATION_FAILED =
        "nat.gateway.route.creation.port.generation.failed";
    public static final String NAT_ROUTE_CONFIG_NEW_SERVICE_CREATION_FAILED =
        "nat.gateway.route.creation.new.service.failed";
    public static final String NAT_ROUTE_CONFIG_ADD_ROUTE_TO_EXISTING_SERVICE =
        "nat.gateway.route.creation.existing.service.add.port";
    public static final String NAT_ROUTE_CONFIG_DNS_CREATION_FAILED = "nat.gateway.route.creation.dns.config.error";
    public static final String NAT_ROUTE_CONFIG_ERROR_EMPTY_RULE = "nat.gateway.route.creation.empty.rule";
    public static final String NAT_ROUTE_CONFIG_FAILURE_SUMMARY = "nat.gateway.route.creation.failure.summary";
    public static final String NAT_ROUTE_CONFIG_INVALID_MANDATORY_FIELD = "nat.gateway.route.creation.invalid.field";
    public static final String NAT_ROUTE_CONFIG_INVALID_DESCRIPTION = "nat.gateway.route.creation.invalid.description";
    public static final String NAT_ROUTE_CONFIG_INVALID_PROTOCOL = "nat.gateway.route.creation.invalid.protocol";
    public static final String NAT_ROUTE_EXISTS_ALREADY = "nat.gateway.route.registration.exists.already";
    public static final String NAT_ROUTE_CONFIG_DEPLOYMENT_REFRESH_FAILED =
        "nat.gateway.route.creation.deploy.refresh.error";
    public static final String NAT_ROUTE_CONFIG_PORT_FORWARDING_FAILED =
        "nat.gateway.route.creation.port.forwarding.error";
    public static final String NAT_ROUTE_CONFIG_PORT_ASSIGNING_FAILED =
        "nat.gateway.route.creation.port.assigning.error";
    public static final String NAT_ROUTE_CONFIG_CANT_FIND_CONFIG_MAP =
        "nat.gateway.route.creation.empty.config.map.port.forwarding";
    public static final String NAT_ROUTE_CONFIG_UNABLE_TO_RESOLVE_ADDRESS =
        "nat.gateway.route.creation.dns.resolving.failed";
    public static final String NAT_ROUTE_CONFIG_CANT_FIND_PORT =
        "nat.gateway.route.creation.port.forwarding.missing.port.error";
    public static final String NAT_ROUTE_CONFIG_KUBE_DNS_RESTART_FAILED =
        "nat.gateway.route.creation.kube.dns.restart.error";
    public static final String NAT_ROUTE_EXTENDING_INVALID_EXTERNAL_IP =
        "nat.gateway.route.extending.invalid.external.ip";
    public static final String NAT_SERVICE_CONFIG_ERROR_NO_CLUSTER_IP = "nat.gateway.service.config.no.cluster.ip";
    public static final String NAT_SERVICE_CONFIG_GENERAL_ERROR = "nat.gateway.service.config.general.error";
    public static final String NAT_SERVICE_CONFIG_EMPTY_ANNOTATIONS_WITH_PORTS =
        "nat.gateway.service.config.empty.annotations.with.ports.warn";
    public static final String NAT_ROUTE_CONFIG_WARN_UNKNOWN_STATUS_PORT =
        "nat.gateway.route.config.port.unknown.status";

    public static final String NAT_ROUTE_REMOVAL_NO_PORT_SPECIFIED = "nat.gateway.route.removal.port.not.found";
    public static final String NAT_ROUTE_REMOVAL_DNS_MASK_REMOVAL_FAILED = "nat.gateway.route.removal.dns.failed";
    public static final String NAT_ROUTE_REMOVAL_PORT_REMOVAL_FAILED = "nat.gateway.route.removal.service.port.failed";
    public static final String NAT_ROUTE_REMOVAL_KEEP_DNS_MASK = "nat.gateway.route.removal.keep.dns.entry";
    public static final String NAT_ROUTE_REMOVAL_DEPLOYMENT_REFRESH_FAILED =
        "nat.gateway.route.removal.deploy.refresh.failed";
    public static final String NAT_ROUTE_REMOVAL_PORT_FORWARDING_REMOVAL_FAILED =
        "nat.gateway.route.removal.port.forwarding.failed";
    public static final String NAT_ROUTE_REMOVAL_NO_ACTIVE_SERVICE_PORTS = "nat.gateway.route.removal.no.service.ports";
    public static final String NAT_ROUTE_REMOVAL_SERVICE_PORT = "nat.gateway.route.removal.service.port";

    // Search
    public static final String ERROR_SEARCH_SCROLLING_PARAMETER_DOC_ID_MISSING =
            "error.search.scrolling.parameter.doc.id.missing";
    public static final String ERROR_SEARCH_SCROLLING_PARAMETER_DOC_SORT_FIELDS_MISSING =
            "error.search.scrolling.parameter.doc.sort.fields.missing";
    public static final String ERROR_SEARCH_TEMPLATE_EXPORT_NOT_FOUND = "error.search.template.export.not.found";
    public static final String ERROR_SEARCH_TEMPLATE_EXPORT_FILE_NOT_FOUND =
            "error.search.template.export.file.not.found";
    public static final String ERROR_SEARCH_TEMPLATE_EXPORT_PATH_TO_SAVE_EMPTY =
            "error.search.template.export.path.to.save.empty";
    public static final String ERROR_SEARCH_TEMPLATE_EXPORT_PATH_TO_SAVE_WRONG_SCHEMA =
            "error.search.template.export.path.to.save.wrong.schema";

    // Quota
    public static final String ERROR_QUOTA_GROUP_EMPTY = "error.quota.group.empty";
    public static final String ERROR_QUOTA_VALUE_EMPTY = "error.quota.value.empty";
    public static final String ERROR_QUOTA_NOT_FOUND_BY_ID = "error.quota.not.found.by.id";
    public static final String ERROR_APPLIED_QUOTA_NOT_FOUND_BY_ID = "error.applied.quota.not.found.by.id";
    public static final String ERROR_QUOTA_GLOBAL_ALREADY_EXISTS = "error.quota.global.already.exists";
    public static final String ERROR_QUOTA_OVERALL_ALREADY_EXISTS = "error.quota.overall.already.exists";
    public static final String ERROR_QUOTA_ALREADY_EXISTS = "error.quota.already.exists";
    public static final String ERROR_QUOTA_SUBJECT_EMPTY = "error.quota.subject.empty";
    public static final String ERROR_QUOTA_TYPE_EMPTY = "error.quota.type.empty";
    public static final String ERROR_QUOTA_ACTION_NOT_ALLOWED = "error.quota.action.not.allowed";
    public static final String ERROR_BILLING_QUOTA_EXCEEDED_LAUNCH = "error.billing.quota.exceeded.launch";

    // Launch limits
    public static final String ERROR_RUN_LAUNCH_USER_LIMIT_EXCEEDED = "error.run.launch.user.limit.exceeded";
    public static final String ERROR_RUN_ASSIGN_POLICY_MALFORMED = "error.run.assign.policy.malformed";
    public static final String ERROR_RUN_ASSIGN_POLICY_FORBIDDEN = "error.run.assign.policy.forbidden";
    public static final String ERROR_RUN_ASSIGN_POLICY_WITH_POOL_ID = "error.run.assign.policy.with.pool.id";
    public static final String ERROR_RUN_ASSIGN_POLICY_SELECTOR_FORBIDDEN =
            "error.run.assign.policy.selector.forbidden";
    public static final String ERROR_RUN_WITH_SERVICE_ACCOUNT_FORBIDDEN = "error.run.with.service.account.forbidden";



    // Ngs preprocessing
    public static final String ERROR_NGS_PREPROCESSING_FOLDER_ID_NOT_PROVIDED =
            "error.ngs.preprocessing.folder.id.is.not.provided";
    public static final String ERROR_NGS_PREPROCESSING_MACHINE_RUN_NOT_PROVIDED =
            "error.ngs.preprocessing.machine.run.id.is.not.provided";
    public static final String ERROR_NGS_PREPROCESSING_SAMPLESHEET_CONTENT_NOT_PROVIDED =
            "error.ngs.preprocessing.samplesheet.content.is.not.provided";
    public static final String ERROR_NGS_PREPROCESSING_FOLDER_HAS_NO_METADATA =
            "error.ngs.preprocessing.folder.has.no.metadata";
    public static final String ERROR_NGS_PREPROCESSING_NO_MACHINE_RUN_METADATA =
            "error.ngs.preprocessing.folder.has.no.machine.run.metadata";
    public static final String ERROR_NGS_PREPROCESSING_MACHINE_RUN_WRONG_METADATA_CLASS =
            "error.ngs.preprocessing.machine.run.metadata.wrong.class";
    public static final String ERROR_NGS_PREPROCESSING_FOLDER_SHOULD_HAVE_METADATA =
            "error.ngs.preprocessing.folder.should.have.metadata";
    public static final String ERROR_NGS_PREPROCESSING_FOLDER_SHOULD_HAVE_DATA_PATH =
            "error.ngs.preprocessing.folder.should.have.data.path";
    public static final String ERROR_NGS_PREPROCESSING_NO_FOLDER_METADATA =
            "error.ngs.preprocessing.no.folder.metadata";
    public static final String ERROR_NGS_PREPROCESSING_SAMPLE_ID_NOT_FOUND =
            "error.ngs.preprocessing.sampleid.is.not.found";

    // Static resource
    public static final String ERROR_STATIC_RESOURCES_INVALID_PATH = "error.static.resources.invalid.path";
    public static final String ERROR_STATIC_RESOURCES_FOLDER_PATH = "error.static.resources.folder.path";

    // AWS Omics
    public static final String AWS_OMICS_REFERENCE_STORE_CREATION_ADMIN_ONLY =
            "error.aws.omics.reference.store.creation.admin.only";
    public static final String AWS_OMICS_REFERENCE_STORE_ALREADY_EXISTS =
            "error.aws.omics.reference.store.already.exists";
    public static final String AWS_OMICS_STORE_DOESNT_SUPPORT_VERSIONING =
            "error.aws.omics.doesnt.support.versioning";
    public static final String AWS_OMICS_STORE_INCORRECT_FILE_PATH =
            "error.aws.omics.store.incorrect.file.path";
    public static final String AWS_OMICS_FILE_NOT_FOUND = "error.aws.omics.file.not.found";

    //Archive runs
    public static final String DEBUG_ARCHIVE_RUN_COMPLETED = "debug.archive.run.completed";
    public static final String DEBUG_ARCHIVE_RUN_NO_IDS = "debug.archive.run.no.ids";
    public static final String DEBUG_ARCHIVE_RUN_LOADING_MASTER_BY_IDS = "debug.archive.run.loading.master.by.ids";
    public static final String DEBUG_ARCHIVE_RUN_LOADED_MASTER = "debug.archive.run.loaded.master";
    public static final String DEBUG_ARCHIVE_RUN_LOADING_CHILDREN = "debug.archive.run.loading.children";
    public static final String DEBUG_ARCHIVE_RUN_LOADED_CHILDREN = "debug.archive.run.loaded.children";
    public static final String DEBUG_ARCHIVE_RUN_LOADING_STATUSES = "debug.archive.run.loading.statuses";
    public static final String DEBUG_ARCHIVE_RUN_LOADED_STATUSES = "debug.archive.run.loaded.statuses";

    // Platform usage credits
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_NOT_FOUND =
            "error.platform.usage.credits.rule.not.found";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_NAME_EMPTY =
            "error.platform.usage.credits.rule.name.empty";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_FILTER_EMPTY =
            "error.platform.usage.credits.rule.filter.empty";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_ACTION_EMPTY =
            "error.platform.usage.credits.rule.action.empty";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_UNKNOWN_FIELD =
            "error.platform.usage.credits.rule.unknown.field";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_UNSUPPORTED_OPERAND =
            "error.platform.usage.credits.rule.unsupported.operand";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_DURATION_NOT_SUPPORTED =
            "error.platform.usage.credits.rule.duration.not.supported";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_RULE_TIME_WINDOW_INVALID =
            "error.platform.usage.credits.rule.time.window.invalid";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_INSUFFICIENT =
            "error.platform.usage.credits.insufficient";
    public static final String ERROR_PLATFORM_USAGE_CREDITS_DISABLED =
            "error.platform.usage.credits.disabled";

    /**
     * Async tasks
     */
    public static final String ERROR_ASYNC_TASK_ID_REQUIRED = "error.async.task.id.required";
    public static final String ERROR_ASYNC_TASK_TYPE_REQUIRED = "error.async.task.type.required";
    public static final String ERROR_ASYNC_TASK_OWNER_REQUIRED = "error.async.task.owner.required";
    public static final String ERROR_ASYNC_TASK_STATUS_REQUIRED = "error.async.task.status.required";
    public static final String ERROR_ASYNC_TASK_NOT_FOUND = "error.async.task.not.found";
    public static final String ERROR_ASYNC_TASK_TRANSITION_NOT_ALLOWED =
            "error.async.task.transition.not.allowed";
    public static final String ERROR_ASYNC_TASK_CHANGED_MEANWHILE = "error.async.task.changed.meanwhile";
    public static final String ERROR_ASYNC_TASK_ALREADY_FINISHED = "error.async.task.already.finished";
    public static final String ERROR_ASYNC_TASK_NOT_RUNNING = "error.async.task.not.running";
    public static final String ERROR_ASYNC_TASK_ERROR_MESSAGE_REQUIRED =
            "error.async.task.error.message.required";
    public static final String ERROR_ASYNC_TASK_RETRIED = "error.async.task.retried";
    public static final String ERROR_ASYNC_TASK_RETRY_LIMIT_REACHED = "error.async.task.retry.limit.reached";
    public static final String ERROR_ASYNC_TASK_RESULT_INVALID = "error.async.task.result.invalid";
    public static final String ERROR_ASYNC_TASK_PAYLOAD_TYPE_MISMATCH =
            "error.async.task.payload.type.mismatch";
    public static final String ERROR_ASYNC_TASK_ARCHIVE_NAME_INVALID =
            "error.async.task.archive.name.invalid";
    public static final String ERROR_ASYNC_TASK_ARCHIVE_NOT_READY = "error.async.task.archive.not.ready";
    public static final String ERROR_ASYNC_TASK_ARCHIVE_PATH_INVALID =
            "error.async.task.archive.path.invalid";
    public static final String ERROR_ASYNC_TASK_ARCHIVE_STORAGE_NOT_CONFIGURED =
            "error.async.task.archive.storage.not.configured";
    public static final String ERROR_ASYNC_TASK_USER_QUOTA_EXCEEDED =
            "error.async.task.user.quota.exceeded";
    public static final String ERROR_ASYNC_TASK_PAYLOAD_REQUIRED = "error.async.task.payload.required";
    public static final String ERROR_ASYNC_TASK_PAYLOAD_UNEXPECTED =
            "error.async.task.payload.unexpected";
    public static final String ERROR_ASYNC_TASK_NOTHING_TO_CONSUME =
            "error.async.task.nothing.to.consume";
    public static final String ERROR_ASYNC_TASK_STATUS_NOT_REPORTABLE =
            "error.async.task.status.not.reportable";
    public static final String ERROR_ASYNC_TASK_TYPE_NOT_SUPPORTED =
            "error.async.task.type.not.supported";

    public static final String ERROR_ASYNC_TASK_PARAMS_REQUIRED = "error.async.task.params.required";
    public static final String ERROR_ASYNC_TASK_FIELD_REQUIRED = "error.async.task.field.required";
    public static final String ERROR_ASYNC_TASK_PATH_INVALID = "error.async.task.path.invalid";
    public static final String ERROR_ASYNC_TASK_PATH_NOT_CANONICAL =
            "error.async.task.path.not.canonical";
    public static final String ERROR_ASYNC_TASK_PATH_NOT_A_FILE = "error.async.task.path.not.a.file";

    private MessageConstants() {
        // no-op
    }
}
