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

package com.epam.pipeline.manager.security.acl;

import com.epam.pipeline.entity.cluster.NodeInstance;
import com.epam.pipeline.manager.security.GrantPermissionManager;
import com.epam.pipeline.security.acl.AclPermission;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.ListUtils;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Removes from a node what the caller may not see: the run on it, and its pods. See {@link HideUnreadableRun}.
 *
 * <p>This is an aspect of its own because of its order. The order puts the advice outside the method security
 * interceptor, so a list is cut down <i>after</i> {@code @PostFilter} has removed the nodes the caller may not
 * see, and the run of such a node is never checked. {@code AclAspect} keeps the default order, so it sits on
 * the other side of that interceptor and sees the list before it is filtered.
 *
 * <p>The order only has to be lower than that interceptor's, which {@code AuthorizationInterceptorsOrder}
 * sets to 700. A test counts for how many nodes the run is checked, and that test keeps the order right.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
@RequiredArgsConstructor
public class NodeRunVisibilityAspect {

    private static final String NODE = "node";
    private static final String NODES = "nodes";

    private final GrantPermissionManager permissionManager;

    @AfterReturning(pointcut = "@annotation(com.epam.pipeline.manager.security.acl.HideUnreadableRun)",
            returning = NODE)
    public void hideUnreadableRun(final NodeInstance node) {
        hideRunUnlessReadable(node);
    }

    @AfterReturning(pointcut = "@annotation(com.epam.pipeline.manager.security.acl.HideUnreadableRunList)",
            returning = NODES)
    public void hideUnreadableRuns(final List<NodeInstance> nodes) {
        ListUtils.emptyIfNull(nodes).forEach(this::hideRunUnlessReadable);
    }

    /**
     * The node's labels are kept as they are. One of them is the run id, which names the run but tells nothing
     * about it, and the node list is built from it.
     *
     * <p>A node with no run attached is cut down as well. A pool node keeps the pool's own {@code p-<N>} run
     * label until a run takes the node, and a shareable pool's node keeps that label for good, because jobs
     * are placed on it by the pool's node selector. Such a node has no run to report, but it can still hold
     * the pods of other users' jobs.
     */
    private void hideRunUnlessReadable(final NodeInstance node) {
        if (Objects.isNull(node) || permissionManager.nodeRunPermission(node, AclPermission.READ_NAME)) {
            return;
        }
        node.setPipelineRun(null);
        node.setPods(Collections.emptyList());
    }
}
