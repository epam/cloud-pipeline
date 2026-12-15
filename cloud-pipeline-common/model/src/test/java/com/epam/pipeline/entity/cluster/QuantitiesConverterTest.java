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
package com.epam.pipeline.entity.cluster;

import io.fabric8.kubernetes.api.model.Quantity;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class QuantitiesConverterTest {

    @Test
    public void shouldKeepUnitsOfQuantities() {
        final Map<String, Quantity> quantities = new HashMap<>();
        quantities.put("cpu", new Quantity("3920m"));
        quantities.put("memory", new Quantity("32939196Ki"));
        quantities.put("pods", new Quantity("110"));

        final Map<String, String> expected = new HashMap<>();
        expected.put("cpu", "3920m");
        expected.put("memory", "32939196Ki");
        expected.put("pods", "110");
        assertEquals(expected, QuantitiesConverter.convertQuantityMap(quantities));
    }

    @Test
    public void shouldReturnNullForMissingQuantities() {
        assertNull(QuantitiesConverter.convertQuantityMap(null));
    }
}
