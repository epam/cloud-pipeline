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

package com.epam.pipeline.elasticsearchagent.utils;

import com.epam.pipeline.elasticsearchagent.service.impl.IndexRequestContainer;
import lombok.RequiredArgsConstructor;

import java.util.function.Consumer;

/**
 * Saves the position of a storage listing every {@code every} documents, at a page boundary, once the documents
 * listed before it are written: a pass resumed from a position whose documents were not all written would sweep
 * their previous versions in the end, as files gone.
 */
@RequiredArgsConstructor
public class ListingCheckpoint {

    public static final long EVERY = 10_000L;

    private final IndexRequestContainer container;
    private final Consumer<String> save;
    private final long every;
    private long saved;

    public ListingCheckpoint(final IndexRequestContainer container, final Consumer<String> save) {
        this(container, save, EVERY);
    }

    public void onPage(final String position) {
        if (position == null || container.getAddedCount() - saved < every) {
            return;
        }
        container.checkpoint();
        save.accept(position);
        saved = container.getAddedCount();
    }
}
