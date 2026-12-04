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

package com.epam.pipeline.manager.search;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.config.JsonMapper;
import com.epam.pipeline.entity.search.SearchDocumentType;
import com.epam.pipeline.exception.search.SearchException;
import com.epam.pipeline.manager.preference.AbstractSystemPreference;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.user.UserManager;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchRequestBuilderIndexNamesTest {

    private static final Map<SearchDocumentType, String> DEFAULT_INDICES =
            SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX.getDefaultValue();

    private final PreferenceManager preferenceManager = mock(PreferenceManager.class);
    private final SearchRequestBuilder builder = new SearchRequestBuilder(preferenceManager,
            mock(AuthManager.class), mock(UserManager.class), mock(MessageHelper.class));

    @Test
    void shouldReadIndicesOfAllTypesWithoutTypeFilter() {
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX))
                .thenReturn(DEFAULT_INDICES);

        final String[] indices = builder.buildIndexNames(Collections.emptyList());

        assertEquals(DEFAULT_INDICES.size(), indices.length);
        assertTrue(Arrays.asList(indices).containsAll(DEFAULT_INDICES.values()));
        assertFalse(Arrays.asList(indices).contains("cp-*"));
        verify(preferenceManager, never()).getPreference(SystemPreferences.SEARCH_ELASTIC_CP_INDEX_PREFIX);
    }

    @Test
    void shouldReadEachIndexOnceWithoutTypeFilter() {
        final Map<SearchDocumentType, String> indices = new HashMap<>();
        indices.put(SearchDocumentType.S3_FILE, "cp-file*");
        indices.put(SearchDocumentType.GS_FILE, "cp-file*");
        indices.put(SearchDocumentType.TOOL, "cp-tool");
        indices.put(SearchDocumentType.FOLDER, "");
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX))
                .thenReturn(indices);

        assertArrayEquals(new String[]{"cp-file*", "cp-tool"}, builder.buildIndexNames(null));
    }

    @Test
    void shouldReadIndicesOfFilteredTypes() {
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX))
                .thenReturn(DEFAULT_INDICES);

        assertArrayEquals(new String[]{"cp-az-blob*", "cp-pipeline-run"}, builder.buildIndexNames(
                Arrays.asList(SearchDocumentType.AZ_BLOB_FILE, SearchDocumentType.PIPELINE_RUN)));
    }

    @Test
    void shouldFailWithoutTypeFilterIfNoIndexIsSet() {
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX))
                .thenReturn(Collections.singletonMap(SearchDocumentType.TOOL, ""));

        assertThrows(SearchException.class, () -> builder.buildIndexNames(Collections.emptyList()));
    }

    @Test
    void shouldFailForTypeWithoutIndex() {
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX))
                .thenReturn(Collections.singletonMap(SearchDocumentType.TOOL, "cp-tool"));

        assertThrows(SearchException.class, () ->
                builder.buildIndexNames(Collections.singletonList(SearchDocumentType.FOLDER)));
    }

    @Test
    void shouldFailWithoutIndicesWithOrWithoutTypeFilter() {
        when(preferenceManager.getPreference(SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX))
                .thenReturn(Collections.emptyMap());

        assertThrows(SearchException.class, () -> builder.buildIndexNames(Collections.emptyList()));
        assertThrows(SearchException.class, () ->
                builder.buildIndexNames(Collections.singletonList(SearchDocumentType.TOOL)));
    }

    @Test
    void shouldHaveDefaultIndexForEveryTypeAsTheSearchAgentNamesIt() {
        // sync.index.common.prefix and sync.<type>.index.name of the search agent (elasticsearch-agent), with a
        // wildcard for the indices it writes per storage (files) or per pipeline (code), e.g. cp-az-blob-<id>
        final Map<SearchDocumentType, String> expected = new EnumMap<>(SearchDocumentType.class);
        expected.put(SearchDocumentType.PIPELINE_RUN, "cp-pipeline-run");
        expected.put(SearchDocumentType.S3_FILE, "cp-s3-file*");
        expected.put(SearchDocumentType.AZ_BLOB_FILE, "cp-az-blob*");
        expected.put(SearchDocumentType.NFS_FILE, "cp-nfs-file*");
        expected.put(SearchDocumentType.GS_FILE, "cp-gs-file*");
        expected.put(SearchDocumentType.S3_STORAGE, "cp-s3-storage");
        expected.put(SearchDocumentType.AZ_BLOB_STORAGE, "cp-az-storage");
        expected.put(SearchDocumentType.NFS_STORAGE, "cp-nfs-storage");
        expected.put(SearchDocumentType.GS_STORAGE, "cp-gs-storage");
        expected.put(SearchDocumentType.TOOL, "cp-tool");
        expected.put(SearchDocumentType.DOCKER_REGISTRY, "cp-docker-registry");
        expected.put(SearchDocumentType.TOOL_GROUP, "cp-tool-group");
        expected.put(SearchDocumentType.FOLDER, "cp-folder");
        expected.put(SearchDocumentType.CONFIGURATION, "cp-run-configuration");
        expected.put(SearchDocumentType.PIPELINE, "cp-pipeline");
        expected.put(SearchDocumentType.ISSUE, "cp-issue");
        expected.put(SearchDocumentType.METADATA_ENTITY, "cp-metadata-entity");
        expected.put(SearchDocumentType.PIPELINE_CODE, "cp-pipeline-code*");

        assertEquals(EnumSet.allOf(SearchDocumentType.class), expected.keySet());
        assertEquals(expected, DEFAULT_INDICES);
    }

    @Test
    void shouldReadDefaultBackAsPreferenceManagerStoresIt() {
        // PreferenceManager serializes the default of a preference that is not set, and parses it back
        new JsonMapper().afterPropertiesSet();
        final AbstractSystemPreference.ObjectPreference<Map<SearchDocumentType, String>> preference =
                SystemPreferences.SEARCH_ELASTIC_TYPE_INDEX_PREFIX;

        assertEquals(DEFAULT_INDICES, preference.parse(preference.serialize(DEFAULT_INDICES)));
    }
}
