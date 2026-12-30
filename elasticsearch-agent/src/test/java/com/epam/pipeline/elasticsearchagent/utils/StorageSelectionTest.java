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

import com.epam.pipeline.elasticsearchagent.service.IndexStatusRecorder;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StorageSelectionTest {

    private static final List<Long> STORAGES = Arrays.asList(1L, 2L, 3L, 4L);
    private static final long SMALL = 10L;
    private static final long LARGE = 1000L;
    private static final String BOUND = "100";

    private final IndexStatusRecorder recorder = mock(IndexStatusRecorder.class);
    private final Function<StorageFilter.Attribute, Set<Long>> attributes = attribute ->
            "large".equals(attribute.getValue()) ? set(3L, 4L) : set(2L);

    @Test
    void shouldTakeEveryStorageWithTheDefaultFilter() {
        assertEquals(Optional.of(set(1L, 2L, 3L, 4L)), take(StorageFilter.ALL));
        verify(recorder, never()).lastDocuments();
    }

    @Test
    void shouldSplitTheStoragesByTheirRecordedDocuments() {
        // 1 small, 2 large, 3 and 4 never indexed
        final Map<Long, Long> documents = new HashMap<>();
        documents.put(1L, SMALL);
        documents.put(2L, LARGE);
        when(recorder.lastDocuments()).thenReturn(Optional.of(documents));

        assertEquals(Optional.of(set(1L, 3L, 4L)), take(StorageFilter.of(0, BOUND, null, null, null)));
        assertEquals(Optional.of(set(2L)), take(StorageFilter.of(Long.parseLong(BOUND), null, null, null, null)));
    }

    @Test
    void shouldTakeTheStoragesWithAnAttributeAndWithoutAnother() {
        assertEquals(Optional.of(set(3L, 4L)), take(StorageFilter.of(0, null, "group=large", null, null)));
        assertEquals(Optional.of(set(1L, 3L, 4L)), take(StorageFilter.of(0, null, null, "owner=bob", null)));
        // the documents do not matter for an attribute alone
        verify(recorder, never()).lastDocuments();
    }

    @Test
    void shouldCombineTheRangeAndTheAttributes() {
        when(recorder.lastDocuments()).thenReturn(Optional.of(Collections.singletonMap(3L, LARGE)));

        assertEquals(Optional.of(set(4L)), take(StorageFilter.of(0, BOUND, "group=large", null, null)));
    }

    @Test
    void shouldTakeNothingWhenTheDocumentsCannotBeRead() {
        when(recorder.lastDocuments()).thenReturn(Optional.empty());

        assertFalse(take(StorageFilter.of(0, BOUND, null, null, null)).isPresent());
    }

    @Test
    void shouldTellWhetherAStorageIsStillTaken() {
        final StorageFilter filter = StorageFilter.of(0, BOUND, null, null, null);
        when(recorder.lastDocuments()).thenReturn(Optional.of(Collections.singletonMap(2L, LARGE)));

        assertEquals(Optional.of(true), StorageSelection.stillTaken(1L, filter, recorder));
        assertEquals(Optional.of(false), StorageSelection.stillTaken(2L, filter, recorder));
    }

    @Test
    void shouldNotTellWhetherAStorageIsStillTakenWhenTheDocumentsCannotBeRead() {
        when(recorder.lastDocuments()).thenReturn(Optional.empty());

        assertFalse(StorageSelection.stillTaken(1L, StorageFilter.of(0, BOUND, null, null, null), recorder)
                .isPresent());
        // a filter by attributes only does not read them
        assertEquals(Optional.of(true),
                StorageSelection.stillTaken(1L, StorageFilter.of(0, null, "group=large", null, null), recorder));
    }

    private Optional<Set<Long>> take(final StorageFilter filter) {
        return StorageSelection.taken(STORAGES, Function.identity(), filter, recorder, attributes);
    }

    private static Set<Long> set(final Long... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }
}
