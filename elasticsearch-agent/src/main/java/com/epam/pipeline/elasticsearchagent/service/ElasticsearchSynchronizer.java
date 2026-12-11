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
package com.epam.pipeline.elasticsearchagent.service;

import java.time.LocalDateTime;

public interface ElasticsearchSynchronizer {

    String DOC_TYPE_FIELD = "doc_type";
    void synchronize(LocalDateTime lastSyncTime, LocalDateTime syncStart);

    /**
     * @return the name the synchronizer records its indexing status under, a search document type mostly
     */
    default String getSyncType() {
        return getClass().getSimpleName();
    }

    /**
     * @return whether the synchronizer indexes the files of storages: a long pass, run on its own schedule
     */
    default boolean isFileSynchronizer() {
        return false;
    }
}
