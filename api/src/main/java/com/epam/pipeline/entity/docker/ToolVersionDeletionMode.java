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

package com.epam.pipeline.entity.docker;

/**
 * Defines what is removed from a docker registry, when a tool version (a tag) is deleted.
 */
public enum ToolVersionDeletionMode {

    /**
     * Only the selected tag is removed. Other tags, that point to the same manifest, and the manifest itself
     * are kept in a registry.
     */
    TAG,

    /**
     * The manifest, the selected tag points to, is deleted. A registry removes every tag, that points
     * to the manifest, together with it.
     */
    DIGEST
}
