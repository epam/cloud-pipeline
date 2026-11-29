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
package com.epam.pipeline.autotests;

import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Selectors.byText;
import com.epam.pipeline.autotests.ao.PipelinesLibraryAO;
import com.epam.pipeline.autotests.ao.StorageContentAO;
import com.epam.pipeline.autotests.mixins.Authorization;
import com.epam.pipeline.autotests.utils.BucketPermission;
import com.epam.pipeline.autotests.utils.TestCase;
import com.epam.pipeline.autotests.utils.Utils;
import java.io.File;

import com.epam.pipeline.autotests.utils.listener.Cloud;
import com.epam.pipeline.autotests.utils.listener.CloudProviderOnly;
import com.epam.pipeline.autotests.utils.listener.ConditionalTestAnalyzer;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Listeners;
import org.testng.annotations.Test;
import static com.codeborne.selenide.Condition.not;
import static com.codeborne.selenide.Condition.visible;
import static com.epam.pipeline.autotests.ao.Primitive.DELETE;
import static com.epam.pipeline.autotests.ao.Primitive.DOWNLOAD;
import static com.epam.pipeline.autotests.ao.Primitive.EDIT;
import static com.epam.pipeline.autotests.ao.Primitive.RELOAD;
import static com.epam.pipeline.autotests.ao.Primitive.UPLOAD;
import static com.epam.pipeline.autotests.utils.Privilege.EXECUTE;
import static com.epam.pipeline.autotests.utils.Privilege.READ;
import static com.epam.pipeline.autotests.utils.Privilege.WRITE;
import static java.util.concurrent.TimeUnit.SECONDS;

@Listeners(value = ConditionalTestAnalyzer.class)
public class VersionControlTest extends AbstractBfxPipelineTest implements Authorization {

    private File file;
    private File anotherFile;
    // 813's original content, read before 820 overwrites the local file at the same path with anotherFile's content.
    private long originalFileSize;
    private final long suffix = Utils.randomSuffix();
    private final String storageName = "bucket-as-svn" + suffix;
    // short: the bucket name is storage.object.prefix + this, the suffix has 19 digits, and S3 allows 63 characters
    // (the old "versions-bucket-to-check-read-permits" names had 56, too long with a 9-character prefix)
    private final String readPermitsStorageName = "vc-read-permits-" + suffix;
    private final String editPermitsStorageName = "vc-edit-permits-" + suffix;
    private final String storage1502 = "storage-1502-" + Utils.randomSuffix();
    private final String storage1540 = "storage-1540-" + Utils.randomSuffix();
    private final String folderName = "test-folder-in-bucket";
    private final String anotherFolderName = "another-test-folder-in-bucket";
    private final String deletionFolderName = "deletion-test-folder-in-bucket";
    private final String editingFolderName = "editing-test-folder-in-bucket";

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @AfterClass(alwaysRun = true)
    public void removeStorages() {
        logoutIfNeededAndPerform(() -> {
            loginAs(admin);
            Utils.removeStorages(this,
                    storageName,
                    readPermitsStorageName,
                    editPermitsStorageName,
                    storage1502,
                    storage1540
            );
        });
    }

    /**
     * Creates a versioned storage through the "+ Create" > "Storage" dialog, with the same recovery from the
     * platform's known "The specified bucket does not exist" / S3 404 creation failure that
     * PipelinesLibraryAO.createStorage() gives its own, unversioned storages (PipelinesLibraryAO.checkStorageCreation).
     */
    private PipelinesLibraryAO createVersionedStorage(final String name) {
        // a fresh page: the dialog of a creation an earlier test saw fail stays open, and would intercept the clicks
        // (loginAs/logout reload no page when the suite impersonates)
        Utils.refresh();
        return navigationMenu()
                .library()
                .clickOnCreateStorageButton()
                .setStoragePath(name)
                .setVersions(true)
                .clickCreateButton()
                .checkStorageCreation(name, () -> createVersionedStorage(name));
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @BeforeClass(alwaysRun = true)
    public void createStorageAndUser() {
        createVersionedStorage(storageName)
                .selectStorage(storageName)
                .clickEditStorageButton()
                .clickOnPermissionsTab()
                .addNewUser(user.login)
                .closeAll();
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test
    @TestCase({"EPMCMBIBPC-813"})
    public void validateShowFilesVersions() {
        // a real, non-empty file: 816's "restore" and 888's "restore a specified version" both check the
        // restored size, which a 0-byte original (Utils.createTempFile()) could never fail on
        file = Utils.createFileAndFillWithString(Utils.createTempFile().getName(), "1", 9);
        originalFileSize = file.length();
        logout();
        loginAs(admin)
                .library()
                .selectStorage(storageName)
                .createFolder(folderName)
                .uploadFile(file)
                .showFilesVersions(true)
                .assertShowFilesVersionsIsChecked()
                .assertFilesHaveVersions();
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"validateShowFilesVersions"})
    @TestCase({"EPMCMBIBPC-815"})
    public void deleteFileByNonAdminUser() {
        logout();
        loginAs(admin);
        givePermissions(user,
                BucketPermission.allow(READ, storageName),
                BucketPermission.allow(WRITE, storageName),
                BucketPermission.deny(EXECUTE, storageName)
        );
        logout();
        loginAs(user)
                .library()
                .selectStorage(storageName)
                .ensure(byText("Show files versions"), not(exist))
                .selectFile(file.getName())
                .delete()
                .validateElementNotPresent(file.getName());
        logout();

        loginAs(admin);
        final StorageContentAO storageContentAO = navigationMenu()
                .library()
                .selectStorage(storageName);
        storageContentAO
                .showFilesVersions(true)
                .validateElementIsPresent(file.getName())
                .selectFile(file.getName())
                .showVersions()
                .selectFileVersion(file.getName(), "(latest)")
                .validateHasSize(0);
        storageContentAO
                .selectNthFileWithName(2, file.getName())
                .ensureVisible(DOWNLOAD, RELOAD);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"deleteFileByNonAdminUser"})
    @TestCase({"EPMCMBIBPC-816"})
    public void validateRestoreFile() {
        navigationMenu()
                .library()
                .selectStorage(storageName)
                .showFilesVersions(true)
                .selectFile(file.getName())
                .showVersions()
                .selectNthFileWithName(2, file.getName())
                .reload()
                .sleep(2, SECONDS)
                .selectFileVersion(file.getName(), "(latest)")
                .validateHasNotSize(0);
        logout();
        loginAs(user);
        navigationMenu()
                .library()
                .selectStorage(storageName)
                .ensure(byText("Show files versions"), not(exist))
                .validateElementIsPresent(file.getName());
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"validateRestoreFile"})
    @TestCase({"EPMCMBIBPC-820"})
    public void checkFilesVersionsAfterUpdate() {
        anotherFile = Utils.createFileAndFillWithString(file.getName(), "123", 20);
        navigationMenu()
                .library()
                .selectStorage(storageName)
                .uploadFileWithoutValidation(anotherFile)
                .validateIsUploading()
                .sleep(5, SECONDS);
        logout();

        loginAs(admin)
                .library()
                .selectStorage(storageName)
                .showFilesVersions(true)
                .selectFile(anotherFile.getName())
                .showVersions()
                .selectFileVersion(anotherFile.getName(), "(latest)")
                .validateHasSize((int) anotherFile.length())
                .validateHasDateTime()
                .selectNthFileWithName(0, file.getName())
                .validateHasSize((int) anotherFile.length())
                .validateHasDateTime()
                .selectNthFileWithName(0, file.getName())
                .ensure(EDIT, visible);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"checkFilesVersionsAfterUpdate"})
    @TestCase({"EPMCMBIBPC-888"})
    public void validateRestoreSpecifiedFileVersion() {
        navigationMenu()
                .library()
                .selectStorage(storageName)
                .showFilesVersions(true)
                .selectFile(file.getName())
                .showVersions()
                .selectNthFileWithName(2, file.getName())
                .reload()
                .showFilesVersions(false)
                .selectFile(file.getName())
                // the restored version is 816's restore of the original upload, so its size is the original's
                .validateHasSize(originalFileSize);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"validateRestoreSpecifiedFileVersion"})
    @TestCase({"EPMCMBIBPC-841"})
    public void deleteFileThatHasDeleteMarker() {
        logout();
        loginAs(user)
                .library()
                .selectStorage(storageName)
                .selectFile(file.getName())
                .delete()
                .validateElementNotPresent(file.getName());
        logout();
        loginAs(admin)
                .library()
                .selectStorage(storageName)
                .showFilesVersions(true)
                .selectFile(file.getName())
                .showVersions()
                .validateElementIsPresent(file.getName() + " (latest)")
                .selectNthFileWithName(0, file.getName())
                .clickDeleteButton()
                .cancel()
                .validateElementIsPresent(file.getName() + " (latest)")
                .selectNthFileWithName(0, file.getName())
                .delete()
                .validateElementNotPresent(file.getName());
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"deleteFileThatHasDeleteMarker"})
    @TestCase({"EPMCMBIBPC-842"})
    public void validateDeleteEmptyFolder() {
        logout();

        loginAs(user)
                .library()
                .selectStorage(storageName)
                .createFolder(anotherFolderName)
                .selectFolder(anotherFolderName)
                .clickDeleteButton()
                .ok();
        logout();

        loginAs(admin)
                .library()
                .selectStorage(storageName)
                .showFilesVersions(true)
                .validateElementNotPresent(anotherFolderName);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"validateDeleteEmptyFolder"})
    @TestCase({"EPMCMBIBPC-844"})
    public void markToDeleteNotEmptyFolder() {
        navigationMenu()
                .library()
                .selectStorage(storageName)
                .createFolder(anotherFolderName)
                .cd(anotherFolderName)
                .uploadFile(file)
                .cd("..")
                .selectFolder(anotherFolderName)
                .clickDeleteButton()
                .ok()
                .validateElementNotPresent(anotherFolderName)
                .showFilesVersions(true)
                .cd(anotherFolderName)
                .validateElementIsPresent(file.getName());
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"markToDeleteNotEmptyFolder"})
    @TestCase({"EPMCMBIBPC-845"})
    public void validateDeleteNotEmptyFolder() {
        navigationMenu()
                .library()
                .selectStorage(storageName)
                .createFolder(deletionFolderName)
                .cd(deletionFolderName)
                .uploadFile(file)
                .cd("..")
                .showFilesVersions(true)
                .selectFolder(deletionFolderName)
                .deleteFromBucket()
                .validateElementNotPresent(deletionFolderName);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"validateDeleteNotEmptyFolder"})
    @TestCase({"EPMCMBIBPC-854"})
    public void readPermissionTestForBucketWithVersions() {
        createVersionedStorage(readPermitsStorageName)
                .selectStorage(readPermitsStorageName)
                .clickEditStorageButton()
                .clickOnPermissionsTab()
                .addNewUser(user.login)
                .closeAll();
        givePermissions(user,
                BucketPermission.deny(READ, readPermitsStorageName),
                BucketPermission.deny(WRITE, readPermitsStorageName),
                BucketPermission.deny(EXECUTE, readPermitsStorageName)
        );
        logout();

        loginAs(user)
                .library()
                .validateStorageIsNotPresent(readPermitsStorageName);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"readPermissionTestForBucketWithVersions"})
    @TestCase({"EPMCMBIBPC-855"})
    public void editPermissionTestForBucketWithVersions() {
        logout();

        loginAs(admin);
        createVersionedStorage(editPermitsStorageName)
                .selectStorage(editPermitsStorageName)
                .createFolder(editingFolderName)
                .clickEditStorageButton()
                .clickOnPermissionsTab()
                .addNewUser(user.login)
                .closeAll();
        givePermissions(user,
                BucketPermission.allow(READ, editPermitsStorageName),
                BucketPermission.deny(WRITE, editPermitsStorageName),
                BucketPermission.deny(EXECUTE, editPermitsStorageName)
        );
        logout();

        loginAs(user)
                .library()
                .validateStorage(editPermitsStorageName)
                .selectStorage(editPermitsStorageName)
                .ensure(UPLOAD, not(visible))
                .selectFolder(editingFolderName)
                .ensureNotVisible(EDIT, DELETE);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(priority = 10)
    @TestCase({"EPMCMBIBPC-1502"})
    public void deletingBucketAfterDisablingOfVersioning() {
        final File file = Utils.createTempFile();

        logout();
        loginAs(admin);
        createVersionedStorage(storage1502)
                .selectStorage(storage1502)
                .uploadFile(file)
                .selectElementsUsingCheckboxes(file.getName())
                .removeAllSelected()
                .clickEditStorageButton()
                .sleep(1, SECONDS)
                .setVersions(false)
                .ok()
                .selectStorage(storage1502)
                .clickEditStorageButton()
                .clickDeleteStorageButton()
                .clickDelete()
                .validateStorageIsNotPresent(storage1502);
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(priority = 10)
    @TestCase({"EPMCMBIBPC-1540"})
    public void deleteOneOfSiblingsFiles() {
        final File file = Utils.createTempFileWithName("file_name");
        final File fileWithTheSameName = Utils.createTempFileWithName("file_name.csv");

        logout();
        loginAs(admin);
        createVersionedStorage(storage1540)
                .selectStorage(storage1540)
                .showFilesVersions(false)
                .uploadFile(file)
                .sleep(1, SECONDS)
                .uploadFile(fileWithTheSameName)
                .selectFile(file.getName())
                .delete()
                .sleep(2, SECONDS)
                .showFilesVersions(true)
                .selectFile(file.getName())
                .sleep(2, SECONDS)
                .delete()
                .validateElementIsPresent(fileWithTheSameName.getName());
    }
}
