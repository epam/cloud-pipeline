/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.elasticsearchagent.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Runs the synchronizers on two kinds of schedules:
 * <ul>
 *     <li>one cycle of the entity synchronizers (runs, tools, pipelines, storages, ..., the NFS observer events),
 *     every {@code sync.scheduler.delay} after the previous cycle ends;</li>
 *     <li>one loop per file synchronizer (S3, Azure, GCS files, the NFS full scan), every
 *     {@code sync.file.scheduler.delay} after its previous pass ends.</li>
 * </ul>
 * A file pass over thousands of storages can take days: on its own loop, it no longer delays the entities,
 * nor the other file types.
 */
@Service
@Slf4j
public class ElasticsearchAgentService implements SchedulingConfigurer, DisposableBean {

    /** The status heartbeat, and the cycle of the entity synchronizers. */
    private static final int COMMON_SCHEDULER_THREADS = 2;

    private final ExecutorService elasticsearchAgentThreadPool;
    private final List<ElasticsearchSynchronizer> entitySynchronizers;
    private final List<ElasticsearchSynchronizer> fileSynchronizers;
    private final IndexStatusRecorder indexStatusRecorder;
    private final long schedulerDelay;
    private final long fileSchedulerDelay;
    private ThreadPoolTaskScheduler taskScheduler;

    public ElasticsearchAgentService(
            final ExecutorService elasticsearchAgentThreadPool,
            final Optional<Set<ElasticsearchSynchronizer>> synchronizers,
            final Optional<IndexStatusRecorder> indexStatusRecorder,
            final @Value("${sync.scheduler.delay}") long schedulerDelay,
            final @Value("${sync.file.scheduler.delay:${sync.scheduler.delay}}") long fileSchedulerDelay) {
        this.elasticsearchAgentThreadPool = elasticsearchAgentThreadPool;
        final Set<ElasticsearchSynchronizer> all = synchronizers.orElse(Collections.emptySet());
        this.entitySynchronizers = all.stream()
                .filter(synchronizer -> !synchronizer.isFileSynchronizer())
                .collect(Collectors.toList());
        this.fileSynchronizers = all.stream()
                .filter(ElasticsearchSynchronizer::isFileSynchronizer)
                .collect(Collectors.toList());
        this.indexStatusRecorder = indexStatusRecorder.orElse(IndexStatusRecorder.NOOP);
        this.schedulerDelay = schedulerDelay;
        this.fileSchedulerDelay = fileSchedulerDelay;
    }

    /**
     * Records which synchronizers this service runs, so the API knows which sync types it handles.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void registerSynchronizers() {
        indexStatusRecorder.register(
                Stream.concat(entitySynchronizers.stream(), fileSynchronizers.stream())
                        .map(ElasticsearchSynchronizer::getSyncType)
                        .distinct()
                        .collect(Collectors.toList()), schedulerDelay);
    }

    /**
     * Schedules the entity cycle and a loop per file synchronizer, on a scheduler with a thread for each of them,
     * beside the {@code @Scheduled} status heartbeat.
     */
    @Override
    public void configureTasks(final ScheduledTaskRegistrar registrar) {
        taskScheduler = new ThreadPoolTaskScheduler();
        taskScheduler.setPoolSize(COMMON_SCHEDULER_THREADS + fileSynchronizers.size());
        taskScheduler.setThreadNamePrefix("search-sync-");
        taskScheduler.initialize();
        registrar.setTaskScheduler(taskScheduler);
        if (!entitySynchronizers.isEmpty()) {
            registrar.addFixedDelayTask(this::synchronizeEntities, Duration.ofMillis(schedulerDelay));
        }
        fileSynchronizers.forEach(synchronizer -> registrar.addFixedDelayTask(
            () -> synchronizeFiles(synchronizer), Duration.ofMillis(fileSchedulerDelay)));
        log.info("Scheduled the entity synchronizers {} every {} ms, and the file synchronizers {} every {} ms",
                names(entitySynchronizers), schedulerDelay, names(fileSynchronizers), fileSchedulerDelay);
    }

    /**
     * One cycle of the entity synchronizers: they load the events of their type, index them and delete them.
     */
    public void synchronizeEntities() {
        log.debug("Start scheduled database changes...");
        final LocalDateTime syncStart = now();
        indexStatusRecorder.cycleStarted();
        final List<CompletableFuture<Void>> results = entitySynchronizers.stream()
                .map(synchronizer -> CompletableFuture
                        .runAsync(() -> run(synchronizer, syncStart), elasticsearchAgentThreadPool)
                        .exceptionally(throwable -> {
                            log.warn("Exception while trying to send data to Elasticsearch service", throwable);
                            return null;
                        }))
                .collect(Collectors.toList());
        try {
            CompletableFuture.allOf(results.toArray(new CompletableFuture[0])).get();
            indexStatusRecorder.cycleFinished();
            log.debug("Finished synchronization...");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Synchronization is interrupted: {}", e.getMessage());
        } catch (ExecutionException e) {
            log.error("An error occurred synchronization: {}", e.getMessage());
            log.error(e.getMessage(), e);
        }
    }

    /**
     * One pass of a file synchronizer over its storages, on the synchronizer's own loop.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void synchronizeFiles(final ElasticsearchSynchronizer synchronizer) {
        try {
            run(synchronizer, now());
        } catch (RuntimeException e) {
            log.warn("Exception while trying to send {} to Elasticsearch service", synchronizer.getSyncType(), e);
        }
    }

    @Override
    public void destroy() {
        if (taskScheduler != null) {
            taskScheduler.shutdown();
        }
    }

    private void run(final ElasticsearchSynchronizer synchronizer, final LocalDateTime syncStart) {
        final LocalDateTime startSyncTime = now();
        log.debug("Synchronizer {} starts work at {} ", synchronizer.getClass().getSimpleName(), startSyncTime);
        synchronizer.synchronize(syncStart, syncStart);
        log.debug("Synchronizer {} stops work at {}. Duration is {} seconds.",
                synchronizer.getClass().getSimpleName(), now(),
                Duration.between(startSyncTime, now()).abs().getSeconds());
    }

    private static List<String> names(final List<ElasticsearchSynchronizer> synchronizers) {
        return synchronizers.stream()
                .map(synchronizer -> String.valueOf(synchronizer.getSyncType()))
                .sorted()
                .collect(Collectors.toList());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Clock.systemUTC()).truncatedTo(ChronoUnit.MILLIS);
    }
}
