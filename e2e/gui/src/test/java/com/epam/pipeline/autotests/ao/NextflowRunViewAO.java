/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package com.epam.pipeline.autotests.ao;

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.utils.C;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.Keys;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selectors.byXpath;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.open;
import static com.codeborne.selenide.Selenide.refresh;
import static com.epam.pipeline.autotests.utils.Utils.sleep;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.SECONDS;

/**
 * The page of a run in the Nextflow view (client/src/components/runs/run-details): the Tasks, Configuration, Logs
 * and Launch Command tabs, the processes of the run with the counts of their tasks per status, the table of the
 * tasks of the selected process, and the details of a task. Also the view switch of the title, which the basic run
 * logs page has too.
 *
 * The CSS module classes are matched by the part after "__": the client derives the part before it from the file
 * name, without its first letter for a kebab-case one (client/config/getLocalIdent.js).
 *
 * The task table is a CSS grid without row elements: a cell has the class cp-run-engine-task-cell and its grid row
 * and column in its style, so the rows are read with a script.
 */
public class NextflowRunViewAO implements AccessObject<NextflowRunViewAO> {

    // the tabs by their titles: the menu items of antd 2 do not render their ids
    public static final String TASKS_TAB = "Tasks";
    public static final String CONFIGURATION_TAB = "Configuration";
    public static final String LOGS_TAB = "Logs";
    public static final String LAUNCH_COMMAND_TAB = "Launch Command";
    public static final String TASK_COMMAND_TAB = "Command";
    public static final String TASK_METRICS_TAB = "Metrics";
    public static final String TASK_LOG_TAB = "Task Log";

    // the task table columns, as the keys of tasks-table/index.js name them
    public static final String NAME = "taskId";
    public static final String PROCESS = "taskGroup";
    public static final String TAG = "taskTag";
    public static final String STATUS = "status";
    public static final String STARTED = "startDate";
    public static final String FINISHED = "endDate";

    private static final String READ_TASKS =
            "const rows = {};"
            + "document.querySelectorAll('.cp-run-engine-task-cell').forEach(c => {"
            + "  const row = c.style.gridRowStart, column = c.style.gridColumnStart;"
            + "  (rows[row] = rows[row] || {})[column] = c.innerText.trim();"
            + "});"
            + "return Object.keys(rows).sort((a, b) => a - b).map(r => rows[r]);";

    // the count of each status of a process: the icon of a status has its class (tasks/utilities.js)
    private static final String READ_PROCESSES =
            "const statuses = {'cp-success': 'COMPLETED', 'cp-error': 'FAILED', 'cp-warning': 'ABORTED',"
            + " 'cp-primary': 'RUNNING', 'cp-grey-light': 'CREATED', 'cp-aqua-accent': 'SUBMITTED',"
            + " 'cp-violet': 'CACHED'};"
            + "return [...document.querySelectorAll('.cp-run-engine-tasks-group')].map(g => {"
            + "  const stats = {};"
            + "  g.querySelectorAll('[class*=tasks-group-stats-entry]').forEach(e => {"
            + "    const icon = e.querySelector('i');"
            + "    const status = Object.keys(statuses).find(s => icon && icon.classList.contains(s));"
            + "    stats[status ? statuses[status] : 'UNKNOWN'] = parseInt(e.innerText.trim(), 10);"
            + "  });"
            + "  const name = g.querySelector('[class*=tasks-group-name]');"
            + "  return {name: name ? name.innerText.trim() : '', stats: stats};"
            + "});";

    public static NextflowRunViewAO openRun(final String runId) {
        open(format("%s#/run/%s", C.ROOT_ADDRESS.replaceAll("/+$", "/"), runId));
        return new NextflowRunViewAO();
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return new LinkedHashMap<>();
    }

    // The view switch of the title: "<current> view", hidden while the run has one view only
    public static SelenideElement viewSwitch() {
        return $(byXpath("//*[contains(@class, '__logs-mode-button')]"));
    }

    public NextflowRunViewAO ensureView(final String mode) {
        viewSwitch().shouldBe(visible).shouldHave(text(format("%s view", mode)));
        return this;
    }

    public NextflowRunViewAO switchView(final String mode) {
        viewSwitch().shouldBe(visible).find("a").hover();
        $(byXpath(format("//li[contains(@class, 'ant-dropdown-menu-item') and .//span[normalize-space(text())='%s']]",
                mode))).shouldBe(visible).click();
        return this;
    }

    public static SelenideElement tab(final String title) {
        return $(byXpath(format("//*[contains(@class, 'cp-run-details-tabs') and contains(@class, '__run-tabs')]"
                + "//li[contains(@class, 'ant-menu-item')][.//span[normalize-space(text())='%s']]", title)));
    }

    private static By taskTab(final String title) {
        return byXpath(format(".//*[contains(@class, 'cp-run-details-tabs')]"
                + "//li[contains(@class, 'ant-menu-item')][.//span[normalize-space(text())='%s']]", title));
    }

    public NextflowRunViewAO ensureTabs(final String... keys) {
        $$(byXpath("//*[contains(@class, 'cp-run-details-tabs') and contains(@class, '__run-tabs')]"
                + "//li[contains(@class, 'ant-menu-item')]"))
                .shouldHave(com.codeborne.selenide.CollectionCondition.size(keys.length));
        for (final String key : keys) {
            tab(key).shouldBe(visible);
        }
        return this;
    }

    public NextflowRunViewAO ensureTabSelected(final String key) {
        tab(key).shouldHave(cssClass("ant-menu-item-selected"));
        return this;
    }

    public NextflowRunViewAO openTab(final String key) {
        tab(key).shouldBe(visible).click();
        tab(key).shouldHave(cssClass("ant-menu-item-selected"));
        return this;
    }

    public SelenideElement content() {
        return $("body");
    }

    // The processes of the run: their names and the counts of their tasks per status
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> processes() {
        final Object result = Selenide.executeJavaScript(READ_PROCESSES);
        return result == null ? new ArrayList<>() : (List<Map<String, Object>>) result;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Long> processStats(final String process) {
        final Map<String, Long> stats = new LinkedHashMap<>();
        processes().stream()
                .filter(p -> process.equals(p.get("name")))
                .findFirst()
                .ifPresent(p -> ((Map<String, Object>) p.get("stats"))
                        .forEach((status, count) -> stats.put(status, ((Number) count).longValue())));
        return stats;
    }

    /**
     * Refreshes the page until the processes satisfy the condition: the run sends the events of its tasks once a
     * minute, and the view loads them when the page opens.
     */
    public NextflowRunViewAO waitForProcesses(final Predicate<List<Map<String, Object>>> condition,
                                              final String description, final long timeoutMillis) {
        final long deadline = System.currentTimeMillis() + timeoutMillis;
        while (true) {
            tab(TASKS_TAB).shouldBe(visible);
            sleep(3, SECONDS);
            final List<Map<String, Object>> processes = processes();
            if (condition.test(processes)) {
                return this;
            }
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError(format("The processes of the run are not %s: %s", description, processes));
            }
            sleep(20, SECONDS);
            refresh();
        }
    }

    /**
     * Selects a process: the table shows its tasks then. A click on the selected one unselects it, so the process
     * is clicked only if it is not active yet.
     */
    public NextflowRunViewAO selectProcess(final String process) {
        final SelenideElement group = $(byXpath(format("//*[contains(@class, 'cp-run-engine-tasks-group')]"
                + "[.//*[contains(@class, 'tasks-group-name') and normalize-space(text())='%s']]", process)))
                .shouldBe(visible);
        if (!group.has(cssClass("active"))) {
            group.click();
        }
        group.shouldHave(cssClass("active"));
        sleep(2, SECONDS);
        return this;
    }

    public NextflowRunViewAO filterProcesses(final String filter) {
        final SelenideElement input = $(byXpath("//input[@placeholder='Filter processes']")).shouldBe(visible);
        input.clear();
        input.sendKeys(filter);
        sleep(1, SECONDS);
        return this;
    }

    // The table has no rows and shows no error: an empty answer, not a failed one
    public NextflowRunViewAO ensureNoTasksError() {
        $$(byXpath("//*[contains(@class, '__tasks-info')]//*[contains(@class, 'ant-alert')]"))
                .filterBy(visible)
                .shouldHave(com.codeborne.selenide.CollectionCondition.size(0));
        return this;
    }

    // The rows of the task table: column key -> the text of the cell
    @SuppressWarnings("unchecked")
    public List<Map<String, String>> tasks() {
        sleep(2, SECONDS);
        final Object result = Selenide.executeJavaScript(READ_TASKS);
        return result == null ? new ArrayList<>() : (List<Map<String, String>>) result;
    }

    private SelenideElement header(final String column) {
        return $(byXpath(format("//*[contains(@class, '__cell') and contains(@style, 'header') "
                + "and contains(@style, '%s')]", column)));
    }

    public NextflowRunViewAO sortBy(final String column) {
        header(column).shouldBe(visible).find("span").click();
        return this;
    }

    public NextflowRunViewAO filterByStatus(final String status) {
        header(STATUS).find(byClassName("anticon-filter")).shouldBe(visible).click();
        final SelenideElement popover = $(byXpath("//div[contains(@class, 'ant-popover') "
                + "and not(contains(@class, 'ant-popover-hidden'))][.//*[text()='Task status:']]")).shouldBe(visible);
        popover.find(byXpath(format(".//label[.//span[normalize-space(text())='%s']]", status))).click();
        closePopover();
        return this;
    }

    public NextflowRunViewAO filterByTag(final String tag) {
        header(TAG).find(byClassName("anticon-filter")).shouldBe(visible).click();
        final SelenideElement input = $(byXpath("//input[@placeholder='Filter task']")).shouldBe(visible);
        input.sendKeys(Keys.chord(Keys.CONTROL, "a"), Keys.DELETE);
        input.sendKeys(tag, Keys.ENTER);
        closePopover();
        return this;
    }

    public NextflowRunViewAO resetFilter(final String column) {
        header(column).find(byClassName("anticon-filter")).shouldBe(visible).click();
        // the popovers of both filters stay in the page once opened: the one of the column, by its label
        final String label = STATUS.equals(column) ? "Task status:" : "Task name:";
        $(byXpath(format("//div[contains(@class, 'ant-popover') and not(contains(@class, 'ant-popover-hidden'))]"
                + "[.//*[normalize-space(text())='%s']]//a[normalize-space(text())='Reset filter']", label)))
                .shouldBe(visible).click();
        closePopover();
        return this;
    }

    private void closePopover() {
        $(byXpath("//*[contains(@class, 'cp-run-details-tabs')]")).click();
        sleep(2, SECONDS);
    }

    /**
     * Opens the details of the task that has the tag: a click on its name.
     */
    public TaskDetails openTask(final String tag) {
        final List<Map<String, String>> tasks = tasks();
        final int row = tasks.indexOf(tasks.stream()
                .filter(task -> tag.equals(task.get(TAG)))
                .findFirst()
                .orElseThrow(() -> new AssertionError(format("There is no task with the %s tag: %s", tag, tasks))));
        // the cell of the name, in the grid row of the task (the header is row 1)
        final WebElement cell = Selenide.executeJavaScript(
                "return [...document.querySelectorAll('.cp-run-engine-task-cell')]"
                        + ".find(c => c.style.gridRowStart == arguments[0]"
                        + " && c.style.gridColumnStart == arguments[1]);",
                String.valueOf(row + 2), NAME);
        if (cell == null) {
            throw new AssertionError(format("The name cell of the task with the %s tag is not found", tag));
        }
        $(cell).shouldBe(visible).click();
        return new TaskDetails(this);
    }

    /**
     * The details of a task: a modal with the name of the task and the Command, Metrics and Task Log tabs.
     */
    public static class TaskDetails {

        // the modal that is open: a closed one stays in the page, in a hidden wrapper
        private static final String OPEN_MODAL = "//div[contains(@class, 'ant-modal-wrap') "
                + "and not(contains(@style, 'display: none'))]//*[contains(@class, 'cp-run-engine-task-modal')]";

        private final NextflowRunViewAO parent;

        TaskDetails(final NextflowRunViewAO parent) {
            this.parent = parent;
        }

        public static SelenideElement modal() {
            return $(byXpath(OPEN_MODAL + "//div[contains(@class, 'ant-modal-content')]"));
        }

        public TaskDetails ensureTaskName(final String name) {
            modal().shouldBe(visible).find(byXpath(format(".//b[normalize-space(text())='%s']", name)))
                    .shouldBe(visible);
            return this;
        }

        public TaskDetails ensureTabs(final String... keys) {
            for (final String key : keys) {
                modal().find(taskTab(key)).shouldBe(visible);
            }
            return this;
        }

        public TaskDetails openTab(final String key) {
            modal().find(taskTab(key)).shouldBe(visible).click();
            modal().find(taskTab(key)).shouldHave(cssClass("ant-menu-item-selected"));
            return this;
        }

        public TaskDetails ensureContent(final String expected, final long timeoutMillis) {
            modal().shouldHave(Condition.text(expected), Duration.ofMillis(timeoutMillis));
            return this;
        }

        // The value of a row of the Metrics table: <th>key:</th><td>value</td>
        public String metric(final String key) {
            // the key and the colon are two text nodes of the cell: the cell is matched by its whole text
            return modal().find(byXpath(format(".//tr[th[normalize-space(.)='%s:']]/td", key)))
                    .shouldBe(visible).text().trim();
        }

        /**
         * Waits until the Metrics tab has loaded: it shows either the trace of the task (true) or "No data
         * available." (false), which it shows for an empty trace and for a failed request alike.
         */
        public boolean waitForMetrics(final long timeoutMillis) {
            final By metrics = byXpath(".//tr[th[normalize-space(.)='exit:']]");
            final By noData = byXpath(".//*[contains(@class, 'ant-alert')][contains(normalize-space(.), 'No data available.')]");
            final long deadline = System.currentTimeMillis() + timeoutMillis;
            while (true) {
                if (modal().find(metrics).is(visible)) {
                    return true;
                }
                if (modal().find(noData).is(visible)) {
                    return false;
                }
                if (System.currentTimeMillis() > deadline) {
                    throw new AssertionError(format("The Metrics tab shows neither the trace nor its absence: %s",
                            modal().text()));
                }
                com.epam.pipeline.autotests.utils.Utils.sleep(1, SECONDS);
            }
        }

        public TaskDetails ensureContentMatches(final String regex, final long timeoutMillis) {
            modal().shouldHave(Condition.matchText(regex), Duration.ofMillis(timeoutMillis));
            return this;
        }

        public TaskDetails clickButton(final String title) {
            modal().find(byXpath(format(".//*[self::a or self::button][normalize-space(.)='%s']", title)))
                    .shouldBe(visible).click();
            return this;
        }

        public NextflowRunViewAO close() {
            $(byXpath(OPEN_MODAL + "//button[contains(@class, 'ant-modal-close')]"))
                    .shouldBe(visible).click();
            // antd keeps a closed modal in the page, hidden
            modal().shouldNotBe(visible);
            return parent;
        }
    }
}
