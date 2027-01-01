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

import com.epam.pipeline.elasticsearchagent.service.ElasticsearchServiceClient;
import lombok.extern.slf4j.Slf4j;

/**
 * A new storage file index is built with its refresh disabled: Elasticsearch doesn't make each bulk searchable
 * while nothing searches the index yet. The refresh is restored, and the index refreshed, before the alias is
 * switched to it. An in-place pass may disable it too, until the pass ends.
 */
@Slf4j
public final class IndexRefresh {

    /** The refresh interval of an index whose refresh is disabled. */
    public static final String DISABLED = "-1";

    private IndexRefresh() {
        // no-op
    }

    /**
     * Disables the refresh of an index; a failure only makes the pass slower, so it is logged.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public static void disable(final ElasticsearchServiceClient client, final String indexName) {
        try {
            client.updateRefreshInterval(indexName, DISABLED);
        } catch (RuntimeException e) {
            log.warn("Failed to disable the refresh of index {}: {}", indexName, e.getMessage());
        }
    }

    /**
     * Restores the default refresh of an index and refreshes it. A failure fails the storage: an index without
     * refresh would never show its documents.
     */
    public static void restore(final ElasticsearchServiceClient client, final String indexName) {
        restore(client, indexName, null);
    }

    /**
     * @param refreshInterval the interval the index gets, or {@code null} for the default of Elasticsearch
     */
    public static void restore(final ElasticsearchServiceClient client, final String indexName,
                               final String refreshInterval) {
        client.updateRefreshInterval(indexName, refreshInterval);
        client.refreshIndex(indexName);
    }
}
