/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.cluster.pool;

import com.epam.pipeline.entity.cluster.AMIConfiguration;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.cluster.pool.NodePoolType;
import com.epam.pipeline.manager.cloud.aws.capacityreservation.AwsCapacityReservationService;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NodePoolUtilsTest {

    @Test
    public void shouldTellAPoolWhoseLaunchConfigurationTargetsAReservation() {
        assertTrue(NodePoolUtils.targetsCapacityReservation(poolWithSpec(Collections.singletonMap(
                AwsCapacityReservationService.CAPACITY_RESERVATION_SPECIFICATION, Collections.emptyMap()))));
    }

    @Test
    public void shouldNotTellAPoolWhoseSpecificationIsAboutSomethingElse() {
        assertFalse(NodePoolUtils.targetsCapacityReservation(poolWithSpec(Collections.singletonMap(
                "IamInstanceProfile", Collections.emptyMap()))));
    }

    @Test
    public void shouldNotTellAPoolWithNoSpecificationOrNoLaunchConfiguration() {
        assertFalse(NodePoolUtils.targetsCapacityReservation(poolWithSpec(null)));
        assertFalse(NodePoolUtils.targetsCapacityReservation(new NodePool()));
    }

    @Test
    public void shouldTellAShareablePool() {
        final NodePool pool = new NodePool();
        pool.setPoolType(NodePoolType.SHAREABLE_NODE);

        assertTrue(NodePoolUtils.isShareable(pool));
    }

    @Test
    public void shouldNotTellAPoolOfAnotherTypeOrNoPoolAtAll() {
        final NodePool standard = new NodePool();
        standard.setPoolType(NodePoolType.STANDARD);

        assertFalse(NodePoolUtils.isShareable(standard));
        assertFalse(NodePoolUtils.isShareable(new NodePool()));
        assertFalse(NodePoolUtils.isShareable(null));
    }

    private NodePool poolWithSpec(final Map<String, Object> additionalSpec) {
        final AMIConfiguration amiConfiguration = new AMIConfiguration();
        amiConfiguration.setAdditionalSpec(additionalSpec);
        final NodePool pool = new NodePool();
        pool.setAmiConfiguration(amiConfiguration);
        return pool;
    }
}
