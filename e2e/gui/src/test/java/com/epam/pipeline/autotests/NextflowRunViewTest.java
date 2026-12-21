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
package com.epam.pipeline.autotests;

import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.ao.NextflowRunViewAO;
import com.epam.pipeline.autotests.ao.NextflowRunViewAO.TaskDetails;
import com.epam.pipeline.autotests.mixins.Authorization;
import com.epam.pipeline.autotests.mixins.Tools;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.PlatformApi;
import com.epam.pipeline.autotests.utils.TestCase;
import com.epam.pipeline.autotests.utils.Utils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selectors.byXpath;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.open;
import static com.codeborne.selenide.Selenide.refresh;
import static com.codeborne.selenide.WebDriverRunner.url;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.CONFIGURATION_TAB;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.FINISHED;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.LAUNCH_COMMAND_TAB;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.LOGS_TAB;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.NAME;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.STARTED;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.STATUS;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.TAG;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.TASKS_TAB;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.TASK_COMMAND_TAB;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.TASK_LOG_TAB;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.TASK_METRICS_TAB;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.openRun;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.tab;
import static com.epam.pipeline.autotests.ao.NextflowRunViewAO.viewSwitch;
import static com.epam.pipeline.autotests.ao.Primitive.RUN_CAPABILITIES;
import static com.epam.pipeline.autotests.utils.Utils.sleep;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.MINUTES;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * The Nextflow run view of the run logs form (UI test cases docs/testcases/UI/Runs/5159). A run of the Nextflow tool
 * with the NF_EVENT_HANDLER capability runs a pipeline of two processes, ALIGN (three tasks, the one of sample3
 * fails) and REPORT; the view shows its processes, tasks and task details, which nf-weblog-handler of the run sends
 * to the API and syncs to the storage of the class.
 *
 * The class adds the capability to launch.capabilities and sets launch.run.sync.runtime.data for the run of the
 * pipeline, and puts both back afterwards.
 */
public class NextflowRunViewTest
        extends AbstractSeveralPipelineRunningTest
        implements Authorization, Tools {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CAPABILITIES_PREFERENCE = "launch.capabilities";
    private static final String SYNC_PREFERENCE = "launch.run.sync.runtime.data";
    private static final String CAPABILITY = "NF_EVENT_HANDLER";
    private static final String WORKDIR = "/common/e2e-nextflow";
    // the work directory of the tasks: CP_NF_WORKDIR of the image, $ANALYSIS_DIR/work
    private static final String NF_WORK = "/common/analysis/work";
    private static final String ALIGN = "ALIGN";
    private static final String REPORT = "REPORT";
    // the run pulls the image, sets up the SGE cluster of the image and starts Nextflow before the first task
    private static final long FIRST_TASKS_TIMEOUT = MINUTES.toMillis(25);
    private static final long RUN_COMPLETION_TIMEOUT = MINUTES.toMillis(30);
    private static final long TASK_FILES_TIMEOUT = MINUTES.toMillis(3);

    // DSL2: the Nextflow of the image (26.10) has no DSL1. The ALIGN task of sample3 fails, and the run goes on
    private static final String PIPELINE = String.join("\n",
            "process ALIGN {",
            "    tag \"$s\"",
            "    errorStrategy 'ignore'",
            "    input:",
            "    val s",
            "    output:",
            "    val s",
            "    script:",
            "    \"\"\"",
            "    echo \"aligning $s\"",
            "    echo \"warning for $s\" >&2",
            "    sleep 60",
            "    [ \"$s\" != \"sample3\" ]",
            "    \"\"\"",
            "}",
            "process REPORT {",
            "    tag \"all\"",
            "    input:",
            "    val all",
            "    script:",
            "    \"\"\"",
            "    echo \"report for $all\"",
            "    \"\"\"",
            "}",
            "workflow {",
            "    REPORT(ALIGN(channel.of('sample1', 'sample2', 'sample3')).collect())",
            "}",
            "");

    private final String registry = C.DEFAULT_REGISTRY;
    private final String group = C.DEFAULT_GROUP;
    private final String nextflowTool = C.NEXTFLOW_TOOL;
    private final String testingTool = C.TESTING_TOOL_NAME;
    private final String priceType = C.DEFAULT_INSTANCE_PRICE_TYPE;
    private final String storage = format("e2e-nextflow-view-%s", Utils.randomSuffix());

    private JsonNode capabilitiesPreference;
    private JsonNode syncPreference;
    private boolean syncPreferenceCreated;
    private boolean capabilitiesChanged;
    private String nextflowRunId;

    @BeforeClass
    public void prepareNextflowRunView() throws IOException {
        open(C.ROOT_ADDRESS);
        library().createStorage(storage);
        final JsonNode storageEntity = PlatformApi.get(format("datastorage/findByPath?id=%s", storage));
        final String storagePath = format("%s://%s", scheme(storageEntity.path("type").asText()),
                storageEntity.path("path").asText().replaceAll("^/+|/+$", ""));

        capabilitiesPreference = PlatformApi.get(format("preferences/%s", CAPABILITIES_PREFERENCE));
        final ObjectNode capabilities = (ObjectNode) JSON.readTree(capabilitiesPreference.path("value").asText("{}"));
        capabilities.set(CAPABILITY, JSON.readTree(String.join("",
                "{\"description\": \"Enables Nextflow WebLog event handler.\",",
                " \"commands\": [\"[ -f /opt/nf-weblog-handler/nf-weblog-handler.sh ] && ",
                "/opt/nf-weblog-handler/nf-weblog-handler.sh --start --enable-runtime-data ",
                "-p $CP_NF_WEBLOG_HANDLER_PORT || exit 1\"],",
                " \"params\": {\"CP_SYNC_TO_STORAGE_BATCH_MODE\": \"1\", \"CP_RUN_ENGINE_TYPE\": \"NEXTFLOW\",",
                " \"CP_NF_WEBLOG_HANDLER_ENABLED\": \"1\", \"CP_NF_WEBLOG_HANDLER_PORT\": \"8080\",",
                " \"CP_NF_WEBLOG_HANDLER_LOG_FILE\": \"/var/log/nf_weblog_handler.log\"}}")));
        savePreference(capabilitiesPreference, capabilities.toString());
        capabilitiesChanged = true;

        final String syncValue = JSON.writeValueAsString(JSON.readTree(format(String.join("",
                "{\"syncTimeout\": 60, \"data\": {",
                "\"NF_TRACE\": {\"runFolderPathPrefix\": \"%1$s/nextflow-runs\", \"dataPathPrefix\": \"trace\"},",
                "\"NF_TASK\": {\"runFolderPathPrefix\": \"%1$s/nextflow-runs\", \"dataPathPrefix\": \"tasks\",",
                " \"evalType\": \"HASH\"}}}"), storagePath)));
        // the API answers a preference that is not set with its default, a null value: that one is created for the
        // class and deleted afterwards
        final Optional<JsonNode> existing = PlatformApi.find(format("preferences/%s", SYNC_PREFERENCE))
                .filter(p -> !p.isNull() && p.has("name"))
                .filter(p -> !p.path("value").isNull() && !p.path("value").asText().trim().isEmpty());
        if (existing.isPresent()) {
            syncPreference = existing.get();
            savePreference(syncPreference, syncValue);
        } else {
            final ObjectNode created = JSON.createObjectNode()
                    .put("name", SYNC_PREFERENCE)
                    .put("type", "OBJECT")
                    .put("preferenceGroup", "Launch")
                    .put("visible", false);
            syncPreferenceCreated = true;
            savePreference(created, syncValue);
        }
        // the GUI loads the preferences when the page loads: the launch form lists the capability after a reload
        refresh();
    }

    @AfterClass(alwaysRun = true)
    public void restoreNextflowRunView() {
        final List<Runnable> steps = new ArrayList<>();
        steps.add(() -> open(C.ROOT_ADDRESS));
        // the Nextflow run syncs to the storage of the class while it goes on: it is stopped before the storage is
        // removed (stopRuns of the superclass runs after this method)
        steps.add(this::stopRuns);
        if (capabilitiesChanged) {
            steps.add(() -> savePreference(capabilitiesPreference, capabilitiesPreference.path("value").asText()));
        }
        if (syncPreferenceCreated) {
            steps.add(() -> PlatformApi.call("DELETE", format("preferences/%s", SYNC_PREFERENCE), null));
        } else if (syncPreference != null) {
            steps.add(() -> savePreference(syncPreference, syncPreference.path("value").asText()));
        }
        steps.add(() -> Utils.removeStorages(this, storage));
        AssertionError failure = null;
        for (final Runnable step : steps) {
            try {
                step.run();
            } catch (RuntimeException | AssertionError e) {
                System.out.printf("Restore of the Nextflow run view class failed: %s%n", e.getMessage());
                failure = failure == null ? new AssertionError(e.getMessage(), e) : failure;
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    @Test
    @TestCase(value = {"5159_1"})
    public void nextflowRunOpensInTheNextflowView() {
        tools()
                .perform(registry, group, nextflowTool, tool -> tool.settings().runWithCustomSettings())
                .selectRunCapability(CAPABILITY)
                .ensureRunCapabilities(CAPABILITY)
                .setStartIdle(false)
                .setCommand(pipelineCommand())
                .setPriceType(priceType)
                .withoutMounts()
                .launch(this);
        nextflowRunId = getLastRunId();

        final NextflowRunViewAO view = openRun(nextflowRunId)
                .ensureView("nextflow")
                .ensureTabs(TASKS_TAB, CONFIGURATION_TAB, LOGS_TAB, LAUNCH_COMMAND_TAB)
                .ensureTabSelected(TASKS_TAB)
                // the three ALIGN tasks, while the run goes on
                .waitForProcesses(processes -> tasksOf(processes, ALIGN) == 3, "3 ALIGN tasks", FIRST_TASKS_TIMEOUT)
                .selectProcess(ALIGN);
        // the table lists the tasks in its own default order, not by tag
        assertEquals(sorted(column(view.tasks(), TAG), false), Arrays.asList("sample1", "sample2", "sample3"),
                "the tags of the ALIGN tasks");

        waitForRunStatus(nextflowRunId, "SUCCESS", RUN_COMPLETION_TIMEOUT);
        openRun(nextflowRunId)
                .waitForProcesses(processes -> tasksOf(processes, REPORT) == 1
                        && processStatsOf(processes, ALIGN).getOrDefault("COMPLETED", 0L) == 2,
                        "finished", MINUTES.toMillis(5));
        assertEquals(view.processStats(ALIGN).get("COMPLETED"), Long.valueOf(2), "completed ALIGN tasks");
        assertEquals(view.processStats(ALIGN).get("FAILED"), Long.valueOf(1), "failed ALIGN tasks");
        assertEquals(view.processStats(REPORT).get("COMPLETED"), Long.valueOf(1), "completed REPORT tasks");

        final List<Map<String, String>> tasks = view.selectProcess(ALIGN).tasks();
        assertEquals(tasks.size(), 3, format("ALIGN tasks: %s", tasks));
        for (final Map<String, String> task : tasks) {
            final String expectedStatus = "sample3".equals(task.get(TAG)) ? "FAILED" : "COMPLETED";
            assertEquals(task.get(STATUS), expectedStatus, format("the status of %s", task));
            // the ## column shows the task name without its process: "ALIGN (sample1)" is sample1
            assertEquals(task.get(NAME), task.get(TAG), format("the name of %s", task));
            assertFalse(task.getOrDefault(STARTED, "").isEmpty(), format("the start date of %s", task));
            assertFalse(task.getOrDefault(FINISHED, "").isEmpty(), format("the finish date of %s", task));
        }

        view.openTab(CONFIGURATION_TAB);
        view.content().shouldHave(text("CP_RUN_ENGINE_TYPE")).shouldHave(text("NEXTFLOW"));
        // the tasks of the run, as the basic view lists them: the platform's and the run's own one
        view.openTab(LOGS_TAB);
        view.content()
                .shouldHave(text("InitializeEnvironment"))
                .shouldHave(text(format("pipeline-%s", nextflowRunId)));

        view.switchView("basic");
        viewSwitch().shouldHave(text("basic view"));
        tab(TASKS_TAB).shouldNot(exist);
        basicViewTitle(nextflowRunId).shouldBe(visible);
        view.switchView("nextflow")
                .ensureView("nextflow")
                .ensureTabs(TASKS_TAB, CONFIGURATION_TAB, LOGS_TAB, LAUNCH_COMMAND_TAB);
    }

    @Test(dependsOnMethods = {"nextflowRunOpensInTheNextflowView"})
    @TestCase(value = {"5159_2"})
    public void nextflowTaskDetailsShowCommandLogAndMetrics() {
        final NextflowRunViewAO view = openRun(nextflowRunId)
                .waitForProcesses(processes -> tasksOf(processes, ALIGN) == 3, "3 ALIGN tasks", MINUTES.toMillis(2))
                .selectProcess(ALIGN);
        final TaskDetails details = view.openTask("sample1")
                .ensureTaskName("ALIGN (sample1)")
                .ensureTabs(TASK_COMMAND_TAB, TASK_METRICS_TAB, TASK_LOG_TAB)
                .openTab(TASK_COMMAND_TAB)
                // the work directory of the task: <work>/<2 hex>/<30 hex>
                .ensureContentMatches(format("Working directory:\\s*%s/[0-9a-f]{2}/[0-9a-f]{30}", NF_WORK),
                        TASK_FILES_TIMEOUT)
                .ensureContent("echo \"aligning sample1\"", TASK_FILES_TIMEOUT)
                .openTab(TASK_LOG_TAB)
                .ensureContent("aligning sample1", TASK_FILES_TIMEOUT)
                .ensureContent("warning for sample1", TASK_FILES_TIMEOUT);
        downloadCurrentLog(details, "aligning sample1");
        details.openTab(TASK_METRICS_TAB);
        assertEquals(details.metric("exit"), "0", "the exit code of sample1");
        assertTrue(Long.parseLong(details.metric("realtime")) >= SECONDS.toMillis(60),
                format("the realtime of sample1: %s", details.metric("realtime")));
        // The log of the failed task is there. Its metrics may be not: Nextflow writes the trace of a task
        // (.command.trace) only when the task succeeds, up to 26.10 at least (nxf_trace of its .command.run stops on
        // the exit code of the script). Either the trace or "No data available." is shown
        final TaskDetails failed = details.close()
                .openTask("sample3")
                .ensureTaskName("ALIGN (sample3)")
                .openTab(TASK_LOG_TAB)
                .ensureContent("warning for sample3", TASK_FILES_TIMEOUT)
                .openTab(TASK_METRICS_TAB);
        final boolean failedMetrics = failed.waitForMetrics(TASK_FILES_TIMEOUT);
        if (failedMetrics) {
            assertEquals(failed.metric("exit"), "1", "the exit code of sample3");
        }
        failed.close();
        // The tab shows "No data available." for a failed request too: the API reads the trace of the failed task,
        // and the tab shows what it answers
        final Map<String, String> hashes = taskHashes(nextflowRunId);
        final JsonNode trace = PlatformApi.call("POST", format("run/%s/runtime/data?type=NF_TASK", nextflowRunId),
                format("{\"hash\": \"%s\", \"type\": \"trace\"}", hashes.get("sample3"))).path("payload");
        final String traceContent = trace.path("data").path("content").asText("").trim();
        assertEquals(!traceContent.isEmpty(), failedMetrics,
                format("the Metrics tab of sample3 (%s) and its trace: '%s'",
                        failedMetrics ? "the trace" : "No data available.", traceContent));

        // the task files in the storage of the class: a folder per task hash, the last task (REPORT) included
        final String storageId = PlatformApi.get(format("datastorage/findByPath?id=%s", storage)).path("id").asText();
        assertTrue(taskFiles(storageId, hashes.get("sample1"))
                        .containsAll(Arrays.asList(".command.out", ".command.err", ".command.sh")),
                format("the files of sample1: %s", taskFiles(storageId, hashes.get("sample1"))));
        assertTrue(taskFiles(storageId, hashes.get("all")).containsAll(Arrays.asList(".command.sh", ".command.log")),
                format("the files of the REPORT task: %s", taskFiles(storageId, hashes.get("all"))));
    }

    @Test(dependsOnMethods = {"nextflowRunOpensInTheNextflowView"})
    @TestCase(value = {"5159_3"})
    public void nextflowTasksCanBeFilteredAndSorted() {
        final NextflowRunViewAO view = openRun(nextflowRunId)
                .waitForProcesses(processes -> tasksOf(processes, ALIGN) == 3, "3 ALIGN tasks", MINUTES.toMillis(2))
                .selectProcess(ALIGN);
        assertEquals(view.tasks().size(), 3, "ALIGN tasks");

        view.filterByStatus("FAILED");
        assertEquals(column(view.tasks(), TAG), Arrays.asList("sample3"), "FAILED tasks");
        view.resetFilter(STATUS);
        assertEquals(view.tasks().size(), 3, "ALIGN tasks without a filter");

        view.filterByTag("sample2");
        assertEquals(column(view.tasks(), TAG), Arrays.asList("sample2"), "the tasks of the sample2 tag");
        view.filterByTag("ple");
        assertEquals(view.tasks().size(), 3, "the tasks of a part of the tag");
        // a quote is a part of the value to find, not of the query
        view.filterByTag("'");
        $(byText("Loading tasks...")).shouldNot(exist);
        assertEquals(view.tasks().size(), 0, "the tasks of a tag with a quote");
        // no task, and no error: the table says it has no data
        view.ensureNoTasksError();
        $(byText("No data available.")).shouldBe(visible);
        view.resetFilter(TAG);
        assertEquals(view.tasks().size(), 3, "ALIGN tasks without a filter");

        // the tags differ, unlike the dates of the ALIGN tasks, which start together: the order is checked by them
        view.sortBy(TAG);
        assertEquals(column(view.tasks(), TAG), Arrays.asList("sample1", "sample2", "sample3"), "sorted by tag");
        view.sortBy(TAG);
        assertEquals(column(view.tasks(), TAG), Arrays.asList("sample3", "sample2", "sample1"),
                "sorted by tag, descending");
        // a third click removes the sorting
        view.sortBy(TAG);

        view.sortBy(STARTED);
        final List<String> ascending = column(view.tasks(), STARTED);
        assertEquals(ascending, sorted(ascending, false), "sorted by the start date, ascending");
        view.sortBy(STARTED);
        final List<String> descending = column(view.tasks(), STARTED);
        assertEquals(descending, sorted(descending, true), "sorted by the start date, descending");
        view.sortBy(FINISHED);
        final List<String> finished = column(view.tasks(), FINISHED);
        assertEquals(finished, sorted(finished, false), "sorted by the finish date, ascending");

        view.selectProcess(REPORT);
        assertEquals(column(view.tasks(), TAG), Arrays.asList("all"), "REPORT tasks");

        view.filterProcesses("ALI");
        assertEquals(view.processes().stream().map(p -> p.get("name")).collect(Collectors.toList()),
                Arrays.asList(ALIGN), "the processes of the ALI filter");
    }

    @Test
    @TestCase(value = {"5159_4"})
    public void runsThatAreNotNextflowOnesOpenInTheBasicView() {
        tools()
                .perform(registry, group, testingTool, tool -> tool.settings().runWithCustomSettings())
                .setPriceType(priceType)
                .withoutMounts()
                .launch(this);
        ensureBasicView(getLastRunId());

        // the Nextflow tool without the capability of the Nextflow view
        tools()
                .perform(registry, group, nextflowTool, tool -> tool.settings().runWithCustomSettings())
                .setPriceType(priceType)
                .withoutMounts()
                .launch(this);
        ensureBasicView(getLastRunId());
    }

    private void ensureBasicView(final String runId) {
        openRun(runId);
        basicViewTitle(runId).shouldBe(visible);
        assertTrue(url().contains(format("/run/%s/plain", runId)), format("the URL of the run page: %s", url()));
        sleep(2, SECONDS);
        tab(TASKS_TAB).shouldNot(exist);
        viewSwitch().shouldNot(exist);
    }

    // The hashes of the tasks of the run by their tags, from the engine tasks API (the task key is the hash)
    private static Map<String, String> taskHashes(final String runId) {
        final JsonNode page = PlatformApi.call("POST", format("run/%s/engine/NEXTFLOW/tasks/filter", runId),
                "{\"page\": 1, \"pageSize\": 50}").path("payload");
        final Map<String, String> hashes = new java.util.HashMap<>();
        page.path("elements").forEach(task -> hashes.put(task.path("taskTag").asText(), task.path("taskKey").asText()));
        assertEquals(hashes.keySet(), new java.util.HashSet<>(Arrays.asList("sample1", "sample2", "sample3", "all")),
                format("the tasks of run %s: %s", runId, page));
        return hashes;
    }

    // The names of the files of a task in the storage of the class
    private List<String> taskFiles(final String storageId, final String hash) {
        final JsonNode listing = PlatformApi.get(format("datastorage/%s/list?path=nextflow-runs/%s/tasks/%s",
                storageId, nextflowRunId, hash));
        final List<String> names = new ArrayList<>();
        listing.forEach(item -> names.add(item.path("name").asText()));
        return names;
    }

    // Clicks "Download current log", and waits for a new file in the download folder with the expected text
    private static void downloadCurrentLog(final TaskDetails details, final String expected) {
        final File folder = Paths.get(C.DOWNLOAD_FOLDER).toFile();
        final List<String> before = Arrays.asList(Optional.ofNullable(folder.list()).orElse(new String[0]));
        details.clickButton("Download current log");
        final long deadline = System.currentTimeMillis() + SECONDS.toMillis(30);
        while (System.currentTimeMillis() < deadline) {
            final File[] files = Optional.ofNullable(folder.listFiles((dir, name) -> !before.contains(name)
                    && !name.endsWith(".crdownload"))).orElse(new File[0]);
            for (final File file : files) {
                try {
                    if (new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).contains(expected)) {
                        return;
                    }
                } catch (IOException e) {
                    // the browser is still writing it
                }
            }
            sleep(1, SECONDS);
        }
        throw new AssertionError(format("No log with '%s' is downloaded to %s", expected, C.DOWNLOAD_FOLDER));
    }

    // The title of the basic run logs page: "Run #<id> - Logs"
    private static SelenideElement basicViewTitle(final String runId) {
        return $(byXpath(format("//h1[contains(., '#%s') and contains(., 'Logs')]", runId)));
    }

    // The command template of the run: writes the pipeline script and runs it. The default config of the image
    // runs the processes with the SGE executor, which a run of one node without a cluster does not have (the launch
    // form sets CP_CAP_SGE=false): the tasks run on the node of the run
    private static String pipelineCommand() {
        final String script = Base64.getEncoder().encodeToString(PIPELINE.getBytes(StandardCharsets.UTF_8));
        return format("mkdir -p %1$s && cd %1$s && echo %2$s | base64 -d > main.nf "
                + "&& nextflow run main.nf -process.executor local", WORKDIR, script);
    }

    private static void savePreference(final JsonNode preference, final String value) {
        final ObjectNode updated = preference.deepCopy();
        updated.put("value", value);
        final ArrayNode body = JSON.createArrayNode().add(updated);
        PlatformApi.call("POST", "preferences", body.toString());
    }

    private static void waitForRunStatus(final String runId, final String status, final long timeoutMillis) {
        final long deadline = System.currentTimeMillis() + timeoutMillis;
        String current = "";
        while (System.currentTimeMillis() < deadline) {
            current = PlatformApi.get(format("run/%s", runId)).path("status").asText();
            if (status.equals(current)) {
                return;
            }
            assertFalse(Arrays.asList("FAILURE", "STOPPED").contains(current) && !status.equals(current),
                    format("Run %s is %s", runId, current));
            sleep(30, SECONDS);
        }
        throw new AssertionError(format("Run %s is %s, not %s, after %d minutes", runId, current, status,
                MINUTES.convert(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)));
    }

    private static String scheme(final String storageType) {
        switch (storageType) {
            case "AZ":
                return "az";
            case "GS":
                return "gs";
            case "NFS":
                return "nfs";
            default:
                return "s3";
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> processStatsOf(final List<Map<String, Object>> processes, final String name) {
        return processes.stream()
                .filter(p -> name.equals(p.get("name")))
                .findFirst()
                .map(p -> ((Map<String, Object>) p.get("stats")).entrySet().stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, e -> ((Number) e.getValue()).longValue())))
                .orElse(new java.util.HashMap<>());
    }

    private static long tasksOf(final List<Map<String, Object>> processes, final String name) {
        return processStatsOf(processes, name).values().stream().mapToLong(Long::longValue).sum();
    }

    private static List<String> column(final List<Map<String, String>> tasks, final String column) {
        return tasks.stream().map(task -> task.getOrDefault(column, "")).collect(Collectors.toList());
    }

    private static List<String> sorted(final List<String> dates, final boolean descending) {
        final List<String> result = new ArrayList<>(dates);
        result.sort(descending ? java.util.Comparator.reverseOrder() : java.util.Comparator.naturalOrder());
        return result;
    }
}
