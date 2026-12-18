/*
 * Copyright 2025 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.elasticsearch.model;

public interface BulkItemResponse {
    boolean isFailed();
    String getId();
    String getFailureMessage();
    String getIndex();

    /**
     * @return the HTTP status of a failed item, e.g. 400 for a mapping error or 429 for a rejection,
     *         or {@code null} if the item did not fail
     */
    Integer getFailureStatus();
}
