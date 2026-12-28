# How to setup

## Description
This Docker image provides Nextflow (Rocky Linux 9, Java 21) and the additional component `nf-weblog-handler`, which enables the Nextflow view of a run: its processes, tasks, task commands, logs and metrics.

- The `handler` receives the Nextflow weblog events of a run and sends them to the Cloud-Pipeline `run/{runId}/engine/tasks` API. It also syncs the trace file of the run and the files of each task (`.command.*`) to a data storage, from which the view reads them
- The weblog is the `nf-weblog` plugin of Nextflow. The image installs it into `$NXF_HOME/plugins`, so a run neither downloads it nor needs access to the Nextflow plugin registry
- `/usr/bin/nextflow` is a wrapper of `$NXF_HOME/nextflow`. For `nextflow run`, when `CP_NF_WEBLOG_HANDLER_ENABLED` is `1` (the default of the image), it:
  - starts the handler (`--start --enable-runtime-data -p ${CP_NF_WEBLOG_HANDLER_PORT:-8080}`) if nothing started it before. If the handler cannot be started, e.g. in a run that is not run as `root` (the handler writes its PID files to `/var/run`), Nextflow runs without the weblog
  - adds the weblog and the trace file (`trace.raw = true`) with an additional `-c` configuration file, a temporary file of the run
  - names the plugin version of the image (`CP_NF_WEBLOG_PLUGIN`, e.g. `nf-weblog@1.3.0`) in `NXF_PLUGINS_DEFAULT`. Otherwise Nextflow asks the plugin registry for the latest version, which fails the run when the registry is not reachable, and Nextflow 26.10 and later do not load the plugin for a weblog configuration at all. A default plugin is added to the plugins of the pipeline: a `plugins` block of the pipeline is kept
  - uses `CP_NF_WORKDIR` (default: `$ANALYSIS_DIR/work`) as the work directory (`NXF_WORK`), and puts the trace file there (`CP_NF_TRACE_FILE_DIR` changes it)
  - waits, after Nextflow finishes, until the events of the last tasks are sent and their files are synced
- The default configuration of the image (`/etc/nextflow/default.config`) runs the processes with the `sge` executor
- The image sets `CP_NF_WEBLOG_HANDLER_ENABLED=1` and `CP_SYNC_TO_STORAGE_BATCH_MODE=1` (the task files are synced in batches). A run parameter with the same name overrides them, e.g. `CP_NF_WEBLOG_HANDLER_ENABLED=0` runs Nextflow without the weblog. The handler listens on port `8080` and logs to `/var/log/nf_weblog_handler.log` by default

## How to build

The image is built from this folder:

```bash
docker build -t <registry>/library/nextflow:<version> .
docker push <registry>/library/nextflow:<version>
```

The build arguments (the values are the defaults):

| Argument | Default | Description |
| --- | --- | --- |
| `BASE_IMAGE` | `rockylinux/rockylinux:9.8` | The base image |
| `NEXTFLOW_VERSION` | `26.10.9` | The Nextflow version, installed with `get.nextflow.io` |
| `NF_WEBLOG_PLUGIN_VERSION` | `1.3.0` | The version of the `nf-weblog` plugin |

The build needs access to the package repositories of the base image, `get.nextflow.io` and GitHub (Nextflow), and `registry.nextflow.io` (the plugin). If this access goes through a TLS-inspecting proxy, the build has to trust its CA, e.g. with a copy of this folder that adds the CA to `/etc/pki/ca-trust/source/anchors` and runs `update-ca-trust` before the first `RUN`, and removes it at the end.

The pushed image is registered as a tool of the registry group. Set its defaults in the tool settings, e.g. as `spec.json` has them: the `sleep infinity` command and a 50 GB disk.

## How to use

### Configure the platform

1. A data storage for the runtime data of the runs: the trace files and the task files. The runs sync to it as their owners, so the owners of the Nextflow runs need write access to it

2. The `launch.run.sync.runtime.data` system preference tells the runs where to sync the trace file (`NF_TRACE`) and the task files (`NF_TASK`, a folder per task hash), and the view where to read them from:
    ```json
    {
      "syncTimeout": 60,
      "data": {
        "NF_TRACE": {"runFolderPathPrefix": "s3://<bucket>/nextflow-runs", "dataPathPrefix": "trace"},
        "NF_TASK": {"runFolderPathPrefix": "s3://<bucket>/nextflow-runs", "dataPathPrefix": "tasks", "evalType": "HASH"}
      }
    }
    ```

3. A custom capability in the `launch.capabilities` system preference, added to its object:
    ```json
    "NF_EVENT_HANDLER": {
      "description": "Enables Nextflow WebLog event handler.",
      "commands": [
        "[ -f /opt/nf-weblog-handler/nf-weblog-handler.sh ] && /opt/nf-weblog-handler/nf-weblog-handler.sh --start --enable-runtime-data -p $CP_NF_WEBLOG_HANDLER_PORT || exit 1"
      ],
      "params": {
        "CP_SYNC_TO_STORAGE_BATCH_MODE": "1",
        "CP_RUN_ENGINE_TYPE": "NEXTFLOW",
        "CP_NF_WEBLOG_HANDLER_ENABLED": "1",
        "CP_NF_WEBLOG_HANDLER_PORT": "8080",
        "CP_NF_WEBLOG_HANDLER_LOG_FILE": "/var/log/nf_weblog_handler.log"
      }
    }
    ```
    `CP_RUN_ENGINE_TYPE=NEXTFLOW` opens the page of a run in the Nextflow view, and `CP_NF_WEBLOG_HANDLER_ENABLED=1` makes the `nextflow` wrapper use the handler

### Run a tool

1. Open the tool, click the arrow next to **Run** and select **Custom settings**
2. Add the `CP_RUN_ENGINE_TYPE` parameter with the `NEXTFLOW` value (the tool settings may have it already). Or, for an image without the defaults above, select the `NF_EVENT_HANDLER` capability in the **Run capabilities** field of the **Exec environment** section
3. Set the command, e.g. `cd <folder of the pipeline> && nextflow run main.nf`, and launch the tool

### Run a pipeline

With this image, a pipeline needs only:

1. The docker image of the pipeline set to the Nextflow tool
2. The `CP_RUN_ENGINE_TYPE` parameter with the `NEXTFLOW` value in `config.json`. The page of a run opens in the Nextflow view only with this run parameter: the GUI reads the parameters of the run, so the environment of the image cannot set it
    ```json
    "parameters": {
      "CP_RUN_ENGINE_TYPE": {"value": "NEXTFLOW", "type": "string"}
    }
    ```
3. The command template, e.g. `cd $SCRIPTS_DIR/src && nextflow run main.nf` (`SCRIPTS_DIR` of the image is `/common/scripts`): the `nextflow` wrapper starts the handler

The capability can be used instead, e.g. for an image that does not set the defaults above:

1. Set the docker image of the pipeline to the Nextflow tool
2. Enable the capability with its parameter in `config.json`, as the launch form adds it (the API applies the commands and the parameters of a custom capability for a `CP_CAP_CUSTOM_<name>` parameter that is `true`):
    ```json
    "parameters": {
      "CP_CAP_CUSTOM_NF_EVENT_HANDLER": {"value": "true", "type": "boolean"}
    }
    ```
3. Set the command template, e.g. `cd $SCRIPTS_DIR/src && nextflow run main.nf` (`SCRIPTS_DIR` of the image is `/common/scripts`)

### Notes

- The `sge` executor of the default configuration needs a cluster: launch the run as a cluster with the Grid Engine enabled, or run the processes of a single node with `-process.executor local`
- Run Nextflow as `nextflow`, which is the wrapper: `$NXF_HOME/nextflow` runs without the weblog, the trace file and the wait for the last tasks
- Nextflow 26.10 has no DSL1: the pipelines are DSL2
- The handler sends the events in batches: of 10 events, or after 60 seconds (`--sync-batch-size`, `--sync-batch-timeout` of `nf-weblog-handler.sh`), and the task files are synced once a sync period (half of `syncTimeout`): a task appears in the view, and then its files, with this delay
- Nextflow writes the metrics of a task (`.command.trace`) only when the task succeeds: the **Metrics** of a failed task show `No data available.`, while its log is there

### Manually
The `nextflow` wrapper starts the handler by itself (see above). To start it by hand, e.g. with other options:
1. Start `nf-weblog-handler` with: `/opt/nf-weblog-handler/nf-weblog-handler.sh --start --enable-runtime-data -p <port [default: 8080]>` (without `--enable-runtime-data`, the trace file and the task files are not synced to the storage)
2. Run the Nextflow pipeline with `CP_NF_WEBLOG_HANDLER_ENABLED=1`, the default of the image (and `CP_NF_WEBLOG_HANDLER_PORT=<port>` for another port than 8080):
    ```
    CP_NF_WEBLOG_HANDLER_ENABLED=1 nextflow run <path-to-nf-file>
    ```
   Or, without the wrapper, add the following to `$NXF_HOME/config` (or project `nextflow.config`), specifying the `<port>`, and run with `NXF_PLUGINS_DEFAULT=$CP_NF_WEBLOG_PLUGIN`:
    ```groovy
    weblog.enabled = true
    weblog.url = 'http://localhost:<port>/nextflow/event'
    ```
3. Now `nf-weblog-handler` sends the events to the Cloud-Pipeline API. The page of the run opens in the Nextflow view if the run was launched with the `CP_RUN_ENGINE_TYPE=NEXTFLOW` parameter
