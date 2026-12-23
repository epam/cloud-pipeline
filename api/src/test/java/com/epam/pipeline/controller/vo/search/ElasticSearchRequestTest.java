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

package com.epam.pipeline.controller.vo.search;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ElasticSearchRequestTest {

    @Test
    public void shouldEscapeSlashesInQuery() {
        assertEquals("folder\\/file.txt", queryOf("folder/file.txt"));
        assertEquals("\\/jo.n\\/", queryOf("/jo.n/"));
    }

    @Test
    public void shouldKeepEscapedSlashesAndOtherQueries() {
        assertEquals("folder\\/file.txt", queryOf("folder\\/file.txt"));
        assertEquals("file.txt AND size:[1 TO 5]", queryOf("file.txt AND size:[1 TO 5]"));
    }

    private static String queryOf(final String query) {
        final ElasticSearchRequest request = new ElasticSearchRequest();
        request.setQuery(query);
        return request.getQuery();
    }
}
