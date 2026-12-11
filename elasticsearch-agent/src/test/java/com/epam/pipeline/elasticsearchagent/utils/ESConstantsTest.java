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

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ESConstantsTest {

    private static final Instant TIME = Instant.parse("2026-12-10T12:34:56.789Z");
    private static final int THREADS = 8;
    private static final int DATES = 2000;

    @Test
    void shouldFormatFileDatesInUtc() {
        assertEquals("2026-12-10 12:34:56.789", ESConstants.formatFileDate(TIME));
        assertEquals("2026-12-10 12:34:56.789", ESConstants.formatFileDate(Date.from(TIME)));
        assertEquals("2026-12-10 12:34:56.789",
                ESConstants.formatFileDate(new java.sql.Timestamp(TIME.toEpochMilli())));
        assertNull(ESConstants.formatFileDate((Date) null));
    }

    @Test
    void shouldParseFileDatesAsUtc() {
        assertEquals(LocalDateTime.ofInstant(TIME, ZoneOffset.UTC),
                ESConstants.parseFileDate("2026-12-10 12:34:56.789"));
    }

    @Test
    void shouldParseGcpExpirationAsUtc() {
        assertEquals(Date.from(Instant.parse("2026-12-10T12:00:00Z")), ESConstants.parseGsDate("2026-12-10T12:00:00Z"));
    }

    @Test
    void shouldFormatFileDatesFromSeveralThreadsAtOnce() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            final List<Callable<Boolean>> tasks = IntStream.range(0, THREADS)
                    .mapToObj(thread -> (Callable<Boolean>) () -> IntStream.range(0, DATES)
                            .mapToObj(i -> TIME.plusSeconds(thread * DATES + i))
                            .allMatch(time -> ESConstants.parseFileDate(ESConstants.formatFileDate(time))
                                    .equals(LocalDateTime.ofInstant(time, ZoneOffset.UTC))))
                    .collect(Collectors.toList());
            for (Future<Boolean> result : pool.invokeAll(tasks)) {
                assertEquals(Boolean.TRUE, result.get());
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
