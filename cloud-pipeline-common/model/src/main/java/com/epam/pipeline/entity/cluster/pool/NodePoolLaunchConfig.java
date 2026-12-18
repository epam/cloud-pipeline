/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.pipeline.entity.cluster.pool;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The part of a node pool's launch configuration a client reads: the selector that places the pool's runs on its
 * nodes. The API's own class carries more, which a client deserializing this one ignores.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NodePoolLaunchConfig {

    private KubeAssignPolicy kubeAssignPolicy;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KubeAssignPolicy {
        private Selector selector;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Selector {
        private String label;
        private String value;
    }
}
