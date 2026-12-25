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

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Driver;
import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.Conditions;
import com.epam.pipeline.autotests.utils.Utils;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.codeborne.selenide.Condition.*;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.*;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.switchTo;
import static com.epam.pipeline.autotests.ao.Primitive.*;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.*;
import static com.epam.pipeline.autotests.utils.C.SSH_CLOUD_REGION;
import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.time.Duration.ofMillis;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.openqa.selenium.By.tagName;
import static org.openqa.selenium.By.className;
import static org.testng.Assert.assertTrue;

public class LogAO implements AccessObject<LogAO> {
    public static final long SSH_LINK_APPEARING_TIMEOUT = C.SSH_APPEARING_TIMEOUT;
    public static final long COMMIT_BUTTON_APPEARING_TIMEOUT = C.COMMIT_APPEARING_TIMEOUT;
    public static final long COMMITTING_TIMEOUT = C.COMMITTING_TIMEOUT;
    public static final long COMPLETION_TIMEOUT = C.COMPLETION_TIMEOUT;
    public static final long BUCKETS_MOUNTING_TIMEOUT = C.BUCKETS_MOUNTING_TIMEOUT;

    private static Condition completed = Condition.or("finished", Status.SUCCESS.reached, Status.STOPPED.reached, Status.FAILURE.reached);
    private static Condition running = Condition.or("running", Status.LOADING.reached, Status.WORKING.reached);

    private final Map<Primitive,SelenideElement> elements = initialiseElements(
            entry(STATUS, $(byClassName("log__run-title"))),
            entry(TITLE, $(byClassName("log__run-title")).find(byClassName("log__pipeline-link"))),
            entry(SSH_LINK, $$(tagName("a")).findBy(exactText("SSH"))),
            entry(COMMIT, $$(tagName("a")).findBy(exactText("COMMIT"))),
            entry(PAUSE, $$(tagName("a")).findBy(exactText("PAUSE"))),
            entry(RESUME, $$(tagName("a")).findBy(exactText("RESUME"))),
            entry(STOP, $$(tagName("a")).findBy(exactText("STOP"))),
            entry(RERUN, $$(tagName("a")).findBy(exactText("RERUN"))),
            entry(ENDPOINT, $(withText("Endpoint")).closest("tr").find("a")),
            entry(INSTANCE, context().find(byXpath(".//*[.//*[text()[contains(.,'Instance')]] and contains(@class, 'ant-collapse')]"))),
            entry(PARAMETERS, context().find(byXpath(".//*[.//*[text()[contains(.,'Parameters')]] and contains(@class, 'ant-collapse')]"))),
            entry(NESTED_RUNS, $(withText("Nested runs:")).closest("tr").find(".log__nested-run")),
            entry(SHARE_WITH, $(withText("Share with:")).closest("tr").find("a")),
            entry(SHOW_TIMINGS, $(byClassName("log__timing-btn")))
    );

    public LogAO waitForCompletion() {
        get(STATUS).shouldBe(completed, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public LogAO waitFor(final Status expectedStatus) {
        get(STATUS).shouldBe(expectedStatus.reached, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public LogAO waitForSshLink() {
        get(SSH_LINK).shouldBe(visible, ofMillis(SSH_LINK_APPEARING_TIMEOUT));
        return this;
    }

    private void openRegionSelector() {
        get(SSH_LINK).parent().find(className("ultizone-url__expander")).click();
    }

    public String getBestRegion() {
        openRegionSelector();
        return $$(className("rc-dropdown-menu-item")).get(0).find("a")
                .text().replace("(best)", "");
    }

    public ShellAO clickOnSelectedRegionLink() {
        openRegionSelector();
        String link = $$(className("ultizone-url__menu-link"))
                .filter(text(SSH_CLOUD_REGION)).first().attr("href");
        return ShellAO.open(link);
    }

    public ShellAO clickOnSshLink() {
        return ShellAO.open(getSshLink());
    }

    public LogAO ssh(final Consumer<ShellAO> shell) {
        shell.accept(clickOnSshLink());
        return this;
    }

    /**
     * Clicks the SSH link, which opens the terminal in a new browser tab, and switches into that tab.
     * Fails if no new tab is opened.
     */
    public ShellAO clickSshLinkInNewTab() {
        get(SSH_LINK).shouldBe(visible).click();
        switchTo().window(1);
        switchTo().frame(0);
        return new ShellAO().waitForFirstPrompt();
    }

    /**
     * Performs the action in the terminal opened by a click on the SSH link, then closes that tab
     * and returns to the run page.
     */
    public LogAO sshInNewTab(final Consumer<ShellAO> shell) {
        final ShellAO terminal = clickSshLinkInNewTab();
        try {
            shell.accept(terminal);
        } finally {
            terminal.closeTab();
        }
        return this;
    }

    /**
     * The MONITOR link of the run page. It appears once the run has a node, and passes the start of the run, and the
     * end of a finished run, as the from/to of the monitor (client/src/components/runs/logs/Log.js
     * renderMonitoringLink).
     */
    public SelenideElement monitorLink() {
        return $$(tagName("a")).findBy(exactText("MONITOR")).shouldBe(visible, ofMillis(SSH_LINK_APPEARING_TIMEOUT));
    }

    public NodeMonitorAO openMonitor() {
        monitorLink().click();
        return new NodeMonitorAO().waitForCharts();
    }

    public LogAO waitForCommitButton() {
        get(COMMIT).shouldBe(visible, ofMillis(COMMIT_BUTTON_APPEARING_TIMEOUT));
        return this;
    }

    public LogAO shouldHaveStatus(Status status) {
        get(STATUS).shouldHave(status.reached, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public LogAO shouldHaveRunningStatus() {
        get(STATUS).shouldHave(running);
        return this;
    }

    public Stream<String> logMessages() {
        $(byClassName("cp-console-output")).shouldBe(visible);
        Utils.scrollElementToPosition(".cp-console-output", 0);
        Set<String> lines = new LinkedHashSet<>();
        boolean keepScrolling = true;
        int offset = 0;
        while (keepScrolling) {
            ElementsCollection messages = $(byClassName("cp-console-output"))
                    .findAll(byClassName("un-task-logs__console-line"));
            keepScrolling = lines.addAll(messages.texts());
            offset += messages.stream().mapToInt(element -> element.getSize().getHeight()).sum();
            Utils.scrollElementToPosition(".cp-console-output", offset);
        }
        return lines.stream();
    }

    public String getSshLink() {
        return get(SSH_LINK).shouldBe(visible).attr("href");
    }

    public LogAO commit(final Consumer<CommitPopup> commit) {
        commit.accept(openCommitDialog());
        return this;
    }

    private CommitPopup openCommitDialog() {
        get(COMMIT).shouldBe(visible).click();
        return new CommitPopup(this);
    }

    public LogAO assertCommittingFinishedSuccessfully() {
        return messageShouldAppear("COMMITTING")
                .messageShouldAppear("COMMIT SUCCEEDED", COMMITTING_TIMEOUT);
    }

    public LogAO assertCommitButtonIsNotVisible() {
        get(COMMIT).shouldNotBe(visible);
        return this;
    }

    public LogAO checkButtonTooltip(Primitive button, String message) {
        context().find(byXpath(format(".//span[.='%s']", button.name()))).hover();
        $(visible(byClassName("ant-popover-inner-content"))).shouldHave(text(message));
        return this;
    }

    public LogAO waitForPauseButton() {
        get(PAUSE).shouldBe(visible, ofMillis(SSH_LINK_APPEARING_TIMEOUT));
        return this;
    }

    public LogAO waitForDisabledButton(Primitive button) {
        context().find(byXpath(format(".//span[.='%s']", button.name())))
                .shouldBe(visible, ofMillis(SSH_LINK_APPEARING_TIMEOUT));
        return this;
    }

    public LogAO clickOnPauseButton() {
        get(PAUSE).shouldBe(visible).click();
        return this;
    }

    public LogAO pause(final String pipelineName) {
        clickOnPauseButton();
        $(byClassName("ause-confirmation__body")).shouldBe(visible);
        ensure(byClassName("ause-confirmation__title"),
                matchText(format("Do you want to pause%s", pipelineName)))
                .sleep(1, SECONDS)
                .click(button(PAUSE.name()));
        return this;
    }

    public LogAO clickOnStopButton() {
        get(STOP).shouldBe(visible).click();
        return this;
    }

    public LogAO ensureButtonDisabled(Primitive button) {
        context().find(byXpath(format(".//span[.='%s']", button.name())))
                .shouldBe(visible)
                .shouldBe(Conditions.disabled);
        return this;
    }

    public LogAO stop(final String pipelineName) {
        clickOnStopButton();
        new ConfirmationPopupAO<>(this)
                .ensureTitleIs(
                        format("Stop %s?", pipelineName))
                .sleep(1, SECONDS)
                .click(button(STOP.name()));
        return this;
    }

    public PipelineRunFormAO clickOnRerunButton() {
        get(RERUN).shouldBe(visible).click();
        return new PipelineRunFormAO();
    }

    public LogAO assertPausingFinishedSuccessfully() {
        return assertPausingStatus().waitForResumeButton();
    }

    public LogAO assertPausingStatus() {
        return messageShouldAppear("PAUSING");
    }

    public LogAO waitForResumeButton() {
        get(RESUME).shouldBe(visible, ofMillis(SSH_LINK_APPEARING_TIMEOUT));
        return this;
    }

    public LogAO resume(final String pipelineName) {
        get(RESUME).shouldBe(visible).click();
        new ConfirmationPopupAO<>(this)
                .ensureTitleContains(format("Do you want to resume %s?", pipelineName))
                .sleep(2, SECONDS)
                .click(button(RESUME.name()));
        return this;
    }

    public LogAO assertResumingFinishedSuccessfully() {
        return messageShouldAppear("RESUMING").waitForPauseButton();
    }

    public LogAO waitForEndpointLink() {
        get(ENDPOINT).shouldBe(visible, ofMillis(SSH_LINK_APPEARING_TIMEOUT));
        return this;
    }

    public ToolPageAO clickOnEndpointLink() {
        String endpoint = getEndpointLink();
        get(ENDPOINT).click();
        switchTo().window(1);
        return new ToolPageAO(endpoint);
    }

    public ToolPageAO clickOnEndpointLink(String link) {
        String endpoint = getEndpointLink(link);
        $(byXpath(format(".//a[.='%s']", link))).click();
        switchTo().window(1);
        return new ToolPageAO(endpoint);
    }

    public String getEndpointLink() {
        return get(ENDPOINT).shouldBe(visible).attr("href");
    }

    public String getEndpointName() {
        return get(ENDPOINT).shouldBe(visible).text();
    }

    public String getEndpointLink(String link){
        return $(withText("Endpoint")).closest("tr").$(byXpath(format(".//a[.='%s']", link)))
                .shouldBe(visible).attr("href");
    }

    public LogAO checkEndpointLink(String endpoint, String link) {
        System.out.printf("%s  ;  %s/n", $(withText(endpoint)).getAttribute("href"), link);
        return ensure(withText(endpoint), attribute("href", link));
    }

    public LogAO waitForNestedRunsLink() {
        long startTime = currentTimeMillis();
        while(!get(NESTED_RUNS).exists() &&
                (currentTimeMillis()-startTime) < SSH_LINK_APPEARING_TIMEOUT) {
            ensure(STATUS, not(completed));
            sleep(20, SECONDS);
        }
        return this;
    }

    public LogAO clickOnNestedRunLink() {
        get(NESTED_RUNS).click();
        return this;
    }

    public String getNestedRunID(int childNum) {
        return $(withText("Nested runs:")).closest("tr")
                .find(byXpath(format("td/div[2]/a[%s]/b", childNum))).getText();
    }

    public LogAO waitForNestedRunWorking(String childRunID) {
        $(byAttribute("href", format("#/run/%s", childRunID)))
                .$(byXpath(".//i[contains(@class, 'anticon')]"))
                .shouldBe(cssClass("anticon-play-circle-o"), ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public LogAO shareWithGroup(final String groupName) {
        click(SHARE_WITH);
        new ShareWith().addGroupToShare(groupName);
        return this;
    }

    public LogAO shareWithUser(final String userName, boolean sshConnection) {
        click(SHARE_WITH);
        new ShareWith().addUserToShare(userName, sshConnection);
        return this;
    }

    public LogAO setEnableSShConnection(final String name) {
        click(SHARE_WITH);
        new ShareWith().selectEnableSShConnection(name);
        return this;
    }

    public LogAO removeShareUserGroup(final String name) {
        click(SHARE_WITH);
        new ShareWith().removeUserFromShare(name);
        return this;
    }

    public LogAO validateShareLink(final String link) {
        get(SHARE_WITH).shouldHave(text(link));
        return this;
    }

    public LogAO validateException(final String exception) {
        $(byClassName("ant-alert-message")).shouldHave(text(exception));
        return this;
    }

    public LogAO waitForLog(final String message) {
        for (int i = 0; i < 70; i++) {
            refresh();
            sleep(10, SECONDS);
            if ($(log()).shouldBe(visible).is(matchText(message))) {
                break;
            }
            sleep(10, SECONDS);
        }
        return this;
    }

    public LogAO waitForTask(final String task) {
        $(taskWithName(task)).shouldBe(visible, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public LogAO waitForTaskStatus(final String task, Status status) {
        $(taskWithName(task)).shouldBe(status.reached, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }

    public LogAO instanceParameters(final Consumer<InstanceParameters> action) {
        expandTab(INSTANCE);
        action.accept(new InstanceParameters());
        return this;
    }

    public LogAO waitForIP() {
        expandTab(INSTANCE);
        new InstanceParameters().get(IP).shouldBe(exist, ofMillis(COMPLETION_TIMEOUT));
        return this;
    }


    public LogAO clickMountBuckets() {
        waitForMountBuckets().closest("a").click();
        ensure(byXpath(".//div[contains(@class,'cp-console-output')]/div[contains(@class,'un-task-logs__console-line')]"),
                        exist);
        return this;
    }


    public String getParameterValue(final String name) {
        expandTab(INSTANCE);
        return $(InstanceParameters.parameterWithName(name)).text();
    }

    /**
     * @deprecated Use {@link #configurationParameter(String, String)} instead
     * @see #configurationParameter(String, String)
     */
    public LogAO ensureParameterIsPresent(String name, String value) {
        $(parameterWithName(name, value)).shouldBe(visible);
        return this;
    }

    public LogAO ensureOnOfManyParametersIsPresent(String name, List<String> values) {
        for (String value : values) {
            if ($(parameterWithName(name, value)).is(visible)) {
                return this;
            }
        }
        screenshot("ParametersNoPresent");
        throw new AssertionError("Valid parameter value is absent.");
    }

    public LogAO ensureParameterIsNotPresent(String name) {
        if (!get(PARAMETERS).exists()) {
            return this;
        }
        ensure(byXpath(format(
                ".//tr[.//td[contains(@class, 'log__task-parameter-name') " +
                        "and contains(.//text(), '%s')]]", name)), not(Condition.exist));
        return this;
    }

    /**
     * Selects entry of a parameters panel on a run page.
     *
     * Pay attention there is no need to add any colon, use clean {@code name} and {@code value}.
     * @return Qualifier of a parameter with such {@code name} and {@code value}.
     */
    public static By configurationParameter(final String name, final String value) {
        return byXpath(format(".//*/*[normalize-space(translate(., ' \t\n', '   ')) = '%s:%s']", name, value));
    }

    public LogAO validateRunTitle(String title) {
        return ensure(TITLE, text(title));
    }

    public SelenideElement waitForMountBuckets() {
        return $(byXpath(".//*[contains(@class, 'ant-menu-item') and .//*[contains(., 'MountDataStorages')]]//*[contains(@class, 'anticon')]"))
                .shouldBe(visible, ofMillis(BUCKETS_MOUNTING_TIMEOUT))
                .shouldBe(not(cssClass("cp-runs-table-icon-blue")), ofMillis(BUCKETS_MOUNTING_TIMEOUT));
    }

    public static By runId() {
        return byXpath(".//h1[contains(@class, 'log__run-title')]//*[contains(@class, 'cp-run-name editable')]");
    }

    public static By pipelineLink() {
        return byXpath(".//h1[contains(@class, 'log__run-title')]//*[@class = 'log__pipeline-link']");
    }

    public static By detailsWithLabel(final String label) {
        Objects.requireNonNull(label);
        return byXpath(format(".//tr[.//th[normalize-space(text()) = '%s:']]//td", label));
    }

    public static By taskList() {
        return byXpath(".//ul[contains(@class, 'log__task-list')]");
    }

    public static By task() {
        return Combiners.confine(tagName("li"), taskList(), "task");
    }

    public static By taskWithName(final String name) {
        Objects.requireNonNull(name);
        final By taskQualifier = byXpath(format(".//li[contains(., '%s')]", name));
        return Combiners.confine(taskQualifier, taskList(), format("task with name %s", name));
    }

    public LogAO clickTaskWithName(final String name) {
        click(taskWithName(name));
        $(byXpath(".//div[contains(@class,'cp-console-output')]/div[contains(@class,'un-task-logs__console-line')]"))
                .shouldBe(exist, ofMillis(SSH_LINK_APPEARING_TIMEOUT));
        return this;
    }

    public static By parameterWithName(final String name, final String value) {
        Objects.requireNonNull(name);
        return byXpath(format(
                ".//tr[.//td[contains(@class, 'log__task-parameter-name') and contains(.//text(), '%s')] and " +
                ".//td[contains(., '%s')]]", name, value));
    }

    private SelenideElement cpCapLimitMountsParameter(String storage) {
        return $(byText("CP_CAP_LIMIT_MOUNTS")).$(By.xpath("following::td"))
                .shouldHave(text(storage));
    }

    public LogAO checkMountLimitsParameter(String...storages) {
        Arrays.stream(storages).forEach(this::cpCapLimitMountsParameter);
        return this;
    }

    public StorageContentAO openStorageFromLimitMountsParameter(String storage) {
        cpCapLimitMountsParameter(storage).click();
        return new StorageContentAO();
    }

    public static By log() {
        $(byXpath(".//div[contains(@class,'cp-console-output')]/div[contains(@class,'un-task-logs__console-line')]"))
                .shouldBe(exist);
        return byClassName("cp-console-output");
    }

    public LogAO logContainsMessage(Set<String> logMess, final String message) {
        assertTrue(logMess.stream().anyMatch(mes -> mes.contains(message)), format("Message '%s' isn't contained in log", message));
        return this;
    }

    public LogAO logNotContainsMessage(Set<String> logMess, final String message) {
        assertTrue(logMess.stream().noneMatch(mes -> mes.contains(message)), format("Message '%s' is contained in log", message));
        return this;
    }

    public LogAO checkAvailableStoragesCount(Set<String> logMess, int count) {
        String str = logMess.stream().filter(Pattern.compile("\\d+ available storage\\(s\\)\\. Checking mount options\\.")
                        .asPredicate()).findFirst().toString();
        Matcher matcher = Pattern.compile(" \\d* ").matcher(str);
        assertTrue(matcher.find(), "Available storages were not found.");
        int res = Integer.parseInt(matcher.group().replace(" ", ""));
        assertTrue(res >= count,
               format("Available storages count (actual %s) should be more or equal %s", res, count));
        return this;
    }

    public static By logMessage(final String text) {
        Objects.requireNonNull(text);
        final String messageClass = "un-task-logs__console-line";
        final By messageQualifier = byXpath(format(
                ".//*[contains(concat(' ', @class, ' '), ' %s ') and .//*[contains(., \"%s\")]]",
                messageClass, text
        ));
        return Combiners.confine(messageQualifier, log(), format("log message with text {%s}", text));
    }

    public static By timeInfo(final String label) {
        Objects.requireNonNull(label);
        return byXpath(format(
            ".//*[@class = 'task-link__time-info' and contains(.//text(), '%s')]",
            label
        ));
    }

    public static Condition containsMessage(final String text) {
        Objects.requireNonNull(text);
        return new Condition(format("contains message {%s}", text)) {

            private static final String container = ".cp-console-output";
            private final By message = logMessage(text);

            @Override
            public boolean apply(Driver driver, final WebElement log) {
                boolean seen = $(log).find(message).is(visible);
                if (!seen) {
                    final Set<String> lines = new LinkedHashSet<>();
                    boolean keepScrolling = true;
                    int offset = 0;
                    Utils.scrollElementToPosition(container, 0);
                    while (!seen && keepScrolling) {
                        final ElementsCollection messages = $(container).findAll(byClassName("un-task-logs__console-line"));
                        seen = $(message).is(visible);
                        keepScrolling = lines.addAll(messages.texts());
                        offset += messages.stream().mapToInt(element -> element.getSize().getHeight()).sum();
                        Utils.scrollElementToPosition(container, offset);
                    }
                }
                return seen;
            }
        };
    }

    public static Condition containsMessages(final String... texts) {
        Objects.requireNonNull(texts);
        return new Condition("contains messages") {

            private final List<String> missingMessages = new ArrayList<>();

            @Override
            public boolean apply(Driver driver, final WebElement logElement) {
                Arrays.stream(texts)
                        .map(String::trim)
                        .filter(expectedText -> !containsMessage(expectedText).apply(driver, logElement))
                        .forEach(missingMessages::add);
                return missingMessages.isEmpty();
            }

            public String actualValue(final WebElement logElement) {
                final String allMissingMessages = String.join("\n", missingMessages);
                return format("Following messages wasn't found in log:%n%s", allMissingMessages);
            }
        };
    }

    public static class InstanceParameters implements AccessObject<InstanceParameters> {
        private final Map<Primitive, SelenideElement> elements = initialiseElements(
                entry(TYPE, context().find(parameterWithName("Node type"))),
                entry(DISK, context().find(parameterWithName("Disk"))),
                entry(IMAGE, context().find(parameterWithName("Docker image"))),
                entry(DEFAULT_COMMAND, context().find(parameterWithName("Cmd template"))),
                entry(TIMEOUT, context().find(parameterWithName("Timeout"))),
                entry(PRICE_TYPE, context().find(parameterWithName("Price type"))),
                entry(IP, context().find(parameterWithName("IP"))),
                entry(NODE_IMAGE, context().find(parameterWithName("Node image")))
        );

        public static By parameterWithName(final String name) {
            final String parameterName = "log__node-parameter-name";
            final String parameterValue = "log__node-parameter-value";
            return byXpath(format(
                ".//*[contains(@class, '%s') and text() = '%s']/following-sibling::*[contains(@class, '%s')]",
                parameterName, name, parameterValue
            ));
        }

        public static String getParameterValueLink(final String name) {
            final String parameterValue = $(parameterWithName(name)).text();
            return $$(byCssSelector("a")).find(text(parameterValue)).attr("href");
        }

        @Override
        public Map<Primitive, SelenideElement> elements() {
            return elements;
        }
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return elements;
    }

    public enum Status {
        SUCCESS("cp-runs-table-icon-green"),
        FAILURE("cp-runs-table-icon-red"),
        STOPPED("cp-runs-table-icon-yellow"),
        WORKING("cp-runs-table-icon-blue"),
        LOADING("anticon-loading"),
        PAUSED("anticon-pause-circle-o");

        public final Condition reached;

        Status(String iconClass) {
            this.reached = new Condition("status " + this.name()) {
                @Override
                public boolean apply(Driver driver, final WebElement element) {
                    return $(element).find(byXpath(".//i[contains(@class, 'anticon')]"))
                            .has(cssClass(iconClass));
                }

                public String actualValue(Driver driver, final WebElement element) {
                    return Arrays.stream(Status.values())
                                 .filter(status -> status.reached.apply(driver, element))
                                 .findFirst()
                                 .map(Enum::toString)
                                 .orElse("UNKNOWN");
                }

                @Override
                public String toString() {
                    return iconClass;
                }
            };
        }
    }

    public static class ShareWith implements AccessObject<ShareWith> {
        private final Map<Primitive, SelenideElement> elements = initialiseElements(
                entry(ADD_USER, context().find(byCssSelector(".anticon-user-add")).closest("button")),
                entry(ADD_GROUP, context().find(byCssSelector(".anticon-usergroup-add")).closest("button")),
                entry(OK, context().find(button("OK")))
        );

        public void addGroupToShare(final String groupName) {
            click(ADD_GROUP);
            SelenideElement selectGroupPopup = Utils.getPopupByTitle("Select group");
            setValue(selectGroupPopup.$(byClassName("ant-select-search__field")), groupName);
            $(byClassName("ant-select-dropdown-menu")).$(byText(groupName)).click();
            selectGroupPopup.find(button("OK")).shouldBe(visible).click();
            click(OK);
        }

        public void addUserToShare(final String userName, boolean sshConnection) {
            click(ADD_USER);
            SelenideElement selectUserPopup = Utils.getPopupByTitle("Select user");
            setValue(selectUserPopup.$(byClassName("ant-select-search__field")), userName);
            $(byClassName("ant-select-dropdown-menu")).$(byText(userName)).click();
            selectUserPopup.find(button("OK")).shouldBe(visible).click();
            if (sshConnection) {
                checkEnableSShConnection(userName);
            }
            click(OK);
        }

        public void selectEnableSShConnection(final String name) {
            checkEnableSShConnection(name);
            click(OK);
        }

        public void checkEnableSShConnection(final String userName) {
            $(byXpath(".//div[@class='ant-table-content']")).$$(byText(userName)).first().closest("td")
                    .find(By.xpath("following-sibling::td[.='Enable SSH connection']")).parent().click();
        }

        public void removeUserFromShare(final String userName) {
            context().$(byXpath(".//div[@class='ant-table-content']")).$$(byText(userName)).first().parent().parent()
                    .parent().find("button").shouldBe(visible).click();
            click(OK);
        }

        @Override
        public SelenideElement context() {
            return Utils.getPopupByTitle("Share with users and groups");
        }

        @Override
        public Map<Primitive, SelenideElement> elements() {
            return elements;
        }
    }
}
