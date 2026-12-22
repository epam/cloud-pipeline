/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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
package com.epam.pipeline.autotests;

import com.codeborne.selenide.Selenide;
import com.epam.pipeline.autotests.ao.MetadataSamplesAO;
import com.epam.pipeline.autotests.ao.SettingsPageAO;
import com.epam.pipeline.autotests.ao.ToolGroupDeletionPopup;
import com.epam.pipeline.autotests.ao.ToolTab;
import com.epam.pipeline.autotests.mixins.Authorization;
import com.epam.pipeline.autotests.mixins.Tools;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.GroupPermission;
import com.epam.pipeline.autotests.utils.TestCase;
import com.epam.pipeline.autotests.utils.Utils;
import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selectors.byId;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selenide.$;
import static com.epam.pipeline.autotests.ao.Primitive.CANCEL;
import static com.epam.pipeline.autotests.ao.Primitive.CLI_TAB;
import static com.epam.pipeline.autotests.ao.Primitive.CLOUD_REGIONS_TAB;
import static com.epam.pipeline.autotests.ao.Primitive.MY_PROFILE;
import static com.epam.pipeline.autotests.ao.Primitive.OK;
import static com.epam.pipeline.autotests.ao.Primitive.SYSTEM_DICTIONARIES_TAB;
import static com.epam.pipeline.autotests.utils.Privilege.READ;
import static com.epam.pipeline.autotests.utils.Privilege.WRITE;
import static com.epam.pipeline.autotests.utils.PrivilegeValue.ALLOW;
import static com.epam.pipeline.autotests.utils.PrivilegeValue.DENY;
import static com.epam.pipeline.autotests.utils.Utils.getFile;
import static com.epam.pipeline.autotests.utils.Utils.nameWithoutGroup;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.testng.Assert.assertFalse;

/**
 * ROLE_LIBRARY_ADMIN (issue 5158): the role acts as an admin on every object of the Library, whatever the object's
 * permissions grant, and on nothing outside the Library.
 * The library administrator is {@link #userWithoutCompletedRuns} (USER3): it holds no manager role, so the test shows
 * that the role needs none. {@link #user} (USER2) is the other user and, in 5158_4, the user administrator.
 */
public class LibraryAdminRoleTest extends AbstractSeveralPipelineRunningTest implements Authorization, Tools {

    private static final String LIBRARY_ADMIN = "ROLE_LIBRARY_ADMIN";
    private static final String USER_ADMIN = "ROLE_USER_ADMIN";
    private static final String METADATA_FOLDER = "Metadata";
    private static final String SAMPLES_FILE = "wes-3-rep-samples.csv";
    private static final String SAMPLE_CLASS = "Sample [3]";
    private static final String SAMPLE_NAME_KEY = "SampleName";
    private static final List<String> MANAGER_ROLES = Arrays.asList("ROLE_FOLDER_MANAGER", "ROLE_PIPELINE_MANAGER",
            "ROLE_VERSIONED_STORAGE_MANAGER", "ROLE_STORAGE_MANAGER", "ROLE_CONFIGURATION_MANAGER",
            "ROLE_ENTITIES_MANAGER", "ROLE_PIPELINE_ADMIN", "ROLE_STORAGE_ADMIN");

    private final Account libraryAdmin = userWithoutCompletedRuns;
    private final Account otherUser = user;

    private final String suffix = String.valueOf(Utils.randomSuffix());
    private final String folder = "libadmin-folder-" + suffix;
    private final String renamedFolder = "libadmin-renamed-" + suffix;
    private final String pipeline = "libadmin-pipeline-" + suffix;
    private final String storage = "libadm-" + suffix;
    private final String configuration = "libadmin-config-" + suffix;
    private final String rootFolder = "libadmin-root-folder-" + suffix;
    private final String rootPipeline = "libadmin-root-pipeline-" + suffix;
    private final String rootStorage = "libadmr-" + suffix;
    private final String sharedFolder = "libadmin-shared-" + suffix;
    private final String project = "libadmin-project-" + suffix;
    private final String toolGroup = "libadmin-group-" + suffix;
    private final String existingFile = "testfile1.txt";
    private final String newFile = "testfile3.txt";
    private String otherUserRunId;
    private boolean toolGroupCreated;

    @AfterClass(alwaysRun = true)
    public void cleanUp() {
        // each step on its own: a test that failed midway leaves any of these, and one failing step
        // must not keep the others from running
        // a failed step may leave a dropdown or a dialog open over the page
        safely(Selenide::refresh);
        safely(this::logoutIfNeeded);
        if (otherUserRunId != null) {
            safely(() -> {
                loginAs(otherUser);
                runsMenu().stopRunIfPresent(otherUserRunId);
                logout();
            });
        }
        safely(() -> loginAs(admin));
        if (toolGroupCreated) {
            safely(() -> tools().performWithin(C.DEFAULT_REGISTRY, toolGroup,
                    group -> group.deleteGroup(confirmGroupDeletion(toolGroup))));
        }
        safely(() -> removeRole(libraryAdmin, LIBRARY_ADMIN));
        safely(() -> removeRole(otherUser, USER_ADMIN));
        for (final String name : Arrays.asList(folder, renamedFolder, rootFolder, sharedFolder, project)) {
            safely(() -> removeFolderWithSubItems(name));
        }
        safely(() -> library().removePipelineIfExists(rootPipeline));
        safely(() -> library().removeStorageIfExists(rootStorage));
    }

    @Test(priority = 1)
    @TestCase({"5158_1"})
    public void libraryObjectsWithoutPermissions() {
        logoutIfNeeded();
        loginAs(admin);
        library()
                .createFolder(folder)
                .cd(folder)
                .createPipeline(pipeline)
                .createStorage(storage)
                .createConfiguration(configuration);
        library()
                .cd(folder)
                .selectStorage(storage)
                .createFile(existingFile)
                .validateElementIsPresent(existingFile);
        library()
                .clickOnFolder(folder)
                .clickEditButton()
                .clickOnPermissionsTab()
                .addNewUser(libraryAdmin.login)
                .selectByName(libraryAdmin.login)
                .showPermissions()
                .set(READ, DENY)
                .set(WRITE, DENY)
                .closeAll();
        logout();

        loginAs(libraryAdmin)
                .library()
                .sleep(3, SECONDS)
                .validatePipelineIsNotPresent(folder);
        logout();

        loginAs(admin);
        setLibraryAdminRole(true);
        logout();

        loginAs(libraryAdmin)
                .library()
                .validateFolderInTreeAndList(folder)
                .cd(folder)
                .validatePipeline(pipeline)
                .validateStorage(storage)
                .validatePipeline(configuration);
        library()
                .clickOnFolder(folder)
                .clickEditButton()
                .typeInField(renamedFolder)
                .ok();
        library()
                .validateFolderInTreeAndList(renamedFolder)
                .cd(renamedFolder)
                .clickOnPipeline(pipeline)
                .clickEditButton()
                .setValue(byId("description"), "changed by the library admin " + suffix)
                .save();
        library()
                .cd(renamedFolder)
                .selectStorage(storage)
                .validateElementIsPresent(existingFile)
                .rmFile(existingFile)
                .validateElementNotPresent(existingFile)
                .createFile(newFile)
                .validateElementIsPresent(newFile);
        library()
                .cd(renamedFolder)
                .removeConfiguration(configuration)
                .removePipeline(pipeline)
                .removeStorage(storage);
        library()
                .removeFolder(renamedFolder)
                .validatePipelineIsNotPresent(renamedFolder);
        logout();
    }

    @Test(priority = 2, dependsOnMethods = {"libraryObjectsWithoutPermissions"})
    @TestCase({"5158_2"})
    public void rootCreationAndPermissions() {
        logoutIfNeeded();
        loginAs(admin)
                .library()
                .createFolder(sharedFolder);
        logout();

        loginAs(otherUser)
                .library()
                .sleep(3, SECONDS)
                .validatePipelineIsNotPresent(sharedFolder);
        logout();

        loginAs(libraryAdmin)
                .library()
                .clickOnFolder(sharedFolder)
                .clickEditButton()
                .clickOnPermissionsTab()
                .addNewUser(otherUser.login)
                .selectByName(otherUser.login)
                .showPermissions()
                .set(READ, ALLOW)
                .closeAll();
        logout();

        loginAs(otherUser)
                .library()
                .validateFolderInTreeAndList(sharedFolder);
        logout();

        loginAs(libraryAdmin)
                .library()
                .createFolder(rootFolder)
                .validateFolderInTreeAndList(rootFolder);
        library()
                .createPipeline(rootPipeline)
                .validatePipeline(rootPipeline);
        library()
                .createStorage(rootStorage)
                .validateStorage(rootStorage);
        logout();

        loginAs(libraryAdmin)
                .library()
                .removeFolder(rootFolder)
                .removePipeline(rootPipeline)
                .removeStorage(rootStorage)
                .removeFolder(sharedFolder);
        logout();
    }

    @Test(priority = 3, dependsOnMethods = {"libraryObjectsWithoutPermissions"})
    @TestCase({"5158_3"})
    public void metadataEntitiesOfAProject() {
        logoutIfNeeded();
        loginAs(admin)
                .library()
                .createFolder(project)
                .clickOnFolder(project)
                .showAttributes()
                .addKeyWithValue("type", "project");
        logout();

        loginAs(libraryAdmin)
                .library()
                .clickOnFolder(project)
                .uploadMetadata(getFile(SAMPLES_FILE))
                .sleep(2, SECONDS)
                .ensure(byText(METADATA_FOLDER), visible);
        final String changedName = "changed-" + suffix;
        final MetadataSamplesAO samples = library()
                .cd(project)
                .sleep(1, SECONDS)
                .cd(METADATA_FOLDER)
                .metadataSamples(SAMPLE_CLASS)
                .ensureNumberOfRowsIs(3);
        samples.getRow(1)
                .clickOnRow()
                .selectKey(SAMPLE_NAME_KEY)
                .changeValue(changedName);
        samples.sleep(2, SECONDS)
                .ensure(byText(changedName), visible);
        samples.getRow(2)
                .selectRow();
        samples.deleteSelectedItems()
                .sleep(2, SECONDS)
                .ensureNumberOfRowsIs(2);
        logout();

        loginAs(admin)
                .library()
                .removeFolder(project);
    }

    @Test(priority = 4, dependsOnMethods = {"libraryObjectsWithoutPermissions"})
    @TestCase({"5158_4"})
    public void nothingOutsideTheLibrary() {
        logoutIfNeeded();
        loginAs(admin);
        tools().registryWithin(C.DEFAULT_REGISTRY,
                registry -> registry.createGroup(group -> group.addName(toolGroup).ok()));
        toolGroupCreated = true;
        tools().performWithin(C.DEFAULT_REGISTRY, toolGroup, group ->
                group.editGroup(settings -> settings.permissions()
                        .addNewUser(libraryAdmin.login)
                        .closeAll()));
        givePermissions(libraryAdmin, GroupPermission.deny(READ, C.DEFAULT_REGISTRY, toolGroup));
        logout();

        loginAs(otherUser);
        tools().perform(C.DEFAULT_REGISTRY, C.DEFAULT_GROUP, C.TESTING_TOOL_NAME, ToolTab::runWithCustomSettings)
                .setDefaultLaunchOptions()
                .withoutMounts()
                .launchTool(this, nameWithoutGroup(C.TESTING_TOOL_NAME));
        otherUserRunId = getLastRunId();
        logout();

        loginAs(libraryAdmin);
        tools().registryWithin(C.DEFAULT_REGISTRY,
                registry -> registry
                        .ensureGroupAreAvailable(Collections.singletonList(C.DEFAULT_GROUP))
                        .ensureGroupAreNotAvailable(Collections.singletonList(toolGroup)));
        runsMenu()
                .activeRuns()
                .viewAvailableActiveRuns()
                .sleep(3, SECONDS);
        $(byClassName("run-" + otherUserRunId)).shouldNot(exist);
        navigationMenu()
                .settings()
                .ensureVisible(CLI_TAB, MY_PROFILE)
                .ensureNotVisible(CLOUD_REGIONS_TAB, SYSTEM_DICTIONARIES_TAB);
        logout();

        // a user administrator cannot assign an admin role: the role is revoked from the library admin first,
        // so that an assignment the dialog let through would show
        loginAs(admin);
        setLibraryAdminRole(false);
        navigationMenu()
                .settings()
                .switchToUserManagement()
                .switchToUsers()
                .searchUserEntry(otherUser.login)
                .edit()
                .addRoleOrGroup(USER_ADMIN)
                .roleOrGroupShouldBeListed(USER_ADMIN)
                .ok();
        logout();

        loginAs(otherUser);
        navigationMenu()
                .settings()
                .switchToUserManagement()
                .switchToUsers()
                .searchUserEntry(libraryAdmin.login)
                .edit()
                .addRoleOrGroup(LIBRARY_ADMIN)
                .click(OK)
                .sleep(3, SECONDS)
                .click(CANCEL);
        logout();

        loginAs(admin);
        final SettingsPageAO.UserManagementAO.UsersTabAO.UserEntry.EditUserPopup libraryAdminRoles = navigationMenu()
                .settings()
                .switchToUserManagement()
                .switchToUsers()
                .searchUserEntry(libraryAdmin.login)
                .edit();
        assertFalse(libraryAdminRoles.isUserHasRoleOrGroup(LIBRARY_ADMIN),
                "a user administrator assigned " + LIBRARY_ADMIN);
        libraryAdminRoles.click(CANCEL);

        tools().performWithin(C.DEFAULT_REGISTRY, toolGroup,
                group -> group.deleteGroup(confirmGroupDeletion(toolGroup)));
        toolGroupCreated = false;
        logout();

        loginAs(otherUser);
        runsMenu().stopRunIfPresent(otherUserRunId);
        otherUserRunId = null;
        logout();
    }

    private void removeRole(final Account account, final String role) {
        navigationMenu()
                .settings()
                .switchToUserManagement()
                .switchToUsers()
                .searchUserEntry(account.login)
                .edit()
                .deleteRoleOrGroupIfExist(role)
                .ok();
    }

    private void removeFolderWithSubItems(final String name) {
        // a dropdown left open over the page (e.g. the "+ Create" one at the root) takes the clicks otherwise
        Selenide.refresh();
        library().sleep(2, SECONDS);
        if ($(byText(name)).exists()) {
            try {
                library().removeNotEmptyFolder(name);
            } catch (RuntimeException | AssertionError e) {
                // an empty folder, or one holding metadata only, has no "Delete sub-items" option:
                // its dialog stays open, so it is closed before the plain deletion
                Selenide.refresh();
                library().sleep(2, SECONDS).removeFolderIfExists(name);
            }
        }
    }

    private void safely(final Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | AssertionError e) {
            System.out.println("LibraryAdminRoleTest cleanup step failed: " + e.getMessage());
        }
    }

    private void setLibraryAdminRole(final boolean granted) {
        final SettingsPageAO.UserManagementAO.UsersTabAO.UserEntry.EditUserPopup roles = navigationMenu()
                .settings()
                .switchToUserManagement()
                .switchToUsers()
                .searchUserEntry(libraryAdmin.login)
                .edit();
        if (granted) {
            MANAGER_ROLES.forEach(role -> assertFalse(roles.isUserHasRoleOrGroup(role),
                    libraryAdmin.login + " shall not hold " + role + ": the test shows the library admin needs none"));
            roles.addRoleOrGroup(LIBRARY_ADMIN).roleOrGroupShouldBeListed(LIBRARY_ADMIN).ok();
        } else {
            roles.deleteRoleOrGroupIfExist(LIBRARY_ADMIN).ok();
        }
    }

    private Consumer<ToolGroupDeletionPopup> confirmGroupDeletion(final String groupName) {
        return confirmation -> confirmation.ensureGroupNameIs(groupName)
                .sleep(1, SECONDS)
                .ok();
    }
}
