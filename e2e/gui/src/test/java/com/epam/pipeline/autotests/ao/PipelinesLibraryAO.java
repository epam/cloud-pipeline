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
package com.epam.pipeline.autotests.ao;

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Driver;
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.PipelineSelectors.Combiners;
import com.epam.pipeline.autotests.utils.Utils;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.codeborne.selenide.CollectionCondition.size;
import static com.codeborne.selenide.Condition.*;
import static com.codeborne.selenide.Selectors.*;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.webdriver;
import static com.codeborne.selenide.WebDriverConditions.urlContaining;
import static com.epam.pipeline.autotests.ao.Primitive.*;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.button;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.configurationWithName;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.pipelineWithName;
import static java.lang.String.format;
import static java.time.Duration.ofMillis;
import static java.time.Duration.ofSeconds;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.openqa.selenium.By.className;
import static org.testng.Assert.assertEquals;

public class PipelinesLibraryAO implements AccessObject<PipelinesLibraryAO> {

    // The pages of the library's content list (contentListItem)
    private static final By CONTENT_NEXT_PAGE =
            byCssSelector("#pipelines-library-content ul.ant-pagination li.ant-pagination-next");
    private static final By CONTENT_FIRST_PAGE =
            byCssSelector("#pipelines-library-content ul.ant-pagination li.ant-pagination-item-1");

    private final Map<Primitive, SelenideElement> elements = initialiseElements(
            entry(CREATE, context().find(byId("create-button"))),
            entry(CREATE_PIPELINE, $(byClassName("create-pipeline-sub-menu-button"))),
            entry(CREATE_FOLDER, $(byClassName("rc-dropdown-placement-bottomRight"))
                    .find(byText("Folder"))),
            entry(CREATE_STORAGE, $(byClassName("create-storage-sub-menu"))),
            entry(CREATE_CONFIGURATION, $(byClassName("create-configuration-button"))),
            entry(ADD_EXISTING_STORAGE, $(byClassName("add-existing-storage-button"))),
            entry(CREATE_NFS_MOUNT, $(byClassName("create-new-nfs-mount"))),
            entry(ALL_PIPELINES, $(byText("All pipelines"))),
            entry(ALL_STORAGES, $(byText("All storages")))
    );

    public static final By tree = byId("pipelines-library-tree");

    /**
     * Selects any item in the tree of a library.
     *
     * Useful when you need to describe any tree item, for instance, when you need all of them, get first one
     * or get one by index.
     */
    public static final By treeItem = byXpath(".//li[contains(@class, 'pipelines-library-tree-node-folder_root')]");

    /**
     * Selects search input in tree view.
     */
    public static final By searchInput = byId("pipelines-library-search-input");

    /**
     * Selects any search result. Can be used with combiner as for instance.
     * @see com.epam.pipeline.autotests.utils.PipelineSelectors.Combiners
     */
    public static final By searchResult = byClassName("pipelines-library__search-result");

    /**
     * Selects any switcher on a page.
     * @see com.epam.pipeline.autotests.utils.PipelineSelectors.Combiners
     */
    public static final By switcher = byClassName("ant-tree-switcher");

    /**
     * Selects any draft version in tree view.
     */
    public static final By draftVersion = treeItem("draft");

    public static final By browser = byId("pipelines-library-split-pane-right");

    public static final By browserItem = byXpath(".//tr[contains(@class, 'ant-table-row')]");

    /**
     * Checks if tree item is collapsed.
     */
    public static final Condition collapsedItem = new Condition("is collapsed item") {
        @Override
        public boolean apply(Driver driver, final WebElement treeItem) {
            return $(treeItem).find(switcher).has(cssClass("ant-tree-switcher_close"));
        }
    };

    /**
     * Checks if tree item is expanded.
     */
    public static final Condition expandedItem = new Condition("is expanded item") {
        @Override
        public boolean apply(Driver driver, final WebElement treeItem) {
            return $(treeItem).find(switcher).has(cssClass("ant-tree-switcher_open"));
        }
    };

    /**
     * Checks if tree item is selected.
     */
    public static final Condition selectedItem = new Condition("be selected") {
        private final By wrapper = byClassName("ant-tree-node-content-wrapper");
        @Override
        public boolean apply(Driver driver, final WebElement treeItem) {
            return $(treeItem).find(wrapper).has(cssClass("ant-tree-node-selected"));
        }
    };

    public static By treeItem(final String name) {
        final String treeItemClass = "pipelines-library-tree-node";
        return byXpath(format(
            ".//li[contains(@class, '%s') and ./span[contains(., '%s')]]", treeItemClass, name
        ));
    }

    public static By titleOfTreeItem(final By treeItem) {
        final By titleQualifier = byClassName("pipelines-library__tree-item-title");
        return Combiners.confine(titleQualifier, treeItem, "title of a " + treeItem);
    }

    public static By searchResultOf(final By titleOfTreeItem) {
        return Combiners.confine(searchResult, titleOfTreeItem, "search result of " + titleOfTreeItem);
    }

    public static By switcherOf(final By treeItem) {
        return Combiners.confine(switcher, treeItem, "switcher of " + treeItem);
    }

    public static By treeItemInFolder(final String folderName, final String itemName) {
        return Combiners.confine(titleOfTreeItem(treeItem(itemName)), treeItem(folderName),
                format("%s in folder %s", itemName, folderName));
    }

    public static By browserItem(final String name) {
        final String browserRowClass = "ant-table-row";
        final String nameColumnClass = "browser__tree-item-name";
        return byXpath(format(
            ".//tr[contains(@class, '%s') and ./td[@class = '%s' and .//text() = '%s']]",
            browserRowClass, nameColumnClass, name
        ));
    }

    public PipelinesLibraryAO cd(String folderName) {
        $(byId("pipelines-library-tree-container")).shouldBe(visible)
                .find(titleOfTreeItem(treeItem(folderName))).shouldBe(visible).click();
        return this;
    }

    public MetadataSamplesAO metadataSamples(String metadataFolder) {
        sleep(5, SECONDS);
        final SelenideElement metadataNode = $(byId("pipelines-library-tree-container")).shouldBe(visible)
                .find(titleOfTreeItem(treeItem("Metadata"))).parent().parent();
        // selecting the Metadata node opens it as a rule, not always: EPMCMBIBPC-1413 once found it selected,
        // its content shown, and the node itself still closed - its own switcher opens it then
        if (!metadataNode.has(cssClass("ant-tree-node-content-wrapper-open"))) {
            metadataNode.find(byXpath("preceding-sibling::span[contains(@class, 'ant-tree-switcher')]"))
                    .shouldBe(visible).click();
        }
        metadataNode.should(cssClass("ant-tree-node-content-wrapper-open"));
        $(byId("pipelines-library-tree-container")).shouldBe(visible)
                .find(withText(metadataFolder)).shouldBe(visible).click();
        sleep(1, SECONDS);
        return new MetadataSamplesAO();
    }

    public PipelinesLibraryAO metadataSamples(String metadataFolder, Consumer<MetadataSamplesAO> action) {
        metadataSamples(metadataFolder);
        action.accept(new MetadataSamplesAO());
        return this;
    }

    public PipelineLibraryContentAO clickOnPipeline(String pipelineName) {
        cd(pipelineName);
        return new PipelineLibraryContentAO(pipelineName);
    }

    public LibraryFolderAO clickOnFolder(String folderName) {
        cd(folderName);
        return new LibraryFolderAO(folderName);
    }

    public PipelinesLibraryAO createStorage(String storageName) {
        return clickOnCreateStorageButton()
                .setStoragePath(storageName)
                .ok()
                .checkStorageCreation(storageName, () -> createStorage(storageName));
    }

    public CreateStoragePopupAO clickOnCreateStorageButton() {
        resetMouse().click(CREATE).click(CREATE_STORAGE);
        return new CreateStoragePopupAO();
    }

    public PipelinesLibraryAO createNfsMount(String nfsMountPath, String nfsMountName) {
        return clickOnCreateNfsMountButton()
                .setNfsMountPath(nfsMountPath)
                .setNfsMountAlias(nfsMountName)
                .ok();
    }

    public PipelinesLibraryAO createNfsMountWithDescription(String nfsMountPath,
                                                            String nfsMountName,
                                                            String nfsMountDescription) {
        return clickOnCreateNfsMountButton()
                .setNfsMountPath(nfsMountPath)
                .setNfsMountAlias(nfsMountName)
                .setNfsMountDescription(nfsMountDescription)
                .ok();
    }


    public CreateNfsMountPopupAO clickOnCreateNfsMountButton() {
        resetMouse().click(CREATE).hover(CREATE_STORAGE).click(CREATE_NFS_MOUNT);
        return new CreateNfsMountPopupAO();
    }

    public CreateStoragePopupAO clickOnCreateExistingStorageButton() {
        resetMouse().click(CREATE).hover(CREATE_STORAGE).click(ADD_EXISTING_STORAGE);
        return new CreateStoragePopupAO();
    }

    public CreateStoragePopupAO clickOnCreateNewObjectStorageButton() {
        resetMouse().click(CREATE).hover(CREATE_STORAGE).click(byClassName("create-new-storage-button"));
        return new CreateStoragePopupAO();
    }

    /**
     * Creates a storage through "+ Create" > "Storages" > "Create new object storage".
     */
    public PipelinesLibraryAO createNewObjectStorage(final String storageName) {
        return clickOnCreateNewObjectStorageButton()
                .setStoragePath(storageName)
                .ok()
                .checkStorageCreation(storageName, () -> createNewObjectStorage(storageName));
    }

    /**
     * Creates a storage with a description through "+ Create" > "Storages" > "Create new object storage".
     */
    public PipelinesLibraryAO createNewObjectStorage(final String storageName, final String description) {
        return clickOnCreateNewObjectStorageButton()
                .setStoragePath(storageName)
                .setDescription(description)
                .ok()
                .checkStorageCreation(storageName, () -> createNewObjectStorage(storageName, description));
    }

    public PipelinesLibraryAO clickRoot() {
        clickOnPipeline("Library");
        return this;
    }

    public PipelinesLibraryAO removeStorage(String storageName) {
        selectStorage(storageName);
        $(byId("edit-storage-button")).shouldBe(visible).click();
        sleep(1, SECONDS);
        $(byId("edit-storage-dialog-delete-button")).shouldBe(visible).click();
        sleep(1, SECONDS);
        $(byId("edit-storage-delete-dialog-delete-button")).shouldBe(enabled, ofMillis(C.DEFAULT_TIMEOUT));
        $(byId("edit-storage-delete-dialog-delete-button")).shouldBe(visible).click();
        $(byClassName("ant-modal-content")).shouldNotBe(visible);
        return this;
    }

    public StorageContentAO selectStorage(String storageName) {
        cd(storageName);
        return new StorageContentAO();
    }

    public PipelinesLibraryAO validateStorage(String storageName) {
        return ensure(byText(storageName), visible);
    }

    /**
     * Checks that the library tree shows a storage whose name is exactly {@code storageName}.
     */
    public PipelinesLibraryAO validateStorageInTree(final String storageName) {
        $(byId("pipelines-library-tree-container")).shouldBe(visible)
                .find(titleOfTreeItem(treeItem(storageName))).shouldBe(visible)
                .find(byClassName("name")).shouldHave(exactTextCaseSensitive(storageName));
        return this;
    }

    public PipelinesLibraryAO validateStorageIsNotPresent(String storageName) {
        return sleep(2, SECONDS)
                .ensure(byText(storageName), not(visible));
    }

    public List<String> treeItemTitles() {
        sleep(2, SECONDS);
        return $(tree).shouldBe(visible)
                .findAll(byClassName("pipelines-library__tree-item-title")).texts();
    }

    public PipelinesLibraryAO validateTreeItemTitlesAre(final List<String> expected) {
        assertEquals(treeItemTitles(), expected, "The library tree has changed.");
        return this;
    }

    public PipelinesLibraryAO validatePipeline(String pipelineName) {
        return ensure(byText(pipelineName), visible);
    }

    public PipelinesLibraryAO validatePipelineIsNotPresent(final String pipelineName) {
        return ensure(byText(pipelineName), not(visible));
    }

    /**
     * Checks that the "Library" branch of the tree shows {@code pipelineName} and none of {@code otherPipelines}.
     * The pipelines the platform itself shares with the user stay in the tree as well (a shared deployment has
     * some, e.g. a pipeline in the Library root that every ROLE_USER reads), so the tree's pipelines are not counted.
     */
    public PipelinesLibraryAO validateOnlyPipelineInTree(final String pipelineName, final String... otherPipelines) {
        // "All pipelines" repeats every pipeline, so only the "Library" branch of the tree is checked
        final SelenideElement library = $(byId("pipelines-library-tree-container")).shouldBe(visible)
                .find(treeItem).shouldBe(visible);
        library.find(pipelineWithName(pipelineName)).shouldBe(visible);
        for (final String other : otherPipelines) {
            library.find(pipelineWithName(other)).shouldNot(exist);
        }
        return this;
    }

    public PipelinesLibraryAO validatePipelineInTreeAndList(final String pipelineName) {
        $(byId("pipelines-library-tree-container")).find(pipelineWithName(pipelineName)).shouldBe(visible);
        contentListItem(pipelineName);
        return this;
    }

    public PipelinesLibraryAO validatePipelineInFolder(final String folderName, final String pipelineName) {
        $(byId("pipelines-library-tree-container")).find(treeItemInFolder(folderName, pipelineName))
                .shouldBe(visible);
        contentListItem(pipelineName);
        return this;
    }

    public PipelinesLibraryAO validateFolderInTreeAndList(final String folderName) {
        $(byId("pipelines-library-tree-container")).find(titleOfTreeItem(treeItem(folderName))).shouldBe(visible);
        contentListItem(folderName);
        return this;
    }

    /**
     * The item of the library's content list with the name, on whichever page of the list it is. The list shows 40
     * items a page (the antd table pagination of the library root and of a folder, Browser.js and Folder.js), so on a
     * library with more items a new one can be on any page. The pages are of the items the GUI has loaded, so a page
     * shows at once. The pages are looked through until the item is shown, from the first page again after the last,
     * as a new item is listed only once the list has reloaded; it fails as before when the item does not appear within
     * the default timeout.
     */
    private SelenideElement contentListItem(final String name) {
        final SelenideElement item = $(byId("pipelines-library-content")).find(objectInList(name));
        final long deadline = System.currentTimeMillis() + C.DEFAULT_TIMEOUT;
        while (!item.is(visible) && System.currentTimeMillis() < deadline) {
            final SelenideElement next = $(CONTENT_NEXT_PAGE);
            if (next.exists() && !next.has(cssClass("ant-pagination-disabled"))) {
                next.click();
                continue;
            }
            if ($(CONTENT_FIRST_PAGE).exists()) {
                $(CONTENT_FIRST_PAGE).click();
            }
            sleep(1, SECONDS);
        }
        return item.shouldBe(visible);
    }

    private static By objectInList(final String name) {
        return byXpath(format(
                ".//span[contains(concat(' ', @class, ' '), ' object-name ') and text() = '%s']", name
        ));
    }

    public DocumentTabAO clickOnDraftVersion(final String pipelineName) {
        cd(pipelineName);
        return new PipelineLibraryContentAO(pipelineName).draft();
    }

    public PipelinesLibraryAO expandAllFolders() {
        final String closedFolder =
                "[class^=pipelines-library-tree-node-folder] > .ant-tree-switcher.ant-tree-switcher_close";

        while ($(closedFolder).isDisplayed()) {
            $(closedFolder).click();
        }
        return this;
    }

    public PipelinesLibraryAO collapseItem(String item) {
        $(byText(item)).closest("li")
                .find(byCssSelector(".ant-tree-switcher.ant-tree-switcher_open")).shouldBe(visible).click();
        return this;
    }

    public PipelinesLibraryAO removeFolder(String folderName) {
        cd(folderName)
                .resetMouse()
                .click(byId("edit-folder-menu-button"))
                .click(byText("Delete"))
                .click(button("OK"));
        return this;
    }

    public PipelinesLibraryAO removeNotEmptyFolder(String folderName) {
        cd(folderName)
                .resetMouse()
                .click(byId("edit-folder-menu-button"))
                .click(byText("Delete"))
                .click(byText("Delete sub-items"))
                .click(button("OK"));
        return this;
    }

    private List<String> allPipelinesStoragesList() {
        return context().findAll(className("object-name")).texts();
    }

    public PipelinesLibraryAO ensurePipelineOrStorageIsPresentInTable(String name) {
        $(byXpath(format(".//span[@class='object-name browser__object-name-bold'][.='%s']", name))).shouldBe(visible);
         return this;
    }

    public PipelinesLibraryAO ensurePipelineOrStorageIsNotPresentInTable(String name) {
        $(byXpath(format(".//span[@class='object-name browser__object-name-bold'][.='%s']", name))).shouldNotBe(visible);
        return this;
    }

    public PipelineLibraryContentAO openPipelineFromTable(String name) {
        $(byXpath(format(".//span[@class='object-name browser__object-name-bold'][.='%s']", name)))
                .shouldBe(visible).click();
        return new PipelineLibraryContentAO(name);
    }

    /**
     * Clicks the RUN button of the pipeline row in the objects list. The first button of the row is the issues one.
     */
    public PipelineRunFormAO runPipelineFromTable(String name) {
        contentListItem(name)
                .closest("tr").find(byCssSelector("button[id$='-launch-button']")).shouldBe(visible).click();
        return new PipelineRunFormAO();
    }

    /**
     * Opens a storage from the "All storages" list. A click on the list can be lost: the list stays on the screen
     * and the storage page never opens (seen in TC-DATASTORAGES-2). The storage page has the URL
     * {@code /storage/<id>}, so the storage is clicked again until it is shown, up to 3 times
     * (Utils.clickUntilShown).
     */
    public StorageContentAO openStorageFromTable(String name) {
        // the table of All storages shows one page of them: a storage of a deployment with many storages can be on
        // another one, so the name goes to its search field first (Browser.js filters the list as it is typed)
        final SelenideElement search = $(byAttribute("placeholder", "Search storages"));
        if (search.is(visible)) {
            search.setValue(name);
        }
        Utils.clickUntilShown(
                $(byXpath(format(".//span[@class='object-name browser__object-name-bold'][.='%s']", name))),
                () -> webdriver().shouldHave(urlContaining("/storage/"), ofSeconds(10)), 3);
        return new StorageContentAO();
    }

    /**
     * Opens the "All storages" page with its item of the library tree.
     */
    public AllStoragesAO allStorages() {
        click(ALL_STORAGES);
        return new AllStoragesAO();
    }

    /**
     * Opens the "All pipelines" page with its item of the library tree.
     */
    public PipelinesLibraryAO allPipelines() {
        click(ALL_PIPELINES);
        // "Search <the deployment's word for pipeline>s" (Browser.js)
        $(byXpath(".//*[@id='pipelines-library-split-pane-right']//input[starts-with(@placeholder, 'Search ')]"))
                .shouldBe(visible);
        return this;
    }

    public PipelinesLibraryAO validateStoragePictogram(final String storage) {
        $(treeItem(storage)).$(byClassName("ant-tree-switcher")).shouldHave(cssClass("ant-tree-switcher-noop"));
        return this;
    }

    public PipelinesLibraryAO assertNoPipelinesAreDisplayed() {
        $$("[class^=pipelines-library-tree-node-pipeline]").shouldHave(size(0));
        return this;
    }

    public PipelinesLibraryAO createFolder(String folderName) {
        resetMouse().click(CREATE).click(CREATE_FOLDER);
        Utils.getPopupByTitle("Create folder")
                .find(byId("name")).shouldBe(visible).setValue(folderName);
        $(byId("folder-edit-form-ok-button")).shouldBe(visible).click();
        return this;
    }

    public PipelinesLibraryAO createPipeline(Template template, String pipelineName) {
        return template.createPipeline(pipelineName).validatePopupClosed();
    }

    public PipelinesLibraryAO createPipeline(String pipelineName) {
        return Template.DEFAULT.createPipeline(pipelineName).validatePopupClosed();
    }

    public PipelinesLibraryAO removePipeline(String pipelineName) {
        sleep(5, SECONDS);
        clickOnPipeline(pipelineName)
                .delete();
        return this;
    }

    public PipelinesLibraryAO removePipelineIfExists(final String pipelineName) {
        return sleep(5, TimeUnit.SECONDS)
                .performIf(pipelineWithName(pipelineName), visible,
                        library -> library.removePipeline(pipelineName)
                );
    }

    public CreatePipelinePopupAO clickCreatePipelineButton() {
        sleep(2, SECONDS);
        click(CREATE).hover(CREATE_PIPELINE).click(CREATE_PIPELINE);
        return new CreatePipelinePopupAO();
    }

    public CreatePipelinePopupAO clickCreatePipelineFromTemplate(Template template) {
        template.clickOnTemplate();

        return new CreatePipelinePopupAO();
    }

    public PipelinesLibraryAO validatePopupClosed() {
        $(byClassName("ant-modal-content")).shouldNotBe(visible);
        return this;
    }

    public PipelinesLibraryAO validateIsLoading() {
        $(byText("Checking repository existence...")).should(appear);
        $(withText("Creating pipeline")).should(appear);
        return this;
    }

    public PipelinesLibraryAO createConfiguration(final String configurationName) {
        return createConfiguration(configuration -> configuration.setName(configurationName).ok());
    }

    public PipelinesLibraryAO createConfiguration(final Consumer<DetachedConfigurationCreationPopup> configuration) {
        resetMouse().click(CREATE).click(CREATE_CONFIGURATION);
        configuration.accept(new DetachedConfigurationCreationPopup(new Configuration()));
        return this;
    }

    private Configuration selectConfiguration(final String configurationName) {
        Utils.markPageRequests();
        context().find(configurationWithName(configurationName)).shouldBe(visible).click();
        // the form is drawn before the configuration has loaded, and is set again once it has
        Utils.waitForPageRequestsToEnd();
        return new Configuration();
    }

    public <DESTINATION extends AccessObject<DESTINATION>> DESTINATION configuration(
            final String configurationName,
            final Function<Configuration, DESTINATION> configuration
    ) {
        return configuration.apply(selectConfiguration(configurationName));
    }

    public PipelinesLibraryAO configurationWithin(
            final String configurationName,
            final Consumer<Configuration> configuration
    ) {
        configuration.accept(selectConfiguration(configurationName));
        clickRoot();
        return this;
    }

    public PipelinesLibraryAO removeConfiguration(final String configurationName) {
        return configuration(configurationName, Configuration::delete);
    }

    public PipelinesLibraryAO removeConfigurationIfExists(final String configurationName) {
        return sleep(3, SECONDS)
                .performIf(configurationWithName(configurationName), visible,
                        library -> library.removeConfiguration(configurationName)
                );
    }

    public PipelinesLibraryAO removeFolderIfExists(final String folderName) {
        return sleep(5, SECONDS)
                .performIf(treeItem(folderName), visible, page -> page.removeFolder(folderName));
    }

    public PipelinesLibraryAO removeStorageIfExists(final String storageName) {
        return sleep(5, SECONDS)
                .performIf(treeItem(storageName), visible, page -> page.removeStorage(storageName));
    }

    /**
     * Checks for the platform's known "The specified bucket does not exist" / S3 404 creation failure: the
     * creation answers as a success with that message in its {@code actionStatus}, so the dialog closes and the
     * page shows it as a warning dialog of its own, with no storage in the tree
     * (client/src/components/pipelines/browser/Folder.js, createStorage). Left unanswered, that dialog covers
     * the page for every test that follows, so this dismisses it, takes a screenshot and repeats the creation
     * through {@code retry}, which must use the same menu item and the same field values as the attempt being
     * checked.
     */
    public PipelinesLibraryAO checkStorageCreation(final String storageName, final Runnable retry) {
        if ($(byId("pipelines-library-tree-container")).shouldBe(visible)
                .find(titleOfTreeItem(treeItem(storageName))).is(not(exist))
                && $(withText("The specified bucket does not exist")).exists()
                && $(withText("Service: Amazon S3; Status Code: 404")).exists()) {
            screenshot("AmazonS3_404");
            $(byClassName("ant-confirm-btns")).find(byText("OK")).shouldBe(enabled).click();
            retry.run();
        }
        return this;
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return elements;
    }
}
