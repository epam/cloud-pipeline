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

package com.epam.pipeline.elasticsearchagent.service.impl;

import org.elasticsearch.action.DocWriteRequest;
import org.elasticsearch.action.bulk.BulkItemResponse;
import com.epam.pipeline.elasticsearch.model.v6.action.bulk.BulkResponseV6;
import org.elasticsearch.action.bulk.BulkResponse;
import com.epam.pipeline.elasticsearch.model.IndexRequest;
import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import org.elasticsearch.action.index.IndexResponse;
import org.elasticsearch.index.Index;
import org.elasticsearch.index.shard.ShardId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NFSStorageWalkerTest {

    private static final long FAILURE_WAIT_SECONDS = 10;
    private static final long FLAG_WAIT_MILLIS = 200;

    private static final int BULK_SIZE = 2;

    @TempDir
    Path root;

    @Test
    void shouldWalkTheRegularFilesOfEveryUnitAndSaveThePositionOfTheUnitsDone() throws IOException {
        createFiles();
        final Set<String> walked = ConcurrentHashMap.newKeySet();
        final List<String> positions = Collections.synchronizedList(new ArrayList<>());

        final long indexed = new NFSStorageWalker(2).walk(root, null, this::container,
            (file, attributes, container) -> {
                walked.add(root.relativize(file).toString());
                container.add(new IndexRequest("index", "_doc", file.toString(), ElasticStackVersion.V6));
            }, positions::add).getIndexed();

        assertEquals(new HashSet<>(Arrays.asList("a/1.txt", "a/2.txt", "b/3.txt", "c/d/4.txt", "top.txt")),
                walked);
        assertEquals(walked.size(), indexed);
        assertEquals("top.txt", positions.get(positions.size() - 1));
        final List<String> sorted = new ArrayList<>(positions);
        Collections.sort(sorted);
        assertEquals(sorted, positions);
    }

    @Test
    void shouldResumeAfterTheLastUnitDone() throws IOException {
        createFiles();
        final Set<String> walked = ConcurrentHashMap.newKeySet();

        new NFSStorageWalker(1).walk(root, "b", this::container,
            (file, attributes, container) -> walked.add(root.relativize(file).toString()), position -> { });

        assertEquals(new HashSet<>(Arrays.asList("c/d/4.txt", "top.txt")), walked);
    }

    @Test
    void shouldFailWhenAUnitCannotBeWalked() {
        assertThrows(UncheckedIOException.class, () -> new NFSStorageWalker(1).walk(root.resolve("missing"), null,
                this::container, (file, attributes, container) -> { }, position -> { }));
    }

    @Test
    void shouldStopTakingUnitsWhenOneFails() throws IOException {
        createFiles();
        final Set<String> walked = ConcurrentHashMap.newKeySet();
        final CountDownLatch failing = new CountDownLatch(1);

        assertThrows(IllegalStateException.class, () -> new NFSStorageWalker(2).walk(root, null, this::container,
            (file, attributes, container) -> {
                walked.add(root.relativize(file).toString());
                if (file.getParent().endsWith("a")) {
                    failing.countDown();
                    throw new IllegalStateException("failed");
                }
                if (file.getParent().endsWith("b")) {
                    awaitFailure(failing);
                }
            }, position -> { }));

        assertFalse(walked.contains("c/d/4.txt"));
        assertFalse(walked.contains("top.txt"));
    }

    private static void awaitFailure(final CountDownLatch failing) {
        try {
            failing.await(FAILURE_WAIT_SECONDS, TimeUnit.SECONDS);
            // the failing worker sets the flag right after its handler throws
            Thread.sleep(FLAG_WAIT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private IndexRequestContainer container() {
        return new IndexRequestContainer(requests -> {
            final BulkItemResponse[] items = new BulkItemResponse[requests.size()];
            for (int i = 0; i < items.length; i++) {
                items[i] = new BulkItemResponse(i, DocWriteRequest.OpType.INDEX, new IndexResponse(
                        new ShardId(new Index("index", "uuid"), 0), "_doc", String.valueOf(i), 1, 1, 1, true));
            }
            return new BulkResponseV6(new BulkResponse(items, 1));
        }, BULK_SIZE);
    }

    private void createFiles() throws IOException {
        Files.createDirectories(root.resolve("a"));
        Files.createDirectories(root.resolve("b"));
        Files.createDirectories(root.resolve("c/d"));
        Files.write(root.resolve("a/1.txt"), new byte[]{1});
        Files.write(root.resolve("a/2.txt"), new byte[]{1});
        Files.write(root.resolve("b/3.txt"), new byte[]{1});
        Files.write(root.resolve("c/d/4.txt"), new byte[]{1});
        Files.write(root.resolve("top.txt"), new byte[]{1});
        Files.createSymbolicLink(root.resolve("a/link.txt"), root.resolve("top.txt"));
    }
}
