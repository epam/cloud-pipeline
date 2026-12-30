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
package com.epam.pipeline.elasticsearchagent.app;

import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class StorageFilterConfiguration {

    /** The storages of its file types the service takes, for every file type. */
    @Bean
    public StorageFilter fileStorageFilter(final @Value(StorageFilter.MIN_DOCUMENTS) String minDocuments,
                                           final @Value(StorageFilter.MAX_DOCUMENTS) String maxDocuments,
                                           final @Value(StorageFilter.INCLUDE_METADATA) String include,
                                           final @Value(StorageFilter.EXCLUDE_METADATA) String exclude,
                                           final @Value(StorageFilter.UNSIZED) String unsized) {
        final StorageFilter filter = StorageFilter.of(minDocuments, maxDocuments, include, exclude, unsized);
        log.info("The file types of this search service index {}", filter);
        return filter;
    }
}
