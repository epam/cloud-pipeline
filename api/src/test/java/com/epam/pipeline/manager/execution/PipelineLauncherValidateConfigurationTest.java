package com.epam.pipeline.manager.execution;

import com.epam.pipeline.common.MessageHelper;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.pipeline.run.container.RunContainerSpec;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.user.Role;
import com.epam.pipeline.manager.cluster.KubernetesConstants;
import com.epam.pipeline.manager.security.AuthManager;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;


import java.util.Arrays;
import java.util.Collections;

import static com.epam.pipeline.util.CustomAssertions.assertThrows;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.UnusedPrivateField")
public class PipelineLauncherValidateConfigurationTest {

    public static final String SOME_LABEL = "some-label";
    public static final String VALUE = "true";
    public static final String KUBE_SERVICE_ACCOUNT = "some-account";
    public static final String RUN_ID_VALUE = "1";
    public static final String POOL_ID_VALUE = "5";

    @Mock
    private AuthManager authManager;
    @Mock
    private MessageHelper messageHelper;

    @InjectMocks
    private PipelineLauncher pipelineLauncher;

    @Test
    public void checkRunLaunchIsNotForbiddenForAdmin() {
        Mockito.doReturn(PipelineUser.builder().admin(true).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(SOME_LABEL)
                                        .value(VALUE).build())
                        .build()
        );
        configuration.setKubeServiceAccount(KUBE_SERVICE_ACCOUNT);
        pipelineLauncher.validateLaunchConfiguration(configuration);
    }

    @Test
    public void checkRunLaunchWithKubeServiceAccIsForbiddenForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setKubeServiceAccount(KUBE_SERVICE_ACCOUNT);
        assertThrows(IllegalStateException.class, () -> pipelineLauncher.validateLaunchConfiguration(configuration));
    }

    @Test
    public void checkRunLaunchWithAdvancedRunAssignPolicyIsForbiddenForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(SOME_LABEL)
                                        .value(VALUE).build())
                        .tolerances(Collections.singletonList(RunContainerSpec.PodAssignTolerance.builder()
                                        .label(SOME_LABEL)
                                        .value(VALUE).build()))
                        .build()
        );
        assertThrows(IllegalStateException.class, () -> pipelineLauncher.validateLaunchConfiguration(configuration));
    }

    /**
     * The hole issue 5166 closes. A custom selector carrying no tolerances used to pass, which is how a run
     * reached a node pool without {@code CP_CAP_POOL_ID} and so skipped that pool's filters and its instance
     * type, region, disk and image validation.
     */
    @Test
    public void checkRunLaunchWithAdvancedRunAssignPolicyWithoutToleranceIsForbiddenForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(SOME_LABEL)
                                        .value(VALUE).build())
                        .build()
        );
        assertThrows(IllegalStateException.class, () -> pipelineLauncher.validateLaunchConfiguration(configuration));
    }

    @Test
    public void checkRunLaunchWithAdvancedRunAssignPolicyIsAllowedForAdvancedRunPolicyManager() {
        Mockito.doReturn(PipelineUser.builder()
                        .admin(false)
                        .roles(Collections.singletonList(
                                new Role(DefaultRoles.ROLE_ADVANCED_RUN_POLICY_MANAGER.getName())))
                        .build())
                .when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(SOME_LABEL)
                                        .value(VALUE).build())
                        .build()
        );
        pipelineLauncher.validateLaunchConfiguration(configuration);
    }

    /**
     * A run bound to a node pool is placed by the pool's own {@code pool_id} selector, which the platform sets
     * from the pool's launch configuration - so a plain user launching onto a pool, and a cluster worker that
     * inherited the selector from such a master, must both pass.
     */
    @Test
    public void checkRunLaunchWithPoolSelectorIsAllowedForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(KubernetesConstants.NODE_POOL_ID_LABEL)
                                        .value(POOL_ID_VALUE).build())
                        .build()
        );
        pipelineLauncher.validateLaunchConfiguration(configuration);
    }

    /**
     * The guard against the regression the issue's own suggested implementation would have introduced. Requiring
     * the privilege whenever {@code tolerances} is non-empty would refuse every run on the platform, because
     * {@code PipelineRunManager}'s default policy pairs a {@code run_id} selector with exactly these two.
     */
    @Test
    public void checkRunLaunchWithPlatformDefaultPolicyTolerancesIsAllowedForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(KubernetesConstants.RUN_ID_LABEL)
                                        .value(RUN_ID_VALUE).build())
                        .tolerances(Arrays.asList(
                                RunContainerSpec.PodAssignTolerance.builder()
                                        .label(KubernetesConstants.KUBE_UNREACHABLE_NODE_LABEL)
                                        .value(StringUtils.EMPTY).build(),
                                RunContainerSpec.PodAssignTolerance.builder()
                                        .label(KubernetesConstants.KUBE_NOT_READY_NODE_LABEL)
                                        .value(StringUtils.EMPTY).build()))
                        .build()
        );
        pipelineLauncher.validateLaunchConfiguration(configuration);
    }

    /**
     * A toleration other than the platform's own puts the pod on a node tainted to keep ordinary work off it, so
     * it takes the same privilege as an unusual selector - even alongside the platform's own {@code runid}
     * selector, which is how such a toleration used to slip through.
     */
    @Test
    public void checkRunLaunchWithCustomToleranceOnRunIdSelectorIsForbiddenForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(KubernetesConstants.RUN_ID_LABEL)
                                        .value(RUN_ID_VALUE).build())
                        .tolerances(Collections.singletonList(RunContainerSpec.PodAssignTolerance.builder()
                                .label(SOME_LABEL)
                                .value(VALUE).build()))
                        .build()
        );
        assertThrows(IllegalStateException.class, () -> pipelineLauncher.validateLaunchConfiguration(configuration));
    }

    /**
     * A toleration with no label tolerates nothing: {@code RunContainerSpec#loadTolerances} drops such an entry
     * when the pod is built, so refusing the launch over it would refuse one over nothing at all.
     */
    @Test
    public void checkRunLaunchWithLabellessToleranceIsAllowedForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(KubernetesConstants.NODE_POOL_ID_LABEL)
                                        .value(POOL_ID_VALUE).build())
                        .tolerances(Collections.singletonList(RunContainerSpec.PodAssignTolerance.builder()
                                .value(VALUE).build()))
                        .build()
        );
        pipelineLauncher.validateLaunchConfiguration(configuration);
    }

    /**
     * So a pool whose launch configuration carries tolerations is privileged to launch onto, exactly as a pool
     * with a pinned selector is - which is why setting them is an administrator's act.
     */
    @Test
    public void checkRunLaunchWithPoolSelectorAndCustomToleranceIsForbiddenForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(KubernetesConstants.NODE_POOL_ID_LABEL)
                                        .value(POOL_ID_VALUE).build())
                        .tolerances(Collections.singletonList(RunContainerSpec.PodAssignTolerance.builder()
                                .label(SOME_LABEL)
                                .value(VALUE).build()))
                        .build()
        );
        assertThrows(IllegalStateException.class, () -> pipelineLauncher.validateLaunchConfiguration(configuration));
    }

    @Test
    public void checkRunLaunchWithSimpleRunAssignPolicyIsAllowedForSimpleUser() {
        Mockito.doReturn(PipelineUser.builder().admin(false).build()).when(authManager).getCurrentUser();
        final PipelineConfiguration configuration = new PipelineConfiguration();
        configuration.setPodAssignPolicy(
                RunContainerSpec.builder()
                        .selector(
                                RunContainerSpec.PodAssignSelector.builder()
                                        .label(KubernetesConstants.RUN_ID_LABEL)
                                        .value(RUN_ID_VALUE).build())
                        .build()
        );
        pipelineLauncher.validateLaunchConfiguration(configuration);
    }
}
