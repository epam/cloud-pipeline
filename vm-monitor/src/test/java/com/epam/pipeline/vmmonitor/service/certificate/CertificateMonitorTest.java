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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class CertificateMonitorTest {

    private static final String FIXTURES = "src/test/resources/certificate";
    private static final int DAYS_TO_NOTIFY = 30;

    private final CertificateNotifier notifier = mock(CertificateNotifier.class);

    @Test
    public void folderEntryIsMaskFilteredAndParsedAsRawCertificate() {
        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, FIXTURES + "/folder-scan", "", "crt", DAYS_TO_NOTIFY);

        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void globEntryResolvesKubeconfigClientCertificatesAndNotifiesOnlyTheExpiringOne() {
        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", FIXTURES + "/kubeconfig-glob/*.conf", "pem", DAYS_TO_NOTIFY);

        monitor.monitor();

        // kubeconfig-glob/ has two conf files: one with an expiring cert, one with a 10-year-valid one
        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void literalFileEntryEndingInConfIsParsedAsKubeconfig() {
        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", FIXTURES + "/single/standalone.conf", "pem", DAYS_TO_NOTIFY);

        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void literalFileEntryNotEndingInConfIsParsedAsRawCertificate() {
        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", FIXTURES + "/single/standalone.crt", "pem", DAYS_TO_NOTIFY);

        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void sameCertificateReachedThroughFolderAndLiteralFileEntryNotifiesOnlyOnce() {
        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, FIXTURES + "/folder-scan", FIXTURES + "/folder-scan/cert.crt", "crt", DAYS_TO_NOTIFY);

        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

    @Test
    public void malformedKubeconfigIsSkippedWithoutAbortingTheRestOfTheScan() {
        final CertificateMonitor monitor = new CertificateMonitor(
                notifier, "", FIXTURES + "/malformed/*.conf", "pem", DAYS_TO_NOTIFY);

        // malformed/ has an unparseable bad.conf alongside a well-formed, expiring good.conf -
        // the bad one must be logged and skipped, not throw out of monitor() and abort good.conf
        monitor.monitor();

        verify(notifier, times(1)).notifyExpiringCertificate(any(PkiCertificate.class));
    }

}
