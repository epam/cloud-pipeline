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

package com.epam.pipeline.repository.async;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.vo.async.AsyncTaskFilterVO;
import com.epam.pipeline.dto.async.AsyncTaskStatus;
import com.epam.pipeline.dto.async.AsyncTaskType;
import com.epam.pipeline.dto.async.UnpackArchiveParams;
import com.epam.pipeline.entity.async.AsyncTaskEntity;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.async.AsyncTaskManager;
import com.epam.pipeline.mapper.async.AsyncTaskMapper;
import com.epam.pipeline.test.repository.AbstractJpaTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
public class AsyncTaskReadOnlyTest extends AbstractJpaTest {

    private static final String OWNER = "READ_ONLY_TEST";
    private static final long STORAGE_ID = 944L;

    @Autowired
    private AsyncTaskRepository repository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private MessageHelper messageHelper;

    @PersistenceContext
    private EntityManager entityManager;

    private AsyncTaskManager manager;
    private Statistics statistics;

    @BeforeEach
    public void setUp() {
        manager = new AsyncTaskManager(repository, Mappers.getMapper(AsyncTaskMapper.class),
                messageHelper, new ObjectMapper(), Collections.emptyList());
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    @Test
    public void shouldNotUpdateWhenATaskIsLoadedById() {
        final String id = prepareAsyncTask();

        manager.load(id);
        entityManager.flush();

        assertNoUpdates();
    }

    @Test
    public void shouldNotUpdateWhenTasksAreFiltered() {
        prepareAsyncTask();
        final AsyncTaskFilterVO filter = new AsyncTaskFilterVO();
        filter.setOwner(OWNER);

        manager.loadByFilter(filter);
        entityManager.flush();

        assertNoUpdates();
    }

    private void assertNoUpdates() {
        assertThat(statistics.getEntityUpdateCount())
                .as("reading a task produced %s entity update(s); Hibernate rewrites the whole row, so "
                        + "such an update can undo already changed data",
                        statistics.getEntityUpdateCount())
                .isZero();
    }

    private String prepareAsyncTask() {
        final String id = repository.saveAndFlush(createNewTask()).getId();
        entityManager.clear();
        statistics.clear();
        return id;
    }

    private AsyncTaskEntity createNewTask() {
        final LocalDateTime now = DateUtils.nowUTC();
        final UnpackArchiveParams params = UnpackArchiveParams.builder()
                .sourceStorageId(STORAGE_ID)
                .sourcePath("BIG_Files/big_archive.zip")
                .destinationStorageId(STORAGE_ID)
                .destinationPath("BIG_Files/big_archive/")
                .overwrite(true)
                .build();
        return AsyncTaskEntity.builder()
                .id(UUID.randomUUID().toString())
                .type(AsyncTaskType.UNPACK_ARCHIVE)
                .owner(OWNER)
                .status(AsyncTaskStatus.RUNNING)
                .params(params)
                .created(now)
                .started(now)
                .statusChanged(now)
                .build();
    }
}
