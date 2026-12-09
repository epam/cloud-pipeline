/*
 * Copyright 2017-2021 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.user;

import com.epam.pipeline.AbstractSpringTest;
import com.epam.pipeline.controller.vo.DataStorageVO;
import com.epam.pipeline.controller.vo.PipelineUserExportVO;
import com.epam.pipeline.controller.vo.docker.DockerRegistryVO;
import com.epam.pipeline.controller.vo.region.AWSRegionDTO;
import com.epam.pipeline.dao.notification.MonitoringNotificationDao;
import com.epam.pipeline.entity.SecuredEntityWithAction;
import com.epam.pipeline.entity.datastorage.AbstractDataStorage;
import com.epam.pipeline.entity.datastorage.DataStorageType;
import com.epam.pipeline.entity.datastorage.StorageServiceType;
import com.epam.pipeline.entity.notification.NotificationMessage;
import com.epam.pipeline.entity.notification.NotificationTemplate;
import com.epam.pipeline.entity.pipeline.DockerRegistry;
import com.epam.pipeline.entity.pipeline.Folder;
import com.epam.pipeline.entity.preference.Preference;
import com.epam.pipeline.entity.region.AbstractCloudRegion;
import com.epam.pipeline.entity.region.CloudProvider;
import com.epam.pipeline.entity.user.CustomControl;
import com.epam.pipeline.entity.user.GroupStatus;
import com.epam.pipeline.entity.user.PipelineUser;
import com.epam.pipeline.entity.user.Role;
import com.epam.pipeline.entity.utils.ControlEntry;
import com.epam.pipeline.entity.utils.DateUtils;
import com.epam.pipeline.manager.ObjectCreatorUtils;
import com.epam.pipeline.manager.datastorage.DataStorageManager;
import com.epam.pipeline.manager.datastorage.DataStorageValidator;
import com.epam.pipeline.manager.datastorage.StorageProviderManager;
import com.epam.pipeline.manager.datastorage.providers.aws.s3.S3StorageProvider;
import com.epam.pipeline.manager.docker.DockerClient;
import com.epam.pipeline.manager.docker.DockerClientFactory;
import com.epam.pipeline.manager.docker.DockerRegistryManager;
import com.epam.pipeline.manager.metadata.MetadataManager;
import com.epam.pipeline.manager.pipeline.FolderManager;
import com.epam.pipeline.manager.pipeline.ToolGroupManager;
import com.epam.pipeline.manager.preference.PreferenceManager;
import com.epam.pipeline.manager.preference.SystemPreferences;
import com.epam.pipeline.manager.region.CloudRegionManager;
import com.epam.pipeline.manager.security.AuthManager;
import com.epam.pipeline.manager.security.GrantPermissionManager;
import com.epam.pipeline.security.acl.JdbcMutableAclServiceImpl;
import com.epam.pipeline.util.TestUtils;
import org.apache.commons.collections4.CollectionUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.epam.pipeline.entity.user.PipelineUserWithStoragePath.PipelineUserFields.DEFAULT_STORAGE_ID;
import static com.epam.pipeline.entity.user.PipelineUserWithStoragePath.PipelineUserFields.DEFAULT_STORAGE_PATH;
import static com.epam.pipeline.entity.user.PipelineUserWithStoragePath.PipelineUserFields.ID;
import static com.epam.pipeline.entity.user.PipelineUserWithStoragePath.PipelineUserFields.ROLES;
import static com.epam.pipeline.entity.user.PipelineUserWithStoragePath.PipelineUserFields.USER_NAME;
import static com.epam.pipeline.util.CustomAssertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.junit.jupiter.api.Assertions.*;

@SuppressWarnings("unused")
@Transactional
public class UserManagerTest extends AbstractSpringTest {

    private static final String TEST_USER = "TestUser";
    private static final String SUBJECT = "Subject";
    private static final String BODY = "Body";
    private static final List<Long> DEFAULT_USER_ROLES = Collections.singletonList(2L);
    private static final String TEST_GROUP_NAME_1 = "test_group_1";
    private static final String TEST_GROUP_NAME_2 = "test_group_2";
    private static final List<String> DEFAULT_USER_GROUPS = Collections.singletonList(TEST_GROUP_NAME_1);
    private static final Map<String, String> DEFAULT_USER_ATTRIBUTE = Collections.emptyMap();
    private static final String ROLE_USER = "ROLE_USER";
    private static final String CSV_SEPARATOR = ",";
    private static final String USER_DEFAULT_DS = "user-default-ds";
    private static final String REGION_CODE = "eu-central-1";
    private static final String REGION_NAME = "aws_region";
    private static final String PARENT_FOLDER_NAME = "parentFolder";
    private static final String CONTROL_KEY = "dav.access.enabled.till";
    private static final String CONTROL_DEFAULT_VALUE = "Data accessible through App till {date}";
    private static final String CONTROL_GROUP_VALUE = "Group wording till {date}";
    private static final String STORAGE_TEMPLATE = "{ \n"
                                           + "    \"datastorage\": {\n"
                                           + "        \"parentFolderId\": <folder_id>,\n"
                                           + "        \"name\": \"@@-home\",\n"
                                           + "        \"description\": \"Home folder for user @@\"\n"
                                           + "    },\n"
                                           + "    \"permissions\": [],\n"
                                           + "    \"metadata\": {}\n"
                                           + "}";
    @Autowired
    private UserManager userManager;

    @Autowired
    private CloudRegionManager cloudRegionManager;

    @Autowired
    private MonitoringNotificationDao notificationDao;

    @Autowired
    private FolderManager folderManager;

    @Autowired
    private GrantPermissionManager permissionManager;

    @Autowired
    private DockerRegistryManager registryManager;

    @Autowired
    private ToolGroupManager toolGroupManager;

    @Autowired
    private GrantPermissionManager grantPermissionManager;

    @Autowired
    private AuthManager authManager;

    @MockBean
    private DockerClientFactory dockerClientFactory;

    @SpyBean
    private DataStorageManager dataStorageManager;

    @SpyBean
    private PreferenceManager preferenceManager;

    @MockBean
    private StorageProviderManager storageProviderManager;

    @MockBean
    private DataStorageValidator storageValidator;

    @MockBean
    private MetadataManager metadataManager;

    @BeforeEach
    public void setUpPreferenceManager() {
        doReturn(mock(S3StorageProvider.class)).when(storageProviderManager).getStorageProvider(any());

        ReflectionTestUtils.setField(userManager, "preferenceManager", preferenceManager);
        Mockito.when(preferenceManager.getPreference(SystemPreferences.DEFAULT_USER_DATA_STORAGE_ENABLED))
            .thenReturn(false);
    }

    @Test
    public void createUser() {
        assertNull(userManager.loadUserByName(TEST_USER));
        final PipelineUser newUser = createDefaultPipelineUser();
        assertEquals(TEST_USER.toUpperCase(), newUser.getUserName());
        assertEquals(DEFAULT_USER_GROUPS, newUser.getGroups());
        assertEquals(DEFAULT_USER_ATTRIBUTE, newUser.getAttributes());
        assertEquals(DEFAULT_USER_ROLES, newUser.getRoles()
                                                       .stream()
                                                       .map(Role::getId)
                                                       .collect(Collectors.toList()));
        assertNull(newUser.getDefaultStorageId());
        assertNotNull(newUser.getRegistrationDate());
        assertNull(newUser.getFirstLoginDate());
    }

    @Test
    public void readUser() {
        assertNull(userManager.loadUserByName(TEST_USER));
        final PipelineUser newUser = createDefaultPipelineUser();
        final PipelineUser loadedUser = userManager.load(newUser.getId());
        compareAllFieldOfUsers(newUser, loadedUser);
    }

    @Test
    public void exportUsers() {
        final PipelineUser newUser = createDefaultPipelineUser();
        PipelineUserExportVO attr = new PipelineUserExportVO();
        attr.setIncludeId(true);
        attr.setIncludeUserName(true);

        String[] exported = new String(userManager.exportUsers(attr)).split("\n");
        assertEquals(2, exported.length);
        assertTrue(
                Arrays.stream(exported).anyMatch(
                    s -> ("" + newUser.getId() + CSV_SEPARATOR + newUser.getUserName()).equals(s)
                )
        );

        attr.setIncludeHeader(true);
        exported = new String(userManager.exportUsers(attr)).split("\n");
        assertEquals(3, exported.length);
        assertEquals(ID.getValue() + CSV_SEPARATOR + USER_NAME.getValue(), exported[0]);

        attr.setIncludeRoles(true);
        exported = new String(userManager.exportUsers(attr)).split("\n");
        assertEquals(3, exported.length);
        assertEquals(
                ID.getValue() + CSV_SEPARATOR + USER_NAME.getValue() + CSV_SEPARATOR + ROLES.getValue(),
                exported[0]
        );
        assertTrue(Arrays.stream(exported).anyMatch(s -> s.contains(ROLE_USER)));
    }

    @Test
    public void exportUsersWithDataStorage() {
        final PipelineUser userWithDS = createPipelineUserWithDataStorage();
        PipelineUserExportVO attr = new PipelineUserExportVO();
        attr.setIncludeDataStorage(true);
        attr.setIncludeHeader(true);
        attr.setIncludeId(true);
        final String[] exported = new String(userManager.exportUsers(attr)).split("\n");
        assertEquals(3, exported.length);
        assertEquals(
                ID.getValue() + CSV_SEPARATOR +
                        DEFAULT_STORAGE_ID.getValue() + CSV_SEPARATOR +
                        DEFAULT_STORAGE_PATH.getValue(),
                exported[0]);
        assertTrue(Arrays.stream(exported).anyMatch(
            s -> s.contains("" + userWithDS.getDefaultStorageId() + CSV_SEPARATOR + USER_DEFAULT_DS))
        );
    }

    @Test
    public void updateUser() {
        final PipelineUser user = createDefaultPipelineUser();
        assertFalse(user.isBlocked());

        userManager.updateUserBlockingStatus(user.getId(), true);
        final PipelineUser blockedPipelineUser = userManager.load(user.getId());
        assertTrue(blockedPipelineUser.isBlocked());
        assertNotNull(blockedPipelineUser.getBlockDate());

        userManager.updateUserBlockingStatus(user.getId(), false);
        final PipelineUser unblockedPipelineUser = userManager.load(user.getId());
        assertFalse(unblockedPipelineUser.isBlocked());
        assertNull(unblockedPipelineUser.getBlockDate());
    }

    @Test
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateUserFirstLoginDate() {
        final PipelineUser user = createDefaultPipelineUser();
        assertNull(user.getFirstLoginDate());

        userManager.updateUserFirstLoginDate(user.getId(), DateUtils.nowUTC());
        final PipelineUser loaded = userManager.load(user.getId());

        assertNotNull(loaded.getFirstLoginDate());
    }

    @Test
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateUserLastLoginDate() {
        final PipelineUser user = createDefaultPipelineUser();
        assertNull(user.getLastLoginDate());

        userManager.updateLastLoginDate(user);
        final PipelineUser loaded = userManager.load(user.getId());

        assertNotNull(loaded.getLastLoginDate());
    }

    @Test
    public void deleteUser() {
        final PipelineUser user = createDefaultPipelineUser();

        final NotificationMessage message = new NotificationMessage();
        final NotificationTemplate template = new NotificationTemplate();
        template.setSubject(SUBJECT);
        template.setBody(BODY);
        message.setTemplate(template);
        message.setTemplateParameters(Collections.emptyMap());
        message.setToUserId(user.getId());
        message.setCopyUserIds(Collections.singletonList(user.getId()));

        notificationDao.createMonitoringNotification(message);
        assertFalse(notificationDao.loadAllNotifications().isEmpty());
        userManager.delete(user.getId());
        assertTrue(notificationDao.loadAllNotifications().isEmpty());
    }

    @Test
    public void createGroupStatus() {
        assertNotNull(userManager.upsertGroupBlockingStatus(TEST_GROUP_NAME_1, false));
        assertFalse(getGroupStatus(TEST_GROUP_NAME_1).blocked());
    }

    @Test
    public void updateGroupStatus() {
        userManager.upsertGroupBlockingStatus(TEST_GROUP_NAME_1, false);
        assertFalse(getGroupStatus(TEST_GROUP_NAME_1).blocked());
        userManager.upsertGroupBlockingStatus(TEST_GROUP_NAME_1, true);
        assertTrue(getGroupStatus(TEST_GROUP_NAME_1).blocked());
        userManager.upsertGroupBlockingStatus(TEST_GROUP_NAME_1, false);
        assertFalse(getGroupStatus(TEST_GROUP_NAME_1).blocked());
    }

    private GroupStatus getGroupStatus(final String groupName) {
        return userManager.loadGroupBlockingStatus(Collections.singletonList(groupName))
                          .stream()
                          .findFirst()
                          .orElse(null);
    }

    @Test
    public void deleteGroupStatus() {
        userManager.upsertGroupBlockingStatus(TEST_GROUP_NAME_1, false);
        assertFalse(getGroupStatus(TEST_GROUP_NAME_1).blocked());
        userManager.deleteGroupBlockingStatus(TEST_GROUP_NAME_1);
        assertNull(getGroupStatus(TEST_GROUP_NAME_1));
    }

    @Test
    public void loadAllGroupsStatuses() {
        userManager.upsertGroupBlockingStatus(TEST_GROUP_NAME_1, false);
        userManager.upsertGroupBlockingStatus(TEST_GROUP_NAME_2, true);
        final Map<String, Boolean> groupsStatuses = userManager.loadAllGroupsBlockingStatuses()
            .stream()
            .collect(Collectors.toMap(GroupStatus::groupName, GroupStatus::blocked));
        assertEquals(2, groupsStatuses.size());
        assertFalse(groupsStatuses.get(TEST_GROUP_NAME_1));
        assertTrue(groupsStatuses.get(TEST_GROUP_NAME_2));
    }

    @Test
    public void loadGroupStatusForNonexistentGroup() {
        assertNull(getGroupStatus(TEST_GROUP_NAME_1));
    }

    @Test
    public void loadGroupStatusForEmptyGroupList() {
        assertTrue(userManager.loadGroupBlockingStatus(Collections.emptyList()).isEmpty());
        assertTrue(userManager.loadGroupBlockingStatus(null).isEmpty());
    }

    @Test
    public void createUserAndDefaultStorage() {
        final Folder folder = new Folder();
        folder.setName(PARENT_FOLDER_NAME);
        final Folder parentFolder = folderManager.create(folder);
        final Preference preference = SystemPreferences.DEFAULT_USER_DATA_STORAGE_TEMPLATE.toPreference();
        preference.setValue(STORAGE_TEMPLATE.replace("<folder_id>", parentFolder.getId().toString()));
        preferenceManager.update(Collections.singletonList(preference));
        prepareContextForDefaultUserStorage();
        mockDataStorageManagerToExecuteTryInitDefaultStorage();
        final PipelineUser newUser = createDefaultPipelineUser();
        assertDefaultStorage(newUser, parentFolder.getId());
        restoreDataStorageManager();
    }

    @Test
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createUserAndPrivateDockerRegistryGroup() {
        // Prepare context
        DockerClient mockDockerClient = mock(DockerClient.class);
        Mockito.when(dockerClientFactory.getDockerClient(any(), nullable(String.class))).thenReturn(mockDockerClient);

        GrantPermissionManager grantPermissionManager = mock(GrantPermissionManager.class);
        ReflectionTestUtils.setField(toolGroupManager, "grantPermissionManager", grantPermissionManager);

        DockerRegistryVO dockerRegistryVO = new DockerRegistryVO();
        dockerRegistryVO.setPath("docker");
        DockerRegistry dockerRegistry = registryManager.create(dockerRegistryVO);

        final Preference createUserDockerGroupPref =
                SystemPreferences.SYSTEM_CREATE_DOCKER_REGISTRY_USER_GROUP_ON_CREATE.toPreference();
        createUserDockerGroupPref.setValue("true");
        preferenceManager.update(Collections.singletonList(createUserDockerGroupPref));

        final Preference defaultDockerRegistryPref = SystemPreferences.SYSTEM_DEFAULT_DOCKER_REGISTRY.toPreference();
        defaultDockerRegistryPref.setValue(Long.toString(dockerRegistry.getId()));
        preferenceManager.update(Collections.singletonList(defaultDockerRegistryPref));

        // Test
        assertFalse(toolGroupManager.doesUserToolGroupExist(dockerRegistry.getId(), TEST_USER));
        final PipelineUser newUser = createDefaultPipelineUser();
        assertTrue(toolGroupManager.doesUserToolGroupExist(dockerRegistry.getId(), TEST_USER));

        // Rollback context
        ReflectionTestUtils.setField(toolGroupManager, "grantPermissionManager", this.grantPermissionManager);
    }

    @Test
    public void createUserAndDefaultStorageWhenParentFolderDoesntExists() {
        prepareContextForDefaultUserStorage();
        mockDataStorageManagerToExecuteTryInitDefaultStorage();
        final PipelineUser newUser = createDefaultPipelineUser();
        assertDefaultStorage(newUser, null);
        restoreDataStorageManager();
    }

    @Test
    public void createUserAndDefaultStorageWhenDefaultStorageIdIsSpecifiedExplicitly() {
        final String expectedDefaultUserStorageName =
            TestUtils.DEFAULT_STORAGE_NAME_PATTERN.replace(TestUtils.TEMPLATE_REPLACE_MARK, TEST_USER);
        createAwsRegion(REGION_NAME, REGION_CODE);
        DataStorageVO storageVO = ObjectCreatorUtils.constructDataStorageVO(expectedDefaultUserStorageName,
                                                                            null, DataStorageType.S3,
                                                                            expectedDefaultUserStorageName,
                                                                            null, null,
                                                                            null);
        final AbstractDataStorage storage = dataStorageManager.create(storageVO, false, false, false).getEntity();
        prepareContextForDefaultUserStorage();
        final PipelineUser newUser = userManager.create(TEST_USER, DEFAULT_USER_ROLES, DEFAULT_USER_GROUPS,
                                                            DEFAULT_USER_ATTRIBUTE, storage.getId());
        assertEquals(storage.getId(), newUser.getDefaultStorageId());
    }

    @Test
    public void createUserAndDefaultStorageWhenExplicitDefaultStorageDoesntExist() {
        final long storageId = 1;
        doThrow(new IllegalArgumentException()).when(storageValidator).validate(eq(storageId));
        assertThrows(IllegalArgumentException.class,
            () -> userManager.create(TEST_USER, DEFAULT_USER_ROLES, DEFAULT_USER_GROUPS,
                DEFAULT_USER_ATTRIBUTE, storageId));
    }

    @Test
    public void createUserAndDefaultStorageWhenCorrespondingStorageExistsAlready() {
        final String expectedDefaultUserStorageName =
            TestUtils.DEFAULT_STORAGE_NAME_PATTERN.replace(TestUtils.TEMPLATE_REPLACE_MARK, TEST_USER);
        createAwsRegion(REGION_NAME, REGION_CODE);
        DataStorageVO storageVO = ObjectCreatorUtils.constructDataStorageVO(expectedDefaultUserStorageName,
                                                                            null, DataStorageType.S3,
                                                                            expectedDefaultUserStorageName,
                                                                            null, null,
                                                                            null);
        dataStorageManager.create(storageVO, false, false, false);
        prepareContextForDefaultUserStorage();
        final PipelineUser newUser = createDefaultPipelineUser();
        assertNull(newUser.getDefaultStorageId());
    }

    @Test
    public void createUserErrorAtDefaultStorageCreation() {
        prepareContextForDefaultUserStorage();
        doThrow(IllegalArgumentException.class)
            .when(dataStorageManager)
            .createDefaultStorageForUser(Mockito.nullable(String.class));
        createDefaultPipelineUser();
        final PipelineUser newUser = userManager.loadUserByName(TEST_USER);
        assertNotNull(newUser);
        assertEquals(TEST_USER.toUpperCase(), newUser.getUserName());
        assertNull(newUser.getDefaultStorageId());
        assertTrue(CollectionUtils.isEmpty(folderManager.loadAllProjects().getChildFolders()));
    }

    @Test
    public void getUserControlsShouldReturnDefaultValueForEntryWithoutUserSettings() {
        final List<CustomControl> controls = getUserControls(controlEntry(null));
        assertEquals(Collections.singletonList(new CustomControl(CONTROL_KEY, CONTROL_DEFAULT_VALUE)), controls);
    }

    @Test
    public void getUserControlsShouldReturnValueOfUserGroup() {
        final List<CustomControl> controls = getUserControls(
                controlEntry(Collections.singletonMap(TEST_GROUP_NAME_1, CONTROL_GROUP_VALUE)));
        assertEquals(Collections.singletonList(new CustomControl(CONTROL_KEY, CONTROL_GROUP_VALUE)), controls);
    }

    @Test
    public void getUserControlsShouldReturnDefaultValueIfSeveralUserSettingsMatch() {
        final Map<String, String> userSettings = new HashMap<>();
        userSettings.put(TEST_GROUP_NAME_1, CONTROL_GROUP_VALUE);
        userSettings.put(ROLE_USER, CONTROL_GROUP_VALUE);
        final List<CustomControl> controls = getUserControls(controlEntry(userSettings));
        assertEquals(Collections.singletonList(new CustomControl(CONTROL_KEY, CONTROL_DEFAULT_VALUE)), controls);
    }

    private void prepareContextForDefaultUserStorage() {
        Mockito.when(preferenceManager.getPreference(SystemPreferences.DEFAULT_USER_DATA_STORAGE_ENABLED))
            .thenReturn(true);
        doReturn(true).when(storageProviderManager).checkStorage(Mockito.any());
        final JdbcMutableAclServiceImpl aclService = mock(JdbcMutableAclServiceImpl.class);
        Mockito.doNothing().when(aclService).changeOwner(Mockito.any(), Mockito.nullable(String.class));
        ReflectionTestUtils.setField(permissionManager, "aclService", aclService);
        createAwsRegion(REGION_NAME, REGION_CODE);
        Mockito.doAnswer(invocation -> {
            final Object[] args = invocation.getArguments();
            return dataStorageManager.create((DataStorageVO) args[0], false, (boolean) args[2], (boolean) args[3]);
        }).when(dataStorageManager)
            .create(Mockito.any(), eq(true), Mockito.anyBoolean(), Mockito.anyBoolean());
    }

    private void mockDataStorageManagerToExecuteTryInitDefaultStorage() {
        final DataStorageManager dataStorageManagerMock = mock(DataStorageManager.class);
        ReflectionTestUtils.setField(userManager, "dataStorageManager", dataStorageManagerMock);
        Mockito.doAnswer(invocation -> {
            final Object[] args = invocation.getArguments();
            final PipelineUser user = (PipelineUser) args[0];
            return dataStorageManager.createDefaultStorageForUser(user.getUserName()).map(AbstractDataStorage::getId);
        }).when(dataStorageManagerMock)
            .tryInitUserDefaultStorage(Mockito.any());
    }

    private void restoreDataStorageManager() {
        ReflectionTestUtils.setField(userManager, "dataStorageManager", dataStorageManager);
    }

    private void assertDefaultStorage(final PipelineUser user, final Long defaultFolderId) {
        final AbstractDataStorage defaultStorage = dataStorageManager.load(user.getDefaultStorageId());
        final String userName = user.getUserName();
        final String expectedStorageName =
            TestUtils.DEFAULT_STORAGE_NAME_PATTERN.replace(TestUtils.TEMPLATE_REPLACE_MARK, userName.toUpperCase());
        assertEquals(expectedStorageName, defaultStorage.getName());
        assertEquals(defaultFolderId, defaultStorage.getParentFolderId());
        assertEquals(userName, defaultStorage.getOwner());
    }

    private void compareAllFieldOfUsers(PipelineUser firstUser, PipelineUser secondUser) {
        assertEquals(firstUser.getUserName(), secondUser.getUserName());
        assertEquals(firstUser.getEmail(), secondUser.getEmail());
        assertEquals(firstUser.getId(), secondUser.getId());
        assertEquals(firstUser.getGroups(), secondUser.getGroups());
        assertEquals(firstUser.getAttributes(), secondUser.getAttributes());
        assertEquals(firstUser.getAuthorities(), secondUser.getAuthorities());
        assertEquals(firstUser.getRoles(), secondUser.getRoles());
        assertEquals(firstUser.getDefaultStorageId(), secondUser.getDefaultStorageId());
    }

    private PipelineUser createDefaultPipelineUser() {
        return userManager.create(TEST_USER,
                                      DEFAULT_USER_ROLES,
                                      DEFAULT_USER_GROUPS,
                                      DEFAULT_USER_ATTRIBUTE,
                                      null);
    }

    private PipelineUser createPipelineUserWithDataStorage() {
        DataStorageVO dataStorageVO = new DataStorageVO();
        dataStorageVO.setServiceType(StorageServiceType.OBJECT_STORAGE);
        AbstractCloudRegion region = createAwsRegion(REGION_NAME, REGION_CODE);
        dataStorageVO.setRegionId(region.getId());
        dataStorageVO.setPath(USER_DEFAULT_DS);
        dataStorageVO.setName(USER_DEFAULT_DS);
        SecuredEntityWithAction<AbstractDataStorage> ds =
                dataStorageManager.create(dataStorageVO, false, false, false);
        return userManager.create(TEST_USER,
                DEFAULT_USER_ROLES,
                DEFAULT_USER_GROUPS,
                DEFAULT_USER_ATTRIBUTE,
                ds.getEntity().getId());
    }

    private List<CustomControl> getUserControls(final ControlEntry entry) {
        doReturn(Collections.singletonList(entry))
                .when(preferenceManager).getPreference(SystemPreferences.UI_CONTROLS_SETTINGS);
        final PipelineUser user = new PipelineUser(TEST_USER);
        user.setRoles(Collections.singletonList(new Role(ROLE_USER)));
        user.setGroups(DEFAULT_USER_GROUPS);
        authManager.setCurrentUser(user);
        try {
            return userManager.getUserControls();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private ControlEntry controlEntry(final Map<String, String> userSettings) {
        final ControlEntry entry = new ControlEntry();
        entry.setKey(CONTROL_KEY);
        entry.setDefaultValue(CONTROL_DEFAULT_VALUE);
        entry.setUserSettings(userSettings);
        return entry;
    }

    private AbstractCloudRegion createAwsRegion(final String regionName, final String regionCode) {
        final AWSRegionDTO regionDTO = new AWSRegionDTO();
        regionDTO.setName(regionName);
        regionDTO.setRegionCode(regionCode);
        regionDTO.setProvider(CloudProvider.AWS);
        regionDTO.setDefault(true);
        return cloudRegionManager.create(regionDTO);
    }
}
