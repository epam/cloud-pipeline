/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.manager.docker.scan.clair.v4;

import com.epam.pipeline.entity.scan.ToolDependency;
import com.epam.pipeline.entity.scan.Vulnerability;
import com.epam.pipeline.entity.scan.VulnerabilitySeverity;
import com.epam.pipeline.entity.scan.clair.ClairVulnerabilities;
import com.epam.pipeline.entity.scan.clair.v4.ClairIndexReport;
import com.epam.pipeline.entity.scan.clair.v4.ClairVulnerabilityReport;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class ClairV4ClientTest {
    private static final String DIGEST = "sha256:digest";
    private static final String TAG = "bookworm";
    private static final long TOOL_ID = 1L;

    private static final String PAM_VERSION = "1.5.2-6";
    private static final String PAM_CVE = "CVE-2025-6020";
    private static final String GREP_CVE = "CVE-2026-0001";
    private static final String UNLINKED_CVE = "CVE-2026-0002";
    private static final String REPEATED_CVE = "CVE-2026-0003";

    private static final String REPORT = """
            {
              "packages": {
                "1": {"id": "1", "name": "libpam0g", "version": "1.5.2-6", "kind": "binary"},
                "2": {"id": "2", "name": "libpam-modules", "version": "1.5.2-6", "kind": "binary"},
                "3": {"id": "3", "name": "grep", "version": "3.8-5", "kind": "binary"},
                "4": {"id": "4", "name": "bash", "version": "5.2.15-2+b2", "kind": "binary"},
                "6": {"id": "6", "name": "sed", "version": "4.9-1", "kind": "binary"},
                "5": {"id": "5", "name": "grep", "version": "3.8-5", "kind": "binary"}
              },
              "vulnerabilities": {
                "10": {"id": "10", "name": "CVE-2025-6020", "normalized_severity": "High",
                       "links": "https://first https://second", "fixed_in_version": "1.5.2-6+deb12u2"},
                "11": {"id": "11", "name": "CVE-2026-0001", "normalized_severity": "Low"},
                "12": {"id": "12", "name": "CVE-2026-0002", "normalized_severity": "Medium"},
                "13": {"id": "13", "name": "CVE-2026-0003", "normalized_severity": "Critical"},
                "14": {"id": "14", "name": "CVE-2026-0003", "normalized_severity": "Critical"}
              },
              "package_vulnerabilities": {
                "1": ["10"],
                "2": ["10"],
                "3": ["11"],
                "4": ["13", "14"],
                "5": ["11"],
                "6": null,
                "99": ["12"]
              }
            }
            """;

    private final ClairV4Api api = mock(ClairV4Api.class);
    private final ClairV4Client client = new ClairV4Client(api);

    @Test
    public void shouldListPackagesWithoutVulnerabilities() throws IOException {
        final List<ToolDependency> dependencies = scan(REPORT).getDependencies();

        assertThat(dependencies.stream().map(ToolDependency::getName).distinct().collect(Collectors.toList()))
                .containsExactlyInAnyOrder("libpam0g", "libpam-modules", "grep", "bash", "sed");
        assertThat(dependencies).allSatisfy(dependency -> {
            assertThat(dependency.getToolId()).isEqualTo(TOOL_ID);
            assertThat(dependency.getToolVersion()).isEqualTo(TAG);
            assertThat(dependency.getEcosystem()).isEqualTo(ToolDependency.Ecosystem.SYSTEM);
        });
    }

    @Test
    public void shouldReturnVulnerabilityForEachPackageItAffects() throws IOException {
        final List<Vulnerability> vulnerabilities = findByName(scan(REPORT), PAM_CVE);

        assertThat(vulnerabilities.stream().map(Vulnerability::getFeature).collect(Collectors.toList()))
                .containsExactlyInAnyOrder("libpam0g", "libpam-modules");
        assertThat(vulnerabilities).allSatisfy(vulnerability -> {
            assertThat(vulnerability.getFeatureVersion()).isEqualTo(PAM_VERSION);
            assertThat(vulnerability.getSeverity()).isEqualTo(VulnerabilitySeverity.High);
            assertThat(vulnerability.getFixedBy()).isEqualTo("1.5.2-6+deb12u2");
            assertThat(vulnerability.getLink()).isEqualTo("https://first");
        });
    }

    @Test
    public void shouldNotRepeatVulnerabilityForSamePackageAndVersion() throws IOException {
        assertThat(findByName(scan(REPORT), GREP_CVE)).hasSize(1);
    }

    @Test
    public void shouldNotRepeatVulnerabilityReportedUnderSeveralIds() throws IOException {
        assertThat(findByName(scan(REPORT), REPEATED_CVE)).hasSize(1);
    }

    @Test
    public void shouldKeepVulnerabilityWithoutKnownPackage() throws IOException {
        final List<Vulnerability> vulnerabilities = findByName(scan(REPORT), UNLINKED_CVE);

        assertThat(vulnerabilities).hasSize(1);
        assertThat(vulnerabilities.get(0).getFeature()).isNull();
    }

    @Test
    public void shouldCountVulnerabilityForEachPackage() throws IOException {
        assertThat(scan(REPORT).getVulnerabilitiesCount()).isEqualTo(Map.of(
                VulnerabilitySeverity.Critical, 1,
                VulnerabilitySeverity.High, 2,
                VulnerabilitySeverity.Medium, 1,
                VulnerabilitySeverity.Low, 1));
    }

    @Test
    public void shouldAcceptEmptyReport() throws IOException {
        final ClairVulnerabilities result = scan("{}");

        assertThat(result.getDependencies()).isEmpty();
        assertThat(result.getVulnerabilities()).isEmpty();
        assertThat(result.getVulnerabilitiesCount()).isEmpty();
    }

    private ClairVulnerabilities scan(final String report) throws IOException {
        final ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        doReturn(call(new ClairIndexReport("IndexFinished", true, ""))).when(api).getIndexReport(DIGEST);
        doReturn(call(mapper.readValue(report, ClairVulnerabilityReport.class)))
                .when(api).getVulnerabilitiesReport(DIGEST);
        return client.getScanResult(DIGEST, TOOL_ID, TAG).orElseThrow(IllegalStateException::new);
    }

    private static List<Vulnerability> findByName(final ClairVulnerabilities result, final String name) {
        return result.getVulnerabilities().stream()
                .filter(vulnerability -> name.equals(vulnerability.getName()))
                .collect(Collectors.toList());
    }

    private static <T> Call<T> call(final T body) throws IOException {
        final Call<T> call = mock(Call.class);
        doReturn(Response.success(body)).when(call).execute();
        return call;
    }
}
