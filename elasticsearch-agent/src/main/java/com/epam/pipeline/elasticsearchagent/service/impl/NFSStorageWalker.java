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

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Walks the files of an NFS storage, reading the attributes of each file once.
 * The units of the walk are the storage's top-level entries, in the order of their names: up to {@code threads} of
 * them are walked at once, each worker with its own request container. A unit is done once its documents are
 * written; the position saved is the last unit done with every unit before it done, so a pass resumed from it
 * walks the units after it again. A symbolic link is not followed, and a folder that cannot be read fails the walk.
 */
@Slf4j
@RequiredArgsConstructor
public class NFSStorageWalker {

    private final int threads;

    /**
     * Adds the document of a regular file to the container of the worker that walks it.
     */
    @FunctionalInterface
    public interface FileHandler {
        void accept(Path file, BasicFileAttributes attributes, IndexRequestContainer container);
    }

    /**
     * @param resumeFrom the name of the last unit done by an interrupted pass, or {@code null} to walk all of them
     * @return the counts of the documents indexed and failed
     */
    public StorageIndexWriter.Written walk(final Path root, final String resumeFrom,
                                           final Supplier<IndexRequestContainer> containers,
                                           final FileHandler handler, final Consumer<String> savePosition) {
        final List<Path> units = units(root, resumeFrom);
        final Progress progress = new Progress(units, savePosition);
        final int workers = Math.max(1, Math.min(threads, units.size()));
        if (workers == 1) {
            return walkUnits(units, progress, containers, handler);
        }
        final ExecutorService pool = Executors.newFixedThreadPool(workers, new CustomizableThreadFactory("nfs-walk-"));
        try {
            final List<Future<StorageIndexWriter.Written>> results = new ArrayList<>();
            for (int i = 0; i < workers; i++) {
                results.add(pool.submit(() -> walkUnits(units, progress, containers, handler)));
            }
            StorageIndexWriter.Written written = new StorageIndexWriter.Written(0, 0);
            for (Future<StorageIndexWriter.Written> result : results) {
                written = written.plus(result.get());
            }
            return written;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The walk of " + root + " is interrupted", e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException
                    ? (RuntimeException) e.getCause()
                    : new IllegalStateException(e.getCause().getMessage(), e.getCause());
        } finally {
            pool.shutdownNow();
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private StorageIndexWriter.Written walkUnits(final List<Path> units, final Progress progress,
                                                 final Supplier<IndexRequestContainer> containers,
                                                 final FileHandler handler) {
        try (IndexRequestContainer container = containers.get()) {
            int unit = progress.take();
            while (unit >= 0) {
                walkUnit(units.get(unit), container, handler);
                container.checkpoint();
                progress.done(unit);
                unit = progress.take();
            }
            container.close();
            return StorageIndexWriter.Written.of(container);
        } catch (RuntimeException e) {
            // the other workers take no more units: the storage fails, and its next pass resumes
            progress.fail();
            throw e;
        }
    }

    private static void walkUnit(final Path unit, final IndexRequestContainer container,
                                 final FileHandler handler) {
        try {
            Files.walkFileTree(unit, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attributes) {
                    if (attributes.isRegularFile()) {
                        handler.accept(file, attributes, container);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to walk " + unit, e);
        }
    }

    private static List<Path> units(final Path root, final String resumeFrom) {
        try (Stream<Path> entries = Files.list(root)) {
            return entries
                    .filter(entry -> resumeFrom == null || name(entry).compareTo(resumeFrom) > 0)
                    .sorted(Comparator.comparing(NFSStorageWalker::name))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to list " + root, e);
        }
    }

    private static String name(final Path entry) {
        return entry.getFileName().toString();
    }

    /**
     * Which units are taken, which are done, and the last unit done with every unit before it done.
     */
    private static final class Progress {
        private final List<Path> units;
        private final Consumer<String> savePosition;
        private final AtomicInteger next = new AtomicInteger();
        private final boolean[] done;
        private final AtomicLong saved = new AtomicLong(-1);
        private final AtomicBoolean failed = new AtomicBoolean();

        private Progress(final List<Path> units, final Consumer<String> savePosition) {
            this.units = units;
            this.savePosition = savePosition;
            this.done = new boolean[units.size()];
        }

        int take() {
            if (failed.get()) {
                return -1;
            }
            final int unit = next.getAndIncrement();
            return unit < units.size() ? unit : -1;
        }

        void fail() {
            failed.set(true);
        }

        synchronized void done(final int unit) {
            done[unit] = true;
            int watermark = (int) saved.get();
            while (watermark + 1 < done.length && done[watermark + 1]) {
                watermark++;
            }
            if (watermark > saved.get()) {
                saved.set(watermark);
                savePosition.accept(name(units.get(watermark)));
            }
        }
    }
}
