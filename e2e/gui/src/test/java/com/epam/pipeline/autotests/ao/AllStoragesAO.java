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

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.utils.Utils;
import org.openqa.selenium.By;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static com.codeborne.selenide.CollectionCondition.size;
import static com.codeborne.selenide.CollectionCondition.sizeGreaterThan;
import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.exactTextCaseSensitive;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.value;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byAttribute;
import static com.codeborne.selenide.Selectors.byCssSelector;
import static com.codeborne.selenide.Selectors.byId;
import static com.codeborne.selenide.Selectors.byXpath;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.webdriver;
import static com.codeborne.selenide.WebDriverConditions.urlContaining;
import static java.lang.String.format;
import static java.time.Duration.ofSeconds;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toList;

/**
 * The "All storages" page of the Library (client/src/components/pipelines/browser/Browser.js): favourite folders,
 * then favourite storages, then the other storages (storage-rows.js). A favourite row has a small star titled
 * "Favourite" on its icon, a favourite folder row is named {@code <storage name>/<folder path>} and has a folder icon.
 */
public class AllStoragesAO implements AccessObject<AllStoragesAO> {

    private static final String ROWS = "#pipelines-library-split-pane-right tr.ant-table-row";
    private static final String FAVOURITE_STAR = "td.browser__tree-item-type i[title='Favourite']";
    private static final By SHOW_ONLY_FAVOURITES = byXpath(
            ".//label[contains(@class, 'ant-checkbox-wrapper')][normalize-space(.) = 'Show only favourites']");

    public AllStoragesAO() {
        searchField().shouldBe(visible);
        // the list loads after the page: its first row is shown once it has
        sleep(2, SECONDS);
    }

    private SelenideElement searchField() {
        return $(byAttribute("placeholder", "Search storages"));
    }

    private ElementsCollection rows() {
        return $$(byCssSelector(ROWS));
    }

    private static String rowName(final SelenideElement row) {
        return row.find(byCssSelector("span.object-name")).text();
    }

    /**
     * The row whose name is exactly {@code name}.
     */
    public SelenideElement row(final String name) {
        return $(byXpath(format(".//*[@id='pipelines-library-split-pane-right']//tr[contains(@class, 'ant-table-row')]"
                + "[.//span[contains(@class, 'object-name')][normalize-space(.) = '%s']]", name)));
    }

    /**
     * The names of the rows of the current page, in order.
     */
    public List<String> rowNames() {
        if (!rows().first().exists()) {
            return Collections.emptyList();
        }
        return rows().stream().map(AllStoragesAO::rowName).collect(toList());
    }

    public AllStoragesAO validateRowNameAt(final int index, final String name) {
        rows().shouldHave(sizeGreaterThan(index));
        rows().get(index).find(byCssSelector("span.object-name")).shouldHave(exactTextCaseSensitive(name));
        return this;
    }

    public AllStoragesAO validateRowNameAtIsNot(final int index, final String name) {
        if (rows().size() > index) {
            final String actual = rowName(rows().get(index));
            if (name.equals(actual)) {
                throw new AssertionError(format("Row %d of All storages is %s", index + 1, name));
            }
        }
        return this;
    }

    public AllStoragesAO validateRowsAre(final String... names) {
        rows().shouldHave(size(names.length));
        for (int index = 0; index < names.length; index++) {
            validateRowNameAt(index, names[index]);
        }
        return this;
    }

    public AllStoragesAO validateFavouriteStar(final String name, final boolean favourite) {
        final SelenideElement star = row(name).shouldBe(visible).find(byCssSelector(FAVOURITE_STAR));
        if (favourite) {
            star.shouldBe(visible);
        } else {
            star.shouldNot(exist);
        }
        return this;
    }

    public AllStoragesAO validateFolderIcon(final String name) {
        row(name).shouldBe(visible).find(byCssSelector("td.browser__tree-item-type i.anticon-folder"))
                .shouldBe(visible);
        return this;
    }

    /**
     * Only {@code count} rows of the page have the star, the first ones.
     */
    public AllStoragesAO validateFavouriteRowsCount(final int count) {
        $$(byCssSelector(ROWS + " " + FAVOURITE_STAR)).shouldHave(size(count));
        for (int index = 0; index < count; index++) {
            rows().get(index).find(byCssSelector(FAVOURITE_STAR)).shouldBe(visible);
        }
        return this;
    }

    public AllStoragesAO search(final String text) {
        searchField().shouldBe(visible).setValue(text);
        sleep(1, SECONDS);
        return this;
    }

    public AllStoragesAO clearSearch() {
        Utils.clearTextField(searchField().shouldBe(visible));
        searchField().shouldHave(value(""));
        sleep(1, SECONDS);
        return this;
    }

    private SelenideElement showOnlyFavourites() {
        return $(SHOW_ONLY_FAVOURITES);
    }

    public AllStoragesAO setShowOnlyFavourites(final boolean checked) {
        final SelenideElement checkbox = showOnlyFavourites().shouldBe(visible);
        if (checkbox.find(byCssSelector(".ant-checkbox")).has(cssClass("ant-checkbox-checked")) != checked) {
            checkbox.click();
        }
        if (checked) {
            checkbox.find(byCssSelector(".ant-checkbox")).shouldHave(cssClass("ant-checkbox-checked"));
        } else {
            checkbox.find(byCssSelector(".ant-checkbox")).shouldNotHave(cssClass("ant-checkbox-checked"));
        }
        sleep(1, SECONDS);
        return this;
    }

    public AllStoragesAO validateEmptyWithNoFavourites() {
        rows().shouldHave(size(0));
        $(byCssSelector("#pipelines-library-split-pane-right .ant-table-placeholder"))
                .shouldHave(exactTextCaseSensitive("There are no favourites"));
        return this;
    }

    /**
     * Opens a row: a click on the list can be lost, as with {@code PipelinesLibraryAO.openStorageFromTable}, so it is
     * clicked again until a storage page is shown.
     */
    public StorageContentAO open(final String name) {
        Utils.clickUntilShown(row(name).find(byCssSelector("span.object-name")),
                () -> webdriver().shouldHave(urlContaining("/storage/"), ofSeconds(10)), 3);
        $(byId("refresh-storage-button")).shouldBe(visible);
        return new StorageContentAO();
    }

    /**
     * "Show only favourites" is a checkbox of the All storages page only.
     */
    public static void validateNoShowOnlyFavouritesCheckbox() {
        $(SHOW_ONLY_FAVOURITES).shouldNot(exist);
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return Collections.emptyMap();
    }
}
