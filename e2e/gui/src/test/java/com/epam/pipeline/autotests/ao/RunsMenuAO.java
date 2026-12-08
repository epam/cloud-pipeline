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
package com.epam.pipeline.autotests.ao;

import com.codeborne.selenide.CollectionCondition;
import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Driver;
import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.SelenideElement;
import com.codeborne.selenide.ex.ElementNotFound;
import com.codeborne.selenide.impl.Alias;
import com.epam.pipeline.autotests.utils.C;
import static com.epam.pipeline.autotests.utils.C.DEFAULT_TIMEOUT;
import com.epam.pipeline.autotests.utils.Conditions;
import com.epam.pipeline.autotests.utils.PipelineSelectors;
import com.epam.pipeline.autotests.utils.PlatformApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.openqa.selenium.By;
import org.openqa.selenium.NoSuchWindowException;
import org.openqa.selenium.SearchContext;
import org.openqa.selenium.WebElement;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.codeborne.selenide.CollectionCondition.empty;
import static com.codeborne.selenide.CollectionCondition.*;
import static com.codeborne.selenide.Condition.*;
import static com.codeborne.selenide.Selectors.*;
import static com.codeborne.selenide.Selenide.*;
import static com.codeborne.selenide.WebDriverRunner.driver;
import static com.epam.pipeline.autotests.ao.LogAO.taskWithName;
import static com.epam.pipeline.autotests.utils.C.COMPLETION_TIMEOUT;
import static com.epam.pipeline.autotests.utils.C.ENDPOINT_INITIALIZATION_TIMEOUT;
import static com.epam.pipeline.autotests.utils.C.SSH_APPEARING_TIMEOUT;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.button;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.elementWithText;
import static java.lang.String.format;
import static java.time.Duration.ofMillis;
import static java.util.concurrent.TimeUnit.MINUTES;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toList;
import static org.openqa.selenium.By.className;
import static org.openqa.selenium.By.tagName;
import static org.testng.Assert.assertTrue;

public class RunsMenuAO implements AccessObject<RunsMenuAO> {

    private static final String GET_LOGS_ERROR = "get_logs_error";
    private static final String RUNS_FILTERS = "ui.runs.filters";
    private static final ObjectMapper RUNS_FILTERS_JSON = new ObjectMapper();
    private static final List<String> DEFAULT_ACTIVE_STATUSES =
            Arrays.asList("RUNNING", "PAUSED", "PAUSING", "RESUMING");
    private static final List<String> DEFAULT_COMPLETED_STATUSES = Arrays.asList("SUCCESS", "FAILURE", "STOPPED");
    private static final long APPEARING_TIMEOUT = SSH_APPEARING_TIMEOUT;

    private final Condition tableIsEmpty = new Condition("table is empty") {
        @Override
        public boolean apply(Driver driver, final WebElement ignored) {
            return $(byClassName("ant-table-placeholder")).is(visible);
        }
    };

    public static By runOf(final String pipelineName) {
        return new By() {
            @Override
            public List<WebElement> findElements(final SearchContext context) {
                return $("tbody")
                        .findAll("tr").stream()
                        .filter(element -> element.has(text(pipelineName)))
                        .collect(toList());
            }
        };
    }

    public RunsMenuAO activeRuns() {
        $(byId("active-runs-button")).shouldBe(visible).click();
        tableShouldAppear();
        return new RunsMenuAO();
    }

    public RunsMenuAO completedRuns() {
        $(byId("completed-runs-button")).shouldBe(visible).click();
        tableShouldAppear();
        return new RunsMenuAO();
    }

    /**
     * Waits until the run has the status, then opens the first runs tab that lists the runs of that status. A
     * deployment configures the tabs with the ui.runs.filters preference, e.g. with the PAUSED runs on a tab of their
     * own, so a run can leave "Active Runs" when its status changes. The tab is opened once the run has the status
     * (the API's status of the run), so it loads with the run in it: a tab whose filter has no autoUpdate does not
     * reload by itself.
     */
    public RunsMenuAO runsTabWithStatus(final String runId, final String status) {
        final long deadline = System.currentTimeMillis() + COMPLETION_TIMEOUT;
        String current = runStatus(runId);
        while (!status.equals(current) && System.currentTimeMillis() < deadline) {
            sleep(2, SECONDS);
            current = runStatus(runId);
        }
        if (!status.equals(current)) {
            throw new AssertionError(format("Run %s is %s, not %s, after %d ms", runId, current, status,
                    COMPLETION_TIMEOUT));
        }
        openRunsTab(runsTabKey(runsFilters(), status));
        tableShouldAppear();
        return new RunsMenuAO();
    }

    /**
     * The value of ui.runs.filters, or none where the user may not read it (a preference made invisible): the GUI
     * then shows the default tabs too, as it loads the preferences visible to the user. PlatformApi reports a
     * refused request as an assertion.
     */
    private static String runsFilters() {
        try {
            return PlatformApi.get("preferences/" + RUNS_FILTERS).path("value").asText("");
        } catch (AssertionError e) {
            return "";
        }
    }

    private static String runStatus(final String runId) {
        return PlatformApi.get("run/" + runId).path("status").asText();
    }

    /**
     * The key of the first runs tab that lists the status, with the tabs in the order the GUI shows them
     * (AllRuns.js uiRunsFilters): the filters of ui.runs.filters, after the default "Active Runs" (RUNNING, PAUSED,
     * PAUSING, RESUMING) and before the default "Completed Runs" (SUCCESS, FAILURE, STOPPED) where the preference has
     * no filter with the key "active" or "completed". A filter without statuses lists every status, as in the GUI
     * (run-table AllStatuses); the other criteria of a filter (e.g. owners) are not looked at. A value that is not
     * valid JSON counts as none, as in the GUI; so does one that is not a list.
     */
    private static String runsTabKey(final String filtersPreference, final String status) {
        final List<JsonNode> filters = new ArrayList<>();
        try {
            final JsonNode value = RUNS_FILTERS_JSON.readTree(
                    filtersPreference == null || filtersPreference.trim().isEmpty() ? "[]" : filtersPreference);
            if (value != null && value.isArray()) {
                value.forEach(filters::add);
            }
        } catch (IOException e) {
            filters.clear();
        }
        final boolean configuredActive = filters.stream().anyMatch(f -> "active".equals(f.path("key").asText()));
        final boolean configuredCompleted = filters.stream()
                .anyMatch(f -> "completed".equals(f.path("key").asText()));
        if (!configuredActive && DEFAULT_ACTIVE_STATUSES.contains(status)) {
            return "active";
        }
        for (final JsonNode filter : filters) {
            final JsonNode statuses = filter.path("filters").path("statuses");
            if (!statuses.isArray() || statuses.size() == 0) {
                return filter.path("key").asText();
            }
            for (final JsonNode listed : statuses) {
                if (status.equals(listed.asText())) {
                    return filter.path("key").asText();
                }
            }
        }
        if (!configuredCompleted && DEFAULT_COMPLETED_STATUSES.contains(status)) {
            return "completed";
        }
        throw new IllegalStateException(format("No runs tab lists the %s runs (%s: %s)", status, RUNS_FILTERS,
                filtersPreference));
    }

    private static void openRunsTab(final String key) {
        $(byId(key + "-runs-button")).shouldBe(visible).click();
    }

    public RunsMenuAO nextPageCompletedRuns() {
        if ($(byClassName(" ant-pagination-next")).attr("aria-disabled").equals("false")) {
            $(byClassName(" ant-pagination-next")).click();
            tableShouldAppear();
        }
        return new RunsMenuAO();
    }

    public RunsMenuAO switchAllPagesCompletedRuns() {
        while ($(byClassName(" ant-pagination-next")).attr("aria-disabled").equals("false")) {
            nextPageCompletedRuns();
        }
        return new RunsMenuAO();
    }

    public RunsMenuAO stopRun(String runId) {
        final SelenideElement runStopButton = $("#run-" + runId + "-stop-button");
        runStopButton.shouldBe(enabled, ofMillis(DEFAULT_TIMEOUT)).click();
        sleep(3, SECONDS);
        if (!$(button("STOP")).isEnabled()) {
            runStopButton.shouldBe(enabled, ofMillis(DEFAULT_TIMEOUT)).click();
        }
        $(button("STOP")).click();
        return this;
    }

    public RunsMenuAO show(String runId) {
        $("#run-" + runId + "-logs-button").should(exist).click();
        return this;
    }

    public LogAO showLog(String runId) {
        sleep(1, SECONDS);
        show(runId);
        if ($(byClassName("log__run-title")).$(withText("Run"))
                .shouldBe(visible).exists()) {
            return new LogAO();
        }
        show(runId);
        return new LogAO();
    }

    public LogAO showLogForChildRun(String runId) {
        return showLogForChildRun(runId, 0);
    }

    public LogAO showLogForChildRun(String runId, int index) {
        sleep(1, SECONDS);
        $$(byCssSelector("td.un-table-columns__run-row-parent-run"))
                .filter(text(runId))
                .get(index)
                .click();
        return new LogAO();
    }

    public RunsMenuAO log(final String runId, final Consumer<LogAO> log) {
        log.accept(showLog(runId));
        return new NavigationMenuAO().runs();
    }

    /**
     * Will click several times to be sure logs are shown
     */
    public LogAO showLogForce(String runId) {
        show(runId);
        sleep(2, SECONDS);

        int trys = 0;
        while (!$(byClassName("log__run-title")).exists()) {
            System.out.println("[WARN] retrying click run logs");
            if (trys++ > 5) {
                Selenide.screenshot(GET_LOGS_ERROR);
                throw new ElementNotFound(driver(), new Alias($(byClassName("log__run-title")).getAlias()),
                        format("Could not get run logs (screenshot: %s.png)", GET_LOGS_ERROR), exist);
            }

            show(runId);
            sleep(2, SECONDS);
        }

        return new LogAO();
    }

    public SelenideElement waitEndpoint() {
        return endpoint().shouldBe(appears, ofMillis(ENDPOINT_INITIALIZATION_TIMEOUT));
    }

    public ToolPageAO clickEndpoint() {
        String endpointURL = waitEndpoint().attr("href");
        sleep(3, MINUTES);
        open(endpointURL);

        return new ToolPageAO(endpointURL);
    }

    public RunsMenuAO validateStatus(final String runId, final LogAO.Status status) {
        $(byClassName("run-" + runId)).find(byCssSelector("i")).shouldHave(cssClass(status.reached.toString()));
        return this;
    }

    public RunsMenuAO validateColumnName(final String... heads) {
        List<String> columns = context().find(byClassName("ant-table-thead")).$$("th")
                .stream()
                .map(SelenideElement::text)
                .collect(toList());
        Arrays.stream(heads).forEach(head -> assertTrue(columns.contains(head),
                format("Column head %s isn't found",head)));
        return this;
    }

    public RunsMenuAO validateAllRunsHaveButton(String button) {
        allRuns().forEach(row -> row.$(byText(button)).shouldBe(visible));
        return this;
    }

    public RunsMenuAO validateRunsHaveButton(final List<String> runIds, final String button) {
        runIds.forEach(id -> $("tbody")
                .find(withText(id))
                .closest(".ant-table-row")
                .find(byText(button))
                .shouldBe(visible)
        );
        return this;
    }

    public RunsMenuAO validateAllRunsHaveCost() {
        allRuns().forEach(row -> row.$(byClassName("ob-estimated-price-info__info"))
                .shouldBe(visible)
                .shouldHave(text("Cost:")));
        return this;
    }

    public RunsMenuAO validateRowsCount(CollectionCondition condition) {
        allRuns().shouldHave(condition);
        return this;
    }

    public ElementsCollection allRuns() {
        return $("tbody").shouldBe(visible).findAll("tr").filter(visible);
    }

    public RunsMenuAO ensureHasOwner(String owner) {
        $$(className("ant-row"))
                .findBy(text("Owner"))
                .parent()
                .shouldHave(text(owner));
        return this;
    }

    public RunsMenuAO assertLatestPipelineHasName(String pipelineName) {
        $("tbody")
                .find("tr")
                .find(byClassName("un-table-columns__run-row-docker-image"))
                .shouldHave(text(pipelineName));
        return this;
    }

    public RunsMenuAO assertLatestPipelineHasRunID(String runId) {
        $("tbody")
                .find("tr")
                .find(byClassName(HeaderColumn.RUN.cssClass))
                .shouldHave(text(runId));
        return this;
    }

    public RunsMenuAO validateOnlyMyPipelines() {
        $(byClassName("ant-table-tbody"))
                .should(exist)
                .findAll(byClassName("un-table-columns__run-row-owner"))
                .excludeWith(text(C.ANOTHER_LOGIN))
                .shouldBe(empty);
        return this;
    }

    public RunsMenuAO validatePipelineOwner(String id, String owner) {
        $(byClassName(format("run-%s", id))).shouldHave(matchText(owner));
        return this;
    }

    public RunsMenuAO validateOnlyUsersPipelines(String username) {
        $(byClassName("ant-table-tbody"))
                .should(exist)
                .findAll(byClassName("un-table-columns__run-row-owner"))
                .excludeWith(text(username))
                .shouldHave(size(1));
        return this;
    }

    public RunsMenuAO validateNoRunsArePresent() {
        $(byClassName("ant-table-placeholder"))
                .shouldBe(visible);
        return this;
    }

    public RunsMenuAO validatePipelineIsPresent(String pipelineName) {
        $(tagName("tbody"))
                .findAll(tagName("tr"))
                .findBy(text(pipelineName)).shouldBe(visible);
        return this;
    }

    public RunsMenuAO validateRunsListIsNotEmpty() {
        $(tagName("tbody"))
                .should(appear)
                .findAll(tagName("tr"))
                .shouldHave(sizeGreaterThan(0));
        return this;
    }

    private void tableShouldAppear() {
        $(byClassName("ant-table-tbody")).should(Condition.or("table appears", appear, tableIsEmpty));
    }

    public SelenideElement endpoint() {
        return $(withText("Endpoint"))
                .closest("tr")
                .find("a");
    }

    public RunsMenuAO stopRunIfPresent(String id) {
        activeRuns().viewAvailableActiveRuns();
        sleep(10, SECONDS);
        if (isActiveRun(id)) {
            stopRun(id);
            System.out.printf("Run with id %s has been stopped.%n", id);
        }
        return this;
    }

    public RunsMenuAO openClusterRuns(String parentRunId) {
        $(byClassName("run-" + parentRunId))
                .find(byClassName("ant-table-row-expand-icon")).shouldBe(visible).click();
        return this;
    }

    public RunsMenuAO shouldContainRunsWithParentRun(int pipelinesNumber, String runId) {
        $$(byCssSelector("td.un-table-columns__run-row-parent-run"))
                .filter(text(runId))
                .shouldHave(sizeGreaterThanOrEqual(pipelinesNumber));
        return this;
    }

    public RunsMenuAO shouldContainRun(String pipelineName, String runId) {
        return validatePipelineIsPresent(format("%s-%s", pipelineName, runId));
    }

    public RunsMenuAO viewAvailableActiveRuns() {
        $(withText("Currently viewing")).shouldBe(visible);
        if ($(elementWithText(tagName("b"), "other available ")).isDisplayed()) {
            $(withText("Currently viewing")).click();
            $(elementWithText(tagName("b"), "other available ")).shouldBe(visible).click();
            sleep(2, SECONDS);
        }
        $(withText("Currently viewing")).hover();
        return this;
    }

    public RunsMenuAO waitUntilPauseButtonAppear(final String runId) {
        $("#run-" + runId + "-pause-button").shouldBe(appear, ofMillis(SSH_APPEARING_TIMEOUT));
        return this;
    }

    public RunsMenuAO pause(final String runId, final String pipelineName) {
        $("#run-" + runId + "-pause-button").shouldBe(visible).click();
        $(byClassName("ause-confirmation__body")).shouldBe(visible);
        ensure(byClassName("ause-confirmation__title"),
               matchText(format("Do you want to pause%s", pipelineName)))
            .sleep(1, SECONDS)
            .click(button("PAUSE"));
        return this;
    }

    public RunsMenuAO terminateRun(final String runId, final String pipelineName) {
        $("#run-" + runId + "-terminate-button").shouldBe(visible).click();
        context().$(byText("Terminate")).shouldBe(visible);
        ensure(byText("Terminate"), text(format("Terminate %s?", pipelineName)))
                .sleep(1, SECONDS)
                .click(button("TERMINATE"));
        $(byText("Terminate")).shouldBe(visible);
        return this;
    }

    public RunsMenuAO ensurePauseButtonDisabled(String runID) {
        context().find(byId(format("run-%s-pause-button", runID)))
                .shouldBe(Conditions.disabled);
        return this;
    }

    public RunsMenuAO checkPauseButtonTooltip(String runID, String message) {
        hover(byId(format("run-%s-pause-button", runID)));
        $(PipelineSelectors.visible(byClassName("ant-popover-inner-content")))
                .shouldHave(text(message));
        return this;
    }

    public RunsMenuAO waitUntilResumeButtonAppear(final String runId) {
        $("#run-" + runId + "-resume-button").shouldBe(appear, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public RunsMenuAO resume(final String runId, final String pipelineName) {
        $("#run-" + runId + "-resume-button").shouldBe(visible).click();
        new ConfirmationPopupAO<>(this)
                .ensureTitleContains(format("Do you want to resume %s", pipelineName))
                .sleep(1, SECONDS)
                .click(button("RESUME"));
        return this;
    }

    public RunsMenuAO waitUntilStopButtonAppear(final String runId) {
        $("#run-" + runId + "-stop-button").shouldBe(appear, ofMillis(APPEARING_TIMEOUT));
        return this;
    }

    public RunsMenuAO waitForCompletion(final String runId) {
        $(byClassName("run-" + runId)).find(byCssSelector("i")).shouldBe(hidden, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public RunsMenuAO waitForInitializeNode(final String runId) {
        final String initializeNodeTaskPath = ".//*[contains(@class, 'ant-menu-item') and " +
                ".//*[contains(., 'InitializeNode')]]//*[contains(@class, 'anticon')]";
        int attempts = 15;

        $(taskWithName("InitializeNode")).shouldBe(visible, ofMillis(ENDPOINT_INITIALIZATION_TIMEOUT)).click();
        while (!$(byXpath(initializeNodeTaskPath)).has(cssClass("cp-runs-table-icon-green"))) {
            if (new LogAO().logMessages().filter(l -> l.contains("Started initialization of new calculation node"))
                    .count() > 2 || attempts == 0) {
                screenshot("failed_node_for_run_" + runId);
                throw new IllegalArgumentException(format("Node for %s run was not initialized", runId));
            }
            sleep(1, MINUTES);
            attempts--;
        }
        return this;
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return Collections.emptyMap();
    }

    public RunsMenuAO filterBy(HeaderColumn header, String group, String ip) {
        SelenideElement createdHeaderButton = $$("th").findBy(cssClass(header.cssClass));
        createdHeaderButton.find(byAttribute("title", "Filter menu")).click();
        switch (header) {
            case PIPELINE:
                inputFilterValue("Filter pipelines", ip);
                $(byXpath(format(".//span[.='%s']/preceding-sibling::span[@class='ant-checkbox']", ip)))
                        .click();
                break;
            case DOCKER_IMAGE:
                inputFilterValue("Filter docker images", group);
                $(byXpath(format(".//span[.='%s']", ip))).parent()
                        .$(byXpath("preceding-sibling::span[@class='ant-checkbox']")).click();
                break;
            default:
                throw new IllegalArgumentException("Could be filtered only by Label of Address");
        }
        $$(byText("OK")).find(visible).click();
        return this;
    }

    public RunsMenuAO resetFiltering(HeaderColumn header) {
        SelenideElement createdHeaderButton = $$("th").findBy(cssClass(header.cssClass));
        createdHeaderButton.find(byAttribute("title", "Filter menu")).click();

        $$(byText("Clear")).find(visible).click();
        return this;
    }

    private void inputFilterValue(String placeholder, String value) {
        $(byClassName("un-table-columns__filter-popover-container"))
                .$$("input").findBy(attribute("placeholder", placeholder))
                .setValue(value);
    }

    public boolean isActiveRun(final String id) {
        return $(tagName("tbody")).shouldBe(visible)
                .findAll(tagName("tr")).findBy(text(id)).is(exist);
    }

    public String getRunIdByTag(final String runTag) {
         return $(tagName("tbody"))
                .shouldBe(visible)
                .findAll(className("ant-table-row"))
                .stream()
                .filter(element -> element.find(byClassName("un-tags__more-label")).exists())
                .filter(element -> {
                        element.find(byClassName("un-tags__more-label")).hover();
                        $(byClassName("un-tags__run-tag")).has(text(runTag.toUpperCase()));
                        return true;
                    }
                )
                .findFirst()
                .orElseThrow(() -> new NoSuchWindowException(format("No such run with tag {%s}.", runTag)))
                .find(byClassName("un-name__original"))
                .getText().replace("pipeline-","");
    }

    public enum HeaderColumn {
        RUN("un-table-columns__run-row-name"),
        PARENT_RUN("un-table-columns__run-row-parent-run"),
        PIPELINE("un-table-columns__run-row-pipeline"),
        DOCKER_IMAGE("un-table-columns__run-row-docker-image"),
        STARTED("un-table-columns__run-row-started"),
        COMPLETED("un-table-columns__run-row-completed"),
        ELAPSED("un-table-columns__run-row-elapsed-time"),
        OWNER("un-table-columns__run-row-owner");

        private String cssClass;

        HeaderColumn(String cssClass) {
            this.cssClass = cssClass;
        }
    }
}
