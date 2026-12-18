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

package com.epam.pipeline.manager.app;

import com.epam.pipeline.entity.app.ApplicationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ApplicationInfoManagerTest {

    private static final String URL_FULL =
            "https://cp.example.com:443/pipeline/my-brand-remote.0.16.0.1111.abc.vsix";
    private static final String URL_SHORT = "https://cp.example.com:443/pipeline/my-brand-remote.vsix";

    @Test
    public void shouldReportVscodeExtensionUrls() {
        final ApplicationInfo info = manager(URL_FULL, URL_SHORT).getInfo();

        assertEquals(URL_FULL, info.getVscodeExtensionUrlFull());
        assertEquals(URL_SHORT, info.getVscodeExtensionUrlShort());
        assertEquals("pretty", info.getPrettyName());
    }

    @Test
    public void shouldReportEmptyVscodeExtensionUrlsIfNotPublished() {
        final ApplicationInfo info = manager("", "").getInfo();

        assertEquals("", info.getVscodeExtensionUrlFull());
        assertEquals("", info.getVscodeExtensionUrlShort());
        assertEquals(Collections.emptyMap(), info.getComponents());
    }

    private ApplicationInfoManager manager(final String urlFull, final String urlShort) {
        return new ApplicationInfoManager("classpath:no-such-components-versions.json", "pretty",
                new DefaultResourceLoader(), urlFull, urlShort);
    }
}
