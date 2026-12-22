/*
 * Copyright 2025 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.repository.async;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.dto.async.AsyncTaskStatus;
import com.epam.pipeline.dto.async.AsyncTaskType;
import com.epam.pipeline.dto.async.DownloadArchiveParams;
import com.epam.pipeline.dto.async.DownloadArchiveResult;
import com.epam.pipeline.entity.async.AsyncTaskEntity;
import com.epam.pipeline.manager.async.AsyncTaskManager;
import com.epam.pipeline.mapper.async.AsyncTaskMapper;
import com.epam.pipeline.test.repository.AbstractJpaTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The one window the lock of {@code AsyncTaskManager.updateStatus} exists to close: between reading
 * the status the task holds and the conditional move away from it. A cancellation that commits in
 * there leaves the move applying from a status the task no longer has, so it changes no row and the
 * report of finished work is refused.
 *
 * <p>Nothing in the method's own interface opens that window, so it is opened here: the repository is
 * handed to the manager as a mock delegating to the real one, and the one call that is intercepted -
 * {@code moveStatus} - waits before passing the move on. The cancellation is let loose in that wait.
 * {@link AsyncTaskLockingTest} covers the same lock without a seam, by ordering two transactions; this
 * one pins the window itself, which is what makes it fail the moment the locking read is replaced by
 * a plain one.</p>
 *
 * <p>Two transactions commit independently here, so this class takes neither the transaction the rest
 * of the harness runs in nor its connection budget - see {@link AsyncTaskLockingTest} for both.</p>
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties = "database.max.pool.size=5")
public class AsyncTaskLockWindowTest extends AbstractJpaTest {

    private static final String OWNER = "LOCK_WINDOW_TEST";
    private static final Long STORAGE_ID = 932L;
    private static final String PATH = "data/";
    private static final String ARCHIVE_NAME = "selection.zip";
    private static final Long ARCHIVE_SIZE_BYTES = 1024L;
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 10, 9, 10, 0, 0);

    /**
     * How long the report holds the window open, waiting for the cancellation to finish in it. Spent
     * in full only while the lock does its job - without it the cancellation commits and the wait ends
     * there and then.
     */
    private static final long WINDOW_MS = 2000;

    /**
     * How long the cancellation is given once the report has committed. Generous on purpose: exceeding
     * it means it is still on the row, and that is worth waiting to be sure of.
     */
    private static final long RELEASED_WITHIN_MS = 30_000;

    @Autowired
    private AsyncTaskRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    /**
     * A real one, and not the {@code @MockBean} this harness supplies: a mock answers every message
     * with null, so the refusal this test provokes when the locking read is taken away would arrive as
     * an {@code IllegalArgumentException} carrying nothing, and which refusal it was would have to be
     * guessed.
     */
    private final MessageHelper messageHelper = messagesFromTheBundle();

    private AsyncTaskRepository delayedRepository;
    private AsyncTaskManager updatingManager;
    private AsyncTaskManager cancellingManager;
    private TransactionTemplate transactions;
    private ExecutorService secondCaller;

    /** Every task this test committed, so the cleanup can name them instead of emptying the table. */
    private final List<String> committed = new ArrayList<>();

    /**
     * Two managers over one repository, because only the report is instrumented. The cancellation goes
     * through the repository itself, so the mock is never called from two threads at once - Mockito
     * does not promise anything about that.
     */
    @BeforeEach
    public void setUp() {
        delayedRepository = Mockito.mock(AsyncTaskRepository.class, AdditionalAnswers.delegatesTo(repository));
        updatingManager = managerWithGivenRepository(delayedRepository);
        cancellingManager = managerWithGivenRepository(repository);
        transactions = new TransactionTemplate(transactionManager);
        secondCaller = Executors.newSingleThreadExecutor();
    }

    /**
     * Nothing rolls this test back, so the rows it committed are removed here - by id and in one
     * statement, for the reasons {@link AsyncTaskLockingTest} spells out.
     */
    @AfterEach
    public void removeWhatItCommitted() {
        secondCaller.shutdownNow();
        repository.deleteAllByIdInBatch(committed);
    }

    @Test
    public void shouldNotLetACancelCommitBetweenTheReadAndTheMove() {
        final String id = save(AsyncTaskStatus.RUNNING);
        final CountDownLatch theWindowIsOpen = new CountDownLatch(1);
        final CountDownLatch theCancelIsCalling = new CountDownLatch(1);
        final CountDownLatch theCancelHasFinished = new CountDownLatch(1);
        final AtomicBoolean cancelledInTheWindow = new AtomicBoolean();

        Mockito.doAnswer(invocation -> {
            theWindowIsOpen.countDown(); //unblocks cancellation
            theCancelIsCalling.await(RELEASED_WITHIN_MS, TimeUnit.MILLISECONDS);
            cancelledInTheWindow.set(theCancelHasFinished.await(WINDOW_MS, TimeUnit.MILLISECONDS));
            return repository.moveStatus(invocation.getArgument(0), invocation.getArgument(1),
                    invocation.getArgument(2), invocation.getArgument(3), invocation.getArgument(4),
                    invocation.getArgument(5));
        }).when(delayedRepository).moveStatus(Mockito.anyString(), Mockito.anyString(), Mockito.anyString(),
                Mockito.any(), Mockito.any(), Mockito.any());


        final CompletableFuture<Void> cancel = CompletableFuture.runAsync(() -> {
            awaitQuietly(theWindowIsOpen);
            theCancelIsCalling.countDown();
            transactions.executeWithoutResult(status -> cancellingManager.cancel(id));
            theCancelHasFinished.countDown();
        }, secondCaller);

        assertDoesNotThrow(() -> transactions.executeWithoutResult(status ->
                        updatingManager.updateStatus(id, AsyncTaskStatus.SUCCESS, result(), null)),
                "the update was refused: the status it read was moved from before it could apply its own");

        // The read took the row lock, so the cancellation spent the whole window on it rather than
        // committing in it. Replace that read with one that takes no lock and this is the assertion
        // that is reached - the report above fails first, refused as changed meanwhile.
        assertFalse(cancelledInTheWindow.get(),
                "the cancel committed between the read of the status and the move away from it");

        // And once the report has committed, the cancellation has nothing left to cancel.
        final ExecutionException refused = assertThrows(ExecutionException.class,
                () -> cancel.get(RELEASED_WITHIN_MS, TimeUnit.MILLISECONDS));
        assertInstanceOf(IllegalArgumentException.class, refused.getCause());
        assertEquals(AsyncTaskStatus.SUCCESS, statusOf(id));
    }

    private AsyncTaskManager managerWithGivenRepository(final AsyncTaskRepository repository) {
        return new AsyncTaskManager(repository, Mappers.getMapper(AsyncTaskMapper.class), messageHelper,
                new ObjectMapper(), Collections.emptyList());
    }

    private static MessageHelper messagesFromTheBundle() {
        final ResourceBundleMessageSource bundle = new ResourceBundleMessageSource();
        bundle.setBasename("messages");
        bundle.setDefaultEncoding("UTF-8");
        return new MessageHelper(bundle);
    }

    private void awaitQuietly(final CountDownLatch latch) {
        try {
            latch.await(RELEASED_WITHIN_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private AsyncTaskStatus statusOf(final String id) {
        return repository.findById(id).orElseThrow().getStatus();
    }

    private DownloadArchiveResult result() {
        return DownloadArchiveResult.builder().archiveSizeBytes(ARCHIVE_SIZE_BYTES).build();
    }

    private String save(final AsyncTaskStatus status) {
        final String id = repository.save(AsyncTaskEntity.builder()
                .type(AsyncTaskType.DOWNLOAD_ARCHIVE)
                .owner(OWNER)
                .status(status)
                .params(DownloadArchiveParams.builder()
                        .storageId(STORAGE_ID)
                        .paths(List.of(PATH))
                        .archiveName(ARCHIVE_NAME)
                        .build())
                .created(CREATED)
                .statusChanged(CREATED)
                .build()).getId();
        committed.add(id);
        return id;
    }
}
