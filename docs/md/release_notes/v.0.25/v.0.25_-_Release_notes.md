# Cloud Pipeline v.0.25 - Release notes

- [Migration to Java 21](#migration-to-java-21)
- [Visualization of Nextflow pipeline execution](#visualization-of-nextflow-pipeline-execution)
- [Visualization of genomics pipeline results](#visualization-of-genomics-pipeline-results)
- [GUI plugins framework](#gui-plugins-framework)
- [#4473 Terminate the web sessions of a user or group](#4473-terminate-the-web-sessions-of-a-user-or-group)
- [#4512 Notifications that fail to send are kept](#4512-notifications-that-fail-to-send-are-kept)
- [#4537 FireCloud integration removed](#4537-firecloud-integration-removed)
- [Node pools backed by an AWS capacity reservation or capacity block](#node-pools-backed-by-an-aws-capacity-reservation-or-capacity-block)
- [Download storage contents as an archive](#download-storage-contents-as-an-archive)
- [Capacity blocks sourced from node pools](#capacity-blocks-sourced-from-node-pools)
- [Node pool managers can edit and delete the pools they own](#node-pool-managers-can-edit-and-delete-the-pools-they-own)
- [Extracting an archive that lies in a data storage](#extracting-an-archive-that-lies-in-a-data-storage)
- [#4723 Extend a purchased capacity block](#4723-extend-a-purchased-capacity-block)
- [Data storage: the controls row and the column header stay visible while scrolling](#data-storage-the-controls-row-and-the-column-header-stay-visible-while-scrolling)
- [Upload and extract archives](#upload-and-extract-archives)
- [Capacity block offering search over several instance types](#capacity-block-offering-search-over-several-instance-types)
- [#4910 Run parameters to skip the home folder symlinks](#4910-run-parameters-to-skip-the-home-folder-symlinks)
- [Launch capabilities: restrict a capability to certain users or roles](#launch-capabilities-restrict-a-capability-to-certain-users-or-roles)
- [Fallback instance types for a future-dated capacity reservation](#fallback-instance-types-for-a-future-dated-capacity-reservation)
- [Launch form: run on any active node pool](#launch-form-run-on-any-active-node-pool)
- [A node pool's own run parameters for a run bound to it](#a-node-pools-own-run-parameters-for-a-run-bound-to-it)
- [#4982 GitLab 19.6.2](#4982-gitlab-1962)

***

- [Notable Bug fixes](#notable-bug-fixes)
    - [#4552 A run resumed on another instance type is billed at the old price](#4552-a-run-resumed-on-another-instance-type-is-billed-at-the-old-price)
    - [Data storage: "Select page" is enabled when no item on the page can be selected](#data-storage-select-page-is-enabled-when-no-item-on-the-page-can-be-selected)
    - [Unavailable cluster nodes are not detected](#unavailable-cluster-nodes-are-not-detected)
    - [#4871 An unreadable web session fails the request](#4871-an-unreadable-web-session-fails-the-request)
    - [#4939 The disk buffer of a storage mount keeps the whole file in memory](#4939-the-disk-buffer-of-a-storage-mount-keeps-the-whole-file-in-memory)
    - [`pipe` CLI for macOS ARM needs Rosetta](#pipe-cli-for-macos-arm-needs-rosetta)
    - [#4954 The notifier ignores `PSG_USER` and `PSG_PASS`](#4954-the-notifier-ignores-psg_user-and-psg_pass)
    - [A capacity block reservation request could carry an availability zone that was never used](#a-capacity-block-reservation-request-could-carry-an-availability-zone-that-was-never-used)
    - [A capacity block reservation's requested window was never checked against the offering it named](#a-capacity-block-reservations-requested-window-was-never-checked-against-the-offering-it-named)
    - [GitLab's SMTP was enabled by the platform's own notification config](#gitlabs-smtp-was-enabled-by-the-platforms-own-notification-config)
    - [A capacity block offering search failed whenever one fallback instance type had no capacity blocks at all](#a-capacity-block-offering-search-failed-whenever-one-fallback-instance-type-had-no-capacity-blocks-at-all)

***

## Migration to Java 21

In the current version, main platform's Java-based services (`api`, `elasticsearch-agent`, `vm-monitor`, `monitoring-service`, `billing-report-agent`, `notifier`, `docker-comp-scan`, `data-transfer-service`, `data-sharing-service` and `jwt-generator`) moved from Java **8** to Java **21**.

The root build moved from Gradle **4.10** to Gradle **8.7**, and the Docker images of the affected services now bundle a Java **21** runtime. The `data-transfer-service` distribution bundles one as well.

Additionally, Spring Boot moved from **1.5**/**2** to Spring Boot **3.3** (**3.5** for `billing-report-agent`, `monitoring-service` and `vm-monitor`).

Please note, when you upgrade:

- a custom config of a service must use the Spring Boot 3 property names - e.g. `server.servlet.context-path` instead of `server.context-path`, `server.tomcat.threads.max` instead of `server.tomcat.max-threads`, `spring.flyway.*` instead of `flyway.*`
- `CP_API_FLYWAY_IGNORE_MISSING` is now a Flyway ignore pattern (e.g. `*:missing`), not `true` or `false`. It is empty by default
- web sessions are kept in a new table, so the sessions open before the upgrade are not carried over
- `CP_API_SRV_SESSION_STORE_TYPE` is no longer read: web sessions are always kept in the database
- the Swagger UI stays at `/pipeline/restapi/swagger-ui.html`, and the API description moved from `/pipeline/restapi/v2/api-docs` to `/pipeline/restapi/v3/api-docs`
- the size of one file uploaded through the API is limited by `CP_API_SPRING_MULTIPART_MAX_FILE_SIZE` (`CP_SHARE_SPRING_MULTIPART_MAX_FILE_SIZE` for the data sharing service), **500MB** by default

***

## Visualization of Nextflow pipeline execution

**Run logs** page of the Cloud Pipeline platform allows to view different run information like timings, instance info, run parameters, console output, etc.  
In some cases, current view could be insufficient or, on the contrary, excessive - for example, for Nextflow runs.  
For such runs, it could be useful to view separate Nextflow tasks and processes, their metrics and separate logs.

In the current version, the ability to change the view of the **Run logs** page was implemented.  
This view tailored for Nextflow pipeline runs and enabled for them by default:  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_NextflowVisualization_1.png)

This view includes:

- header with general run info and main controls
- set of tabs

Almost the whole functionality of the "original" **Run logs** page is organised and distributed between header and set of tabs.  
The only difference is the **Tasks** tab in the set - this tab contains visualization of specific Nextflow pipeline execution details:

- full list of Nextflow processes and short summary over task statuses per each process  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_NextflowVisualization_2.png)
- task statuses of all/selected processes as an horizontal bar graph  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_NextflowVisualization_3.png)
- list of tasks and their metrics of all/selected processes as a table  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_NextflowVisualization_4.png)

User can click any task in the tasks list, and task details will be opened in a separate pop-up:

- **Command** - displays the command that is executed in the selected task  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_NextflowVisualization_5.png)
- **Metrics** - displays all non-empty task metrics like CPU and memory usage, realtime of the task execution, disk usage  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_NextflowVisualization_6.png)
- **Task log** - displays task execution logs  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_NextflowVisualization_7.png)

For more details about visualization of Nextflow pipeline execution integrated to the Cloud Pipeline GUI, see [here](../../manual/11_Manage_Runs/11.6._Nextflow_runs_visualization.md#tasks-tab).

## Visualization of genomics pipeline results

During genomics pipeline execution, different auxiliary output documents may be generated.  
Once pipeline is completed, user might want to view/download such documents.  
As these documents can be located in different places of the output directory, it can be hard to find files of interest manually.  

Therefore, in the current version a separate previewer for pipeline output documents was implemented.  
List of documents, retrieved from the pipeline's output directory and available for the preview after the pipeline has completed, can be found at the **Reports** tab of the **Run logs** page:  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_Reports_1.png)

Each path in the documents table is presented as a hyperlink - by click it, a corresponding document will be opened in a preview pop-up, e.g.:  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_Reports_2.png)

Within the preview pop-up, user can:

- view name and full path of the report document
- view document preview
- download the document as a raw file to the local workstation

At least, the following formats are supported for the previewing: `HTML`, `PNG`, `CSV`, `TSV`, `JSON`, `TXT` and other plain text files.  
Preview for other binary files is not supported but these files can be easily downloaded to the local workstation via the preview pop-up.

For more details about visualization of genomics pipeline results see [here](../../manual/11_Manage_Runs/11.6._Nextflow_runs_visualization.md#reports-tab).

Please note, not all pipeline output files are displayed in the **Reports** tab.  
Here, only documents are available that were loaded whithin special `Pipeline Results` storage rules, that are defined in the pipeline settings.  
For more details about storage rules see [here](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#storage-rules).

## GUI plugins framework

Cloud Pipeline provides wide abilities to launch different tools and pipelines allowing to customize settings and parameters for such runs.  
But in some cases, the appearance of separate platform pages could confuse general users cause of the large amount of different configurable options, seem overloaded or just unfamiliar.  
For such cases, it would be convenient to setup a custom UI for specific pages - to simplify them, or make them similar to other third-party solutions as users used to.

In **`v0.25`**, GUI plugins framework was implemented.  
This framework allows external developers to extend the visualization capabilities of Cloud Pipeline by developing custom UI plugins for platform pages.  
Then, that plugins for specific pages can be easily enabled in the Cloud Pipeline deployment for separate tools/pipelines and users.

GUI plugins framework implies the following usage workflow:

- Developer creates a new custom UI plugin
- System administrator adds this plugin to the server side
- Then, via the platform GUI, administrator or user with enough permissions:
    - selects tool/pipeline for which the plugin shall be enabled  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_Plugins_1.png)
    - selects a base page that shall be replaced by the plugin, plugin itself, and user(s)/user group(s) for which that plugin shall be applied  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_Plugins_2.png)
- After, when any user (from the assigned ones at the previous step) tries to launch selected tool/pipeline and opens the page for which the plugin was configured - that user will see only custom configured UI from the plugin, not the base UI of the page.  
    For example, enabled Nextflow plugin for the tool/pipeline **Launch form** page:  
    ![CP_v.0.25_ReleaseNotes](attachments/RN025_Plugins_3.png)

For more details and example see [here](../../manual/11_Manage_Runs/11.7._Plugins_framework.md).

***

## #4473 Terminate the web sessions of a user or group

[#4473](https://github.com/epam/cloud-pipeline/issues/4473)

An administrator, or a user with the **ROLE_USER_ADMIN** role, can end every active web session of a user, or of each member of a group or role, with `DELETE /restapi/session`. The request body names a user (`"principal": true`) or a group or role (`"principal": false`).

***

## #4512 Notifications that fail to send are kept

[#4512](https://github.com/epam/cloud-pipeline/issues/4512)

A notification that fails to send is now saved to the `notification_queue_dlq` database table, with the error, and the notifier goes on with the next ones.

***

## #4537 FireCloud integration removed

[#4537](https://github.com/epam/cloud-pipeline/issues/4537)

The FireCloud service no longer exists, so its integration is removed: the API methods, the GUI and the `FireCloud` group of system preferences.

***

## Node pools backed by an AWS capacity reservation or capacity block

A node pool can now be backed by a cloud provider's own capacity reservation, so its nodes are guaranteed rather than subject to the usual on-demand availability. An administrator, or a user with the **ROLE_NODE_POOL_MANAGER** role, creates such a pool with its reservation request alongside the usual pool settings; whether it then needs an administrator's approval is decided by the **`cluster.capacity.reservation.policies`** system preference.

Two kinds of reservation are supported, both AWS-only for now:

- a **future-dated** reservation, for a date and zone the platform searches for and reserves on the requester's behalf, sliding to the next candidate on a refusal
- an **AWS Capacity Block for ML**, bought whole for an exact, already-searched window - the highest-guarantee capacity AWS sells, with no cancelling it once bought

The pool takes no nodes before its reservation is active, and stops taking new runs once the reservation is ending; jobs already running keep running until it actually ends. The owner is notified as the reservation's status changes.

A pool's type (`STANDARD` or `SHAREABLE_NODE`) can now be changed by an update request, including for a pool backed by a capacity reservation - so a pool created with the wrong type no longer has to be recreated, and a reservation it already holds isn't given up and re-requested just to fix that.

A run can also be bound to one of these pools exclusively, rather than merely becoming eligible for it: setting the `CP_CAP_POOL_ID` parameter to the pool's ID restricts the run to that pool's own free nodes only. If the pool has no free node yet - because it is not yet active or its nodes are busy - the run waits up to **`cluster.occupied.node.pool.wait.sec`** seconds (default 86400, i.e. 24 h; `0` = indefinite). Where the pool's own node already exists and is free but still cannot take the run - its instance type or disk doesn't match, the pool's own filter rejects the run, the reservation backing the pool has already ended, or the pool's end date has passed - the run fails right away instead of waiting, naming the reason and the pool. A launch naming an unknown pool, or an instance type or region the pool doesn't itself provide, is rejected immediately instead of waiting for that. Naming a shareable pool this way reuses that pool's own node selector automatically, the same one its launch form picker already applies - see [Guaranteeing a run's capacity](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#guaranteeing-a-runs-capacity).

For the full behaviour - including how a pool backed by either kind can be edited, cancelled or deleted - see [Pools backed by a capacity reservation](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pools-backed-by-a-capacity-reservation) and [Pools backed by a capacity block](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pools-backed-by-a-capacity-block).

***

## Download storage contents as an archive

Previously, selecting several files in the Storage browser and downloading them fetched the files one by one, and any selected folder was silently skipped.

In the current version, a selection of files **and** folders can be downloaded as a single `ZIP` archive instead, from AWS S3 storages and NFS storages on an NFS share. The archive is built by the platform in the background: the user names it from the **Download archive** item, which sits in the same selection menu as **Download** (on those storages, the plain **Download** item is itself offered only where one to three of the selected files can be downloaded, any selected folders not counted, and four files or more are covered by **Download archive** alone - while **Download archive** is in turn not offered for a single selected file, which **Download** already covers), and later tracks, cancels or fetches it from the **Storage tasks** window, opened from the storage view's own presentation dropdown rather than from a page of its own. The window shows each task's status and archive size, can be filtered by status and (for an administrator, and for a **ROLE_STORAGE_ADMIN**) by owner, is paged, and keeps itself up to date while it is open. A notification announces each archive as it finishes, including one that finished while the application was closed, or one queued on another computer; unlike most notifications, the one for a finished archive stays on screen until it is clicked, rather than disappearing on its own. The number of archive downloads a user may have in progress at once is capped by the platform, and that cap is counted against the server each time an archive is asked for.

For more details see [here](../../manual/08_Manage_Data_Storage/8.2._Upload_Download_data.md#download-as-archive).

***

## Capacity blocks sourced from node pools

Previously, the GUI learned about capacity blocks - reserved compute capacity that a node type can draw on at launch - from the `launch.reservation.parameters` system preference, a map keyed by an instance-type pattern. That preference is no longer read by the GUI.

In the current version, the GUI reads capacity blocks directly off the node pools that back them, and offers them in the **Pools** group of the node type list - see [Launch form: run on any active node pool](#launch-form-run-on-any-active-node-pool). The launch form also lists the active node pools of the selected **Cloud Region**, each with a **use this type** link. Configurations, launch profiles and tool settings do not offer capacity blocks.

A run on a node pool, or with reservation requests, no longer shows an estimated price: a pool node outlives a single run, so a per-run price would mislead.

For more details see [6. Manage Pipeline](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#configuration) and [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#future-dated-node-pools).

***

## Node pool managers can edit and delete the pools they own

Previously, a **ROLE_NODE_POOL_MANAGER** could create a **Future dated** node pool but never reach it again - viewing, editing and removing an existing pool was restricted to administrators and **ROLE_RUN_ADMIN**.

In the current version, such a user may also open, edit and remove a pool it owns - the one it created. A pool owned by somebody else, or managed only by an administrator, stays out of reach.

Deleting a **Future dated** pool whose capacity reservation is still open - any status but _Requires approval_, _Finished_, _Purchase failed_, _Failed_ or _Cancelled_ - now also shows a warning in the delete confirmation: the reservation is given up too, and the cloud provider may still charge for the capacity it already committed. The **DELETE** button stays disabled until a **Force deletion** checkbox is ticked, for an administrator exactly as much as for the pool's owner.

For more details see [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#delete-existing-pool).

***

## Extracting an archive that lies in a data storage

Previously, an archive stored in a data storage could only be unpacked by hand: download it, extract it locally, upload the content back. For a large archive that is two transfers of the whole thing over the user's own connection, and the files arrive in the storage one by one.

In the current version, the platform extracts such an archive itself. The request names the archive - a storage and a path - and where its content shall go, again a storage and a folder, and the two may be the same storage. It is recorded as an asynchronous task, like an [archive download](#download-storage-contents-as-an-archive), and performed in the background by the storage task service; the task is visible, cancellable and reports what it wrote. Both ends are checked against the requesting user's own permissions: **READ** on the source and **WRITE** on the destination folder, plus **WRITE** on the source as well when the request asks for the archive to be deleted after a successful extraction.

`ZIP`, `TAR`, `TAR.GZ`, `TGZ`, `TAR.BZ2`, `TAR.XZ`, `GZ`, `BZ2` and `XZ` are supported, and the format is taken from the content of the file rather than from its name - a `.zip` that is really a tar extracts, and a file that is neither fails with a reason. The archive's own folder structure is preserved under the requested folder, and no folder is added on top of it: a caller who wants the content in a folder named after the archive asks for that folder. **Extraction is one level deep** - an archive found inside the archive is written out as a file, with its name unchanged and its content untouched, and extracting that one is a second request.

By default nothing in the destination is replaced: a single entry whose name is already taken refuses the whole task, before anything is written, and the request has to ask for replacement explicitly. A task that fails or is cancelled part way through **leaves the files it had already written** - there is no rollback - and says how many in its error message; a new request over the same folder then needs replacement allowed, or those files removed.

AWS S3 storages and NFS storages on an NFS share are supported as both the source and the destination. How large an archive may be, how much it may be extracted into, how many entries it may hold and how long one extraction may take are set by an administrator in the `tasks.storageUnpackArchive` section of the **`system.async.tasks.config`** preference.

For more details see [here](../../manual/12_Manage_Settings/12.10._Manage_system-level_settings.md).

***

## #4723 Extend a purchased capacity block

[#4723](https://github.com/epam/cloud-pipeline/issues/4723)

An active capacity block can now be extended before it ends, by its owner or an administrator. `GET /cluster/capacity-reservation/{id}/extension-offerings?durationHours={n}` lists what AWS offers, and `POST /cluster/capacity-reservation/{id}/extension` requests the chosen offering. Like a purchase, the request follows `cluster.capacity.reservation.policies`: it is bought at once, or it waits for an administrator's approval. See [Extending a capacity block](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#extending-a-capacity-block).

***

## Data storage: the controls row and the column header stay visible while scrolling

The controls row of a data storage - **Select page**, **Create**, **Upload** and the others - and the column header with its sort and filter controls now stay at the top while the file list is scrolled.

See details in [8. Manage Data Storage](../../manual/08_Manage_Data_Storage/8._Manage_Data_Storage.md#controls).

***

## Upload and extract archives

Previously, uploading a batch of files that included an archive uploaded the archive like any other file, with no way to unpack it on the platform's side.

In the current version, uploading a batch that includes an archive - one of `ZIP`, `TAR`, `TAR.GZ`, `TGZ`, `TAR.BZ2`, `TAR.XZ`, `GZ`, `BZ2` or `XZ` - on a data storage on AWS S3, or on an NFS storage whose share is mounted as NFS, pauses the upload with a pop-up that lists the selected files and offers a choice: **Upload**, which uploads everything exactly as before, or **Upload and extract**, which uploads everything and then queues one background task per archive that uploaded successfully, closing the pop-up the same way an ordinary upload does. Each archive is extracted into a new folder beside it, named after the archive without its extension - `data/reports.tar.gz` into `data/reports/` - and the archive itself is kept. A message confirms how many extractions have been queued, and its **Show storage tasks** is a link that opens the **Storage tasks** window.

The **Storage tasks** window now lists every kind of archive task rather than downloads alone, with a new **Type** column naming each one - **Download archive** or **Extract archive** - and a filter on that column to show one kind at a time. Its **Storage** column has become **Source**, reading `<storage name>/<folder>` and linking to the folder the task was queued from, shortened to fit the column with the whole path on hover; the **Created** and **Finished** columns are gone. An extraction task is cancelled from the same window as a download, counts towards the same per-user allowance of active archive tasks, and offers no **Download** button, since it writes into the storage itself. An archive already in a storage is extracted the same way from the storage's own selection menu, via a new **Extract archive** item below **Download archive**, with no pop-up in between. That item takes one archive at a time, so that a bulk extraction cannot be started by accident - **Select page** takes a whole listing in one click - so it is offered only for a selection of exactly one archive. Uploading is unchanged: there the user picked the files, so **Upload and extract** still takes the whole batch.

One archive is one task, counted against the per-user allowance of active archive tasks that archive downloads already use. Where a user does not have enough of it left for every archive they picked, the action is unavailable and says why - the upload pop-up greys **Upload and extract** out and shows the reason, and the selection menu greys its item out with an information icon beside it. The pop-up keeps checking while it is open, so the button becomes available again as soon as one of the user's tasks finishes, with no need to pick the files afresh. A finished extraction raises a notification of its own, like a finished download.

For more details see [here](../../manual/08_Manage_Data_Storage/8.2._Upload_Download_data.md#upload-data).

***

## Capacity block offering search over several instance types

Searching for a capacity block offering can now ask about several candidate instance types - each with its own count - in a single request, rather than one search per type, so a user can compare a primary instance type against whatever fallback types they would also accept before deciding which offering to buy. The response merges every candidate's offerings into one list, sorted by start date, nearest first. Candidates equal in instance type and count are merged into one before anything is searched, so sending the same one twice costs one AWS call and one place against the limit below, not two. See [Browsing capacity block offerings](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#browsing-capacity-block-offerings).

How many candidates one request may carry is bounded by the `cluster.capacity.block.offering.candidates.max.count` preference - **5** by default, `-1` to disable the limit.

***

## #4910 Run parameters to skip the home folder symlinks

[#4910](https://github.com/epam/cloud-pipeline/issues/4910)

A run creates the `cloud-data`, `workdir` and code repository symlinks in the home folders of its owner and `root`. Set `CP_HOME_CLOUD_DATA_SYMLINK_DISABLED` or `CP_HOME_WORKDIR_SYMLINK_DISABLED` to `true` to skip one of them, or `CP_HOME_SYMLINKS_DISABLED` to skip all three. A disabled symlink that already exists in the home folder is left as it is.

***

## Launch capabilities: restrict a capability to certain users or roles

[#4955](https://github.com/epam/cloud-pipeline/issues/4955)

A custom capability in the **`launch.capabilities`** preference can now be shown only to some users: add an optional `permissions` list to its entry, with `"principal": true` for a user name and `"principal": false` for a role or group name. A capability with no `permissions`, or an empty list, is still shown to everyone, as before. This restricts the **Run capabilities** field of the launch form only - a run started via `pipe` or the API is not checked against it.

```json
{
  "cap1": {
    "name": "Capability 1",
    "cloud": "AWS:1",
    "permissions": [
      { "name": "ROLE_ADMIN", "principal": false },
      { "name": "USER1", "principal": true }
    ]
  },
  "cap2": {
    "name": "Capability 2",
    "cloud": "AWS:1"
  }
}
```

Here `cap1` is shown only to the members of `ROLE_ADMIN` and to `USER1`, while `cap2` stays visible to everyone.
See details in [10.9. Run capabilities](../../manual/10_Manage_Tools/10.9._Run_capabilities.md#custom-capabilities).

***

## Fallback instance types for a future-dated capacity reservation

A future-dated reservation's request can now also carry `fallbackCandidates` - other instance types the platform tries, biggest first, once the main instance type's own window is exhausted everywhere. Duplicates are merged away rather than rejected, and the list is sorted once, at creation, by GPU count, then vCPU count, then memory, all descending. All of them are approved together, once, at creation, so a candidate switch never asks an administrator again. See [Pools backed by a capacity reservation](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pools-backed-by-a-capacity-reservation).

How many fallback candidates one request may carry is bounded by the `cluster.capacity.reservation.fallback.candidates.max.count` preference - **5** by default, `-1` to disable the limit.

A fallback candidate whose instance type has no price catalogue entry in the pool's region is now rejected at creation, rather than silently accepted and sorted last among the candidates.

***

## Launch form: run on any active node pool

[#4960](https://github.com/epam/cloud-pipeline/issues/4960)

The **Node type** list of the launch form offers every active node pool of the region. A run launched on a pool gets the `CP_CAP_POOL_ID` parameter. See [6. Manage Pipeline](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#configuration).

***

## A node pool's own run parameters for a run bound to it

A shareable node pool's `launchConfig` may carry `additionalParameters` - run parameters for a run that names that pool. Previously they were applied only to a run that picked the pool in the launch form and reserved CPU, GPU or RAM from it. A run that names the pool through the `CP_CAP_POOL_ID` parameter instead - from the CLI, from an API call, or from a pipeline's own `config.json` - now receives them as well.

They arrive as defaults on this path: a parameter the launch request already sets keeps the value the request gave it, and an entry with no value is skipped. One limit: a `CP_CAP_CUSTOM_*` flag applied this way does not pull in that custom capability's own declared parameters, as capabilities are expanded before the pool is consulted - the capability's commands still run, and every other `CP_CAP_*` parameter is unaffected. See [Guaranteeing a run's capacity](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#guaranteeing-a-runs-capacity).

***

## #4982 GitLab 19.6.2

[#4982](https://github.com/epam/cloud-pipeline/issues/4982)

The `cp-git` image for GitLab 19 now runs GitLab CE **19.6.2** instead of **19.5.3**. An existing deployment on GitLab 19.5 moves to it by a manual procedure - see [Upgrade GitLab 19.5 to 19.6](../../installation/gitlab/upgrade_gitlab_19.5_to_19.6.md).

***

## Notable Bug fixes

### #4552 A run resumed on another instance type is billed at the old price

[#4552](https://github.com/epam/cloud-pipeline/issues/4552)

Previously, when a paused run was resumed on another instance type, the billing kept the price of the first instance type for the whole run.
Now, each status change of a run keeps the price of the run at that time, and the time after the resume is billed at the price of the new instance type.

### Data storage: "Select page" is enabled when no item on the page can be selected

[#4846](https://github.com/epam/cloud-pipeline/issues/4846)

Previously, the **Select page** control of a data storage was enabled whenever the current page listed any item, even when none of those items had a checkbox - e.g. a page of folders in a storage the user may only read, or a sensitive storage with no download allowed. Clicking the control selected nothing, with no message.
Now, **Select page** is disabled unless the page holds an item that can be selected and is not selected yet.
See details in [8. Manage Data Storage](../../manual/08_Manage_Data_Storage/8._Manage_Data_Storage.md#select-page).

### Unavailable cluster nodes are not detected

[#4647](https://github.com/epam/cloud-pipeline/issues/4647)

Previously, the platform checked only the first Kubernetes condition of a node to find out whether the node is unavailable. On clusters with `Flannel`, the first condition is `NetworkUnavailable`, which does not change when a node stops reporting its status. So such nodes were never detected as unavailable: their runs did not get the `NODE_UNAVAILABLE` tag, and the nodes were not terminated after the grace period.
Now, a node is unavailable when its `Ready` condition is `Unknown`, and the grace period (**`cluster.node.unavailable.grace.period.minutes`**) is counted from the moment Kubernetes marked the node unavailable.
Also, a free node is reused for a new run only if its `Ready` condition is `True`. Before, a node that was not ready, or not reachable at all, could be reused, and the new run could get stuck on it.
Please note: after the update, nodes that have already been unavailable for longer than the grace period are terminated during the first autoscaler cycle, and their runs fail.

### #4871 An unreadable web session fails the request

[#4871](https://github.com/epam/cloud-pipeline/issues/4871)

Previously, a web session written by an earlier build of the API could become unreadable after an upgrade, and the user got a server error on the next request.
Now, such a session is discarded, and the user is signed in again.

### #4939 The disk buffer of a storage mount keeps the whole file in memory

[#4939](https://github.com/epam/cloud-pipeline/issues/4939)

Previously, the parallel download into the disk buffer of a storage mount (the `read-disk-buffer-path` option of `pipe-fuse`) kept the whole file in memory. A mount that was killed during a download left a part of the file as its buffer, and the next mount with the same buffer path served that part as the whole file, until the buffer expired (`read-disk-buffer-ttl`).
Now, each range is written straight to a partial file next to the buffer, and the partial file becomes the buffer only once the whole file is there. When a range fails, the other ranges of the file stop too, and the read fails.

### `pipe` CLI for macOS ARM needs Rosetta

[#4953](https://github.com/epam/cloud-pipeline/issues/4953)

Previously, the `pipe` CLI distribution for Mac devices with ARM-based chips (Apple Silicon, the **MacOS-ARM** installation option, `pipe-osx-arm.tar.gz`) was built for Intel (`x86_64`) processors, both `pipe` and the bundled `pipe-fuse`. So it could run only through Rosetta.
Now, it is a native `arm64` build, and it runs without Rosetta.

### #4954 The notifier ignores `PSG_USER` and `PSG_PASS`

[#4954](https://github.com/epam/cloud-pipeline/issues/4954)

Previously, `cp-notifier` always connected to the database as `pipeline` / `pipeline`, whatever `PSG_USER` and `PSG_PASS` were set to. On a deployment with another database user, no notifications were sent.
Now, the notifier uses `PSG_USER` and `PSG_PASS`, like the API.

### A capacity block reservation request could carry an availability zone that was never used

[#4590](https://github.com/epam/cloud-pipeline/issues/4590)

`capacityReservationRequest.availabilityZone` has been removed from the request that creates a pool backed by a capacity block. The zone was copied onto the reservation at creation time, but the purchase call to the cloud provider never sent it - it is fixed by the chosen offering alone - and the reservation's own zone was always overwritten by what the provider reported once the block was actually bought. The submitted value was therefore never the one that ended up in use.

### A capacity block reservation's requested window was never checked against the offering it named

[#4590](https://github.com/epam/cloud-pipeline/issues/4590)

Creating a pool backed by a capacity block carried the offering's id, start date, end date and commitment duration as separate fields, and nothing checked that they actually described the same offering - they were not even required. Since the purchase itself asks the provider for nothing but the offering id, a request naming a real offering together with fabricated dates would be approved (or denied, or auto-approved) based on a window that had nothing to do with what was actually bought.

Requesting a capacity block now requires `requestedStartDate`, `requestedEndDate` and `commitmentDuration`, and the platform re-searches the provider for offerings of the pool's own instance type and count over that window before the request is accepted, loading the named offering from the answer. The request is rejected if that offering does not come back at all; if it does, its own start date, end date and duration overwrite whatever was submitted, the same correction already made once a block is actually bought.

### GitLab's SMTP was enabled by the platform's own notification config

[#4977](https://github.com/epam/cloud-pipeline/issues/4977)

GitLab turned on its own e-mail notifications (`smtp_enable`) whenever the platform's notification SMTP settings (`CP_NOTIFIER_SMTP_FROM`, `CP_NOTIFIER_SMTP_SERVER_HOST`, `CP_NOTIFIER_SMTP_SERVER_PORT`) were configured, even on deployments that only wanted Cloud Pipeline's own e-mails.

GitLab now has its own set of SMTP parameters - `CP_GITLAB_SMTP_SERVER_HOST`, `CP_GITLAB_SMTP_SERVER_PORT`, `CP_GITLAB_SMTP_FROM`, `CP_GITLAB_SMTP_USER`, `CP_GITLAB_SMTP_PASS`, `CP_GITLAB_SMTP_START_TLS` - and enables its SMTP only when those are set, independently of the platform's notification config.

### A capacity block offering search failed whenever one fallback instance type had no capacity blocks at all

[#4933](https://github.com/epam/cloud-pipeline/issues/4933)

A capacity block offering search carrying several candidate instance types failed outright as soon as AWS reported that one of them - typically a fallback type rather than the primary one - is not sold as a capacity block at all, instead of still answering with the offerings of the other candidates.

Such a candidate now contributes no offerings to the merged result, rather than failing the whole search. Any other AWS failure on a candidate still fails the whole search, as before.

