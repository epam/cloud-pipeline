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

package com.epam.pipeline.manager.async;

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.PagedResult;
import com.epam.pipeline.controller.vo.async.AsyncTaskFilterVO;
import com.epam.pipeline.controller.vo.async.AsyncTaskSortField;
import com.epam.pipeline.dto.async.AsyncTask;
import com.epam.pipeline.dto.async.AsyncTaskConsumeResult;
import com.epam.pipeline.dto.async.AsyncTaskParams;
import com.epam.pipeline.dto.async.AsyncTaskResult;
import com.epam.pipeline.dto.async.AsyncTaskStatus;
import com.epam.pipeline.dto.async.AsyncTaskType;
import com.epam.pipeline.entity.async.AsyncTaskEntity;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.mapper.async.AsyncTaskMapper;
import com.epam.pipeline.repository.async.AsyncTaskRepository;
import com.epam.pipeline.repository.async.AsyncTaskSpecification;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.epam.pipeline.controller.vo.async.AsyncTaskSortField.CREATED;

@Service
public class AsyncTaskManager {
    private static final String RESULT_FIELD = "result";
    private static final String ERROR_MESSAGE_FIELD = "errorMessage";

    private final AsyncTaskRepository repository;
    private final AsyncTaskMapper asyncTaskMapper;
    private final MessageHelper messageHelper;
    private final ObjectMapper objectMapper;
    private final Map<AsyncTaskType, AsyncTaskProcessor> processorsByType;

    public AsyncTaskManager(final AsyncTaskRepository repository,
                            final AsyncTaskMapper asyncTaskMapper,
                            final MessageHelper messageHelper,
                            final ObjectMapper objectMapper,
                            final List<AsyncTaskProcessor> processors) {
        this.repository = repository;
        this.asyncTaskMapper = asyncTaskMapper;
        this.messageHelper = messageHelper;
        this.objectMapper = objectMapper;
        this.processorsByType = processors.stream()
                .collect(Collectors.toUnmodifiableMap(AsyncTaskProcessor::getType, Function.identity()));
    }

    /**
     * Queues what the processor of the requested type makes of the request.
     *
     * <p>A type with no processor registered is refused here: it has nothing to judge the request
     * against, and queueing it would leave a task no executor claims.</p>
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public AsyncTask create(final String owner, final AsyncTaskParams params) {
        Assert.notNull(params, messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_PARAMS_REQUIRED));
        final AsyncTaskProcessor processor = processorsByType.get(params.getType());
        Assert.notNull(processor, messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_TYPE_NOT_SUPPORTED, params.getType()));
        final AsyncTaskParams prepared = processor.prepare(params);
        return queue(owner, prepared, null, 0);
    }

    /**
     * The payload carries its own type, so the queued task takes it from there - the two cannot
     * disagree.
     */
    private AsyncTask queue(final String owner,
                            final AsyncTaskParams params,
                            final String originId,
                            final int retryCount) {
        Assert.hasText(owner, messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_OWNER_REQUIRED));
        final LocalDateTime now = DateUtils.nowUTC();
        final AsyncTaskEntity entity = AsyncTaskEntity.builder()
                .type(params.getType())
                .owner(owner)
                .status(AsyncTaskStatus.PENDING)
                .params(params)
                .created(now)
                .statusChanged(now)
                .originId(originId)
                .retryCount(retryCount)
                .build();
        return asyncTaskMapper.toDto(repository.save(entity));
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public AsyncTask reschedule(final String parentId, final String errorMessage, final int maxRetries) {
        Assert.hasText(errorMessage, messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_ERROR_MESSAGE_REQUIRED, parentId));
        final AsyncTaskEntity source = find(parentId);
        Assert.isTrue(AsyncTaskStatus.RUNNING.equals(source.getStatus()), messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_NOT_RUNNING, parentId, source.getStatus()));
        final AsyncTaskParams sourceParams = source.getParams();
        Assert.notNull(sourceParams, messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_PARAMS_REQUIRED));
        final AsyncTaskParams params = sourceParams.copy();
        final int retryCount = source.getRetryCount() + 1;
        if (retryCount > maxRetries) {
            updateStatus(parentId, AsyncTaskStatus.FAILED, null, messageHelper.getMessage(
                    MessageConstants.ERROR_ASYNC_TASK_RETRY_LIMIT_REACHED, errorMessage,
                    source.getRetryCount(), maxRetries));
            return null;
        }
        final String originId = Optional.ofNullable(source.getOriginId()).orElse(parentId);
        updateStatus(parentId, AsyncTaskStatus.FAILED, null, messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_RETRIED, errorMessage));
        final String owner = source.getOwner();
        return queue(owner, params, originId, retryCount);
    }

    public AsyncTask load(final String id) {
        return asyncTaskMapper.toDto(find(id));
    }

    public Optional<AsyncTask> findById(final String id) {
        return repository.findById(id).map(asyncTaskMapper::toDto);
    }

    /**
     * Lists tasks matching the filter, and how many of them there are in total. Sorting defaults to
     * newest created first, which is the order this method has always answered in; paging applies
     * only for a positive page size, because zero or absent is what an untouched form sends.
     *
     * <p>The total counts what the filter matches, not what the answer carries, so a caller asking
     * for one page can tell how many there are. Without paging the two are the same number.</p>
     */
    public PagedResult<List<AsyncTask>> loadByFilter(final AsyncTaskFilterVO filter) {
        final Sort sort = sortOf(filter);
        if (isPaged(filter)) {
            final Page<AsyncTaskEntity> page = repository.findAll(AsyncTaskSpecification.of(filter),
                    pageable(filter, sort));
            return new PagedResult<>(toDto(page.getContent()), (int) page.getTotalElements());
        }
        final List<AsyncTaskEntity> found = repository.findAll(AsyncTaskSpecification.of(filter), sort);
        return new PagedResult<>(toDto(found), found.size());
    }

    public long countActive(final String owner) {
        return repository.countByOwnerAndStatusIn(owner, AsyncTaskStatus.activeStatuses());
    }

    /**
     * Hands out the oldest pending task of any of the types and marks it running. The row is locked
     * before it is updated, so one task never goes to two callers.
     *
     * @return the claimed task, empty when the queue holds nothing of those types
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public Optional<AsyncTask> claimNext(final List<AsyncTaskType> types) {
        Assert.isTrue(CollectionUtils.isNotEmpty(types),
                messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_TYPE_REQUIRED));
        final Set<String> names = types.stream()
                .filter(Objects::nonNull)
                .map(AsyncTaskType::name)
                .collect(Collectors.toSet());
        Assert.isTrue(!names.isEmpty(),
                messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_TYPE_REQUIRED));
        return repository.lockNextPending(names)
                .filter(id -> repository.moveStatus(id, AsyncTaskStatus.PENDING.name(),
                        AsyncTaskStatus.RUNNING.name(), null, null, DateUtils.nowUTC()) == 1)
                .flatMap(repository::findById)
                .map(asyncTaskMapper::toDto);
    }

    /**
     * Applies a status change reported by an executor. Repeating a report the task already reflects
     * answers with the task as it is, so an executor that lost the first response can retry.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public AsyncTask updateStatus(final String id, final AsyncTaskStatus target,
                                  final AsyncTaskResult result, final String errorMessage) {
        Assert.notNull(target, messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_STATUS_REQUIRED));
        Assert.isTrue(target.isReportable(), messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_STATUS_NOT_REPORTABLE, target));
        assertPayloadForStatus(target, result, errorMessage);
        final AsyncTaskEntity entity = lock(id);
        assertPayloadMatches(entity.getType(), result == null ? null : result.getType());
        final AsyncTaskStatus current = entity.getStatus();
        if (current == target) {
            return asyncTaskMapper.toDto(entity);
        }
        Assert.isTrue(current.canMoveTo(target), messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_TRANSITION_NOT_ALLOWED, id, current, target));
        final int updated = repository.moveStatus(id, current.name(), target.name(), toJson(result),
                errorMessage, DateUtils.nowUTC());
        Assert.isTrue(updated == 1, messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_CHANGED_MEANWHILE, id, current));
        return load(id);
    }

    /**
     * Cancels a task in one statement: one nobody has taken is cancelled at once, a running one is
     * asked to stop and confirms that itself once cleaned up. Repeating the call changes nothing.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public AsyncTask cancel(final String id) {
        if (repository.cancelTask(id, DateUtils.nowUTC()) == 1) {
            return load(id);
        }
        final AsyncTaskEntity entity = find(id);
        Assert.isTrue(entity.getStatus().isActive(), messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_ALREADY_FINISHED, id, entity.getStatus()));
        return asyncTaskMapper.toDto(entity);
    }

    /**
     * Hands over what a finished task produced, through the processor of its type. A type with no
     * processor registered is unsupported, which is a different answer from a supported type that
     * produces nothing to hand over - the processor itself says that.
     */
    public AsyncTaskConsumeResult consume(final AsyncTask task) {
        final AsyncTaskProcessor processor = processorsByType.get(task.getType());
        Assert.notNull(processor, messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_TYPE_NOT_SUPPORTED, task.getType()));
        return AsyncTaskConsumeResult.of(processor.consume(task));
    }

    private List<AsyncTask> toDto(final List<AsyncTaskEntity> entities) {
        return entities.stream().map(asyncTaskMapper::toDto).collect(Collectors.toList());
    }

    private Sort sortOf(final AsyncTaskFilterVO filter) {
        final AsyncTaskSortField sortBy = Optional.ofNullable(filter.getSortBy()).orElse(CREATED);
        final Sort.Direction direction = filter.isAscending() ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(direction, sortBy.getFieldName());
    }

    private boolean isPaged(final AsyncTaskFilterVO filter) {
        return filter.getPageSize() != null && filter.getPageSize() > 0;
    }

    /**
     * Pages are counted from 1, as they are elsewhere in this API.
     */
    private Pageable pageable(final AsyncTaskFilterVO filter, final Sort sort) {
        final int page = filter.getPage() == null ? 0 : Math.max(filter.getPage() - 1, 0);
        return PageRequest.of(page, filter.getPageSize(), sort);
    }

    private AsyncTaskEntity find(final String id) {
        Assert.hasText(id, messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_ID_REQUIRED));
        return repository.findById(id).orElseThrow(() -> new IllegalArgumentException(
                messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_NOT_FOUND, id)));
    }

    private AsyncTaskEntity lock(final String id) {
        Assert.hasText(id, messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_ID_REQUIRED));
        return repository.lock(id).orElseThrow(() -> new IllegalArgumentException(
                messageHelper.getMessage(MessageConstants.ERROR_ASYNC_TASK_NOT_FOUND, id)));
    }

    /**
     * A report carries exactly what its status is about - a result on success, an error text on
     * failure, nothing otherwise - so success without a size cannot be stored.
     */
    private void assertPayloadForStatus(final AsyncTaskStatus target, final AsyncTaskResult result,
                                        final String errorMessage) {
        if (AsyncTaskStatus.SUCCESS == target) {
            Assert.notNull(result, messageHelper.getMessage(
                    MessageConstants.ERROR_ASYNC_TASK_PAYLOAD_REQUIRED, RESULT_FIELD, target));
        } else {
            Assert.isNull(result, messageHelper.getMessage(
                    MessageConstants.ERROR_ASYNC_TASK_PAYLOAD_UNEXPECTED, RESULT_FIELD, target));
        }
        if (AsyncTaskStatus.FAILED == target) {
            Assert.hasText(errorMessage, messageHelper.getMessage(
                    MessageConstants.ERROR_ASYNC_TASK_PAYLOAD_REQUIRED, ERROR_MESSAGE_FIELD, target));
        } else {
            Assert.isTrue(!StringUtils.hasText(errorMessage), messageHelper.getMessage(
                    MessageConstants.ERROR_ASYNC_TASK_PAYLOAD_UNEXPECTED, ERROR_MESSAGE_FIELD, target));
        }
    }

    private void assertPayloadMatches(final AsyncTaskType taskType, final AsyncTaskType payloadType) {
        Assert.isTrue(payloadType == null || payloadType == taskType, messageHelper.getMessage(
                MessageConstants.ERROR_ASYNC_TASK_PAYLOAD_TYPE_MISMATCH, payloadType, taskType));
    }

    private String toJson(final Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(messageHelper.getMessage(
                    MessageConstants.ERROR_ASYNC_TASK_RESULT_INVALID, e.getMessage()), e);
        }
    }
}
