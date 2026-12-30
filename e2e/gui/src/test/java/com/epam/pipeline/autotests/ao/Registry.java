/*
 * Copyright 2017-2021 EPAM Systems, Inc. (https://www.epam.com/)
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

import com.codeborne.selenide.SelenideElement;
import org.openqa.selenium.By;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.visible;
import static com.epam.pipeline.autotests.ao.Primitive.CREATE_GROUP;
import static com.epam.pipeline.autotests.ao.Primitive.EDIT_REGISTRY;
import static com.epam.pipeline.autotests.ao.Primitive.GROUP;
import static com.epam.pipeline.autotests.ao.Primitive.GROUPS_LIST;
import static com.epam.pipeline.autotests.ao.Primitive.GROUPS_SEARCH;
import static com.epam.pipeline.autotests.ao.Primitive.GROUP_SETTINGS;
import static com.epam.pipeline.autotests.ao.Primitive.REGISTRY_SETTINGS;
import static com.epam.pipeline.autotests.ao.Primitive.SETTINGS;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.button;
import static java.util.concurrent.TimeUnit.SECONDS;

public class Registry implements AccessObject<Registry> {

    private final Map<Primitive, SelenideElement> elements;
    private final ToolsPage tools;

    public Registry(final ToolsPage toolsPage) {
        elements = toolsPage.elements();
        this.tools = toolsPage;
    }

    public Registry groupWithin(final String groupName, final Consumer<ToolGroup> group) {
        changeGroupTo(groupName);
        group.accept(new ToolGroup(this, groupName));
        return this;
    }

    public <PAGE> PAGE group(final String groupName, final Function<ToolGroup, PAGE> group) {
        changeGroupTo(groupName);
        return group.apply(new ToolGroup(this, groupName));
    }

    private void changeGroupTo(final String groupName) {
        sleep(1, SECONDS);
        if (!get(GROUP).getText().equals(groupName)) {
            click(GROUP);
            // With tool filters shown (the default "Top used" one is enough), the groups sit in an "All groups"
            // panel that opens collapsed, so their buttons are not rendered. A search opens that panel and narrows
            // it to the matching groups (and the personal one); without filters it just narrows the list.
            setValue(GROUPS_SEARCH, groupName);
            get(GROUPS_LIST).find(button(groupName)).shouldBe(visible).click();
            ensure(GROUP, text(groupName));
        }
    }

    /**
     * Opens the groups dropdown of the header, unless it is open already: a click would close it then.
     */
    public Registry openGroupsList() {
        sleep(1, SECONDS);
        if (!get(GROUPS_LIST).isDisplayed()) {
            click(GROUP);
        }
        return ensure(GROUPS_LIST, visible);
    }

    /**
     * The card of an entry of the "ui.tools.filters" preference in the groups dropdown
     * (client/.../tools/DockerRegistriesGroupsList.js renders it with the id "group-<entry id>-filter").
     */
    public SelenideElement filterCard(final String entryId) {
        return get(GROUPS_LIST).find(By.id(String.format("group-%s-filter", entryId)));
    }

    /**
     * The button of a tool group in the groups dropdown, "group-<group id>-button".
     */
    public SelenideElement groupButton(final long groupId) {
        return get(GROUPS_LIST).find(By.id(String.format("group-%d-button", groupId)));
    }

    public Registry selectFilter(final String entryId) {
        openGroupsList();
        filterCard(entryId).shouldBe(visible).click();
        return this;
    }

    /**
     * Expands the "All groups" panel of the dropdown, which opens collapsed while the entries of "ui.tools.filters"
     * are shown.
     */
    public Registry expandAllGroups() {
        openGroupsList();
        final SelenideElement panel = get(GROUPS_LIST).find(By.className("ant-collapse-item"));
        panel.shouldBe(visible).shouldHave(text("All groups"));
        if (!panel.has(cssClass("ant-collapse-item-active"))) {
            panel.find(By.className("ant-collapse-header")).click();
        }
        panel.shouldHave(cssClass("ant-collapse-item-active"));
        return this;
    }

    public Registry edit(final Consumer<RegistryEditionPopup> registry) {
        click(SETTINGS);
        hover(REGISTRY_SETTINGS);
        click(EDIT_REGISTRY);
        registry.accept(new RegistryEditionPopup());
        return this;
    }

    public Registry createGroup(final Consumer<ToolGroupAdditionPopup> group) {
        click(SETTINGS).hover(GROUP_SETTINGS).click(CREATE_GROUP);
        group.accept(new ToolGroupAdditionPopup(this));
        return this;
    }

    public Registry ensureGroupsAreVisible() {
        sleep(1, SECONDS);
        click(GROUP).ensure(GROUPS_LIST, visible);
        return this;
    }

    public Registry ensureGroupAreAvailable(List<String> groupNames) {
        click(GROUP);
        sleep(1, SECONDS);
        // as when a group is selected: with tool filters shown the groups sit in a collapsed "All groups" panel, and
        // a search opens it to the matching ones
        groupNames.forEach(groupName -> {
            setValue(GROUPS_SEARCH, groupName);
            get(GROUPS_LIST).find(button(groupName)).shouldBe(visible);
        });
        clear(GROUPS_SEARCH);
        return this;
    }

    public Registry ensureGroupAreNotAvailable(List<String> groupNames) {
        // the dropdown may be open already, e.g. after ensureGroupAreAvailable: a click would close it
        if (!get(GROUPS_LIST).isDisplayed()) {
            click(GROUP);
        }
        sleep(1, SECONDS);
        // a search narrows the list (and opens the collapsed "All groups" panel), so a group it does not show is not
        // available to the user
        groupNames.forEach(groupName -> {
            setValue(GROUPS_SEARCH, groupName);
            sleep(1, SECONDS);
            get(GROUPS_LIST).find(button(groupName)).shouldNot(exist);
        });
        clear(GROUPS_SEARCH);
        return this;
    }

    @Override
    public SelenideElement context() {
        return tools.context();
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return elements;
    }
}
