/*
 * Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;
import java.time.LocalDateTime;
import java.util.List;

public interface BulkResponsePostProcessor {

    /**
     * Handles the items of a bulk response that belong to one entity: deletes the entity's events if all its
     * items are indexed, and counts a failed attempt for the entity otherwise.
     *
     * @return {@code true} if all the items of the entity are indexed
     */
    boolean postProcessResponse(List<BulkItemResponse> items,
                                List<PipelineEvent.ObjectType> objectType,
                                Long entityId,
                                LocalDateTime syncStart);

    /**
     * Counts a failed attempt to index an entity, when its document could not be sent at all.
     */
    void postProcessFailure(List<PipelineEvent.ObjectType> objectType,
                            Long entityId,
                            LocalDateTime syncStart,
                            String message);

    /**
     * Counts a failed attempt to load an entity from the API, so that no document could be built for it. As the API
     * also answers with errors during its own outages, such a failure needs a period as well as attempts before the
     * events of the entity are deleted, unless the entity blocks its type.
     *
     * @param blocksType the events of the entity fill the whole chunk of its type, so that no other entity of the
     *                   type is indexed while they stay
     */
    void postProcessLoadFailure(List<PipelineEvent.ObjectType> objectTypes,
                                Long entityId,
                                LocalDateTime syncStart,
                                String message,
                                boolean blocksType);
}
