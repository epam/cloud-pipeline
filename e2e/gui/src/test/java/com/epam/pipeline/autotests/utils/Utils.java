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

package com.epam.pipeline.autotests.utils;

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.Selenide;
import com.codeborne.selenide.SelenideElement;
import com.codeborne.selenide.WebDriverRunner;
import com.epam.pipeline.autotests.RunPipelineTest;
import com.epam.pipeline.autotests.mixins.Navigation;
import org.apache.commons.lang3.StringUtils;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.SearchContext;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.Robot;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.codeborne.selenide.Condition.disappear;
import static com.codeborne.selenide.Condition.enabled;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.visible;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Selectors.byClassName;
import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selectors.withText;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.actions;
import static com.codeborne.selenide.WebDriverRunner.getWebDriver;
import static java.lang.String.format;
import static java.time.Duration.ofMillis;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toList;
import static org.testng.Assert.assertTrue;

public class Utils {

    public static final String DATE_TIME_PATTERN = "yyyy-MM-dd HH:mm:ss";
    public static final String DATE_PATTERN = "yyyy-MM-dd";
    public static final String ON_DEMAND = "On-demand";
    public static final String SPOT = "Spot";
    public static final String PASTE_KEY = "v";
    public static final String COPY_KEY = "a";
    public static final String CHROME_BROWSER = "chrome";
    public static final String BROWSER_SIZE = "1920x1080";

    public static void assertTimePassed(String dateAndTimeString, int maxSeconds) {
        LocalDateTime runDateTime = validateDateTimeString(dateAndTimeString);

        LocalDateTime now = LocalDateTime.now();
        assertTrue(now.toEpochSecond(ZoneOffset.UTC) - runDateTime.toEpochSecond(ZoneOffset.UTC) < maxSeconds);
    }

    public static LocalDateTime validateDateTimeString(String dateTimeString) {
        return LocalDateTime.parse(
                dateTimeString,
                DateTimeFormatter.ofPattern(Utils.DATE_TIME_PATTERN));
    }

    public static String getRunIdWhenOnActiveRunsPage(String pipelineName) {
        SelenideElement row = $("tbody").find(byText(pipelineName)).closest(".ant-table-row");
        ElementsCollection columns = row.findAll("td");

        String pipelineRunId = columns.get(0).text();

        return pipelineRunId.substring(pipelineName.length() + 1);
    }

    public static SelenideElement getPopupByTitle(String title) {
        return $$(byClassName("ant-modal-content")).findBy(text(title));
    }

    public static String readResourceFully(String resourceName) {
        return getResourcesReader(resourceName).lines().collect(Collectors.joining("\n"));
    }

    public static BufferedReader getResourcesReader(String resourceName) {
        return new BufferedReader(new InputStreamReader(
                RunPipelineTest.class.getResourceAsStream(resourceName)));
    }

    public static void scrollElementToPosition(String elementCssSelector, int scrollPosition) {
        Selenide.executeJavaScript("document.querySelector('" + elementCssSelector + "').scrollTop = " + scrollPosition, "");
    }

    public static void clickAndSendKeysWithSlashes(WebElement element, String text) {
        actions().moveToElement(element).click().perform();
        sendKeysWithSlashes(text.replace("\u200b", ""));
    }

    /**
     * Empties a text input or a code editor: a click into it, Ctrl+A and Delete, then Backspace and Delete 1000 times
     * each. The presses alone remove at most 1000 characters on each side of the click, and a value can be longer
     * (a preference such as launch.capabilities can be a single line of some thousand characters): the rest would
     * stay and spoil what is typed after it.
     */
    public static void clearTextField(final SelenideElement field) {
        sleep(500, MILLISECONDS);
        final Actions action = actions().moveToElement(field).click()
                .keyDown(Keys.CONTROL).sendKeys("a").keyUp(Keys.CONTROL)
                .sendKeys(Keys.DELETE);
        for (int i = 0; i < 1000; i++) {
            action.sendKeys("\b").sendKeys(Keys.DELETE);
        }
        action.perform();
    }

    public static void sendKeysWithSlashes(final String text) {
        //////////////////////////////////////////////////////////////////////////
        // ! WARNING: there is robot to fix forward slashed issue
        // https://sqa.stackexchange.com/questions/25038/selenium-send-keys-on-chromium-confused-by-forward-slashes
        // http://grokbase.com/t/gg/selenium-users/149s9xe7r5/send-keys-and-slash-character
        for (String s : text.split("")) {
            if (s.equals("/")) {
                Robot robot;
                try {
                    robot = new Robot();
                } catch (AWTException e) {
                    throw new RuntimeException("Something wrong with robot", e);
                }
                robot.keyPress('/');
                robot.keyRelease('/');
                continue;
            }
            actions().sendKeys(s).perform();
        }
        //////////////////////////////////////////////////////////////////////////
    }

    public static void sendKeysWithControl(CharSequence ch) {
        new Actions(getWebDriver())
                .keyDown(Keys.CONTROL)
                .sendKeys(ch)
                .keyUp(Keys.CONTROL)
                .build()
                .perform();
    }

    public static void sendKeysByChars(final SelenideElement field, final String text) {
        final char[] charArray = text.toCharArray();
        int charNumber = 0;
        for (final char character : charArray) {
            while (true) {
                field.sendKeys(String.valueOf(character));
                sleep(1, SECONDS);
                final String enteredText = field.getAttribute("value");
                sleep(1, SECONDS);
                if (enteredText.charAt(charNumber) == character) {
                    break;
                }
            }
            charNumber++;
        }
    }

    public static void refresh() {
        getWebDriver().navigate().refresh();
    }

    // In the runs table every row, a service URL one too, has the class "run" of run-table.css, and the cells have
    // the "run-row-*" classes of columns/run-table-columns.css (client/src/components/runs/run-table/index.js,
    // columns/*.js). The CSS module name of a lower-case file loses its first letter: "un-table__run".
    private static final String TOP_LEVEL_RUN_ROWS = "tr.ant-table-row-level-0.un-table__run";
    // a run without a pipeline, e.g. a tool run, has the pipeline name "pipeline"
    private static final String NO_PIPELINE = "pipeline";
    private static final String RUN_ID_CLASS_PREFIX = "run-";

    /**
     * Returns the id of the newest top-level run of a pipeline or of a tool in the runs table.
     *
     * @param launchItemName a pipeline name, or a tool name without the group and the tag,
     *                       e.g. {@code endpoint-test}
     */
    public static String getPipelineRunId(final String launchItemName) {
        final By newestRunRow = new By() {
            @Override
            public List<WebElement> findElements(final SearchContext context) {
                return context.findElements(By.cssSelector(TOP_LEVEL_RUN_ROWS)).stream()
                        .filter(row -> isRunOf(row, launchItemName) && runIdOfRow(row) >= 0)
                        .max(Comparator.comparingLong(Utils::runIdOfRow))
                        .map(Collections::singletonList)
                        .orElseGet(Collections::emptyList);
            }

            @Override
            public String toString() {
                return format("the newest run of '%s' in the runs table: a top-level row with the Pipeline '%<s', "
                        + "or with no pipeline and the Docker image '%<s' or '%<s:<tag>'", launchItemName);
            }
        };
        // the client opens the runs page only after the launch request returns
        final SelenideElement row = $(newestRunRow).shouldBe(exist, ofMillis(2L * C.DEFAULT_TIMEOUT));
        return String.valueOf(runIdOfRow(row));
    }

    private static boolean isRunOf(final WebElement row, final String launchItemName) {
        // the Pipeline cell shows the version on its second line
        final String pipeline = cellText(row, "un-table-columns__run-row-pipeline").split("\n", 2)[0].trim();
        if (pipeline.equals(launchItemName)) {
            return true;
        }
        final String image = cellText(row, "un-table-columns__run-row-docker-image");
        return (pipeline.isEmpty() || pipeline.equals(NO_PIPELINE))
                && (image.equals(launchItemName) || image.startsWith(launchItemName + ":"));
    }

    private static String cellText(final WebElement row, final String cellClass) {
        return row.findElements(byClassName(cellClass)).stream()
                .findFirst()
                .map(WebElement::getText)
                .orElse("")
                .trim();
    }

    private static long runIdOfRow(final WebElement row) {
        return Arrays.stream(row.getAttribute("class").split("\\s+"))
                .filter(cssClass -> cssClass.matches(RUN_ID_CLASS_PREFIX + "\\d+"))
                .mapToLong(cssClass -> Long.parseLong(cssClass.substring(RUN_ID_CLASS_PREFIX.length())))
                .findFirst()
                .orElse(-1L);
    }

    public static String getToolRunId(final String toolName) {
        final String toolSelfName = nameWithoutGroup(toolName);
        final String nameWithTag = toolSelfName + ":latest";
        return findRunId(new By() {
            @Override
            public List<WebElement> findElements(final SearchContext context) {
                return context.findElements(className("un-table__run")).stream()
                        .filter(element ->
                                element.findElements(byClassName("un-table-columns__run-row-docker-image")).stream()
                                        .map(WebElement::getText)
                                        .anyMatch(pipelineName -> pipelineName.equals(toolSelfName)
                                                || pipelineName.equals(toolSelfName + ":latest")
                                        )
                        )
                        .collect(toList());
            }

            @Override
            public String toString() {
                return (nameWithTag + " run id");
            }
        });
    }

    public static String getToolRunId(final String toolName, final String tag) {
        final String toolSelfName = nameWithoutGroup(toolName);
        final String nameWithTag = toolSelfName + ":" + tag;
        return findRunId(new By() {
            @Override
            public List<WebElement> findElements(final SearchContext context) {
                return context.findElements(className("un-table__run")).stream()
                        .filter(element ->
                                element.findElements(byClassName("un-table-columns__run-row-docker-image")).stream()
                                        .map(WebElement::getText)
                                        .anyMatch(pipelineName -> pipelineName.equals(toolSelfName)
                                                || pipelineName.equals(nameWithTag)
                                        )
                        )
                        .collect(toList());
            }

            @Override
            public String toString() {
                return (nameWithTag + " run id");
            }
        });
    }

    private static String findRunId(final By runRowQualifier) {
        final SelenideElement element = $(runRowQualifier).should(exist)
                .find(byClassName("un-table-columns__run-row-name"));
        final String runName = element.text();
        return runNameToRunId(runName);
    }

    private static String runNameToRunId(final String runName) {
        String[] splitRunName = runName.substring(0, runName.indexOf("\n")).split("-");
        return splitRunName[splitRunName.length - 1];
    }

    public static void sleep(long duration, TimeUnit units) {
        Selenide.sleep(MILLISECONDS.convert(duration, units));
    }

    /**
     * Closes the antd modals a failed test left open (the launch form's Configure cluster, say): one covers the page
     * and takes every click, the navigation menu's included, so the logout in the test's finally fails - its user
     * then stays signed in for every class that runs after it, and that exception hides the test's own. The close
     * (x) of a modal closes it as its Cancel does; Escape is the fallback for a modal without one (it does not reach
     * a modal whose search field takes the keys, as Select system parameter's does). No wait when none is open.
     * A modal that was just closed (a permissions dialog's closeAll, say) still shows for its animation: only one
     * still open after it is closed here. This never throws: a modal that goes away meanwhile is fine.
     */
    public static void closeOpenModals() {
        for (int attempt = 0; attempt < 3; attempt++) {
            if (openModals().isEmpty()) {
                return;
            }
            sleep(1, SECONDS);
            final List<WebElement> open = openModals();
            if (open.isEmpty()) {
                return;
            }
            System.out.println("[WARN] closing a modal an earlier step left open");
            try {
                final List<WebElement> close = open.get(open.size() - 1)
                        .findElements(org.openqa.selenium.By.className("ant-modal-close"));
                if (!close.isEmpty() && close.get(0).isDisplayed()) {
                    close.get(0).click();
                } else {
                    actions().sendKeys(Keys.ESCAPE).perform();
                }
            } catch (RuntimeException e) {
                System.out.println("[WARN] the modal could not be closed: " + e.getMessage());
            }
            sleep(1, SECONDS);
        }
    }

    // a fixed list of the shown modals: a Selenide collection re-reads the page, so its size can change between calls
    private static List<WebElement> openModals() {
        final List<WebElement> open = new ArrayList<>();
        for (final WebElement wrap : getWebDriver().findElements(org.openqa.selenium.By.className("ant-modal-wrap"))) {
            try {
                if (wrap.isDisplayed()) {
                    open.add(wrap);
                }
            } catch (RuntimeException e) {
                // gone from the page meanwhile
            }
        }
        return open;
    }

    /**
     * Closes an "ant-confirm" dialog a previous test left unanswered, so it does not intercept the clicks of the
     * test that runs next. Such a dialog is raised, and left for the user to answer, by the navigation blocker of
     * client/src/components/pipelines/configuration/DetachedConfiguration.js (componentDidMount): leaving a
     * detached configuration page with unsaved changes shows {@code Modal.confirm({title: 'You have unsaved
     * changes. Continue?', okText: 'Yes', cancelText: 'No'})}, and a test that fails, or never saves, before
     * answering it hands the open dialog to whichever test runs after it. A closed antd dialog stays in the page
     * as a hidden element (see the comment in {@code ao/ConfirmationPopupAO.java}), so this only looks at a
     * *visible* one, and does nothing - no wait - when there is none.
     */
    public static void closeLeftoverConfirmation() {
        final ElementsCollection confirmations = $$(byClassName("ant-confirm")).filter(visible);
        if (confirmations.isEmpty()) {
            return;
        }
        try {
            final SelenideElement dialog = confirmations.get(0);
            final SelenideElement title = dialog.find(byClassName("ant-confirm-title"));
            final String titleText = title.exists() ? title.text() : "";
            System.out.println(format(
                    "[WARN] a leftover confirmation dialog from an earlier test was found: \"%s\"", titleText));
            final SelenideElement yesButton = dialog.$x(".//button[. = 'Yes']");
            final SelenideElement noOrCancelButton = dialog.$x(".//button[. = 'No' or . = 'Cancel']");
            final SelenideElement okButton = dialog.$x(".//button[. = 'OK']");
            final SelenideElement buttonToClick;
            if (titleText.toLowerCase().contains("unsaved changes") && yesButton.exists()) {
                buttonToClick = yesButton;
            } else if (noOrCancelButton.exists()) {
                buttonToClick = noOrCancelButton;
            } else if (okButton.exists()) {
                buttonToClick = okButton;
            } else {
                System.out.println("[WARN] the leftover confirmation dialog has no button to close it with");
                return;
            }
            buttonToClick.click();
            dialog.should(disappear);
        // a Selenide check fails with an AssertionError, which must not be thrown out of a @BeforeMethod:
        // that would skip the test instead of letting it fail on its own
        } catch (Exception | AssertionError e) {
            System.out.println("[WARN] failed to close a leftover confirmation dialog: " + e.getMessage());
        }
    }

    /**
     * Starts counting the requests the page sends with fetch (the client's stores do: client/src/models/basic/
     * Remote.js), for waitForPageRequestsToEnd(). The counter wraps window.fetch once per page load, and a reload
     * removes it. Call it before the action whose requests are to be waited for.
     */
    public static void markPageRequests() {
        Selenide.executeJavaScript(
                "var r = window.__e2eRequests;"
                        + "if (!r) {"
                        + " r = window.__e2eRequests = {inFlight: 0, last: 0};"
                        + " var nativeFetch = window.fetch;"
                        + " window.fetch = function () {"
                        + "  r.inFlight++;"
                        + "  var end = function () { r.inFlight--; r.last = performance.now(); };"
                        + "  try {"
                        + "   return nativeFetch.apply(window, arguments).then("
                        + "    function (response) { end(); return response; },"
                        + "    function (error) { end(); throw error; });"
                        + "  } catch (e) { end(); throw e; }"
                        + " };"
                        + "}"
                        + "r.last = performance.now();");
    }

    /**
     * Waits until the page has no fetch request under way and has ended none for 1.5 s, up to 30 s, counting from
     * the last markPageRequests(). A page such as a detached configuration draws its form before its requests end,
     * and then sets the form again from what they return, so an edit made before that can be lost: LaunchPipelineForm
     * reads its parameters again from the props each time it gets a new parameters object (componentDidUpdateNew),
     * and DetachedConfiguration.getParameters makes a new one on every render. Does not fail: it prints a warning
     * and returns after 30 s.
     */
    public static void waitForPageRequestsToEnd() {
        final long quietMillis = 1500;
        final long deadline = System.currentTimeMillis() + SECONDS.toMillis(30);
        while (System.currentTimeMillis() < deadline) {
            final Number quiet = Selenide.executeJavaScript(
                    "var r = window.__e2eRequests;"
                            + "return r ? (r.inFlight > 0 ? -1 : performance.now() - r.last) : null;");
            if (quiet == null) {
                // the page was reloaded since markPageRequests(): its requests are not counted
                sleep(quietMillis, MILLISECONDS);
                return;
            }
            if (quiet.longValue() >= quietMillis) {
                return;
            }
            sleep(250, MILLISECONDS);
        }
        System.out.println("[WARN] the page has still requests under way after 30 s");
    }

    public static long randomSuffix() {
        return Double.doubleToLongBits(Math.random());
    }

    /**
     * The cloud path of an object storage created with {@code path} (e.g. {@code createStorage(name)}): the API puts
     * the preference {@code storage.object.prefix} (e2e.ui.storage.name.prefix) in front of it, and a run mounts the
     * storage at {@code /cloud-data/<that path>}. Its name in the library stays {@code path}.
     */
    public static String storagePath(final String path) {
        return StringUtils.trimToEmpty(C.STORAGE_NAME_PREFIX) + path;
    }

    public static File createTempFile() throws RuntimeException {
        return createTempFile("");
    }

    public static File createTempFile(String suffix) throws RuntimeException {
        return createTempFile("new-file-%s-%d.file", suffix);
    }

    public static File createTempFileWithName(final String fileName) throws RuntimeException {
        final File uploadedFile = Paths.get(C.DOWNLOAD_FOLDER).resolve(fileName).toFile();
        try {
            uploadedFile.createNewFile();
        } catch (IOException e) {
            throw new RuntimeException(format("Unable to create temporary file %s, cause: %s", fileName, e.getMessage()), e);
        }
        uploadedFile.deleteOnExit();
        return uploadedFile;
    }

    public static File createTempFile(String template, String suffix) throws RuntimeException {
        String fileName = format(template, suffix, randomSuffix());
        File uploadedFile = Paths.get(C.DOWNLOAD_FOLDER).resolve(fileName).toFile();
        try {
            uploadedFile.createNewFile();
        } catch (IOException e) {
            throw new RuntimeException(format("Unable to create temporary file %s, cause: %s", fileName, e.getMessage()), e);
        }
        uploadedFile.deleteOnExit();
        return uploadedFile;
    }

    public static File createTempFileWithExactName(final String fileName) throws RuntimeException {
        final File file = Paths.get(C.DOWNLOAD_FOLDER).resolve(fileName).toFile();
        try {
            file.createNewFile();
        } catch (IOException e) {
            throw new RuntimeException(format("Unable to create temporary file %s, cause: %s", fileName, e.getMessage()), e);
        }
        file.deleteOnExit();
        return file;
    }

    public static File createTempFileWithNameAndSize(String name) {
        File uploadedFile = Paths.get(C.DOWNLOAD_FOLDER).resolve(name).toFile();
        try {
            FileWriter fileWriter = new FileWriter(uploadedFile.getName(), true);
            BufferedWriter bw = new BufferedWriter(fileWriter);
            bw.write("String to change size");
            bw.close();
        } catch (IOException e) {
            throw new RuntimeException(format("Unable to create temporary file %s, cause: %s", name, e.getMessage()), e);
        }
        uploadedFile.deleteOnExit();
        return uploadedFile;
    }

    public static File createFileAndFillWithString(String name,
                                                   String repeatingString,
                                                   int totalNumberOfChars) {

        byte[] content = repeatString(repeatingString, totalNumberOfChars / repeatingString.length()).getBytes();
        Path path = Paths.get(C.DOWNLOAD_FOLDER).resolve(name);
        try {
            Files.write(path, content);
        } catch (IOException e) {
            e.printStackTrace();
        }
        File file = path.toFile();
        file.deleteOnExit();
        return file;
    }

    private static String repeatString(String str, int times) {
        return new String(new char[times]).replace("\0", str);
    }

    public static void removeStorages(Navigation test, String... buckets) {
        Stream.of(buckets)
                .filter(s -> {
                    test.navigationMenu()
                            .library()
                            .sleep(1, SECONDS);
                    return $(byText(s)).exists();
                })
                .forEach(s -> test
                        .navigationMenu()
                        .library()
                        .removeStorage(s));
    }

    public static String getFileNameFromPipelineName(String pipelineName, String suffix) {
        return format("%s.%s", pipelineName.replaceAll("-", ""), suffix)
                .toLowerCase();
    }

    public static SelenideElement getFormRowByLabel(SelenideElement context, String label) {
        return context.find(withText(label)).closest(".ant-row");
    }

    public static String convertRGBColorToHex(String folderBackgroundColor) {
        String[] RGB = folderBackgroundColor.split(", ");
        Color color = new Color(
                Integer.parseInt(RGB[0].substring(RGB[0].indexOf("(") + 1)),
                Integer.parseInt(RGB[1]),
                Integer.parseInt(RGB[2]));
        return format("#%s", Integer.toHexString(color.getRGB()).substring(2));
    }

    /**
     * Clear tool name of group if that is present.
     *
     * @param toolName e.g. {@code library/endpoint-test} or {@code endpoint-test}
     * @return In both mentioned above cases it returns {@code endpoint-test}
     */
    public static String nameWithoutGroup(final String toolName) {
        final int indexOfGroupSeparator = toolName.indexOf("/");
        return indexOfGroupSeparator < 0
                ? toolName
                : toolName.substring(indexOfGroupSeparator + 1);
    }

    /**
     * Generates unique {@link String} that can be used as resource name.
     * <p>
     * <strong>NB!</strong> This is not pure function because of {@link #randomSuffix()} usage, so be careful about it.
     *
     * @param testCase An actual test case name in which context this resource is used.
     * @return String that is prefixed with a {@code ui-tests_} identifier that says that this resource has been
     * concerned to particularly UI tests, and is suffixed with a randomly generated number.
     */
    public static String resourceName(final String testCase) {
        return format("ui-tests-%s-%d", testCase, Utils.randomSuffix());
    }

    public static void assertStringContainsList(final String str, final String... subStrings) {
         Arrays.stream(subStrings).forEach(substr -> assertTrue(str.contains(substr),
                 format("'%s' doesn't exist in string", substr)));
    }

    public static String entityIDfromURL() {
        String url = getCurrentURL();
        return url.substring(url.lastIndexOf("/") + 1);
    }

    public static File getFile(String filename) {
        try {
            return Paths.get(ClassLoader.getSystemResource(filename).toURI()).toFile();
        } catch (URISyntaxException e) {
            throw new RuntimeException("Unable to get resource file");
        }
    }

    public static String getCurrentURL() {
        return getWebDriver().getCurrentUrl();
    }

    /**
     * Clicks the element with the mouse, then clicks 50 px to the right of and below it (e.g. to leave the menu the
     * element is in). The second click is relative to the element: a relative move starts where the last mouse
     * action left the pointer, so relative clicks on their own add up from call to call and end outside the window
     * (MoveTargetOutOfBoundsException, EPMCMBIBPC-871).
     */
    public static void clickAndResetClick(final SelenideElement element) {
        Selenide.actions()
                .moveToElement(element.shouldBe(visible, enabled))
                .click()
                .moveByOffset(50, 50)
                .click()
                .perform();
    }

    /**
     * Clicks the element, and clicks it again while the click shows nothing, up to {@code clicks} times. A click can
     * be lost if the page redraws during it: the Active Runs table, for one, reloads every 10 s and redraws its rows
     * (client/.../runs/AllRuns.js). {@code shown} checks what the click opens, with its own wait, and throws an
     * AssertionError if it isn't there, as Selenide's should* do. The error of the last click is rethrown.
     *
     * What an earlier click opens may still come after that wait. If it then covers the element (the mask of a
     * confirmation), the next click fails once Selenide has retried it for its timeout, and {@code shown} is checked
     * once more instead. If it comes later still, the next click goes through and can open it a second time, so the
     * wait of {@code shown} has to be longer than the click normally takes to show its result.
     */
    public static void clickUntilShown(final SelenideElement element, final Runnable shown, final int clicks) {
        for (int click = 1; ; click++) {
            try {
                element.shouldBe(visible).click();
            } catch (AssertionError clickError) {
                if (click == 1) {
                    throw clickError;
                }
                System.out.printf("[WARN] Click %d of %d on %s failed, checking what the click before showed%n",
                        click, clicks, element.getSearchCriteria());
                try {
                    shown.run();
                    return;
                } catch (AssertionError shownError) {
                    clickError.addSuppressed(shownError);
                    throw clickError;
                }
            }
            try {
                shown.run();
                return;
            } catch (AssertionError e) {
                if (click == clicks) {
                    throw e;
                }
                System.out.printf("[WARN] Click %d of %d on %s showed nothing, clicking it again%n",
                        click, clicks, element.getSearchCriteria());
            }
        }
    }

    public static String readFile(final String filePath) {
        try {
            return String.join("\n", Files.readAllLines(Paths.get(filePath)));
        } catch (IOException e) {
            throw new RuntimeException(format("Unable to get file from path %s", filePath));
        }
    }
}
