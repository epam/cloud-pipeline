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
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Reduces a node reported to a caller who may see the node but not the job on it - see {@link HideUnreadableRun}.
 *
 * <p>The precedence is the point of this being an aspect of its own. It puts the advice outside the method
 * security interceptor, so a list is reduced <i>after</i> {@code @PostFilter} has dropped the nodes the caller
 * may not see at all, and the run of such a node is never asked about. {@code AclAspect}, which carries its
 * default precedence, is on the other side of that interceptor and sees a list before it is filtered.
 *
 * <p>It stays clear of {@link Ordered#HIGHEST_PRECEDENCE} and of the notch after it, because that is where
 * {@code ExposeInvocationInterceptor} sits: an advice preceding it leaves method security unable to find the
 * invocation, and every secured call fails with "No MethodInvocation found". Sharing that interceptor's own
 * order would leave which of the two comes first to how equal orders happen to be broken apart.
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
    public void hideUnreadableRun(final JoinPoint joinPoint, final NodeInstance node) {
        hideRunUnlessReadable(node);
    }

    @AfterReturning(pointcut = "@annotation(com.epam.pipeline.manager.security.acl.HideUnreadableRunList)",
            returning = NODES)
    public void hideUnreadableRuns(final JoinPoint joinPoint, final List<NodeInstance> nodes) {
        ListUtils.emptyIfNull(nodes).forEach(this::hideRunUnlessReadable);
    }

    /**
     * The node's own labels are left as they are: the run identifier among them names the run without telling
     * anything about it, and the node is listed by it.
     *
     * <p>A node with no run attached is reduced all the same, rather than taken for an empty one. A pool node
     * carries the pool's own {@code p-<N>} run label until a run takes it - and a shareable pool's node keeps
     * that label for good, because jobs land on it by the pool's node selector instead - so such a node has no
     * run to report and the pods of other people's jobs to withhold.
     */
    private void hideRunUnlessReadable(final NodeInstance node) {
        if (Objects.isNull(node) || permissionManager.nodeRunPermission(node, AclPermission.READ_NAME)) {
            return;
        }
        node.setPipelineRun(null);
        node.setPods(Collections.emptyList());
    }
}
