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
package com.epam.pipeline.autotests;

import com.epam.pipeline.autotests.ao.LogAO;
import com.epam.pipeline.autotests.ao.PipelineRunFormAO;
import com.epam.pipeline.autotests.ao.RunsMenuAO;
import com.epam.pipeline.autotests.ao.ShellAO;
import com.epam.pipeline.autotests.ao.ToolDescription;
import com.epam.pipeline.autotests.ao.ToolPageAO;
import com.epam.pipeline.autotests.mixins.Authorization;
import com.epam.pipeline.autotests.mixins.Tools;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.TestCase;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;

import static com.epam.pipeline.autotests.utils.Utils.sleep;
import static java.util.concurrent.TimeUnit.MINUTES;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import static com.codeborne.selenide.Condition.cssClass;
import static com.codeborne.selenide.Condition.exactText;
import static com.codeborne.selenide.Condition.exist;
import static com.codeborne.selenide.Condition.matchText;
import static com.codeborne.selenide.Condition.not;
import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Condition.value;
import static com.codeborne.selenide.Selectors.byId;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.open;
import static com.epam.pipeline.autotests.ao.LogAO.Status.FAILURE;
import static com.epam.pipeline.autotests.ao.LogAO.Status.STOPPED;
import static com.epam.pipeline.autotests.ao.LogAO.Status.SUCCESS;
import static com.epam.pipeline.autotests.ao.LogAO.configurationParameter;
import static com.epam.pipeline.autotests.ao.LogAO.containsMessage;
import static com.epam.pipeline.autotests.ao.LogAO.log;
import static com.epam.pipeline.autotests.ao.LogAO.taskWithName;
import static com.epam.pipeline.autotests.ao.Primitive.DEFAULT_COMMAND;
import static com.epam.pipeline.autotests.ao.Primitive.IMAGE_NAME;
import static com.epam.pipeline.autotests.ao.Primitive.PARAMETERS;
import static com.epam.pipeline.autotests.ao.Primitive.PORT;
import static com.epam.pipeline.autotests.ao.Primitive.RUN_CAPABILITIES;
import static com.epam.pipeline.autotests.ao.RunsMenuAO.HeaderColumn.DOCKER_IMAGE;
import static com.epam.pipeline.autotests.ao.RunsMenuAO.HeaderColumn.RUN;
import static com.epam.pipeline.autotests.ao.RunsMenuAO.HeaderColumn.STARTED;
import static com.epam.pipeline.autotests.utils.Utils.nameWithoutGroup;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

public class RunToolsInSandBoxTest
        extends AbstractSeveralPipelineRunningTest
        implements Authorization, Tools {

    private static final String INITIALIZE_ENVIRONMENT = "InitializeEnvironment";
    // the output of a tool run is kept in the task named after the default pipeline name of tool runs
    private static final String RUN_OUTPUT_TASK = "pipeline";
    private static final long TIMEOUT_CHECK_SLACK_MS = SECONDS.toMillis(30);
    private final String command = "nginx -g \"daemon off;\"";
    private final String type = C.DEFAULT_INSTANCE;
    private final String disk = "15";
    private final String price = C.DEFAULT_INSTANCE_PRICE_TYPE_TOOL;
    private final String registry = C.DEFAULT_REGISTRY;
    private final String tool = C.TESTING_TOOL_NAME;
    private final String group = C.DEFAULT_GROUP;
    private final String endpoint = C.VALID_ENDPOINT;
    // a Docker Hub image as repository[:tag], pulled inside the runs of the DinD, Singularity and Apptainer cases
    private final String dindImage = C.DIND_DOCKER_IMAGE;
    // how long the DinD case waits for the pull of that image to end
    private static final long DIND_PULL_TIMEOUT = MINUTES.toMillis(10);
    // the registry path (host:port) of the testing tool, which the Apptainer case pulls with the run's credentials
    private final String registryIp = C.DEFAULT_REGISTRY_IP;
    private static final String APPTAINER_SETUP_TASK = "SetupApptainer";
    // the SIF of the testing tool in the run of the Apptainer case, readable by another user than root
    private static final String PLATFORM_SIF = "/tmp/e2e-platform.sif";
    private static final String APPTAINER_TEST_USER = "e2e-apptainer";
    // how long a command of the Apptainer case may take: a pull or a build of the testing tool's image
    private static final long APPTAINER_COMMAND_TIMEOUT = MINUTES.toMillis(15);
    private final String priceType = C.DEFAULT_INSTANCE_PRICE_TYPE;
    private String nodeName;

    @BeforeClass
    @AfterClass(alwaysRun = true)
    public void fallbackToToolDefaultState() {
        fallbackToToolDefaultState(registry,
                group,
                tool,
                endpoint,
                command,
                type,
                price,
                disk);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-526"})
    public void prepareForToolInSandbox() {
        tools().performWithin(registry, group, tool, toolPage ->
                toolPage.ensure(IMAGE_NAME, text(nameWithoutGroup(tool)))
        );
    }

    @Test(dependsOnMethods = {"prepareForToolInSandbox"})
    @TestCase(value = {"EPMCMBIBPC-493"})
    public void validateRunParameters() {
        tools().performWithin(registry, group, tool, tool ->
                tool.settings()
                        .ensure(PORT, value(endpoint))
                        .ensure(DEFAULT_COMMAND, text(command))
        );
    }

    @Test(dependsOnMethods = {"validateRunParameters"})
    @TestCase(value = {"EPMCMBIBPC-494"})
    public void validatePipelineIsLaunchedForToolInSandbox() {
        final RunsMenuAO runs = tools()
                .perform(registry, group, tool, toolTab -> toolTab.settings().run(this));
        final String runId = getLastRunId();
        // the waiting icon lasts only until the node and the image are ready, so it is checked first
        runs.runShouldBeWaiting(runId);
        $(byId("active-runs-button")).closest("li").shouldHave(cssClass("ant-menu-item-selected"));
        assertTrue(runId.matches("\\d+"), format("Run ID '%s' is not a number", runId));
        runs
                .runCellShouldHave(runId, RUN, matchText(format("\\b%s\\b", runId)))
                .runCellShouldHave(runId, DOCKER_IMAGE, exactText(format("%s:%s", nameWithoutGroup(tool), "latest")))
                .runCellShouldHave(runId, STARTED, matchText("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
    }

    @Test(dependsOnMethods = {"validatePipelineIsLaunchedForToolInSandbox"})
    @TestCase(value = {"EPMCMBIBPC-495"})
    public void validateEndpointLink() {
        ToolPageAO endpointPage = null;
        try {
            endpointPage = runsMenu()
                    .showLog(getLastRunId())
                    .waitForEndpointLink()
                    .sleep(3, MINUTES)
                    .clickOnEndpointLink();
            endpointPage
                    .sleep(10, SECONDS)
                    .validateEndpointPage(C.LOGIN);
        } finally {
            if (endpointPage != null) {
                endpointPage.closeTab();
            }
            open(C.ROOT_ADDRESS);
        }
    }

    @Test(dependsOnMethods = {"validatePipelineIsLaunchedForToolInSandbox"})
    @TestCase(value = {"EPMCMBIBPC-496"})
    public void validateUsernameOnPipelinePage() {
        open(C.ROOT_ADDRESS);
        runsMenu()
                .show(getLastRunId())
                .ensureHasOwner(getUserNameByAccountLogin(admin.login));
    }

    @Test(dependsOnMethods = "validateUsernameOnPipelinePage")
    @TestCase(value = {"EPMCMBIBPC-500"})
    public void checkToolAccessibilityForAnotherUser() {
        open(C.ROOT_ADDRESS);
        String pipelineUrl =
                runsMenu()
                        .show(getLastRunId())
                        .waitEndpoint()
                        .attr("href");
        logout();

        // in order to avoid caching issue
        restartBrowser(C.ROOT_ADDRESS);

        loginAs(user)
                .runs()
                .validateOnlyMyPipelines();

        open(pipelineUrl);
        new ToolPageAO(pipelineUrl)
                .sleep(5, SECONDS)
                .screenshot("test500screenshot")
                .assertPageTitleIs("401 Authorization Required");

        open(C.ROOT_ADDRESS);
        logout();
        loginAs(admin);
    }

    @Test(dependsOnMethods = {"checkToolAccessibilityForAnotherUser"})
    @TestCase(value = {"EPMCMBIBPC-501"})
    public void validateStopToolInSandbox() {
        open(C.ROOT_ADDRESS);
        nodeName = clusterMenu()
                .waitForTheNode(nameWithoutGroup(tool), getLastRunId())
                .getNodeName(getLastRunId());
        final LogAO runPage = runsMenu()
                .showLog(getLastRunId())
                .stop(format("pipeline-%s", getLastRunId()))
                .waitFor(STOPPED)
                .sleep(3, MINUTES);
        ToolPageAO endpointPage = null;
        try {
            endpointPage = runPage.clickOnEndpointLink();
            endpointPage
                    .screenshot("test501screenshot")
                    .assertPageTitleIs("404 Not Found");
        } finally {
            if (endpointPage != null) {
                endpointPage.closeTab();
            }
        }
        runsMenu()
                .completedRuns()
                .validateStatus(getLastRunId(), STOPPED);
    }

    @Test(dependsOnMethods = {"validateStopToolInSandbox"})
    @TestCase(value = {"EPMCMBIBPC-503"})
    public void validateNodeReusage() {
        open(C.ROOT_ADDRESS);
        sleep(1, MINUTES);
        tools().perform(registry, group, tool, runTool())
                .setDefaultLaunchOptions()
                .withoutMounts()
                .launchTool(this, nameWithoutGroup(tool));

        String otherNodeName = clusterMenu()
                .waitForTheNode(nameWithoutGroup(tool), getLastRunId())
                .getNodeName(getLastRunId());

        assertEquals(nodeName, otherNodeName);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-504"})
    public void validateStopToolInSandboxWithTimeout() {
        int timeout = 2;

        final LogAO runPage = tools().perform(registry, group, tool, runTool())
                .setLaunchOptions(disk, type, String.valueOf(timeout))
                .withoutMounts()
                .launchTool(this, nameWithoutGroup(tool))
                .showLog(getLastRunId())
                // the timeout counts from the start of the command, which follows the environment initialization
                .waitForTaskStatus(INITIALIZE_ENVIRONMENT, SUCCESS);
        final long commandStart = System.currentTimeMillis();
        runPage
                .waitForCompletion()
                .shouldHaveStatus(FAILURE);
        final long commandDuration = System.currentTimeMillis() - commandStart;
        assertTrue(commandDuration >= MINUTES.toMillis(timeout) - TIMEOUT_CHECK_SLACK_MS,
                format("The run finished %s s after its command started, before the %s min timeout",
                        MILLISECONDS.toSeconds(commandDuration), timeout));
        waitForTaskOfFinishedRun(runPage, RUN_OUTPUT_TASK)
                .click(taskWithName(RUN_OUTPUT_TASK))
                .ensure(log(), containsMessage("Timeout was elapsed"));
    }

    /**
     * The run page stops refreshing its tasks when the run finishes, and the output task of a tool run is saved
     * only after that, so the page is reloaded until the task is shown.
     */
    private LogAO waitForTaskOfFinishedRun(final LogAO runPage, final String task) {
        for (int attempt = 0; attempt < 6 && !$(taskWithName(task)).exists(); attempt++) {
            sleep(10, SECONDS);
            runPage.refresh();
        }
        return runPage.waitForTask(task);
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-3172", "EPMCMBIBPC-3173"})
    public void validationOfDinDLaunchAndFunctionality() {
        tools()
                .perform(registry, group, tool, runTool())
                .selectValue(RUN_CAPABILITIES, "DinD")
                .setPriceType(priceType)
                .withoutMounts()
                .launch(this)
                .showLog(getLastRunId())
                .expandTab(PARAMETERS)
                .ensure(configurationParameter("CP_CAP_DIND_CONTAINER", "true"), exist)
                .waitForSshLink()
                .ssh(shell -> shell
                        .execute("docker --version")
                        .assertOutputContains("Docker version", ", build ")
                        // the commands after the pull need its image: it can take minutes, from a public registry
                        .executeAndWaitForPrompt(format("docker pull %s", dindImage()),
                                format("pipeline-%s", getLastRunId()), DIND_PULL_TIMEOUT)
                        .execute(format("docker create %s", dindImage()))
                        .execute("docker image ls")
                        .assertOutputContains("REPOSITORY", "TAG", "IMAGE ID", "CREATED", "SIZE")
                        // the image's row: its repository, then its tag (the columns are padded with spaces)
                        .assertPageContainsStringsWithRegex("docker image ls",
                                format("%s\\s+%s\\s", Pattern.quote(dindRepository()), Pattern.quote(dindTag())))
                        .execute("docker container ls -a")
                        .assertOutputContains("CONTAINER ID", "IMAGE", "COMMAND", "CREATED", "STATUS", "PORTS", "NAMES")
                        // the container's row: the image, then the command
                        .assertPageContainsStringsWithRegex("docker container ls -a",
                                format("%s\\s+\"/bin/bash\"", Pattern.quote(dindImage())))
                        .assertOutputContains("Created")
                        .close());
    }

    @Test
    @TestCase(value = {"EPMCMBIBPC-3174", "EPMCMBIBPC-3175"})
    public void validationOfSingularityLaunchAndFunctionality() {
        tools()
                .perform(registry, group, tool, runTool())
                .selectValue(RUN_CAPABILITIES, "Singularity")
                .setPriceType(priceType)
                .withoutMounts()
                .launch(this)
                .showLog(getLastRunId())
                .expandTab(PARAMETERS)
                .ensure(configurationParameter("CP_CAP_SINGULARITY", "true"), exist)
                .waitForSshLink()
                .ssh(shell -> shell
                        .execute("singularity help version")
                        .assertOutputContains("Show the version for Singularity")
                        // The run sets the owner and the API token as Singularity's credentials, for the
                        // platform's registry: sent to Docker Hub, they fail the pull, and must not go there
                        .execute(format("env -u SINGULARITY_DOCKER_USERNAME -u SINGULARITY_DOCKER_PASSWORD "
                                + "singularity build %s.sif docker://%s", sifName(), dindImage()))
                        .waitForLog("Build complete")
                        .assertOutputContains(format("Build complete: %s.sif", sifName()))
                        .execute(format("singularity instance start %s.sif instance1", sifName()))
                        .assertOutputContains("instance started successfully")
                        .execute("singularity instance list")
                        .assertOutputContains("INSTANCE NAME", "PID", "IP", "IMAGE")
                        .assertPageContainsString("IMAGE\ninstance1")
                        .assertPageContainsString(format("/root/%s.sif", sifName()))
                        .close());
    }

    @Test
    @TestCase(value = {"5143_1", "5143_2"})
    public void validationOfApptainerLaunchAndFunctionality() {
        tools()
                .perform(registry, group, tool, runTool())
                .selectValue(RUN_CAPABILITIES, "Apptainer")
                .ensureRunCapabilities("Apptainer")
                .setPriceType(priceType)
                .withoutMounts()
                .launch(this);
        final String runId = getLastRunId();
        final String prompt = format("pipeline-%s", runId);
        // the image of the testing tool in the platform's registry: the run pulls it with the owner's credentials
        final String platformImage = format("docker://%s/%s:latest", registryIp(), tool);
        runsMenu()
                .showLog(runId)
                .expandTab(PARAMETERS)
                .ensure(configurationParameter("CP_CAP_APPTAINER", "true"), exist)
                .waitForTaskStatus(APPTAINER_SETUP_TASK, SUCCESS)
                .waitForSshLink()
                .ssh(shell -> {
                    shell.waitUntilTextAppears(runId);
                    // Each command prints a value the shell computes, so that its typed text cannot pass the check.
                    // An output must fit on the screen, and a command on a row of it: the long outputs go to files,
                    // and the paths and images to shell variables
                    apptainerCommand(shell, prompt, "apptainer --version", "apptainer version 1.6.1");
                    // without the Singularity capability, the singularity command is Apptainer
                    apptainerCommand(shell, prompt, "singularity --version", "apptainer version 1.6.1");
                    // the platform's credentials are preset for the user who launched the run. The platform may
                    // keep the user name in another case than the login
                    apptainerCommand(shell, prompt, "u=$APPTAINER_DOCKER_USERNAME; echo \"credentials=${u,,};\"",
                            format("credentials=%s;", getUserNameByAccountLogin(admin.login).toLowerCase()));
                    apptainerCommand(shell, prompt, format("s=%s; echo \"s=${#s};\"", PLATFORM_SIF),
                            format("s=%d;", PLATFORM_SIF.length()));
                    apptainerCommand(shell, prompt, format("i=%s; echo \"i=${#i};\"", platformImage),
                            format("i=%d;", platformImage.length()));
                    apptainerCommand(shell, prompt, "apptainer -s pull $s $i &> /tmp/e2e-pull.log; echo \"pull=$?;\"",
                            "pull=0;");
                    apptainerCommand(shell, prompt, "echo \"exec=$(apptainer -s exec $s id -u);\"", "exec=0;");
                    // sent to a public registry, the platform's credentials fail the pull: the subshell unsets them,
                    // APPTAINER_DOCKER_USERNAME and APPTAINER_DOCKER_PASSWORD
                    final String publicImage = format("docker://%s", dindImage());
                    apptainerCommand(shell, prompt, format("p=%s; echo \"p=${#p};\"", publicImage),
                            format("p=%d;", publicImage.length()));
                    apptainerCommand(shell, prompt, "(unset ${!APPTAINER_DOCKER_*}; apptainer -s exec $p true) "
                            + "&> /tmp/e2e-public.log; echo \"public=$?;\"", "public=0;");
                    // a build with %post runs a nested container with all the capabilities of root
                    apptainerCommand(shell, prompt, "printf '%s\\n' 'Bootstrap: localimage' \"From: $s\" '%post' "
                            + "> /tmp/e2e.def; echo \"def=$(wc -l < /tmp/e2e.def);\"", "def=3;");
                    // no indentation in the %post line: the page shows a run of spaces as one, and the command
                    // would not be found there
                    apptainerCommand(shell, prompt, "echo 'echo built > /built' >> /tmp/e2e.def; "
                            + "echo \"def=$(wc -l < /tmp/e2e.def);\"", "def=4;");
                    apptainerCommand(shell, prompt, "apptainer build /tmp/e2e-built.sif /tmp/e2e.def "
                            + "&> /tmp/e2e-build.log; echo \"build=$?;\"", "build=0;");
                    // its log: the %post section ran, and the build completed
                    apptainerCommand(shell, prompt, "echo \"logged=$(grep -c -e 'post scriptlet' "
                            + "-e 'Build complete' /tmp/e2e-build.log);\"", "logged=2;");
                    apptainerCommand(shell, prompt, "echo \"built=$(apptainer -s exec /tmp/e2e-built.sif cat /built);\"",
                            "built=built;");
                    // another user than root runs it through the setuid starter
                    apptainerCommand(shell, prompt, format("useradd -m %s &> /dev/null; chmod 644 $s; "
                            + "echo \"ready=$((3 * 3));\"", APPTAINER_TEST_USER), "ready=9;");
                    apptainerCommand(shell, prompt, format("echo \"user=$(su %s -c \"cd /tmp && apptainer -s exec $s "
                            + "id -un\");\"", APPTAINER_TEST_USER), format("user=%s;", APPTAINER_TEST_USER));
                    shell.close();
                });
    }

    @Test
    @TestCase(value = {"5143_3"})
    public void validationOfApptainerAndSingularityExclusiveSelection() {
        tools()
                .perform(registry, group, tool, runTool())
                .selectValue(RUN_CAPABILITIES, "Singularity")
                .ensureRunCapabilities("Singularity")
                .selectValue(RUN_CAPABILITIES, "Apptainer")
                .ensureRunCapabilities("Apptainer")
                .selectValue(RUN_CAPABILITIES, "Singularity")
                .ensureRunCapabilities("Singularity")
                .selectValue(RUN_CAPABILITIES, "DinD")
                .ensureRunCapabilities("DinD", "Singularity")
                .selectValue(RUN_CAPABILITIES, "Apptainer")
                .ensureRunCapabilities("DinD", "Apptainer")
                .setPriceType(priceType)
                .withoutMounts()
                .launch(this)
                .showLog(getLastRunId())
                .expandTab(PARAMETERS)
                .ensure(configurationParameter("CP_CAP_APPTAINER", "true"), exist)
                .ensure(configurationParameter("CP_CAP_DIND_CONTAINER", "true"), exist)
                .ensure(configurationParameter("CP_CAP_SINGULARITY", "true"), not(exist));
    }

    // Runs a command of the Apptainer case and checks its output, once the prompt is back after it
    private void apptainerCommand(final ShellAO shell, final String prompt, final String command,
                                  final String expected) {
        shell.executeAndWaitForPrompt(command, prompt, APPTAINER_COMMAND_TIMEOUT)
                .assertOutputOfLastCommandContains(command, expected);
    }

    // e2e.ui.default.registry.ip, read where it is used
    private String registryIp() {
        assertTrue(StringUtils.isNotBlank(registryIp), "e2e.ui.default.registry.ip is not set");
        return registryIp.trim();
    }

    // e2e.ui.dind.docker.image, read where it is used: a missing key fails these three cases only
    private String dindImage() {
        assertTrue(StringUtils.isNotBlank(dindImage), "e2e.ui.dind.docker.image is not set");
        return dindImage.trim();
    }

    // a tag is the part after the last ':' that has no '/' after it; without one, docker takes "latest"
    private String dindRepository() {
        final int colon = dindImage().lastIndexOf(':');
        return colon > dindImage().lastIndexOf('/') ? dindImage().substring(0, colon) : dindImage();
    }

    private String dindTag() {
        final String repository = dindRepository();
        return repository.length() < dindImage().length() ? dindImage().substring(repository.length() + 1) : "latest";
    }

    // the image file Singularity builds, named after the last part of the repository
    private String sifName() {
        return dindRepository().substring(dindRepository().lastIndexOf('/') + 1);
    }

    private Function<ToolDescription, PipelineRunFormAO> runTool() {
        return tool -> tool.settings().runWithCustomSettings();
    }
}
