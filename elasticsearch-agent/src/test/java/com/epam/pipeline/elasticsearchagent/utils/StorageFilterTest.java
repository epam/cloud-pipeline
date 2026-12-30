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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageFilterTest {

    private static final long FIVE_MILLION = 5_000_000L;
    private static final long FIFTY_MILLION = 50_000_000L;

    @Test
    void shouldTakeEveryStorageByDefault() {
        final StorageFilter filter = StorageFilter.of(0, "", "", "", "");

        assertTrue(filter.isAll());
        assertEquals(StorageFilter.ALL, filter);
        assertTrue(filter.takesDocuments(null));
        assertTrue(filter.takesDocuments(Long.MAX_VALUE));
        assertEquals("all storages", filter.toString());
    }

    @Test
    void shouldTakeTheRangeFromItsMinToBeforeItsMax() {
        final StorageFilter filter = StorageFilter.of(FIVE_MILLION, String.valueOf(FIFTY_MILLION), null, null, null);

        assertFalse(filter.takesDocuments(FIVE_MILLION - 1));
        assertTrue(filter.takesDocuments(FIVE_MILLION));
        assertTrue(filter.takesDocuments(FIFTY_MILLION - 1));
        assertFalse(filter.takesDocuments(FIFTY_MILLION));
        assertFalse(filter.isAll());
    }

    @Test
    void shouldTakeTheUnsizedStoragesWhenTheRangeStartsAtZeroUnlessSet() {
        assertTrue(StorageFilter.of(0, String.valueOf(FIVE_MILLION), null, null, null).takesDocuments(null));
        assertFalse(StorageFilter.of(FIVE_MILLION, null, null, null, null).takesDocuments(null));
        assertFalse(StorageFilter.of(0, String.valueOf(FIVE_MILLION), null, null, "false").takesDocuments(null));
        assertTrue(StorageFilter.of(FIVE_MILLION, null, null, null, "true").takesDocuments(null));
    }

    @Test
    void shouldHaveNoUpperBoundWithoutAMax() {
        final StorageFilter filter = StorageFilter.of(FIFTY_MILLION, " ", null, null, null);

        assertNull(filter.getMaxDocuments());
        assertTrue(filter.takesDocuments(Long.MAX_VALUE));
        assertEquals("the storages with 50000000 or more documents", filter.toString());
    }

    @Test
    void shouldReadTheAttributes() {
        final StorageFilter filter = StorageFilter.of(0, null, "Search group = large", "Owner=bob", null);

        assertEquals(new StorageFilter.Attribute("Search group", "large"), filter.getInclude());
        assertEquals(new StorageFilter.Attribute("Owner", "bob"), filter.getExclude());
        assertFalse(filter.isAll());
        assertEquals("the storages with 0 or more documents, or none recorded yet, with Search group=large, "
                + "without Owner=bob", filter.toString());
    }

    @Test
    void shouldRejectAWrongRangeOrAttribute() {
        assertThrows(IllegalArgumentException.class,
            () -> StorageFilter.of(FIVE_MILLION, String.valueOf(FIVE_MILLION), null, null, null));
        assertThrows(NumberFormatException.class, () -> StorageFilter.of(0, "5M", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> StorageFilter.of(0, null, "large", null, null));
        assertThrows(IllegalArgumentException.class, () -> StorageFilter.of(0, null, "=large", null, null));
        assertThrows(IllegalArgumentException.class, () -> StorageFilter.of(0, null, null, "group=", null));
    }

    @Test
    void shouldRejectANegativeMinAndAWrongUnsized() {
        assertThrows(IllegalArgumentException.class, () -> StorageFilter.of(-1, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> StorageFilter.of(0, null, null, null, "yes"));
        assertTrue(StorageFilter.of(0, null, null, null, " TRUE ").isUnsized());
    }

    @Test
    void shouldReadAnEmptyMinAsZero() {
        assertEquals(StorageFilter.ALL, StorageFilter.of(" ", "", "", "", ""));
        assertEquals(FIVE_MILLION, StorageFilter.of(" 5000000 ", null, null, null, null).getMinDocuments());
    }
}
