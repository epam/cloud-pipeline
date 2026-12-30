/*
 * Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package com.epam.pipeline.vmmonitor.service.certificate;

import com.epam.pipeline.vmmonitor.model.cert.PkiCertificate;
import com.epam.pipeline.vmmonitor.service.Monitor;
import io.fabric8.kubernetes.api.model.AuthInfo;
import io.fabric8.kubernetes.api.model.Config;
import io.fabric8.kubernetes.api.model.NamedAuthInfo;
import io.fabric8.kubernetes.client.internal.KubeConfigUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
public class CertificateMonitor implements Monitor {

    private static final String DELIMITER = ",";
    private static final String KUBECONFIG_SUFFIX = ".conf";

    private final List<String> directoriesToScan;
    private final List<String> pathsToScan;
    private final List<String> certificateMasks;
    private final int daysToNotify;
    private final CertificateNotifier notifier;

    @Autowired
    public CertificateMonitor(final CertificateNotifier notifier,
                              @Value("${monitor.cert.scan.folders}") final String directoriesToScan,
                              @Value("${monitor.cert.scan.paths:}") final String pathsToScan,
                              @Value("${monitor.cert.file.masks:pem}") final String certificateMasks,
                              @Value("${monitor.cert.expiration.notification.days:5}") final int daysToNotify) {
        this.notifier = notifier;
        this.directoriesToScan = Arrays.asList(directoriesToScan.split(DELIMITER));
        this.pathsToScan = Arrays.asList(pathsToScan.split(DELIMITER));
        this.certificateMasks = Arrays.asList(certificateMasks.split(DELIMITER));
        this.daysToNotify = daysToNotify;
    }

    private enum ParseKind { RAW_CERT, KUBECONFIG }

    @Override
    public void monitor() {
        final Map<Path, ParseKind> candidates = new LinkedHashMap<>();
        directoriesToScan.forEach(dir -> collectFromFolder(dir, candidates));
        pathsToScan.forEach(entry -> collectFromPathEntry(entry, candidates));
        candidates.forEach(this::checkExpiration);
    }

    // a scan.paths entry is a folder (as now), a literal file, or - if neither exists as-is - a glob
    // shortcut: a folder entry always parses its mask-matched files as raw certs, even a .conf one -
    // point a .paths entry at the file or a glob instead if it's a kubeconfig, not at its folder
    private void collectFromPathEntry(final String entry, final Map<Path, ParseKind> candidates) {
        if (StringUtils.isBlank(entry)) {
            return;
        }
        final Path path = Paths.get(entry);
        if (Files.isDirectory(path)) {
            collectFromFolder(entry, candidates);
        } else if (Files.isRegularFile(path)) {
            addCandidate(path, candidates);
        } else {
            collectFromGlob(path, candidates);
        }
    }

    private void collectFromGlob(final Path globPath, final Map<Path, ParseKind> candidates) {
        final Path parent = globPath.getParent();
        final String pattern = globPath.getFileName().toString();
        if (parent == null || !Files.isDirectory(parent)) {
            log.error("Cannot resolve glob {}: parent directory does not exist", globPath);
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(parent, pattern)) {
            stream.forEach(matched -> {
                if (Files.isRegularFile(matched)) {
                    addCandidate(matched, candidates);
                }
            });
        } catch (IOException | DirectoryIteratorException e) {
            // DirectoryIteratorException wraps an IOException hit mid-iteration (e.g. a permission
            // error on one entry) - one bad entry must not abort resolving the rest of this glob.
            log.error("Error resolving glob {}: {}", globPath, e.getMessage());
        }
    }

    private void collectFromFolder(final String dirPath, final Map<Path, ParseKind> candidates) {
        if (StringUtils.isBlank(dirPath)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(Paths.get(dirPath))) {
            paths.filter(this::isCertFile).forEach(path -> addCandidate(path, ParseKind.RAW_CERT, candidates));
        } catch (IOException e) {
            log.error("Error during {} scanning: {}!", dirPath, e.getMessage());
        }
    }

    // glob matches and literal files aren't mask-filtered - parse kind is decided by extension instead
    private void addCandidate(final Path path, final Map<Path, ParseKind> candidates) {
        final ParseKind kind = path.toString().endsWith(KUBECONFIG_SUFFIX) ? ParseKind.KUBECONFIG : ParseKind.RAW_CERT;
        addCandidate(path, kind, candidates);
    }

    private void addCandidate(final Path path, final ParseKind kind, final Map<Path, ParseKind> candidates) {
        candidates.putIfAbsent(canonicalize(path), kind);
    }

    // resolves symlinks too, so a symlink and its target collapse into one candidate
    private Path canonicalize(final Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    private void checkExpiration(final Path filePath, final ParseKind kind) {
        if (kind == ParseKind.KUBECONFIG) {
            parseKubeconfigCertificates(filePath).forEach(cert -> notifyIfExpiring(cert, filePath));
        } else {
            generateX509Certificate(filePath).ifPresent(cert -> notifyIfExpiring(cert, filePath));
        }
    }

    private void notifyIfExpiring(final X509Certificate certificate, final Path filePath) {
        if (isExpiring(certificate)) {
            notifier.notifyExpiringCertificate(new PkiCertificate(certificate, filePath));
        }
    }

    // KubeConfigUtils.parseConfig() does not guarantee KubernetesClientException on a malformed
    // kubeconfig - e.g. a YAML parser error surfaces as an unwrapped RuntimeException - and one bad
    // file must not abort the scan of every other candidate still waiting in this run.
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private List<X509Certificate> parseKubeconfigCertificates(final Path filePath) {
        try {
            final Config config = KubeConfigUtils.parseConfig(filePath.toFile());
            return config.getUsers().stream()
                .map(NamedAuthInfo::getUser)
                .map(AuthInfo::getClientCertificateData)
                .filter(StringUtils::isNotBlank)
                .map(this::decodeCertificate)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());
        } catch (RuntimeException e) {
            log.error("Error parsing kubeconfig {}: {}", filePath, e.getMessage());
            return Collections.emptyList();
        }
    }

    private Optional<X509Certificate> decodeCertificate(final String base64Data) {
        return parseX509(new ByteArrayInputStream(Base64.getDecoder().decode(base64Data)));
    }

    private Optional<X509Certificate> generateX509Certificate(final Path pathToFile) {
        try (FileInputStream fis = new FileInputStream(pathToFile.toString());
             BufferedInputStream bis = new BufferedInputStream(fis)) {
            log.debug("Reading certificate from file {}", pathToFile.toAbsolutePath());
            return parseX509(bis);
        } catch (IOException e) {
            log.error("Error generating certificate from {}: {}", pathToFile, e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<X509Certificate> parseX509(final InputStream certStream) {
        try {
            final CertificateFactory factory = CertificateFactory.getInstance("X.509");
            return Optional.of((X509Certificate) factory.generateCertificate(certStream));
        } catch (CertificateException e) {
            log.error("Error parsing certificate: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private boolean isCertFile(final Path pathToFile) {
        return Files.isRegularFile(pathToFile)
               && certificateMasks.stream().anyMatch(mask -> pathToFile.toString().endsWith(mask));
    }

    private boolean isExpiring(final X509Certificate certificate) {
        log.debug("Certificate for {} expires after {}", certificate.getSubjectDN(), certificate.getNotAfter());
        final LocalDateTime expirationDate = LocalDateTime
            .ofInstant(certificate.getNotAfter().toInstant(), ZoneId.systemDefault());
        return LocalDateTime.now().plusDays(daysToNotify).isAfter(expirationDate);
    }

}
