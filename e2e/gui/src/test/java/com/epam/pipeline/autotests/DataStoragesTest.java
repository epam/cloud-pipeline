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
package com.epam.pipeline.autotests;

import com.epam.pipeline.autotests.ao.PipelinesLibraryAO;
import com.epam.pipeline.autotests.ao.StorageContentAO;
import com.epam.pipeline.autotests.mixins.Navigation;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.TestCase;
import com.epam.pipeline.autotests.utils.Utils;
import com.epam.pipeline.autotests.utils.listener.Cloud;
import com.epam.pipeline.autotests.utils.listener.CloudProviderOnly;
import com.epam.pipeline.autotests.utils.listener.ConditionalTestAnalyzer;
import org.apache.commons.lang3.StringUtils;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Listeners;
import org.testng.annotations.Test;

import java.io.File;
import java.nio.file.Paths;
import java.util.List;

import static com.codeborne.selenide.Condition.*;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selenide.$;
import static com.epam.pipeline.autotests.ao.Primitive.*;
import static com.epam.pipeline.autotests.ao.StorageContentAO.folderWithName;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.button;
import static com.epam.pipeline.autotests.utils.Utils.refresh;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.SECONDS;

@Listeners(value = ConditionalTestAnalyzer.class)
public class DataStoragesTest extends AbstractBfxPipelineTest implements Navigation {

    private static final String STORAGE_PREFIX = StringUtils.isBlank(C.STORAGE_NAME_PREFIX) ? "" : C.STORAGE_NAME_PREFIX;
    private String storage = "epmcmbi-test-storage-" + Utils.randomSuffix();
    private final String storageDescription = "epmcmbi test storage description " + Utils.randomSuffix();
    private final String deletableStorage = "epmcmbi-test-deletable-storage-" + Utils.randomSuffix();
    private final String existingAlias = "epmcmbi-test-existing-alias-" + Utils.randomSuffix();
    private final String cancelAlias = "epmcmbi-test-cancel-alias-" + Utils.randomSuffix();
    private final String editableStorage = "epmcmbi-test-editable-storage-" + Utils.randomSuffix();
    private final String tempAlias = "epmcmbi-test-temp-alias-" + Utils.randomSuffix();

    private final String refreshingTestStorage = "refreshing-test-storage-" + Utils.randomSuffix();
    private final String folderDeletionStorage = "epmcmbi-test-del-folder-" + Utils.randomSuffix();
    // an existing storage deleteFolder uses instead of a new one of its own (setFolderDeletionStorage)
    private String existingFolderDeletionStorage;
    private String presetStorage = "preset-test-storage" + Utils.randomSuffix();

    private final String folder = "epmcmbi-test-folder-" + Utils.randomSuffix();
    private final String folderTempName = "epmcmbi-test-folder-temp-name-" + Utils.randomSuffix();
    private final String subfolder = "epmcmbi-test-subfolder-" + Utils.randomSuffix();
    private final String fileInFolder = format("epmcmbi-test-file-in-folder-%d.file", Utils.randomSuffix());
    private final String presetSubfolder1 = "subfolder-1-" + Utils.randomSuffix();
    private final String presetSubfolder2 = "subfolder-2-" + Utils.randomSuffix();
    private final String fileTempName = format("epmcmbi-file-temp-name-%d.file", Utils.randomSuffix());
    private final String prefixStoragePath = format("%s://", C.STORAGE_PREFIX);
    private File file;
    private File presetFile1;
    private File presetFile2;

    @BeforeClass
    public void createPresetStorage() {
        file = Utils.createTempFile();
        presetFile1 = Utils.createTempFile("1");
        presetFile2 = Utils.createTempFile("2");
        navigateToLibrary()
            .createStorage(presetStorage)
            .selectStorage(presetStorage)
            .createFolder(folder)
            .uploadFile(file)
            .cd(folder)
            .createFolder(presetSubfolder1)
            .createFolder(presetSubfolder2)
            .uploadFile(presetFile1)
            .uploadFile(presetFile2);
    }

    @AfterClass(alwaysRun = true)
    public void removeStorages() {
        reloadPageAndWait();
        clickCanceButtonlIfItIsDisplayed();

        Utils.removeStorages(this, storage, deletableStorage, existingAlias, editableStorage, tempAlias,
                refreshingTestStorage, folderDeletionStorage, presetStorage);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-475"})
    public void clickOnRefreshButton() {
        final String folder = "tempFolder";

        navigateToLibrary()
            .createStorage(refreshingTestStorage)
            .selectStorage(refreshingTestStorage)
            .inAnotherTab(library -> library.sleep(2, SECONDS).createFolder(folder).sleep(3, SECONDS))
            .ensure(folderWithName(folder), not(exist).because(format(
                "Folder with name %s is not supposed to appear until the page will be refreshed.", folder)
            ))
            .sleep(3, SECONDS)
            .clickRefreshButton()
            .sleep(1, SECONDS)
            .ensure(folderWithName(folder), visible.because(format(
                "Folder with name %s should appear after the page has been refreshed.", folder)
            ))
            .validateElementIsPresent(folder)
            .selectFolder(folder)
            .delete();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-448"})
    public void createDataStorageAndValidate() {
        navigateToLibrary()
            .createNewObjectStorage(storage, storageDescription)
            .validateStorageInTree(storage)
            .validateStoragePictogram(storage)
            .selectStorage(storage)
            .createFolder(folder)
            .validateHeader(storage)
            .ensureVisible(REFRESH, EDIT_STORAGE, UPLOAD, CREATE, SELECT_ALL)
            .validateDescription(storageDescription)
            .validateStoragePath()
            .ensure(STORAGEPATH, text(format("%s%s%s", prefixStoragePath, STORAGE_PREFIX, storage)))
            .validateListOfFoldersIsDisplayed();
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-491"})
    public void createDataStorageWithNameThatAlreadyExists() {
        navigateToLibrary()
            .createStorage(storage)
            .messageShouldAppear(format("'%s' already exist", storage));
        clickCanceButtonlIfItIsDisplayed();
        refresh();
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-1017"})
    public void clickCrossButtonInDataStorageDeletionDialog() {
        final StorageContentAO storageContent = navigateToLibrary()
            .selectStorage(storage);
        final List<String> treeBefore = new PipelinesLibraryAO().treeItemTitles();
        storageContent
            .clickEditStorageButton()
            .clickDeleteStorageButton()
            .clickCrossButton()
            // the edit dialog's button reads CANCEL, not the "Cancel" of the generic PopupAO.cancel(): its own id
            .clickCancel()
            .validateStorage(storage)
            .validateTreeItemTitlesAre(treeBefore);
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-492"})
    public void createFolderInDataStorageWithNameThatAlreadyExists() {
        navigateToLibrary()
            .selectStorage(storage)
            .createFolder(folder)
            .messageShouldAppear(format("Storage path '%s/' for bucket '%s' already exists.", folder,
                    format("%s%s", STORAGE_PREFIX, storage)));

        refresh();
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-454"})
    public void createSubfolderInDataStorage() {
        navigateToLibrary()
            .selectStorage(storage)
            .cd(folder)
            .createFolder(subfolder)
            .validateElementIsPresent(subfolder);
    }

    @Test(dependsOnMethods = {"createSubfolderInDataStorage"})
    @TestCase(value = {"EPMCMBIBPC-455"})
    public void navigateToSubfolderAndBackToTheRoot() {
        navigateToLibrary()
            .selectStorage(storage)
            .cd(folder)
            .validateElementIsPresent(subfolder)
            .cd(subfolder)
            .validateCurrentFolderIsEmpty()
            .cd("..")
            .validateElementIsPresent(subfolder)
            .cd("..")
            .validateElementIsPresent(folder);
    }

    @Test(dependsOnMethods = {"createSubfolderInDataStorage"})
    @TestCase(value = {"EPMCMBIBPC-469"})
    public void navigateToFolderUsingAddressRow() {
        navigateToLibrary()
            .selectStorage(storage)
            .navigateUsingAddressBar(folder)
            .validateElementIsPresent(subfolder);
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-456"})
    public void uploadFile() {
        final File uploadedFile = Utils.createTempFile();

        navigateToLibrary()
            .selectStorage(storage)
            .uploadFileAndValidateUploadingPopup(uploadedFile)
            .validateElementIsPresent(uploadedFile.getName())
            .selectFile(uploadedFile.getName())
            .delete();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-457"})
    public void downloadFileAndValidate() {
        final File destinationFile = Paths.get(C.DOWNLOAD_FOLDER).resolve(file.getName()).toFile();
        destinationFile.deleteOnExit();

        final int expectedFileSize =
            navigateToLibrary()
                .selectStorage(presetStorage)
                .selectFile(file.getName())
                .download()
                .size();

        assertFileSize(destinationFile, expectedFileSize);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-458"})
    public void editFolderName() {
        navigateToLibrary()
            .selectStorage(presetStorage)
            .selectFolder(folder)
            .renameTo(folderTempName);

        navigateToLibrary()
            .selectStorage(presetStorage)
            .validateElementIsPresent(folderTempName)
            .selectFolder(folderTempName)
            .renameTo(folder);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-468"})
    public void editFileName() {
        navigateToLibrary()
            .selectStorage(presetStorage)
            .selectFile(file.getName())
            .renameTo(fileTempName);

        navigateToLibrary()
            .selectStorage(presetStorage)
            .validateElementIsPresent(fileTempName)
            .selectFile(fileTempName)
            .renameTo(file.getName());
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-459"})
    public void deleteFolder() {
        final String folderToDelete = "folder-to-delete-" + Utils.randomSuffix();
        final String deletionStorage;
        // in an existing storage, which has content of its own, the folder is made in a folder that is empty again
        // once it is deleted
        final String parent;
        if (existingFolderDeletionStorage == null) {
            deletionStorage = folderDeletionStorage;
            parent = null;
            navigateToLibrary().createStorage(deletionStorage);
        } else {
            deletionStorage = existingFolderDeletionStorage;
            parent = "folder-deletion-" + Utils.randomSuffix();
        }
        StorageContentAO content = navigateToLibrary().selectStorage(deletionStorage);
        if (parent != null) {
            content = content.createFolder(parent).cd(parent);
        }
        content.createFolder(folderToDelete)
            .validateElementIsPresent(folderToDelete);

        content = navigateToLibrary().selectStorage(deletionStorage);
        if (parent != null) {
            content = content.cd(parent);
        }
        content.selectFolder(folderToDelete)
            .delete()
            .validateElementNotPresent(folderToDelete)
            .validateCurrentFolderIsEmpty();
    }

    @Test(dependsOnMethods = "createSubfolderInDataStorage")
    @TestCase(value = {"EPMCMBIBPC-460"})
    public void deleteFolderWithContent() {
        navigateToLibrary()
            .selectStorage(storage)
            .cd(folder)
            .createFileWithContent(fileInFolder, fileInFolder)
            .validateElementIsPresent(fileInFolder)
            .validateElementIsPresent(subfolder);

        navigateToLibrary()
            .selectStorage(storage)
            .selectFolder(folder)
            .delete()
            .validateElementNotPresent(folder)
            .validateCurrentFolderIsEmpty()
            .createFolder(folder)
            .cd(folder)
            .createFolder(subfolder);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-461"})
    public void deleteSeveralFolders() {
        final String newFolder1 = "new-folder-1-" + Utils.randomSuffix();
        final String newFolder2 = "new-folder-2-" + Utils.randomSuffix();

        navigateToLibrary()
            .selectStorage(presetStorage)
            .createFolder(newFolder1)
            .createFolder(newFolder2)
            .selectElementsUsingCheckboxes(newFolder1, newFolder2)
            .removeAllSelected()
            .sleep(30, SECONDS)
            .validateElementNotPresent(newFolder1)
            .validateElementNotPresent(newFolder2);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-462"})
    public void deleteSeveralFiles() {
        final File newFile1 = Utils.createTempFile("1");
        final File newFile2 = Utils.createTempFile("2");

        navigateToLibrary()
            .selectStorage(presetStorage)
            .sleep(6, SECONDS)
            .uploadFile(newFile1)
            .uploadFile(newFile2)
            .selectElementsUsingCheckboxes(newFile1.getName(), newFile2.getName())
            .removeAllSelected()
            .validateElementNotPresent(newFile1.getName())
            .validateElementNotPresent(newFile2.getName());
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-467"})
    public void validateSelectPageButton() {
        navigateToLibrary()
            .selectStorage(presetStorage)
            .cd(folder)
            .selectPage()
            .elementsShouldBeSelected(presetSubfolder1, presetSubfolder2, presetFile1.getName(),
                    presetFile2.getName())
            // the four items and the ".." row, which has no checkbox
            .shouldContainNumberOfElements(5)
            .ensureVisible(SELECTION_ACTIONS)
            .openSelectionActions()
            .ensureVisible(REMOVE_ALL, CLEAR_SELECTION)
            // the page keeps the Select page button, disabled while the whole page is selected
            .ensure(SELECT_ALL, disabled);
    }

    @Test(dependsOnMethods = "validateSelectPageButton")
    @TestCase(value = {"EPMCMBIBPC-464"})
    public void clearSelection() {
        navigateToLibrary()
            .selectStorage(presetStorage)
            .cd(folder)
            .selectPage()
            .clearSelection()
            .validateNoElementsAreSelected()
            .ensure(SELECT_ALL, visible)
            .ensureNotVisible(SELECTION_ACTIONS, REMOVE_ALL, CLEAR_SELECTION);
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-470"})
    public void validateEditForm() {
        navigateToLibrary()
            .selectStorage(storage)
            .clickEditStorageButton()
            .validateEditFormElements()
            .clickCancel();
    }

    @Test(dependsOnMethods = {"validateEditForm"})
    @TestCase(value = {"EPMCMBIBPC-471"})
    public void createStorageAndChangeAlias() {
        navigateToLibrary()
            .createStorage(editableStorage)
            .selectStorage(editableStorage)
            .clickEditStorageButton()
            .setAlias(tempAlias)
            .clickSaveButton()
            .validateStorageInTree(tempAlias);
        new StorageContentAO()
            .validateHeader(tempAlias);
        navigateToLibrary()
            .selectStorage(tempAlias)
            .clickEditStorageButton()
            .setAlias(editableStorage)
            .clickSaveButton();
    }

    @Test(dependsOnMethods = {"createStorageAndChangeAlias"})
    @TestCase(value = {"EPMCMBIBPC-472"})
    public void changeDescriptionAndValidate() {
        navigateToLibrary()
            .selectStorage(editableStorage)
            .clickEditStorageButton()
            .setDescription("new description")
            .clickSaveButton()
            .selectStorage(editableStorage)
            .validateDescription("new description");
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"changeDescriptionAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-474"})
    public void changeLtsDurationAndValidate() {
        navigateToLibrary()
            .selectStorage(editableStorage)
            .clickEditStorageButton()
            .setDurations("", "5")
            .clickSaveButton()
            .selectStorage(editableStorage)
            .validateLtsDuration("5");
    }

    @CloudProviderOnly(values = {Cloud.AWS, Cloud.GCP})
    @Test(dependsOnMethods = {"changeLtsDurationAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-473"})
    public void changeStsDurationAndValidate() {
        navigateToLibrary()
            .selectStorage(editableStorage)
            .clickEditStorageButton()
            .setDurations("3", "6")
            .clickSaveButton()
            .selectStorage(editableStorage)
            .validateStsDuration("3")
            .validateLtsDuration("6");
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-476"})
    public void createAndUnregisterBucket() {
        navigateToLibrary()
            .createStorage(deletableStorage)
            .selectStorage(deletableStorage)
            .clickEditStorageButton()
            .clickDeleteStorageButton()
            .clickUnregister()
            .validateStorageIsNotPresent(deletableStorage);
    }

    @Test(dependsOnMethods = {"validateCancelButtonForCreateExistingBucketPopUp"})
    @TestCase(value = {"EPMCMBIBPC-477"})
    public void addExistingBucket() {
        navigateToLibrary()
            .clickOnCreateExistingStorageButton()
            .setPath(format("%s%s", STORAGE_PREFIX, deletableStorage))
            .setAlias(existingAlias)
            .clickCreateButton()
            .validateStorageInTree(existingAlias)
            .selectStorage(existingAlias)
            .validateHeader(existingAlias)
            .ensure(STORAGEPATH, text(format("%s%s%s", prefixStoragePath, STORAGE_PREFIX, deletableStorage)))
            .validateCurrentFolderIsEmpty();
    }

    @Test(dependsOnMethods = {"addExistingBucket"})
    @TestCase(value = {"EPMCMBIBPC-478"})
    public void tryToCreateDeletedBucket() {
        navigateToLibrary()
            .selectStorage(existingAlias)
            .clickEditStorageButton()
            .clickDeleteStorageButton()
            .clickDelete()
            .validateStorageIsNotPresent(existingAlias)
            .sleep(30, SECONDS);

        navigateToLibrary()
            .clickOnCreateExistingStorageButton()
            .setPath(format("%s%s", STORAGE_PREFIX, deletableStorage))
            .setAlias(deletableStorage)
            .clickCreateAndCancel()
            .messageShouldAppear(format("Error: data storage with name: '%s' or path: '%s' was not found.",
                    deletableStorage, format("%s%s", STORAGE_PREFIX, deletableStorage)))
            .validateStorageIsNotPresent(deletableStorage);
    }

    @Test(dependsOnMethods = {"changeDescriptionAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-481"})
    public void validateCancelButtonForEditStorageMenu() {
        navigateToLibrary()
            .selectStorage(editableStorage)
            .clickEditStorageButton()
            .setAlias("abcdef")
            .setDescription("asdfas")
            .clickCancel()
            .selectStorage(editableStorage)
            .validateHeader(editableStorage)
            .validateDescription("new description");
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-482"})
    public void validateCancelButtonForEditFilePopUp() {
        navigateToLibrary()
            .selectStorage(presetStorage)
            .selectFile(file.getName())
            .clickEditButton()
            .typeInField("new name")
            .cancel()
            .validateElementIsPresent(file.getName());
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-483"})
    public void validateCancelButtonForEditFolderPopUp() {
        navigateToLibrary()
            .selectStorage(presetStorage)
            .selectFolder(folder)
            .clickEditButton()
            .typeInField("new name")
            .cancel()
            .validateElementIsPresent(folder);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-484"})
    public void validateCancelButtonForDeleteFolderPopUp() {
        final StorageContentAO storageContent = navigateToLibrary()
            .selectStorage(presetStorage)
            .validateElementIsPresent(folder);
        final List<String> contentBefore = storageContent.filesAndFolders();
        storageContent
            .selectFolder(folder)
            .clickDeleteButton()
            .cancel()
            .validateElementIsPresent(folder)
            .validateFilesAndFoldersAre(contentBefore);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-485"})
    public void validateCancelButtonForDeleteFilePopUp() {
        final StorageContentAO storageContent = navigateToLibrary()
            .selectStorage(presetStorage)
            .validateElementIsPresent(file.getName());
        final List<String> contentBefore = storageContent.filesAndFolders();
        storageContent
            .selectFile(file.getName())
            .clickDeleteButton()
            .cancel()
            .validateElementIsPresent(file.getName())
            .validateFilesAndFoldersAre(contentBefore);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-486"})
    public void validateCancelButtonForCreateFolderPopUp() {
        final StorageContentAO storageContent = navigateToLibrary()
            .selectStorage(presetStorage)
            .validateElementIsPresent(folder);
        final List<String> contentBefore = storageContent.filesAndFolders();
        storageContent
            .clickOnCreateFolderButton()
            .cancel()
            .validateFilesAndFoldersAre(contentBefore);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-487"})
    public void validateCancelButtonForCreateBucketPopUp() {
        final String storageName = "abcdef";
        final PipelinesLibraryAO library = navigateToLibrary();
        final List<String> treeBefore = library.treeItemTitles();
        library
            .clickOnCreateNewObjectStorageButton()
            .setPath(prefixStoragePath + storageName)
            .clickCancel()
            .validateStorageIsNotPresent(storageName)
            .validateTreeItemTitlesAre(treeBefore);
    }

    @Test(dependsOnMethods = "createAndUnregisterBucket")
    @TestCase(value = {"EPMCMBIBPC-488"})
    public void validateCancelButtonForCreateExistingBucketPopUp() {
        final PipelinesLibraryAO library = navigateToLibrary();
        final List<String> treeBefore = library.treeItemTitles();
        library
            .clickOnCreateExistingStorageButton()
            .setPath(format("%s%s%s", prefixStoragePath, STORAGE_PREFIX, deletableStorage))
            .setAlias(cancelAlias)
            .clickCancel()
            .validateStorageIsNotPresent(deletableStorage)
            .validateStorageIsNotPresent(cancelAlias)
            .validateTreeItemTitlesAre(treeBefore);
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-489"})
    public void validateCancelButtonForDeleteBucketPopUp() {
        final StorageContentAO storageContent = navigateToLibrary()
            .selectStorage(storage);
        final List<String> treeBefore = new PipelinesLibraryAO().treeItemTitles();
        storageContent
            .clickEditStorageButton()
            .clickDeleteStorageButton()
            .clickCancel()
            .clickCancel()
            .validateStorage(storage)
            .validateTreeItemTitlesAre(treeBefore);
    }

    @Test(dependsOnMethods = {"createDataStorageAndValidate"})
    @TestCase(value = {"EPMCMBIBPC-490"})
    public void validateCancelDeletingSeveralFolders() {
        final String folder1 = "folder1";
        final String folder2 = "folder2";
        final StorageContentAO storageContent = navigateToLibrary()
            .selectStorage(storage)
            .createFolder(folder1)
            .createFolder(folder2)
            .validateElementIsPresent(folder1)
            .validateElementIsPresent(folder2);
        final List<String> contentBefore = storageContent.filesAndFolders();
        storageContent
            .selectElementsUsingCheckboxes(folder1, folder2)
            .clickOnRemoveAllSelectedButton()
            .clickCancelInRemoveAllSelectedDialog()
            .validateFilesAndFoldersAre(contentBefore)
            .removeAllSelectedElements();
    }

    private void assertFileSize(File file, int expectedFileSize) {
        final long actualFileSize = file.length();

        Assert.assertTrue(file.exists());
        Assert.assertEquals(actualFileSize, expectedFileSize);
    }

    private void reloadPageAndWait() {
        refresh();
        $(byClassName("pipelines-library-tree-node-folder_root")).should(appear);
    }

    private void clickCanceButtonlIfItIsDisplayed() {
        if($(button("Cancel")).isDisplayed()){
            $(button("Cancel")).click();
        }
    }

    private PipelinesLibraryAO navigateToLibrary() {
        return navigationMenu().library();
    }

    public void setStorage(String storage) {
        this.storage = storage;
    }

    public void setPresetStorage(String presetStorage) {
        this.presetStorage = presetStorage;
    }

    /**
     * Makes deleteFolder work in this existing storage instead of creating one in the Library root, which a
     * non-admin user may not be allowed to (RoleModelTest 566: no WRITE on the root folder, no Create button).
     * The storage is not removed with the class's own ones.
     */
    public void setFolderDeletionStorage(final String existingStorage) {
        this.existingFolderDeletionStorage = existingStorage;
    }
}
