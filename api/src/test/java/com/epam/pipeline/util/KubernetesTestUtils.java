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

package com.epam.pipeline.util;

import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.NodeList;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodList;
import io.fabric8.kubernetes.client.dsl.FilterWatchListDeletable;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.NonNamespaceOperation;
import io.fabric8.kubernetes.client.dsl.PodResource;
import io.fabric8.kubernetes.client.dsl.Resource;
import lombok.Getter;
import org.hamcrest.Matcher;
import org.hamcrest.Matchers;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.hamcrest.MockitoHamcrest.argThat;

/**
 * A test utils class, that simplifies mocking Kubernetes response entities
 */
public class KubernetesTestUtils {
    public interface MockParentEntity<E> {
        E getMockedEntity();
    }

    /**
     * Constructs mock object for results of KubernetesClient::nodes() method.
     * A typical usage could be the following:
     * <pre>
     *     NonNamespaceOperation&lt;Node, NodeList, Resource&lt;Node>> mockNodes =
     *         new KubernetesTestUtils.MockNodes()
     *             .mockWithLabel(KubernetesConstants.RUN_ID_LABEL)
     *                 .mockWithoutLabel(KubernetesConstants.PAUSED_NODE_LABEL)
     *                 .mockNodeList(Collections.emptyList())
     *             .and()
     *             .getMockedEntity();
     *
     *     when(kubernetesClient.nodes()).thenReturn(mockNodes);
     * </pre>
     */
    public static class MockNodes implements MockParentEntity<NonNamespaceOperation> {
        private NonNamespaceOperation<Node, NodeList, Resource<Node>> nodes =
            mock(NonNamespaceOperation.class);

        public MockNodeFilter mockWithLabel(String label) {
            return mockWithLabel(Matchers.is(label));
        }

        public MockNodeFilter mockWithLabel(Matcher<String> matcher) {
            MockNodeFilter mockFilter = new MockNodeFilter(this);
            when(nodes.withLabel(argThat(matcher))).thenReturn(mockFilter.getFilter());
            return mockFilter;
        }

        public MockNodeFilter mockWithLabels(Map<String, String> labelsMap) {
            return mockWithLabels(Matchers.is(labelsMap));
        }

        public MockNodeFilter mockWithLabels(Matcher<Map<String, String>> matcher) {
            MockNodeFilter mockFilter = new MockNodeFilter(this);
            when(nodes.withLabels(argThat(matcher))).thenReturn(mockFilter.getFilter());
            return mockFilter;
        }

        @Override
        public NonNamespaceOperation<Node, NodeList, Resource<Node>> getMockedEntity() {
            return nodes;
        }
    }

    /**
     * Constructs mock object for results of KubernetesClient::pods() method.
     * A typical usage could be the following:
     * <pre>
     *     MixedOperation&lt;Pod, PodList, PodResource> mockPods =
     *         new KubernetesTestUtils.MockPods()
     *             .mockNamespace(Matchers.any(String.class))
     *                 .mockWithName(Matchers.any(String.class))
     *                 .mockPod(mockPod)
     *             .and()
     *             .getMockedEntity();
     *
     *     Mockito.when(mockClient.pods()).thenReturn(mockPods);
     * </pre>
     */
    public static class MockPods implements MockParentEntity<MixedOperation> {
        private MixedOperation<Pod, PodList, PodResource> pods =
            (MixedOperation<Pod, PodList, PodResource>) mock(MixedOperation.class);

        public MockNamespace mockNamespace(String namespace) {
            return mockNamespace(Matchers.equalTo(namespace));
        }

        public MockNamespace mockNamespace(Matcher<String> matcher) {
            MockNamespace mockNamespace = new MockNamespace(this);
            when(pods.inNamespace(argThat(matcher))).thenReturn(mockNamespace.getNamespace());
            return mockNamespace;
        }

        @Override
        public MixedOperation<Pod, PodList, PodResource> getMockedEntity() {
            return pods;
        }
    }

    /**
     * Constructs results for various filter methods: 'withLabel(), withLabels, etc'
     * @param <T> the class of parent mock entity (e.g. MockNodes, MockPods)
     * @param <E> the class of content entity (e.g. Node, Pod)
     * @param <L> the class of content list entity (e.g. NodeList, PodList)
     * @param <R> the class of the resource the filter yields (e.g. Resource&lt;Node>, PodResource)
     */
    public abstract static class AbstractMockFilter<T extends MockParentEntity, E, L, R,
            S extends AbstractMockFilter<T, E, L, R, S>> {
        private T parent;
        @Getter
        private FilterWatchListDeletable<E, L, R> filter;

        public AbstractMockFilter(T mockNodes) {
            this.parent = mockNodes;
            this.filter = mock(FilterWatchListDeletable.class);
        }

        protected abstract S newFilter();

        public T and() {
            return parent;
        }

        protected T parent() {
            return parent;
        }

        public S mockWithoutLabel(String label) {
            return mockWithoutLabel(Matchers.is(label));
        }

        public S mockWithoutLabel(Matcher<String> matcher) {
            final S mockFilter = newFilter();
            when(filter.withoutLabel(argThat(matcher))).thenReturn(mockFilter.getFilter());
            return mockFilter;
        }

        public S mockWithLabel(String label) {
            return mockWithLabel(Matchers.is(label));
        }

        public S mockWithLabel(Matcher<String> matcher) {
            final S mockFilter = newFilter();
            when(filter.withLabel(argThat(matcher))).thenReturn(mockFilter.getFilter());
            return mockFilter;
        }

        @SuppressWarnings("unchecked")
        public S mockNodeList(List<Node> nodes) {
            final NodeList list = new NodeList("", nodes, "", null);
            when(filter.list()).thenReturn((L) list);
            return (S) this;
        }

        @SuppressWarnings("unchecked")
        public S mockPodList(List<Pod> pods) {
            final PodList list = new PodList("", pods, "", null);
            when(filter.list()).thenReturn((L) list);
            return (S) this;
        }
    }

    /**
     * The filter chain hanging off {@link MockNodes}.
     */
    public static class MockNodeFilter
            extends AbstractMockFilter<MockNodes, Node, NodeList, Resource<Node>, MockNodeFilter> {

        public MockNodeFilter(final MockNodes parent) {
            super(parent);
        }

        @Override
        protected MockNodeFilter newFilter() {
            return new MockNodeFilter(parent());
        }
    }

    /**
     * The filter chain hanging off {@link MockPods}, through {@link MockNamespace}.
     */
    public static class MockPodFilter
            extends AbstractMockFilter<MockPods, Pod, PodList, PodResource, MockPodFilter> {

        public MockPodFilter(final MockPods parent) {
            super(parent);
        }

        @Override
        protected MockPodFilter newFilter() {
            return new MockPodFilter(parent());
        }
    }

    /**
     * Constructs mock for results of 'inNamespace()' method
     */
    public static class MockNamespace {
        private MockPods mockPods;

        @Getter
        private NonNamespaceOperation<Pod, PodList, PodResource> namespace;

        public MockNamespace(MockPods mockPods) {
            this.mockPods = mockPods;
            this.namespace = mock(NonNamespaceOperation.class);
        }

        public MockPods and() {
            return mockPods;
        }

        public MockPodFilter mockWithLabel(String label, String value) {
            final MockPodFilter mockFilter = new MockPodFilter(mockPods);
            when(namespace.withLabel(Mockito.eq(label), Mockito.eq(value))).thenReturn(mockFilter.getFilter());
            return mockFilter;
        }

        public MockPodResource mockWithName(String name) {
            return mockWithName(Matchers.is(name));
        }

        public MockPodResource mockWithName(Matcher<String> matcher) {
            MockPodResource mockPodResource = new MockPodResource(mockPods);
            when(namespace.withName(argThat(matcher))).thenReturn(mockPodResource.podResource);
            return mockPodResource;
        }
    }

    public static class MockPodResource {
        private MockPods mockPods;
        private PodResource podResource = mock(PodResource.class);

        public MockPodResource(MockPods mockPods) {
            this.mockPods = mockPods;
        }

        public MockPods and() {
            return mockPods;
        }

        public MockPodResource mockPod(Pod pod) {
            when(podResource.get()).thenReturn(pod);
            return this;
        }
    }
}
