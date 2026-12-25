# Requirements

* **Linux OS (Debian 9/Ubuntu 16/EL7)**
* **Docker**

# Running tests

* Prepare a test configuration.

  Fill in all the required fields in the configuration file: `/path_to_e2e/e2e/gui/default.conf`
    
* Build the docker image:

```bash
docker build --build-arg RECORDING=<true/false> -t <image_name> .
```
By default `RECORDING=false`

* Launch the docker container with tests:
```bash
# navigate to the source code folder
cd /path_to_e2e/e2e/gui
export USER_HOME_DIR="/headless"
docker run  -it \
            --rm \
            -v ~/path_to_e2e/e2e/gui:/headless/e2e/gui \
            --user 0:0 \
            -p 5901:5901 \
            -p 6901:6901 \
            -v /dev/shm:/dev/shm \
            <image_name>
```
In the running container `/tmp/run.sh` script is run by default. This script launches `/gradlew clean test` and screen recording if `RECORDING=true`.

# Tests that need more than the configuration

* `ToolVersionDeletionModeTest` (5038_1..5038_4) puts two fixture tools into the default tool group straight
  in the platform registry, as copies of the images of `e2e.ui.tool.without.default.settings` and
  `e2e.ui.testing.tool`, and deletes them afterwards. Its JVM, not only the browser, calls the API
  (`e2e.ui.root.address`) and the registry (`https://<e2e.ui.default.registry.ip>/v2/`), so:
  * both addresses shall be reachable from the tests container, and the JDK of the image shall trust their
    certificates: add the CA to the JDK trust store of the image if they are not signed by a public CA;
  * both tools shall be registered, each with a `latest` tag, and of different images (digests);
  * the registry shall notify the API of pushes, as it does in a platform deployment: the API registers the fixture
    tools from these notifications.
