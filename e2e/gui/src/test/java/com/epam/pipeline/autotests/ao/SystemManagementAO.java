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
import com.codeborne.selenide.ex.ElementNotFound;
import com.codeborne.selenide.impl.Alias;
import com.epam.pipeline.autotests.utils.Utils;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.codeborne.selenide.CollectionCondition.sizeGreaterThan;
import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.enabled;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.matchText;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Selectors.withText;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selectors.byId;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selectors.byXpath;
import static com.codeborne.selenide.Selectors.withText;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.actions;
import static com.codeborne.selenide.WebDriverRunner.driver;
import static com.epam.pipeline.autotests.ao.Primitive.SYSTEM_LOGS_TAB;
import static com.epam.pipeline.autotests.utils.C.ADMIN_TOKEN_IS_SERVICE;
import static com.epam.pipeline.autotests.utils.C.DEFAULT_TIMEOUT;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.combobox;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.comboboxDropdown;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.inputOf;
import static java.lang.String.format;
import static java.time.Duration.ofMillis;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.testng.Assert.assertTrue;

public class SystemManagementAO extends SettingsPageAO {

    public SystemManagementAO(PipelinesLibraryAO pipelinesLibraryAO) {
        super(pipelinesLibraryAO);
    }

    public final Map<Primitive, SelenideElement> elements = initialiseElements(
            entry(SYSTEM_LOGS_TAB, $(byClassName("section-logs")).find(byText("LOGS")))
    );

    public SystemLogsAO switchToSystemLogs() {
        click(SYSTEM_LOGS_TAB);
        if ("false".equalsIgnoreCase(ADMIN_TOKEN_IS_SERVICE)) {
            return new SystemLogsAO();
        }
        return new SystemLogsAO().setIncludeServiceAccountEventsOption();
    }

    public class SystemLogsAO implements AccessObject<SystemLogsAO> {

        private ElementsCollection containerLogs() {
            sleep(10, SECONDS);
            return $(byClassName("ystem-logs__container"))
                    .$(byClassName("ant-table-tbody"))
                    .shouldBe(exist, ofMillis(DEFAULT_TIMEOUT))
                    .findAll(byClassName("ant-table-row"));
        }

        public SelenideElement getInfoRow(final String message, final String user, final String type) {
	    int attempt = 0;
            int maxAttempts = 10;
            List<String> userFilters = getMultiSelectFilterValues("User");
            List<String> serviceFilters = getMultiSelectFilterValues("Service");
            List<String> typeFilters = getMultiSelectFilterValues("Type");
            String messageFilter = getMessageFilter();
            containerLogs().shouldBe(sizeGreaterThan(0), ofMillis(DEFAULT_TIMEOUT));
            while (containerLogs().stream().filter(r ->
                    r.has(matchText(message)) && r.has(text(type))).count() == 0
                    && attempt < maxAttempts) {
                sleep(3, SECONDS);
                refresh();
                attempt ++;
                setIncludeServiceAccountEventsOption();
                filterBySelectedValues("User", userFilters);
                filterBySelectedValues("Service", serviceFilters);
                filterBySelectedValues("Type", typeFilters);
                filterByMessage(messageFilter);
            }
            return containerLogs().stream()
                    .filter(r -> r.has(matchText(message)) && r.has(text(type)))
                    .findFirst()
                    .orElseThrow(() -> {
                        String screenshotName = format("SystemLogsFor%s_%s", user, Utils.randomSuffix());
                        screenshot(screenshotName);
                        return new NoSuchElementException(format("Supposed log info '%s' is not found.",
                                format("%s message for %s with %s type. Screenshot: %s", message, user, type,
                                        screenshotName)));
                    });
        }

        /**
         * Returns the first row that matches and is younger than {@code maxAgeSeconds}. Rows with the same text
         * from earlier events are skipped, and the logs are reloaded until a recent row is indexed or
         * {@code timeoutSeconds} pass.
         */
        public SelenideElement getRecentInfoRow(final String message, final String user, final String type,
                                                final int maxAgeSeconds, final int timeoutSeconds) {
            final List<String> userFilters = getMultiSelectFilterValues("User");
            final List<String> serviceFilters = getMultiSelectFilterValues("Service");
            final List<String> typeFilters = getMultiSelectFilterValues("Type");
            final String messageFilter = getMessageFilter();
            final long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
            while (true) {
                final Optional<SelenideElement> row = containerLogs().stream()
                        .filter(r -> r.has(matchText(message)) && r.has(text(type)))
                        .filter(r -> isRecent(r, maxAgeSeconds))
                        .findFirst();
                if (row.isPresent()) {
                    return row.get();
                }
                if (System.currentTimeMillis() > deadline) {
                    final String screenshotName = format("SystemLogsFor%s_%s", user, Utils.randomSuffix());
                    screenshot(screenshotName);
                    throw new NoSuchElementException(format(
                            "No log info '%s' for %s with %s type younger than %d s within %d s. Screenshot: %s",
                            message, user, type, maxAgeSeconds, timeoutSeconds, screenshotName));
                }
                sleep(3, SECONDS);
                refresh();
                setIncludeServiceAccountEventsOption();
                filterBySelectedValues("User", userFilters);
                filterBySelectedValues("Service", serviceFilters);
                filterBySelectedValues("Type", typeFilters);
                filterByMessage(messageFilter);
            }
        }

        /**
         * Returns the first row that matches and was logged at {@code since} or later. Rows with the same text
         * from earlier events are skipped, and the logs are reloaded until such a row is indexed or
         * {@code timeoutSeconds} pass.
         */
        public SelenideElement getInfoRowLoggedSince(final String message, final String user, final String type,
                                                     final LocalDateTime since, final int timeoutSeconds) {
            final List<String> userFilters = getMultiSelectFilterValues("User");
            final List<String> serviceFilters = getMultiSelectFilterValues("Service");
            final List<String> typeFilters = getMultiSelectFilterValues("Type");
            final String messageFilter = getMessageFilter();
            final long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
            while (true) {
                final Optional<SelenideElement> row = containerLogs().stream()
                        .filter(r -> r.has(matchText(message)) && r.has(text(type)))
                        .filter(r -> !Utils.validateDateTimeString(r.findAll("td").get(0).getText()).isBefore(since))
                        .findFirst();
                if (row.isPresent()) {
                    return row.get();
                }
                if (System.currentTimeMillis() > deadline) {
                    final String screenshotName = format("SystemLogsFor%s_%s", user, Utils.randomSuffix());
                    screenshot(screenshotName);
                    throw new NoSuchElementException(format(
                            "No log info '%s' for %s with %s type logged since %s within %d s. Screenshot: %s",
                            message, user, type, since, timeoutSeconds, screenshotName));
                }
                sleep(3, SECONDS);
                refresh();
                setIncludeServiceAccountEventsOption();
                filterBySelectedValues("User", userFilters);
                filterBySelectedValues("Service", serviceFilters);
                filterBySelectedValues("Type", typeFilters);
                filterByMessage(messageFilter);
            }
        }

        private boolean isRecent(final SelenideElement row, final int maxAgeSeconds) {
            final LocalDateTime rowTime = Utils.validateDateTimeString(row.findAll("td").get(0).getText());
            return Duration.between(rowTime, LocalDateTime.now()).getSeconds() < maxAgeSeconds;
        }

        public List<String> getMultiSelectFilterValues(String filterName) {
            return $(filterBy(filterName))
                    .$$(By.className("ant-select-selection__choice")).texts();
        }

        public String getMessageFilter() {
            return $(filterBy("Message")).$(byXpath("./input"))
                    .getAttribute("value");
        }

        public SystemLogsAO filterByField(final String fieldName, final String value) {
            // an option is matched by its whole text when there is one: a substring match picks the first option
            // containing the value, e.g. a user "CPD_TEST_E2E_ADMIN" listed before "E2E_ADMIN"
            context().find(combobox(fieldName)).shouldBe(visible).click();
            final SelenideElement dropdown = $(comboboxDropdown());
            dropdown.find(withText(value)).shouldBe(visible);
            final SelenideElement exactOption = dropdown.find(byText(value));
            (exactOption.exists() ? exactOption : dropdown.find(withText(value))).shouldBe(visible).click();
            click(byText(fieldName));
            return this;
        }

        public SystemLogsAO filterBySelectedValues(String filterName, List<String> list) {
            if (!list.isEmpty()) {
                context().find(combobox(filterName)).shouldBe(visible).click();
                for (String value : list) {
                    String value1 =
                            (value.contains(" ")) ? value.substring(0, value.indexOf(" ")) : value;
                    $(comboboxDropdown())
                            .find(withText(value1))
                            .shouldBe(visible).click();
                }
                click(byText(filterName));
            }
            return this;
         }

        public SystemLogsAO filterByMessage(final String message) {
            if(!message.equals("")) {
                setValue(inputOf(filterBy("Message")), message);
                pressEnter();
            }
            return this;
         }

        public SystemLogsAO pressEnter() {
            actions().sendKeys(Keys.ENTER).perform();
            return this;
        }

        public void validateTimeOrder(final SelenideElement info1, final SelenideElement info2) {
            sleep(5, SECONDS);
            LocalDateTime td1 = Utils.validateDateTimeString(info1.findAll("td").get(0).getText());
            LocalDateTime td2 = Utils.validateDateTimeString(info2.findAll("td").get(0).getText());
            screenshot(format("SystemLogsValidateTimeOrder-%s", Utils.randomSuffix()));
            assertTrue(td1.isAfter(td2) || td1.isEqual(td2));
        }

        public SystemLogsAO validateRow(final String message, final String user, final String type) {
            final SelenideElement infoRow = getInfoRow(message, user, type);
            infoRow.should(exist);
            infoRow.findAll("td").get(3).shouldHave(text(user));
            return this;
        }

        public String getUserId(final SelenideElement element) {
            final String message = getMessage(element);
            final Pattern pattern = Pattern.compile("\\d+");
            final Matcher matcher = pattern.matcher(getMessage(element));
            if (!matcher.find()) {
                final String screenName = format("SystemLogsGetUserId_%s", Utils.randomSuffix());
                screenshot(screenName);
                throw new ElementNotFound(driver(), new Alias(element.getAlias()), 
                          format("Could not get user id from message: %s. Screenshot: %s.png", message, screenName), exist);
            }
            return matcher.group();
        }

        private By filterBy(final String name) {
            containerLogs().shouldBe(sizeGreaterThan(0), ofMillis(DEFAULT_TIMEOUT));return byXpath(format("(//*[contains(@class, 'ilters__filter') and .//*[text()='%s']])[last()]", name));
        }

        private String getMessage(final SelenideElement element) {
            return element.findAll("td").get(2).getText();
        }

        public SystemLogsAO clearFiltersBy(final String name) {
            actions().moveToElement($(combobox(name))).build().perform();
            if ($(filterBy(name)).find(byClassName("ant-select-selection__clear")).isDisplayed()) {
                $(filterBy(name)).find(byClassName("ant-select-selection__clear")).shouldBe(visible).click();
            }
            return this;
        }

        public SystemLogsAO setIncludeServiceAccountEventsOption() {
            if ($(byId("show-hide-advanced")).shouldBe(enabled).has(text("Show advanced"))) {
                click(byId("show-hide-advanced"));
            }
            if (!$(byXpath(".//span[.='Include Service Account Events']/preceding-sibling::span"))
                    .has(cssClass("ant-checkbox-checked"))) {
                click(byXpath(".//span[.='Include Service Account Events']/preceding-sibling::span"));
            }
            return this;
        }
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return elements;
    }
}
