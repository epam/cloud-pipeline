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
package com.epam.pipeline.autotests.ao;

import com.codeborne.selenide.CollectionCondition;
import com.codeborne.selenide.SelenideElement;

import static com.codeborne.selenide.Condition.disabled;
import static com.codeborne.selenide.Condition.enabled;
import static com.codeborne.selenide.Condition.exactText;
import static com.codeborne.selenide.Condition.hidden;
import static com.codeborne.selenide.Condition.selected;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selenide.$$;
import static org.openqa.selenium.By.className;
import static org.openqa.selenium.By.id;
import static org.openqa.selenium.By.tagName;

/**
 * The dialog that confirms the deletion of a tool version (client/.../tools/tool-deletion-warning). When the version
 * shares its image with other versions, it names them and offers to delete the tag only or the whole image.
 */
public class ToolVersionDeletionAO {

    private static final String TAG_ONLY = "Delete tag only";
    private static final String IMAGE_PREFIX = "Delete image (also removes tags: ";

    private final ToolVersions parent;
    private final SelenideElement dialog;

    public ToolVersionDeletionAO(final ToolVersions parent) {
        this.parent = parent;
        this.dialog = $$(className("ant-modal-content")).filterBy(visible)
                .findBy(text("This operation cannot be undone"))
                .shouldBe(visible);
    }

    public ToolVersionDeletionAO ensureTitleIs(final String version) {
        dialog.find(tagName("h2"))
                .shouldHave(text(String.format("Are you sure you want to delete version '%s'?", version)));
        return this;
    }

    /**
     * The dialog names the versions which point to the same image, in the order the GUI lists them.
     */
    public ToolVersionDeletionAO ensureSharingVersions(final String version, final String... sharingVersions) {
        dialog.shouldHave(text(String.format("Version %s points to the same image as %s %s.", version,
                sharingVersions.length > 1 ? "versions" : "version", String.join(", ", sharingVersions))));
        option(TAG_ONLY).shouldBe(visible);
        option(imageOption(sharingVersions)).shouldBe(visible);
        return this;
    }

    public ToolVersionDeletionAO ensureNoDeletionModes() {
        dialog.findAll(className("ant-radio-wrapper")).shouldHave(CollectionCondition.size(0));
        dialog.shouldNotHave(text("points to the same image"));
        return this;
    }

    public ToolVersionDeletionAO ensureTagOnlySelected() {
        radio(TAG_ONLY).shouldBe(selected);
        return this;
    }

    public ToolVersionDeletionAO ensureImageDeletionEnabled(final String... sharingVersions) {
        radio(imageOption(sharingVersions)).shouldBe(enabled);
        return this;
    }

    public ToolVersionDeletionAO ensureImageDeletionDisabled(final String... sharingVersions) {
        radio(imageOption(sharingVersions)).shouldBe(disabled);
        dialog.shouldHave(text("Every version of the tool points to this image, it cannot be deleted."));
        return this;
    }

    public ToolVersionDeletionAO selectImageDeletion(final String... sharingVersions) {
        option(imageOption(sharingVersions)).click();
        radio(imageOption(sharingVersions)).shouldBe(selected);
        return this;
    }

    public ToolVersions delete() {
        dialog.find(id("remove-button-delete")).shouldBe(enabled).click();
        dialog.shouldBe(hidden);
        return parent;
    }

    public ToolVersions cancel() {
        dialog.find(id("remove-button-cancel")).shouldBe(enabled).click();
        dialog.shouldBe(hidden);
        return parent;
    }

    private String imageOption(final String... sharingVersions) {
        return IMAGE_PREFIX + String.join(", ", sharingVersions) + ")";
    }

    private SelenideElement option(final String label) {
        return dialog.findAll(className("ant-radio-wrapper")).findBy(exactText(label));
    }

    private SelenideElement radio(final String label) {
        return option(label).find(tagName("input"));
    }
}
