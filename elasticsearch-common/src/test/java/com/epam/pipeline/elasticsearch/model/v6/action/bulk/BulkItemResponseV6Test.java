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

package com.epam.pipeline.elasticsearch.model.v6.action.bulk;

import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BulkItemResponseV6Test {

    private static final String INDEX = "cp-pipeline-run";
    private static final int BAD_REQUEST = 400;

    @Test
    void shouldReturnStatusOfFailedItem() {
        final BulkItemResponseV6 item = new BulkItemResponseV6(new BulkItemResponse(1, DocWriteRequest.OpType.INDEX,
                new BulkItemResponse.Failure(INDEX, "_doc", "1", new IllegalArgumentException("mapping"))));

        assertEquals(BAD_REQUEST, (int) item.getFailureStatus());
    }

    @Test
    void shouldReturnNoStatusForIndexedItem() {
        final ShardId shardId = new ShardId(new Index(INDEX, "uuid"), 1);
        final BulkItemResponseV6 item = new BulkItemResponseV6(new BulkItemResponse(1, DocWriteRequest.OpType.INDEX,
                new IndexResponse(shardId, "_doc", "1", 1, 1, 1, true)));

        assertNull(item.getFailureStatus());
    }
}
