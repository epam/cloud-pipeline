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
package com.epam.pipeline.elasticsearchagent.exception;

/**
 * Thrown when the API fails for one entity - it answers with an error, with an unexpected HTTP status, or cannot be
 * reached - so that the entity cannot be loaded, and a document cannot be built for it. Such a failure may pass, as
 * an outage does, or fail again at each attempt, as a broken entity does.
 */
public class EntityLoadException extends RuntimeException {

    public EntityLoadException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
