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

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.utils.Utils;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.SearchContext;
import org.openqa.selenium.WebElement;

import java.util.List;
import java.util.Map;

import static com.codeborne.selenide.CollectionCondition.sizeGreaterThan;
import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.exactTextCaseSensitive;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.value;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byId;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selectors.byXpath;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.actions;
import static com.codeborne.selenide.Selenide.switchTo;
import static com.epam.pipeline.autotests.ao.Primitive.CONFIGURATION;
import static com.epam.pipeline.autotests.ao.Primitive.SERVICES;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.button;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toList;
import static org.openqa.selenium.By.className;
import static org.testng.Assert.fail;

public class NavigationHomeAO implements AccessObject<NavigationHomeAO> {

    public static By panel(final String panelName) {
        return new By() {
            @Override
            public List<WebElement> findElements(final SearchContext context) {
                return $(".home-page__global-container")
                        .findAll(".home-page__panel").stream()
                        .filter(element -> element.has(text(panelName)))
                        .collect(toList());
            }
        };
    }
    private final Map<Primitive, SelenideElement> elements = initialiseElements(
            entry(CONFIGURATION, $(button("Configure"))),
            entry(SERVICES, $(byText("Services")).closest(".cp-panel"))
    );

    public GlobalSearchAO globalSearch() {
        actions().sendKeys(Keys.chord(Keys.CONTROL, "F")).perform();
        return new GlobalSearchAO();
    }

    public ConfigureDashboardPopUp configureDashboardPopUpOpen() {
        click(CONFIGURATION);
        return new ConfigureDashboardPopUp(this);
    }

    public NavigationHomeAO checkNoServicesLabel() {
        $(byText("There are no services")).shouldBe(visible);
        return this;
    }

    public NavigationHomeAO checkEndpointsLinkOnServicesPanel(String endpoint) {
        get(SERVICES).find(byText(endpoint)).shouldBe(visible);
        return this;
    }

    public NavigationHomeAO checkServiceToolPath(String endpoint, String registry,
                                                 String group, String name, String runId) {
        serviceCardByRunId(runId).shouldHave(text(registry), text(group), text(name), text(endpoint));
        return this;
    }

    private SelenideElement serviceCardByRunId(String runId) {
        return get(SERVICES).find(byText(format("pipeline-%s", runId))).ancestor(".ant-card-body");
    }

    public ToolPageAO openEndpointLink(String endpoint, String runId) {
        serviceCardByRunId(runId).click();
        switchTo().window(1);
        return new ToolPageAO(endpoint);
    }

    public NavigationHomeAO checkSSHLinkIsDisplayedOnServicesPanel(String runId) {
        serviceSshLink(runId).shouldBe(visible);
        return this;
    }

    public NavigationHomeAO checkSSHLinkIsNotDisplayedOnServicesPanel(String runId) {
        serviceSshLink(runId).shouldNotBe(visible);
        return this;
    }

    public ShellAO openSSHLink(String runId) {
        serviceSshLink(runId).hover().closest("a").shouldBe(visible).click();
        switchTo().window(1);
        switchTo().frame(0);
        return new ShellAO();
    }

    private SelenideElement serviceSshLink(String runId) {
        return serviceCardByRunId(runId).hover().parent().find(byText("SSH"));
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return elements;
    }

    public DataPanelAO dataPanel() {
        return new DataPanelAO();
    }

    /**
     * The "Data" widget of the Dashboard (client/src/components/main/home/panels/MyDataPanel.js): a card per storage,
     * and one per favourite folder before them, named after the folder, with the full path of the folder below.
     * Favourite cards go first (CardsPanel.js) and have the class {@code cards-panel__favourite-item}; the star of a
     * card is shown on hover only, unless the card is a favourite. The widget shows 10 cards and a "Show more" link.
     */
    public static class DataPanelAO implements AccessObject<DataPanelAO> {

        private static final String FAVOURITE_ITEM = "cards-panel__favourite-item";

        public DataPanelAO() {
            context().shouldBe(visible);
            // the storages load after the panel
            context().find(".cp-panel-card").shouldBe(visible);
        }

        @Override
        public SelenideElement context() {
            // the title is "Data", shown in upper case by the stylesheet: the DOM text is compared
            return $(byXpath(".//div[contains(@class, 'home-page__panel')]"
                    + "[.//span[contains(@class, 'home-page__panel-header-title')][normalize-space(.) = 'Data']]"));
        }

        public ElementsCollection cards() {
            return context().findAll(".cp-panel-card");
        }

        public SelenideElement card(final String title) {
            return context().find(byXpath(format(".//div[contains(@class, 'cp-panel-card')]"
                    + "[.//span[contains(@class, 'storage-name')][normalize-space(.) = '%s']]", title)));
        }

        public String cardTitle(final SelenideElement card) {
            return card.find(".storage-name").text();
        }

        public List<String> cardTitles() {
            return cards().stream().map(this::cardTitle).collect(toList());
        }

        /**
         * Opens more pages of cards with "Show more" until at least {@code count} cards are shown.
         */
        public DataPanelAO showAtLeast(final int count) {
            for (int page = 0; cards().size() < count && page < 20; page++) {
                final SelenideElement showMore = context().find(byXpath(".//a[normalize-space(.) = 'Show more']"));
                if (!showMore.exists()) {
                    break;
                }
                showMore.scrollIntoView(false).click();
                sleep(1, SECONDS);
            }
            return this;
        }

        public DataPanelAO validateCardAt(final int index, final String title) {
            cards().shouldHave(sizeGreaterThan(index));
            cards().get(index).find(".storage-name").shouldHave(exactTextCaseSensitive(title));
            return this;
        }

        /**
         * The second line of a card: the path of the storage, or the full path of a favourite folder.
         */
        public DataPanelAO validateCardPath(final String title, final String path) {
            card(title).shouldBe(visible).find(byXpath("./div/div[contains(@class, 'card-content')]/div[2]"))
                    .shouldHave(exactTextCaseSensitive(path));
            return this;
        }

        public DataPanelAO validateFavourite(final String title, final boolean favourite) {
            final SelenideElement card = card(title).shouldBe(visible);
            // not over a card: a hovered card shows the star of the other state
            context().find(".home-page__panel-header-title").hover();
            if (favourite) {
                card.shouldHave(cssClass(FAVOURITE_ITEM));
                card.find(".cards-panel__favourite-selector").shouldBe(visible);
            } else {
                card.shouldNotHave(cssClass(FAVOURITE_ITEM));
            }
            return this;
        }

        public DataPanelAO validateNoCard(final String title) {
            card(title).shouldNot(exist);
            return this;
        }

        public DataPanelAO clickStar(final String title) {
            final SelenideElement card = card(title).shouldBe(visible);
            card.scrollIntoView(false).hover();
            card.find(".cards-panel__card-favourite-container").shouldBe(visible).click();
            // a hovered star shows what a click would do (CardsPanel.css): the empty star on a favourite card, so
            // the mouse leaves the card before the card is checked
            context().find(".home-page__panel-header-title").hover();
            return this;
        }

        public DataPanelAO search(final String text) {
            context().find("input").shouldBe(visible).setValue(text);
            sleep(1, SECONDS);
            return this;
        }

        public DataPanelAO clearSearch() {
            final SelenideElement input = context().find("input").shouldBe(visible);
            Utils.clearTextField(input);
            input.shouldHave(value(""));
            sleep(1, SECONDS);
            return this;
        }

        public StorageContentAO open(final String title) {
            card(title).shouldBe(visible).find(".storage-name").click();
            $(byId("refresh-storage-button")).shouldBe(visible);
            return new StorageContentAO();
        }
    }

    public static class ConfigureDashboardPopUp extends PopupAO<ConfigureDashboardPopUp, NavigationHomeAO> {

        public ConfigureDashboardPopUp(NavigationHomeAO parentAO) {
            super(parentAO);
        }

        public ConfigureDashboardPopUp markCheckboxByName(String name) {
            if (name.equals("Services")) {
                SelenideElement checkBox = context().shouldBe(visible)
                        .find(byXpath(format(".//span[.='%s']/preceding-sibling::span", name)));
                if(!checkBox.has(cssClass("ant-checkbox-checked"))) {
                    checkBox.click();
                }
            } else {
                fail("Wrong checkbox name was selected");
            }
            return this;
        }

        @Override
        public SelenideElement context() {
            return Utils.getPopupByTitle("Configure dashboard");
        }
    }
}
