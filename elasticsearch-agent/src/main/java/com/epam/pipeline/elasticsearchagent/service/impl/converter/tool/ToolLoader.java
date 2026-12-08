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
package com.epam.pipeline.elasticsearchagent.service.impl.converter.tool;

import com.epam.pipeline.elasticsearchagent.model.ToolWithDescription;
import com.epam.pipeline.elasticsearchagent.service.impl.CloudPipelineAPIClient;
import com.epam.pipeline.elasticsearchagent.service.impl.converter.AbstractCloudPipelineEntityLoader;
import com.epam.pipeline.entity.docker.ToolDescription;
import com.epam.pipeline.entity.pipeline.Tool;
import com.epam.pipeline.entity.security.acl.AclClass;
import com.epam.pipeline.exception.PipelineResponseApiException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ToolLoader extends AbstractCloudPipelineEntityLoader<ToolWithDescription> {

    public ToolLoader(final CloudPipelineAPIClient apiClient) {
        super(apiClient);
    }

    @Override
    protected ToolWithDescription fetchEntity(final Long id) {
        final Tool tool = getApiClient().loadTool(String.valueOf(id));
        return new ToolWithDescription(tool, loadToolDescription(tool));
    }

    /**
     * The versions of a tool are read from its docker registry. If the registry answers that the image is not
     * there (404), the tool is indexed without versions. Any other error, e.g. the registry cannot be reached,
     * fails the tool, as it may pass.
     */
    private ToolDescription loadToolDescription(final Tool tool) {
        try {
            return getApiClient().loadToolDescription(tool.getId());
        } catch (PipelineResponseApiException e) {
            if (!isImageNotFound(e)) {
                throw e;
            }
            log.warn("Cannot load the versions of tool {} ({}), so it is indexed without versions: {}",
                    tool.getId(), tool.getImage(), e.getMessage());
            final ToolDescription description = new ToolDescription();
            description.setToolId(tool.getId());
            return description;
        }
    }

    @Override
    protected String getOwner(final ToolWithDescription entity) {
        return entity.getTool().getOwner();
    }

    @Override
    protected AclClass getAclClass(final ToolWithDescription entity) {
        return entity.getTool().getAclClass();
    }

    private static boolean isImageNotFound(final PipelineResponseApiException e) {
        final String message = StringUtils.defaultString(e.getMessage());
        return message.contains("404 Not Found") || message.contains("NAME_UNKNOWN")
                || message.contains("MANIFEST_UNKNOWN");
    }

    /**
     * The answer of the API for a deleted entity ({@code error.tool.not.found}). The default one would also match
     * the answer for another entity it refers to, e.g. a deleted pipeline with the same ID.
     */
    @Override
    protected String buildNotFoundErrorMessage(final Long id) {
        return String.format("Tool with requested id: '%d' was not found", id);
    }
}
