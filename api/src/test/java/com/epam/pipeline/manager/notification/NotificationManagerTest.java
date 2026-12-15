/*
 * Copyright 2017-2022 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.notification;

import com.epam.pipeline.app.TestApplication;
import com.epam.pipeline.controller.vo.EntityVO;
import com.epam.pipeline.controller.vo.notification.NotificationMessageVO;
import com.epam.pipeline.dao.issue.IssueDao;
import com.epam.pipeline.dao.notification.MonitoringNotificationDao;
import com.epam.pipeline.dao.notification.NotificationSettingsDao;
import com.epam.pipeline.dao.notification.NotificationTemplateDao;
import com.epam.pipeline.dao.pipeline.PipelineDao;
import com.epam.pipeline.dao.pipeline.PipelineRunDao;
import com.epam.pipeline.dao.user.UserDao;
import com.epam.pipeline.entity.AbstractSecuredEntity;
import com.epam.pipeline.entity.cluster.monitoring.ELKUsageMetric;
import com.epam.pipeline.entity.configuration.PipelineConfiguration;
import com.epam.pipeline.entity.issue.Issue;
import com.epam.pipeline.entity.issue.IssueComment;
import com.epam.pipeline.entity.notification.NotificationMessage;
import com.epam.pipeline.entity.notification.NotificationSettings;
import com.epam.pipeline.entity.notification.NotificationTemplate;
import com.epam.pipeline.entity.notification.NotificationType;
import com.epam.pipeline.entity.notification.filter.NotificationFilter;
import com.epam.pipeline.entity.notification.filter.NotificationFilterOperator;
import com.epam.pipeline.entity.pipeline.CommitStatus;
import com.epam.pipeline.entity.pipeline.Pipeline;
import com.epam.pipeline.entity.pipeline.PipelineRun;
import com.epam.pipeline.entity.pipeline.RunInstance;
import com.epam.pipeline.entity.pipeline.TaskStatus;
import com.epam.pipeline.entity.pipeline.run.RunStatus;
import com.epam.pipeline.entity.pipeline.run.parameter.PipelineRunParameter;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.entity.run.PipelineRunPerformanceMetric;
import com.epam.pipeline.entity.run.PipelineRunPerformanceMetrics;
import com.epam.pipeline.entity.user.DefaultRoles;
import com.epam.pipeline.entity.user.ExtendedRole;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.AbstractManagerTest;
import com.epam.pipeline.manager.cluster.KubernetesManager;
import com.epam.pipeline.manager.cluster.PodMonitor;
import com.epam.pipeline.manager.cluster.performancemonitoring.monitor.LongRunningRunMonitor;
import com.epam.pipeline.manager.execution.EnvVarsBuilder;
import com.epam.pipeline.manager.execution.EnvVarsBuilderTest;
import com.epam.pipeline.manager.execution.SystemParams;
import com.epam.pipeline.manager.pipeline.PipelineRunManager;
import com.epam.pipeline.manager.pipeline.RunStatusManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.test.creator.user.UserCreatorUtils;
import com.epam.pipeline.util.KubernetesTestUtils;
import io.fabric8.kubernetes.api.model.ObjectMeta;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodList;
import io.fabric8.kubernetes.api.model.PodStatus;
import io.fabric8.kubernetes.api.model.PodStatusBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.MixedOperation;
import io.fabric8.kubernetes.client.dsl.PodResource;
import org.apache.commons.lang3.tuple.ImmutablePair;
import org.apache.commons.lang3.tuple.Pair;
import org.hamcrest.Matchers;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static com.epam.pipeline.entity.notification.NotificationType.HIGH_CONSUMED_RESOURCES;
import static com.epam.pipeline.entity.notification.NotificationType.IDLE_CPU_RUN;
import static com.epam.pipeline.entity.notification.NotificationType.IDLE_RUN;
import static com.epam.pipeline.entity.notification.NotificationType.LONG_PAUSED;
import static com.epam.pipeline.entity.notification.NotificationType.LONG_PAUSED_STOPPED;
import static com.epam.pipeline.entity.notification.NotificationType.LONG_RUNNING;
import static com.epam.pipeline.entity.notification.NotificationType.LONG_STATUS;
import static com.epam.pipeline.entity.notification.NotificationType.NEW_ISSUE;
import static com.epam.pipeline.entity.notification.NotificationType.NEW_ISSUE_COMMENT;
import static com.epam.pipeline.entity.notification.NotificationType.PIPELINE_RUN_STATUS;
import static com.epam.pipeline.entity.run.PipelineRunPerformanceMetricsType.CPU;
import static com.epam.pipeline.entity.run.PipelineRunPerformanceMetricsType.MEMORY;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.mockito.quality.Strictness.LENIENT;

@ContextConfiguration(classes = TestApplication.class)
@Transactional
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = LENIENT)
public class NotificationManagerTest extends AbstractManagerTest {
    private static final double TEST_CPU_RATE1 = 0.123;
    private static final double TEST_CPU_RATE2 = 0.456;
    private static final double TEST_IDLE_THRESHOLD_PERCENT = 10.0;
    private static final double TEST_MEMORY_RATE = 0.95;
    private static final double TEST_DISK_RATE = 0.99;
    private static final double PERCENT = 100.0;
    private static final String SUBJECT = "subject";
    private static final String BODY = "body";
    private static final String NON_EXISTING_USER = "not_existing_user";
    private static final Map<String, Object> PARAMETERS = Collections.singletonMap("key", "value");
    private static final int LONG_STATUS_THRESHOLD = 100;
    private static final Duration LONG_RUNNING_DURATION = Duration.standardMinutes(6);
    private static final Long LONG_PAUSED_SECONDS = 60L;
    private static final Integer LONG_PAUSED_MINUTES = 1;
    private static final String TEST_PLATFORM = "linux";
    private static final String EXCLUDE_PARAM_VALUE = "equalPramValue";
    private static final String EQUAL_PARAM_NAME = "equalParamName";
    private static final String NOT_EQUAL_PARAM_NAME = "notEqualParamName";
    private static final String INCLUDE_PARAM_VALUE = "includeParamValue";
    private static final String INCLUDE_PARAM_NAME = "includeParamName";
    private static final long LONG_THRESHOLD = 2000L;
    private static final long ONE_HOUR_SECONDS = 3600L;
    public static final String LONG_RUNNING_TAG = "LONG_RUNNING";
    public static final double CPU_AVG = 0.5d;
    public static final double CPU_MAX = 1d;
    public static final double CPU_CAP = 2d;
    public static final double MEM_AVG = 50d;
    public static final double MEM_MAX = 100d;
    public static final double MEM_CAP = 1024d;

    @Autowired
    private NotificationManager notificationManager;

    @Autowired
    private PodMonitor podMonitor;

    @Autowired
    private LongRunningRunMonitor longRunningRunMonitor;

    @MockBean
    private PipelineRunManager pipelineRunManager;

    @Autowired
    private PipelineRunDao pipelineRunDao;

    @MockBean
    private KubernetesManager kubernetesManager;

    @MockBean
    private RunStatusManager runStatusManager;

    @Autowired
    private UserDao userDao;

    @Autowired
    private NotificationTemplateDao notificationTemplateDao;

    @Autowired
    private MonitoringNotificationDao monitoringNotificationDao;

    @Autowired
    private NotificationSettingsDao notificationSettingsDao;

    @Autowired
    private PipelineDao pipelineDao;

    @Autowired
    private IssueDao issueDao;

    @SpyBean
    private PreferenceManager preferenceManager;

    @Autowired
    private NamedParameterJdbcTemplate namedParameterJdbcTemplate;

    private PipelineRun longRunnging;
    private PipelineUser admin;
    private PipelineUser testOwner;
    private PipelineUser testUser1;
    private PipelineUser testUser2;
    private NotificationTemplate longRunningTemplate;
    private NotificationTemplate issueTemplate;
    private NotificationTemplate issueCommentTemplate;
    private NotificationTemplate longPausedTemplate;
    private NotificationTemplate stopLongPausedTemplate;
    private ObjectMeta podMetadata;
    private NotificationSettings longRunningSettings;
    private NotificationSettings issueSettings;
    private NotificationSettings issueCommentSettings;
    private NotificationSettings highConsuming;

    @Mock
    private KubernetesClient mockClient;

    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() throws Exception {
        //MockitoAnnotations.initMocks(this);

        admin = UserCreatorUtils.getPipelineUser("admin");
        userDao.createUser(admin, Collections.singletonList(DefaultRoles.ROLE_ADMIN.getId()));
        testOwner = UserCreatorUtils.getPipelineUser("testOwner");
        userDao.createUser(testOwner, Collections.emptyList());
        testUser1 = UserCreatorUtils.getPipelineUser("TestUser1");
        userDao.createUser(testUser1, Collections.emptyList());
        testUser2 = UserCreatorUtils.getPipelineUser("TestUser2");
        userDao.createUser(testUser2, Collections.emptyList());

        longRunningTemplate = createTemplate(1L, "testTemplate");
        longRunningSettings = createSettings(LONG_RUNNING, longRunningTemplate.getId(), 1L, 1L);
        issueTemplate = createTemplate(3L, "issueTemplate");
        issueSettings = createSettings(NEW_ISSUE, issueTemplate.getId(), -1L, -1L);
        issueCommentTemplate = createTemplate(4L, "issueCommentTemplate");
        issueCommentSettings = createSettings(NEW_ISSUE_COMMENT, issueCommentTemplate.getId(), -1L, -1L);
        createTemplate(IDLE_RUN.getId(), "idle-run-template");
        createSettings(IDLE_RUN, IDLE_RUN.getId(), 1, 1);
        createTemplate(IDLE_CPU_RUN.getId(), "idle-cpu-run-template");
        createSettings(IDLE_CPU_RUN, IDLE_CPU_RUN.getId(), 1, 1);
        longPausedTemplate = createTemplate(LONG_PAUSED.getId(), "longPausedTemplate");
        createSettings(LONG_PAUSED, longPausedTemplate.getId(), LONG_PAUSED_SECONDS,
                LONG_PAUSED_SECONDS);
        stopLongPausedTemplate = createTemplate(LONG_PAUSED_STOPPED.getId(), "stopLongPausedTemplate");
        createSettings(LONG_PAUSED_STOPPED, stopLongPausedTemplate.getId(), LONG_PAUSED_SECONDS,
                LONG_PAUSED_SECONDS);
        doReturn(LONG_PAUSED_MINUTES).when(preferenceManager)
                .getPreference(SystemPreferences.SYSTEM_LONG_PAUSED_ACTION_TIMEOUT_MINUTES);

        createTemplate(HIGH_CONSUMED_RESOURCES.getId(), "idle-run-template");
        highConsuming = createSettings(HIGH_CONSUMED_RESOURCES, HIGH_CONSUMED_RESOURCES.getId(),
                HIGH_CONSUMED_RESOURCES.getDefaultThreshold(), HIGH_CONSUMED_RESOURCES.getDefaultResendDelay());

        createTemplate(PIPELINE_RUN_STATUS.getId(), "runStatusChangedTemplate");
        createSettings(PIPELINE_RUN_STATUS, PIPELINE_RUN_STATUS.getId(),
                PIPELINE_RUN_STATUS.getDefaultThreshold(), PIPELINE_RUN_STATUS.getDefaultResendDelay());

        longRunnging = new PipelineRun();
        DateTime date = DateTime.now(DateTimeZone.UTC).minus(LONG_RUNNING_DURATION);
        longRunnging.setId(1L);
        longRunnging.setStartDate(date.toDate());
        longRunnging.setStatus(TaskStatus.RUNNING);
        longRunnging.setOwner(admin.getUserName());
        longRunnging.setPodId("longRunning");
        longRunnging.setPodIP("pod-ip");

        when(pipelineRunManager.loadRunningAndTerminatedPipelineRuns())
            .thenReturn(Collections.singletonList(longRunnging));
        when(pipelineRunManager.loadPipelineRun(org.mockito.ArgumentMatchers.any())).thenReturn(longRunnging);
        when(kubernetesManager.getKubernetesClient()).thenReturn(mockClient);

        ExtendedRole noAdmins = new ExtendedRole();
        noAdmins.setUsers(Collections.emptyList());

        Pod mockPod = mock(Pod.class);
        PodStatus podStatus = new PodStatusBuilder()
                .withHostIP("hostIp")
                .withMessage("")
                .withNominatedNodeName("")
                .withPhase("podIp")
                .withPodIP("bla-bla")
                .withQosClass("5 o'clock")
                .withReason("")
                .build();
        podMetadata = new ObjectMeta();
        podMetadata.setLabels(Collections.emptyMap());

        when(mockPod.getStatus()).thenReturn(podStatus);
        when(mockPod.getMetadata()).thenReturn(podMetadata);

        MixedOperation<Pod, PodList, PodResource> mockPods =
            new KubernetesTestUtils.MockPods()
                .mockNamespace(Matchers.any(String.class))
                    .mockWithName(Matchers.any(String.class))
                    .mockPod(mockPod)
                .and()
                .getMockedEntity();

        when(mockClient.pods()).thenReturn(mockPods);
    }

    @Test
    public void testNotifyLongRunning() {
        longRunningRunMonitor.monitor(Collections.singletonList(longRunnging));
        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        assertEquals(admin.getId(), messages.get(0).getToUserId());
        assertTrue(messages.get(0).getCopyUserIds().contains(admin.getId()));
        assertEquals(longRunningTemplate.getId(), messages.get(0).getTemplate().getId());

        assertTrue(monitoringNotificationDao.loadNotificationTimestamp(
                longRunnging.getId(), LONG_RUNNING).isPresent());
    }

    @Test
    public void testDoesntNotifyIfNotConfigure() {
        notificationSettingsDao.deleteNotificationSettingsById(longRunningSettings.getId());
        notificationTemplateDao.deleteNotificationTemplate(longRunningTemplate.getId());
        podMonitor.updateStatus();
        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(0, messages.size());
    }

    @Test
    public void testNotNotifyLongRunningAfterResume() {
        NotificationSettings settings = notificationSettingsDao.loadNotificationSettings(1L);
        // set threshold to 2 sec
        settings.setThreshold(LONG_THRESHOLD);
        notificationSettingsDao.updateNotificationSettings(settings);
        final List<RunStatus> runStatuses = Arrays.asList(
                RunStatus.builder()
                        .runId(longRunnging.getId())
                        .status(TaskStatus.PAUSING)
                        .timestamp(DateUtils.nowUTC().minusHours(1))
                        .build(),
                RunStatus.builder()
                        .runId(longRunnging.getId())
                        .status(TaskStatus.PAUSED)
                        .timestamp(DateUtils.nowUTC().minusMinutes(2))
                        .build(),
                RunStatus.builder()
                        .runId(longRunnging.getId())
                        .status(TaskStatus.RESUMING)
                        .timestamp(DateUtils.nowUTC().minusMinutes(1))
                        .build(),
                RunStatus.builder()
                        .runId(longRunnging.getId())
                        .status(TaskStatus.RUNNING)
                        .timestamp(DateUtils.nowUTC())
                        .build());
        when(runStatusManager.loadRunStatus(longRunnging.getId())).thenReturn(runStatuses);
        longRunnging.setRunStatuses(runStatuses);
        pipelineRunManager.updatePipelineStatus(longRunnging);
        podMonitor.updateStatus();
        final List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(0, messages.size());
    }

    @Test
    public void testNotifyNoOwner() {
        updateKeepInformedOwner(longRunningSettings, false);

        longRunningRunMonitor.monitor(Collections.singletonList(longRunnging));
        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        assertNull(messages.get(0).getToUserId());
    }

    @Test
    public void testReNotifyLongRunning() {
        longRunnging.setStartDate(DateTime.now(DateTimeZone.UTC).minusMinutes(9).toDate());
        // Simulate a prior notification 6 minutes ago (resend delay is 1s, so re-notify is expected).
        final MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("RUN_ID", longRunnging.getId());
        params.addValue("NOTIFICATION_TYPE", LONG_RUNNING.name());
        params.addValue("TIMESTAMP", DateUtils.nowUTC().minusMinutes(6));
        namedParameterJdbcTemplate.update(
                "INSERT INTO pipeline.notification_timestamp (run_id, notification_type, timestamp) "
                + "VALUES (:RUN_ID, :NOTIFICATION_TYPE, :TIMESTAMP)",
                params);

        longRunningRunMonitor.monitor(Collections.singletonList(longRunnging));
        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        assertEquals(admin.getId(), messages.get(0).getToUserId());
        assertTrue(messages.get(0).getCopyUserIds().contains(admin.getId()));
        assertEquals(longRunningTemplate.getId(), messages.get(0).getTemplate().getId());
    }

    @Test
    public void testNoResendLongRunningWithinDelay() {
        longRunningSettings.setResendDelay(ONE_HOUR_SECONDS);
        notificationSettingsDao.updateNotificationSettings(longRunningSettings);

        // First call: sends notification and records the timestamp in notification_timestamp
        longRunningRunMonitor.monitor(Collections.singletonList(longRunnging));
        assertEquals(1, monitoringNotificationDao.loadAllNotifications().size());

        // Clear the message queue but keep the notification_timestamp row
        monitoringNotificationDao.deleteNotificationsByTemplateId(longRunningTemplate.getId());

        // Second call immediately after: resend delay (1 hour) has not elapsed, so no notification
        longRunningRunMonitor.monitor(Collections.singletonList(longRunnging));

        assertEquals(0, monitoringNotificationDao.loadAllNotifications().size());
    }

    @Test
    public void testWontNotifyClusterNode() {
        podMetadata.setLabels(Collections.singletonMap("cluster_id", "some_id"));
        podMonitor.updateStatus();

        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertTrue(messages.isEmpty());
    }

    @Test
    public void testWontNotifyAdminsIfConfigured() {
        NotificationSettings settings = notificationSettingsDao.loadNotificationSettings(1L);
        settings.setKeepInformedAdmins(false);
        notificationSettingsDao.updateNotificationSettings(settings);
        notificationManager.notifyLongRunningTask(longRunnging, LONG_RUNNING_DURATION.getStandardSeconds(),
                LONG_RUNNING, settings);

        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        assertEquals(admin.getId(), messages.get(0).getToUserId());
        assertTrue(messages.get(0).getCopyUserIds().isEmpty());
        assertEquals(longRunningTemplate.getId(), messages.get(0).getTemplate().getId());

        settings.setKeepInformedAdmins(false);
        settings.setInformedUserIds(Collections.singletonList(userDao.loadUserByName("admin").getId()));
        notificationSettingsDao.updateNotificationSettings(settings);
        notificationManager.notifyLongRunningTask(longRunnging, LONG_RUNNING_DURATION.getStandardSeconds(),
                LONG_RUNNING, settings);
        messages = monitoringNotificationDao.loadAllNotifications();
        assertTrue(messages.get(messages.size() - 1).getCopyUserIds().contains(admin.getId()));
    }

    @Test
    public void testNotifyIssue() {
        Pipeline pipeline = createPipeline(testOwner);
        Issue issue = createIssue(testUser2, pipeline);

        notificationManager.notifyIssue(issue, pipeline, issue.getText());

        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        NotificationMessage message = messages.get(0);

        assertEquals(testOwner.getId(), message.getToUserId());
        assertTrue(message.getCopyUserIds().stream().anyMatch(id -> id.equals(testUser1.getId())));
        assertTrue(message.getCopyUserIds().stream().anyMatch(id -> id.equals(testUser2.getId())));
        assertTrue(message.getCopyUserIds().stream().anyMatch(id -> id.equals(admin.getId())));

        updateKeepInformedOwner(issueSettings, false);
        notificationManager.notifyIssue(issue, pipeline, issue.getText());
        messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(2, messages.size());
        assertNull(messages.get(1).getToUserId());
    }

    @Test
    public void shouldNotifyRunsStuckInStatus() {
        final PipelineRun notified = new PipelineRun();
        notified.setId(1L);
        notified.setStatus(TaskStatus.PAUSING);
        notified.setOwner(testUser1.getUserName());
        notified.setStartDate(new Date());
        notified.setRunStatuses(Collections.singletonList(
                RunStatus.builder()
                        .runId(notified.getId())
                        .status(TaskStatus.PAUSING)
                        .timestamp(DateUtils.nowUTC().minusDays(1))
                        .build()));

        final PipelineRun skipped = new PipelineRun();
        skipped.setId(1L);
        skipped.setStartDate(new Date());
        skipped.setStatus(TaskStatus.PAUSING);
        skipped.setOwner(testUser2.getUserName());
        skipped.setRunStatuses(Collections.singletonList(
                RunStatus.builder()
                        .runId(skipped.getId())
                        .status(TaskStatus.PAUSING)
                        .timestamp(DateUtils.nowUTC())
                        .build()));

        createSettings(LONG_STATUS, createTemplate(LONG_STATUS.getId(), "stuckStatusTemplate").getId(),
                LONG_STATUS_THRESHOLD, LONG_STATUS_THRESHOLD);

        notificationManager.notifyStuckInStatusRuns(Arrays.asList(notified, skipped));
        final List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        assertEquals(testUser1.getId(), messages.get(0).getToUserId());

    }

    @Test
    public void testRunStatusChangedNotificationCollectsPerfMetricsForRun() {
        final PipelineRun notified = new PipelineRun();
        notified.setId(1L);
        notified.setStatus(TaskStatus.STOPPED);
        notified.setOwner(testUser1.getUserName());
        notified.setStartDate(new Date());
        notified.setTags(Collections.singletonMap(LONG_RUNNING_TAG, "true"));
        notified.setRunStatuses(Collections.singletonList(
                RunStatus.builder()
                        .runId(notified.getId())
                        .status(TaskStatus.STOPPED)
                        .timestamp(DateUtils.nowUTC())
                        .build()));

        final PipelineRunPerformanceMetrics runPerformanceMetrics =
                new PipelineRunPerformanceMetrics(
                        notified.getId(),
                        Arrays.asList(
                                PipelineRunPerformanceMetric.builder()
                                        .type(CPU)
                                        .max(CPU_MAX)
                                        .avg(CPU_AVG)
                                        .capacity(CPU_CAP)
                                        .build(),
                                PipelineRunPerformanceMetric.builder()
                                        .type(MEMORY)
                                        .max(MEM_MAX)
                                        .avg(MEM_AVG)
                                        .capacity(MEM_CAP)
                                        .build()
                        )
                );

        when(pipelineRunManager.loadPipelineRunPerformanceMetrics(notified.getId()))
                .thenReturn(runPerformanceMetrics);

        notificationManager.notifyRunStatusChanged(notified, Collections.emptyMap());
        final List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        final NotificationMessage message = messages.get(0);
        assertEquals(testUser1.getId(), message.getToUserId());
        Map<String, Object> parameters = message.getTemplateParameters();

        assertTrue(parameters.get(
            NotificationManager.METRICS_PREFIX + CPU + NotificationManager.AVG_POSTFIX).equals(CPU_AVG)
        );
        assertTrue(parameters.get(
            NotificationManager.METRICS_PREFIX + CPU + NotificationManager.MAX_POSTFIX).equals(CPU_MAX)
        );
        assertTrue(parameters.get(
            NotificationManager.METRICS_PREFIX + CPU + NotificationManager.CAPACITY_POSTFIX).equals(CPU_CAP)
        );

        assertTrue(parameters.get(
            NotificationManager.METRICS_PREFIX + MEMORY + NotificationManager.AVG_POSTFIX).equals(MEM_AVG)
        );
        assertTrue(parameters.get(
            NotificationManager.METRICS_PREFIX + MEMORY + NotificationManager.MAX_POSTFIX).equals(MEM_MAX)
        );
        assertTrue(parameters.get(
            NotificationManager.METRICS_PREFIX + MEMORY + NotificationManager.CAPACITY_POSTFIX).equals(MEM_CAP)
        );

        assertTrue(
            parameters.get(NotificationManager.METRICS_PREFIX + NotificationManager.TAGS_POSTFIX)
                    .equals(Collections.singletonList(LONG_RUNNING_TAG))
        );
    }

    @Test
    public void testNotifyIssueComment() {
        Pipeline pipeline = createPipeline(testOwner);
        Issue issue = createIssue(testUser2, pipeline);
        issueDao.createIssue(issue);

        IssueComment comment = new IssueComment();
        comment.setIssueId(issue.getId());
        comment.setText("Notify @TestUser1");
        comment.setAuthor(testUser2.getUserName());

        notificationManager.notifyIssueComment(comment, issue, comment.getText());

        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        NotificationMessage message = messages.get(0);

        assertEquals(testUser2.getId(), message.getToUserId());
        assertEquals(issueCommentTemplate.getId(), message.getTemplate().getId());
        assertTrue(message.getCopyUserIds().stream().anyMatch(id -> id.equals(testUser1.getId())));
        assertTrue(message.getCopyUserIds().stream().anyMatch(id -> id.equals(testOwner.getId())));

        updateKeepInformedOwner(issueCommentSettings, false);
        notificationManager.notifyIssueComment(comment, issue, comment.getText());
        messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(2, messages.size());
        assertNull(messages.get(1).getToUserId());
    }

    @Test
    public void testNotifyIdleRun() {
        final PipelineRun run1 = createTestPipelineRun();
        run1.setOwner(testUser1.getUserName());
        pipelineRunDao.updateRun(run1);
        final PipelineRun run2 = createTestPipelineRun();
        run2.setOwner(testUser2.getUserName());
        pipelineRunDao.updateRun(run2);

        notificationManager.notifyIdleRuns(Arrays.asList(
            new ImmutablePair<>(run1, TEST_CPU_RATE1),
            new ImmutablePair<>(run2, TEST_CPU_RATE2)), IDLE_CPU_RUN, TEST_IDLE_THRESHOLD_PERCENT);

        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(2, messages.size());
        messages.forEach(m -> assertEquals(TEST_IDLE_THRESHOLD_PERCENT,
            m.getTemplateParameters().get("idleCpuLevel")));

        NotificationMessage run1Message = messages.stream()
            .filter(m -> m.getToUserId().equals(testUser1.getId()))
            .findFirst().get();

        assertEquals(TEST_CPU_RATE1 * PERCENT, run1Message.getTemplateParameters().get("cpuRate"));
        assertEquals(run1.getId().intValue(), run1Message.getTemplateParameters().get("id"));

        NotificationMessage run2Message = messages.stream()
            .filter(m -> m.getToUserId().equals(testUser2.getId()))
            .findFirst().get();

        assertEquals(TEST_CPU_RATE2 * PERCENT, run2Message.getTemplateParameters().get("cpuRate"));
        assertEquals(run2.getId().intValue(), run2Message.getTemplateParameters().get("id"));
    }

    @Test
    public void testNotifyHighConsumingRun() {
        PipelineRun run1 = createTestPipelineRun();
        PipelineRun run2 = createTestPipelineRun();

        List<Pair<PipelineRun, Map<ELKUsageMetric, Double>>> pipelinesMetrics = Arrays.asList(
                new ImmutablePair<>(run1, Collections.singletonMap(ELKUsageMetric.MEM, TEST_MEMORY_RATE)),
                new ImmutablePair<>(run2, Collections.singletonMap(ELKUsageMetric.FS, TEST_DISK_RATE)));

        notificationManager.notifyHighResourceConsumingRuns(pipelinesMetrics, HIGH_CONSUMED_RESOURCES);

        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(2, messages.size());

        assertEquals(TEST_MEMORY_RATE * PERCENT, messages.get(0).getTemplateParameters().get("memoryRate"));
        assertEquals(0.0, messages.get(0).getTemplateParameters().get("diskRate"));

        assertEquals(0.0, messages.get(1).getTemplateParameters().get("memoryRate"));
        assertEquals(TEST_DISK_RATE * PERCENT, messages.get(1).getTemplateParameters().get("diskRate"));

        assertNotNull(
                monitoringNotificationDao.loadNotificationTimestamp(run1.getId(), HIGH_CONSUMED_RESOURCES));
        assertNotNull(
                monitoringNotificationDao.loadNotificationTimestamp(run2.getId(), HIGH_CONSUMED_RESOURCES));

        monitoringNotificationDao.deleteNotificationsByTemplateId(HIGH_CONSUMED_RESOURCES.getId());
        notificationManager.notifyHighResourceConsumingRuns(pipelinesMetrics, HIGH_CONSUMED_RESOURCES);

        messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(0, messages.size());
    }

    @Test
    public void notifyHighConsumingRunOnlyOnceIfItIsSetup() {
        highConsuming.setResendDelay(-1L);
        notificationSettingsDao.updateNotificationSettings(highConsuming);

        PipelineRun run1 = createTestPipelineRun();
        List<Pair<PipelineRun, Map<ELKUsageMetric, Double>>> pipelinesMetrics = Collections.singletonList(
                new ImmutablePair<>(run1, Collections.singletonMap(ELKUsageMetric.MEM, TEST_MEMORY_RATE)));

        notificationManager.notifyHighResourceConsumingRuns(pipelinesMetrics, HIGH_CONSUMED_RESOURCES);

        List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());

        monitoringNotificationDao.deleteNotificationsByTemplateId(HIGH_CONSUMED_RESOURCES.getId());

        notificationManager.notifyHighResourceConsumingRuns(pipelinesMetrics, HIGH_CONSUMED_RESOURCES);

        messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(0, messages.size());
    }

    @Test
    public void testCreateNotificationFailsIfSubjectIsNotSpecified() {
        final String userName = testUser1.getUserName();
        final NotificationMessageVO messageWithoutSubject = new NotificationMessageVO();
        messageWithoutSubject.setBody(BODY);
        messageWithoutSubject.setToUser(userName);

        assertThrows(IllegalArgumentException.class,
            () -> notificationManager.createNotification(messageWithoutSubject));
    }

    @Test
    public void testCreateNotificationFailsIfBodyIsNotSpecified() {
        final String userName = testUser1.getUserName();
        final NotificationMessageVO messageWithoutBody = new NotificationMessageVO();
        messageWithoutBody.setSubject(SUBJECT);
        messageWithoutBody.setToUser(userName);

        assertThrows(IllegalArgumentException.class, () -> notificationManager.createNotification(messageWithoutBody));
    }

    @Test
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Throwable.class)
    public void testCreateNotificationFailsIfReceiverIsNotSpecified() {
        final NotificationMessageVO messageWithoutUserNames = new NotificationMessageVO();
        messageWithoutUserNames.setBody(BODY);
        messageWithoutUserNames.setSubject(SUBJECT);

        assertThrows(IllegalArgumentException.class,
            () -> notificationManager.createNotification(messageWithoutUserNames));
    }

    @Test
    public void testCreateNotificationsFailsIfReceiverUserDoesNotExist() {
        final NotificationMessageVO messageWithNonExistingUser = new NotificationMessageVO();
        messageWithNonExistingUser.setBody(BODY);
        messageWithNonExistingUser.setSubject(SUBJECT);
        messageWithNonExistingUser.setToUser(NON_EXISTING_USER);

        assertThrows(IllegalArgumentException.class,
            () -> notificationManager.createNotification(messageWithNonExistingUser));
    }

    @Test
    public void testCreateNotificationFailsIfOneOfCopyUsersDoesNotExist() {
        final NotificationMessageVO message = new NotificationMessageVO();
        message.setBody(BODY);
        message.setSubject(SUBJECT);
        message.setParameters(PARAMETERS);
        message.setToUser(testUser1.getUserName());
        message.setCopyUsers(Arrays.asList(testUser2.getUserName(), NON_EXISTING_USER));

        assertThrows(IllegalArgumentException.class, () -> notificationManager.createNotification(message));
    }

    @Test
    public void testCreateNotification() {
        final NotificationMessageVO message = new NotificationMessageVO();
        message.setBody(BODY);
        message.setSubject(SUBJECT);
        message.setParameters(PARAMETERS);
        message.setToUser(testUser1.getUserName());

        final NotificationMessage savedMessage = notificationManager.createNotification(message);

        final NotificationMessage loadedMessage =
                monitoringNotificationDao.loadMonitoringNotification(savedMessage.getId());
        assertEquals(BODY, loadedMessage.getBody());
        assertEquals(SUBJECT, loadedMessage.getSubject());
        assertEquals(PARAMETERS, loadedMessage.getTemplateParameters());
        assertEquals(testUser1.getId(), loadedMessage.getToUserId());
    }

    @Test
    public void testCreateNotificationWithExistingCopyUser() {
        final NotificationMessageVO message = new NotificationMessageVO();
        message.setBody(BODY);
        message.setSubject(SUBJECT);
        message.setParameters(PARAMETERS);
        message.setToUser(testUser1.getUserName());
        message.setCopyUsers(Collections.singletonList(testUser2.getUserName()));

        final NotificationMessage savedMessage = notificationManager.createNotification(message);

        final NotificationMessage loadedMessage =
                monitoringNotificationDao.loadMonitoringNotification(savedMessage.getId());
        assertEquals(BODY, loadedMessage.getBody());
        assertEquals(SUBJECT, loadedMessage.getSubject());
        assertEquals(PARAMETERS, loadedMessage.getTemplateParameters());
        assertEquals(testUser1.getId(), loadedMessage.getToUserId());
        assertEquals(Collections.singletonList(testUser2.getId()), loadedMessage.getCopyUserIds());
    }

    @Test
    public void shouldCreateNotificationForLongPausedRuns() {
        final PipelineRun runningRun = createTestPipelineRun(); // shall be skipped
        final PipelineRun pausedRun = buildPausedRun(DateUtils.nowUTC().minusSeconds(LONG_PAUSED_SECONDS));

        notificationManager.notifyLongPausedRuns(Arrays.asList(runningRun, pausedRun));

        final List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        assertEquals(messages.get(0).getTemplate().getId(), longPausedTemplate.getId());

        assertTrue(notificationManager.loadLastNotificationTimestamp(pausedRun.getId(), LONG_PAUSED)
                .isPresent());
    }

    @Test
    public void shouldNotCreateNotificationForLongPausedRunsIfNotTimeout() {
        final PipelineRun pausedRun = buildPausedRun(DateUtils.nowUTC().plusSeconds(LONG_PAUSED_SECONDS));

        notificationManager.notifyLongPausedRuns(Collections.singletonList(pausedRun));

        final List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(0, messages.size());
    }

    @Test
    public void shouldCreateNotificationForStopLongPausedRuns() {
        final PipelineRun runningRun = createTestPipelineRun(); // shall be skipped
        final PipelineRun pausedRun = buildPausedRun(DateUtils.nowUTC().minusSeconds(LONG_PAUSED_SECONDS));

        notificationManager.notifyLongPausedRunsBeforeStop(Arrays.asList(runningRun, pausedRun));

        final List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(1, messages.size());
        assertEquals(messages.get(0).getTemplate().getId(), stopLongPausedTemplate.getId());
    }

    @Test
    public void shouldNotCreateNotificationForStopLongPausedRunsIfNotTimeout() {
        final PipelineRun pausedRun = buildPausedRun(DateUtils.nowUTC().plusSeconds(LONG_PAUSED_SECONDS));

        notificationManager.notifyLongPausedRunsBeforeStop(Collections.singletonList(pausedRun));

        final List<NotificationMessage> messages = monitoringNotificationDao.loadAllNotifications();
        assertEquals(0, messages.size());
    }

    @Test
    public void shouldNotNotifyIfInstanceTypeShouldExcluded() {
        doReturn("r5.*,m5.large")
                .when(preferenceManager).getPreference(SystemPreferences.SYSTEM_NOTIFICATIONS_EXCLUDE_INSTANCE_TYPES);

        final LocalDateTime statusUpdateTime = DateUtils.nowUTC().minusSeconds(LONG_PAUSED_SECONDS);
        final PipelineRun pausedRunToExclude1 = buildPausedRunWithNodeType(statusUpdateTime, "m5.large");
        final PipelineRun pausedRunToExclude2 = buildPausedRunWithNodeType(statusUpdateTime, "r5.large");
        final PipelineRun pausedRunToInclude = buildPausedRunWithNodeType(statusUpdateTime, "c5.xlarge");

        final List<PipelineRun> filtered = notificationManager.notifyLongPausedRunsBeforeStop(Arrays.asList(
                pausedRunToExclude1,
                pausedRunToExclude2,
                pausedRunToInclude));

        assertEquals(1, filtered.size());
        assertEquals(pausedRunToInclude.getId(), filtered.get(0).getId());
    }

    @Test
    public void shouldNotNotifyIfRunParametersExcludeMatch() {
        final NotificationFilter equalFilterParam = NotificationFilter.builder()
                .operator(NotificationFilterOperator.EQUAL)
                .value(EXCLUDE_PARAM_VALUE)
                .build();
        final NotificationFilter notEqualFilterParam = NotificationFilter.builder()
                .operator(NotificationFilterOperator.NOT_EQUAL)
                .value(INCLUDE_PARAM_VALUE)
                .build();
        final Map<String, NotificationFilter> filters = new HashMap<>();
        filters.put(EQUAL_PARAM_NAME, equalFilterParam);
        filters.put(NOT_EQUAL_PARAM_NAME, notEqualFilterParam);
        doReturn(filters).when(preferenceManager).getPreference(SystemPreferences.SYSTEM_NOTIFICATIONS_EXCLUDE_PARAMS);

        final LocalDateTime statusUpdateTime = DateUtils.nowUTC().minusSeconds(LONG_PAUSED_SECONDS);
        final PipelineRun pausedRunToExclude1 = buildPausedRunWithParameters(
                statusUpdateTime, EQUAL_PARAM_NAME, EXCLUDE_PARAM_VALUE);
        final PipelineRun pausedRunToExclude2 = buildPausedRunWithParameters(
                statusUpdateTime, NOT_EQUAL_PARAM_NAME, EXCLUDE_PARAM_VALUE);
        final PipelineRun pausedRunToInclude1 = buildPausedRunWithParameters(
                statusUpdateTime, NOT_EQUAL_PARAM_NAME, INCLUDE_PARAM_VALUE);
        final PipelineRun pausedRunToInclude2 = buildPausedRunWithParameters(
                statusUpdateTime, INCLUDE_PARAM_NAME, INCLUDE_PARAM_VALUE);

        final List<PipelineRun> filtered = notificationManager.notifyLongPausedRunsBeforeStop(Arrays.asList(
                pausedRunToExclude1,
                pausedRunToExclude2,
                pausedRunToInclude1,
                pausedRunToInclude2));

        assertThat(filtered).hasSize(2);
        assertThat(filtered.stream().map(PipelineRun::getId).collect(Collectors.toList()))
                .contains(pausedRunToInclude1.getId(), pausedRunToInclude2.getId());
    }

    private PipelineRun buildPausedRun(final LocalDateTime statusUpdateTime) {
        final PipelineRun pausedRun = createTestPipelineRun();
        pausedRun.setStatus(TaskStatus.PAUSED);
        pausedRun.setRunStatuses(Collections.singletonList(RunStatus.builder()
                .runId(pausedRun.getId())
                .status(TaskStatus.PAUSED)
                .timestamp(statusUpdateTime)
                .build()));
        return pausedRun;
    }

    private PipelineRun buildPausedRunWithNodeType(final LocalDateTime statusUpdateTime, final String nodeType) {
        final PipelineRun pausedRun = buildPausedRun(statusUpdateTime);
        final RunInstance instance = buildRunInstance();
        instance.setNodeType(nodeType);
        pausedRun.setInstance(instance);
        return pausedRun;
    }

    private PipelineRun buildPausedRunWithParameters(final LocalDateTime statusUpdateTime, final String parameterName,
                                                     final String parameterValue) {
        final PipelineRunParameter parameter = new PipelineRunParameter(parameterName, parameterValue);
        final PipelineRunParameter anotherParameter = new PipelineRunParameter("name", "value");
        final PipelineRun pausedRun = buildPausedRun(statusUpdateTime);
        pausedRun.setPipelineRunParameters(Arrays.asList(parameter, anotherParameter));
        return pausedRun;
    }

    private NotificationSettings createSettings(NotificationType type, long templateId, long threshold, long delay) {
        NotificationSettings settings = new NotificationSettings();
        settings.setType(type);
        settings.setKeepInformedAdmins(true);
        settings.setInformedUserIds(Collections.emptyList());
        settings.setTemplateId(templateId);
        settings.setThreshold(threshold);
        settings.setResendDelay(delay);
        settings.setEnabled(true);
        settings.setKeepInformedOwner(true);
        notificationSettingsDao.createNotificationSettings(settings);
        return settings;
    }

    private void updateKeepInformedOwner(NotificationSettings settings, boolean keepInformedOwner) {
        settings.setKeepInformedOwner(keepInformedOwner);
        notificationSettingsDao.updateNotificationSettings(settings);
    }

    private NotificationTemplate createTemplate(Long id, String name) {
        NotificationTemplate template = new NotificationTemplate(id);
        template.setName(name);
        template.setBody("//");
        template.setSubject("//");
        notificationTemplateDao.createNotificationTemplate(template);

        return template;
    }

    private PipelineRun createTestPipelineRun() {
        return createTestPipelineRun(null);
    }

    private PipelineRun createTestPipelineRun(Long pipelineId) {
        PipelineRun run = new PipelineRun();
        if (pipelineId != null) {
            run.setPipelineId(pipelineId);
        }
        run.setVersion("abcdefg");
        run.setStartDate(new Date());
        run.setEndDate(run.getStartDate());
        run.setStatus(TaskStatus.RUNNING);
        run.setCommitStatus(CommitStatus.NOT_COMMITTED);
        run.setLastChangeCommitTime(new Date());
        run.setPodId("pod");
        run.setOwner(testOwner.getUserName());
        run.setPlatform(TEST_PLATFORM);

        Map<SystemParams, String> systemParams = EnvVarsBuilderTest.matchSystemParams();
        PipelineConfiguration configuration = EnvVarsBuilderTest.matchPipeConfig();
        EnvVarsBuilder.buildEnvVars(run, configuration, systemParams, null);
        run.setEnvVars(run.getEnvVars());
        setRunInstance(run);
        pipelineRunDao.createPipelineRun(run);
        return run;
    }

    private void setRunInstance(final PipelineRun run) {
        run.setInstance(buildRunInstance());
    }

    private RunInstance buildRunInstance() {
        final RunInstance runInstance = new RunInstance();
        runInstance.setCloudProvider(CloudProvider.AWS);
        runInstance.setCloudRegionId(1L);
        runInstance.setNodePlatform(TEST_PLATFORM);
        return runInstance;
    }

    private Pipeline createPipeline(PipelineUser testOwner) {
        Pipeline pipeline = new Pipeline();
        pipeline.setName("testPipeline");
        pipeline.setRepository("testRepo");
        pipeline.setRepositorySsh("testRepoSsh");
        pipeline.setOwner(testOwner.getUserName());
        pipelineDao.createPipeline(pipeline);
        return pipeline;
    }

    private Issue createIssue(PipelineUser author, AbstractSecuredEntity entity) {
        Issue issue = new Issue();
        issue.setName("testIssue");
        issue.setText("Notifying @TestUser1, @TestUser2, also add @admin here");
        issue.setAuthor(author.getUserName());
        issue.setEntity(new EntityVO(entity.getId(), entity.getAclClass()));
        return issue;
    }
}
