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

import com.epam.pipeline.elasticsearchagent.service.BulkRequestCreator;
import com.epam.pipeline.elasticsearchagent.service.impl.DocumentFailures;
import lombok.extern.slf4j.Slf4j;
import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.rest.RestStatus;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Sends a bulk of documents, and sends again the documents Elasticsearch rejected because it was overloaded
 * ({@code 429}, {@code es_rejected_execution}): those were not applied, so sending them again adds no duplicate.
 * A whole bulk that failed for a transient reason - it timed out, could not connect, or lost its connection - is sent
 * again too: the storage file documents have fixed ids (storage, storage class and path), so a bulk that Elasticsearch
 * applied before the failure only writes the same documents again. A bulk that failed for another reason is not sent
 * again, and fails the storage. The resends of rejected documents are not sent again this way: a bulk is sent at most
 * {@code attempts} times as a whole, and its rejected documents {@code attempts - 1} more times.
 */
@Slf4j
public final class BulkRetry {

    private BulkRetry() {
        // no-op
    }

    public static BulkResponse send(final BulkRequestCreator creator, final List<? extends DocWriteRequest> requests) {
        return send(creator, requests, Retry.ATTEMPTS, Retry.DELAY);
    }

    public static BulkResponse send(final BulkRequestCreator creator, final List<? extends DocWriteRequest> requests,
                                    final int attempts, final Duration delay) {
        final BulkResponse response = sendWhole(creator, requests, attempts, delay);
        if (response == null || response.getItems() == null) {
            return response;
        }
        final BulkItemResponse[] items = response.getItems().clone();
        List<Integer> rejected = rejected(items, IntStream.range(0, items.length).boxed()
                .collect(Collectors.toList()));
        for (int attempt = 2; attempt <= attempts && !rejected.isEmpty(); attempt++) {
            log.warn("Elasticsearch rejected {} of {} documents (attempt {} of {}), sending them again in {} ms",
                    rejected.size(), items.length, attempt - 1, attempts, delay.toMillis());
            sleep(delay);
            final List<DocWriteRequest> again = new ArrayList<>();
            rejected.forEach(position -> again.add(requests.get(position)));
            final BulkResponse retried = creator.sendRequest(again);
            if (retried == null || retried.getItems() == null) {
                break;
            }
            for (int i = 0; i < rejected.size(); i++) {
                items[rejected.get(i)] = retried.getItems()[i];
            }
            rejected = rejected(items, rejected);
        }
        return new BulkResponse(items, response.getTook().millis());
    }

    private static BulkResponse sendWhole(final BulkRequestCreator creator,
                                          final List<? extends DocWriteRequest> requests,
                                          final int attempts, final Duration delay) {
        return Retry.call(attempts, delay, String.format("send a bulk of %d documents", requests.size()),
                DocumentFailures::isTransient, () -> creator.sendRequest(requests));
    }

    private static List<Integer> rejected(final BulkItemResponse[] items, final List<Integer> positions) {
        return positions.stream()
                .filter(position -> items[position].isFailed()
                        && items[position].getFailure().getStatus() == RestStatus.TOO_MANY_REQUESTS)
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
