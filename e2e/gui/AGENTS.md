# e2e/gui/AGENTS.md

The Selenide/TestNG suite that drives the platform GUI in a browser. Run it for a change made here.

## What a launch costs

- It drives a **live platform** as a real user — launching runs, creating storages, tools and
  permissions. What a failing test leaves behind stays behind.
- Those runs are billed cloud instances, and an abandoned suite keeps them running.
- `run-e2e.sh` also changes the platform around the tests: it creates and unblocks the test users,
  registers the fixture tools and makes their runs mount no storage by default, deactivates blocking system
  notifications, mutes the test accounts' in-app notifications, lets them choose every cluster mode of the launch
  form, shows the Cluster page to every user of their roles and groups (`ui-pages` of
  `misc.groups.ui.preferences`), adds the pipeline templates the tests need that the
  platform does not offer (inside the API pods, for the test users' role), extends the admin's session in the API
  database and acts on the nodes of test runs. It reverts all that when it exits, also on Ctrl-C; a killed
  runner leaves it in place. `--dummy-session` leaves a standing `ROLE_ADMIN` account in place on purpose,
  blocked between runs, with the `email` attribute `--dummy-session-email` gave it and its in-app
  notifications muted.
  When the run creates it, the platform's preferences may also give it a home storage and a personal
  tool group. It refuses an existing account it did not create (no `e2e-dummy-session` attribute).
- A run a test launches mounts no data storage, or only the storages the test checks in it: without a limit
  it mounts every storage its user can see, one after another, which takes many minutes on a platform with
  many storages. A new launch goes through `PipelineRunFormAO.withoutMounts()` or `withMountsOf(...)`.
- The time of the whole `testng.xml` on this line is not measured: a narrower selection took 10-12 hours, and it
  runs many more classes now. Run the classes the change touches.

Ask before the first launch, and stop what you started. Unattended, launch nothing here: read the diff
instead, and say in the hand-back that the suite did not run.

## Running it

`README.md` carries the procedure. `run-e2e.sh` runs on the platform's master node: it needs
`kubectl` access to the cluster and an administrator's browser session, or `--dummy-session` instead of one.
The environment of the tests is `Dockerfile` — Rocky Linux, a VNC desktop, Chrome for Testing with its matching
chromedriver, and JDK 8; `run.sh` is the entrypoint inside the container.

`AbstractBfxPipelineTest` hardcodes `/usr/local/bin/chrome` and `/usr/local/bin/chromedriver`, which
that image provides. Running on a host instead means editing it. `test` depends on `prerequisites`
(`prerequisites.xml`, a sign-in check that runs first) and is bound to `suites 'testng.xml'`:
`run-e2e.sh --tests` writes a narrower suite into its own copy of this directory, while a plain Gradle
run means editing `testng.xml`. Both files are tracked: keep those edits out of every commit.

The configuration loader — `C.java`, under `src/test/java/com/epam/pipeline/autotests/utils/` — reads
`default.conf` from the working directory; `build.gradle` passes no system properties to the test JVM,
so `-Dcom.epam.bfx.e2e.ui.property.path` does not reach it. The tracked `default.conf` is a blank
template. `run-e2e.sh` generates the filled-in one, with the session and tokens of the environment
under test, into the `.private/` folder of its results directory. Treat any filled-in copy as a
credential store — don't open it, and never fill the tracked one in. `docs/config-keys.md` describes
every key.

## Its own build

`e2e/gui/gradlew`, never the root `./gradlew`: a standalone build, absent from the root
`settings.gradle`, at Gradle 3.4.1 on Java 8. It has no checkstyle or pmd task.

## Test cases

A test automates a case written under `docs/testcases/UI/`. Keep the two in step, and read the cases
beside the one you change. A test names the case IDs it automates in `@TestCase`. This line has no
`docs/testcases/UI/GUI_tests.md` index, so a newly automated case owes no `Automated` mark here.
