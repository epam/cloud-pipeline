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

package com.epam.pipeline.vmmonitor.service.certificate;

import com.epam.pipeline.vmmonitor.model.cert.PkiCertificate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Certificates are self-signed and generated fresh in a {@link TempDir} for every test (via the JDK's own
 * {@code keytool} - no fixed calendar dates committed to the repo, so these tests never expire on their own).
 */
public class CertificateMonitorTest {

    private static final int DAYS_TO_NOTIFY = 30;
    private static final int EXPIRING_VALIDITY_DAYS = 1;
    private static final int VALID_VALIDITY_DAYS = 3650;
    private static final String KUBECONFIG_TEMPLATE =
            "apiVersion: v1\n"
            + "kind: Config\n"
            + "users:\n"
            + "- name: test-user\n"
            + "  user:\n"
            + "    client-certificate-data: %s\n";

    private final CertificateNotifier notifier = mock(CertificateNotifier.class);

    @Test
    public void folderEntryIsMaskFilteredAndParsedAsRawCertificate(@TempDir final Path dir) throws Exception {
        generateCertFile(dir, "cert.crt", EXPIRING_VALIDITY_DAYS);

        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, dir.toString(), "", "crt", DAYS_TO_NOTIFY);
        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void globEntryResolvesKubeconfigClientCertificatesAndNotifiesOnlyTheExpiringOne(
            @TempDir final Path dir) throws Exception {
        generateKubeconfigFile(dir, "expiring.conf", EXPIRING_VALIDITY_DAYS);
        generateKubeconfigFile(dir, "valid.conf", VALID_VALIDITY_DAYS);

        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", dir + "/*.conf", "pem", DAYS_TO_NOTIFY);
        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void literalFileEntryEndingInConfIsParsedAsKubeconfig(@TempDir final Path dir) throws Exception {
        final Path kubeconfig = generateKubeconfigFile(dir, "standalone.conf", EXPIRING_VALIDITY_DAYS);

        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", kubeconfig.toString(), "pem", DAYS_TO_NOTIFY);
        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void literalFileEntryNotEndingInConfIsParsedAsRawCertificate(@TempDir final Path dir) throws Exception {
        final Path cert = generateCertFile(dir, "standalone.crt", EXPIRING_VALIDITY_DAYS);

        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", cert.toString(), "pem", DAYS_TO_NOTIFY);
        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void sameCertificateReachedThroughFolderAndLiteralFileEntryNotifiesOnlyOnce(
            @TempDir final Path dir) throws Exception {
        final Path cert = generateCertFile(dir, "cert.crt", EXPIRING_VALIDITY_DAYS);

        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, dir.toString(), cert.toString(), "crt", DAYS_TO_NOTIFY);
        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void malformedKubeconfigIsSkippedWithoutAbortingTheRestOfTheScan(@TempDir final Path dir)
            throws Exception {
        // unbalanced brackets - genuinely invalid YAML, no certificate/date involved
        Files.writeString(dir.resolve("bad.conf"), "users: [ {name: x, user: {client-certificate-data: \"abc\" ]\n");
        generateKubeconfigFile(dir, "good.conf", EXPIRING_VALIDITY_DAYS);

        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", dir + "/*.conf", "pem", DAYS_TO_NOTIFY);
        // bad.conf must be logged and skipped, not throw out of monitor() and abort good.conf
        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    private static Path generateCertFile(final Path dir, final String fileName, final int validityDays)
            throws IOException, InterruptedException {
        final Path cert = dir.resolve(fileName);
        Files.writeString(cert, generateCertificatePem(dir, fileName, validityDays));
        return cert;
    }

    private static Path generateKubeconfigFile(final Path dir, final String fileName, final int validityDays)
            throws IOException, InterruptedException {
        final Path kubeconfig = dir.resolve(fileName);
        final String certData = stripPemMarkers(generateCertificatePem(dir, fileName, validityDays));
        Files.writeString(kubeconfig, String.format(KUBECONFIG_TEMPLATE, certData));
        return kubeconfig;
    }

    private static String generateCertificatePem(final Path workDir, final String alias, final int validityDays)
            throws IOException, InterruptedException {
        final Path keystore = workDir.resolve(alias + ".p12");
        final Path exported = workDir.resolve(alias + ".pem.out");
        runKeytool("-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=" + alias, "-validity", String.valueOf(validityDays),
                "-keystore", keystore.toString(), "-storetype", "PKCS12",
                "-storepass", "changeit", "-keypass", "changeit");
        runKeytool("-exportcert", "-alias", alias, "-keystore", keystore.toString(),
                "-storepass", "changeit", "-rfc", "-file", exported.toString());
        return Files.readString(exported);
    }

    private static void runKeytool(final String... args) throws IOException, InterruptedException {
        final String keytool = System.getProperty("java.home") + File.separator + "bin" + File.separator + "keytool";
        final ProcessBuilder builder = new ProcessBuilder(keytool);
        builder.command().addAll(Arrays.asList(args));
        builder.redirectErrorStream(true);
        final Process process = builder.start();
        final String output = new String(process.getInputStream().readAllBytes());
        if (process.waitFor() != 0) {
            throw new IllegalStateException("keytool failed: " + output);
        }
    }

    private static String stripPemMarkers(final String pem) {
        return Arrays.stream(pem.split("\\R"))
                .filter(line -> !line.startsWith("-----"))
                .collect(Collectors.joining());
    }

}
