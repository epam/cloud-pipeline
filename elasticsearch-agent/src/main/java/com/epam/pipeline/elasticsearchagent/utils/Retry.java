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

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Retries a call of a storage indexing that failed for a transient reason: a listing page or a bulk request.
 * A storage of thousands of files fails as a whole on one failed call, and its next pass can be days later.
 */
@Slf4j
public final class Retry {

    public static final int ATTEMPTS = 3;
    public static final Duration DELAY = Duration.ofSeconds(5);

    private Retry() {
        // no-op
    }

    public static <T> T call(final String action, final Predicate<RuntimeException> retryable,
                             final Supplier<T> call) {
        return call(ATTEMPTS, DELAY, action, retryable, call);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public static <T> T call(final int attempts, final Duration delay, final String action,
                             final Predicate<RuntimeException> retryable, final Supplier<T> call) {
        int attempt = 1;
        while (true) {
            try {
                return call.get();
            } catch (RuntimeException e) {
                if (attempt >= attempts || !retryable.test(e)) {
                    throw e;
                }
                log.warn("Failed to {} (attempt {} of {}), retrying in {} ms: {}", action, attempt, attempts,
                        delay.toMillis(), e.getMessage());
                sleep(delay);
                attempt++;
            }
        }
    }

    private static void sleep(final Duration delay) {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry", e);
        }
    }
}
