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
package com.epam.pipeline.elasticsearchagent.service.impl;

import com.epam.pipeline.elasticsearch.ElasticStackVersion;
import com.epam.pipeline.elasticsearch.client.ElasticsearchServiceClient;
import com.epam.pipeline.elasticsearch.model.DocWriteRequest;
import com.epam.pipeline.elasticsearchagent.exception.ElasticClientException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.IOUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.util.ResourceUtils;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class ElasticIndexService {

    private final ElasticsearchServiceClient elasticsearchServiceClient;

    public ElasticStackVersion getVersion() {
        return elasticsearchServiceClient.getVersion();
    }

    public void createIndexIfNotExist(final String indexName, final String settingsFilePath)
            throws ElasticClientException {
        elasticsearchServiceClient.createIndex(indexName, readMapping(settingsFilePath));
    }

    /**
     * @return the mappings and settings of an index, as the JSON file at the path has them
     */
    public String readMapping(final String settingsFilePath) throws ElasticClientException {
        try (InputStream fileStream = openJsonMapping(settingsFilePath)) {
            return IOUtils.toString(fileStream, Charset.defaultCharset());
        } catch (IOException e) {
            throw new ElasticClientException("Failed to read the index mapping " + settingsFilePath, e);
        }
    }

    public List<DocWriteRequest> getDeleteRequestsByTerm(final String field,
                                                         final String value,
                                                         final String indexName) {
        return elasticsearchServiceClient.getDeleteRequestsByTerm(field, value, indexName);
    }

    public List<DocWriteRequest> getDeleteRequests(final String id,
                                                   final String indexName) {
        return elasticsearchServiceClient.getDeleteRequests(id, indexName);
    }

    private InputStream openJsonMapping(final String path) throws FileNotFoundException {
        if (path.startsWith(ResourceUtils.CLASSPATH_URL_PREFIX)) {
            final InputStream classPathResource = getClass().getResourceAsStream(path
                    .substring(ResourceUtils.CLASSPATH_URL_PREFIX.length()));
            Assert.notNull(classPathResource, String.format("Failed to resolve path: %s", path));
            return classPathResource;
        }
        if (path.startsWith(ResourceUtils.FILE_URL_PREFIX)) {
            return new FileInputStream(path.substring(ResourceUtils.FILE_URL_PREFIX.length()));
        }
        throw new IllegalArgumentException("Unsupported mapping file: " + path);
    }
}
