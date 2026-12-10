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
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class IndexRefreshTest {

    private static final String INDEX = "abcde-cp-s3-file-1";

    private final ElasticsearchServiceClient client = mock(ElasticsearchServiceClient.class);

    @Test
    void shouldDisableRefreshAndNotFailWhenItCannot() {
        IndexRefresh.disable(client, INDEX);
        verify(client).updateRefreshInterval(INDEX, "-1");

        doThrow(new IllegalStateException("not acknowledged")).when(client).updateRefreshInterval(INDEX, "-1");
        IndexRefresh.disable(client, INDEX);
    }

    @Test
    void shouldRestoreRefreshThenRefreshAndFailWhenItCannot() {
        IndexRefresh.restore(client, INDEX);

        final InOrder order = inOrder(client);
        order.verify(client).updateRefreshInterval(INDEX, null);
        order.verify(client).refreshIndex(INDEX);

        doThrow(new IllegalStateException("not acknowledged")).when(client).updateRefreshInterval(INDEX, null);
        assertThrows(IllegalStateException.class, () -> IndexRefresh.restore(client, INDEX));
    }
}
