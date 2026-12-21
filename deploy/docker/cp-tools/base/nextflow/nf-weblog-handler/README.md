# Nextflow weblog handler

This python web application (standard library only, run with the platform Python `$CP_PYTHON_PATH`) allows to listen to Nextflow weblog plugin events: https://github.com/nextflow-io/nf-weblog
It can be enabled in the Nextflow configuration by specifying the URL to which HTTP POST requests (carrying such events) will be sent.

### How to use

[nf-weblog-handler.sh](nf-weblog-handler.sh) - Starter script to launch this handler

1. Run the script to enable Nextflow event handler
    ```commandline
    bash nf-weblog-handler.sh --start --port 8080
    ```
    This command will start the application on port 8080. And events can be submitted to `localhost:8080/nextflow/event`.
    The application listens on `127.0.0.1` only, set `CP_NF_WEBLOG_HANDLER_HOST` to change it

2. Add the following to `$NXF_HOME/config` (or project `nextflow.config`) to enable the weblog feature in the Nextflow configuration:
```groovy
weblog.enabled = true
weblog.url = 'http://localhost:8080/nextflow/event'
```
   The weblog is the `nf-weblog` plugin. The Nextflow image installs it and its `/usr/bin/nextflow` names the version
   with `NXF_PLUGINS_DEFAULT=nf-weblog@<version>` (`CP_NF_WEBLOG_PLUGIN`): otherwise Nextflow asks the plugin registry
   for the latest version, and Nextflow 26.10 and later do not load the plugin for the weblog config at all.
3. Start the Nextflow run:
```bash
  nextflow run <path-to-nf-file>
```
4. Event handler will consume, batch, and redirect all event to the Cloud-Pipeline `/run/{runId}/engine/tasks` REST API