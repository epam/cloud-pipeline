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

import lombok.Value;

import java.util.function.Consumer;

/**
 * Where a storage listing resumes from, and who is told where the listing got to.
 * {@link #onPage} receives, when the next page is fetched, the position to resume from after every file of the
 * previous pages: their documents were all handed over by then.
 */
@Value
public class ListingPosition {

    public static final ListingPosition NONE = new ListingPosition(null, position -> { });

    /** The position to resume the listing from, or {@code null} to list from the start. */
    String resumeFrom;
    Consumer<String> onPage;
}
