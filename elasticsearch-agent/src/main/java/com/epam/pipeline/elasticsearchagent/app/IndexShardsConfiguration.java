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

import com.epam.pipeline.elasticsearchagent.utils.FileIndexSettings;
import com.epam.pipeline.elasticsearchagent.utils.IndexShards;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class IndexShardsConfiguration {

    /** The shards of a new storage file index, for every file type. */
    @Bean
    public IndexShards fileIndexShards(final @Value(IndexShards.DOCUMENTS_PER_SHARD) long documentsPerShard,
                                       final @Value(IndexShards.MAX_SHARDS) int maxShards) {
        return new IndexShards(documentsPerShard, maxShards);
    }

    /** How often the writes of the storage file indexes go to the disk, for every file type. */
    @Bean
    public FileIndexSettings fileIndexSettings(final @Value(FileIndexSettings.REFRESH_INTERVAL) String refreshInterval,
                                               final @Value(FileIndexSettings.TRANSLOG_DURABILITY) String durability,
                                               final @Value(FileIndexSettings.TRANSLOG_SYNC_INTERVAL)
                                                   String syncInterval,
                                               final @Value(FileIndexSettings.IN_PLACE_REFRESH_DISABLED)
                                                   boolean inPlaceRefreshDisabled) {
        final FileIndexSettings settings = FileIndexSettings.of(refreshInterval, durability, syncInterval,
                inPlaceRefreshDisabled);
        log.info("The storage file indexes get {}", settings);
        return settings;
    }
}
