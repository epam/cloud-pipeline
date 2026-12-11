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

package com.epam.pipeline.elasticsearchagent.model.status;

import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;

/**
 * What a search service needs to update the file index of a storage in place.
 */
@Value
@Builder(toBuilder = true)
public class StorageIndexState {
    /** The index behind the storage's alias, as recorded when it was built. */
    String indexName;
    /** The hash of the mapping the index was built with. */
    String mappingHash;
    /** The start of the pass not finished yet: its documents written before it are swept in the end. */
    LocalDateTime passStarted;
    /** Where the listing of the pass not finished yet got. */
    String listingPosition;
}
