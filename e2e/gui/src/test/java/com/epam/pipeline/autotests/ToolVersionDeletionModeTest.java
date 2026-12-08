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
package com.epam.pipeline.autotests;

import com.epam.pipeline.autotests.ao.ToolVersions;
import com.epam.pipeline.autotests.mixins.Navigation;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.PlatformApi;
import com.epam.pipeline.autotests.utils.RegistryApi;
import com.epam.pipeline.autotests.utils.TestCase;
import com.fasterxml.jackson.databind.JsonNode;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static com.codeborne.selenide.Selenide.open;
import static com.codeborne.selenide.Selenide.sleep;
import static java.lang.String.format;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.stream.Collectors.toList;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * The deletion of a tool version that shares its image with other versions: the tag only or the whole image (5038).
 *
 * Two tools of the default tool group are created for the test, straight in the registry: their tags are copies of
 * the images of {@link C#TOOL_WITHOUT_DEFAULT_SETTINGS} and {@link C#TESTING_TOOL_NAME}, so several tags of a tool
 * point to one image. The registry notifies the API of each tag, which registers the tool and records the digests
 * the GUI compares. The images themselves are not changed: only their blobs are mounted into the new repositories.
 */
public class ToolVersionDeletionModeTest extends AbstractBfxPipelineTest implements Navigation {

    private static final String SHARED_1 = "shared-1";
    private static final String SHARED_2 = "shared-2";
    private static final String SHARED_3 = "shared-3";
    private static final String OTHER = "other";
    private static final long REGISTRATION_TIMEOUT_MILLIS = 5 * 60 * 1000;
    private static final long REGISTRATION_POLL_MILLIS = 5 * 1000;
    private static final long REPUSH_AFTER_MILLIS = 30 * 1000;

    private final String registry = C.DEFAULT_REGISTRY;
    private final String group = C.DEFAULT_GROUP;
    private final String sharedImage = C.TOOL_WITHOUT_DEFAULT_SETTINGS + ":latest";
    private final String otherImage = C.TESTING_TOOL_NAME + ":latest";
    // 5038_1, 5038_2 and 5038_3 run one after another on this tool, 5038_4 on the other one. The names are fixed: the
    // registry can't delete a repository, so a run reuses the repositories of the previous one instead of adding two
    // empty ones to the registry catalog each time
    private final String tagTool = format("%s/e2e-5038-tag", group);
    private final String imageTool = format("%s/e2e-5038-image", group);
    private final Map<String, String> digests = new HashMap<>();

    @BeforeClass
    public void createTools() {
        open(C.ROOT_ADDRESS);
        // a tool a previous run left behind, e.g. an interrupted one, is deleted with its tags
        deleteTools();
        createTool(tagTool, asList(SHARED_1, SHARED_2, SHARED_3));
        createTool(imageTool, asList(SHARED_1, SHARED_2));
        // the GUI loads the tools of the registries once, so it is reloaded to show the new tools
        open(C.ROOT_ADDRESS);
    }

    @AfterClass(alwaysRun = true)
    public void deleteTools() {
        open(C.ROOT_ADDRESS);
        for (final String tool : asList(tagTool, imageTool)) {
            // each tool on its own: a failed deletion of one shall not keep the other one
            try {
                if (findTool(tool).isPresent()) {
                    PlatformApi.call("DELETE", format("tool/delete?registry=%s&image=%s&hard=true",
                            C.DEFAULT_REGISTRY_IP, tool), null);
                }
            } catch (RuntimeException | AssertionError e) {
                System.err.printf("The tool %s is not deleted: %s%n", tool, e.getMessage());
            }
        }
    }

    @Test
    @TestCase({"5038_1"})
    public void versionWithoutSharedImageIsDeletedWithoutDeletionModes() {
        versions(tagTool, versions -> versions
                .ensureVersionsAre(OTHER, SHARED_1, SHARED_2, SHARED_3)
                .ensureVersionHasDigest(SHARED_2, digest(tagTool, SHARED_1))
                .ensureVersionHasDigest(SHARED_3, digest(tagTool, SHARED_1))
                .openVersionDeletion(OTHER)
                .ensureTitleIs(OTHER)
                .ensureNoDeletionModes()
                .delete()
                .ensureVersionsAre(SHARED_1, SHARED_2, SHARED_3));
    }

    @Test(dependsOnMethods = "versionWithoutSharedImageIsDeletedWithoutDeletionModes")
    @TestCase({"5038_2"})
    public void imageOfEveryVersionCannotBeDeleted() {
        versions(tagTool, versions -> versions
                .ensureVersionsAre(SHARED_1, SHARED_2, SHARED_3)
                .openVersionDeletion(SHARED_1)
                .ensureTitleIs(SHARED_1)
                .ensureSharingVersions(SHARED_1, SHARED_2, SHARED_3)
                .ensureTagOnlySelected()
                .ensureImageDeletionDisabled(SHARED_2, SHARED_3)
                .cancel()
                .ensureVersionsAre(SHARED_1, SHARED_2, SHARED_3));
    }

    @Test(dependsOnMethods = "imageOfEveryVersionCannotBeDeleted")
    @TestCase({"5038_3"})
    public void tagOnlyDeletionKeepsTheVersionsOfTheSameImage() {
        final String digest = digest(tagTool, SHARED_1);
        versions(tagTool, versions -> versions
                .ensureVersionsAre(SHARED_1, SHARED_2, SHARED_3)
                .openVersionDeletion(SHARED_1)
                .ensureTagOnlySelected()
                .delete()
                .ensureVersionsAre(SHARED_2, SHARED_3)
                .ensureVersionHasDigest(SHARED_2, digest)
                .ensureVersionHasDigest(SHARED_3, digest));
        assertEquals(sorted(RegistryApi.tags(tagTool)), asList(SHARED_2, SHARED_3),
                format("The registry tags of %s", tagTool));
    }

    @Test
    @TestCase({"5038_4"})
    public void imageDeletionDeletesTheVersionsOfTheSameImage() {
        versions(imageTool, versions -> versions
                .ensureVersionsAre(OTHER, SHARED_1, SHARED_2)
                .openVersionDeletion(SHARED_1)
                .ensureSharingVersions(SHARED_1, SHARED_2)
                .ensureTagOnlySelected()
                .ensureImageDeletionEnabled(SHARED_2)
                .selectImageDeletion(SHARED_2)
                .delete()
                .ensureVersionsAre(OTHER));
        assertEquals(RegistryApi.tags(imageTool), singletonList(OTHER),
                format("The registry tags of %s", imageTool));
    }

    private void versions(final String tool, final Function<ToolVersions, ToolVersions> actions) {
        tools().perform(registry, group, tool, description ->
                actions.apply(description.versions().showAllVersions()));
    }

    /**
     * Puts the image shared by the given tags and one other image (the tag {@link #OTHER}) into a new repository, and
     * waits until the API registers it as a tool with the digests of all its tags.
     *
     * The registry may notify the API of a push before it links the tag to the manifest: the API then finds no
     * manifest of the tag and records no digest of it, and is not notified again. So a tag the tool does not list
     * with a digest {@link #REPUSH_AFTER_MILLIS} after its push is pushed again: the same manifest under the same tag,
     * which notifies the API once more, now of a tag that exists. A failed push is retried the same way.
     */
    private void createTool(final String tool, final List<String> sharedTags) {
        final Map<String, String> sources = new LinkedHashMap<>();
        sharedTags.forEach(tag -> sources.put(tag, sharedImage));
        sources.put(OTHER, otherImage);
        sources.forEach((tag, source) -> RegistryApi.copyImage(source, tool, tag));
        long pushed = System.currentTimeMillis();
        final long deadline = pushed + REGISTRATION_TIMEOUT_MILLIS;
        while (true) {
            final Map<String, String> toolDigests = findTool(tool)
                    .flatMap(found -> PlatformApi.find(format("tool/%d/attributes", found.path("id").asLong())))
                    .map(this::versionDigests)
                    .orElseGet(HashMap::new);
            final List<String> missing = sources.keySet().stream()
                    .filter(tag -> toolDigests.getOrDefault(tag, "").isEmpty())
                    .collect(toList());
            if (missing.isEmpty() && toolDigests.size() == sources.size()) {
                toolDigests.forEach((version, digest) -> digests.put(tool + ":" + version, digest));
                break;
            }
            assertTrue(System.currentTimeMillis() < deadline, format("The tool %s with the digests of %d versions "
                    + "is not registered in %d s: %s", tool, sources.size(), REGISTRATION_TIMEOUT_MILLIS / 1000,
                    toolDigests));
            if (!missing.isEmpty() && System.currentTimeMillis() - pushed > REPUSH_AFTER_MILLIS) {
                System.err.printf("No digest of %s:%s is recorded yet, the tags are pushed again%n", tool, missing);
                for (final String tag : missing) {
                    try {
                        RegistryApi.copyImage(sources.get(tag), tool, tag);
                    } catch (IllegalStateException e) {
                        System.err.printf("%s:%s is not pushed again, retried later: %s%n", tool, tag,
                                e.getMessage());
                    }
                }
                pushed = System.currentTimeMillis();
            }
            sleep(REGISTRATION_POLL_MILLIS);
        }
        final String sharedDigest = digest(tool, sharedTags.get(0));
        sharedTags.forEach(tag -> assertEquals(digest(tool, tag), sharedDigest,
                format("The digest of %s:%s", tool, tag)));
        assertTrue(!digest(tool, OTHER).equals(sharedDigest), format("%s:%s has the digest of %s:%s",
                tool, OTHER, tool, sharedTags.get(0)));
    }

    private Optional<JsonNode> findTool(final String tool) {
        return PlatformApi.find(format("tool/load?registry=%s&image=%s", C.DEFAULT_REGISTRY_IP, tool));
    }

    private Map<String, String> versionDigests(final JsonNode description) {
        final Map<String, String> result = new HashMap<>();
        description.path("versions").forEach(version -> result.put(version.path("version").asText(),
                version.path("attributes").path("digest").asText("")));
        return result;
    }

    private String digest(final String tool, final String version) {
        return digests.get(tool + ":" + version);
    }

    private List<String> sorted(final List<String> values) {
        final String[] array = values.toArray(new String[0]);
        Arrays.sort(array);
        return asList(array);
    }
}
