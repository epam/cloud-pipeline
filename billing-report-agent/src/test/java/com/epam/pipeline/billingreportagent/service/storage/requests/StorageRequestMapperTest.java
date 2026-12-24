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

package com.epam.pipeline.billingreportagent.service.storage.requests;

import com.epam.pipeline.billingreportagent.model.storage.requests.StorageRequest;
import com.epam.pipeline.billingreportagent.service.impl.TestUtils;
import com.epam.pipeline.entity.user.PipelineUser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class StorageRequestMapperTest {

    private static final long USER_ID = 3L;
    private static final long STORAGE_ID = 7L;
    private static final long READ_REQUESTS = 10L;
    private static final long WRITE_REQUESTS = 5L;
    private static final long TOTAL_REQUESTS = 15L;
    private static final LocalDateTime CREATED = LocalDateTime.parse("2024-05-10T12:30:15");
    private static final LocalDateTime PERIOD = LocalDate.parse("2024-05-31").atTime(LocalTime.MAX);

    @Test
    public void shouldMapStorageRequests() throws IOException {
        final PipelineUser user = new PipelineUser();
        user.setId(USER_ID);
        user.setUserName("user");
        final StorageRequest requests = StorageRequest.builder()
                .user(user)
                .storageId(STORAGE_ID)
                .storageName("storage")
                .readRequests(READ_REQUESTS)
                .writeRequests(WRITE_REQUESTS)
                .totalRequests(TOTAL_REQUESTS)
                .createdDate(CREATED)
                .period(PERIOD)
                .build();

        final Map<String, Object> document = TestUtils.getPuttedObject(new StorageRequestMapper().map(requests));

        assertEquals("2024-05-10T12:30:15.000", document.get("created_date"));
        assertEquals("2024-05-31T23:59:59.999999999", document.get("period"));
        assertEquals("user", document.get("user"));
        assertEquals(USER_ID, ((Number) document.get("user_id")).longValue());
        assertEquals(STORAGE_ID, ((Number) document.get("storage_id")).longValue());
        assertEquals("storage", document.get("storage_name"));
        assertEquals(READ_REQUESTS, ((Number) document.get("read_requests")).longValue());
        assertEquals(WRITE_REQUESTS, ((Number) document.get("write_requests")).longValue());
        assertEquals(TOTAL_REQUESTS, ((Number) document.get("total_requests")).longValue());
    }
}
