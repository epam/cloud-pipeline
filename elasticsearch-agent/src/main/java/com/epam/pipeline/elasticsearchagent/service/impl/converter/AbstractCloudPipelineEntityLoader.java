/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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
package com.epam.pipeline.elasticsearchagent.service.impl.converter;

import com.epam.pipeline.elasticsearchagent.exception.EntityLoadException;
import com.epam.pipeline.elasticsearchagent.exception.EntityNotFoundException;
import com.epam.pipeline.elasticsearchagent.model.EntityContainer;
import com.epam.pipeline.elasticsearchagent.model.PermissionsContainer;
import com.epam.pipeline.elasticsearchagent.service.EntityLoader;
import com.epam.pipeline.elasticsearchagent.service.impl.CloudPipelineAPIClient;
import com.epam.pipeline.entity.metadata.MetadataEntry;
import com.epam.pipeline.entity.metadata.PipeConfValue;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.exception.PipelineResponseApiException;
import com.epam.pipeline.exception.PipelineResponseException;
import com.epam.pipeline.vo.EntityPermissionVO;
import com.epam.pipeline.vo.EntityVO;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Getter
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractCloudPipelineEntityLoader<T> implements EntityLoader<T> {

    private static final String USER_NOT_FOUND = "User with identifier not found";
    private static final String USER_ID_NOT_FOUND = "Failed to find user by id";

    private final CloudPipelineAPIClient apiClient;

    /**
     * @throws EntityNotFoundException if the API answers that the entity does not exist
     * @throws EntityLoadException if the API fails for the entity in any other way: it answers with an error,
     *                             with an unexpected HTTP status, or cannot be reached
     */
    @Override
    public Optional<EntityContainer<T>> loadEntity(final Long id) throws EntityNotFoundException {
        try {
            return Optional.of(buildContainer(id));
        } catch (PipelineResponseException e) {
            final String errorMessageWithId = buildNotFoundErrorMessage(id);
            log.debug("Expected error message: {}", errorMessageWithId);
            if (e instanceof PipelineResponseApiException && isNotFound(e.getMessage(), errorMessageWithId)) {
                throw new EntityNotFoundException(e);
            }
            log.error(e.getMessage(), e);
            throw new EntityLoadException(String.format("%s cannot load the entity %d: %s",
                    getClass().getSimpleName(), id, e.getMessage()), e);
        }
    }

    /**
     * The API formats an ID with grouping (e.g. '1,234'), and quotes it, so both messages are compared without
     * punctuation. The expected message shall start at a word: "17 was not found" is not "7 was not found".
     */
    private static boolean isNotFound(final String message, final String expected) {
        return Pattern.compile("(?<!\\w)" + Pattern.quote(withoutPunctuation(expected)))
                .matcher(withoutPunctuation(message))
                .find();
    }

    private static String withoutPunctuation(final String message) {
        return StringUtils.defaultString(message).replaceAll("[^\\w\\s]", "");
    }

    protected abstract T fetchEntity(Long id);

    protected abstract String getOwner(T entity);

    protected abstract AclClass getAclClass(T entity);

    protected EntityContainer<T> buildContainer(final Long id) throws EntityNotFoundException {
        final T entity = fetchEntity(id);
        if (entity == null) {
            throw new EntityNotFoundException(
                    String.format("%s: Failed to find entity with id %d.", this.getClass().getSimpleName(), id));
        }
        return EntityContainer.<T>builder()
                .entity(entity)
                .owner(loadUser(getOwner(entity)))
                .metadata(loadMetadata(id, getAclClass(entity)))
                .permissions(loadPermissions(id, getAclClass(entity)))
                .build();
    }

    protected PermissionsContainer loadPermissions(final Long id, final AclClass entityClass) {
        PermissionsContainer permissionsContainer = new PermissionsContainer();
        if (entityClass == null) {
            return permissionsContainer;
        }
        EntityPermissionVO entityPermission = apiClient.loadPermissionsForEntity(id, entityClass);

        if (entityPermission != null) {
            String owner = entityPermission.getOwner();
            permissionsContainer.add(entityPermission.getPermissions(), owner);
        }

        return permissionsContainer;
    }

    /**
     * Loads the owner of an entity. If the API answers that the owner does not exist, e.g. a deleted user, or an
     * all-digits user name that the API reads as an ID, the entity is indexed with the owner's name only. Any other
     * error fails the entity.
     */
    protected PipelineUser loadUser(final String username) {
        if (StringUtils.isBlank(username)) {
            return null;
        }
        try {
            return apiClient.loadUserByName(username);
        } catch (PipelineResponseApiException e) {
            if (!isUserNotFound(e)) {
                throw e;
            }
            log.warn("Cannot load the owner {}, so the entity is indexed with the owner name only: {}",
                    username, e.getMessage());
            return new PipelineUser(username);
        }
    }

    /**
     * The answers of the API for a user that does not exist, e.g. a deleted one, and for an all-digits user name,
     * which the API reads as an ID.
     */
    private static boolean isUserNotFound(final PipelineResponseApiException e) {
        final String message = StringUtils.defaultString(e.getMessage());
        return message.contains(USER_NOT_FOUND) || message.contains(USER_ID_NOT_FOUND);
    }

    protected Map<String, String> loadMetadata(final Long id,
                                               final AclClass aclClass) {
        if (aclClass == null) {
            return Collections.emptyMap();
        }
        List<MetadataEntry> metadataEntries = apiClient
                .loadMetadataEntry(Collections.singletonList(new EntityVO(id, aclClass)));
        return prepareMetadataForEntity(metadataEntries);
    }

    protected Map<String, String> prepareMetadataForEntity(final List<MetadataEntry> metadataEntries) {
        Map<String, String> metadata = null;
        if (!CollectionUtils.isEmpty(metadataEntries) && metadataEntries.size() == 1) {
            metadata = Stream.of(MapUtils.emptyIfNull(metadataEntries.get(0).getData()))
                    .map(Map::entrySet)
                    .flatMap(Set::stream)
                    .collect(HashMap::new,
                        (map, entry) -> {
                            final String value = Optional.ofNullable(entry.getValue())
                                .map(PipeConfValue::getValue)
                                .orElse(null);
                            map.put(entry.getKey(), value);
                        },
                        HashMap::putAll);
        }
        return MapUtils.emptyIfNull(metadata);
    }

    protected String buildNotFoundErrorMessage(final Long id) {
        return String.format("%d was not found", id);
    }
}
