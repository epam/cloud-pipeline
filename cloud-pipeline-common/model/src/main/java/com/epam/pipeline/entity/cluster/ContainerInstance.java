/*
 * Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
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

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ContainerInstance {

    private String name;
    private Map<String, String> requests;
    private Map<String, String> limits;
    private ContainerInstanceStatus status;

    public ContainerInstance() {
        this.requests = new HashMap<>();
        this.limits = new HashMap<>();
    }

    public boolean isRunning() {
        return Objects.nonNull(status) && ContainerInstanceStatus.RUNNING.equals(status.getStatus());
    }

    public boolean isPending() {
        return Objects.nonNull(status) && ContainerInstanceStatus.WAITING.equals(status.getStatus());
    }
}
