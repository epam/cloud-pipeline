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
package com.epam.pipeline.autotests.utils;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static java.lang.String.format;
import static org.testng.Assert.assertTrue;

/**
 * The CSV report of the node monitor's Export > CSV (api: manager/cluster/writer/AbstractMonitoringStatsWriter):
 * a header row, then a row per interval, each field quoted. The columns are
 * <pre>
 * Timestamp, CPU_cores, CPU_usage_avg[%], CPU_usage_max[%], MEM_capacity[bytes], MEM_usage_avg[%], MEM_usage_max[%],
 * &lt;disk&gt;_total[bytes], &lt;disk&gt;_usage[%] per disk, &lt;interface&gt;_in[bytes], &lt;interface&gt;_out[bytes] per interface
 * </pre>
 * Timestamp is the end of the interval, in UTC, e.g. "2026-12-07T10:05:00.0Z". The CPU usage is in percent of one
 * core: 400 for 4 busy cores, as the API reports the CPU of a node in cores. A disk's usage is the percent of its
 * total that is used. The network columns are the average bytes per second of the interval: the API reads them from
 * the rx_rate/tx_rate of the node, despite the "[bytes]" of the header. A value the interval has none of is empty.
 */
public final class NodeUsageReport {

    public static final String CPU_CORES = "CPU_cores";
    public static final String CPU_AVG = "CPU_usage_avg[%]";
    public static final String MEM_CAPACITY = "MEM_capacity[bytes]";
    public static final String MEM_AVG = "MEM_usage_avg[%]";
    private static final String TIMESTAMP = "Timestamp";
    private static final Pattern TIME = Pattern.compile("(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})");
    private static final String NETWORK_IN_SUFFIX = "_in[bytes]";
    private static final String NETWORK_OUT_SUFFIX = "_out[bytes]";

    private final List<String> header;
    private final List<Row> rows;

    private NodeUsageReport(final List<String> header, final List<Row> rows) {
        this.header = header;
        this.rows = rows;
    }

    public static NodeUsageReport parse(final List<String> lines) {
        final List<String> nonEmpty = lines.stream().filter(line -> !line.trim().isEmpty()).collect(Collectors.toList());
        assertTrue(!nonEmpty.isEmpty(), "The CSV report of the node monitor is empty");
        final List<String> header = fields(nonEmpty.get(0));
        assertTrue(header.contains(TIMESTAMP) && header.contains(CPU_AVG) && header.contains(MEM_AVG),
                format("The CSV report of the node monitor has an unexpected header: %s", header));
        final List<Row> rows = new ArrayList<>();
        for (final String line : nonEmpty.subList(1, nonEmpty.size())) {
            rows.add(new Row(header, fields(line)));
        }
        return new NodeUsageReport(Collections.unmodifiableList(header), Collections.unmodifiableList(rows));
    }

    public List<Row> rows() {
        return rows;
    }

    /**
     * The rows whose interval ends within [from, to], both in epoch seconds
     */
    public List<Row> rowsEndingBetween(final long from, final long to) {
        return rows.stream().filter(row -> row.end >= from && row.end <= to).collect(Collectors.toList());
    }

    public List<String> networkInterfaces() {
        return names(NETWORK_IN_SUFFIX);
    }

    public static String networkIn(final String networkInterface) {
        return networkInterface + NETWORK_IN_SUFFIX;
    }

    public static String networkOut(final String networkInterface) {
        return networkInterface + NETWORK_OUT_SUFFIX;
    }

    private List<String> names(final String suffix) {
        return header.stream()
                .filter(column -> column.endsWith(suffix))
                .map(column -> column.substring(0, column.length() - suffix.length()))
                .collect(Collectors.toList());
    }

    public static OptionalDouble max(final List<Row> rows, final String column) {
        return rows.stream().map(row -> row.value(column)).filter(Predicate.isEqual(null).negate())
                .mapToDouble(Double::doubleValue).max();
    }

    @Override
    public String toString() {
        return rows.stream().map(Row::toString)
                .collect(Collectors.joining("\n", String.join(",", header) + "\n", ""));
    }

    /**
     * Splits a CSV line written by opencsv's CSVWriter: each field quoted, a quote in a field doubled
     */
    private static List<String> fields(final String line) {
        final List<String> fields = new ArrayList<>();
        final StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            final char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                fields.add(field.toString());
                field.setLength(0);
            } else {
                field.append(c);
            }
        }
        fields.add(field.toString());
        return fields;
    }

    public static final class Row {
        private final List<String> header;
        private final List<String> fields;
        /**
         * The end of the interval, in epoch seconds
         */
        public final long end;

        private Row(final List<String> header, final List<String> fields) {
            this.header = header;
            this.fields = fields;
            final Matcher matcher = TIME.matcher(fields.get(header.indexOf(TIMESTAMP)));
            assertTrue(matcher.find(), format("The CSV report row has no timestamp: %s", fields));
            this.end = LocalDateTime.parse(matcher.group(1)).toEpochSecond(ZoneOffset.UTC);
        }

        /**
         * The number of the column, or null where the row has none
         */
        public Double value(final String column) {
            final int index = header.indexOf(column);
            assertTrue(index >= 0, format("The CSV report has no '%s' column: %s", column, header));
            if (index >= fields.size() || fields.get(index).trim().isEmpty()) {
                return null;
            }
            return Double.parseDouble(fields.get(index).trim());
        }

        @Override
        public String toString() {
            return String.join(",", fields);
        }
    }
}
