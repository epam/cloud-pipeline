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

import com.epam.pipeline.entity.search.index.SearchIndexServiceStorages;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class StorageFilterCoverageTest {

    private static final long LARGE = 20_000_000L;

    @Test
    public void shouldCoverAllWithOneServiceOfAllStorages() {
        final StorageFilterCoverage coverage = coverage((SearchIndexServiceStorages) null);

        assertThat(coverage.isOverlapping()).isFalse();
        assertThat(coverage.isUncovered()).isFalse();
    }

    @Test
    public void shouldNotJudgeTheCoverageOfNoService() {
        final StorageFilterCoverage coverage = new StorageFilterCoverage(Collections.emptyList());

        assertThat(coverage.isOverlapping()).isFalse();
        assertThat(coverage.isUncovered()).isFalse();
    }

    @Test
    public void shouldCoverAllWithAdjacentRanges() {
        final StorageFilterCoverage coverage = coverage(range(0, LARGE, true), range(LARGE, null, false));

        assertThat(coverage.isOverlapping()).isFalse();
        assertThat(coverage.isUncovered()).isFalse();
    }

    @Test
    public void shouldFindAGapBetweenRanges() {
        assertThat(coverage(range(0, LARGE, true), range(LARGE + 1, null, false)).isUncovered()).isTrue();
    }

    @Test
    public void shouldFindTheUnsizedStoragesTakenTwiceOrByNone() {
        assertThat(coverage(range(0, LARGE, true), range(LARGE, null, true)).isOverlapping()).isTrue();
        assertThat(coverage(range(0, LARGE, false), range(LARGE, null, false)).isUncovered()).isTrue();
    }

    @Test
    public void shouldFindOverlappingRanges() {
        assertThat(coverage(range(0, LARGE + 1, true), range(LARGE, null, false)).isOverlapping()).isTrue();
    }

    @Test
    public void shouldCoverAllWithAnAttributeAndItsExclusion() {
        final StorageFilterCoverage coverage = coverage(
                attributes("tier=large", null), attributes(null, "tier=large"));

        assertThat(coverage.isOverlapping()).isFalse();
        assertThat(coverage.isUncovered()).isFalse();
    }

    @Test
    public void shouldFindTheStoragesWithOtherValuesOfAnIncludedAttribute() {
        final StorageFilterCoverage coverage = coverage(
                attributes("tier=large", null), attributes("tier=small", null));

        assertThat(coverage.isOverlapping()).isFalse();
        // the storages with no tier, or another one
        assertThat(coverage.isUncovered()).isTrue();
    }

    @Test
    public void shouldFindTheStoragesOfAnAttributeTakenAlsoByAnUnfilteredService() {
        assertThat(coverage(attributes("tier=large", null), null).isOverlapping()).isTrue();
    }

    @Test
    public void shouldCombineRangesAndAttributes() {
        // the large storages, except the ones of one project, go to one service; the rest to another
        final SearchIndexServiceStorages large = SearchIndexServiceStorages.builder()
                .minDocuments(LARGE).exclude("project=a").build();
        final SearchIndexServiceStorages small = range(0, LARGE, true);
        final SearchIndexServiceStorages project = SearchIndexServiceStorages.builder()
                .minDocuments(LARGE).include("project=a").build();

        assertThat(coverage(large, small, project).isOverlapping()).isFalse();
        assertThat(coverage(large, small, project).isUncovered()).isFalse();
        assertThat(coverage(large, small).isUncovered()).isTrue();
    }

    @Test
    public void shouldFindTwoServicesOfAllStoragesWithTooManyAttributesToJudge() {
        final List<SearchIndexServiceStorages> filters = new ArrayList<>();
        for (int key = 0; key < 13; key++) {
            filters.add(attributes("key" + key + "=a", null));
        }
        assertThat(new StorageFilterCoverage(filters).isOverlapping()).isFalse();
        filters.add(null);
        filters.add(null);
        assertThat(new StorageFilterCoverage(filters).isOverlapping()).isTrue();
        assertThat(new StorageFilterCoverage(filters).isUncovered()).isFalse();
    }

    private static StorageFilterCoverage coverage(final SearchIndexServiceStorages... filters) {
        return new StorageFilterCoverage(Arrays.asList(filters));
    }

    private static SearchIndexServiceStorages range(final long min, final Long max, final boolean unsized) {
        return SearchIndexServiceStorages.builder().minDocuments(min).maxDocuments(max).unsized(unsized).build();
    }

    private static SearchIndexServiceStorages attributes(final String include, final String exclude) {
        return SearchIndexServiceStorages.builder().include(include).exclude(exclude).unsized(true).build();
    }
}
