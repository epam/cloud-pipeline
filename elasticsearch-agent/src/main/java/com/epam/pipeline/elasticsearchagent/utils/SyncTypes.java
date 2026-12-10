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

package com.epam.pipeline.elasticsearchagent.utils;

import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import com.epam.pipeline.entity.search.SearchDocumentType;

import java.util.EnumMap;
import java.util.Map;

/**
 * The names the synchronizers record their status under: search document types,
 * plus {@link #NFS_FILE_OBSERVER} for the incremental NFS updates.
 */
public final class SyncTypes {

    public static final String NFS_FILE_OBSERVER = "NFS_FILE_OBSERVER";

    private static final Map<PipelineEvent.ObjectType, SearchDocumentType> ENTITY_TYPES =
            new EnumMap<>(PipelineEvent.ObjectType.class);

    static {
        ENTITY_TYPES.put(PipelineEvent.ObjectType.PIPELINE, SearchDocumentType.PIPELINE);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.PIPELINE_CODE, SearchDocumentType.PIPELINE_CODE);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.RUN, SearchDocumentType.PIPELINE_RUN);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.NFS, SearchDocumentType.NFS_STORAGE);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.S3, SearchDocumentType.S3_STORAGE);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.AZ, SearchDocumentType.AZ_BLOB_STORAGE);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.GS, SearchDocumentType.GS_STORAGE);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.TOOL, SearchDocumentType.TOOL);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.FOLDER, SearchDocumentType.FOLDER);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.TOOL_GROUP, SearchDocumentType.TOOL_GROUP);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.DOCKER_REGISTRY, SearchDocumentType.DOCKER_REGISTRY);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.ISSUE, SearchDocumentType.ISSUE);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.METADATA_ENTITY, SearchDocumentType.METADATA_ENTITY);
        ENTITY_TYPES.put(PipelineEvent.ObjectType.CONFIGURATION, SearchDocumentType.CONFIGURATION);
    }

    private SyncTypes() {
        // no-op
    }

    public static String of(final PipelineEvent.ObjectType objectType) {
        final SearchDocumentType documentType = ENTITY_TYPES.get(objectType);
        return documentType == null ? objectType.name() : documentType.name();
    }
}
