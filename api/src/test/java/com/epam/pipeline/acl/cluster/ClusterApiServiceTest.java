/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.acl.cluster;

import com.epam.pipeline.controller.vo.FilterNodesVO;
import com.epam.pipeline.entity.cluster.AllowedInstanceAndPriceTypes;
import com.epam.pipeline.entity.cluster.FilterPodsRequest;
import com.epam.pipeline.entity.cluster.InstanceType;
import com.epam.pipeline.entity.cluster.MachineType;
import com.epam.pipeline.entity.cluster.MasterNode;
import com.epam.pipeline.entity.cluster.NodeDisk;
import com.epam.pipeline.entity.cluster.NodeInstance;
import com.epam.pipeline.entity.cluster.PodInstance;
import com.epam.pipeline.entity.cluster.monitoring.MonitoringStats;
import com.epam.pipeline.entity.cluster.pool.NodePool;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.run.parameter.RunAccessType;
import com.epam.pipeline.entity.pipeline.run.parameter.RunSid;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.manager.cluster.InstanceOfferManager;
import com.epam.pipeline.manager.cluster.MonitoringReportType;
import com.epam.pipeline.manager.cluster.NodeDiskManager;
import com.epam.pipeline.manager.cluster.NodesManager;
import com.epam.pipeline.manager.cluster.performancemonitoring.UsageMonitoringManager;
import com.epam.pipeline.manager.pipeline.PipelineRunCRUDService;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.GrantPermissionManager;
import com.epam.pipeline.security.acl.AclPermission;
import com.epam.pipeline.test.acl.AbstractAclTest;
import com.epam.pipeline.test.creator.cluster.ClusterCreatorUtils;
import com.epam.pipeline.test.creator.cluster.NodeCreatorUtils;
import com.epam.pipeline.test.creator.cluster.pool.NodePoolCreatorUtils;
import com.epam.pipeline.test.creator.pipeline.PipelineCreatorUtils;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.acls.domain.ObjectIdentityImpl;
import org.springframework.security.acls.model.NotFoundException;
import org.springframework.security.acls.model.Permission;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.test.context.support.WithMockUser;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.ID_2;
import static com.epam.pipeline.test.creator.CommonCreatorConstants.TEST_STRING;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class ClusterApiServiceTest extends AbstractAclTest {

    private static final String CLUSTER_READER_ROLE = "CLUSTER_READER";
    private static final String ANOTHER_NODE_NAME = "ANOTHER_NODE";
    private static final String POOL_RUN_LABEL = "p-5";

    private final FilterPodsRequest filterPodsRequest = NodeCreatorUtils.getDefaultFilterPodsRequest();
    private final NodeInstance nodeInstance = NodeCreatorUtils.getNodeInstance(ID, SIMPLE_USER);
    private final NodeInstance anotherNodeInstance = NodeCreatorUtils.getNodeInstance(ID_2, TEST_STRING);
    private final PipelineRun pipelineRun = PipelineCreatorUtils.getPipelineRun(ID, SIMPLE_USER);
    private final FilterNodesVO filterNodesVO = NodeCreatorUtils.getDefaultFilterNodesVO();
    private final NodeDisk nodeDisk = NodeCreatorUtils.getDefaultNodeDisk();
    private final MonitoringStats monitoringStats = ClusterCreatorUtils.getMonitoringStats();
    private final InputStream inputStream = new ByteArrayInputStream(TEST_STRING.getBytes());
    private final Authentication authentication = new TestingAuthenticationToken(new Object(), new Object());

    private final List<NodeDisk> nodeDisks = NodeCreatorUtils.getNodeDiskList();
    private final List<InstanceType> instanceTypes = NodeCreatorUtils.getInstanceTypeList();
    private final List<MonitoringStats> statsList = ClusterCreatorUtils.getMonitoringStatsList();

    @Autowired
    private ClusterApiService clusterApiService;

    @Autowired
    private NodesManager mockNodesManager;

    @Autowired
    private AuthManager mockAuthManager;

    @Autowired
    private UsageMonitoringManager mockUsageMonitoringManager;

    @Autowired
    private NodeDiskManager mockNodeDiskManager;

    @Autowired
    private InstanceOfferManager mockInstanceOfferManager;

    @Autowired
    private PipelineRunCRUDService mockRunCrudService;

    @Autowired
    private GrantPermissionManager spyPermissionManager;

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnListWithNodeInstancesForAdmin() {
        doReturn(mutableListOf(nodeInstance)).when(mockNodesManager).getNodes(MachineType.KUBE);

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).hasSize(1).contains(nodeInstance);
    }

    @Test
    @WithMockUser
    public void shouldReturnListWithNodeInstancesWhenPermissionIsGranted() {
        initAclEntity(nodeInstance, AclPermission.READ);
        mockUser();
        doReturn(mutableListOf(nodeInstance)).when(mockNodesManager).getNodes(MachineType.KUBE);

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).hasSize(1).contains(nodeInstance);
    }

    @Test
    @WithMockUser
    public void shouldReturnListWithNodeInstanceWhichPermissionIsGranted() {
        doReturn(authentication).when(mockAuthManager).getAuthentication();
        mockUser();
        initAclEntity(nodeInstance, AclPermission.READ);
        initAclEntity(anotherNodeInstance, AclPermission.NO_READ);
        doReturn(mutableListOf(nodeInstance, anotherNodeInstance)).when(mockNodesManager).getNodes(MachineType.KUBE);

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).hasSize(1).contains(nodeInstance);
    }

    @Test
    @WithMockUser
    public void shouldReturnEmptyNodeInstanceListWhenPermissionIsNotGranted() {
        initAclEntity(anotherNodeInstance);
        doReturn(mutableListOf(nodeInstance)).when(mockNodesManager).getNodes(MachineType.KUBE);
        mockSecurityContext();

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).isEmpty();
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnFilteredListWithNodeInstancesForAdmin() {
        doReturn(mutableListOf(nodeInstance)).when(mockNodesManager).filterNodes(filterNodesVO, MachineType.KUBE);

        assertThat(clusterApiService.filterNodes(filterNodesVO, MachineType.KUBE))
                .hasSize(1).contains(nodeInstance);
    }

    @Test
    @WithMockUser
    public void shouldReturnFilteredNodeInstanceListWhenPermissionIsGranted() {
        initAclEntity(nodeInstance, AclPermission.READ);
        mockUser();
        doReturn(mutableListOf(nodeInstance)).when(mockNodesManager).filterNodes(filterNodesVO, MachineType.KUBE);

        assertThat(clusterApiService.filterNodes(filterNodesVO, MachineType.KUBE))
                .hasSize(1).contains(nodeInstance);
    }

    @Test
    @WithMockUser
    public void shouldReturnFilteredListWithNodeInstanceWhichPermissionIsGranted() {
        doReturn(authentication).when(mockAuthManager).getAuthentication();
        mockUser();
        initAclEntity(nodeInstance, AclPermission.READ);
        initAclEntity(anotherNodeInstance, AclPermission.NO_READ);
        doReturn(mutableListOf(nodeInstance)).when(mockNodesManager).filterNodes(filterNodesVO, MachineType.KUBE);

        assertThat(clusterApiService.filterNodes(filterNodesVO, MachineType.KUBE))
                .hasSize(1).contains(nodeInstance);
    }

    @Test
    @WithMockUser
    public void shouldReturnEmptyFilteredNodeInstanceListWhenPermissionIsNotGranted() {
        initAclEntity(anotherNodeInstance);
        doReturn(mutableListOf(nodeInstance)).when(mockNodesManager).filterNodes(filterNodesVO, MachineType.KUBE);
        mockSecurityContext();

        assertThat(clusterApiService.filterNodes(filterNodesVO, MachineType.KUBE)).isEmpty();
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnNodeInstanceForAdmin() {
        doReturn(nodeInstance).when(mockNodesManager)
                .getKubeOrCloudNode(nodeInstance.getName(), MachineType.KUBE, null);

        assertThat(clusterApiService.getNode(nodeInstance.getName(), MachineType.KUBE, null))
                .isEqualTo(nodeInstance);
    }

    @Test
    @WithMockUser(roles = CLUSTER_READER_ROLE)
    public void shouldReturnNodeInstanceForClusterReader() {
        doReturn(nodeInstance).when(mockNodesManager)
                .getKubeOrCloudNode(nodeInstance.getName(), MachineType.KUBE, null);
        final NodeInstance nodeInstance = NodeCreatorUtils.getNodeInstance(ID, TEST_STRING);
        initAclEntity(nodeInstance, AclPermission.READ);
        doReturn(nodeInstance).when(mockNodesManager).getNode(nodeInstance.getName());
        final PipelineUser currentUser = new PipelineUser();
        currentUser.setRoles(Collections.singletonList(DefaultRoles.ROLE_CLUSTER_READER.getRole()));
        doReturn(currentUser).when(mockAuthManager).getCurrentUser();

        assertThat(clusterApiService.getNode(nodeInstance.getName(), MachineType.KUBE, null))
                .isEqualTo(nodeInstance);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldReturnNodeInstanceWhenPermissionIsGranted() {
        final NodeInstance nodeInstance = NodeCreatorUtils.getNodeInstance(ID, TEST_STRING);
        initAclEntity(nodeInstance, AclPermission.READ);
        doReturn(nodeInstance).when(mockNodesManager).getNode(nodeInstance.getName());
        mockRun(pipelineRun);
        doReturn(nodeInstance).when(mockNodesManager)
                .getKubeOrCloudNode(nodeInstance.getName(), MachineType.KUBE, null);
        mockUser();

        final NodeInstance returnedNodeInstance = clusterApiService
                .getNode(nodeInstance.getName(), MachineType.KUBE, null);

        assertThat(returnedNodeInstance).isEqualTo(nodeInstance);
        assertThat(returnedNodeInstance.getMask()).isEqualTo(AclPermission.READ.getMask());
    }

    @Test
    @WithMockUser
    public void shouldDenyAccessToNodeWhenPermissionIsNotGranted() {
        initAclEntity(nodeInstance);
        doReturn(nodeInstance).when(mockNodesManager).getNode(nodeInstance.getName());
        mockRun(pipelineRun);
        mockSecurityContext();

        assertThrows(AccessDeniedException.class, () -> clusterApiService
                .getNode(nodeInstance.getName(), MachineType.KUBE, null));
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnNodeThroughRequestForAdmin() {
        doReturn(nodeInstance).when(mockNodesManager).getNode(nodeInstance.getName(), filterPodsRequest);

        assertThat(clusterApiService.getNode(nodeInstance.getName(), filterPodsRequest)).isEqualTo(nodeInstance);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldReturnNodeThroughRequestWhenPermissionIsGranted() {
        final NodeInstance nodeInstance = NodeCreatorUtils.getNodeInstance(ID, TEST_STRING);
        initAclEntity(nodeInstance, AclPermission.READ);
        mockRun(pipelineRun);
        mockNode(nodeInstance);
        mockUser();

        final NodeInstance returnedNodeInstance = clusterApiService.getNode(nodeInstance.getName(), filterPodsRequest);

        assertThat(returnedNodeInstance).isEqualTo(nodeInstance);
        assertThat(returnedNodeInstance.getMask()).isEqualTo(AclPermission.READ.getMask());
    }

    @Test
    @WithMockUser
    public void shouldDenyAccessToNodeThroughRequestWhenPermissionIsGranted() {
        initAclEntity(nodeInstance);
        mockRun(pipelineRun);
        mockNode(nodeInstance);
        mockSecurityContext();

        assertThrows(AccessDeniedException.class,
            () -> clusterApiService.getNode(nodeInstance.getName(), filterPodsRequest));
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldTerminateNodeForAdmin() {
        doReturn(nodeInstance).when(mockNodesManager)
                .terminateKubeOrCloudNode(nodeInstance.getName(), MachineType.KUBE, null);

        assertThat(clusterApiService.terminateNode(nodeInstance.getName(), MachineType.KUBE, null))
                .isEqualTo(nodeInstance);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldTerminateNodeWhenPermissionIsGranted() {
        final NodeInstance nodeInstance = NodeCreatorUtils.getNodeInstance(ID, TEST_STRING);
        initAclEntity(nodeInstance, AclPermission.READ);
        mockNode(nodeInstance);
        mockRun(pipelineRun);
        mockUser();

        final NodeInstance returnedNodeInstance = clusterApiService
                .terminateNode(nodeInstance.getName(), MachineType.KUBE, null);

        assertThat(returnedNodeInstance).isEqualTo(nodeInstance);
        assertThat(returnedNodeInstance.getMask()).isEqualTo(AclPermission.READ.getMask());
    }

    @Test
    @WithMockUser
    public void shouldDenyAccessToNodeTerminationWhenPermissionIsNotGranted() {
        initAclEntity(nodeInstance);
        mockNode(nodeInstance);
        mockRun(pipelineRun);
        mockSecurityContext();

        assertThrows(AccessDeniedException.class,
            () -> clusterApiService.terminateNode(nodeInstance.getName(), MachineType.KUBE, null));
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnStatsForNodeForAdmin() {
        final List<MonitoringStats> statsList = Collections.singletonList(monitoringStats);
        doReturn(statsList).when(mockUsageMonitoringManager).getStatsForNode(
                nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, null);

        final List<MonitoringStats> returnedStatsList =
                clusterApiService.getStatsForNode(nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, null);

        assertThat(returnedStatsList).hasSize(1).contains(monitoringStats);
    }

    @Test
    @WithMockUser
    public void shouldReturnStatsWhenPermissionIsGranted() {
        final List<MonitoringStats> statsList = Collections.singletonList(monitoringStats);
        initAclEntity(nodeInstance, AclPermission.READ);
        doReturn(statsList).when(mockUsageMonitoringManager).getStatsForNode(
                nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, null);
        mockNode(nodeInstance);
        mockRun(pipelineRun);
        mockUser();

        final List<MonitoringStats> returnedStatsList =
                clusterApiService.getStatsForNode(nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, null);

        assertThat(returnedStatsList).hasSize(1).contains(monitoringStats);
    }

    @Disabled
    @Test
    @WithMockUser
    public void shouldDenyAccessToStatsWhenPermissionIsNotGranted() {
        initAclEntity(nodeInstance);
        doReturn(statsList).when(mockUsageMonitoringManager)
                .getStatsForNode(nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, null);
        mockNode(nodeInstance);
        mockRun(pipelineRun);

        assertThrows(AccessDeniedException.class,
            () -> clusterApiService.getStatsForNode(nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX,
                    null));
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnUsageStatisticsFileForAdmin() {
        doReturn(inputStream).when(mockUsageMonitoringManager).getStatsForNodeAsInputStream(
                nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, Duration.ZERO, MonitoringReportType.CSV,
                null);

        final InputStream returnedInputStream = clusterApiService.getUsageStatisticsFile(
            nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, Duration.ZERO, MonitoringReportType.CSV,
                null);

        assertThat(returnedInputStream).isEqualTo(inputStream);
    }

    @Test
    @WithMockUser
    public void shouldReturnUsageStatisticsFileWhenPermissionIsGranted() {
        initAclEntity(nodeInstance, AclPermission.READ);
        doReturn(inputStream).when(mockUsageMonitoringManager).getStatsForNodeAsInputStream(
                nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, Duration.ZERO, MonitoringReportType.CSV,
                null);
        mockNode(nodeInstance);
        mockRun(pipelineRun);
        mockUser();

        final InputStream returnedInputStream = clusterApiService.getUsageStatisticsFile(
                nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, Duration.ZERO, MonitoringReportType.CSV,
                null);

        assertThat(returnedInputStream).isEqualTo(inputStream);
    }

    @Disabled
    @Test
    @WithMockUser
    public void shouldDenyAccessToUsageStatisticsFileWhenPermissionIsNotGranted() {
        initAclEntity(nodeInstance);
        doReturn(inputStream).when(mockUsageMonitoringManager).getStatsForNodeAsInputStream(
                nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, Duration.ZERO, MonitoringReportType.CSV,
                null);
        mockNode(nodeInstance);
        mockRun(pipelineRun);

        assertThrows(AccessDeniedException.class, () -> clusterApiService.getUsageStatisticsFile(
                nodeInstance.getName(), LocalDateTime.MIN, LocalDateTime.MAX, Duration.ZERO, MonitoringReportType.CSV,
                null));
    }

    @Test
    @WithMockUser
    public void shouldReturnInstanceTypes() {
        doReturn(instanceTypes).when(mockInstanceOfferManager).getAllowedInstanceTypes(ID, true);

        assertThat(clusterApiService.getAllowedInstanceTypes(ID, true)).isEqualTo(instanceTypes);
    }

    @Test
    @WithMockUser
    public void shouldReturnToolInstanceTypes() {
        doReturn(instanceTypes).when(mockInstanceOfferManager).getAllowedToolInstanceTypes(ID, true);

        assertThat(clusterApiService.getAllowedToolInstanceTypes(ID, true)).isEqualTo(instanceTypes);
    }

    @Test
    @WithMockUser
    public void shouldReturnAllowedInstanceAndPriceTypes() {
        final AllowedInstanceAndPriceTypes allowedInstanceAndPriceTypes =
                NodeCreatorUtils.getDefaultAllowedInstanceAndPriceTypes();
        doReturn(allowedInstanceAndPriceTypes).when(mockInstanceOfferManager)
                .getAllowedInstanceAndPriceTypes(ID, ID_2, true);

        assertThat(clusterApiService.getAllowedInstanceAndPriceTypes(ID, ID_2, true))
                .isEqualTo(allowedInstanceAndPriceTypes);
    }

    @Test
    @WithMockUser
    public void shouldReturnMasterNodes() {
        final MasterNode masterNode = NodeCreatorUtils.getMasterNodeWithEmptyNode();
        final List<MasterNode> masterNodes = Collections.singletonList(masterNode);
        doReturn(masterNodes).when(mockNodesManager).getMasterNodes();

        assertThat(clusterApiService.getMasterNodes()).isEqualTo(masterNodes);
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldReturnNodeDisksForAdmin() {
        doReturn(nodeDisks).when(mockNodeDiskManager).loadByNodeId(nodeDisk.nodeId());

        assertThat(clusterApiService.loadNodeDisks(nodeDisk.nodeId())).hasSize(1).contains(nodeDisk);
    }

    @Test
    @WithMockUser
    public void shouldReturnNodeDisksWhenPermissionIsGranted() {
        initAclEntity(nodeInstance, AclPermission.READ);
        doReturn(nodeDisks).when(mockNodeDiskManager).loadByNodeId(nodeDisk.nodeId());
        mockNode(nodeInstance);
        mockUser();
        mockRun(pipelineRun);

        assertThat(clusterApiService.loadNodeDisks(nodeDisk.nodeId())).hasSize(1).contains(nodeDisk);
    }

    @Test
    @WithMockUser
    public void shouldDenyAccessToNodeDisksWhenPermissionIsNotGranted() {
        initAclEntity(nodeInstance);
        doReturn(nodeDisks).when(mockNodeDiskManager).loadByNodeId(nodeDisk.nodeId());
        mockRun(pipelineRun);
        mockNode(nodeInstance);
        mockSecurityContext();

        assertThrows(AccessDeniedException.class, () -> clusterApiService.loadNodeDisks(nodeDisk.nodeId()));
    }

    /**
     * A pool node with no run on it, which is how a pool node spends most of its life. The pool is the only
     * thing such a node can be checked against.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldListAPoolNodeForACallerWhoMayReadThePool() {
        final NodeInstance poolNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        mockReadablePool(ID);
        doReturn(mutableListOf(poolNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).containsExactly(poolNode);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldNotListAPoolNodeForACallerWhoMayNotReadThePool() {
        final NodeInstance poolNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        mockUnreadablePool(ID);
        doReturn(mutableListOf(poolNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).isEmpty();
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldFilterAPoolNodeInForACallerWhoMayReadThePool() {
        final NodeInstance poolNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        mockReadablePool(ID);
        doReturn(mutableListOf(poolNode)).when(mockNodesManager).filterNodes(filterNodesVO, MachineType.KUBE);

        assertThat(clusterApiService.filterNodes(filterNodesVO, MachineType.KUBE)).containsExactly(poolNode);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldReturnAPoolNodeForACallerWhoMayReadThePool() {
        final NodeInstance poolNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        mockReadablePool(ID);
        mockNode(poolNode);
        doReturn(poolNode).when(mockNodesManager).getKubeOrCloudNode(poolNode.getName(), MachineType.KUBE, null);

        assertThat(clusterApiService.getNode(poolNode.getName(), MachineType.KUBE, null)).isEqualTo(poolNode);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyAPoolNodeToACallerWhoMayNotReadThePool() {
        final NodeInstance poolNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        mockUnreadablePool(ID);
        mockNode(poolNode);

        assertThrows(AccessDeniedException.class,
            () -> clusterApiService.getNode(poolNode.getName(), MachineType.KUBE, null));
    }

    /**
     * The {@code pool_id} label stays on the nodes of a deleted pool, but the pool's ACL is deleted with the
     * pool. So there is nothing left to check, and the node falls back to its run, which an idle node does
     * not have either.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyAPoolNodeWhosePoolIsGone() {
        final NodeInstance poolNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        final NodePool deleted = NodePoolCreatorUtils.getPoolWithoutSchedule(ID);
        deleted.setOwner(ANOTHER_SIMPLE_USER);
        doThrow(new NotFoundException("The pool has been deleted along with its ACL."))
                .when(aclService).readAclById(eq(new ObjectIdentityImpl(deleted)), anyList());
        mockAuthUser(SIMPLE_USER);
        mockNode(poolNode);

        assertThrows(AccessDeniedException.class,
            () -> clusterApiService.getNode(poolNode.getName(), MachineType.KUBE, null));
    }

    /**
     * A node with no pool is still checked against its run only. The pool check must not give it to every
     * caller who happens to own some other pool.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldDenyANodeOutsideEveryPoolToACallerWhoOwnsAPool() {
        final NodeInstance poollessNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, null);
        mockReadablePool(ID);
        mockNode(poollessNode);

        assertThrows(AccessDeniedException.class,
            () -> clusterApiService.getNode(poollessNode.getName(), MachineType.KUBE, null));
    }

    /**
     * A cloud node stays admin-only, the same as it is for a cluster reader. Its pool comes from an instance
     * tag, not from a kubernetes label, and every instance tag ends up in the node's labels. So the pool
     * grant stops at the machine type, just as the cluster reader's does. A listing is the only way such a
     * node can reach this check.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldNotListACloudPoolNodeForACallerWhoMayReadThePool() {
        final NodeInstance cloudNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        cloudNode.setMachineType(MachineType.CLOUD);
        mockReadablePool(ID);
        doReturn(mutableListOf(cloudNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).isEmpty();
    }

    /**
     * A pool's grant covers its nodes, not the jobs on them: the node is returned, the run on it is not. The
     * node still names the run in its labels, which is how the node is listed.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldHideTheRunOnAPoolNodeFromACallerWhoMayOnlyReadThePool() {
        final NodeInstance busyNode = busyPoolNode(ANOTHER_SIMPLE_USER);
        mockReadablePool(ID);
        doReturn(mutableListOf(busyNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        final List<NodeInstance> nodes = clusterApiService.getNodes(MachineType.KUBE);

        assertThat(nodes).hasSize(1);
        assertThat(nodes.get(0).getPipelineRun()).isNull();
        assertThat(nodes.get(0).getPods()).isEmpty();
        assertThat(nodes.get(0).getRunId()).isEqualTo(String.valueOf(ID_2));
        assertThat(nodes.get(0).getPoolId()).isEqualTo(ID);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldHideTheRunOnASingleLoadedPoolNodeAsWell() {
        final NodeInstance busyNode = busyPoolNode(ANOTHER_SIMPLE_USER);
        mockReadablePool(ID);
        mockNode(busyNode);
        doReturn(busyNode).when(mockNodesManager).getKubeOrCloudNode(busyNode.getName(), MachineType.KUBE, null);

        final NodeInstance node = clusterApiService.getNode(busyNode.getName(), MachineType.KUBE, null);

        assertThat(node.getPipelineRun()).isNull();
        assertThat(node.getPods()).isEmpty();
    }

    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldKeepTheRunOnAPoolNodeForTheOwnerOfThatRun() {
        final NodeInstance busyNode = busyPoolNode(SIMPLE_USER);
        mockReadablePool(ID);
        doReturn(mutableListOf(busyNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        final List<NodeInstance> nodes = clusterApiService.getNodes(MachineType.KUBE);

        assertThat(nodes).hasSize(1);
        assertThat(nodes.get(0).getPipelineRun()).isNotNull();
        assertThat(nodes.get(0).getPods()).hasSize(1);
    }

    @Test
    @WithMockUser(username = SIMPLE_USER, roles = CLUSTER_READER_ROLE)
    public void shouldKeepTheRunOnAPoolNodeForAClusterReader() {
        final NodeInstance busyNode = busyPoolNode(ANOTHER_SIMPLE_USER);
        final PipelineUser currentUser = new PipelineUser();
        currentUser.setRoles(Collections.singletonList(DefaultRoles.ROLE_CLUSTER_READER.getRole()));
        doReturn(currentUser).when(mockAuthManager).getCurrentUser();
        mockAuthUser(SIMPLE_USER);
        doReturn(mutableListOf(busyNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        final List<NodeInstance> nodes = clusterApiService.getNodes(MachineType.KUBE);

        assertThat(nodes).hasSize(1);
        assertThat(nodes.get(0).getPipelineRun()).isNotNull();
        assertThat(nodes.get(0).getPods()).hasSize(1);
    }

    @Test
    @WithMockUser(roles = ADMIN_ROLE)
    public void shouldKeepTheRunOnAPoolNodeForAnAdministrator() {
        final NodeInstance busyNode = busyPoolNode(ANOTHER_SIMPLE_USER);
        mockSecurityContext();
        doReturn(mutableListOf(busyNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        final List<NodeInstance> nodes = clusterApiService.getNodes(MachineType.KUBE);

        assertThat(nodes).hasSize(1);
        assertThat(nodes.get(0).getPipelineRun()).isNotNull();
        assertThat(nodes.get(0).getPods()).hasSize(1);
    }

    @Test
    @WithMockUser(roles = RUN_ADMIN_ROLE)
    public void shouldKeepTheRunOnAPoolNodeForARunAdministrator() {
        final NodeInstance busyNode = busyPoolNode(ANOTHER_SIMPLE_USER);
        mockSecurityContext();
        doReturn(mutableListOf(busyNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        final List<NodeInstance> nodes = clusterApiService.getNodes(MachineType.KUBE);

        assertThat(nodes).hasSize(1);
        assertThat(nodes.get(0).getPipelineRun()).isNotNull();
        assertThat(nodes.get(0).getPods()).hasSize(1);
    }

    /**
     * The run is checked only for the nodes the listing is going to return. Hiding an unreadable run happens
     * outside the method security interceptor, so {@code @PostFilter} has already removed the rest. Without
     * that order a node listing would check every node in the cluster.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldAskAboutTheRunOnlyForTheNodesALessThanWholeListingReturns() {
        final NodeInstance poolNode = busyPoolNode(ANOTHER_SIMPLE_USER);
        final NodeInstance strangerNode = NodeCreatorUtils.getPoolNodeInstance(ANOTHER_NODE_NAME, null);
        strangerNode.setPipelineRun(PipelineCreatorUtils.getPipelineRun(ID_2, ANOTHER_SIMPLE_USER));
        mockReadablePool(ID);
        doReturn(mutableListOf(poolNode, strangerNode)).when(mockNodesManager).getNodes(MachineType.KUBE);
        // the spy is shared by the whole test context, so count only what this call does
        clearInvocations(spyPermissionManager);

        assertThat(clusterApiService.getNodes(MachineType.KUBE)).containsExactly(poolNode);

        verify(spyPermissionManager, times(1)).nodeRunPermission(any(), eq(AclPermission.READ_NAME));
    }

    /**
     * A busy pool node, with a run attached to it the way a node listing attaches one.
     */
    private NodeInstance busyPoolNode(final String runOwner) {
        final NodeInstance node = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        node.setRunId(String.valueOf(ID_2));
        node.setPipelineRun(PipelineCreatorUtils.getPipelineRun(ID_2, runOwner));
        node.setPods(Collections.singletonList(new PodInstance()));
        mockRun(PipelineCreatorUtils.getPipelineRun(ID_2, runOwner));
        return node;
    }

    /**
     * A run shared with the caller is a run they may read, so the node keeps it. The share comes with the run
     * attached to the node, because the node listing loads every run together with its shares.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldKeepTheRunOnAPoolNodeForACallerItIsSharedWith() {
        final NodeInstance busyNode = busyPoolNode(ANOTHER_SIMPLE_USER);
        busyNode.getPipelineRun().setRunSids(Collections.singletonList(sshShareWith(SIMPLE_USER)));
        mockCurrentUser(SIMPLE_USER);
        mockReadablePool(ID);
        doReturn(mutableListOf(busyNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        final List<NodeInstance> nodes = clusterApiService.getNodes(MachineType.KUBE);

        assertThat(nodes).hasSize(1);
        assertThat(nodes.get(0).getPipelineRun()).isNotNull();
        assertThat(nodes.get(0).getPods()).hasSize(1);
    }

    /**
     * The same share must also bring the node into the listing, with or without a pool. The filter and the
     * hiding step both ask whether the caller may read the run, and both must give the same answer.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldListANodeOutsideEveryPoolWhoseRunIsSharedWithTheCaller() {
        final NodeInstance sharedRunNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, null);
        sharedRunNode.setRunId(String.valueOf(ID_2));
        final PipelineRun run = PipelineCreatorUtils.getPipelineRun(ID_2, ANOTHER_SIMPLE_USER);
        run.setRunSids(Collections.singletonList(sshShareWith(SIMPLE_USER)));
        sharedRunNode.setPipelineRun(run);
        sharedRunNode.setPods(Collections.singletonList(new PodInstance()));
        mockCurrentUser(SIMPLE_USER);
        mockAuthUser(SIMPLE_USER);
        doReturn(mutableListOf(sharedRunNode)).when(mockNodesManager).getNodes(MachineType.KUBE);

        final List<NodeInstance> nodes = clusterApiService.getNodes(MachineType.KUBE);

        assertThat(nodes).containsExactly(sharedRunNode);
        assertThat(nodes.get(0).getPipelineRun()).isNotNull();
    }

    private static RunSid sshShareWith(final String userName) {
        final RunSid share = new RunSid();
        share.setName(userName);
        share.setIsPrincipal(true);
        share.setAccessType(RunAccessType.SSH);
        return share;
    }

    private void mockCurrentUser(final String userName) {
        final PipelineUser caller = new PipelineUser();
        caller.setUserName(userName);
        doReturn(caller).when(mockAuthManager).getCurrentUser();
    }

    /**
     * A pool node keeps the pool's own {@code p-<N>} run label until a run takes it, and a shareable pool's
     * node keeps that label for good. Such a node has no run attached while it still runs other users' jobs,
     * and their pods must not be returned with it.
     */
    @Test
    @WithMockUser(username = SIMPLE_USER)
    public void shouldHideThePodsOfAPoolNodeThatCarriesNoRunOfItsOwn() {
        final NodeInstance poolNode = NodeCreatorUtils.getPoolNodeInstance(TEST_STRING, ID);
        poolNode.setRunId(POOL_RUN_LABEL);
        poolNode.setPods(Collections.singletonList(new PodInstance()));
        mockReadablePool(ID);
        mockNode(poolNode);
        doReturn(poolNode).when(mockNodesManager).getKubeOrCloudNode(poolNode.getName(), MachineType.KUBE, null);

        final NodeInstance node = clusterApiService.getNode(poolNode.getName(), MachineType.KUBE, null);

        assertThat(node.getPods()).isEmpty();
        assertThat(node.getPoolId()).isEqualTo(ID);
    }

    private void mockReadablePool(final Long poolId) {
        mockPool(poolId, AclPermission.READ);
    }

    private void mockUnreadablePool(final Long poolId) {
        mockPool(poolId, null);
    }

    /**
     * Only the pool's ACL is read: the node carries the pool id and nothing loads the pool. So the ACL is all
     * that has to be mocked here.
     */
    private void mockPool(final Long poolId, final Permission permission) {
        final NodePool pool = NodePoolCreatorUtils.getPoolWithoutSchedule(poolId);
        pool.setOwner(ANOTHER_SIMPLE_USER);
        if (permission == null) {
            initAclEntity(pool);
        } else {
            initAclEntity(pool, permission);
        }
        mockAuthUser(SIMPLE_USER);
    }

    private void mockNode(final NodeInstance nodeInstance) {
        doReturn(nodeInstance).when(mockNodesManager).getNode(nodeInstance.getName(), filterPodsRequest);
        doReturn(nodeInstance).when(mockNodesManager).getNode(nodeInstance.getName());
        doReturn(nodeInstance).when(mockNodesManager)
                .terminateKubeOrCloudNode(nodeInstance.getName(), MachineType.KUBE, null);
    }

    private void mockRun(final PipelineRun pipelineRun) {
        doReturn(pipelineRun).when(mockRunCrudService).loadRunById(eq(pipelineRun.getId()));
        doReturn(Optional.of(pipelineRun)).when(mockRunCrudService).findRunByRunId(eq(pipelineRun.getId()));
    }

    private void mockUser() {
        doReturn(SIMPLE_USER).when(mockAuthManager).getAuthorizedUser();
    }
}
