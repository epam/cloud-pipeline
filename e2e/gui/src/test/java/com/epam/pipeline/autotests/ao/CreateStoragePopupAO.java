/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.listener.Cloud;

import java.util.Map;

import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.not;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.by;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selectors.byId;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selectors.byXpath;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.epam.pipeline.autotests.ao.Primitive.CANCEL;
import static com.epam.pipeline.autotests.ao.Primitive.CLOUD_REGION;
import static com.epam.pipeline.autotests.ao.Primitive.CREATE;
import static com.epam.pipeline.autotests.ao.Primitive.ENABLE_VERSIONING;
import static com.epam.pipeline.autotests.ao.Primitive.SENSITIVE_STORAGE;
import static java.util.concurrent.TimeUnit.MILLISECONDS;

public class CreateStoragePopupAO extends StorageContentAO.AbstractEditStoragePopUpAO<CreateStoragePopupAO, PipelinesLibraryAO> {
    private final Map<Primitive, SelenideElement> elements = initialiseElements(
            super.elements(),
            entry(CANCEL, $(byId("edit-storage-dialog-cancel-button"))),
            entry(CREATE, $(byId("edit-storage-dialog-create-button"))),
            entry(SENSITIVE_STORAGE, context().find(byText("Sensitive storage"))
                    .parent().find(byClassName("ant-checkbox"))),
            entry(CLOUD_REGION, context().find(byXpath(".//*[contains(text(), 'Cloud region')]"))
                    .closest(".ant-row").find(by("role", "combobox"))),
            entry(ENABLE_VERSIONING, context().find(byText("Enable versioning"))
                    .parent().find(byClassName("ant-checkbox")))
    );

    public CreateStoragePopupAO() {
        super(new PipelinesLibraryAO());
    }

    public PipelinesLibraryAO clickCancel() {
        return click(CANCEL).ensure(CANCEL, not(visible)).parent();
    }

    /**
     * Clicks Create and waits for the request to end: for the dialog to close, or for the error message of a failed
     * request, which leaves the dialog open with the message shown for 5 s (client/.../browser/forms/
     * DataStorageEditDialog.js, modalFooter; Folder.js, createStorage). The dialog has no footer while the request
     * is under way, so CREATE is not visible then even when the request fails, and can't tell the two apart. After
     * an error the dialog is left open for the caller, which may check the message (EPMCMBIBPC-491); a dialog still
     * open with no message is cancelled before failing, as it would cover the page for the tests that follow.
     */
    public PipelinesLibraryAO clickCreateButton() {
        click(CREATE);
        // visible ones only: a dialog once closed stays in the page, hidden, with a path field of the same id
        final ElementsCollection path = $$(byId("edit-storage-storage-path-input")).filter(visible);
        final ElementsCollection error = $$(byClassName("ant-message-error")).filter(visible);
        final long deadline = System.currentTimeMillis() + C.DEFAULT_TIMEOUT;
        while (!path.isEmpty() && error.isEmpty() && System.currentTimeMillis() < deadline) {
            sleep(500, MILLISECONDS);
        }
        if (!path.isEmpty() && error.isEmpty()) {
            if (get(CANCEL).isDisplayed()) {
                click(CANCEL);
            }
            throw new AssertionError("The storage dialog is still open after Create, with no error message");
        }
        return parent();
    }

    public PipelinesLibraryAO clickCreateAndCancel() {
        return click(CREATE).click(CANCEL).parent();
    }

    public CreateStoragePopupAO setStoragePath(String storageName) {
        $(byId("edit-storage-storage-path-input")).shouldBe(visible).setValue(storageName);
        return this;
    }

    public CreateStoragePopupAO clickSensitiveStorageCheckbox() {
        return click(SENSITIVE_STORAGE);
    }

    public CreateStoragePopupAO clickEnableVersioningCheckbox() {
        return click(ENABLE_VERSIONING);
    }

    public CreateStoragePopupAO setEnableVersioning(boolean isChecked) {
        if(C.CLOUD_PROVIDER.equalsIgnoreCase(Cloud.AZURE.name())) {
            if(get(ENABLE_VERSIONING).has(cssClass("ant-checkbox-checked"))) {
                clickEnableVersioningCheckbox();
            }
        } else {
            if((!isChecked && get(ENABLE_VERSIONING).has(cssClass("ant-checkbox-checked"))) ||
                    (isChecked && !get(ENABLE_VERSIONING).has(cssClass("ant-checkbox-checked")))) {
                clickEnableVersioningCheckbox();
            }
        }
        return this;
    }

    @Override
    public PipelinesLibraryAO ok() {
        return clickCreateButton();
    }

    @Override
    public PipelinesLibraryAO cancel() {
        return clickCancel();
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return elements;
    }
}
