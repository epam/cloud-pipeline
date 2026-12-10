/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.epam.pipeline.manager.cluster.KubernetesConstants;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The pool a node belongs to is only ever stated as the {@code pool_id} label, so reading it out of that label
 * is the whole of {@link NodeInstance#getPoolId()}. It also decides who may see the node, which is why an
 * unparseable label has to come back as "no pool" rather than as some pool.
 */
public class NodeInstanceTest {

    private static final String NODE_NAME = "pool-node";
    private static final String NODE_UID = "1fb7aff6-03bf-11eb-adc1-0242ac120002";
    private static final Long POOL_ID = 7L;

    @Test
    public void shouldReadThePoolOfANodeOutOfItsLabel() {
        final NodeInstance node = new NodeInstance(nodeWithLabels(
                Collections.singletonMap(KubernetesConstants.NODE_POOL_ID_LABEL, String.valueOf(POOL_ID))));

        assertThat(node.getPoolId()).isEqualTo(POOL_ID);
    }

    @Test
    public void shouldLeaveThePoolOfANodeOutsideEveryPoolUnset() {
        final NodeInstance node = new NodeInstance(nodeWithLabels(
                Collections.singletonMap(KubernetesConstants.RUN_ID_LABEL, "42")));

        assertThat(node.getPoolId()).isNull();
    }

    @Test
    public void shouldLeaveThePoolUnsetForANodeWithNoLabelsAtAll() {
        assertThat(new NodeInstance(nodeWithLabels(null)).getPoolId()).isNull();
    }

    @Test
    public void shouldLeaveThePoolUnsetWhenTheLabelIsNotANumber() {
        final NodeInstance node = new NodeInstance(nodeWithLabels(
                Collections.singletonMap(KubernetesConstants.NODE_POOL_ID_LABEL, "not-a-pool")));

        assertThat(node.getPoolId()).isNull();
    }

    /**
     * A pool identifier is a positive sequence value, so anything else is a label that does not name a pool -
     * and must not be answered with a pool whose permissions would then be asked about.
     */
    @Test
    public void shouldLeaveThePoolUnsetWhenTheLabelIsNotAPositiveNumber() {
        assertThat(NodeInstance.resolvePoolId(
                Collections.singletonMap(KubernetesConstants.NODE_POOL_ID_LABEL, "0"))).isNull();
        assertThat(NodeInstance.resolvePoolId(
                Collections.singletonMap(KubernetesConstants.NODE_POOL_ID_LABEL, "-1"))).isNull();
        assertThat(NodeInstance.resolvePoolId(
                Collections.singletonMap(KubernetesConstants.NODE_POOL_ID_LABEL, ""))).isNull();
        assertThat(NodeInstance.resolvePoolId(
                Collections.singletonMap(KubernetesConstants.NODE_POOL_ID_LABEL,
                        "99999999999999999999999"))).isNull();
    }

    @Test
    public void shouldResolveNoPoolWithoutLabels() {
        assertThat(NodeInstance.resolvePoolId(null)).isNull();
        assertThat(NodeInstance.resolvePoolId(new HashMap<>())).isNull();
    }

    private static Node nodeWithLabels(final Map<String, String> labels) {
        final ObjectMeta metadata = new ObjectMeta();
        metadata.setUid(UUID.fromString(NODE_UID).toString());
        metadata.setName(NODE_NAME);
        metadata.setLabels(labels);
        final Node node = new Node();
        node.setMetadata(metadata);
        return node;
    }
}
