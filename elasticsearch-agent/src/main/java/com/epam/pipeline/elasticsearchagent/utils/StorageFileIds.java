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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * The document ids of the storage file indexes: the same file always gets the same id, so writing it again
 * overwrites its document instead of adding one, and an index can be updated in place.
 * A restored archived file has a second document, in the STANDARD class beside its archive class: the class is
 * part of the id.
 */
public final class StorageFileIds {

    public static final String INDEXED_AT_FIELD = "indexed_at";
    private static final String SEPARATOR = ":";

    private StorageFileIds() {
        // no-op
    }

    public static String of(final Long storageId, final String path, final String storageClass) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final String key = storageId + SEPARATOR + storageClass + SEPARATOR + path;
            return HexFormat.of().formatHex(digest.digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
