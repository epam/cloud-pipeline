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

import com.codeborne.selenide.SelenideElement;
import com.codeborne.selenide.WebDriverRunner;
import com.epam.pipeline.autotests.ao.MetadataSectionAO;
import com.epam.pipeline.autotests.ao.Registry;
import com.epam.pipeline.autotests.ao.ToolGroup;
import com.epam.pipeline.autotests.ao.ToolGroupEditionPopup;
import com.epam.pipeline.autotests.mixins.Authorization;
import com.epam.pipeline.autotests.mixins.Navigation;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.PlatformApi;
import com.epam.pipeline.autotests.utils.RegistryApi;
import com.epam.pipeline.autotests.utils.TestCase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.StreamSupport;

import static com.codeborne.selenide.CollectionCondition.size;
import static com.codeborne.selenide.CollectionCondition.sizeGreaterThan;
import static com.codeborne.selenide.CollectionCondition.texts;
import static com.codeborne.selenide.Condition.exactText;
import static com.codeborne.selenide.Condition.exactValue;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.not;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selectors.byCssSelector;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selectors.withText;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.open;
import static com.codeborne.selenide.Selenide.sleep;
import static com.epam.pipeline.autotests.ao.Primitive.CREATE_PERSONAL_GROUP;
import static com.epam.pipeline.autotests.ao.Primitive.CREATE_PERSONAL_GROUP_FROM_SETTINGS;
import static com.epam.pipeline.autotests.ao.Primitive.DELETE_GROUP;
import static com.epam.pipeline.autotests.ao.Primitive.EDIT_GROUP;
import static com.epam.pipeline.autotests.ao.Primitive.GROUP;
import static com.epam.pipeline.autotests.ao.Primitive.GROUPS_LIST;
import static com.epam.pipeline.autotests.ao.Primitive.GROUPS_SEARCH;
import static com.epam.pipeline.autotests.ao.Primitive.GROUP_SETTINGS;
import static com.epam.pipeline.autotests.ao.Primitive.NAME;
import static com.epam.pipeline.autotests.ao.Primitive.SETTINGS;
import static com.epam.pipeline.autotests.ao.Primitive.SHOW_METADATA;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.button;
import static java.lang.String.format;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * An entry of the "ui.tools.filters" preference with "personalGroup": true is the personal tool group of the user
 * (5248): it offers to create the group, shows the group with its tools, issues, attributes and actions, hides the
 * duplicate "Personal" item of the groups dropdown, and is dropped where the user can not have a personal group.
 *
 * The cases run as the admin of the tests, whose personal tool group is deleted before and after the class (as in
 * {@link ToolsTest}), and 5248_4 as {@link C#CLEAN_HISTORY_LOGIN}, whose permissions on the default registry are set
 * back after it. The preference is used as the deployment has it when it already has such an entry; otherwise an
 * entry is added for the class and the previous value is saved back after it. No run is launched: the tool of the
 * personal group is a copy of {@link C#TOOL_WITHOUT_DEFAULT_SETTINGS} made in the registry.
 */
public class ToolsPersonalGroupFilterTest extends AbstractBfxPipelineTest implements Navigation, Authorization {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FILTERS_PREFERENCE = "ui.tools.filters";
    private static final String TEST_ENTRY_ID = "e2e-5248-personal";
    private static final String TEST_ENTRY_TITLE = "E2E personal tools";
    private static final String NOT_FOUND = "Personal tool group was not found in registry.";
    private static final String NO_TOOLS = "No tools found";
    // the groups dropdown labels the personal group "Personal" (client/.../tools/DockerRegistriesGroupsList.js)
    private static final String PERSONAL = "Personal";
    private static final String ATTRIBUTE_KEY = "e2e-5248";
    private static final String ATTRIBUTE_VALUE = "personal";
    private static final String TOOL_NAME = "e2e-5248";
    // AclPermission: WRITE = 4, NO_WRITE = 8
    private static final int WRITE_BITS = 4 | 8;
    private static final int NO_WRITE = 8;
    private static final long REGISTRATION_TIMEOUT_MILLIS = 5 * 60 * 1000;
    private static final long REGISTRATION_POLL_MILLIS = 5 * 1000;
    private static final long REPUSH_AFTER_MILLIS = 30 * 1000;

    private final String registry = C.DEFAULT_REGISTRY;
    private final String sourceImage = C.TOOL_WITHOUT_DEFAULT_SETTINGS + ":latest";
    private final String user = C.CLEAN_HISTORY_LOGIN;

    private long registryId;
    private String entryId;
    private String entryTitle;
    private JsonNode originalFilters;
    private boolean filtersChanged;
    // set while the registry permissions of the user of 5248_4 differ from the ones it had before the test
    private boolean userMaskChanged;
    private Optional<Integer> originalUserMask = Optional.empty();

    @BeforeClass
    public void prepare() throws IOException {
        open(C.ROOT_ADDRESS);
        registryId = defaultRegistry().path("id").asLong();
        deletePersonalGroup();
        preparePersonalGroupEntry();
        // the GUI loads the preferences and the registries once, when the page loads
        open(C.ROOT_ADDRESS);
    }

    /**
     * Each step on its own, as the admin: a failed one shall not keep the others from restoring the shared state.
     */
    @AfterClass(alwaysRun = true)
    public void restore() {
        final List<Runnable> steps = new ArrayList<>();
        steps.add(() -> open(C.ROOT_ADDRESS));
        steps.add(this::logoutIfNeeded);
        steps.add(() -> loginAs(admin));
        steps.add(() -> open(C.ROOT_ADDRESS));
        steps.add(() -> {
            if (userMaskChanged) {
                restoreUserMask();
            }
        });
        steps.add(this::deletePersonalGroup);
        steps.add(() -> {
            if (filtersChanged) {
                restoreFilters();
            }
        });
        AssertionError failure = null;
        for (final Runnable step : steps) {
            try {
                step.run();
            } catch (RuntimeException | AssertionError e) {
                System.err.printf("A restore step of %s failed: %s%n", getClass().getSimpleName(), e.getMessage());
                if (failure == null) {
                    failure = new AssertionError("The restore of the class failed", e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    @Test
    @TestCase({"5248_1"})
    public void personalGroupEntryOffersToCreateTheGroup() {
        final Registry tools = tools().registry(registry, r -> r);
        tools.selectFilter(entryId);
        ensureAddressEndsWith(format("/tools/%d/%s", registryId, entryId));
        tools.ensure(GROUP, exactText(entryTitle))
                .ensure(byText(NOT_FOUND), visible)
                .ensureVisible(CREATE_PERSONAL_GROUP)
                .ensure(SHOW_METADATA, not(exist))
                .click(CREATE_PERSONAL_GROUP)
                .ensure(withText(NO_TOOLS), visible);
        ensureAddressEndsWith(format("/tools/%d/%s", registryId, entryId));
        tools.ensure(GROUP, exactText(entryTitle))
                .ensureVisible(SHOW_METADATA)
                .click(SETTINGS)
                .hover(GROUP_SETTINGS)
                .ensureVisible(EDIT_GROUP, DELETE_GROUP)
                .ensure(CREATE_PERSONAL_GROUP_FROM_SETTINGS, not(visible));
        closeSettingsMenu();
        assertTrue(findPersonalGroup().isPresent(), format("The personal tool group of %s is not created", C.LOGIN));
    }

    @Test(dependsOnMethods = "personalGroupEntryOffersToCreateTheGroup")
    @TestCase({"5248_2"})
    public void personalGroupEntryShowsTheGroup() throws IOException {
        final JsonNode group = personalGroup();
        final String personalGroupName = group.path("name").asText();
        final String personalTool = personalTool(personalGroupName);
        final long toolId = createPersonalTool(personalTool);
        PlatformApi.call("POST", "issues", JSON.createObjectNode()
                .put("name", "e2e-5248")
                .put("text", "An issue of the tool of the personal group")
                .set("entity", entity(toolId, "TOOL")).toString());
        final ObjectNode data = JSON.createObjectNode();
        data.set(ATTRIBUTE_KEY, JSON.createObjectNode().put("value", ATTRIBUTE_VALUE).put("type", "string"));
        final ObjectNode metadata = JSON.createObjectNode();
        metadata.set("entity", entity(group.path("id").asLong(), "TOOL_GROUP"));
        metadata.set("data", data);
        PlatformApi.call("POST", "metadata/updateKey", metadata.toString());
        open(C.ROOT_ADDRESS);

        final Registry tools = tools().registry(registry, r -> r);
        tools.selectFilter(entryId)
                .ensure(GROUP, exactText(entryTitle));
        $$(byClassName("tools__tool-title")).shouldHave(size(1)).shouldHave(texts(personalTool));
        toolRow(personalTool).find(byClassName("anticon-message")).closest("button")
                .shouldHave(exactText("1"));
        tools.click(SHOW_METADATA);
        new MetadataSectionAO(tools).assertKeyWithValueIsPresent(ATTRIBUTE_KEY, ATTRIBUTE_VALUE);
        tools.click(SETTINGS).hover(GROUP_SETTINGS).click(EDIT_GROUP);
        final ToolGroupEditionPopup edition = new ToolGroupEditionPopup(new ToolGroup(tools, entryTitle));
        edition.ensure(NAME, exactValue(personalGroupName)).cancel();
        edition.context().shouldNotBe(visible);
    }

    @Test(dependsOnMethods = "personalGroupEntryShowsTheGroup")
    @TestCase({"5248_3"})
    public void personalItemIsHiddenUnderAllGroupsButFoundBySearch() {
        final JsonNode group = personalGroup();
        final long personalGroupId = group.path("id").asLong();
        final String personalTool = personalTool(group.path("name").asText());
        final long defaultGroupId = StreamSupport.stream(defaultRegistry().path("groups").spliterator(), false)
                .filter(g -> C.DEFAULT_GROUP.equals(g.path("name").asText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No tool group " + C.DEFAULT_GROUP))
                .path("id").asLong();
        open(C.ROOT_ADDRESS);
        // the dropdown does not list the group shown, nor any private group while a private one is shown: a group
        // other than both is opened first
        final Registry tools = tools().registry(registry, r -> r)
                .groupWithin(C.ANOTHER_GROUP, g -> g.ensure(GROUP, exactText(C.ANOTHER_GROUP)));
        tools.expandAllGroups();
        tools.groupButton(defaultGroupId).shouldBe(visible).shouldHave(exactText(C.DEFAULT_GROUP));
        tools.groupButton(personalGroupId).shouldNot(exist);
        tools.get(GROUPS_LIST).find(button(PERSONAL)).shouldNot(exist);
        tools.setValue(GROUPS_SEARCH, "pers");
        tools.get(GROUPS_LIST).findAll(byCssSelector("[id$='-filter']")).shouldHave(size(0));
        tools.groupButton(personalGroupId).shouldBe(visible).shouldHave(exactText(PERSONAL)).click();
        tools.ensure(GROUP, exactText(PERSONAL));
        ensureAddressEndsWith(format("/tools/%d/%d", registryId, personalGroupId));
        $$(byClassName("tools__tool-title")).shouldHave(texts(personalTool));
    }

    @Test
    @TestCase({"5248_4"})
    public void personalGroupEntryIsDroppedWhereNoPersonalGroupIsAllowed() {
        originalUserMask = registryMask(user);
        userMaskChanged = true;
        setRegistryMask(user, (originalUserMask.orElse(0) & ~WRITE_BITS) | NO_WRITE);
        try {
            logoutIfNeeded();
            loginAs(userWithoutCompletedRuns);
            open(C.ROOT_ADDRESS);
            final JsonNode userRegistry = defaultRegistry();
            assertFalse(userRegistry.path("privateGroupAllowed").asBoolean(true),
                    format("The registry %s allows %s a personal group with the Write permission denied",
                            registry, user));
            final Registry tools = tools().registry(registry, r -> r);
            tools.openGroupsList();
            // the dropdown has rendered its content once it lists a group or an entry
            tools.get(GROUPS_LIST).findAll(byCssSelector("[id^='group-']")).shouldHave(sizeGreaterThan(0));
            tools.filterCard(entryId).shouldNot(exist);
            open(format("%s#/tools/%d/%s", C.ROOT_ADDRESS.replaceAll("/+$", "/"), registryId, entryId));
            $(withText(NO_TOOLS)).shouldBe(visible);
            $(button("CREATE PERSONAL TOOL GROUP")).shouldNot(exist);
            $(byText(NOT_FOUND)).shouldNot(exist);
        } finally {
            // restore() of the class does it again if this fails
            logoutIfNeeded();
            loginAs(admin);
            open(C.ROOT_ADDRESS);
            restoreUserMask();
        }
    }

    /**
     * Uses the first "personalGroup" entry of the preference (the GUI uses the first one only), or adds one.
     */
    private void preparePersonalGroupEntry() throws IOException {
        originalFilters = PlatformApi.find("preferences/" + FILTERS_PREFERENCE)
                .filter(p -> p.has("name"))
                .orElse(null);
        final String value = originalFilters == null ? "" : originalFilters.path("value").asText("").trim();
        final ObjectNode filters = value.isEmpty()
                ? JSON.createObjectNode()
                : (ObjectNode) JSON.readTree(value);
        final Optional<JsonNode> existing = StreamSupport.stream(filters.path("groups").spliterator(), false)
                .filter(entry -> entry.path("personalGroup").asBoolean(false)
                        && entry.path("personalGroup").isBoolean())
                .findFirst();
        if (existing.isPresent()) {
            entryId = existing.get().path("id").asText();
            entryTitle = existing.get().path("title").asText();
            System.out.printf("The \"personalGroup\" entry %s (%s) of %s is used%n", entryId, entryTitle,
                    FILTERS_PREFERENCE);
            return;
        }
        entryId = TEST_ENTRY_ID;
        entryTitle = TEST_ENTRY_TITLE;
        final ArrayNode groups = filters.has("groups") && filters.get("groups").isArray()
                ? (ArrayNode) filters.get("groups")
                : filters.putArray("groups");
        groups.add(JSON.createObjectNode()
                .put("id", TEST_ENTRY_ID)
                .put("title", TEST_ENTRY_TITLE)
                .put("description", "The personal tool group (e2e tests)")
                .put("personalGroup", true));
        final ObjectNode preference = originalFilters == null
                ? JSON.createObjectNode().put("name", FILTERS_PREFERENCE).put("type", "OBJECT")
                    .put("preferenceGroup", "User Interface").put("visible", true)
                : (ObjectNode) originalFilters.deepCopy();
        filtersChanged = true;
        savePreference(preference, JSON.writeValueAsString(filters));
    }

    /**
     * Saves the previous value back, as the admin: a value the deployment never saved is the system default, and
     * the saved one is deleted then.
     */
    private void restoreFilters() {
        if (originalFilters != null && originalFilters.hasNonNull("createdDate")) {
            savePreference(originalFilters, originalFilters.path("value").asText());
        } else {
            PlatformApi.call("DELETE", "preferences/" + FILTERS_PREFERENCE, null);
        }
    }

    private static void savePreference(final JsonNode preference, final String value) {
        final ObjectNode updated = preference.deepCopy();
        updated.put("value", value);
        PlatformApi.call("POST", "preferences", JSON.createArrayNode().add(updated).toString());
    }

    /**
     * The default registry as the current user gets it: "privateGroup" of a group and "privateGroupAllowed" of the
     * registry are computed for that user.
     */
    private JsonNode defaultRegistry() {
        return StreamSupport.stream(PlatformApi.get("dockerRegistry/loadTree").path("registries").spliterator(),
                false)
                .filter(r -> C.DEFAULT_REGISTRY_IP.equals(r.path("path").asText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No registry " + C.DEFAULT_REGISTRY_IP));
    }

    /**
     * The personal group of the admin, and only that one: the API marks "privateGroup" the group named after the
     * current user, and it is owned by the admin.
     */
    private Optional<JsonNode> findPersonalGroup() {
        return StreamSupport.stream(defaultRegistry().path("groups").spliterator(), false)
                .filter(g -> g.path("privateGroup").asBoolean(false))
                .filter(g -> C.LOGIN.equalsIgnoreCase(g.path("owner").asText()))
                .findFirst();
    }

    private JsonNode personalGroup() {
        return findPersonalGroup().orElseThrow(() -> new AssertionError("No personal tool group of " + C.LOGIN));
    }

    /**
     * The tool of the test in the personal group. The name is fixed: the registry can't delete a repository, so a run
     * reuses the one of the previous run.
     */
    private static String personalTool(final String personalGroupName) {
        return format("%s/%s", personalGroupName, TOOL_NAME);
    }

    /**
     * Deletes the personal group of the admin, with its tool: the tool of the test with its registry images first,
     * then the group with whatever else it holds.
     */
    private void deletePersonalGroup() {
        final Optional<JsonNode> group = findPersonalGroup();
        if (!group.isPresent()) {
            return;
        }
        final String personalTool = personalTool(group.get().path("name").asText());
        if (findTool(personalTool).isPresent()) {
            PlatformApi.call("DELETE", format("tool/delete?registry=%s&image=%s&hard=true",
                    C.DEFAULT_REGISTRY_IP, personalTool), null);
        }
        PlatformApi.call("DELETE", format("toolGroup?id=%d&force=true", group.get().path("id").asLong()), null);
    }

    private Optional<JsonNode> findTool(final String tool) {
        return PlatformApi.find(format("tool/load?registry=%s&image=%s", C.DEFAULT_REGISTRY_IP, tool));
    }

    /**
     * Copies the image into the repository of the personal group, and waits until the API registers it as a tool. The
     * registry may notify the API of a push before the tag exists, so the push is repeated while the tool is missing.
     */
    private long createPersonalTool(final String personalTool) {
        RegistryApi.copyImage(sourceImage, personalTool, "latest");
        long pushed = System.currentTimeMillis();
        final long deadline = pushed + REGISTRATION_TIMEOUT_MILLIS;
        while (true) {
            final Optional<JsonNode> tool = findTool(personalTool);
            if (tool.isPresent()) {
                return tool.get().path("id").asLong();
            }
            assertTrue(System.currentTimeMillis() < deadline, format("The tool %s is not registered in %d s",
                    personalTool, REGISTRATION_TIMEOUT_MILLIS / 1000));
            if (System.currentTimeMillis() - pushed > REPUSH_AFTER_MILLIS) {
                try {
                    RegistryApi.copyImage(sourceImage, personalTool, "latest");
                } catch (IllegalStateException e) {
                    System.err.printf("%s is not pushed again, retried later: %s%n", personalTool, e.getMessage());
                }
                pushed = System.currentTimeMillis();
            }
            sleep(REGISTRATION_POLL_MILLIS);
        }
    }

    private static ObjectNode entity(final long id, final String entityClass) {
        return JSON.createObjectNode().put("entityId", id).put("entityClass", entityClass);
    }

    /**
     * The settings menu of the header covers the page with a layer (client/.../special/dropdown-wrapper) that takes
     * any click outside the menu, e.g. the one of resetMouse() on the logo, and closes the menu on it.
     */
    private static void closeSettingsMenu() {
        final SelenideElement outside = $(byCssSelector("[class*='drop-down-outside']"));
        outside.shouldBe(visible).click();
        outside.shouldNotBe(visible);
    }

    private static SelenideElement toolRow(final String image) {
        return $$(byClassName("tools__tool-row")).findBy(text(image));
    }

    private static void ensureAddressEndsWith(final String suffix) {
        final long deadline = System.currentTimeMillis() + C.DEFAULT_TIMEOUT;
        String url = WebDriverRunner.url();
        while (!url.endsWith(suffix) && System.currentTimeMillis() < deadline) {
            sleep(500);
            url = WebDriverRunner.url();
        }
        assertTrue(url.endsWith(suffix), format("The address %s does not end with %s", url, suffix));
    }

    /**
     * The permission mask of the user's own entry on the default registry, if it has one.
     */
    private Optional<Integer> registryMask(final String user) {
        return StreamSupport.stream(PlatformApi.get(format("grant?id=%d&aclClass=DOCKER_REGISTRY", registryId))
                .path("permissions").spliterator(), false)
                .filter(p -> p.path("sid").path("principal").asBoolean(false))
                .filter(p -> user.equalsIgnoreCase(p.path("sid").path("name").asText()))
                .map(p -> p.path("mask").asInt())
                .findFirst();
    }

    private void setRegistryMask(final String user, final int mask) {
        PlatformApi.call("POST", "grant", JSON.createObjectNode()
                .put("aclClass", "DOCKER_REGISTRY")
                .put("id", registryId)
                .put("mask", mask)
                .put("principal", true)
                .put("userName", user).toString());
    }

    private void restoreUserMask() {
        if (originalUserMask.isPresent()) {
            setRegistryMask(user, originalUserMask.get());
        } else {
            PlatformApi.call("DELETE", format("grant?id=%d&aclClass=DOCKER_REGISTRY&user=%s&isPrincipal=true",
                    registryId, user), null);
        }
        assertEquals(registryMask(user), originalUserMask,
                format("The permissions of %s on the registry %s", user, registry));
        userMaskChanged = false;
    }
}
