/*
 * Copyright 2017-2024 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.DataStorageStreamingContent;
import com.epam.pipeline.entity.pipeline.run.runtime.RunRuntimeData;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataConfig;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataConfigEntry;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataType;
import com.epam.pipeline.manager.datastorage.DataStorageManager;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeEvalType;
import com.epam.pipeline.manager.pipeline.runtime.PipelineRunRuntimeDataExtractor;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import lombok.AllArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;


@Slf4j
@Service
@AllArgsConstructor
public class PipelineRunRuntimeDataManager {


    private static final String PATH_DELIMITER = "/";
    // A Nextflow task hash, as the work directory of a task is named: '3f/1a2b3c...'
    private static final Pattern TASK_HASH_PATTERN = Pattern.compile("^[A-Za-z0-9]{2}/[A-Za-z0-9]+$");

    @Autowired
    private final PreferenceManager preferenceManager;

    @Autowired
    private final DataStorageManager dataStorageManager;

    @Autowired
    private final List<PipelineRunRuntimeDataExtractor> dataExtractors;

    // Without the storage check of the ACL layer (RunApiService): for the tests of this class only
    RunRuntimeData getPipelineRunRuntimeData(final Long runId, final RunSyncRuntimeDataType type,
                                             final Map<String, String> parameters) {
        return readPipelineRunRuntimeData(resolvePipelineRunRuntimeData(runId, type, parameters));
    }

    /**
     * Where the runtime data of the run is: the storage, and the path of the file in it. The path is either
     * under the run folder the preference configures (the 'hash' of a task), or the work directory of a task
     * given by the request itself ('workdir', see {@link RuntimeDataLocation#isRequestedPath()}).
     */
    public RuntimeDataLocation resolvePipelineRunRuntimeData(final Long runId, final RunSyncRuntimeDataType type,
                                                             final Map<String, String> parameters) {
        log.debug("For the run {} runtime data {} was requested, with parameters {}.", runId, type, parameters);

        final RunSyncRuntimeDataConfigEntry dataSyncEntry = Optional.ofNullable(
                preferenceManager.getPreference(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA))
                .map(RunSyncRuntimeDataConfig::data)
                .map(dataTypeConfigs -> dataTypeConfigs.get(type))
                .orElseThrow(() -> new IllegalArgumentException(
                        String.format(
                                "There is no configuration for data of type %s in %s preference",
                                type, SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA.getKey()))
                );

        final PipelineRunRuntimeDataExtractor dataExtractor = dataExtractors.stream()
                .filter(de -> de.getDataType() == type)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        String.format("There is not runtime dataExtractor defined of type %s", type))
                );


        final String runtimeDataDirPath;
        final RunSyncRuntimeEvalType evalType = dataSyncEntry.evalType();
        if (evalType == RunSyncRuntimeEvalType.HASH || type.equals(RunSyncRuntimeDataType.NF_TRACE)) {
            if (evalType == RunSyncRuntimeEvalType.HASH) {
                validateParams(RunSyncRuntimeEvalType.HASH.getValue(), parameters, evalType);
                validateTaskHash(parameters.get(RunSyncRuntimeEvalType.HASH.getValue()));
            }
            runtimeDataDirPath = Stream.of(
                            dataSyncEntry.runFolderPathPrefix(),
                            String.valueOf(runId),
                            dataSyncEntry.dataPathPrefix(),
                            // The hash is a part of the path in HASH mode only, where it is checked
                            evalType == RunSyncRuntimeEvalType.HASH
                                    ? parameters.get(RunSyncRuntimeEvalType.HASH.getValue())
                                    : null
                    ).filter(StringUtils::isNotBlank)
                    .map(this::cleanupPath)
                    .collect(Collectors.joining(PATH_DELIMITER));

        } else if (evalType == RunSyncRuntimeEvalType.WORKDIR) {
            validateParams(RunSyncRuntimeEvalType.WORKDIR.getValue(), parameters, evalType);
            validateWorkdir(parameters.get(RunSyncRuntimeEvalType.WORKDIR.getValue()));
            runtimeDataDirPath = cleanupPath(parameters.get(RunSyncRuntimeEvalType.WORKDIR.getValue()));
        } else {
            throw new IllegalArgumentException(String.format("Incorrect data evaluation type '%s' for '%s' " +
                            "system preference. Should be HASH or WORKDIR",
                    evalType, SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA.getKey()));
        }

        final String runtimeDataFilePath = cleanupRuntimeDataStoragePath(
                String.join(PATH_DELIMITER, runtimeDataDirPath, dataExtractor.getDataFilePath(parameters))
        );
        final AbstractDataStorage dataStorage = dataStorageManager.loadByPathOrId(runtimeDataFilePath);
        final String runtimeDataFileStoragePath = cleanupPath(
                runtimeDataFilePath.replace(dataStorage.getPath(), StringUtils.EMPTY)
        );

        log.debug("Constructed file path '{}' in storage {}, to get runtime data for the run {}.",
                runtimeDataFileStoragePath, dataStorage.getId(), runId);

        final boolean requestedPath = evalType == RunSyncRuntimeEvalType.WORKDIR
                && !type.equals(RunSyncRuntimeDataType.NF_TRACE);
        return new RuntimeDataLocation(dataStorage, runtimeDataFileStoragePath, requestedPath, dataExtractor,
                parameters);
    }

    public RunRuntimeData readPipelineRunRuntimeData(final RuntimeDataLocation location) {
        final DataStorageStreamingContent fileContent = dataStorageManager
                .getStreamingContent(location.getStorage().getId(), location.getPath(), null);
        return location.getExtractor().parseData(location.getParameters(), fileContent.getContent());
    }

    // The storage access is checked for the storage of the path: '..' must not lead out of it, e.g. on NFS
    private static void validateWorkdir(final String workdir) {
        Assert.isTrue(StringUtils.isNotBlank(workdir)
                        && Stream.of(workdir.split(PATH_DELIMITER)).noneMatch(part -> part.equals("..")),
                String.format("Invalid task work directory '%s'", workdir));
    }

    private static void validateTaskHash(final String hash) {
        Assert.isTrue(StringUtils.isNotBlank(hash) && TASK_HASH_PATTERN.matcher(hash).matches(),
                String.format("Invalid task hash '%s': a Nextflow task hash, e.g. '3f/1a2b3c', is expected", hash));
    }

    @Value
    public static class RuntimeDataLocation {
        AbstractDataStorage storage;
        String path;
        // The path comes from the request rather than from the preference, so reading it needs the storage access
        boolean requestedPath;
        PipelineRunRuntimeDataExtractor extractor;
        Map<String, String> parameters;
    }

    private static void validateParams(final String parameterKey,
                                       final Map<String, String> parameters,
                                       final RunSyncRuntimeEvalType evalType) {
        Assert.isTrue(parameters.containsKey(parameterKey),
                String.format("Invalid parameters for '%s' preference: " +
                                "in case of '%s' evalType '%s' key should be specified",
                        SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA.getKey(), evalType, parameterKey));
    }

    private static String cleanupRuntimeDataStoragePath(String runtimeDataFilePath) {
        if (runtimeDataFilePath.matches("\\w+://.*")) {
            runtimeDataFilePath = runtimeDataFilePath.replaceFirst("\\w+://", "");
        }
        return runtimeDataFilePath;
    }

    private String cleanupPath(final String path) {
        String result = path;
        if (path.startsWith(PATH_DELIMITER)) {
            result = result.substring(1);
        }
        if (path.endsWith(PATH_DELIMITER)) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}
