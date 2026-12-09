/*
 * Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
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
package com.epam.pipeline.elasticsearchagent.service.impl.converter.run;

import com.epam.pipeline.elasticsearchagent.model.PermissionsContainer;
import com.epam.pipeline.elasticsearchagent.model.PipelineRunWithLog;
import com.epam.pipeline.elasticsearchagent.service.impl.CloudPipelineAPIClient;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.AbstractCloudPipelineEntityLoader;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.exception.PipelineResponseApiException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Collections;

@Component
@Slf4j
public class PipelineRunLoader extends AbstractCloudPipelineEntityLoader<PipelineRunWithLog> {

    public PipelineRunLoader(final CloudPipelineAPIClient apiClient) {
        super(apiClient);
    }

    @Override
    protected PipelineRunWithLog fetchEntity(final Long id) {
        return getApiClient().loadPipelineRunWithLogs(id);
    }

    @Override
    protected String getOwner(final PipelineRunWithLog entity) {
        return entity.getPipelineRun().getOwner();
    }

    @Override
    protected AclClass getAclClass(final PipelineRunWithLog entity) {
        return null;
    }

    /**
     * A run gets the permissions of its pipeline. A run without a pipeline, or whose pipeline was deleted, is
     * visible to its owner only.
     */
    @Override
    protected PermissionsContainer loadPermissions(final Long id, final AclClass entityClass) {
        PipelineRun run = getApiClient().loadPipelineRun(id);
        Long pipelineId = run.getPipelineId();
        if (pipelineId == null) {
            return getOwnerPermissions(run);
        }
        try {
            return super.loadPermissions(pipelineId, AclClass.PIPELINE);
        } catch (PipelineResponseApiException e) {
            if (!isPipelineNotFound(e, pipelineId)) {
                throw e;
            }
            log.warn("The pipeline {} of run {} does not exist, so the run is visible to its owner only: {}",
                    pipelineId, id, e.getMessage());
            return getOwnerPermissions(run);
        }
    }

    private static PermissionsContainer getOwnerPermissions(final PipelineRun run) {
        final PermissionsContainer permissionsContainer = new PermissionsContainer();
        permissionsContainer.add(Collections.emptyList(), run.getOwner());
        return permissionsContainer;
    }

    /**
     * The API answers "Error: entity with id '1,017' and class 'PIPELINE' was not found." for a deleted pipeline.
     */
    private static boolean isPipelineNotFound(final PipelineResponseApiException e, final Long pipelineId) {
        final String message = StringUtils.defaultString(e.getMessage()).replaceAll("[^\\w\\s]", "");
        return message.contains(String.format("entity with id %d and class PIPELINE was not found", pipelineId));
    }
}
