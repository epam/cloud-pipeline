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

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.model.DeleteRequest;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearchagent.model.PipelineEvent;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;
import java.util.function.BiConsumer;

public interface EventToRequestConverter {

    String INDEX_TYPE = "_doc";
    String DATE_PATTERN = "yyyy-MM-dd HH:mm:ss.SSS";
    /** In the JVM zone, as the shared date format it replaces; a formatter is thread-safe. */
    DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern(DATE_PATTERN).withZone(ZoneId.systemDefault());

    String getIndexPrefix();
    String getIndexName();

    default String buildIndexName() {
        return getIndexPrefix() + getIndexName();
    }

    List<DocWriteRequest> convertEventsToRequest(List<PipelineEvent> events,
                                                 String indexName);

    /**
     * Converts the events as {@link #convertEventsToRequest(List, String)} does, and passes each entity that cannot
     * be loaded ({@link com.epam.pipeline.elasticsearchagent.exception.EntityLoadException}) to
     * {@code loadFailureHandler}, with its ID and the error, rather than leaving it out without a trace.
     */
    default List<DocWriteRequest> convertEventsToRequest(List<PipelineEvent> events,
                                                         String indexName,
                                                         BiConsumer<Long, String> loadFailureHandler) {
        return convertEventsToRequest(events, indexName);
    }

    default DeleteRequest createDeleteRequest(final PipelineEvent event, final String indexName,
                                              final ElasticStackVersion version) {
        return new DeleteRequest(indexName, INDEX_TYPE, String.valueOf(event.getObjectId()), version);
    }

    default String parseDataToString(Date date) {
        if (date == null) {
            return null;
        }
        return DATE_FORMATTER.format(Instant.ofEpochMilli(date.getTime()));
    }

}
