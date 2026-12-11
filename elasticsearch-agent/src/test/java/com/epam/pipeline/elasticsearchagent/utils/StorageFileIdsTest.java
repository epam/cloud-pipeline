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

import com.epam.pipeline.elasticsearchagent.service.impl.converter.storage.StorageFileMapper;
import com.epam.pipeline.elasticsearchagent.model.PermissionsContainer;
import com.epam.pipeline.entity.datastorage.DataStorageFile;
import com.epam.pipeline.entity.datastorage.S3bucketDataStorage;
import com.epam.pipeline.entity.datastorage.StoragePolicy;
import com.epam.pipeline.entity.search.SearchDocumentType;
import org.elasticsearch.common.bytes.BytesReference;
import org.elasticsearch.common.xcontent.XContentHelper;
import org.elasticsearch.common.xcontent.XContentType;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageFileIdsTest {

    private static final long STORAGE_ID = 7L;
    private static final int SHA256_HEX_LENGTH = 64;

    @Test
    void shouldGiveTheSameFileTheSameId() {
        final String id = StorageFileIds.of(STORAGE_ID, "data/file.txt", "STANDARD");

        assertEquals(id, StorageFileIds.of(STORAGE_ID, "data/file.txt", "STANDARD"));
        assertEquals(SHA256_HEX_LENGTH, id.length());
        assertNotEquals(id, StorageFileIds.of(STORAGE_ID + 1, "data/file.txt", "STANDARD"));
        assertNotEquals(id, StorageFileIds.of(STORAGE_ID, "data/file2.txt", "STANDARD"));
        assertNotEquals(id, StorageFileIds.of(STORAGE_ID, "data/file.txt", "GLACIER"));
    }

    @Test
    void shouldIdTheDocumentOfAFileByItsStoragePathAndClass() {
        final StorageFileMapper mapper = new StorageFileMapper();
        final S3bucketDataStorage storage = new S3bucketDataStorage(STORAGE_ID, "bucket", "bucket",
                new StoragePolicy(), null);
        final DataStorageFile archived = file("GLACIER");
        final DataStorageFile restored = file("STANDARD");

        assertEquals(StorageFileIds.of(STORAGE_ID, "data/file.txt", "GLACIER"), mapper.documentId(archived, storage));
        assertNotEquals(mapper.documentId(archived, storage), mapper.documentId(restored, storage));
        final DataStorageFile plain = file(null);
        plain.setLabels(null);
        assertEquals(StorageFileIds.of(STORAGE_ID, "data/file.txt", "STANDARD"), mapper.documentId(plain, storage));
    }

    @Test
    void shouldStampTheDocumentWithWhenItWasIndexed() {
        final long before = System.currentTimeMillis();
        final Map<String, Object> document = XContentHelper.convertToMap(BytesReference.bytes(
                new StorageFileMapper().fileToDocument(file("STANDARD"),
                        new S3bucketDataStorage(STORAGE_ID, "bucket", "bucket", new StoragePolicy(), null), "us-east-1",
                        new PermissionsContainer(), SearchDocumentType.S3_FILE)), false, XContentType.JSON).v2();

        assertTrue(((Number) document.get(StorageFileIds.INDEXED_AT_FIELD)).longValue() >= before);
    }

    private static DataStorageFile file(final String storageClass) {
        final DataStorageFile file = new DataStorageFile();
        file.setPath("data/file.txt");
        file.setName("file.txt");
        file.setSize(1L);
        file.setChanged("2026-12-10 12:00:00.000");
        file.setLabels(storageClass == null ? Collections.emptyMap()
                : Collections.singletonMap(ESConstants.STORAGE_CLASS_LABEL, storageClass));
        return file;
    }
}
