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

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RetryTest {

    private static final int ATTEMPTS = 3;

    @Test
    void shouldReturnAfterTransientFailures() {
        final AtomicInteger calls = new AtomicInteger();

        final String result = Retry.call(ATTEMPTS, Duration.ZERO, "list", e -> true, () -> {
            if (calls.incrementAndGet() < ATTEMPTS) {
                throw new IllegalStateException("connection reset");
            }
            return "page";
        });

        assertEquals("page", result);
        assertEquals(ATTEMPTS, calls.get());
    }

    @Test
    void shouldFailAtOnceWhenFailureIsNotRetryable() {
        final AtomicInteger calls = new AtomicInteger();

        assertThrows(IllegalArgumentException.class, () -> Retry.call(ATTEMPTS, Duration.ZERO, "list",
            e -> !(e instanceof IllegalArgumentException), () -> {
                calls.incrementAndGet();
                throw new IllegalArgumentException("access denied");
            }));
        assertEquals(1, calls.get());
    }

    @Test
    void shouldFailAfterTheLastAttempt() {
        final AtomicInteger calls = new AtomicInteger();

        assertThrows(IllegalStateException.class, () -> Retry.call(ATTEMPTS, Duration.ZERO, "list", e -> true,
            () -> {
                calls.incrementAndGet();
                throw new IllegalStateException("connection reset");
            }));
        assertEquals(ATTEMPTS, calls.get());
    }
}
