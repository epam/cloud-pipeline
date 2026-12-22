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

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.CollectionCondition;
import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import com.epam.pipeline.autotests.mixins.Authorization;
import com.epam.pipeline.autotests.utils.Utils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.SearchContext;
import org.openqa.selenium.WebElement;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static com.codeborne.selenide.CollectionCondition.size;
import static com.codeborne.selenide.Condition.*;
import static com.codeborne.selenide.Selectors.*;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.actions;
import static com.epam.pipeline.autotests.ao.Primitive.*;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.button;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.buttonByIconClass;
import static com.epam.pipeline.autotests.utils.PipelineSelectors.menuitem;
import static com.epam.pipeline.autotests.utils.Utils.*;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.stream.Collectors.toList;
import static org.openqa.selenium.By.tagName;
import static org.testng.Assert.assertTrue;

public class SettingsPageAO extends PopupAO<SettingsPageAO, PipelinesLibraryAO> implements AccessObject<SettingsPageAO>,
        Authorization {

    // How long a click on the DELETE, BLOCK or UNBLOCK button of the user dialog may take to show its confirmation,
    // and how often the button is clicked (UsersTabAO.UserEntry.EditUserPopup.clickAndConfirm)
    private static final Duration USER_CONFIRMATION_WAIT = Duration.ofSeconds(5);
    private static final int USER_CONFIRMATION_CLICKS = 3;

    protected PipelinesLibraryAO parentAO;

    @Override
    public SelenideElement context() {
        return $(byId("root-content"));
    }

    private final Map<Primitive, SelenideElement> elements = initialiseElements(
            entry(CLI_TAB, $(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'CLI')]"))),
            entry(SYSTEM_EVENTS_TAB, $(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'System events')]"))),
            entry(USER_MANAGEMENT_TAB, context().find(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'User management')]"))),
            entry(PREFERENCES_TAB, context().find(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'Preferences')]"))),
            entry(SYSTEM_LOGS_TAB, context().find(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'System Management')]"))),
            entry(EMAIL_NOTIFICATIONS_TAB, context().find(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'Email notifications')]"))),
            entry(CLOUD_REGIONS_TAB, context().find(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'Cloud regions')]"))),
            entry(SYSTEM_DICTIONARIES_TAB, context().find(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'System Dictionaries')]"))),
            entry(MY_PROFILE, context().find(byXpath(".//*[contains(@class, 'ant-menu-item') and contains(., 'My Profile')]"))),
            entry(OK, context().find(byId("settings-form-ok-button")))
    );

    public SettingsPageAO(PipelinesLibraryAO parent) {
        super(parent);
        this.parentAO = parent;
    }

    @Override
    public Map<Primitive, SelenideElement> elements() {
        return elements;
    }

    public CliAO switchToCLI() {
        click(CLI_TAB);
        return new CliAO(parentAO);
    }

    public SystemEventsAO switchToSystemEvents() {
        click(SYSTEM_EVENTS_TAB);
        return new SystemEventsAO(parentAO);
    }

    public UserManagementAO switchToUserManagement() {
        click(USER_MANAGEMENT_TAB);
        return new UserManagementAO(parentAO);
    }

    public PreferencesAO switchToPreferences() {
        click(PREFERENCES_TAB);
        return new PreferencesAO(parentAO);
    }

    public SystemManagementAO switchToSystemManagement() {
        click(SYSTEM_LOGS_TAB);
        return new SystemManagementAO(parentAO);
    }

    public MyProfileAO switchToMyProfile() {
        click(MY_PROFILE);
        return new MyProfileAO();
    }

    @Override
    public PipelinesLibraryAO cancel() {
        click(CANCEL);
        return parentAO;
    }

    public PipelinesLibraryAO ok() {
        click(OK);
        return parentAO;
    }

    public static class CliAO extends SettingsPageAO {
        public final Map<Primitive, SelenideElement> elements = initialiseElements(
                super.elements(),
                entry(PIPE_CLI, context().findAll("tr").find(text("Pipe CLI"))),
                entry(GIT_CLI, context().findAll("tr").find(text("Git CLI"))),
                entry(GIT_COMMAND, context().find(byCssSelector(".tyles__md-preview")))
        );

        public CliAO(final PipelinesLibraryAO parent) {
            super(parent);
        }

        public CliAO switchGitCLI() {
            click(GIT_CLI);
            return this;
        }

        public CliAO switchPipeCLI() {
            click(PIPE_CLI);
            return this;
        }

        public CliAO ensureCodeHasText(final String text) {
            ensure(GIT_COMMAND, matchText(text));
            return this;
        }

        public CliAO selectOperationSystem(final String operationSystem) {
            final String defaultSystem = $(tagName("b")).parent().find(byClassName("ant-select-selection__rendered"))
                    .getText();
            selectValue(byText(defaultSystem), menuitem(operationSystem));
            return this;
        }

        public CliAO checkOperationSystemInstallationContent(final String content) {
            ensure(byId("pip-install-url-input"), exactText(content));
            return this;
        }

        public String getOperationSystemInstallationContent() {
            return $(byId("pip-install-url-input")).getText().replaceAll("#(.+)\n", "")
                    .replaceAll("\n", " && ");
        }

        public CliAO generateAccessKey() {
            click(byId("generate-access-key-button"));
            return this;
        }

        public String getCLIConfigureCommand() {
            return $(byId("cli-configure-command-text-area")).getText();
        }

        /**
         * Checks that the "CLI configure command" field shows a pipe configure command with the generated access key.
         * The field is shown before the key is generated, so it is checked after the key appears.
         * The name of the pipe binary comes from the CLI templates of the deployment (e.g. "~/pipe configure ...", or
         * a binary renamed by the template), so any binary followed by "configure" is accepted.
         */
        public CliAO ensureConfigureCommandHasAccessKey() {
            final String accessKey = $(byId("access-key")).shouldBe(visible).shouldHave(matchText("\\S{20,}"))
                    .getText().trim();
            $(byId("cli-configure-command-text-area"))
                    .shouldBe(visible)
                    .shouldHave(matchText("\\S*pipe\\S*\\s+configure\\s"), text(accessKey));
            return this;
        }

        @Override
        public Map<Primitive, SelenideElement> elements() {
            return elements;
        }
    }

    public class SystemEventsAO extends SettingsPageAO {
        public static final String NEXT_PAGE = "Next Page";

        public final Map<Primitive, SelenideElement> elements = initialiseElements(
                super.elements(),
                entry(REFRESH, context().find(byId("refresh-notifications-button"))),
                entry(ADD, context().find(byId("add-notification-button"))),
                entry(TABLE, context().find(byClassName("ant-table-content")))
        );

        public SystemEventsAO(PipelinesLibraryAO pipelinesLibraryAO) {
            super(pipelinesLibraryAO);
        }

        @Override
        public Map<Primitive, SelenideElement> elements() {
            return elements;
        }

        public SystemEventsAO ensureTableHasText(String text) {
            ensure(TABLE, matchText(text));
            return this;
        }

        public SystemEventsAO ensureTableHasNoDateText() {
            final SelenideElement table = get(TABLE);
            // the table shows the same placeholder while the notifications are still loading
            table.closest(".ant-spin-container").should(exist).shouldNotHave(cssClass("ant-spin-blur"));
            table.find(byClassName("ant-table-placeholder")).shouldHave(text("No data"));
            return this;
        }

        /**
         * Checks, once the notifications have loaded, that the table holds exactly the given notifications (by
         * title), or shows "No data" when none is given. Only the first page is checked: an environment has only a
         * few notifications of its own. The titles are compared with the row texts, not put into a selector.
         */
        public SystemEventsAO ensureTableHasOnlyEntries(final List<String> titles) {
            if (titles.isEmpty()) {
                return ensureTableHasNoDateText();
            }
            // the table shows 10 events a page: a deployment with more of its own (24 on the deployment tested) spreads them
            // over several pages, so the rows of every page are read, by the numbered page items
            final SelenideElement table = get(TABLE);
            final SelenideElement container = table.closest(".ant-spin-container").should(exist);
            final List<String> shown = new java.util.ArrayList<>();
            int page = 1;
            while (true) {
                container.shouldNotHave(cssClass("ant-spin-blur"));
                table.findAll(byXpath(".//tr[contains(@class, 'ant-table-row-level-0')]"))
                        .shouldHave(CollectionCondition.sizeGreaterThan(0))
                        .forEach(row -> shown.add(row.text()));
                final SelenideElement next = container.find(byClassName("ant-pagination-item-" + (page + 1)));
                if (!next.exists()) {
                    break;
                }
                next.click();
                next.shouldHave(cssClass("ant-pagination-item-active"));
                page++;
            }
            if (page > 1) {
                container.find(byClassName("ant-pagination-item-1")).click();
                container.find(byClassName("ant-pagination-item-1")).shouldHave(cssClass("ant-pagination-item-active"));
            }
            assertTrue(shown.size() == titles.size(), format("System events table holds %d entries (%s), expected %d: %s",
                    shown.size(), shown, titles.size(), titles));
            // whitespace is compared normalized, as Selenide's text() does: a title can end with a space
            // and a row's cells are joined by line breaks
            titles.forEach(title -> assertTrue(shown.stream()
                            .anyMatch(row -> normalized(row).contains(normalized(title))),
                    format("System events table has no entry '%s': %s", title, shown)));
            return this;
        }

        private String normalized(final String text) {
            return text.replaceAll("\\s+", " ").trim();
        }

        public SystemEventsAO ensureTableHasNoText(String text) {
            ensure(TABLE, not(matchText(text)));
            return this;
        }

        public SelenideElement getEntry(String title) {
            sleep(1, SECONDS);
            return elements().get(TABLE)
                    .find(byXpath(
                            format(".//tr[contains(@class, 'ant-table-row-level-0') and contains(., '%s')]", title)));
        }

        public SystemEventsEntry searchForTableEntry(String title) {
            sleep(1, SECONDS);
            while (!getEntry(title).isDisplayed()
                    && $(byTitle(NEXT_PAGE)).has(not(cssClass("ant-pagination-disabled")))) {
                click(byTitle(NEXT_PAGE));
            }
            SelenideElement entry = getEntry(title).shouldBe(visible);
            return new SystemEventsEntry(this, title, entry);
        }

        public CreateNotificationPopup add() {
            click(ADD);
            return new CreateNotificationPopup(this);
        }

        public SystemEventsAO deleteAllEntries() {
            sleep(2, SECONDS);
            List<SelenideElement> entries = getAllEntries();
            if (!entries.isEmpty()) {
                entries.forEach(this::removeEntry);
            }
            return this;
        }

        private List<SelenideElement> getAllEntries() {
            return context().find(byClassName("ant-table-content"))
                    .findAll(byXpath(".//tr[contains(@class, 'ant-table-row-level-0')]"));
        }

        public void deleteTestEntries(final List<String> testEntries) {
            sleep(2, SECONDS);
            testEntries.forEach(notification ->
                    navigationMenu()
                            .settings()
                            .switchToSystemEvents()
                            .removeEntryIfExist(notification));
        }

        private void removeEntry(SelenideElement entry) {
            entry.find(byId("delete-notification-button")).shouldBe(visible, enabled).click();
            new ConfirmationPopupAO<>(this)
                    .ensureTitleIs("Are you sure you want to delete notification")
                    .ok();
        }

        private void removeEntryIfExist(String title) {
            sleep(1, SECONDS);
            while (!getEntry(title).isDisplayed()
                    && $(byTitle(NEXT_PAGE)).has(not(cssClass("ant-pagination-disabled")))) {
                click(byTitle(NEXT_PAGE));
            }
            performIf(byXpath(format(".//tr[contains(@class, 'ant-table-row-level-0') and contains(., '%s')]", title)),
                    exist, entry -> removeEntry(getEntry(title))
            );
        }

        public class CreateNotificationPopup extends PopupAO<CreateNotificationPopup, SystemEventsAO> implements AccessObject<CreateNotificationPopup>{
            public final Map<Primitive, SelenideElement> elements = initialiseElements(
                    entry(TITLE, context().find(By.className("edit-notification-form-title-container")).find(byXpath(".//label[contains(@title, 'Title')]"))),
                    entry(TITLE_FIELD, context().find(By.className("edit-notification-form-title-container")).find(By.className("ant-input-lg"))),
                    entry(BODY, context().find(By.className("edit-notification-form-body-container")).find(byXpath(".//label[contains(@title, 'Body')]"))),
                    entry(BODY_FIELD, context().find(By.className("edit-notification-form-body-container")).find(byId("body"))),
                    entry(SEVERITY, context().find(By.className("edit-notification-form-severity-container")).find(byXpath(".//label[contains(@title, 'Severity')]"))),
                    entry(SEVERITY_COMBOBOX, context().find(By.className("edit-notification-form-severity-container")).find(By.className("ant-select-selection-selected-value"))),
                    entry(STATE, context().find(By.className("edit-notification-form-state-container")).find(byXpath(".//label[contains(@title, 'State')]"))),
                    entry(STATE_CHECKBOX, context().find(By.className("edit-notification-form-state-container")).find(byClassName("ant-checkbox"))),
                    entry(ACTIVE_LABEL, context().find(By.className("edit-notification-form-state-container")).find(byXpath(".//*[text() = 'Active']"))),
                    entry(CANCEL, context().find(byId("edit-notification-form-cancel-button"))),
                    entry(CREATE, context().find(byId("edit-notification-form-create-button")))
            );

            public CreateNotificationPopup(SystemEventsAO parentAO) {
                super(parentAO);
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }

            public CreateNotificationPopup ensureFieldMarkedAsRequired(Primitive field) {
                ensure(field, cssClass("ant-form-item-required"));
                return this;
            }

            public CreateNotificationPopup ensureSeverityIs(String severity) {
                ensure(SEVERITY_COMBOBOX, attribute("title", severity));
                return this;
            }

            public CreateNotificationPopup setTitle(String title) {
                setValue(TITLE_FIELD, title);
                return this;
            }

            public CreateNotificationPopup setBody(String bodyText) {
                setValue(BODY_FIELD, bodyText);
                return this;
            }

            public CreateNotificationPopup setActive() {
                if(!impersonateMode()) {
                    click(STATE_CHECKBOX);
                }
                return this;
            }

            public CreateNotificationPopup selectActive() {
                if (!get(STATE_CHECKBOX).has(cssClass("ant-checkbox-checked"))) {
                    click(STATE_CHECKBOX);
                }
                ensure(STATE_CHECKBOX, cssClass("ant-checkbox-checked"));
                return this;
            }

            public NotificationSeverityCombobox clickCombobox() {
                click(SEVERITY_COMBOBOX);
                return new NotificationSeverityCombobox(this);
            }

            public SystemEventsAO create() {
                click(CREATE);
                return parent();
            }

            public class NotificationSeverityCombobox extends ComboboxAO<NotificationSeverityCombobox, CreateNotificationPopup> {

                private final CreateNotificationPopup parentAO;

                public final Map<Primitive, SelenideElement> elements = initialiseElements(
                        entry(INFO, context().find(byClassName("cp-setting-info"))),
                        entry(WARNING, context().find(byClassName("cp-setting-warning"))),
                        entry(CRITICAL, context().find(byClassName("cp-setting-critical")))
                );

                public NotificationSeverityCombobox(CreateNotificationPopup parentAO) {
                    super(parentAO);
                    this.parentAO = parentAO;
                }

                @Override
                public Map<Primitive, SelenideElement> elements() {
                    return elements;
                }

                @Override
                SelenideElement closingElement() {
                    return parentAO.elements().get(SEVERITY_COMBOBOX);
                }

                public CreateNotificationPopup selectSeverity(Primitive severity) {
                    click(severity);
                    return parentAO;
                }
            }
        }

        public class EditNotificationPopup extends CreateNotificationPopup {

            public final Map<Primitive, SelenideElement> elements = initialiseElements(
                    entry(TITLE, context().find(By.className("edit-notification-form-title-container")).find(byXpath(".//label[contains(@title, 'Title')]"))),
                    entry(TITLE_FIELD, context().find(By.className("edit-notification-form-title-container")).find(By.className("ant-input-lg"))),
                    entry(BODY, context().find(By.className("edit-notification-form-body-container")).find(byXpath(".//label[contains(@title, 'Body')]"))),
                    entry(BODY_FIELD, context().find(By.className("edit-notification-form-body-container")).find(byId("body"))),
                    entry(SEVERITY, context().find(By.className("edit-notification-form-severity-container")).find(byXpath(".//label[contains(@title, 'Severity')]"))),
                    entry(SEVERITY_COMBOBOX, context().find(By.className("edit-notification-form-severity-container")).find(By.className("ant-select-selection-selected-value"))),
                    entry(STATE, context().find(By.className("edit-notification-form-state-container")).find(byXpath(".//label[contains(@title, 'State')]"))),
                    entry(STATE_CHECKBOX, context().find(By.className("edit-notification-form-state-container")).find(byClassName("ant-checkbox"))),
                    entry(ACTIVE_LABEL, context().find(By.className("edit-notification-form-state-container")).find(byXpath(".//*[text() = 'Active']"))),
                    entry(CANCEL, context().find(byId("edit-notification-form-cancel-button"))),
                    entry(SAVE, context().find(byId("edit-notification-form-save-button")))
            );

            public EditNotificationPopup(SystemEventsAO parentAO) {
                super(parentAO);
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }

            public SystemEventsAO save() {
                click(SAVE);
                return parent();
            }

            public EditNotificationPopup titleTo(String newTitle) {
                clear(TITLE_FIELD);
                setTitle(newTitle);
                return this;
            }

            public EditNotificationPopup bodyTo(String newBody) {
                clear(BODY_FIELD);
                setBody(newBody);
                return this;
            }
        }

        public class SystemEventsEntry implements AccessObject<SystemEventsEntry> {
            private final SystemEventsAO parentAO;
            private SelenideElement entry;
            private final Map<Primitive, SelenideElement> elements;
            private String title;

            public SystemEventsEntry(SystemEventsAO parentAO, String title, SelenideElement entry) {
                this.parentAO = parentAO;
                this.title = title;
                this.entry = entry;
                this.elements = initialiseElements(
                        entry(EXPAND, entry.find(byClassName("ant-table-row-collapsed"))),
                        entry(NARROW, entry.find(byClassName("ant-table-row-expanded"))),
                        entry(SEVERITY_ICON, entry.find(byClassName("notification-title-column")).find(byClassName("anticon"))),
                        entry(TITLE, entry.find(byClassName("notification-title-column")).find(byClassName("ant-row"))),
                        entry(DATE, entry.find(byClassName("notification-created-date-column"))),
                        entry(STATE, entry.find(byClassName("ant-checkbox-wrapper")).find(byClassName("ant-checkbox"))),
                        entry(ACTIVE_LABEL, entry.find(byClassName("notification-status-column")).find(byXpath(".//*[text() = 'Active']"))),
                        entry(EDIT, entry.find(byId("edit-notification-button"))),
                        entry(DELETE, entry.find(byId("delete-notification-button")))
                );
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }

            public SystemEventsAO close() {
                return parentAO;
            }

            public SystemEventsEntry ensureSeverityIconIs(String severity) {
                ensure(SEVERITY_ICON, cssClass(format("cp-setting-%s", severity.toLowerCase())));
                return this;
            }

            public SystemEventsEntry ensureCreatedDateIsCurrent(final int maxSeconds) {
                Utils.assertTimePassed(get(DATE).shouldBe(visible).getText(), maxSeconds);
                return this;
            }

            public SystemEventsEntry expand() {
                click(EXPAND);
                return this;
            }

            public SystemEventsEntry narrow() {
                click(NARROW);
                return this;
            }

            public SystemEventsEntry ensureBodyHasText(String bodyText) {
                $(byXpath(format(".//td[contains(., '%s')]/following::tr", title))).shouldHave(text(bodyText));
                return this;
            }

            /**
             * Checks that the table shows no body text: the body is in a separate row that exists only while
             * the notification is expanded.
             */
            public SystemEventsEntry ensureNoBodyText(String bodyText) {
                parentAO.get(TABLE).shouldHave(text(title)).shouldNotHave(text(bodyText));
                return this;
            }

            public SystemEventsEntry changeState() {
                click(STATE);
                return this;
            }

            /**
             * Ticks the "Active" checkbox of the notification unless it is ticked already.
             */
            public SystemEventsEntry activate() {
                return setActiveState(true);
            }

            /**
             * Unticks the "Active" checkbox of the notification unless it is unticked already.
             */
            public SystemEventsEntry deactivate() {
                return setActiveState(false);
            }

            private SystemEventsEntry setActiveState(final boolean active) {
                if (get(STATE).has(cssClass("ant-checkbox-checked")) != active) {
                    click(STATE);
                }
                ensure(STATE, active ? cssClass("ant-checkbox-checked") : not(cssClass("ant-checkbox-checked")));
                return this;
            }

            public EditNotificationPopup edit() {
                click(EDIT);
                return new EditNotificationPopup(this.parentAO);
            }

            public ConfirmationPopupAO<SystemEventsAO> delete() {
                click(DELETE);
                return new ConfirmationPopupAO<>(this.parentAO);
            }
        }
    }

    public class UserManagementAO extends SettingsPageAO {
        public final Map<Primitive, SelenideElement> elements = initialiseElements(
                super.elements(),
                entry(USERS_TAB, $(byClassName("section-users")).find(byText("Users"))),
                entry(GROUPS_TAB, $(byClassName("section-groups")).find(byText("Groups"))),
                entry(ROLE_TAB, $(byClassName("section-roles")).find(byText("Roles")))
        );

        public UserManagementAO(PipelinesLibraryAO pipelinesLibraryAO) {
            super(pipelinesLibraryAO);
        }

        @Override
        public Map<Primitive, SelenideElement> elements() {
            return elements;
        }

        public UsersTabAO switchToUsers() {
            click(USERS_TAB);
            return new UsersTabAO(parentAO);
        }

        public GroupsTabAO switchToGroups() {
            click(GROUPS_TAB);
            return new GroupsTabAO(parentAO);
        }

        public RolesTabAO switchToRoles() {
            click(ROLE_TAB);
            return new RolesTabAO(parentAO);
        }

        public class UsersTabAO extends SystemEventsAO {
            public final Map<Primitive, SelenideElement> elements = initialiseElements(
                    super.elements(),
                    entry(TABLE, context().find(byClassName("user-management-form__container"))
                            .find(byClassName("ant-table-tbody"))),
                    entry(SEARCH, context().find(byId("search-users-input"))),
                    entry(CREATE_USER, context().find(button("Create user"))),
                    entry(EXPORT_USERS, context().find(button("Export users")))
            );

            public UsersTabAO(PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }

            public UserEntry searchForUserEntry(String login) {
                sleep(1, SECONDS);
                while (!getUser(login.toUpperCase()).isDisplayed()
                        && $(byTitle(NEXT_PAGE)).has(not(cssClass("ant-pagination-disabled")))) {
                    click(byTitle(NEXT_PAGE));
                }
                SelenideElement entry = getUser(login.toUpperCase()).shouldBe(visible);
                return new UserEntry(this, login, entry);
            }

            public UsersTabAO createUser(final String name) {
                click(CREATE_USER);
                setValue(byId("name"), name);
                click(byId("create-user-form-ok-button"), byClassName("ant-modal-content"));
                return this;
            }

            private SelenideElement getUser(final String login) {
                return elements().get(TABLE)
                        .find(byXpath(format(
                                ".//td[contains(@class, 'user-management-form__user-name-column') and " +
                                        "starts-with(.//text(), '%s')]", login)))
                        .closest(".ant-table-row-level-0");
            }

            public UsersTabAO clickSearch() {
                click(SEARCH);
                return this;
            }

            public UsersTabAO pressEnter() {
                actions().sendKeys(Keys.ENTER).perform();
                return this;
            }

            public UsersTabAO searchUser(String name) {
                sleep(1, SECONDS);
                clear(SEARCH);
                clickSearch();
                get(Primitive.SEARCH)
                    .getWrappedElement()
                    .sendKeys(name, Keys.ENTER);
                return this;        
            }

            public UsersTabAO exportUsers() {
                click(EXPORT_USERS);
                return this;
            }

            public UserEntry searchUserEntry(String login) {
                searchUser(login);
                SelenideElement entry = getUser(login).shouldBe(visible);
                return new UserEntry(this, login, entry);
            }

            public UsersTabAO checkUserExist(String name) {
                searchUser(name).sleep(1, SECONDS);
                assertTrue(getUser(name.toUpperCase()).isDisplayed(), format("User %s isn't found in list", name));
                return this;
            }

            public UsersTabAO checkUserRoles(String name, String...roles) {
                 List<String> roleLabels = getUser(name.toUpperCase())
                         .find(byClassName("user-management-form__roles-column"))
                         .findAll(byXpath(".//span"))
                         .stream()
                         .map(SelenideElement::text)
                         .collect(toList());
                Arrays.stream(roles).forEach(role -> assertTrue(roleLabels.contains(role),
                        format("Role label %s isn't found in '%s'", role, roleLabels)));
                return this;
            }

            public UsersTabAO deleteUser(String name) {
                return new UserEntry(this, name.toUpperCase(), getUser(name.toUpperCase()).shouldBe(visible))
                            .edit()
                            .deleteUser(name);
            }

            public UsersTabAO checkUserTabIsEmpty() {
                sleep(1, SECONDS);
                $(byText("No data")).shouldBe(visible, exist);
                return this;
            }

            public UsersTabAO setSearchName(String name) {
                actions().sendKeys(name).perform();
                return this;
            }

            private boolean userTabIsEmpty() {
                sleep(1, SECONDS);
                return $(byText("No data")).isDisplayed();
            }

            public CreateUserPopup clickCreateButton() {
                click(CREATE_USER);
                return new CreateUserPopup(this);
            }

            public UsersTabAO createIfNotExist(String name) {
                if (clickSearch().setSearchName(name).pressEnter().userTabIsEmpty()) {
                    clickCreateButton()
                            .setValue(NAME, name)
                            .ok();
                }
                return this;
            }

            public UsersTabAO deleteUserIfExist(String name) {
                if (!searchUser(name).userTabIsEmpty()) {
                    SelenideElement entry = getUser(name.toUpperCase()).shouldBe(visible);
                    new UserEntry(this, name.toUpperCase(), entry)
                            .edit()
                            .delete();
                    confirmUserDeletion(name);
                }
                return this;
            }

            private UsersTabAO confirmUserDeletion(final String name) {
                new ConfirmationPopupAO(this.parentAO)
                        .ensureTitleIs(format("Are you sure you want to delete user %s?", name.toUpperCase()))
                        .sleep(1, SECONDS)
                        .click(OK);
                return this;
            }


            public class UserEntry implements AccessObject<SystemEventsEntry> {
                private final UsersTabAO parentAO;
                private SelenideElement entry;
                private final Map<Primitive, SelenideElement> elements;
                private String login;

                public UserEntry(UsersTabAO parentAO, String login, SelenideElement entry) {
                    this.parentAO = parentAO;
                    this.login = login;
                    this.entry = entry;
                    this.elements = initialiseElements(
                            entry(EDIT, entry.find(byId("edit-user-button")))
                    );
                }

                @Override
                public Map<Primitive, SelenideElement> elements() {
                    return elements;
                }

                public SystemEventsAO close() {
                    return parentAO;
                }

                /**
                 * Opens the user dialog and waits until it has opened. Its antd 2 Modal zooms in for 0.2 s, from the
                 * point of the click that opened it, so a button of the dialog moves meanwhile. A click sent then
                 * can land where the button was, on the dialog's background, and do nothing: the most likely
                 * cause of an EPMCMBIBPC-3167 failure that clicked DELETE right after the dialog opened. The
                 * callers click at once, for example DELETE, BLOCK, UNBLOCK, CONFIGURE (Run as), the role
                 * selector, a role's delete button, the price type field and IMPERSONATE.
                 */
                public EditUserPopup edit() {
                    click(EDIT);
                    return new EditUserPopup(parentAO).waitUntilOpened();
                }

                public class EditUserPopup extends PopupAO<EditUserPopup, UsersTabAO> implements AccessObject<EditUserPopup> {
                    private final SelenideElement element = context().find(byText("Add role or group:"))
                            .closest(".ant-row-flex").find(By.className("ant-select-allow-clear"));
                    public final Map<Primitive, SelenideElement> elements = initialiseElements(
                            entry(SEARCH, element),
                            entry(SEARCH_INPUT, element.find(By.className("ant-select-search__field"))),
                            entry(ADD_KEY, context().find(By.id("add-role-button"))),
                            entry(OK, context().find(By.id("close-edit-user-form"))),
                            entry(CANCEL, context().$(button("CANCEL"))),
                            entry(BLOCK, context().$(button("BLOCK"))),
                            entry(UNBLOCK, context().$(button("UNBLOCK"))),
                            entry(DELETE, context().$(byId("delete-user-button"))),
                            entry(PRICE_TYPE, context().find(byXpath(
                                    format(".//div/b[text()='%s']/following::div/input", "Allowed price types")))),
                            entry(CONFIGURE, context().$(byXpath(".//span[.='Can run as this user:']/following-sibling::a"))),
                            entry(IMPERSONATE, context().$(button("IMPERSONATE"))),
                            entry(DO_NOT_MOUNT_STORAGES, $(byXpath(".//span[.='Do not mount storages']/preceding-sibling::span")))
                    );

                    public EditUserPopup(UsersTabAO parentAO) {
                        super(parentAO);
                    }

                    @Override
                    public Map<Primitive, SelenideElement> elements() {
                        return elements;
                    }

                    /**
                     * Closes the dialog. OK saves the changes of the form and is disabled while there is none
                     * (client/.../settings/forms/EditUserRolesDialog/index.js), e.g. after BLOCK or UNBLOCK, which act
                     * at once: CANCEL closes the dialog then, as develop's test does. A click on a disabled OK left the
                     * dialog over the page, and the next steps' clicks went to it (EPMCMBIBPC-3016).
                     */
                    @Override
                    public UsersTabAO ok() {
                        if (get(OK).isEnabled()) {
                            click(OK);
                        } else {
                            click(CANCEL);
                        }
                        get(OK).shouldNotBe(visible);
                        return parentAO;
                    }

                    public UsersTabAO delete() {
                        click(DELETE);
                        return parentAO;
                    }

                    public EditUserPopup validateRoleAppearedInSearch(String role) {
                        sleep(1, SECONDS);
                        $$(byClassName("ant-select-dropdown-menu-item")).findBy(text(role)).shouldBe(visible);
                        return this;
                    }

                    public EditUserPopup searchRoleBySubstring(String substring) {
                        click(SEARCH);
                        setValue(SEARCH_INPUT, substring);
                        return this;
                    }

                    public EditUserPopup addRoleOrGroup(final String value) {
                        click(SEARCH);
                        $$(byClassName("ant-select-dropdown-menu-item")).findBy(exactText(value)).click();
                        click(ADD_KEY);
                        return this;
                    }

                    public EditUserPopup roleOrGroupShouldBeListed(final String value) {
                        $$(byClassName("role-name-column")).findBy(exactText(value)).shouldBe(visible);
                        return this;
                    }

                    public EditUserPopup deleteRoleOrGroup(final String value) {
                        $$(byClassName("role-name-column"))
                                .findBy(text(value))
                                .closest("tr")
                                .find(By.id("delete-role-button"))
                                .click();
                        return this;
                    }

                    /**
                     * Whether the user has the role or group, by the class of its row (EditUserRolesDialog:
                     * rowClassName role-<name>), once the roles are listed: every user has ROLE_USER.
                     */
                    public boolean isUserHasRoleOrGroup(final String value) {
                        $(byClassName("role-ROLE_USER")).shouldBe(exist);
                        return $(byClassName(roleRowClass(value))).exists();
                    }

                    public EditUserPopup addRoleOrGroupIfNonExist(final String value) {
                        return isUserHasRoleOrGroup(value) ? this : addRoleOrGroup(value);
                    }

                    public EditUserPopup deleteRoleOrGroupIfExist(final String value) {
                        return isUserHasRoleOrGroup(value) ? deleteRoleOrGroup(value) : this;
                    }

                    private String roleRowClass(final String value) {
                        return value.startsWith("ROLE_") ? format("role-%s", value) : format("role-ROLE_%s", value);
                    }

                    public EditUserPopup blockUser(final String user) {
                        clickAndConfirm(BLOCK, format("Are you sure you want to block user %s?", user));
                        return this;
                    }

                    public EditUserPopup unblockUser(final String user) {
                        clickAndConfirm(UNBLOCK, format("Are you sure you want to unblock user %s?", user));
                        return this;
                    }

                    public UsersTabAO deleteUser(final String user) {
                        clickAndConfirm(DELETE, format("Are you sure you want to delete user %s?", user));
                        return parentAO;
                    }

                    /**
                     * Waits until the dialog has zoomed in: the Modal's ".ant-modal" element carries rc-animate's
                     * "zoom-appear" class (or "zoom-enter") from the moment it is mounted until the animation ends.
                     * The OK button is awaited first because shouldNotHave also passes for an element that isn't in
                     * the page yet.
                     */
                    private EditUserPopup waitUntilOpened() {
                        final SelenideElement dialog = get(OK).shouldBe(visible).closest(".ant-modal");
                        dialog.shouldNotHave(cssClass("zoom-appear"));
                        dialog.shouldNotHave(cssClass("zoom-enter"));
                        return this;
                    }

                    /**
                     * Clicks the DELETE, BLOCK or UNBLOCK button of the dialog and confirms. The button opens its
                     * confirmation at once (Modal.confirm in client/.../settings/forms/EditUserRolesDialog/index.js),
                     * but a click can still be lost: EPMCMBIBPC-3167 once clicked DELETE right after the dialog
                     * opened, most likely while it zoomed in (see UserEntry.edit, which now waits for that). No
                     * confirmation came, no delete request reached the API, and ensureTitleIs failed after its
                     * timeout. The button is clicked again if the confirmation isn't shown after
                     * USER_CONFIRMATION_WAIT (Utils.clickUntilShown).
                     */
                    private void clickAndConfirm(final Primitive button, final String title) {
                        clickUntilShown(get(button),
                                () -> $$(byClassName("ant-confirm-title")).filter(text(title)).first()
                                        .shouldHave(text(title), USER_CONFIRMATION_WAIT),
                                USER_CONFIRMATION_CLICKS);
                        new ConfirmationPopupAO(this)
                                .ensureTitleIs(title)
                                .ok();
                    }

                    public EditUserPopup addAllowedLaunchOptions(final String option, final String mask) {
                        SettingsPageAO.this.addAllowedLaunchOptions(option, mask);
                        return this;
                    }

                    public String getAllowedLaunchOption(final String option) {
                        return SettingsPageAO.getAllowedLaunchOption(option);
                    }

                    public EditUserPopup setAllowedPriceType(final String priceType) {
                        click(PRICE_TYPE);
                        context().find(byClassName("ant-select-dropdown")).find(byText(priceType))
                                .shouldBe(visible)
                                .click();
                        return this;
                    }

                    public EditUserPopup clearAllowedPriceTypeField() {
                        ensureVisible(PRICE_TYPE);
                        SelenideElement type = context().$(byClassName("ant-select-selection__choice__remove"));
                        while (type.isDisplayed()) {
                            type.click();
                            sleep(1, SECONDS);
                        }
                        return this;
                    }

                    /**
                     * Adds a runner in the "Share with users and groups" dialog. The dialog shows the limits of
                     * the selected runner below the list, "Allow pipelines" and "Allow docker images": a new runner
                     * has both checked with no pipeline and no docker image listed, i.e. it can run any of them
                     * (runs/logs/forms/configure-run-as-permissions/index.js), so they are left as they are.
                     */
                    public EditUserPopup configureRunAs(final String name, final boolean sshConnection) {
                        click(CONFIGURE);
                        new LogAO.ShareWith().addUserToShare(name, sshConnection);
                        return this;
                    }

                    public EditUserPopup resetConfigureRunAs(final String name) {
                        click(CONFIGURE);
                        SelenideElement shareWithContext = Utils.getPopupByTitle("Share with users and groups");
                        shareWithContext
                                .$(byClassName("ant-table-tbody"))
                                .find(byXpath(
                                        format(".//tr[contains(@class, 'ant-table-row-level-0') and contains(., '%s')]",
                                                name)))
                                .find(buttonByIconClass("anticon-delete"))
                                .shouldBe(visible)
                                .click();
                        new LogAO.ShareWith().click(OK);
                        return this;
                    }

                    public boolean checkConfigureRunAs(final String name) {
                        return context().$(byXpath(".//span[.='Can run as this user:']/following-sibling::a"))
                                .shouldBe(visible).$$(byXpath(".//span")).texts().contains(name);
                    }

                    public NavigationHomeAO impersonate() {
                        ensure(IMPERSONATE, enabled);
                        click(IMPERSONATE);
                        sleep(1, SECONDS);
                        if(get(IMPERSONATE).isDisplayed()) {
                             click(IMPERSONATE);
                         }
                        ensure(IMPERSONATE, not(visible));
                        return new NavigationHomeAO();
                    }

                    public EditUserPopup doNotMountStoragesSelect (boolean isSelected) {
                        if ((!get(DO_NOT_MOUNT_STORAGES).has(cssClass("ant-checkbox-checked")) && isSelected) ||
                                (get(DO_NOT_MOUNT_STORAGES).has(cssClass("ant-checkbox-checked")) && !isSelected)) {
                            click(DO_NOT_MOUNT_STORAGES);
                        }
                        return this;
                    }
                }
            }

            public class CreateUserPopup extends PopupAO<CreateUserPopup, UsersTabAO> {

                public CreateUserPopup(UsersTabAO parentAO) {
                    super(parentAO);
                }

                public final Map<Primitive, SelenideElement> elements = initialiseElements(
                        entry(NAME, context().$(byId("name"))),
                        entry(OK, context().$(byId("create-user-form-ok-button")))
                );

                @Override
                public UsersTabAO ok() {
                    return click(OK).parent();
                }

                @Override
                public Map<Primitive, SelenideElement> elements() {
                    return elements;
                }
            }
        }

        public class GroupsTabAO extends SystemEventsAO {

            public final Map<Primitive, SelenideElement> elements = initialiseElements(
                    super.elements(),
                    entry(TABLE, context().find(byClassName("ant-tabs-tabpane-active"))
                            .find(byClassName("ant-table-content"))),
                    entry(SEARCH, context().find(byId("search-groups-input"))),
                    entry(CREATE_GROUP, context().$$(byAttribute("type", "button"))
                            .findBy(text("Create group")))
            );

            public GroupsTabAO(final PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }

            public CreateGroupPopup pressCreateGroup() {
                click(CREATE_GROUP);
                return new CreateGroupPopup(this);
            }

            public GroupsTabAO deleteGroupIfPresent(String group) {
                sleep(2, SECONDS);
                searchGroupBySubstring(group.split(StringUtils.SPACE)[0]);
                performIf(context().$$(byText(group)).filterBy(visible).first().exists(), t -> deleteGroup(group));
                return this;
            }

            public GroupsTabAO deleteGroup(final String groupName) {
                sleep(1, SECONDS);
                context().$$(byText(groupName))
                        .filterBy(visible)
                        .first()
                        .closest(".ant-table-row-level-0")
                        .find(byClassName("ant-btn-danger"))
                        .click();
                return confirmGroupDeletion(groupName);
            }

            public GroupsTabAO searchGroupBySubstring(final String part) {
                setValue(SEARCH, part);
                return this;
            }

            private GroupsTabAO confirmGroupDeletion(final String groupName) {
                new ConfirmationPopupAO(this.parentAO)
                        .ensureTitleIs(format("Are you sure you want to delete group '%s'?", groupName))
                        .sleep(1, SECONDS)
                        .click(OK);
                return this;
            }

            public EditGroupPopup editGroup(final String group) {
                sleep(1, SECONDS);
                searchGroupBySubstring(group);
                context().$$(byText(group))
                        .filterBy(visible)
                        .first()
                        .closest(".ant-table-row-level-0")
                        .find(byClassName("ant-btn-sm"))
                        .click();
                return new EditGroupPopup(this);
            }

            public class CreateGroupPopup extends PopupAO<CreateGroupPopup, GroupsTabAO> implements AccessObject<CreateGroupPopup> {
                private final GroupsTabAO parentAO;

                public CreateGroupPopup(final GroupsTabAO parentAO) {
                    super(parentAO);
                    this.parentAO = parentAO;
                }

                public final Map<Primitive, SelenideElement> elements = initialiseElements(
                        entry(EDIT_GROUP, context()
                                .find(byAttribute("placeholder", "Enter group name"))),
                        entry(DEFAULT_SETTINGS, context().find(byClassName("ant-checkbox-wrapper"))
                                .find(byText("Default"))),
                        entry(CREATE, context().$$(byClassName("ant-btn-primary"))
                                .exclude(cssClass("ant-dropdown-trigger")).find(Condition.exactText("Create"))),
                        entry(CANCEL, context().$$(byClassName("ant-btn-primary"))
                                .exclude(cssClass("ant-dropdown-trigger")).find(Condition.exactText("Cancel")))
                );

                @Override
                public Map<Primitive, SelenideElement> elements() {
                    return elements;
                }

                public CreateGroupPopup enterGroupName(final String groupName) {
                    click(EDIT_GROUP);
                    setValue(EDIT_GROUP, groupName);
                    return this;
                }

                public GroupsTabAO create() {
                    click(CREATE);
                    return parentAO;
                }

                public GroupsTabAO cancel() {
                    click(CANCEL);
                    return parentAO;
                }
            }

            public class EditGroupPopup extends PopupAO<EditGroupPopup, GroupsTabAO>
                    implements AccessObject<EditGroupPopup> {
                private final GroupsTabAO parentAO;
                public final Map<Primitive, SelenideElement> elements = initialiseElements(
                        entry(OK, context().find(By.id("close-edit-user-form"))),
                        entry(CANCEL, context().find(byXpath(".//button[normalize-space(.) = 'CANCEL']"))),
                        entry(PRICE_TYPE, context().find(byXpath(
                                format(".//div/b[text()='%s']/following::div/input", "Allowed price types"))))
                );

                public EditGroupPopup(final GroupsTabAO parentAO) {
                    super(parentAO);
                    this.parentAO = parentAO;
                }

                @Override
                public Map<Primitive, SelenideElement> elements() {
                    return elements;
                }

                /**
                 * Closes the dialog. OK saves the changes and is disabled while there is none
                 * (client/.../settings/forms/EditRoleDialog.js), e.g. when a cleared field was already empty:
                 * CANCEL closes the dialog then, as {@link EditUserPopup#ok()} does.
                 */
                @Override
                public GroupsTabAO ok() {
                    if (get(OK).isEnabled()) {
                        click(OK);
                    } else {
                        click(CANCEL);
                    }
                    get(OK).shouldNotBe(visible);
                    return parentAO;
                }

                public EditGroupPopup addAllowedLaunchOptions(String option, String mask) {
                    SettingsPageAO.this.addAllowedLaunchOptions(option, mask);
                    return this;
                }

                public EditGroupPopup setAllowedPriceType(final String priceType) {
                    click(PRICE_TYPE);
                    context().find(byClassName("ant-select-dropdown")).find(byText(priceType))
                            .shouldBe(visible)
                            .click();
                    click(byText("Allowed price types"));
                    return this;
                }

                public EditGroupPopup clearAllowedPriceTypeField() {
                    ensureVisible(PRICE_TYPE);
                    SelenideElement type = context().$(byClassName("ant-select-selection__choice__remove"));
                    while (type.isDisplayed()) {
                        type.click();
                        sleep(1, SECONDS);
                    }
                    click(byText("Allowed price types"));
                    return this;
                }
            }
        }

        public class RolesTabAO extends SystemEventsAO {
            public final Map<Primitive, SelenideElement> elements = initialiseElements(
                    super.elements(),
                    entry(TABLE, context().find(byClassName("ant-tabs-tabpane-active"))
                            .find(byClassName("ant-table-content"))),
                    entry(SEARCH, context().find(byId("search-roles-input")))
            );

            public RolesTabAO(PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }

            public RolesTabAO editRoleIfPresent(String role) {
                sleep(2, SECONDS);
                performIf(context().$$(byText(role)).filterBy(visible).first().exists(), t -> editRole(role));
                return this;
            }

            public EditRolePopup editRole(final String role) {
                sleep(1, SECONDS);
                searchRoleBySubstring(role);
                context().$$(byText(role))
                        .filterBy(visible)
                        .first()
                        .closest(".ant-table-row-level-0")
                        .find(byClassName("ant-btn-sm"))
                        .click();
                return new EditRolePopup(this);
            }

            public RolesTabAO clickSearch() {
                click(SEARCH);
                return this;
            }

            public RolesTabAO searchRoleBySubstring(final String part) {
                setValue(SEARCH, part);
                return this;
            }

            public class EditRolePopup extends PopupAO<EditRolePopup, RolesTabAO>
                    implements AccessObject<EditRolePopup> {
                private final RolesTabAO parentAO;
                public final Map<Primitive, SelenideElement> elements = initialiseElements(
                        entry(OK, context().find(By.id("close-edit-user-form"))),
                        entry(PRICE_TYPE, context().find(byXpath(
                                format(".//div/b[text()='%s']/following::div/input", "Allowed price types"))))
                );

                public EditRolePopup(final RolesTabAO parentAO) {
                    super(parentAO);
                    this.parentAO = parentAO;
                }

                @Override
                public Map<Primitive, SelenideElement> elements() {
                    return elements;
                }

                @Override
                public RolesTabAO ok() {
                    click(OK);
                    return parentAO;
                }
            }
        }
    }

    public class PreferencesAO extends SettingsPageAO {
        public final Map<Primitive, SelenideElement> elements = initialiseElements(
                super.elements(),
                entry(CLUSTER_TAB, $(byClassName("section-cluster"))),
                entry(SYSTEM_TAB, $(byClassName("section-system"))),
                entry(DOCKER_SECURITY_TAB, $(byClassName("section-docker-security"))),
                entry(AUTOSCALING_TAB, $(byClassName("section-grid-engine-autoscaling"))),
                entry(USER_INTERFACE_TAB, $(byClassName("section-user-interface"))),
                entry(LUSTRE_FS_TAB, $(byClassName("section-lustre-fs"))),
                entry(LAUNCH_TAB, $(byClassName("section-launch"))),
                entry(SEARCH,  context().find(byClassName("ant-input-search")).find(tagName("input"))),
                entry(SAVE, $(byId("edit-preference-form-ok-button")))
        );

        PreferencesAO(final PipelinesLibraryAO pipelinesLibraryAO) {
            super(pipelinesLibraryAO);
        }

        public ClusterTabAO switchToCluster() {
            click(CLUSTER_TAB);
            return new ClusterTabAO(parentAO);
        }

        public SystemTabAO switchToSystem() {
            click(SYSTEM_TAB);
            return new SystemTabAO(parentAO);
        }

        public AutoscalingTabAO switchToAutoscaling() {
            click(AUTOSCALING_TAB);
            return new AutoscalingTabAO(parentAO);
        }

        public DockerSecurityAO switchToDockerSecurity() {
            click(DOCKER_SECURITY_TAB);
            return new DockerSecurityAO(parentAO);
        }

        public UserInterfaceAO switchToUserInterface() {
            click(USER_INTERFACE_TAB);
            return new UserInterfaceAO(parentAO);
        }

        public PreferencesAO searchPreference(String preference) {
            setValue(SEARCH, preference);
            enter();
            return this;
        }

        public LustreFSAO switchToLustreFS() {
            click(LUSTRE_FS_TAB);
            return new LustreFSAO(parentAO);

        }

        public LaunchAO switchToLaunch() {
            click(LAUNCH_TAB);
            return new LaunchAO(parentAO);
        }

        private void setEyeOption(boolean eyeIsChecked) {
            final SelenideElement eye = context().find(byClassName("preference-group__preference-row"))
                    .find(byClassName("anticon"));
            if((eye.has(cssClass("anticon-eye-o")) && eyeIsChecked) ||
                    (eye.has(cssClass("anticon-eye")) && !eyeIsChecked)) {
                eye.click();
            }
        }

        public PreferencesAO setPreference(String preference, String value, boolean eyeIsChecked) {
            searchPreference(preference);
            final By pref = getByField(preference);
            click(pref)
                    .clear(pref)
                    .setValue(pref, value);
            setEyeOption(eyeIsChecked);
            return this;
        }

        public String[] getPreference(String preference) {
            searchPreference(preference);
            String[] prefValue = new String[2];
            List<String> list = context().$(byClassName("CodeMirror-code"))
                    .findAll(byClassName("CodeMirror-line")).texts();
            prefValue[0] = (list.size() <= 1 ) ? String.join("", list) : String.join("\n", list).replaceAll("\\u00a0", "");
            prefValue[1] = String.valueOf(!context().find(byClassName("preference-group__preference-row"))
                    .$(byClassName("anticon")).has(cssClass("anticon-eye-o")));
            return prefValue;
        }

        public PreferencesAO clearAndSetJsonToPreference(String preference, String value, boolean eyeIsChecked) {
            SelenideElement pref = context().$(byClassName("preference-group__code-editor"));
            searchPreference(preference);
            clearTextField(pref);
            clickAndSendKeysWithSlashes(pref, value);
            deleteExtraBrackets(pref, 100);
            setEyeOption(eyeIsChecked);
            return this;
        }

        public String[] getLinePreference(String preference) {
            searchPreference(preference);
            String[] prefValue = new String[2];
            prefValue[0] = context().$(byClassName("preference-group__preference-row"))
                    .$(byClassName("ant-input-sm")).attr("value");
            prefValue[1] = String.valueOf(!context().find(byClassName("preference-group__preference-row"))
                    .$(byClassName("anticon")).has(cssClass("anticon-eye-o")));
            return prefValue;
        }

        public PreferencesAO setCheckboxPreference(String preference, boolean checkboxIsEnable, boolean eyeIsChecked) {
            searchPreference(preference);
            final SelenideElement checkBox = context().shouldBe(visible)
                    .find(byXpath(".//span[.='Enabled']/preceding-sibling::span"));
            if ((checkBox.has(cssClass("ant-checkbox-checked")) && !checkboxIsEnable) ||
                    (!checkBox.has(cssClass("ant-checkbox-checked")) && checkboxIsEnable)) {
                checkBox.click();
            }
            setEyeOption(eyeIsChecked);
            return this;
        }

        public boolean[] getCheckboxPreferenceState(String preference) {
            boolean[] checkboxState = new boolean[2];
            searchPreference(preference);
            checkboxState[0] = context().shouldBe(visible)
                    .find(byXpath(".//span[.='Enabled']/preceding-sibling::span")).has(cssClass("ant-checkbox-checked"));
            checkboxState[1] = context().find(byClassName("preference-group__preference-row"))
                    .find(byClassName("anticon")).has(cssClass("anticon-eye"));
            return checkboxState;
        }

        private By getByField(final String variable) {
            return new By() {
                @Override
                public List<WebElement> findElements(final SearchContext context) {
                    return $$(byClassName("preference-group__preference-row"))
                            .stream()
                            .filter(element -> element.has(exactText(variable)))
                            .map(e -> e.find(".ant-input-sm"))
                            .collect(toList());
                }
            };
        }

        private By getPreferenceState(String preference) {
            return new By() {
                @Override
                public List<WebElement> findElements(final SearchContext context) {
                    return $$(byClassName("preference-group__preference-row"))
                            .stream()
                            .filter(element -> element.has(exactText(preference)))
                            .map(e -> e.find(byCssSelector("i")))
                            .collect(toList());
                }
            };
        }

        public PreferencesAO setSystemSshDefaultRootUserEnabled() {
            setValue(SEARCH, "system.ssh.default.root.user.enabled").enter();
            SelenideElement checkBox = context().shouldBe(visible)
                    .find(byXpath(".//span[.='Enabled']/preceding-sibling::span"));
            if (!checkBox.has(cssClass("ant-checkbox-checked"))) {
                checkBox.click();
            }
            if (context().find(byClassName("anticon-eye-o")).isDisplayed()) {
                context().find(byClassName("anticon-eye-o")).click();
            }
            return this;
        }

        public String[] getAmisFromClusterNetworksConfigPreference(String region) {
            String[] ami = new String[2];
            searchPreference("cluster.networks.config");
            String[] strings = context().$(byClassName("CodeMirror-code"))
                    .findAll(byClassName("CodeMirror-line")).texts().toArray(new String[0]);
            try {
                JsonNode instance = new ObjectMapper().readTree(String.join("", strings).replaceAll("\\u00a0", "")).get("regions");
                for (JsonNode node1 : instance) {
                    if (node1.get("name").asText().equals(region)) {
                        for (JsonNode node : node1.get("amis")) {
                            if (node.path("instance_mask").asText().equals("*")) {
                                ami[0] = node.path("ami").asText();
                            } else {
                                ami[1] = node.path("ami").asText();
                            }
                        }
                    }
                }
            } catch (IOException e) {
                throw new RuntimeException(format("Could not deserialize JSON content %s, cause: %s",
                        String.join("", strings), e.getMessage()), e);
            }
            return ami;
        }

        public PreferencesAO save() {
            click(SAVE);
            get(SAVE).shouldBe(disabled);
            return this;
        }

        public PreferencesAO saveIfNeeded() {
            if(get(SAVE).isEnabled()) {
                save();
            }
            return this;
        }

        public class ClusterTabAO extends PreferencesAO {

            private final By dockerExtraMulti = getByField("cluster.docker.extra_multi");
            private final By instanceHddExtraMulti = getByField("cluster.instance.extra_multi");
            private final By clusterAllowedInstanceTypes = getByField("cluster.allowed.instance.types");
            private final By clusterAllowedInstanceTypesDocker = getByField(
                    "cluster.allowed.instance.types.docker");

            ClusterTabAO(final PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            public PreferencesAO setDockerExtraMulti(final String value) {
                setByVariable(value, dockerExtraMulti);
                return this;
            }

            public PreferencesAO setInstanceHddExtraMulti(final String value) {
                setByVariable(value, instanceHddExtraMulti);
                return this;
            }

            public String getDockerExtraMulti() {
                return getClusterValue(dockerExtraMulti);
            }

            public String getInstanceHddExtraMulti() {
                return getClusterValue(instanceHddExtraMulti);
            }

            public PreferencesAO setClusterAllowedStringPreference(String mask, String value) {
                return setClusterValue(mask, value);
            }

            public ClusterTabAO checkClusterAllowedInstanceTypes(final String value) {
                ensure(clusterAllowedInstanceTypes, value(value));
                return this;
            }

            public ClusterTabAO checkClusterAllowedInstanceTypesDocker(final String value) {
                ensure(clusterAllowedInstanceTypesDocker, value(value));
                return this;
            }

            public ClusterTabAO checkClusterAwsEbsType(final String value) {
                assertTrue(
                        $(byClassName("edit-preferences-cluster.aws.ebs.type-container"))
                                .$(byClassName("ant-input")).getAttribute("value")
                                .equals(value));
                assertTrue(
                        $(byClassName("edit-preferences-cluster.aws.ebs.type-container"))
                                .$x(".//i").has(Condition.cssClass("anticon-eye")));
                return this;
            }

            private ClusterTabAO setClusterValue(final String clusterPref, final String value) {
                By clusterVariable = getByField(clusterPref);
                setByVariable(value, clusterVariable);
                return this;
            }

            private void setByVariable(final String value, final By clusterVariable) {
                click(clusterVariable);
                clear(clusterVariable);
                setValue(clusterVariable, value);
            }

            private String getClusterValue(final By clusterVariable) {
                return $(clusterVariable).getValue();
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }
        }

        public class SystemTabAO extends PreferencesAO {

            private final By maxIdleTimeout = getByField("system.max.idle.timeout.minutes");
            private final By idleActionTimeout = getByField("system.idle.action.timeout.minutes");
            private final By idleCpuThreshold = getByField("system.idle.cpu.threshold");
            private final By idleAction = getByField("system.idle.action");

            SystemTabAO(final PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            public SystemTabAO setMaxIdleTimeout(final String value) {
                return setSystemValue(maxIdleTimeout, value);
            }

            public String getMaxIdleTimeout() {
                return getSystemValue(maxIdleTimeout);
            }

            public SystemTabAO setIdleActionTimeout(final String value) {
                return setSystemValue(idleActionTimeout, value);
            }

            public String getIdleActionTimeout() {
                return getSystemValue(idleActionTimeout);
            }

            public SystemTabAO setIdleCpuThreshold(final String value) {
                return setSystemValue(idleCpuThreshold, value);
            }

            public String getIdleCpuThreshold() {
                return getSystemValue(idleCpuThreshold);
            }

            public SystemTabAO setIdleAction(final String value) {
                return setSystemValue(idleAction, value);
            }

            public String getIdleAction() {
                return getSystemValue(idleAction);
            }

            private SystemTabAO setSystemValue(final By systemVariable, final String value) {
                click(systemVariable);
                clear(systemVariable);
                setValue(systemVariable, value);
                return this;
            }

            private String getSystemValue(final By systemVariable) {
                return $(systemVariable).getValue();
            }

            @Override
            public Map<Primitive, SelenideElement> elements() {
                return elements;
            }
        }

        public class DockerSecurityAO extends PreferencesAO {

            private final By policyDenyNotScanned = getByDockerSecurityCheckbox("security.tools.policy.deny.not.scanned");
            private final By graceHours = getByField("security.tools.grace.hours");

            DockerSecurityAO(final PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            public DockerSecurityAO enablePolicyDenyNotScanned() {
                if (!$(policyDenyNotScanned).$(byXpath(".//span")).has(cssClass("ant-checkbox-checked"))) {
                    clickPolicyDenyNotScanned();
                }
                return this;
            }

            public DockerSecurityAO disablePolicyDenyNotScanned() {
                if ($(policyDenyNotScanned).$(byXpath(".//span")).has(cssClass("ant-checkbox-checked"))) {
                    clickPolicyDenyNotScanned();
                }
                return this;
            }

            public DockerSecurityAO clickPolicyDenyNotScanned() {
                click(policyDenyNotScanned);
                return this;
            }

            public String getGraceHours() {
                return getDockerSecurityValue(graceHours);
            }

            public boolean getPolicyDenyNotScanned() {
                return getDockerSecurityCheckbox(policyDenyNotScanned).equals("Enable");
            }

            public DockerSecurityAO setGraceHours(final String value) {
                click(graceHours);
                clear(graceHours);
                setValue(graceHours, value);
                return this;
            }

            private String getDockerSecurityValue(final By dockerSecurityVar) {
                return $(dockerSecurityVar).getValue();
            }

            private String getDockerSecurityCheckbox(final By dockerSecurityVar) {
                return $(dockerSecurityVar).getText();
            }

            private By getByDockerSecurityCheckbox(final String variable) {
                return new By() {
                    @Override
                    public List<WebElement> findElements(final SearchContext context) {
                        return $$(byClassName("preference-group__preference-row"))
                                .stream()
                                .filter(element -> element.has(text(variable)))
                                .map(e -> e.find(".ant-checkbox-wrapper"))
                                .collect(toList());
                    }
                };
            }
        }

        public class AutoscalingTabAO extends PreferencesAO {

            private final By scaleDownTimeout = getByField("ge.autoscaling.scale.down.timeout");
            private final By scaleUpTimeout = getByField("ge.autoscaling.scale.up.timeout");

            AutoscalingTabAO(final PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            public AutoscalingTabAO setScaleDownTimeout(final String value) {
                click(scaleDownTimeout);
                clear(scaleDownTimeout);
                setValue(scaleDownTimeout, value);
                return this;
            }

            public AutoscalingTabAO setScaleUpTimeout(final String value) {
                click(scaleUpTimeout);
                clear(scaleUpTimeout);
                setValue(scaleUpTimeout, value);
                return this;
            }
        }

        public class UserInterfaceAO extends PreferencesAO {

            public static final String SUPPORT_TEMPLATE = "ui.support.template";

            private final By supportTemplateValue = getByField(SUPPORT_TEMPLATE);
            private final By supportTemplateState = getPreferenceState(SUPPORT_TEMPLATE);

            UserInterfaceAO(final PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            public UserInterfaceAO checkSupportTemplate(final String value) {
                ensure(supportTemplateValue, value(value));
                ensure(supportTemplateState, cssClass("anticon-eye"));
                return this;
            }
        }

        public class LustreFSAO extends PreferencesAO {

            private final By lustreFSMountOptions = getByField("lustre.fs.mount.options");

            LustreFSAO(final PipelinesLibraryAO parentAO) {
                super(parentAO);
            }

            public LustreFSAO checkLustreFSMountOptionsValue(final String value) {
                ensure(lustreFSMountOptions, value(value));
                return this;
            }
        }

        public class LaunchAO extends PreferencesAO {

            public static final String LAUNCH_PARAMETERS = "launch.system.parameters";
            public static final String LAUNCH_CONTAINER_CPU_RESOURCES = "launch.container.cpu.resource";

            LaunchAO(PipelinesLibraryAO pipelinesLibraryAO) {
                super(pipelinesLibraryAO);
            }

            public LaunchAO checkLaunchSystemParameters(final String value) {
                final String launchSystemParameters = $$(byClassName("preference-group__preference-row")).stream()
                        .map(SelenideElement::getText)
                        .filter(e -> e.startsWith(LAUNCH_PARAMETERS))
                        .map(e -> e.replaceAll("\\n[0-9]*\\n", "\n"))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(format(
                                "%s preference was not found.", LAUNCH_PARAMETERS
                        )));
                assertTrue(launchSystemParameters.contains(value),
                        format("Value %s isn't found in '%s' preference", value, launchSystemParameters));
                return this;
            }

            public LaunchAO checkLaunchContainerCpuResource(final String value) {
                ensure(getByField(LAUNCH_CONTAINER_CPU_RESOURCES), value(value));
                return this;
            }
        }

        @Override
        public Map<Primitive, SelenideElement> elements() {
            return elements;
        }
    }

    public class MyProfileAO implements AccessObject<MyProfileAO> {
        private final Map<Primitive,SelenideElement> elements = initialiseElements(
                entry(USER_NAME, $(byClassName("rofile__header"))),
                entry(LIMIT_MOUNTS, $(byClassName("limit-mounts-input__limit-mounts-input"))),
                entry(DO_NOT_MOUNT_STORAGES, $(byXpath(".//span[.='Do not mount storages']/preceding-sibling::span")))
        );

        public MyProfileAO validateUserName(String user) {
            return ensure(USER_NAME, text(user));
        }

        public SelectLimitMountsPopupAO<MyProfileAO> limitMountsPerUser() {
            click(LIMIT_MOUNTS);
            return new SelectLimitMountsPopupAO<>(this).sleep(2, SECONDS);
        }

        public MyProfileAO doNotMountStoragesSelect(boolean isSelected) {
            if ((!get(DO_NOT_MOUNT_STORAGES).has(cssClass("ant-checkbox-checked")) && isSelected) ||
                    (get(DO_NOT_MOUNT_STORAGES).has(cssClass("ant-checkbox-checked")) && !isSelected)) {
                click(DO_NOT_MOUNT_STORAGES);
                sleep(1, SECONDS);
            }
            return this;
        }

        public MyProfileAO assertDoNotMountStoragesIsNotChecked() {
            get(DO_NOT_MOUNT_STORAGES).shouldNotHave(cssClass("ant-checkbox-checked"));
            return this;
        }

        /**
         * Selects the theme in the "SSH terminal theme" field of the profile attributes (the ui.ssh.theme attribute
         * of the user), if another one is selected. The field saves a selection at once, and shows it once the
         * attributes are loaded again.
         *
         * @param theme the name of the theme as the field shows it, e.g. "Light"
         * @return whether the theme was changed
         */
        public boolean selectSshTerminalThemeIfNeeded(final String theme) {
            final SelenideElement field = $(byId("value-column-ui.ssh.theme")).shouldBe(visible);
            final SelenideElement selected = field.$(byClassName("ant-select-selection-selected-value"));
            if (selected.has(exactText(theme))) {
                return false;
            }
            field.$(byClassName("ant-select-selection")).shouldBe(visible).click();
            $$(byClassName("ant-select-dropdown")).findBy(visible)
                    .$$(byClassName("ant-select-dropdown-menu-item")).findBy(exactText(theme))
                    .shouldBe(visible).click();
            selected.shouldHave(exactText(theme));
            return true;
        }

        @Override
        public Map<Primitive, SelenideElement> elements() {
            return elements;
        }
    }

    private static By launchOptionField(final String option) {
        return byXpath(format("//div/b[text()='%s']/following::div/input", option));
    }

    private void addAllowedLaunchOptions(final String option, final String mask) {
        final By optionField = launchOptionField(option);
        if (StringUtils.isBlank(mask)) {
            clearByKey(optionField);
        } else {
            setValue(optionField, mask);
        }
        $(optionField).shouldHave(exactValue(StringUtils.isBlank(mask) ? "" : mask));
    }

    /**
     * The value of a launch option mask as the dialog shows it once loaded: the launch options load after the dialog
     * has opened, and their fields are shown only when all of them have loaded.
     */
    private static String getAllowedLaunchOption(final String option) {
        return $(launchOptionField(option)).shouldBe(visible).getValue();
    }
}
