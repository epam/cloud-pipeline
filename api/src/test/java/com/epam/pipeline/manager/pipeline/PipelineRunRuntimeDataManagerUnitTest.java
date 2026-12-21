/*
 * Copyright 2024 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.config.JsonMapper;
import com.epam.pipeline.entity.datastorage.DataStorageStreamingContent;
import com.epam.pipeline.entity.datastorage.aws.S3bucketDataStorage;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataConfig;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataConfigEntry;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeDataType;
import com.epam.pipeline.entity.pipeline.run.runtime.RunSyncRuntimeEvalType;
import com.epam.pipeline.manager.datastorage.DataStorageManager;
import com.epam.pipeline.manager.pipeline.runtime.PipelineRunNextflowTaskDataExtractor;
import com.epam.pipeline.manager.pipeline.runtime.PipelineRunNextflowTraceDataExtractor;
import com.epam.pipeline.manager.pipeline.runtime.PipelineRunRuntimeDataExtractor;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import org.apache.commons.lang.StringUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


public class PipelineRunRuntimeDataManagerUnitTest {

    public static final long STORAGE_ID = 1L;
    public static final long RUN_ID = STORAGE_ID;
    public static final int SYNC_TIMEOUT = 60;
    public static final String S3_TRACE_FILE_FULL_PATH = "runfolder/1/prefix/trace.txt";
    public static final String NF_TASK_HASH = "aa/123asd";
    public static final String S3_COMMAND_FILE_DIR_FULL_PATH = "runfolder/1/prefix/" + NF_TASK_HASH;
    public static final String S3_COMMAND_FILE_FULL_PATH = S3_COMMAND_FILE_DIR_FULL_PATH + "/.command";
    public static final String TRACE_TXT = "trace.txt";
    public static final String COMMAND_TXT = ".command";
    public static final String S3_STORAGE_PATH = "s3://storage";
    public static final String STORAGE_PATH = "storage";
    public static final String DATA_PATH_PREFIX = "prefix";
    public static final String FOLDER_STORAGE_PREFIX = "/runfolder";
    public static final String HASH_PARAMETER = "hash";
    public static final String WORKDIR_PARAMETER = "workdir";

    @Mock
    private PreferenceManager preferenceManager;

    @Mock
    private DataStorageManager storageManager;

    private final List<PipelineRunRuntimeDataExtractor> dataExtractors = Collections.singletonList(
            new PipelineRunNextflowTraceDataExtractor(new JsonMapper())
    );

    @BeforeEach    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void getPipelineRunRuntimeDataShouldFailIfPreferenceIsNotConfiguredTest() {
        final PipelineRunRuntimeDataManager runRuntimeDataManager = new PipelineRunRuntimeDataManager(
                preferenceManager, storageManager, dataExtractors);

        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
                .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT, null));
        assertThrows(IllegalArgumentException.class, () -> runRuntimeDataManager.getPipelineRunRuntimeData(RUN_ID,
            RunSyncRuntimeDataType.NF_TRACE, null));
    }

    @Test//(expected = .class)
    public void getPipelineRunRuntimeDataShouldFailIfExtractorDoesntDefinedTest() {
        final PipelineRunRuntimeDataManager runRuntimeDataManager = new PipelineRunRuntimeDataManager(
                preferenceManager, storageManager, Collections.emptyList());
        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
            .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT,
                Collections.singletonMap(
                    RunSyncRuntimeDataType.NF_TRACE,
                    new RunSyncRuntimeDataConfigEntry(S3_STORAGE_PATH + FOLDER_STORAGE_PREFIX, DATA_PATH_PREFIX, null)))
            );
        assertThrows(IllegalArgumentException.class, () -> runRuntimeDataManager.getPipelineRunRuntimeData(RUN_ID,
            RunSyncRuntimeDataType.NF_TRACE, null));
    }

    @Test
    public void getPipelineRunRuntimeDataShouldFailIfDataFileIsMissingTest() {
        // A task whose files are not synced yet: the storage read fails, and no data is returned
        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
            .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT,
                Collections.singletonMap(
                    RunSyncRuntimeDataType.NF_TRACE,
                    new RunSyncRuntimeDataConfigEntry(S3_STORAGE_PATH + FOLDER_STORAGE_PREFIX, DATA_PATH_PREFIX, null)))
            );
        final DataStorageManager dataStorageManagerMock = Mockito.mock(DataStorageManager.class);
        final S3bucketDataStorage storage = new S3bucketDataStorage();
        storage.setId(STORAGE_ID);
        storage.setPath(STORAGE_PATH);
        Mockito.when(dataStorageManagerMock.loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX)))
                .thenReturn(storage);
        Mockito.when(dataStorageManagerMock.getStreamingContent(
            Mockito.eq(STORAGE_ID), Mockito.eq(S3_TRACE_FILE_FULL_PATH), Mockito.eq(null))
        ).thenThrow(new IllegalArgumentException("The specified key does not exist."));

        final PipelineRunNextflowTraceDataExtractor extractorMock =
                Mockito.mock(PipelineRunNextflowTraceDataExtractor.class);
        Mockito.when(extractorMock.getDataType()).thenReturn(RunSyncRuntimeDataType.NF_TRACE);
        Mockito.when(extractorMock.getDataFilePath(Mockito.any())).thenReturn(TRACE_TXT);

        final PipelineRunRuntimeDataManager runRuntimeDataManager = new PipelineRunRuntimeDataManager(
                preferenceManager, dataStorageManagerMock, Collections.singletonList(extractorMock));
        assertThrows(IllegalArgumentException.class, () -> runRuntimeDataManager.getPipelineRunRuntimeData(RUN_ID,
            RunSyncRuntimeDataType.NF_TRACE, null));
        Mockito.verify(extractorMock, Mockito.never()).parseData(Mockito.any(), Mockito.any());
    }

    @Test
    public void getPipelineRunRuntimeDataShouldCallExtractorAndStorageManagerWithRightDataTest() {
        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
            .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT,
                Collections.singletonMap(
                    RunSyncRuntimeDataType.NF_TRACE,
                    new RunSyncRuntimeDataConfigEntry(S3_STORAGE_PATH + FOLDER_STORAGE_PREFIX, DATA_PATH_PREFIX, null)))
            );
        DataStorageManager dataStorageManagerMock = Mockito.mock(DataStorageManager.class);
        S3bucketDataStorage storage = new S3bucketDataStorage();
        storage.setId(STORAGE_ID);
        storage.setPath(STORAGE_PATH);

        Mockito.when(dataStorageManagerMock.loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX)))
                .thenReturn(storage);
        Mockito.when(dataStorageManagerMock.getStreamingContent(
            Mockito.eq(STORAGE_ID), Mockito.eq(S3_TRACE_FILE_FULL_PATH), Mockito.eq(null))
        ).thenReturn(
            new DataStorageStreamingContent(
                new ByteArrayInputStream(StringUtils.EMPTY.getBytes(StandardCharsets.UTF_8)), TRACE_TXT
            )
        );

        PipelineRunNextflowTraceDataExtractor extractorMock = Mockito.mock(PipelineRunNextflowTraceDataExtractor.class);
        Mockito.when(extractorMock.getDataType()).thenReturn(RunSyncRuntimeDataType.NF_TRACE);
        Mockito.when(extractorMock.getDataFilePath(Mockito.any())).thenReturn(TRACE_TXT);

        final PipelineRunRuntimeDataManager runRuntimeDataManager = new PipelineRunRuntimeDataManager(
                preferenceManager, dataStorageManagerMock, Collections.singletonList(extractorMock));
        runRuntimeDataManager.getPipelineRunRuntimeData(RUN_ID, RunSyncRuntimeDataType.NF_TRACE, null);

        Mockito.verify(extractorMock, Mockito.times(1)).getDataType();
        Mockito.verify(dataStorageManagerMock, Mockito.times(1))
                .loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX));

        Mockito.verify(dataStorageManagerMock, Mockito.times(1))
                .getStreamingContent(Mockito.eq(STORAGE_ID),
                        Mockito.eq(S3_TRACE_FILE_FULL_PATH), Mockito.eq(null));

    }

    @Test
    public void getPipelineRunRuntimeDataShouldCallExtractorAndStorageManagerWithRightDataForNfTaskTest() {
        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
                .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT,
                        Collections.singletonMap(
                                RunSyncRuntimeDataType.NF_TASK,
                                new RunSyncRuntimeDataConfigEntry(
                                        S3_STORAGE_PATH + FOLDER_STORAGE_PREFIX, DATA_PATH_PREFIX,
                                        RunSyncRuntimeEvalType.HASH
                                )
                        )
                    )
            );
        DataStorageManager dataStorageManagerMock = Mockito.mock(DataStorageManager.class);
        S3bucketDataStorage storage = new S3bucketDataStorage();
        storage.setId(STORAGE_ID);
        storage.setPath(STORAGE_PATH);

        Mockito.when(dataStorageManagerMock.loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX)))
                .thenReturn(storage);
        Mockito.when(dataStorageManagerMock.getStreamingContent(
                Mockito.eq(STORAGE_ID), Mockito.eq(S3_COMMAND_FILE_FULL_PATH), Mockito.eq(null))
        ).thenReturn(
                new DataStorageStreamingContent(
                        new ByteArrayInputStream(StringUtils.EMPTY.getBytes(StandardCharsets.UTF_8)), COMMAND_TXT
                )
        );

        PipelineRunNextflowTaskDataExtractor extractorMock = Mockito.mock(PipelineRunNextflowTaskDataExtractor.class);
        Mockito.when(extractorMock.getDataType()).thenReturn(RunSyncRuntimeDataType.NF_TASK);
        Mockito.when(extractorMock.getDataFilePath(Mockito.any())).thenReturn(COMMAND_TXT);

        final PipelineRunRuntimeDataManager runRuntimeDataManager = new PipelineRunRuntimeDataManager(
                preferenceManager, dataStorageManagerMock, Collections.singletonList(extractorMock));
        runRuntimeDataManager.getPipelineRunRuntimeData(RUN_ID, RunSyncRuntimeDataType.NF_TASK,
                Collections.singletonMap(HASH_PARAMETER, NF_TASK_HASH));

        Mockito.verify(extractorMock, Mockito.times(1)).getDataType();
        Mockito.verify(dataStorageManagerMock, Mockito.times(1))
                .loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX));

        Mockito.verify(dataStorageManagerMock, Mockito.times(1))
                .getStreamingContent(Mockito.eq(STORAGE_ID),
                        Mockito.eq(S3_COMMAND_FILE_FULL_PATH), Mockito.eq(null));

    }

    @Test
    public void getPipelineRunRuntimeDataShouldCallExtractorAndStorageManagerWithRightDataForNfTaskTest2() {
        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
                .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT,
                                Collections.singletonMap(
                                        RunSyncRuntimeDataType.NF_TASK,
                                        new RunSyncRuntimeDataConfigEntry(
                                                S3_STORAGE_PATH + FOLDER_STORAGE_PREFIX, DATA_PATH_PREFIX,
                                                RunSyncRuntimeEvalType.WORKDIR
                                        )
                                )
                        )
            );
        DataStorageManager dataStorageManagerMock = Mockito.mock(DataStorageManager.class);
        S3bucketDataStorage storage = new S3bucketDataStorage();
        storage.setId(STORAGE_ID);
        storage.setPath(STORAGE_PATH);

        Mockito.when(dataStorageManagerMock.loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX)))
                .thenReturn(storage);
        Mockito.when(dataStorageManagerMock.getStreamingContent(
                Mockito.eq(STORAGE_ID), Mockito.eq(S3_COMMAND_FILE_FULL_PATH), Mockito.eq(null))
        ).thenReturn(
                new DataStorageStreamingContent(
                        new ByteArrayInputStream(StringUtils.EMPTY.getBytes(StandardCharsets.UTF_8)), COMMAND_TXT
                )
        );

        PipelineRunNextflowTaskDataExtractor extractorMock = Mockito.mock(PipelineRunNextflowTaskDataExtractor.class);
        Mockito.when(extractorMock.getDataType()).thenReturn(RunSyncRuntimeDataType.NF_TASK);
        Mockito.when(extractorMock.getDataFilePath(Mockito.any())).thenReturn(COMMAND_TXT);

        final PipelineRunRuntimeDataManager runRuntimeDataManager = new PipelineRunRuntimeDataManager(
                preferenceManager, dataStorageManagerMock, Collections.singletonList(extractorMock));
        runRuntimeDataManager.getPipelineRunRuntimeData(RUN_ID, RunSyncRuntimeDataType.NF_TASK,
                Collections.singletonMap(WORKDIR_PARAMETER, STORAGE_PATH + "/" + S3_COMMAND_FILE_DIR_FULL_PATH));

        Mockito.verify(extractorMock, Mockito.times(1)).getDataType();
        Mockito.verify(dataStorageManagerMock, Mockito.times(1))
                .loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX));

        Mockito.verify(dataStorageManagerMock, Mockito.times(1))
                .getStreamingContent(Mockito.eq(STORAGE_ID),
                        Mockito.eq(S3_COMMAND_FILE_FULL_PATH), Mockito.eq(null));

    }

    @Test
    public void resolvePipelineRunRuntimeDataShouldMarkTheRunFolderAsNotRequestedTest() {
        final PipelineRunRuntimeDataManager manager = nfTaskManager(RunSyncRuntimeEvalType.HASH);

        final PipelineRunRuntimeDataManager.RuntimeDataLocation location = manager.resolvePipelineRunRuntimeData(
                RUN_ID, RunSyncRuntimeDataType.NF_TASK, Collections.singletonMap(HASH_PARAMETER, NF_TASK_HASH));

        assertFalse(location.isRequestedPath());
        assertEquals(S3_COMMAND_FILE_FULL_PATH, location.getPath());
    }

    @Test
    public void resolvePipelineRunRuntimeDataShouldMarkTheWorkdirAsRequestedTest() {
        // The work directory is a path of the request: the ACL layer checks the storage access for it
        final PipelineRunRuntimeDataManager manager = nfTaskManager(RunSyncRuntimeEvalType.WORKDIR);

        final PipelineRunRuntimeDataManager.RuntimeDataLocation location = manager.resolvePipelineRunRuntimeData(
                RUN_ID, RunSyncRuntimeDataType.NF_TASK,
                Collections.singletonMap(WORKDIR_PARAMETER, STORAGE_PATH + "/" + S3_COMMAND_FILE_DIR_FULL_PATH));

        assertTrue(location.isRequestedPath());
        assertEquals(S3_COMMAND_FILE_FULL_PATH, location.getPath());
    }

    @Test
    public void resolvePipelineRunRuntimeDataShouldFailForAHashThatIsNotATaskHashTest() {
        // The hash is a part of the path in the run folder: '..' or another folder must not reach other files
        final PipelineRunRuntimeDataManager manager = nfTaskManager(RunSyncRuntimeEvalType.HASH);

        for (final String hash : Arrays.asList("../../2/prefix/aa/123asd", "aa/123asd/../../x", "aa", "aa/12 3")) {
            assertThrows(IllegalArgumentException.class, () -> manager.resolvePipelineRunRuntimeData(
                    RUN_ID, RunSyncRuntimeDataType.NF_TASK, Collections.singletonMap(HASH_PARAMETER, hash)));
        }
    }

    private PipelineRunRuntimeDataManager nfTaskManager(final RunSyncRuntimeEvalType evalType) {
        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
                .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT, Collections.singletonMap(
                        RunSyncRuntimeDataType.NF_TASK,
                        new RunSyncRuntimeDataConfigEntry(S3_STORAGE_PATH + FOLDER_STORAGE_PREFIX, DATA_PATH_PREFIX,
                                evalType))));
        final DataStorageManager dataStorageManagerMock = Mockito.mock(DataStorageManager.class);
        final S3bucketDataStorage storage = new S3bucketDataStorage();
        storage.setId(STORAGE_ID);
        storage.setPath(STORAGE_PATH);
        Mockito.when(dataStorageManagerMock.loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX)))
                .thenReturn(storage);
        final PipelineRunNextflowTaskDataExtractor extractorMock =
                Mockito.mock(PipelineRunNextflowTaskDataExtractor.class);
        Mockito.when(extractorMock.getDataType()).thenReturn(RunSyncRuntimeDataType.NF_TASK);
        Mockito.when(extractorMock.getDataFilePath(Mockito.any())).thenReturn(COMMAND_TXT);
        return new PipelineRunRuntimeDataManager(preferenceManager, dataStorageManagerMock,
                Collections.singletonList(extractorMock));
    }

    @Test
    public void resolvePipelineRunRuntimeDataShouldFailForAWorkdirWithParentFoldersTest() {
        // The storage access is checked for the storage of the path, so '..' must not lead to another one
        final PipelineRunRuntimeDataManager manager = nfTaskManager(RunSyncRuntimeEvalType.WORKDIR);

        assertThrows(IllegalArgumentException.class, () -> manager.resolvePipelineRunRuntimeData(
                RUN_ID, RunSyncRuntimeDataType.NF_TASK,
                Collections.singletonMap(WORKDIR_PARAMETER, STORAGE_PATH + "/../other/work/aa/123asd")));
    }

    @Test
    public void resolvePipelineRunRuntimeDataShouldIgnoreTheHashOfTheTraceTest() {
        // The trace file is one per run: a hash of the request does not become a part of its path
        Mockito.when(preferenceManager.getPreference(Mockito.eq(SystemPreferences.LAUNCH_RUN_SYNC_RUNTIME_DATA)))
                .thenReturn(new RunSyncRuntimeDataConfig(SYNC_TIMEOUT, Collections.singletonMap(
                        RunSyncRuntimeDataType.NF_TRACE,
                        new RunSyncRuntimeDataConfigEntry(S3_STORAGE_PATH + FOLDER_STORAGE_PREFIX, DATA_PATH_PREFIX,
                                null))));
        final DataStorageManager dataStorageManagerMock = Mockito.mock(DataStorageManager.class);
        final S3bucketDataStorage storage = new S3bucketDataStorage();
        storage.setId(STORAGE_ID);
        storage.setPath(STORAGE_PATH);
        Mockito.when(dataStorageManagerMock.loadByPathOrId(Mockito.startsWith(STORAGE_PATH + FOLDER_STORAGE_PREFIX)))
                .thenReturn(storage);
        final PipelineRunNextflowTraceDataExtractor extractorMock =
                Mockito.mock(PipelineRunNextflowTraceDataExtractor.class);
        Mockito.when(extractorMock.getDataType()).thenReturn(RunSyncRuntimeDataType.NF_TRACE);
        Mockito.when(extractorMock.getDataFilePath(Mockito.any())).thenReturn(TRACE_TXT);
        final PipelineRunRuntimeDataManager manager = new PipelineRunRuntimeDataManager(preferenceManager,
                dataStorageManagerMock, Collections.singletonList(extractorMock));

        final PipelineRunRuntimeDataManager.RuntimeDataLocation location = manager.resolvePipelineRunRuntimeData(
                RUN_ID, RunSyncRuntimeDataType.NF_TRACE, Collections.singletonMap(HASH_PARAMETER, "../../2/prefix"));

        assertEquals(S3_TRACE_FILE_FULL_PATH, location.getPath());
        assertFalse(location.isRequestedPath());
    }
}
