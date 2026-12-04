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

import com.codeborne.selenide.Condition;
import com.epam.pipeline.autotests.ao.Configuration;
import com.epam.pipeline.autotests.ao.DocumentTabAO;
import com.epam.pipeline.autotests.ao.GlobalSearchAO;
import com.epam.pipeline.autotests.ao.LibraryFolderAO;
import com.epam.pipeline.autotests.ao.LogAO;
import com.epam.pipeline.autotests.ao.LogAO.Status;
import com.epam.pipeline.autotests.ao.NavigationHomeAO;
import com.epam.pipeline.autotests.ao.NavigationMenuAO;
import com.epam.pipeline.autotests.ao.PipelineCodeTabAO;
import com.epam.pipeline.autotests.ao.PipelineLibraryContentAO;
import com.epam.pipeline.autotests.ao.StorageContentAO;
import com.epam.pipeline.autotests.ao.ToolDescription;
import com.epam.pipeline.autotests.ao.ToolPageAO;
import com.epam.pipeline.autotests.ao.ToolTab;
import com.epam.pipeline.autotests.mixins.Navigation;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.PlatformApi;
import com.epam.pipeline.autotests.utils.TestCase;
import com.epam.pipeline.autotests.utils.Utils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static com.codeborne.selenide.Condition.empty;
import static com.codeborne.selenide.Condition.enabled;
import static com.codeborne.selenide.Condition.matchText;
import static com.codeborne.selenide.Condition.not;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.WebDriverRunner.getWebDriver;
import static com.epam.pipeline.autotests.ao.LogAO.Status.STOPPED;
import static com.epam.pipeline.autotests.ao.Primitive.*;
import static com.epam.pipeline.autotests.ao.Profile.advancedTab;
import static com.epam.pipeline.autotests.utils.C.LOGIN;
import static com.epam.pipeline.autotests.utils.Utils.ON_DEMAND;
import static com.epam.pipeline.autotests.utils.Utils.sleep;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.MINUTES;
import static java.util.concurrent.TimeUnit.SECONDS;

public class GlobalSearchTest extends AbstractSeveralPipelineRunningTest implements Navigation {

    // the type buttons are <div>s, so Selenide's "enabled" always holds; the client marks a disabled one by a class
    private static final Condition enabledType =
            Condition.and("enabled type button", visible, not(GlobalSearchAO.disable));
    // minutes: the longest a change is waited for in the search, two cycles of the search agent on a deployment where
    // one takes half an hour
    private static final int SEARCH_INDEXING_TIMEOUT = 90;
    // seconds
    private static final int SEARCH_POLL_INTERVAL = 30;
    private static final int SEARCH_PAGE_SIZE = 100;

    private final String folder = "globalSearchFolder" + Utils.randomSuffix();
    private final String pipeline = "globalSearchPipeline" + Utils.randomSuffix();
    private final String configuration = "globalSearchConf" + Utils.randomSuffix();
    private final String innerFolder1 = "globalSearchInnerFolder1" + Utils.randomSuffix();
    private final String innerFolder2 = "globalSearchInnerFolder2" + Utils.randomSuffix();
    private final String storage = "globalSearchStorage" + Utils.randomSuffix();
    private final String storageFolder = "globalSearchStorageFolder" + Utils.randomSuffix();
    private final String storageFile = "globalSearchStorageFile" + Utils.randomSuffix();
    private final String storageFileContent = "globalSearchStorageFileContent" + Utils.randomSuffix();
    private final String storageFile2 = "globalSearchStorageFile2" + Utils.randomSuffix();
    private final String storageAlias = "globalSearchStorageAlias" + Utils.randomSuffix();
    private final String toolVersion = "latest";
    private final String customConfigurationProfile = "customprofile" + Utils.randomSuffix();
    private final String customDisk = "22";
    private final String defaultInstanceType = C.DEFAULT_INSTANCE;
    private final String defaultRegistry = C.DEFAULT_REGISTRY;
    private final String defaultGroup = C.DEFAULT_GROUP;
    private final String testingTool = C.TESTING_TOOL_NAME;
    private final String toolEndpoint = testingTool.substring(testingTool.lastIndexOf("/") + 1);
    private final String defaultProfile = "default";
    private final String configurationName = "test_conf";
    private final String configurationNodeType = C.ANOTHER_INSTANCE;
    private final String configurationDisk = "24";
    private final String configVar = "config.json";
    private final String title = "testIssue" + Utils.randomSuffix();
    // the count of the ISSUES type button, in the GUI's word for an issue
    private final String oneIssue = "1 " + C.issueTerm("ISSUE");
    private final String description = "testIssueDescription";
    private String draftVersionName = "";
    private String testRunID = "";
    private String testRunID_2668 = "";

    @BeforeClass
    @TestCase(value = {"EPMCMBIBPC-2653"})
    public void prepareForSearch() {
        navigationMenu()
                .library()
                .createFolder(folder)
                .cd(folder)
                .createPipeline(pipeline)
                .createFolder(innerFolder1)
                .createConfiguration(configuration)
                .configurationWithin(configuration, configuration ->
                        configuration.expandTabs(advancedTab)
                                .setValue(DISK, customDisk)
                                .selectValue(INSTANCE_TYPE, defaultInstanceType)
                                .setValue(NAME, customConfigurationProfile)
                                .selectDockerImage(dockerImage ->
                                        dockerImage
                                                .selectRegistry(defaultRegistry)
                                                .selectGroup(defaultGroup)
                                                .selectTool(testingTool)
                                                .click(OK)
                                )
                                .ensure(byText("Estimated price per hour:"), visible)
                                .click(SAVE)
                                .ensureDisable(SAVE)
                );
        navigationMenu()
                .library()
                .cd(folder)
                .cd(innerFolder1)
                .createFolder(innerFolder2);
        navigationMenu()
                .library()
                .cd(folder)
                .createStorage(storage)
                .selectStorage(storage)
                .createFolder(storageFolder)
                .createFileWithContent(storageFile, storageFileContent);
        home().sleep(2, SECONDS);
        search()
                .ensureVisible(FOLDERS, PIPELINES, RUNS, TOOLS, DATA, ISSUES, SEARCH, QUESTION_MARK)
                .ensureAll(enabled, FOLDERS, PIPELINES, RUNS, TOOLS, DATA, ISSUES)
                .close();
        home()
                .ensure(NavigationHomeAO.panel("Active runs"), visible);
        sleep(2, SECONDS);
        search()
                .hover(QUESTION_MARK)
                .sleep(1, SECONDS)
                .messageShouldAppear("The query string supports the following special characters:")
                .close();

        // what the cases search for is in the index
        awaitFound(folder, "FOLDER");
        awaitFound(innerFolder1, "FOLDER");
        awaitFound(innerFolder2, "FOLDER");
        awaitFound(pipeline, "PIPELINE");
        awaitFound(configuration, "CONFIGURATION");
        awaitFound(customConfigurationProfile, "CONFIGURATION");
        awaitFoundStorage(storage);
        awaitFound(storageFile, null);
    }

    @BeforeMethod
    public void refreshPage() {
        getWebDriver().navigate().refresh();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2657"})
    public void searchResultCancel() {
        search()
                .search(innerFolder1)
                .enter()
                .sleep(3, SECONDS)
                .ensure(FOLDERS, enabledType)
                .ensureAll(GlobalSearchAO.disable, PIPELINES, RUNS, TOOLS, DATA, ISSUES)
                .hover(GlobalSearchAO.searchItem(innerFolder1))
                .close()
                .ensureAll(enabledType, FOLDERS, PIPELINES, RUNS, TOOLS, DATA, ISSUES)
                .ensure(SEARCH, empty)
                .close();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2658"})
    public void searchForPipeline() {
        library()
                .cd(folder)
                .clickOnDraftVersion(pipeline)
                .configurationTab()
                .editConfiguration(defaultProfile, profile ->
                        profile
                                .expandTab(EXEC_ENVIRONMENT)
                                .expandTab(ADVANCED_PANEL)
                                .clear(NAME).setValue(NAME, configurationName)
                                .clear(DISK).setValue(DISK, configurationDisk)
                                .selectValue(INSTANCE_TYPE, configurationNodeType)
                                .sleep(5, SECONDS)
                                .click(SAVE)
                                .waitUntilSaveEnding(configurationName)
                                .sleep(10, SECONDS)
                );
        draftVersionName = library()
                .cd(folder)
                .clickOnPipeline(pipeline)
                .getFirstVersionName();
        // the code of the pipeline is indexed again with the configuration saved
        awaitFound(format("%s AND %s", pipeline, configurationName), "PIPELINE_CODE");
        home();
        search()
                .search(pipeline)
                .enter()
                .sleep(2, SECONDS)
                .ensureAll(GlobalSearchAO.disable, FOLDERS, RUNS, TOOLS, DATA, ISSUES)
                .ensureAll(enabled, PIPELINES)
                .ensure(PIPELINES, text("3 PIPELINES"))
                .validateCountSearchResults(3)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(pipeline)
                .ensure(TITLE, text(pipeline))
                .ensure(HIGHLIGHTS, text("Found in name"))
                .ensure(INFO, text(draftVersionName))
                .parent()
                .openSearchResultItem("docs/README.md")
                .ensure(TITLE, text("README.md"))
                .ensure(HIGHLIGHTS, text("Found in pipelineName"))
                .ensure(PREVIEW, text("Job definition"))
                .parent()
                .openSearchResultItem(configVar)
                .ensure(TITLE, text(configVar))
                .ensure(DESCRIPTION, text(pipeline))
                .ensure(HIGHLIGHTS, text("Found in pipelineName"))
                .ensure(PREVIEW, text(configurationDisk), text(configurationName),
                        text(configurationNodeType))
                .parent()
                .moveToSearchResultItem(pipeline, () -> new PipelineLibraryContentAO(pipeline))
                .assertPipelineName(pipeline);
        search()
                .search(pipeline)
                .enter()
                .sleep(2, SECONDS)
                .moveToSearchResultItem("docs/README.md", () -> new DocumentTabAO(pipeline))
                .shouldContainDocument("README.md");
        search()
                .search(pipeline)
                .enter()
                .sleep(2, SECONDS)
                .moveToSearchResultItem(configVar, () -> new PipelineCodeTabAO(pipeline))
                .sleep(5, SECONDS)
                .shouldContainFile(configVar);
    }

    @Test(dependsOnMethods = {"searchForPipeline"})
    @TestCase(value = {"EPMCMBIBPC-2662"})
    public void searchForPipelineWithRuns() {
        library()
                .cd(folder)
                .clickOnPipeline(pipeline)
                .firstVersion()
                .runPipeline()
		.setPriceType(ON_DEMAND)
                // 2663 finds "InitializeNode" in the log of this run, which only a run on a new node has (2662 and
                // 2663 are not selected in testng.xml)
                .createNewNode()
                .withoutMounts()
                .launch(this)
                .showLog(testRunID = getLastRunId())
                .waitForCompletion();
        library()
                .cd(folder)
                .clickOnPipeline(pipeline)
                .firstVersion()
                .runPipeline()
		.setPriceType(ON_DEMAND)
                .withoutMounts()
                .launch(this)
                .stopRun(getLastRunId());
        library()
                .cd(folder)
                .clickOnPipeline(pipeline)
                .firstVersion()
                .runPipeline()
		.setPriceType(ON_DEMAND)
                .withoutMounts()
                .launch(this);
        search()
                .click(PIPELINES)
                .search(pipeline)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(pipeline)
                .ensure(TITLE, text(pipeline))
                .ensure(HIGHLIGHTS, text("Found in name"))
                .ensure(INFO, text(draftVersionName))
                .checkCompletedField()
                .close()
                .close();
    }

    @Test(dependsOnMethods = {"searchForPipelineWithRuns"})
    @TestCase(value = {"EPMCMBIBPC-2663"})
    public void searchForPipelineRun() {
        // the completed run of 2662 is in the index
        awaitFound(format("%s AND status:SUCCESS", testRunID), "PIPELINE_RUN");
        home();
        search()
                .click(RUNS)
                .search(pipeline)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItemWithText(pipelineWithRun())
                .ensure(TITLE, Status.SUCCESS.reached, text(testRunID), text(pipeline), text(draftVersionName))
                .checkTags(configurationDisk, configurationNodeType)
                .ensure(HIGHLIGHTS, text("Found in pipelineName"), text("Found in description"),
                        text("Found in podId"))
                .ensure(PREVIEW, text("Owner"), text(LOGIN), text("Scheduled"), text("Started"),
                        text("Finished"), text("Estimated price"))
                .ensure(CONTENT_PREVIEW, text("InitializeNode"))
                .parent()
                .moveToSearchResultItemWithText(pipelineWithRun(), LogAO::new)
                .ensure(LogAO.runId(), matchText(String.format("#%s\\b", testRunID)));
    }

    @Test(dependsOnMethods = {"searchForPipelineWithRuns"})
    @TestCase(value = {"EPMCMBIBPC-2665"})
    public void searchForPipelineRunByID() {
        // the completed run of 2662 is in the index
        awaitFound(format("%s AND status:SUCCESS", testRunID), "PIPELINE_RUN");
        home();
        search()
                .search(testRunID)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItemWithText(pipelineWithRun())
                .ensure(TITLE, Status.SUCCESS.reached, text(testRunID), text(pipeline))
                .ensure(HIGHLIGHTS, text("Found in id"), text("Found in logs"))
                .close()
                .close();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2660"})
    public void searchForStorage() {
        search()
                .search(storage)
                .enter()
                .sleep(2, SECONDS)
                .ensure(DATA, text("2 DATA"))
                .validateCountSearchResults(2)
                .ensureAll(GlobalSearchAO.disable, FOLDERS, PIPELINES, TOOLS, ISSUES)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(storage)
                .ensure(TITLE, text(storage))
                .ensure(HIGHLIGHTS, text("Found in name"))
                .ensure(PREVIEW, text(storageFolder), text(storageFile))
                .parent()
                .openSearchResultItem(storageFile)
                .ensure(TITLE, text(storageFile))
                .ensure(HIGHLIGHTS, text("Found in storage_name"))
                .ensure(INFO, text(storage), text(String.format("s3://%s%s", Utils.storagePath(storage), storageFile)))
                .ensure(ATTRIBUTES, text(LOGIN))
                .ensure(PREVIEW, text(storageFileContent))
                .parent()
                .moveToSearchResultItem(storage, StorageContentAO::new)
                .validateHeader(storage);
        search()
                .search(storage)
                .enter()
                .sleep(2, SECONDS)
                .moveToSearchResultItem(storageFile, StorageContentAO::new)
                .validateHeader(storage);
    }

    @Test(dependsOnMethods = {"searchForStorage"})
    @TestCase(value = {"EPMCMBIBPC-2661"})
    public void searchForStorageWithChangedName() {
        home();
        library()
                .cd(folder)
                .selectStorage(storage)
                .clickEditStorageButton()
                .setAlias(storageAlias)
                .ok();
        // the files of the storage are indexed with its new name too, and can be before the storage itself
        awaitFoundStorage(storageAlias);
        home();
        search()
                .search(storageAlias)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(storageAlias)
                .ensure(TITLE, text(storageAlias))
                .ensure(HIGHLIGHTS, text("Found in name"))
                .ensure(PREVIEW, text(storageFolder), text(storageFile))
                .parent()
                // the path of the storage starts with storage.object.prefix, and is indexed as a whole
                .search(storagePathPhrase())
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(storageAlias)
                .ensure(TITLE, text(storageAlias))
                .ensure(HIGHLIGHTS, text("Found in path"))
                .ensure(PREVIEW, text(storageFolder), text(storageFile))
                .close()
                .close();
    }

    @Test(dependsOnMethods = {"searchForStorageWithChangedName"})
    @TestCase(value = {"EPMCMBIBPC-2664"})
    public void searchForPipelineRunOverStoragePath() {
        home();
        library()
                .cd(folder)
                .clickOnPipeline(pipeline)
                .firstVersion()
                .runPipeline()
		.setPriceType(ON_DEMAND)
                // the log is searched for this storage's mount line; the storage has its alias as its name by now
                .withMountsOf(storageAlias)
                .launch(this)
                .showLog(getLastRunId())
                .waitForCompletion();
        awaitFound(format("%s AND id:%s AND status:SUCCESS", storagePathPhrase(), getLastRunId()), "PIPELINE_RUN");
        home();
        search()
                .click(RUNS)
                // the mount line of the log names the storage path, storage.object.prefix included
                .search(storagePathPhrase())
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItemWithText(String.format("%s-%s", pipeline.toLowerCase(), getLastRunId()))
                .ensure(TITLE, Status.SUCCESS.reached, text(getLastRunId()), text(pipeline), text(draftVersionName))
                .checkTags(configurationDisk, configurationNodeType)
                .ensure(HIGHLIGHTS, text("Found in logs"),
                        text(Utils.storagePath(storage).toLowerCase() + " mounted to"));
    }

    @Test(dependsOnMethods = {"searchForStorageWithChangedName"})
    @TestCase(value = {"EPMCMBIBPC-2666"})
    public void searchForFilesAndFoldersInStorage() {
        home();
        search()
                .search(storageFile)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItemWithText(storageFile)
                .ensure(TITLE, text(storageFile))
                .ensure(HIGHLIGHTS, text("Found in path"))
                .ensure(INFO, text(storageAlias), text(String.format("s3://%s%s", Utils.storagePath(storage), storageFile)))
                .ensure(ATTRIBUTES, text(LOGIN))
                .ensure(PREVIEW, text(storageFileContent))
                .parent()
                .search(storageFolder)
                .enter()
                .sleep(2, SECONDS)
                .messageShouldAppear("Nothing found")
                .close()
                .close();
        library()
                .cd(folder)
                .selectStorage(storageAlias)
                .cd(storageFolder)
                .createFile(storageFile2);
        // the folder itself is not in the index: the search finds the file in it
        awaitFound(storageFolder, null);
        search()
                .search(storageFolder)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .validateSearchResults(1, storageFile2)
                .openSearchResultItemWithText(storageFile2)
                .ensure(TITLE, text(storageFile2))
                .ensure(HIGHLIGHTS, text("Found in path"))
                .ensure(PREVIEW, text("Preview not available"));
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2667"})
    public void searchForTool() {
        final ToolDescription tool = tools().perform(defaultRegistry, defaultGroup, testingTool, Function.identity());
        String toolShortDescription = tool.get(SHORT_DESCRIPTION).getText();
        String toolDescription = tool.get(FULL_DESCRIPTION).getText();
        home();
        search()
                .click(TOOLS)
                .search(toolEndpoint)
                .enter()
                .sleep(5, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(testingTool)
                .ensure(TITLE, text(toolEndpoint))
                .ensure(TITLE_FIELD, text(C.DEFAULT_REGISTRY), text(C.DEFAULT_GROUP))
                .ensure(SHORT_DESCRIPTION, text(toolShortDescription))
                .ensure(HIGHLIGHTS, text("Found in image"))
                .ensure(PREVIEW, text("latest"), text("test"))
                .ensure(PREVIEW_TAB, text(toolDescription))
                .parent()
                .moveToSearchResultItem(testingTool, () -> new ToolPageAO(toolEndpoint))
                .ensure(TITLE, text(testingTool));
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2668"})
    public void searchForToolRun() {
        ToolPageAO endpointPage = null;
        try {
            endpointPage = tools()
                    .perform(defaultRegistry, defaultGroup, testingTool, ToolTab::runWithCustomSettings)
		    .setPriceType(ON_DEMAND)
                    // the run still has its MountDataStorages task, which the preview is checked for
                    .withoutMounts()
                    .launchTool(this, toolEndpoint)
                    .showLog(testRunID_2668 = getLastRunId())
                    .waitForEndpointLink()
                    .clickOnEndpointLink()
                    .sleep(3, SECONDS)
                    .validateEndpointPage(LOGIN);
        } finally {
            if (endpointPage != null) {
                endpointPage.closeTab();
            }
        }
        LogAO logAO = new LogAO();
        String endpointLink = logAO.getEndpointLink();
        awaitFound(format("%s AND status:RUNNING", testRunID_2668), "PIPELINE_RUN");
        String[] instanceParam = new String[] {
            logAO.getParameterValue("Node type"),
            logAO.getParameterValue("Disk").replace(" ", ""),
            logAO.getParameterValue("Price type")};
        home();
        search()
                .click(RUNS)
                .search(testRunID_2668)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItemWithText(testRunID_2668)
                .ensure(TITLE, Status.WORKING.reached, text(testRunID_2668),
                        text(String.format("%s:%s", toolEndpoint, toolVersion)))
                .checkTags(instanceParam)
                .ensure(HIGHLIGHTS, text("Found in id"))
                .ensure(PREVIEW, text("Owner"), text("Scheduled"),
                        text("Started"), text("Running for"), text("Estimated price"))
                .checkEndpointsLink(endpointLink)
                .ensure(CONTENT_PREVIEW, text("InputData"), text("MountDataStorages"),
                        text("InitializeEnvironment"), text("Console"))
                .parent()
                .moveToSearchResultItemWithText(testRunID_2668, LogAO::new)
                .ensure(STATUS, text(testRunID_2668));
        home();
        endpointPage = null;
        try {
            endpointPage = search()
                    .click(RUNS)
                    .search(testRunID_2668)
                    .enter()
                    .sleep(2, SECONDS)
                    .hover(SEARCH_RESULT)
                    .openSearchResultItemWithText(testRunID_2668)
                    .clickOnEndpointLink()
                    .sleep(3, SECONDS)
                    .validateEndpointPage(LOGIN);
        } finally {
            if (endpointPage != null) {
                endpointPage.closeTab();
            }
        }
    }

    @Test(dependsOnMethods = {"searchForToolRun"})
    @TestCase(value = {"EPMCMBIBPC-2669"})
    public void searchForCompletedToolRun() {
        ToolPageAO endpointPage = null;
        try {
            runsMenu()
                    .activeRuns()
                    .stopRun(testRunID_2668);
            awaitFound(format("%s AND status:STOPPED", testRunID_2668), "PIPELINE_RUN");
            home();
            search()
                    .click(RUNS)
                    .search(testRunID_2668)
                    .enter()
                    .sleep(1, SECONDS)
                    .hover(SEARCH_RESULT)
                    .openSearchResultItemWithText(testRunID_2668)
                    .ensure(TITLE, STOPPED.reached, text(testRunID_2668),
                            text(String.format("%s:%s", toolEndpoint, toolVersion)))
                    .parent()
                    .moveToSearchResultItemWithText(testRunID_2668, LogAO::new)
                    .ensure(STATUS, text(testRunID_2668))
                    .shouldHaveStatus(STOPPED);
            home();
            endpointPage = search()
                    .click(RUNS)
                    .search(testRunID_2668)
                    .enter()
                    .sleep(1, SECONDS)
                    .hover(SEARCH_RESULT)
                    .openSearchResultItemWithText(testRunID_2668)
                    .clickOnEndpointLink();
            endpointPage
                    .sleep(3, SECONDS)
                    .refresh()
                    .assertPageTitleIs("404 Not Found");
        } finally {
            if (endpointPage != null) {
                endpointPage.closeTab();
            }
        }
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2670"})
    public void issueSearch() {
        library()
                .clickOnFolder(folder)
                .sleep(2, SECONDS)
                .showIssues()
                .clickNewIssue()
                .addNewIssue(title, description);
        awaitFound(title, "ISSUE");
        home();
        new NavigationMenuAO().searchFromMenu()
                .search(title)
                .enter()
                .sleep(2, SECONDS)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(title)
                .ensure(TITLE, text(title))
                .ensure(DESCRIPTION, matchText("Opened .* by You"))
                .ensure(HIGHLIGHTS, text("Found in name"))
                .ensure(PREVIEW, text(description))
                .close()
                .click(ISSUES)
                .search(description)
                .enter()
                .hover(SEARCH_RESULT)
                .openSearchResultItem(title)
                .ensure(TITLE, text(title))
                .ensure(DESCRIPTION, matchText("Opened .* by You"))
                .ensure(HIGHLIGHTS, text("Found in text"))
                .ensure(PREVIEW, text(description))
                .close()
                .close();
    }

    @Test(dependsOnMethods = {"issueSearch"})
    @TestCase(value = {"EPMCMBIBPC-2671"})
    public void identicalNamesSearch() {
        library()
                .cd(folder)
                .createFolder(title);
        awaitFound(title, "FOLDER");
        home();
        new NavigationMenuAO().searchFromMenu()
                .ensureAll(enabledType, FOLDERS, PIPELINES, RUNS, TOOLS, DATA, ISSUES)
                .search(title)
                .enter()
                .ensureAll(GlobalSearchAO.disable, PIPELINES, RUNS, TOOLS, DATA)
                .ensureAll(enabledType, FOLDERS, ISSUES)
                .ensure(FOLDERS, text("1 FOLDER"))
                .ensure(ISSUES, text(oneIssue))
                .validateSearchResults(2, title)
                .click(FOLDERS)
                // a selected type limits the search to that type, so the other types have no hits
                .ensure(FOLDERS, enabledType, GlobalSearchAO.selected, text("1 FOLDER"))
                .ensureAll(GlobalSearchAO.disable, PIPELINES, RUNS, TOOLS, DATA, ISSUES)
                .validateSearchResults(1, title)
                .click(FOLDERS)
                .ensureAll(enabledType, FOLDERS, ISSUES)
                .ensure(FOLDERS, text("1 FOLDER"))
                .ensure(ISSUES, text(oneIssue))
                .validateSearchResults(2, title)
                .close()
                .click(ISSUES)
                .ensureAll(enabledType, FOLDERS, PIPELINES, RUNS, TOOLS, DATA, ISSUES)
                .ensure(ISSUES, GlobalSearchAO.selected)
                .search(title)
                .enter()
                .ensureAll(GlobalSearchAO.disable, FOLDERS, PIPELINES, RUNS, TOOLS, DATA)
                .ensure(ISSUES, enabledType, GlobalSearchAO.selected, text(oneIssue))
                .validateSearchResults(1, title)
                .click(ISSUES)
                .ensureAll(GlobalSearchAO.disable, PIPELINES, RUNS, TOOLS, DATA)
                .ensureAll(enabledType, FOLDERS, ISSUES)
                .ensure(FOLDERS, text("1 FOLDER"))
                .ensure(ISSUES, text(oneIssue))
                .validateSearchResults(2, title)
                .close()
                .close();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2654"})
    public void folderSearch() {
        search()
                .search(innerFolder1)
                .sleep(3, SECONDS)
                .validateSearchResults(1, innerFolder1)
                .ensure(FOLDERS, text("1 FOLDER"))
                .hover(SEARCH_RESULT)
                .openSearchResultItem(innerFolder1)
                .ensure(TITLE, text(innerFolder1))
                .ensure(HIGHLIGHTS, text("Found in name"))
                .ensure(PREVIEW, text(innerFolder2))
                .parent()
                .moveToSearchResultItem(innerFolder1, () -> new LibraryFolderAO(innerFolder1))
                .ensureAll(visible, SETTINGS, UPLOAD_METADATA);
        folderShouldBeOpened(innerFolder1, innerFolder2);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2655"})
    public void folderSearchByEnterKey() {
        search()
                .search(innerFolder1)
                .enter()
                .validateSearchResults(1, innerFolder1)
                .ensure(FOLDERS, text("1 FOLDER"))
                .hover(SEARCH_RESULT)
                .openSearchResultItem(innerFolder1)
                .ensure(TITLE, text(innerFolder1))
                .ensure(HIGHLIGHTS, text("Found in name"))
                .ensure(PREVIEW, text(innerFolder2))
                .parent()
                .moveToSearchResultItem(innerFolder1, () -> new LibraryFolderAO(innerFolder1))
                .ensureAll(visible, SETTINGS, UPLOAD_METADATA);
        folderShouldBeOpened(innerFolder1, innerFolder2);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2656"})
    public void negativeFolderSearch() {
        search()
                .click(PIPELINES)
                .search(innerFolder1)
                .enter()
                .validateSearchResults(0, "")
                .close()
                .search(innerFolder1.substring(0, innerFolder1.length()/2 - 1))
                .enter()
                .validateSearchResults(0, "")
                .close()
                .close();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2675"})
    public void searchWithSpecialExpressions() {
        String folderWithExpression = innerFolder1 + "suffix";
        navigationMenu()
                .library()
                .cd(folder)
                .createFolder(folderWithExpression);
        awaitFound(folderWithExpression, "FOLDER");
        home();
        search()
                .search(innerFolder1 + "*")
                .enter()
                .hover(SEARCH_RESULT)
                .sleep(2, SECONDS)
                .validateCountSearchResults(2)
                .ensure(FOLDERS, text("2 FOLDERS"))
                .ensure(SEARCH_RESULT, text(innerFolder1), text(folderWithExpression))
                .close()
                .close();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2672"})
    public void searchForDetachConfigByName() {
        home();
        search()
                .search(configuration)
                .enter()
                .sleep(2, SECONDS)
                .validateSearchResults(1, customConfigurationProfile)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(customConfigurationProfile)
                .ensure(TITLE, text(customConfigurationProfile))
                .ensure(DESCRIPTION, text(configuration))
                .ensure(HIGHLIGHTS, text("Found in description"))
                .ensure(PREVIEW_TAB, text("Price type"), text("Timeout (minutes)"), text("Cmd template"))
                .ensure(PREVIEW, text(customDisk), text(defaultInstanceType))
                .parent()
                .moveToSearchResultItem(customConfigurationProfile, Configuration::new)
                .assertPageTitleIs(configuration)
                .sleep(2, SECONDS);
        home();
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-2673"})
    public void searchForDetachConfigByConfiguration() {
        home();
        search()
                .search(customConfigurationProfile)
                .enter()
                .sleep(2, SECONDS)
                .validateSearchResults(1, customConfigurationProfile)
                .hover(SEARCH_RESULT)
                .openSearchResultItem(customConfigurationProfile)
                .ensure(TITLE, text(customConfigurationProfile))
                .ensure(DESCRIPTION, text(configuration))
                .ensure(HIGHLIGHTS, text("Found in name"), text("Found in entryName"))
                .ensure(PREVIEW_TAB, text("Price type"), text("Timeout (minutes)"), text("Cmd template"))
                .ensure(PREVIEW, text(customDisk), text(defaultInstanceType), text("Execution environment"),
                        text("Docker image"), text("Instance type"), text("Cloud region"), text("Disk size (Gb)"))
                .parent()
                .moveToSearchResultItem(customConfigurationProfile, Configuration::new)
                .assertPageTitleIs(configuration)
                .sleep(2, SECONDS);
        home();
    }

    @Test(priority = 100)
    @TestCase(value = {"EPMCMBIBPC-2676"})
    public void searchAfterDeleting() {
        library()
                .removeNotEmptyFolder(folder);
        Stream.of(pipeline, configuration, innerFolder1, storageFile, title).forEach(this::awaitNothingFound);
        home();
        new NavigationMenuAO().searchFromMenu()
                .search(pipeline)
                .enter()
                .validateSearchResults(0, "")
                .search(configuration)
                .enter()
                .validateSearchResults(0, "")
                .search(innerFolder1)
                .enter()
                .validateSearchResults(0, "")
                .search(storageFile)
                .enter()
                .validateSearchResults(0, "")
                .search(title)
                .enter()
                .validateSearchResults(0, "")
                .close()
                .close();
    }

    private GlobalSearchAO search() {
        return new NavigationMenuAO().search();
    }

    /**
     * The path of the storage as a phrase of the search: the search splits a word at a hyphen, so a storage prefix
     * like "<word>-<word>-" would make the path match about every document of the deployment, the storage far from
     * the first results.
     */
    private String storagePathPhrase() {
        return format("\"%s\"", Utils.storagePath(storage).toLowerCase());
    }

    /**
     * Waits until the search for the query finds a document of the type (any type if null).
     */
    private void awaitFound(final String query, final String type) {
        awaitSearch(query, true, document -> type == null || type.equals(document.path("type").asText()),
                type == null ? "a document" : "a document of type " + type);
    }

    /**
     * Waits until the search for the query finds a storage of any provider (S3_STORAGE, AZ_BLOB_STORAGE, GS_STORAGE,
     * NFS_STORAGE), not only a file of it.
     */
    private void awaitFoundStorage(final String query) {
        awaitSearch(query, true, document -> document.path("type").asText().endsWith("_STORAGE"), "a storage");
    }

    private void awaitNothingFound(final String query) {
        awaitSearch(query, false, document -> true, "a document");
    }

    /**
     * Waits until the search for the query finds a document that matches, or finds none if {@code found} is false.
     * The search agent indexes the changes once a cycle, and a cycle also goes through the files of all the
     * storages: on a deployment with many of them it takes much longer than its period
     * (e2e.ui.search.timeout.in.minutes), so a fixed wait is either too short or long everywhere. A cycle takes the
     * changes made before it started (ElasticsearchAgentService), so a change can take two cycles to show. The search
     * is the request of the search dialog (POST search), with the rights of the user logged in.
     */
    private void awaitSearch(final String query, final boolean found, final Predicate<JsonNode> matches,
                             final String what) {
        final String body = JsonNodeFactory.instance.objectNode()
                .put("query", query)
                .put("offset", 0)
                .put("pageSize", SEARCH_PAGE_SIZE)
                .toString();
        final long start = System.currentTimeMillis();
        final long deadline = start + MINUTES.toMillis(Math.max(C.SEARCH_TIMEOUT + 2, SEARCH_INDEXING_TIMEOUT));
        while (true) {
            final JsonNode documents = PlatformApi.call("POST", "search", body).path("payload").path("documents");
            final boolean matched = StreamSupport.stream(documents.spliterator(), false).anyMatch(matches);
            final long seconds = (System.currentTimeMillis() - start) / 1000;
            if (matched == found) {
                System.out.printf("[INFO] The search for '%s' %s %s after %d s%n", query,
                        found ? "finds" : "no longer finds", what, seconds);
                return;
            }
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError(format("The search for '%s' %s %s after %d s", query,
                        found ? "finds no" : "still finds", what.replaceFirst("^a ", ""), seconds));
            }
            sleep(SEARCH_POLL_INTERVAL, SECONDS);
        }
    }

    // the breadcrumb of a sub-folder holds the name of its parent too
    private void folderShouldBeOpened(final String folderName, final String subFolderName) {
        $(byClassName("browser__item-header"))
                .shouldHave(text(folderName))
                .shouldNotHave(text(subFolderName));
    }

    private String pipelineWithRun() {
        return String.format("%s-%s", pipeline.toLowerCase(), testRunID);
    }
}
