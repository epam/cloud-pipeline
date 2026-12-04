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

package com.epam.pipeline.manager.cluster;

import com.epam.pipeline.common.MessageConstants;
import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.controller.vo.FilterNodesVO;
import com.epam.pipeline.entity.cluster.MachineType;
import com.epam.pipeline.entity.cluster.MasterNode;
import com.epam.pipeline.entity.cluster.NodeInstance;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.pipeline.PipelineRunCRUDService;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.util.KubernetesTestUtils;
import io.fabric8.kubernetes.api.model.DoneableNode;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.NodeAddress;
import io.fabric8.kubernetes.api.model.NodeCondition;
import io.fabric8.kubernetes.api.model.NodeList;
import io.fabric8.kubernetes.api.model.NodeStatus;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.DefaultKubernetesClient;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.Resource;
import org.apache.commons.collections4.map.HashedMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;

import java.sql.Date;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.quality.Strictness.LENIENT;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = LENIENT)
public class NodesManagerTest {

    private static final String TEST_ID = "1";
    private static final String TEST_ADDRESS = "111";
    private static final String ANOTHER_TEST_ADDRESS = "222";
    private static final String TEST_NODENAME = "TEST";
    private static final String TEST_UUID = "0cd07fdc-4364-11eb-b378-0242ac130002";
    private static final String ANOTHER_TEST_NODENAME = "TEST-2";
    private static final String ANOTHER_TEST_UUID = "6330722e-ad9b-4b58-ab07-73a3d2734242";
    private static final String MASTER_LABEL = "node-role.kubernetes.io/master";
    private static final String CONTROL_PLANE_LABEL = "node-role.kubernetes.io/control-plane";
    private static final String NON_MASTER_LABEL = "cloud-pipeline/role";
    private static final int MASTER_PORT = 6443;
    private static final String PROTECTED_NODE_MESSAGE = "node is protected";

    private FilterNodesVO filterNodesVO;
    private Map<String, String> labels;

    @Mock
    private KubernetesManager mockKubernetesManager;

    @Mock
    private PipelineRunManager mockPipelineRunManager;

    @Mock
    private DefaultKubernetesClient mockKubernetesClient;

    @Mock
    private PipelineRunCRUDService mockRunCRUDService;

    @Mock
    private PreferenceManager mockPreferenceManager;

    @Mock
    private MessageHelper mockMessageHelper;

    @Mock
    private CloudRegionManager mockRegionManager;

    @InjectMocks
    @Spy
    private NodesManager nodesManager;

    @BeforeEach
    public void setUp() throws Exception {
        labels = new HashedMap<>();
        labels.put(KubernetesConstants.RUN_ID_LABEL, TEST_ID);
        labels.put(TEST_NODENAME, TEST_NODENAME);

        filterNodesVO = new FilterNodesVO();
        filterNodesVO.setRunId(TEST_ID);

        final PipelineRun pipelineRun = new PipelineRun();
        pipelineRun.setId(Long.valueOf(TEST_ID));

        final ObjectMeta objectMeta = new ObjectMeta();
        objectMeta.setUid(TEST_UUID);
        objectMeta.setName(TEST_NODENAME);
        objectMeta.setCreationTimestamp(TEST_NODENAME);
        objectMeta.setClusterName(TEST_NODENAME);
        objectMeta.setLabels(labels);

        final NodeAddress nodeAddress = new NodeAddress();
        nodeAddress.setAddress(TEST_ADDRESS);

        final NodeStatus nodeStatus = new NodeStatus();
        nodeStatus.setAddresses(Collections.singletonList(nodeAddress));

        final Node node = new Node();
        node.setStatus(nodeStatus);
        node.setMetadata(objectMeta);

        final NonNamespaceOperation<Node, NodeList, DoneableNode, Resource<Node, DoneableNode>> mockNodes =
                new KubernetesTestUtils.MockNodes()
                        .mockWithLabels(labels)
                        .mockNodeList(Collections.singletonList(node))
                        .and()
                        .getMockedEntity();

        doReturn(mockKubernetesClient).when(mockKubernetesManager).getKubernetesClient(any(Config.class));
        doReturn(mockNodes).when(mockKubernetesClient).nodes();
        doReturn(Collections.singletonList(pipelineRun)).when(mockPipelineRunManager).loadPipelineRuns(any());

        nodesManager.afterPropertiesSet();
    }

    @Test
    public void shouldReturnListNodeWhenFiltersArePassed() {
        filterNodesVO.setAddress(TEST_ADDRESS);
        filterNodesVO.setLabels(Collections.singletonMap(TEST_NODENAME, TEST_NODENAME));

        final List<NodeInstance> filteredNodes = nodesManager.filterNodes(filterNodesVO, MachineType.KUBE);
        final NodeInstance returnedNode = filteredNodes.get(0);

        assertThat(filteredNodes).hasSize(1);
        assertThat(returnedNode.getRunId()).isEqualTo(TEST_ID);
        assertThat(returnedNode.getAddresses().get(0).getAddress()).isEqualTo(TEST_ADDRESS);
        assertThat(returnedNode.getLabels()).isEqualTo(labels);
    }

    @Test
    public void shouldReturnEmptyListNodeWhenAddressFilterIsNotPassed() {
        filterNodesVO.setAddress(ANOTHER_TEST_ADDRESS);
        filterNodesVO.setLabels(Collections.singletonMap(TEST_NODENAME, TEST_NODENAME));

        assertThat(nodesManager.filterNodes(filterNodesVO, MachineType.KUBE)).isEmpty();
    }

    @Test
    public void shouldReturnActiveRunIdForNode() {
        final PipelineRun active = new PipelineRun();
        active.setId(1L);
        active.setStatus(TaskStatus.RUNNING);

        final PipelineRun finished = new PipelineRun();
        finished.setId(2L);
        finished.setStatus(TaskStatus.SUCCESS);
        finished.setEndDate(DateUtils.now());

        doReturn(Arrays.asList(active, finished)).when(mockRunCRUDService).loadRunsForNodeName(eq(TEST_NODENAME));
        assertThat(nodesManager.loadRunIdForNode(TEST_NODENAME).getRunId()).isEqualTo(active.getId());
    }

    @Test
    public void shouldReturnLastFinishedRunIdForNode() {
        final LocalDateTime now = LocalDateTime.now();
        final LocalDateTime twoHoursBefore = now.minus(2, ChronoUnit.HOURS);

        final PipelineRun stopped = new PipelineRun();
        stopped.setId(1L);
        stopped.setStatus(TaskStatus.STOPPED);
        stopped.setEndDate(Date.from(twoHoursBefore.toInstant(ZoneOffset.UTC)));

        final PipelineRun successful = new PipelineRun();
        successful.setId(2L);
        successful.setStatus(TaskStatus.SUCCESS);
        successful.setEndDate(Date.from(now.toInstant(ZoneOffset.UTC)));

        doReturn(Arrays.asList(stopped, successful)).when(mockRunCRUDService).loadRunsForNodeName(eq(TEST_NODENAME));
        assertThat(nodesManager.loadRunIdForNode(TEST_NODENAME).getRunId()).isEqualTo(successful.getId());
    }

    @Test
    public void shouldReturnMasterNodeByOldLabel() {
        final Node masterNode = createNode(TEST_UUID, TEST_NODENAME,
                Collections.singletonMap(MASTER_LABEL, null), true);
        final Node nonMasterNode = createNode(ANOTHER_TEST_UUID, ANOTHER_TEST_NODENAME,
                Collections.singletonMap(NON_MASTER_LABEL, null), true);

        final Map<String, List<Node>> nodesByLabel = new HashedMap<>();
        nodesByLabel.put(MASTER_LABEL, Collections.singletonList(masterNode));
        nodesByLabel.put(CONTROL_PLANE_LABEL, Collections.emptyList());
        nodesByLabel.put(NON_MASTER_LABEL, Collections.singletonList(nonMasterNode));

        mockMasterNodes(nodesByLabel);

        final List<MasterNode> masterNodes = nodesManager.getMasterNodes();

        assertThat(masterNodes).hasSize(1);
        assertThat(masterNodes.get(0).getUid().toString()).isEqualTo(TEST_UUID);
        assertThat(masterNodes.get(0).getName()).isEqualTo(TEST_NODENAME);
        assertThat(masterNodes.get(0).getPort()).isEqualTo(String.valueOf(MASTER_PORT));
    }

    @Test
    public void shouldReturnMasterNodeByNewLabel() {
        final Node masterNode = createNode(TEST_UUID, TEST_NODENAME,
                Collections.singletonMap(CONTROL_PLANE_LABEL, null), true);
        final Node nonMasterNode = createNode(ANOTHER_TEST_UUID, ANOTHER_TEST_NODENAME,
                Collections.singletonMap(NON_MASTER_LABEL, null), true);

        final Map<String, List<Node>> nodesByLabel = new HashedMap<>();
        nodesByLabel.put(MASTER_LABEL, Collections.emptyList());
        nodesByLabel.put(CONTROL_PLANE_LABEL, Collections.singletonList(masterNode));
        nodesByLabel.put(NON_MASTER_LABEL, Collections.singletonList(nonMasterNode));

        mockMasterNodes(nodesByLabel);

        final List<MasterNode> masterNodes = nodesManager.getMasterNodes();

        assertThat(masterNodes).hasSize(1);
        assertThat(masterNodes.get(0).getUid().toString()).isEqualTo(TEST_UUID);
        assertThat(masterNodes.get(0).getName()).isEqualTo(TEST_NODENAME);
        assertThat(masterNodes.get(0).getPort()).isEqualTo(String.valueOf(MASTER_PORT));
    }

    @Test
    public void shouldReturnOnlyOneMasterNodeWhenItHasOldAndNewLabels() {
        final Map<String, String> masterLabels = new HashedMap<>();
        masterLabels.put(MASTER_LABEL, null);
        masterLabels.put(CONTROL_PLANE_LABEL, null);

        final Node masterNodeFirstRead = createNode(TEST_UUID, TEST_NODENAME, masterLabels, true);
        final Node masterNodeSecondRead = createNode(TEST_UUID, TEST_NODENAME, masterLabels, true);
        final Node nonMasterNode = createNode(ANOTHER_TEST_UUID, ANOTHER_TEST_NODENAME,
                Collections.singletonMap(NON_MASTER_LABEL, null), true);

        final Map<String, List<Node>> nodesByLabel = new HashedMap<>();
        nodesByLabel.put(MASTER_LABEL, Collections.singletonList(masterNodeFirstRead));
        nodesByLabel.put(CONTROL_PLANE_LABEL, Collections.singletonList(masterNodeSecondRead));
        nodesByLabel.put(NON_MASTER_LABEL, Collections.singletonList(nonMasterNode));

        mockMasterNodes(nodesByLabel);

        final List<MasterNode> masterNodes = nodesManager.getMasterNodes();

        assertThat(masterNodes).hasSize(1);
        assertThat(masterNodes.get(0).getUid().toString()).isEqualTo(TEST_UUID);
    }

    @Test
    public void shouldNotTerminateMasterNodeWithOldLabel() {
        mockNodeByName(nodeInstanceWithLabel(MASTER_LABEL));

        assertThat(assertThrows(IllegalArgumentException.class,
                () -> nodesManager.terminateNode(TEST_NODENAME, false))).hasMessage(PROTECTED_NODE_MESSAGE);
    }

    @Test
    public void shouldNotTerminateMasterNodeWithNewLabel() {
        mockNodeByName(nodeInstanceWithLabel(CONTROL_PLANE_LABEL));

        assertThat(assertThrows(IllegalArgumentException.class,
                () -> nodesManager.terminateNode(TEST_NODENAME, false))).hasMessage(PROTECTED_NODE_MESSAGE);
    }

    @Test
    public void shouldTerminateNodeWithoutMasterLabels() {
        mockNodeByName(nodeInstanceWithLabel(NON_MASTER_LABEL));

        assertThat(nodesManager.terminateNode(TEST_NODENAME, false).getName()).isEqualTo(TEST_NODENAME);
    }

    private void mockNodeByName(final NodeInstance nodeInstance) {
        doReturn(nodeInstance).when(nodesManager).getNode(nodeInstance.getName());

        doReturn(PROTECTED_NODE_MESSAGE).when(mockMessageHelper)
                .getMessage(MessageConstants.ERROR_NODE_IS_PROTECTED, nodeInstance.getName());
    }

    private NodeInstance nodeInstanceWithLabel(final String label) {
        final NodeInstance nodeInstance = new NodeInstance();
        nodeInstance.setName(TEST_NODENAME);
        nodeInstance.setLabels(Collections.singletonMap(label, null));
        nodeInstance.setAddresses(Collections.emptyList());
        return nodeInstance;
    }

    private void mockMasterNodes(final Map<String, List<Node>> nodesByLabel) {
        final KubernetesTestUtils.MockNodes mockNodes = new KubernetesTestUtils.MockNodes();
        nodesByLabel.forEach((label, nodes) -> mockNodes.mockWithLabel(label).mockNodeList(nodes));

        doReturn(MASTER_PORT).when(mockPreferenceManager).getPreference(SystemPreferences.CLUSTER_KUBE_MASTER_PORT);
        doReturn(mockKubernetesClient).when(mockKubernetesManager).getKubernetesClient();
        doReturn(mockNodes.getMockedEntity()).when(mockKubernetesClient).nodes();
    }

    private Node createNode(final String uid, final String name, final Map<String, String> nodeLabels,
                            final boolean nodeIsReady) {
        final ObjectMeta objectMeta = new ObjectMeta();
        objectMeta.setUid(uid);
        objectMeta.setName(name);
        objectMeta.setLabels(nodeLabels);

        final NodeCondition condition = new NodeCondition();
        condition.setType(KubernetesConstants.READY);
        condition.setStatus(nodeIsReady ? KubernetesConstants.TRUE : KubernetesConstants.FALSE);

        final NodeStatus nodeStatus = new NodeStatus();
        nodeStatus.setConditions(Collections.singletonList(condition));

        final Node node = new Node();
        node.setMetadata(objectMeta);
        node.setStatus(nodeStatus);
        return node;
    }
}
