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

package com.epam.pipeline.elasticsearch.model.v7.action.bulk;

import org.junit.jupiter.api.Test;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.opensearch.core.bulk.OperationType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BulkItemResponseV7Test {

    private static final String INDEX = "cp-pipeline-run";
    private static final int CREATED = 201;
    private static final int TOO_MANY_REQUESTS = 429;

    @Test
    void shouldReturnStatusOfFailedItem() {
        final BulkItemResponseV7 item = new BulkItemResponseV7(BulkResponseItem.of(b -> b
                .operationType(OperationType.Index).index(INDEX).id("1").status(TOO_MANY_REQUESTS)
                .error(e -> e.type("es_rejected_execution_exception").reason("rejected"))));

        assertEquals(TOO_MANY_REQUESTS, (int) item.getFailureStatus());
    }

    @Test
    void shouldReturnNoStatusForIndexedItem() {
        final BulkItemResponseV7 item = new BulkItemResponseV7(BulkResponseItem.of(b -> b
                .operationType(OperationType.Index).index(INDEX).id("1").status(CREATED)));

        assertNull(item.getFailureStatus());
    }
}
