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

import com.epam.pipeline.elasticsearch.model.BulkItemResponse;
import com.epam.pipeline.elasticsearch.model.BulkResponse;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearchagent.service.BulkRequestCreator;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Sends a bulk of documents, and sends again the documents Elasticsearch rejected because it was overloaded
 * ({@code 429}, {@code es_rejected_execution}): those were not applied, so sending them again adds no duplicate.
 * A whole bulk that fails is not sent again: the file documents have no id, and a bulk that timed out may have
 * been applied.
 */
@Slf4j
public final class BulkRetry {

    private static final int TOO_MANY_REQUESTS = 429;

    private BulkRetry() {
        // no-op
    }

    public static BulkResponse send(final BulkRequestCreator creator, final List<? extends DocWriteRequest> requests) {
        return send(creator, requests, Retry.ATTEMPTS, Retry.DELAY);
    }

    public static BulkResponse send(final BulkRequestCreator creator, final List<? extends DocWriteRequest> requests,
                                    final int attempts, final Duration delay) {
        final BulkResponse response = creator.sendRequest(requests);
        final BulkItemResponse[] sent = response == null ? null : response.getItems();
        if (sent == null) {
            return response;
        }
        final BulkItemResponse[] items = sent.clone();
        List<Integer> rejected = rejected(items, IntStream.range(0, items.length).boxed()
                .collect(Collectors.toList()));
        for (int attempt = 2; attempt <= attempts && !rejected.isEmpty(); attempt++) {
            log.warn("Elasticsearch rejected {} of {} documents (attempt {} of {}), sending them again in {} ms",
                    rejected.size(), items.length, attempt - 1, attempts, delay.toMillis());
            sleep(delay);
            final List<DocWriteRequest> again = new ArrayList<>();
            rejected.forEach(position -> again.add(requests.get(position)));
            final BulkResponse retried = creator.sendRequest(again);
            final BulkItemResponse[] retriedItems = retried == null ? null : retried.getItems();
            if (retriedItems == null) {
                break;
            }
            for (int i = 0; i < rejected.size(); i++) {
                items[rejected.get(i)] = retriedItems[i];
            }
            rejected = rejected(items, rejected);
        }
        return () -> items;
    }

    private static List<Integer> rejected(final BulkItemResponse[] items, final List<Integer> positions) {
        return positions.stream()
                .filter(position -> items[position].isFailed()
                        && Objects.equals(items[position].getFailureStatus(), TOO_MANY_REQUESTS))
                .collect(Collectors.toList());
    }

    private static void sleep(final Duration delay) {
        try {
            Thread.sleep(delay.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to send the rejected documents", e);
        }
    }
}
