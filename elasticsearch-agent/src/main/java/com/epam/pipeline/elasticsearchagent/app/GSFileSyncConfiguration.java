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
package com.epam.pipeline.elasticsearchagent.app;

import java.time.Duration;
import com.epam.pipeline.elasticsearchagent.utils.FileIndexSettings;
import com.epam.pipeline.elasticsearchagent.utils.IndexShards;
import com.epam.pipeline.elasticsearchagent.utils.StorageFilter;
import com.epam.pipeline.elasticsearchagent.utils.StorageIndexCleanup;
import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearchagent.service.ObjectStorageFileManager;
import com.epam.pipeline.elasticsearchagent.service.ObjectStorageIndex;
import com.epam.pipeline.elasticsearchagent.service.impl.*;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.search.SearchDocumentType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(value = "sync.gs-file.disable", matchIfMissing = true, havingValue = "false")
public class GSFileSyncConfiguration {

    @Value("${sync.index.common.prefix}")
    private String indexPrefix;

    @Value("${sync.gs-file.index.name}")
    private String indexName;

    @Value("${sync.gs-file.index.mapping}")
    private String indexSettingsPath;

    @Value("${sync.gs-file.bulk.insert.size:1000}")
    private Integer bulkInsertSize;

    @Value("${sync.gs-file.storage.exclude.metadata.key:Billing status}")
    private String storageExcludeKey;

    @Value("${sync.gs-file.storage.exclude.metadata.value:Exclude}")
    private String storageExcludeValue;

    @Bean
    public ObjectStorageFileManager gsFileManager() {
        return new GsBucketFileManager();
    }

    @Bean
    public ObjectStorageIndex gsFileSynchronizer(
            final CloudPipelineAPIClient apiClient,
            final ElasticsearchServiceClient esClient,
            final ElasticIndexService indexService,
            final @Qualifier("gsFileManager") ObjectStorageFileManager gsFileManager,
            final @Value("${sync.gs-file.index.threads:4}") int indexThreads,
            final @Value("${sync.file.bulk.concurrent.requests:2}") int bulkConcurrentRequests,
            final @Value("${sync.file.min.reindex.minutes:60}") long minReindexMinutes,
            final @Value("${sync.file.index.cleanup:true}") boolean indexCleanup,
            final @Value(StorageIndexCleanup.MIN_AGE_HOURS) long indexCleanupMinAgeHours,
            final IndexShards indexShards,
            final FileIndexSettings fileIndexSettings,
            final StorageFilter storageFilter) {
        final ObjectStorageIndexImpl index = new ObjectStorageIndexImpl(apiClient, esClient, indexService,
                gsFileManager, indexPrefix + indexName,
                indexSettingsPath, bulkInsertSize, DataStorageType.GS, SearchDocumentType.GS_FILE,
                false,
                storageExcludeKey, storageExcludeValue);
        index.setIndexThreads(indexThreads);
        index.setBulkConcurrentRequests(bulkConcurrentRequests);
        index.setMinReindexAge(Duration.ofMinutes(minReindexMinutes));
        index.setIndexCleanup(indexCleanup);
        index.setIndexCleanupMinAge(Duration.ofHours(indexCleanupMinAgeHours));
        index.setIndexShards(indexShards);
        index.setFileIndexSettings(fileIndexSettings);
        index.setStorageFilter(storageFilter);
        return index;
    }

}
