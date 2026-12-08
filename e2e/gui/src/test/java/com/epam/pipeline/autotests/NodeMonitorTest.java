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

import com.codeborne.selenide.Selenide;
import com.epam.pipeline.autotests.ao.LogAO;
import com.epam.pipeline.autotests.ao.NodeMonitorAO;
import com.epam.pipeline.autotests.ao.NodeMonitorAO.DiskUsage;
import com.epam.pipeline.autotests.ao.PipelineRunFormAO;
import com.epam.pipeline.autotests.ao.ShellAO;
import com.epam.pipeline.autotests.ao.ToolTab;
import com.epam.pipeline.autotests.mixins.Authorization;
import com.epam.pipeline.autotests.mixins.Tools;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.NodeUsageReport;
import com.epam.pipeline.autotests.utils.PlatformApi;
import com.epam.pipeline.autotests.utils.NodeUsageReport.Row;
import com.epam.pipeline.autotests.utils.TestCase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.codeborne.selenide.Selenide.open;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.COMMON_RANGE;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.CPU;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.LAST_DAY;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.LAST_HOUR;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.LAST_WEEK;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.LIVE_UPDATE;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.MEMORY;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.WHOLE_RANGE;
import static com.epam.pipeline.autotests.ao.NodeMonitorAO.pickerDate;
import static com.epam.pipeline.autotests.utils.NodeUsageReport.CPU_AVG;
import static com.epam.pipeline.autotests.utils.NodeUsageReport.CPU_CORES;
import static com.epam.pipeline.autotests.utils.NodeUsageReport.MEM_AVG;
import static com.epam.pipeline.autotests.utils.NodeUsageReport.MEM_CAPACITY;
import static com.epam.pipeline.autotests.utils.Utils.ON_DEMAND;
import static java.lang.String.format;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;

/**
 * The node monitor (the MONITOR link of a run, /cluster/&lt;node&gt;/monitor) under a workload that a test runs in the
 * run over SSH: cases 5066_1 (CPU and memory), 5066_3 (the range controls, on the run of 5066_1) and 5066_2 (disk and
 * network).
 * <p>
 * The workloads use nothing but the tools of the Rocky Linux image, so the run needs no package repository: busy
 * loops of bash on every core, a pipe into "tail" holding memory (tail keeps a line with no line break in memory
 * until its input ends), dd and curl. Each workload is started with nohup and ends by itself, as the web terminal is
 * closed while it runs. The node reports its usage once a minute (cluster.monitoring.elastic.minimal.interval), so
 * each workload runs for several minutes, and the checks read the intervals well inside it.
 * <p>
 * The times of the workloads are read on the node (date -u +%s) and compared with the times of the CSV report,
 * which the platform writes. The date fields of the monitor and the dates of its tooltips are in the time zone of the
 * browser, which runs on the same host as the test (the runner container).
 */
public class NodeMonitorTest extends AbstractSeveralPipelineRunningTest implements Authorization, Tools {

    private static final String CPU_AVERAGE = "CPU Usage (average)";
    private static final String MEMORY_PERCENT = "MB used (%, average)";
    private static final String MEMORY_MB = "MB used (average)";
    private static final String RX = "RX";

    private static final int LOAD_SECONDS = 420;
    // The idle interval before the load: 5066_3 opens the monitor with a range that ends before the load
    private static final int IDLE_SECONDS = 240;
    // The monitor reads whole minutes: the idle range ends this long before the load, so that its last minute does
    // not take in the start of the load
    private static final int IDLE_MARGIN_SECONDS = 90;
    private static final int LOAD_CHECK_AFTER_SECONDS = 300;
    private static final int AFTER_LOAD_SECONDS = 240;
    // The node reports the usage of an interval up to about a minute after it ends: the intervals within this many
    // seconds of the start of a workload, or of now, are not read
    private static final int REPORT_MARGIN_SECONDS = 120;
    // The monitor shows the CPU usage in cores: the API multiplies the utilization of the node by its cores, at most
    // all of them (dao/monitoring/metricrequester/CPURequester), and the CSV report has it in percent of a core
    // (400 for 4 busy cores). The thresholds are shares of all the cores of the node.
    private static final double CPU_LOADED_SHARE = 0.8;
    private static final double CPU_IDLE_SHARE = 0.2;
    // The part of the available memory that the test holds
    private static final double MEMORY_SHARE = 0.5;
    private static final double MEMORY_TOLERANCE_PERCENT = 5;
    private static final double MEMORY_MB_TOLERANCE = 0.9;
    private static final double CAPACITY_TOLERANCE = 0.1;

    private static final String DISK = "50";
    private static final long FILL_MIB = 10240;
    private static final double GIB = 1024.0 * 1024 * 1024;
    private static final double FILL_TOLERANCE_GIB = 1;
    private static final int NETWORK_SECONDS = 240;
    private static final double RX_SHARE = 0.5;
    private static final int METRICS_DELAY_SECONDS = 150;
    private static final long FILL_TIMEOUT_MS = 15 * 60 * 1000;
    // How far the live update may move the start of the range on, between the opening of the monitor and the check
    private static final long LIVE_START_SHIFT_MINUTES = 2;
    // A File System bar shows the average of the last interval of the range: the range read after a write starts
    // this long after it, so that its first whole minute is after the write
    private static final int FILE_SYSTEM_RANGE_OFFSET_SECONDS = 60;

    private static final String ADMINS_ALLOW_RANGE = "ui.cluster.monitoring.admins.allow.range";
    private static final DateTimeFormatter MONITOR_QUERY_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern MONITOR_LINK = Pattern.compile("/cluster/([^/?]+)/monitor(?:\\?(.*))?$");

    private final String registry = C.DEFAULT_REGISTRY;
    private final String group = C.ANOTHER_GROUP;
    private final String tool = format("%s/%s", C.ANOTHER_GROUP, C.TEST_DOCKER_IMAGE);

    private String loadRunId;
    private long loadStart;
    private long idleStart;
    private int loadCores;
    private boolean allowRangeChanged;
    private boolean allowRangeVisible;

    /**
     * With ui.cluster.monitoring.admins.allow.range (cluster/charts/charts-data/index.js), an admin's monitor still
     * opens on the range of the run, but is limited by the life of the node, not of the run: Whole range and the Cross
     * of Start go to the start of the node, the Last hour/day/week follow the age of the node, and a range with an end
     * can be cleared and updated live. The range checks of 5066_3 need the limits of the run, so the preference is
     * false for the class, and set back after it.
     */
    @BeforeClass
    public void showTheRangeOfTheRunToAdmins() {
        logoutIfNeeded();
        loginAs(admin);
        open(C.ROOT_ADDRESS);
        final JsonNode preference = PlatformApi.get("preferences/" + ADMINS_ALLOW_RANGE);
        if ("true".equalsIgnoreCase(preference.path("value").asText())) {
            allowRangeVisible = preference.path("visible").asBoolean(false);
            // set before the save: a save whose check fails may have changed the preference all the same
            allowRangeChanged = true;
            savePreference(ADMINS_ALLOW_RANGE, "false", allowRangeVisible);
        }
    }

    @AfterClass(alwaysRun = true)
    public void restoreTheRangeOfAdmins() {
        if (!allowRangeChanged) {
            return;
        }
        logoutIfNeeded();
        loginAs(admin);
        open(C.ROOT_ADDRESS);
        savePreference(ADMINS_ALLOW_RANGE, "true", allowRangeVisible);
        allowRangeChanged = false;
    }

    /**
     * Saves the value of a system preference: the API takes only the value and the visibility from the request
     */
    private static void savePreference(final String name, final String value, final boolean visible) {
        final ObjectMapper json = new ObjectMapper();
        PlatformApi.call("POST", "preferences", json.createArrayNode().add(json.createObjectNode()
                .put("name", name).put("value", value).put("visible", visible)).toString());
        assertEquals(PlatformApi.get("preferences/" + name).path("value").asText(), value,
                format("%s was not saved", name));
    }

    @Test(priority = 1)
    @TestCase("5066_1")
    public void cpuAndMemoryUsageOfAWorkloadAreShown() {
        final LogAO run = launch(PipelineRunFormAO.DEFAULT_DISK);
        loadRunId = getLastRunId();
        final String runId = loadRunId;
        final String[] cores = new String[1];
        final String[] memory = new String[1];
        final String[] times = new String[1];
        run.waitForSshLink().sshInNewTab(shell -> {
            shell.waitUntilTextAppears(runId);
            cores[0] = execute(shell, runId, "echo CORES=$(nproc)=");
            memory[0] = execute(shell, runId, "grep -E 'MemTotal|MemAvailable' /proc/meminfo");
            times[0] = execute(shell, runId, "echo IDLE=$(date -u +%s)=");
        });
        final int coreCount = (int) number(cores[0], "CORES=(\\d+)=");
        loadCores = coreCount;
        final double loaded = loadedCores();
        final double idle = idleCores();
        final long memTotalKib = (long) number(memory[0], "MemTotal:\\s*(\\d+) kB");
        final long memAvailableKib = (long) number(memory[0], "MemAvailable:\\s*(\\d+) kB");
        idleStart = (long) number(times[0], "IDLE=(\\d+)=");
        final long holdMib = (long) (memAvailableKib * MEMORY_SHARE / 1024);
        final double holdPercent = 100.0 * holdMib * 1024 / memTotalKib;

        // 5066_3 reads an idle interval before the load
        Selenide.sleep(IDLE_SECONDS * 1000L);
        final long loadStartedAt = System.currentTimeMillis();
        final String[] started = new String[1];
        run.sshInNewTab(shell -> {
            shell.waitUntilTextAppears(runId);
            execute(shell, runId, format("for i in $(seq $(nproc)); do nohup bash -c "
                    + "'while [ $SECONDS -lt %d ]; do :; done' >/dev/null 2>&1 & done", LOAD_SECONDS));
            execute(shell, runId, format("nohup sh -c '{ head -c %dM /dev/zero; sleep %d; } | tail >/dev/null' "
                    + ">/dev/null 2>&1 &", holdMib, LOAD_SECONDS));
            started[0] = execute(shell, runId, "echo LOAD=$(date -u +%s)=");
        });
        loadStart = (long) number(started[0], "LOAD=(\\d+)=");

        final NodeMonitorAO monitor = runPage(runId).openMonitor();
        sleepUntil(loadStartedAt + LOAD_CHECK_AFTER_SECONDS * 1000L);
        monitor.waitForData();
        final List<Double> cpu = monitor.tooltipNumbers(CPU, CPU_AVERAGE);
        assertTrue(max(cpu) >= loaded && max(cpu) <= coreCount,
                format("The CPU Usage chart shows no '%s' of %.2f to %d cores under the load of all %d cores: %s",
                        CPU_AVERAGE, loaded, coreCount, coreCount, cpu));
        final List<Double> memoryPercent = monitor.tooltipNumbers(MEMORY, MEMORY_PERCENT);
        assertTrue(max(memoryPercent) >= holdPercent - MEMORY_TOLERANCE_PERCENT && max(memoryPercent) <= 100,
                format("The Memory Usage chart shows no '%s' of at least %.1f while %d MiB (%.1f%%) are held: %s",
                        MEMORY_PERCENT, holdPercent - MEMORY_TOLERANCE_PERCENT, holdMib, holdPercent, memoryPercent));
        final List<Double> memoryMb = monitor.tooltipNumbers(MEMORY, MEMORY_MB);
        assertTrue(max(memoryMb) >= holdMib * MEMORY_MB_TOLERANCE,
                format("The Memory Usage chart shows no '%s' of at least %.0f while %d MiB are held: %s",
                        MEMORY_MB, holdMib * MEMORY_MB_TOLERANCE, holdMib, memoryMb));

        final NodeUsageReport underLoad = monitor.exportCsv();
        final List<Row> loadRows = underLoad.rowsEndingBetween(loadStart + REPORT_MARGIN_SECONDS,
                loadStart + LOAD_SECONDS);
        assertFalse(loadRows.isEmpty(), format("The CSV report has no interval of the load (%d-%d):%n%s",
                loadStart, loadStart + LOAD_SECONDS, underLoad));
        for (final Row row : underLoad.rows()) {
            assertEquals(row.value(CPU_CORES), (double) coreCount,
                    format("The CSV report names other cores than nproc (%d): %s", coreCount, row));
            final Double capacity = row.value(MEM_CAPACITY);
            assertNotNull(capacity, format("The CSV report has no memory capacity: %s", row));
            assertTrue(Math.abs(capacity - memTotalKib * 1024.0) <= memTotalKib * 1024.0 * CAPACITY_TOLERANCE,
                    format("The memory capacity of the CSV report is not the MemTotal of the node (%d kB): %s",
                            memTotalKib, row));
        }
        assertTrue(NodeUsageReport.max(loadRows, CPU_AVG).orElse(0) >= loaded * 100,
                format("No interval of the load of all %d cores has a %s of at least %.0f:%n%s", coreCount, CPU_AVG,
                        loaded * 100, underLoad));
        assertTrue(NodeUsageReport.max(loadRows, MEM_AVG).orElse(0) >= holdPercent - MEMORY_TOLERANCE_PERCENT,
                format("No interval of the load has a %s of at least %.1f while %d MiB are held:%n%s",
                        MEM_AVG, holdPercent - MEMORY_TOLERANCE_PERCENT, holdMib, underLoad));

        sleepUntil(loadStartedAt + (LOAD_SECONDS + AFTER_LOAD_SECONDS) * 1000L);
        final NodeUsageReport afterLoad = monitor.exportCsv();
        final List<Row> idleRows = afterLoad.rowsEndingBetween(loadStart + LOAD_SECONDS + REPORT_MARGIN_SECONDS,
                Long.MAX_VALUE);
        assertFalse(idleRows.isEmpty(), format("The CSV report has no interval after the load (from %d):%n%s",
                loadStart + LOAD_SECONDS, afterLoad));
        assertTrue(NodeUsageReport.max(idleRows, CPU_AVG).orElse(Double.POSITIVE_INFINITY) < idle * 100,
                format("An interval after the load has a %s of %.0f or more:%n%s", CPU_AVG, idle * 100, afterLoad));
        assertTrue(NodeUsageReport.max(idleRows, MEM_AVG).orElse(100)
                        <= NodeUsageReport.max(loadRows, MEM_AVG).orElse(0) - holdPercent / 2,
                format("The memory is not released after the load: %s of the intervals after it is not %.1f lower "
                        + "than under it:%n%s", MEM_AVG, holdPercent / 2, afterLoad));
        final List<Double> cpuAfter = monitor.tooltipNumbers(CPU, CPU_AVERAGE);
        assertFalse(cpuAfter.isEmpty(), "The CPU Usage chart shows no tooltip after the load");
        assertTrue(cpuAfter.get(cpuAfter.size() - 1) < idle,
                format("The last point of the CPU Usage chart is %.2f or more after the load: %s", idle, cpuAfter));
    }

    @Test(priority = 2, dependsOnMethods = "cpuAndMemoryUsageOfAWorkloadAreShown")
    @TestCase("5066_3")
    public void dateAndTimeRangeOfTheMonitorCanBeChanged() {
        final String runId = loadRunId;
        final LogAO run = runPage(runId);
        final MonitorLink link = MonitorLink.of(run.monitorLink().getAttribute("href"));
        assertNotNull(link.from, format("The MONITOR link has no start of the run: %s", link.href));
        // taken before the monitor opens, as the monitor's own "now" is not earlier than it
        final Instant openedAt = Instant.now();
        final NodeMonitorAO monitor = run.openMonitor();
        final LocalDateTime runStart = local(link.from);

        // the defaults: the range of the run, up to now, updated live. A monitor opened with a "from" shows the range
        // from it, whatever its length (charts-data/index.js rangeIsPredefined), and the live update moves the range
        // to now every 5 s, keeping its length (general-info.js invokeLiveUpdate): so the start moves on from the start
        // of the run as time passes
        final boolean olderThanAnHour = Duration.between(link.from, openedAt).toMinutes() > 60;
        assertTrue(monitor.isTicked(COMMON_RANGE), format("'%s' is not ticked", COMMON_RANGE));
        assertTrue(monitor.isTicked(LIVE_UPDATE), format("'%s' is not ticked", LIVE_UPDATE));
        final long startShift = Duration.between(runStart, pickerDate(monitor.startDate())).toMinutes();
        assertTrue(startShift >= 0 && startShift <= LIVE_START_SHIFT_MINUTES,
                format("The Start field is not the start of the run (%s), or up to %d minutes after it: %s",
                        runStart, LIVE_START_SHIFT_MINUTES, monitor.startDate()));
        assertNearNow(monitor.endDate(), "End");
        assertTrue(monitor.hasClearButton("End"), "The End field has no button to clear it");

        // a range shorter than an hour, a day, a week cannot be one of the last hour, day, week
        final Map<String, Boolean> items = monitor.rangeMenuItems();
        assertEquals(items.get(WHOLE_RANGE), Boolean.TRUE, format("'%s' is not enabled: %s", WHOLE_RANGE, items));
        assertEquals(items.get(LAST_HOUR), Boolean.valueOf(olderThanAnHour),
                format("'%s' is not %s for a run started at %s: %s", LAST_HOUR,
                        olderThanAnHour ? "enabled" : "disabled", runStart, items));
        assertEquals(items.get(LAST_DAY), Boolean.FALSE, format("'%s' is enabled: %s", LAST_DAY, items));
        assertEquals(items.get(LAST_WEEK), Boolean.FALSE, format("'%s' is enabled: %s", LAST_WEEK, items));

        // zooming in stops the live update, and with the common range all the charts show the new range
        final LocalDateTime endBeforeZoom = pickerDate(monitor.endDate());
        monitor.zoomIn(CPU);
        assertFalse(monitor.isTicked(LIVE_UPDATE), format("'%s' is ticked after zooming in", LIVE_UPDATE));
        assertTrue(monitor.isTicked(COMMON_RANGE), format("'%s' is not ticked after zooming in", COMMON_RANGE));
        assertTrue(pickerDate(monitor.startDate()).isAfter(runStart),
                format("The Start field is not later than %s after zooming in: %s", runStart, monitor.startDate()));
        assertTrue(pickerDate(monitor.endDate()).isBefore(endBeforeZoom),
                format("The End field is not earlier than %s after zooming in: %s", endBeforeZoom, monitor.endDate()));
        assertSameRange(monitor.tooltipRange(CPU, CPU_AVERAGE), monitor.tooltipRange(MEMORY, MEMORY_MB));

        // the Cross of the Start field sets the start of the run back
        monitor.clearDate("Start");
        assertEquals(pickerDate(monitor.startDate()), runStart, "The cleared Start field is not the start of the run");

        // Whole range: from the start of the run to now
        monitor.zoomIn(CPU).setRange(WHOLE_RANGE);
        assertEquals(pickerDate(monitor.startDate()), runStart,
                format("The Start field is not the start of the run after '%s'", WHOLE_RANGE));
        assertTrue(monitor.endDate().isEmpty(),
                format("The End field is not empty (now) after '%s': %s", WHOLE_RANGE, monitor.endDate()));

        // the live update follows now again
        monitor.setTicked(LIVE_UPDATE, true);
        Selenide.sleep(10_000);
        assertNearNow(monitor.endDate(), "End");

        // without the common range, a chart is zoomed alone, and the live update stops
        monitor.setTicked(COMMON_RANGE, false);
        assertFalse(monitor.isTicked(LIVE_UPDATE),
                format("'%s' is ticked after '%s' is unticked", LIVE_UPDATE, COMMON_RANGE));
        monitor.zoomIn(CPU);
        final LocalDateTime[] cpuRange = monitor.tooltipRange(CPU, CPU_AVERAGE);
        final LocalDateTime[] memoryRange = monitor.tooltipRange(MEMORY, MEMORY_MB);
        assertTrue(span(cpuRange) < span(memoryRange),
                format("The zoomed CPU Usage chart (%s - %s) shows no shorter range than the Memory Usage chart "
                        + "(%s - %s)", cpuRange[0], cpuRange[1], memoryRange[0], memoryRange[1]));
        // ticking the live update ticks the common range too
        monitor.setTicked(LIVE_UPDATE, true);
        assertTrue(monitor.isTicked(COMMON_RANGE),
                format("'%s' is not ticked after '%s' is ticked", COMMON_RANGE, LIVE_UPDATE));

        // a range with an end: the idle interval before the load, then the load
        final Instant idleFrom = Instant.ofEpochSecond(idleStart + 30);
        final Instant idleTo = Instant.ofEpochSecond(loadStart - IDLE_MARGIN_SECONDS);
        final NodeMonitorAO idle = openMonitor(link.node, idleFrom, idleTo);
        assertFixedEnd(idle, local(idleTo));
        final List<Double> idleCpu = idle.tooltipNumbers(CPU, CPU_AVERAGE);
        assertFalse(idleCpu.isEmpty(), format("The CPU Usage chart shows no point for %s - %s", idleFrom, idleTo));
        assertTrue(max(idleCpu) < idleCores(),
                format("The CPU Usage chart for %s - %s, before the load, shows %.2f or more: %s",
                        idleFrom, idleTo, idleCores(), idleCpu));
        final NodeMonitorAO loaded = openMonitor(link.node, Instant.ofEpochSecond(loadStart + 60),
                Instant.ofEpochSecond(loadStart + LOAD_SECONDS - 60));
        final List<Double> loadedCpu = loaded.tooltipNumbers(CPU, CPU_AVERAGE);
        assertTrue(max(loadedCpu) >= loadedCores() && max(loadedCpu) <= loadCores,
                format("The CPU Usage chart for the load shows no %.2f to %d cores: %s", loadedCores(), loadCores,
                        loadedCpu));

        // a finished run: the monitor of its MONITOR link ends at the end of the run
        open(C.ROOT_ADDRESS);
        runsMenu().stopRun(runId);
        final LogAO stopped = stoppedRunPage(runId).waitForCompletion();
        final MonitorLink stoppedLink = MonitorLink.of(stopped.monitorLink().getAttribute("href"));
        assertNotNull(stoppedLink.to, format("The MONITOR link of the stopped run has no end: %s", stoppedLink.href));
        assertFixedEnd(stopped.openMonitor(), local(stoppedLink.to));
    }

    @Test(priority = 3)
    @TestCase("5066_2")
    public void fileSystemAndNetworkUsageOfAWorkloadAreShown() {
        final LogAO run = launch(DISK);
        final String runId = getLastRunId();
        final String[] df = new String[1];
        final String[] download = new String[1];
        final String[] started = new String[1];
        final String dfCommand = "df -B1 --output=size,used / | tail -1";
        run.waitForSshLink().sshInNewTab(shell -> {
            shell.waitUntilTextAppears(runId);
            df[0] = execute(shell, runId, dfCommand);
            download[0] = execute(shell, runId,
                    "curl -sk -o /dev/null -w 'HTTP=%{http_code}=' \"${DISTRIBUTION_URL}pipe\"");
            // a command typed into the terminal must fit on one row of it: the URL is kept in a file
            execute(shell, runId, "echo \"${DISTRIBUTION_URL}pipe\" >/tmp/rx.url");
            execute(shell, runId, format("nohup bash -c 'while [ $SECONDS -lt %d ]; do curl -sko /dev/null "
                    + "-w \"%%{size_download}\\n\" $(cat /tmp/rx.url); done' >/tmp/rx.log 2>&1 &", NETWORK_SECONDS));
            started[0] = execute(shell, runId, "echo NET=$(date -u +%s)=");
        });
        assertTrue(download[0].contains("HTTP=200="),
                format("The run cannot download ${DISTRIBUTION_URL}pipe, the network load of the case: %s",
                        download[0]));
        final long networkStartedAt = System.currentTimeMillis();
        final long networkStart = (long) number(started[0], "NET=(\\d+)=");
        final double diskSize = number(df[0], "(\\d+)\\s+\\d+");
        final double usedBefore = number(df[0], "\\d+\\s+(\\d+)");

        // the File System chart shows the disk of the run, with what is used of it
        final LogAO page = runPage(runId);
        final String node = MonitorLink.of(page.monitorLink().getAttribute("href")).node;
        final Map<String, DiskUsage> usageBefore = page.openMonitor().fileSystemUsage();
        final String disk = diskOfSize(usageBefore, diskSize);
        final DiskUsage before = usageBefore.get(disk);
        assertTrue(Math.abs(before.used - usedBefore) <= FILL_TOLERANCE_GIB * GIB,
                format("The File System chart shows %s used of %s, df shows %.0f bytes", before, disk, usedBefore));

        // network: the RX of the downloads. The terminal opens from the SSH link of the run page, so the page of the
        // run is opened for it, and the monitor again after it.
        sleepUntil(networkStartedAt + (NETWORK_SECONDS + METRICS_DELAY_SECONDS) * 1000L);
        final String[] received = new String[1];
        runPage(runId).sshInNewTab(shell -> {
            shell.waitUntilTextAppears(runId);
            received[0] = execute(shell, runId, "awk '{s+=$1} END {printf \"RX=%d=\", s}' /tmp/rx.log");
        });
        final double rate = number(received[0], "RX=(\\d+)=") / NETWORK_SECONDS;
        assertTrue(rate > 0, format("The downloads of the network load received nothing: %s", received[0]));
        final NodeMonitorAO monitor = runPage(runId).openMonitor();
        final NodeUsageReport report = monitor.exportCsv();
        final List<Row> networkRows = report.rowsEndingBetween(networkStart + REPORT_MARGIN_SECONDS,
                networkStart + NETWORK_SECONDS);
        assertFalse(networkRows.isEmpty(), format("The CSV report has no interval of the downloads (%d-%d):%n%s",
                networkStart, networkStart + NETWORK_SECONDS, report));
        final String networkInterface = busiestInterface(report, networkRows);
        final double reportedRx = NodeUsageReport.max(networkRows, NodeUsageReport.networkIn(networkInterface))
                .orElse(0);
        assertTrue(reportedRx >= rate * RX_SHARE,
                format("The CSV report has no RX of %s of at least %.0f bytes/s, while the downloads received %.0f "
                        + "bytes/s:%n%s", networkInterface, rate * RX_SHARE, rate, report));
        assertTrue(NodeUsageReport.max(networkRows, NodeUsageReport.networkOut(networkInterface)).orElse(0)
                        < reportedRx,
                format("The TX of %s is not lower than its RX while the run downloads:%n%s", networkInterface, report));
        final List<Double> chartRx = monitor.selectNetworkInterface(networkInterface).tooltipRates(RX);
        assertTrue(max(chartRx) >= rate * RX_SHARE,
                format("The Network Usage chart of %s shows no RX of at least %.0f bytes/s, while the downloads "
                        + "received %.0f bytes/s: %s", networkInterface, rate * RX_SHARE, rate, chartRx));

        // file system: a file of FILL_MIB is written, then deleted. A File System bar is the average of the last
        // interval of the range, and the intervals of the whole run are minutes long: each state is read from a range
        // that starts a minute after the write or the delete, so that no interval of it overlaps them.
        final String fill = format("dd if=/dev/zero of=/root/monitor-fill bs=1M count=%d conv=fsync 2>&1 | tail -1",
                FILL_MIB);
        final String[] filledAt = new String[1];
        runPage(runId).sshInNewTab(shell -> {
            shell.waitUntilTextAppears(runId);
            shell.executeAndWaitForPrompt(fill, prompt(runId), FILL_TIMEOUT_MS)
                    .assertOutputOfLastCommandContains(fill, "copied");
            filledAt[0] = execute(shell, runId, "echo FILLED=$(date -u +%s)=");
        });
        final DiskUsage filled = fileSystemUsageAfter(node, disk, (long) number(filledAt[0], "FILLED=(\\d+)="));
        assertNotNull(filled, format("The File System chart shows no %s after the file is written", disk));
        assertTrue(filled.used - before.used >= (FILL_MIB / 1024.0 - FILL_TOLERANCE_GIB) * GIB,
                format("The File System chart shows %s used of %s after a %d MiB file is written, %s before",
                        filled, disk, FILL_MIB, before));
        assertTrue(Math.abs(filled.total - before.total) <= CAPACITY_TOLERANCE * before.total,
                format("The size of %s changed: %s, then %s", disk, before, filled));
        assertEquals(filled.percent, 100 * filled.used / filled.total, 0.1,
                format("The percent of %s is not its used part: %s", disk, filled));

        final String[] emptiedAt = new String[1];
        runPage(runId).sshInNewTab(shell -> {
            shell.waitUntilTextAppears(runId);
            execute(shell, runId, "rm -f /root/monitor-fill && sync");
            emptiedAt[0] = execute(shell, runId, "echo EMPTIED=$(date -u +%s)=");
        });
        final DiskUsage emptied = fileSystemUsageAfter(node, disk, (long) number(emptiedAt[0], "EMPTIED=(\\d+)="));
        assertNotNull(emptied, format("The File System chart shows no %s after the file is deleted", disk));
        assertTrue(filled.used - emptied.used >= (FILL_MIB / 1024.0 - FILL_TOLERANCE_GIB) * GIB,
                format("The File System chart shows %s used of %s after the %d MiB file is deleted, %s before",
                        emptied, disk, FILL_MIB, filled));
    }

    private LogAO launch(final String disk) {
        logoutIfNeeded();
        loginAs(admin);
        return tools()
                .perform(registry, group, tool, ToolTab::runWithCustomSettings)
                .setDefaultLaunchOptions()
                .setDisk(disk)
                .setPriceType(ON_DEMAND)
                .withoutMounts()
                .launchTool(this, C.TEST_DOCKER_IMAGE)
                .showLog(getLastRunId());
    }

    private double loadedCores() {
        return CPU_LOADED_SHARE * loadCores;
    }

    private double idleCores() {
        return CPU_IDLE_SHARE * loadCores;
    }

    private LogAO runPage(final String runId) {
        open(C.ROOT_ADDRESS);
        return runsMenu().showLog(runId);
    }

    /**
     * The page of a stopped run, from the runs tab that lists the STOPPED runs: a deployment configures the tabs
     * (ui.runs.filters), so that is not always "Completed Runs"
     */
    private LogAO stoppedRunPage(final String runId) {
        open(C.ROOT_ADDRESS);
        return runsMenu().runsTabWithStatus(runId, "STOPPED").showLog(runId);
    }

    private static String prompt(final String runId) {
        return format("pipeline-%s", runId);
    }

    /**
     * Runs the command and returns its output. The output must fit on the screen of the terminal.
     */
    private static String execute(final ShellAO shell, final String runId, final String command) {
        return shell.executeAndWaitForPrompt(command, prompt(runId)).outputOfLastCommand(command);
    }

    private static double number(final String output, final String regex) {
        final Matcher matcher = Pattern.compile(regex).matcher(output);
        if (!matcher.find()) {
            fail(format("No '%s' in the output: %s", regex, output));
        }
        return Double.parseDouble(matcher.group(1));
    }

    private static double max(final List<Double> values) {
        return values.isEmpty() ? Double.NEGATIVE_INFINITY : Collections.max(values);
    }

    private static void sleepUntil(final long epochMillis) {
        final long wait = epochMillis - System.currentTimeMillis();
        if (wait > 0) {
            Selenide.sleep(wait);
        }
    }

    private static LocalDateTime local(final Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneId.systemDefault()).truncatedTo(ChronoUnit.MINUTES);
    }

    private static void assertNearNow(final String field, final String name) {
        assertFalse(field.isEmpty(), format("The %s field is empty", name));
        final long minutes = Math.abs(Duration.between(pickerDate(field), LocalDateTime.now()).toMinutes());
        assertTrue(minutes <= 3, format("The %s field is not the current time: %s", name, field));
    }

    private static void assertSameRange(final LocalDateTime[] cpu, final LocalDateTime[] memory) {
        assertTrue(Math.abs(Duration.between(cpu[0], memory[0]).toMinutes()) <= 1
                        && Math.abs(Duration.between(cpu[1], memory[1]).toMinutes()) <= 1,
                format("With '%s', the CPU Usage chart (%s - %s) and the Memory Usage chart (%s - %s) show other "
                        + "ranges", COMMON_RANGE, cpu[0], cpu[1], memory[0], memory[1]));
    }

    private static long span(final LocalDateTime[] range) {
        return Duration.between(range[0], range[1]).getSeconds();
    }

    /**
     * A monitor whose range has an end: the End field shows it, and can be neither cleared nor updated live
     */
    private static void assertFixedEnd(final NodeMonitorAO monitor, final LocalDateTime end) {
        assertEquals(pickerDate(monitor.endDate()), end, "The End field is not the end of the range");
        assertFalse(monitor.hasClearButton("End"), "The End field of a range with an end can be cleared");
        assertFalse(monitor.isTicked(LIVE_UPDATE), format("'%s' is ticked for a range with an end", LIVE_UPDATE));
        assertTrue(monitor.isCheckboxDisabled(LIVE_UPDATE),
                format("'%s' is enabled for a range with an end", LIVE_UPDATE));
        final Map<String, Boolean> items = monitor.rangeMenuItems();
        assertEquals(items.get(LAST_HOUR), Boolean.FALSE,
                format("'%s' is enabled for a range with an end: %s", LAST_HOUR, items));
    }

    /**
     * Opens the monitor of the node for the range, as the MONITOR link of a run does with the start and the end of
     * the run: in UTC, "YYYY-MM-DD HH:mm:ss" (cluster/charts/charts-data/index.js)
     */
    private static NodeMonitorAO openMonitor(final String node, final Instant from, final Instant to) {
        open(format("%s/#/cluster/%s/monitor?from=%s&to=%s", C.ROOT_ADDRESS.replaceAll("/+$", ""), node,
                encode(from), encode(to)));
        // from the monitor of the same node, only the fragment of the URL changes: the browser does not load the
        // page again. The node page takes the new from/to (ClusterNode.js), but the General statistics tab keeps its
        // range and Live update of before (general-info.js initializeRange runs once). The page is reloaded, as a user
        // opening the link in a new tab would load it.
        Selenide.refresh();
        return new NodeMonitorAO().waitForCharts().waitForData();
    }

    /**
     * The File System chart of the disk, for the range from a minute after the time (epoch seconds on the node) to
     * METRICS_DELAY_SECONDS after it, read a minute after the end of the range, once the node has reported it
     */
    private static DiskUsage fileSystemUsageAfter(final String node, final String disk, final long time) {
        sleepUntil((time + METRICS_DELAY_SECONDS + 60) * 1000L);
        return openMonitor(node, Instant.ofEpochSecond(time + FILE_SYSTEM_RANGE_OFFSET_SECONDS),
                Instant.ofEpochSecond(time + METRICS_DELAY_SECONDS)).fileSystemUsage().get(disk);
    }

    private static String encode(final Instant instant) {
        try {
            return URLEncoder.encode(MONITOR_QUERY_DATE.format(LocalDateTime.ofInstant(instant, ZoneOffset.UTC)),
                    "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The device of the File System chart whose size is the closest to the size that df shows for the root of the
     * run: a node may have another disk of about the same size
     */
    private static String diskOfSize(final Map<String, DiskUsage> usage, final double size) {
        return usage.entrySet().stream()
                .filter(device -> Math.abs(device.getValue().total - size) <= CAPACITY_TOLERANCE * size)
                .min((a, b) -> Double.compare(Math.abs(a.getValue().total - size), Math.abs(b.getValue().total - size)))
                .map(Map.Entry::getKey)
                .orElseThrow(() -> new AssertionError(format(
                        "The File System chart shows no device of %.0f bytes, the size of the root of the run: %s",
                        size, usage)));
    }

    private static String busiestInterface(final NodeUsageReport report, final List<Row> rows) {
        return report.networkInterfaces().stream()
                .max((a, b) -> Double.compare(
                        NodeUsageReport.max(rows, NodeUsageReport.networkIn(a)).orElse(0),
                        NodeUsageReport.max(rows, NodeUsageReport.networkIn(b)).orElse(0)))
                .orElseThrow(() -> new AssertionError(format("The CSV report has no network interface:%n%s", report)));
    }

    /**
     * The href of the MONITOR link of a run: #/cluster/&lt;node&gt;/monitor?from=&lt;start&gt;[&amp;to=&lt;end&gt;],
     * with the start and the end of the run in UTC (client/src/components/runs/logs/Log.js)
     */
    private static final class MonitorLink {
        private final String href;
        private final String node;
        private final Instant from;
        private final Instant to;

        private MonitorLink(final String href, final String node, final Instant from, final Instant to) {
            this.href = href;
            this.node = node;
            this.from = from;
            this.to = to;
        }

        static MonitorLink of(final String href) {
            final Matcher matcher = MONITOR_LINK.matcher(href);
            assertTrue(matcher.find(), format("Not a link to the monitor of a node: %s", href));
            Instant from = null;
            Instant to = null;
            if (matcher.group(2) != null) {
                for (final String parameter : matcher.group(2).split("&")) {
                    final String[] pair = parameter.split("=", 2);
                    if (pair.length == 2 && "from".equals(pair[0])) {
                        from = date(pair[1]);
                    } else if (pair.length == 2 && "to".equals(pair[0])) {
                        to = date(pair[1]);
                    }
                }
            }
            return new MonitorLink(href, matcher.group(1), from, to);
        }

        private static Instant date(final String value) {
            try {
                // the run's dates have milliseconds, e.g. "2026-12-07 10:00:00.123": the monitor reads the seconds
                final String decoded = URLDecoder.decode(value, "UTF-8");
                return LocalDateTime.parse(decoded.substring(0, Math.min(19, decoded.length())), MONITOR_QUERY_DATE)
                        .toInstant(ZoneOffset.UTC);
            } catch (UnsupportedEncodingException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
