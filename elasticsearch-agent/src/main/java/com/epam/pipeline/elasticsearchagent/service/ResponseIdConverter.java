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
import org.apache.commons.lang3.math.NumberUtils;

public interface ResponseIdConverter {

    default Long getId(BulkItemResponse response) {
        return getId(response.getIndex(), response.getId());
    }

    /**
     * Returns the id of the entity whose events produced the document {@code id} of the index {@code index}.
     */
    default Long getId(String index, String id) {
        if (NumberUtils.isDigits(id)) {
            return Long.parseLong(id);
        }
        throw new IllegalArgumentException(
                String.format("Failed to read id from string: %s", id));
    }
}
