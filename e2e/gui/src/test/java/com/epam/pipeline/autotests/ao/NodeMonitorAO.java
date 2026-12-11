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

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.NodeUsageReport;
import org.openqa.selenium.Dimension;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.exactText;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.not;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byXpath;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.actions;
import static com.codeborne.selenide.Selenide.executeJavaScript;
import static java.lang.String.format;
import static java.time.Duration.ofMillis;
import static java.time.Duration.ofSeconds;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;

/**
 * The MONITOR tab of a cluster node, "General statistics" (client/src/components/cluster/cluster-node-monitor/
 * general-info.js): the range controls above the CPU Usage, Memory Usage, Network Usage and File System charts.
 * <p>
 * The charts are SVG. A chart shows the values of a point in a tooltip only while the mouse is over it, so the
 * values are read by moving the mouse across the chart ({@link #tooltipValues}). The File System chart shows the
 * last point of the range as a "used of total (percent)" text per device instead.
 */
public class NodeMonitorAO implements AccessObject<NodeMonitorAO> {

    public static final String CPU = "CPU Usage";
    public static final String MEMORY = "Memory Usage";
    public static final String NETWORK = "Network Usage";
    public static final String FILE_SYSTEM = "File System";

    public static final String COMMON_RANGE = "Common range for all charts";
    public static final String LIVE_UPDATE = "Live update";

    public static final String WHOLE_RANGE = "Whole range";
    public static final String LAST_WEEK = "Last week";
    public static final String LAST_DAY = "Last day";
    public static final String LAST_HOUR = "Last hour";

    /**
     * The tooltip of a point names its time first, e.g. "Date: 7 Dec, 2026 10:05" (charts/controls/tooltip.js)
     */
    public static final String DATE_SERIES = "Date";
    private static final DateTimeFormatter TOOLTIP_DATE = DateTimeFormatter.ofPattern("d MMM, yyyy HH:mm");
    private static final DateTimeFormatter PICKER_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final long CHARTS_TIMEOUT = C.DEFAULT_TIMEOUT * 3;
    private static final long REPORT_TIMEOUT = 60_000;
    // The mouse positions across a chart at which its tooltip is read
    private static final int TOOLTIP_STEPS = 60;
    private static final int TOOLTIP_STEP_PAUSE_MS = 150;
    private static final String REPORT_FILE = "report.csv";
    private static final String MENU_ITEM = "rc-dropdown-menu-item";
    private static final String MENU_ITEM_DISABLED = "rc-dropdown-menu-item-disabled";
    private static final Pattern USAGE_TEXT = Pattern.compile("(.+) of (.+) \\(([\\d.]+)%\\)");

    public NodeMonitorAO waitForCharts() {
        for (final String chart : new String[]{CPU, MEMORY, NETWORK, FILE_SYSTEM}) {
            chart(chart).shouldBe(visible, ofMillis(CHARTS_TIMEOUT));
        }
        plot(CPU).shouldBe(visible, ofMillis(CHARTS_TIMEOUT));
        return this;
    }

    /**
     * The card of the chart with the title: general-info.js wraps each chart into a "cp-panel-card", with the title
     * as the text of a div of the chart (charts/base.js renderTitle).
     */
    public static SelenideElement chart(final String title) {
        return $(byXpath(format(
                "//div[contains(@class, 'cp-panel-card')][.//div[normalize-space(text()) = '%s']]", title)));
    }

    public static SelenideElement plot(final String title) {
        return chart(title).$("svg");
    }

    /**
     * Moves the mouse across the plot of the chart, from left to right, and collects the value that the tooltip
     * shows for the series at each point, e.g. "3.97" (cores) for the "CPU Usage (average)" series. A point the mouse
     * passes more than once is collected once.
     *
     * @return the values by the "Date" of their point, in the order of the points
     */
    public Map<String, String> tooltipValues(final String chartTitle, final String series) {
        final SelenideElement plot = plot(chartTitle).shouldBe(visible);
        plot.scrollIntoView("{block: \"center\"}");
        final Dimension size = plot.getSize();
        final Map<String, String> values = new LinkedHashMap<>();
        for (int step = 1; step < TOOLTIP_STEPS; step++) {
            final int x = -size.getWidth() / 2 + size.getWidth() * step / TOOLTIP_STEPS;
            actions().moveToElement(plot, x, 0).perform();
            Selenide.sleep(TOOLTIP_STEP_PAUSE_MS);
            final Map<String, String> tooltip = tooltip(plot);
            final String date = tooltip.get(DATE_SERIES);
            final String value = tooltip.get(series);
            if (date != null && value != null && !value.isEmpty()) {
                values.putIfAbsent(date, value);
            }
        }
        moveMouseAway();
        return values;
    }

    /**
     * The numbers of {@link #tooltipValues}, with the unit dropped: for the series whose values are plain numbers,
     * such as the CPU cores, the memory megabytes and percents.
     */
    public List<Double> tooltipNumbers(final String chartTitle, final String series) {
        final List<Double> numbers = new ArrayList<>();
        tooltipValues(chartTitle, series).values().forEach(value -> numbers.add(Double.parseDouble(value.trim())));
        return numbers;
    }

    /**
     * The bytes per second of the "RX"/"TX" series of the Network Usage chart, which shows them as e.g.
     * "12.34 Mb/sec": megabytes of 1024 * 1024 bytes (charts/controls/utilities/formatters/network-usage.js).
     */
    public List<Double> tooltipRates(final String series) {
        final List<Double> rates = new ArrayList<>();
        tooltipValues(NETWORK, series).values().forEach(value -> rates.add(bytes(value.replace("/sec", ""))));
        return rates;
    }

    /**
     * The times of the first and the last point that the tooltip of the chart shows: the range the chart shows
     */
    public LocalDateTime[] tooltipRange(final String chartTitle, final String series) {
        final List<String> dates = new ArrayList<>(tooltipValues(chartTitle, series).keySet());
        assertTrue(!dates.isEmpty(), format("The %s chart shows no '%s' tooltip", chartTitle, series));
        return new LocalDateTime[]{
            LocalDateTime.parse(dates.get(0), TOOLTIP_DATE),
            LocalDateTime.parse(dates.get(dates.size() - 1), TOOLTIP_DATE)
        };
    }

    /**
     * The "title: value" rows of the tooltip that the plot shows now, by their title. The rows are SVG texts, kept
     * transparent until they are measured, so their text content is read instead of their visible text.
     */
    private static Map<String, String> tooltip(final SelenideElement plot) {
        final List<String> texts = executeJavaScript(
                "return Array.prototype.map.call(arguments[0].querySelectorAll('text'), "
                        + "function (t) { return t.textContent; });", plot);
        final Map<String, String> rows = new LinkedHashMap<>();
        if (texts != null) {
            for (final String text : texts) {
                final int separator = text == null ? -1 : text.indexOf(": ");
                if (separator > 0) {
                    rows.putIfAbsent(text.substring(0, separator), text.substring(separator + 2));
                }
            }
        }
        return rows;
    }

    /**
     * Selects the network interface whose usage the Network Usage chart shows. The chart shows the first interface
     * of the data by default (network-usage-chart.js).
     */
    public NodeMonitorAO selectNetworkInterface(final String networkInterface) {
        final SelenideElement select = chart(NETWORK).$(".ant-select-selection").shouldBe(visible);
        if (select.has(exactText(networkInterface))) {
            return this;
        }
        select.click();
        chart(NETWORK).$$(".ant-select-dropdown-menu-item").findBy(exactText(networkInterface))
                .shouldBe(visible).click();
        chart(NETWORK).$(".ant-select-selection").shouldHave(exactText(networkInterface));
        return this;
    }

    /**
     * The File System chart: the used and the total bytes of each device, and the percent it shows, at the last
     * point of the range. Each device is a bar with two texts (charts/controls/usage-plot.js): the device, and
     * "used of total (percent%)", e.g. "12.30 GiB of 49.08 GiB (25.06%)".
     */
    public Map<String, DiskUsage> fileSystemUsage() {
        final long deadline = System.currentTimeMillis() + CHARTS_TIMEOUT;
        while (true) {
            final Map<String, DiskUsage> usage = shownFileSystemUsage();
            if (!usage.isEmpty()) {
                return usage;
            }
            if (System.currentTimeMillis() > deadline) {
                fail(format("The File System chart shows no device in %d s", CHARTS_TIMEOUT / 1000));
            }
            Selenide.sleep(1000);
        }
    }

    private Map<String, DiskUsage> shownFileSystemUsage() {
        final SelenideElement plot = plot(FILE_SYSTEM).shouldBe(visible, ofMillis(CHARTS_TIMEOUT));
        final List<List<String>> bars = executeJavaScript(
                "return Array.prototype.map.call(arguments[0].querySelectorAll('g'), function (g) {"
                        + " return Array.prototype.map.call(g.querySelectorAll('text'), "
                        + "function (t) { return t.textContent; }); });", plot);
        final Map<String, DiskUsage> usage = new LinkedHashMap<>();
        if (bars != null) {
            for (final List<String> texts : bars) {
                if (texts.size() == 2) {
                    final Matcher matcher = USAGE_TEXT.matcher(texts.get(1).trim());
                    if (matcher.matches()) {
                        usage.put(texts.get(0).trim(), new DiskUsage(bytes(matcher.group(1)),
                                bytes(matcher.group(2)), Double.parseDouble(matcher.group(3))));
                    }
                }
            }
        }
        return usage;
    }

    public static SelenideElement checkbox(final String label) {
        return $(byXpath(format(
                "//label[contains(@class, 'ant-checkbox-wrapper')][normalize-space(.) = '%s']", label)));
    }

    public boolean isTicked(final String label) {
        return checkbox(label).shouldBe(visible).$(".ant-checkbox").has(cssClass("ant-checkbox-checked"));
    }

    public boolean isCheckboxDisabled(final String label) {
        return checkbox(label).shouldBe(visible).$(".ant-checkbox").has(cssClass("ant-checkbox-disabled"));
    }

    public NodeMonitorAO setTicked(final String label, final boolean ticked) {
        if (isTicked(label) != ticked) {
            checkbox(label).click();
        }
        checkbox(label).$(".ant-checkbox")
                .shouldBe(ticked ? cssClass("ant-checkbox-checked") : not(cssClass("ant-checkbox-checked")));
        return this;
    }

    /**
     * The items of the "Set range" menu, by their text, with whether each one is enabled. The menu opens on hover.
     */
    public Map<String, Boolean> rangeMenuItems() {
        final Map<String, Boolean> items = new LinkedHashMap<>();
        openDropdown("Set range").forEach(item ->
                items.put(item.text().trim(), !item.has(cssClass(MENU_ITEM_DISABLED))));
        closeDropdown();
        return items;
    }

    public NodeMonitorAO setRange(final String range) {
        final SelenideElement item = findDropdownItem(openDropdown("Set range"), range);
        assertTrue(!item.has(cssClass(MENU_ITEM_DISABLED)),
                format("The '%s' item of the 'Set range' menu is disabled", range));
        item.click();
        waitForData();
        return this;
    }

    /**
     * The text of the Start or the End date field ("YYYY-MM-DD HH:mm", in the time zone of the browser), or an empty
     * one where the field is cleared: an empty End is the current time.
     */
    public String startDate() {
        return datePicker("Start").getValue();
    }

    public String endDate() {
        return datePicker("End").getValue();
    }

    public static LocalDateTime pickerDate(final String text) {
        return LocalDateTime.parse(text, PICKER_DATE);
    }

    private static SelenideElement datePicker(final String placeholder) {
        return $(format("input.ant-calendar-picker-input[placeholder='%s']", placeholder)).shouldBe(visible);
    }

    /**
     * Whether the date field has the "Cross" button that clears it. The End field has none while the end of the
     * range is fixed (the run has finished, or the monitor was opened with a "to").
     */
    public boolean hasClearButton(final String placeholder) {
        return datePicker(placeholder).closest(".ant-calendar-picker").$(".ant-calendar-picker-clear").exists();
    }

    /**
     * Clicks the "Cross" button of the Start or the End date field. It is shown while the mouse is over the field.
     */
    public NodeMonitorAO clearDate(final String placeholder) {
        final SelenideElement field = datePicker(placeholder);
        field.hover();
        field.closest(".ant-calendar-picker").$(".ant-calendar-picker-clear").shouldBe(exist).click();
        waitForData();
        return this;
    }

    /**
     * Clicks the "Plus" button of the chart, which halves the range it shows, around its middle (charts/base.js).
     */
    public NodeMonitorAO zoomIn(final String chartTitle) {
        chart(chartTitle).$(".anticon-plus-circle-o").shouldBe(visible).click();
        waitForData();
        return this;
    }

    /**
     * Exports the range the charts show into a CSV file, and parses it. The GUI fetches the report and saves it as
     * "report.csv" in the download folder (general-info.js onExport). A saved earlier one is deleted first: the
     * browser would save the new one under another name. The page is reloaded first, as the browser may hold back
     * a second automatic download of a page: the GUI saves the report once it is fetched, after the click.
     */
    public NodeUsageReport exportCsv() {
        final Path report = Paths.get(C.DOWNLOAD_FOLDER).resolve(REPORT_FILE);
        try {
            Files.deleteIfExists(report);
        } catch (IOException e) {
            throw new RuntimeException(format("Unable to delete the earlier %s: %s", report, e.getMessage()), e);
        }
        Selenide.refresh();
        waitForCharts();
        findDropdownItem(openDropdown("Export"), "CSV").click();
        final File file = report.toFile();
        final long deadline = System.currentTimeMillis() + REPORT_TIMEOUT;
        while (!file.exists() || file.length() == 0) {
            if (System.currentTimeMillis() > deadline) {
                fail(format("The monitor did not save %s in %d s", report, REPORT_TIMEOUT / 1000));
            }
            Selenide.sleep(1000);
        }
        // the browser writes into a temporary file and renames it once it is complete
        Selenide.sleep(1000);
        try {
            return NodeUsageReport.parse(Files.readAllLines(report));
        } catch (IOException e) {
            throw new RuntimeException(format("Unable to read %s: %s", report, e.getMessage()), e);
        }
    }

    /**
     * Waits until the charts are not loading: a chart shows a spinning icon next to its title while its data loads
     */
    public NodeMonitorAO waitForData() {
        Selenide.sleep(1000);
        for (final String chart : new String[]{CPU, MEMORY, NETWORK, FILE_SYSTEM}) {
            final SelenideElement spinner = chart(chart).$(".anticon-loading");
            final long deadline = System.currentTimeMillis() + CHARTS_TIMEOUT;
            while (spinner.exists() && !"0".equals(spinner.getCssValue("opacity"))
                    && System.currentTimeMillis() < deadline) {
                Selenide.sleep(500);
            }
        }
        return this;
    }

    /**
     * Hovers the button of the dropdown and returns the items of the menu that opens. The "Set range" and "Export"
     * menus are an rc-dropdown with an rc-menu (general-info.js), which opens on hover.
     */
    private static List<SelenideElement> openDropdown(final String button) {
        $$("button").findBy(text(button)).shouldBe(visible).hover();
        final SelenideElement menu = $$(".rc-dropdown")
                .filterBy(not(cssClass("rc-dropdown-hidden")))
                .filterBy(visible)
                .first()
                .shouldBe(visible, ofSeconds(10));
        final ElementsCollection items = menu.$$("li." + MENU_ITEM);
        final List<SelenideElement> list = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            list.add(items.get(i));
        }
        return list;
    }

    private static SelenideElement findDropdownItem(final List<SelenideElement> items, final String text) {
        final Optional<SelenideElement> item = items.stream().filter(i -> i.has(exactText(text))).findFirst();
        assertTrue(item.isPresent(), format("The menu has no '%s' item", text));
        return item.get();
    }

    private static void closeDropdown() {
        moveMouseAway();
        Selenide.sleep(500);
    }

    /**
     * Moves the mouse off the charts and the dropdowns, onto the label of a checkbox above them: a tooltip follows
     * the mouse over a chart, and a dropdown stays open while the mouse is over it
     */
    private static void moveMouseAway() {
        actions().moveToElement(checkbox(COMMON_RANGE).shouldBe(visible)).perform();
    }

    /**
     * Bytes of a size the monitor shows. Every size is in powers of 1024 (formatters/default-formatter.js), with the
     * suffixes of its formatter: "12.30 GiB" in the File System chart (file-system-usage.js), "12.30 Mb" in the
     * Memory and Network Usage charts (memory-usage.js, network-usage.js), "512 bytes" in all of them.
     */
    public static double bytes(final String size) {
        final Matcher matcher = Pattern.compile("([\\d.]+)\\s*(bytes|[KMGTP]iB|[KMGTP]b)").matcher(size.trim());
        assertTrue(matcher.find(), format("'%s' is not a size", size));
        final String unit = matcher.group(2);
        final int power = "bytes".equals(unit) ? 0 : "KMGTP".indexOf(unit.charAt(0)) + 1;
        return Double.parseDouble(matcher.group(1)) * Math.pow(1024, power);
    }

    public static final class DiskUsage {
        public final double used;
        public final double total;
        public final double percent;

        DiskUsage(final double used, final double total, final double percent) {
            this.used = used;
            this.total = total;
            this.percent = percent;
        }

        @Override
        public String toString() {
            return format("%.0f of %.0f bytes (%.2f%%)", used, total, percent);
        }
    }
}
