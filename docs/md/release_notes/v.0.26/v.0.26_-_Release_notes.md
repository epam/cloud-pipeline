# Cloud Pipeline v.0.26 - Release notes

- [Fallback node types are not offered for a node pool](#fallback-node-types-are-not-offered-for-a-node-pool)

***

- [ML Block mode for a hot node pool](#ml-block-mode-for-a-hot-node-pool)
- [Hot node pool form: calendar limits, a minimum node count and the ML Block duration rule](#hot-node-pool-form-calendar-limits-a-minimum-node-count-and-the-ml-block-duration-rule)
- [Capacity reservation policies may also apply to an administrator's own request](#capacity-reservation-policies-may-also-apply-to-an-administrators-own-request)
- [VS Code extension: updates and version](#vs-code-extension-updates-and-version)
- [Remove a file from the upload pop-up](#remove-a-file-from-the-upload-pop-up)
- [Node pools are shared by permission, and configured by JSON](#node-pools-are-shared-by-permission-and-configured-by-json)
- [Notable Bug fixes](#notable-bug-fixes)
    - [#5025 A node pool's permission mask was always "all permissions"](#5025-a-node-pools-permission-mask-was-always-all-permissions)
    - [SSH to a run accepts a key from a group-writable home folder](#ssh-to-a-run-accepts-a-key-from-a-group-writable-home-folder)
    - [A committed image keeps the VS Code extension key of the run owner](#a-committed-image-keeps-the-vs-code-extension-key-of-the-run-owner)
    - [Searching capacity block offerings in a region that does not support them failed the whole search](#searching-capacity-block-offerings-in-a-region-that-does-not-support-them-failed-the-whole-search)
    - [#5039 Search: a run that cannot be indexed stops the indexing of all the new runs](#5039-search-a-run-that-cannot-be-indexed-stops-the-indexing-of-all-the-new-runs)
    - [#5049 Search: the index preferences have no defaults, and the Azure blob files are not found](#5049-search-the-index-preferences-have-no-defaults-and-the-azure-blob-files-are-not-found)

***

## ML Block mode for a hot node pool

Creating a hot node pool now offers a third **Mode**, **ML Block**, beside **Default** and **Future dated**: a pool backed by an AWS Capacity Block for ML, bought whole for a fixed window AWS currently has for sale, rather than searched for over a date range the way a **Future dated** reservation is.

In this mode, the **Search from** field (with a 1-day minimum **Duration (days)**, rather than 14 - a capacity-block search needs no **Search until**, since an end to the window finds nothing extra) is joined by a **Search in region** field and one or more candidate instance types, each with a nodes count - the region moves into this section because it is itself a search criterion. As the candidates, the window, the duration or the region change, the platform searches AWS for offerings matching each candidate and shows them as cards, each listing the offering's availability zone, instance type, window and up-front price, in that order - or **No offerings** once a search has settled and found none. Each offering is its own card to pick, whether a row shows one or several. Picking one is what fills the pool's **Region**, **Price type**, **Instance type** and **Nodes count** - none of the four has anything of its own to show before then - and **CREATE** is refused until one is picked. Changing **Search in region** clears the candidates, the search results and the pick.

An offering's window, and a purchased block's own granted window, are now shown converted to the viewer's own local time - an earlier release rendered the backend's UTC wall-clock values as if they were already local, understating a window's start and end by the viewer's own offset from UTC.

Picking a day for **Search from** - in either a **Future dated** or an **ML Block** reservation - or for **Search until**, in a **Future dated** one, now sends that day's true start and end instant, computed in the viewer's own zone, rather than the day's wall-clock boundary sent as if the viewer were already in UTC; a viewer elsewhere could otherwise search, or request, a window off by their own offset from the day they actually picked.

The up-front fee is non-refundable, and a purchased block cannot be cancelled - it simply ends at its fixed time. See [ML Block node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#ml-block-node-pools).

## Hot node pool form: calendar limits, a minimum node count and the ML Block duration rule

For a **Future dated** or an **ML Block** pool, the **Search from** calendar (and, for **Future dated**, **Search until** too) now disables any day the platform would reject anyway, rather than only rejecting it after it is picked: outside the 6-to-121-day lead time for **Future dated**, or more than 8 weeks ahead for **ML Block**; before **Search from**, or less than **Duration (days)** after it, for **Future dated**'s **Search until**. A day typed in rather than picked is checked the same way - an **ML Block Search from** more than 8 weeks ahead is now refused with its own error, `Search from date should be within 8 weeks from now`, rather than only failing once offerings are searched for it.

A **Future dated** pool's **Nodes count** must also reserve at least 32 vCPU in total once an instance type is chosen - 16 nodes of a 2-vCPU type, 1 of anything with 32 vCPU or more. The field is disabled until a type is picked, and every type change then sets it to that type's own minimum, so it never keeps a count worked out for the previous type. A count left below the floor is refused on **CREATE** with the shortfall named under the field.

An **ML Block** pool's **Duration (days)** must now be 1 to 14 days, or a 7-day step up to 182 - the steps AWS itself sells a Capacity Block in. An invalid value is refused with an error offering up to two one-click fixes, the nearest valid value below and above what was typed.

An **ML Block** candidate row's **Node count** now stops at 64, the most AWS sells in one Capacity Block. "**+ Add instance type**" now stops at the `cluster.capacity.block.offering.candidates.max.count` limit (`5` for users who are not administrators, who cannot read that preference). The instance type list now offers only the types you are allowed to launch. Before this change, each of these cases was refused only after the search, or only on **CREATE**.

A **new** **ML Block** pool's **Configuration** section no longer shows **Region**, **Price type**, **Instance type** or **Nodes count** at all: the chosen offering is already their only source, so showing the four again invited them to disagree with it. Reopening an **existing** **ML Block** pool, which has no offering card of its own, still shows all four there, read-only.

See [Future dated node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#future-dated-node-pools) and [ML Block node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#ml-block-node-pools).

## Capacity reservation policies may also apply to an administrator's own request

Previously, a capacity reservation request an administrator made was always auto-approved, never put to the **`cluster.capacity.reservation.policies`** system preference the way any other requester's is.

Now the new **`cluster.capacity.reservation.policies.admin.autoapprove`** system preference, off by default, puts an administrator's own request through the same policies too - a defense against an administrator approving a reservation by mistake. Set it to `true` to go back to always auto-approving an administrator's request without consulting the policies.
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pools-backed-by-a-capacity-reservation).

## VS Code extension: updates and version

The Cloud Pipeline Remote extension checks every 10 minutes whether the platform has another build of it. If so, it offers to download and install it from the platform, and then to reload the window. It offers an update once per window.  
In the current version, this works for the extension downloaded from the platform: the platform reports the commit each build of the extension is made of in the `components` of `GET /app/info`, and the extension gets the address to download its update from.  
The platform serves the extension under two names: with the platform version, e.g. `/pipeline/cloud-pipeline-remote.0.26.0.1111.<commit>.vsix`, and as `/pipeline/cloud-pipeline-remote.vsix`, a link to the same file. The versioned name tells which build a download is; the extension updates itself from the name without the version.  
`GET /app/info` reports both addresses, as `vscodeExtensionUrlFull` and `vscodeExtensionUrlShort`. The install instructions of the **`ui.vscode.extension.install.template`** preference, shown in **Settings** → **CLI** → **VSCode extension**, can link to them with the `{vscode.extension.url.full}` and `{vscode.extension.url.short}` placeholders, e.g. `[Download this build]({vscode.extension.url.full})`. Without an extension in the API, they are replaced with nothing.  
The update is downloaded with no sign-in, so its file must be in the **`api.security.public.urls`** of the API. `/cloud-pipeline-remote*.vsix`, covering both names, is there by default. A deployment with a branded extension (`VSC_EXTENSION_NAME` is set) serves it as `/<brand>-remote.<version>.vsix` and `/<brand>-remote.vsix` - the brand in lower case, with `-` in place of spaces and other symbols, e.g. `/my-brand-remote.vsix` for `My Brand` - and has to add `/<brand>-remote*.vsix` to the list itself, via `CP_API_SECURITY_PUBLIC_URLS`. Otherwise the update offer fails to download.  
The new command **Cloud Pipeline: Check for Updates** checks the platform at once and says what it found: an update to install, that the extension is up to date, or why it cannot check. It offers an update even after the user picked **Later**. **Cloud Pipeline: Show Version** shows the version of the extension: the platform version and the commit.  
For a branded extension, both commands carry the brand in place of "Cloud Pipeline", e.g. `<brand>: Check for Updates`.  
For more details see [here](../../manual/15_Interactive_services/15.5._VSCode_interactions.md#updates).

## Remove a file from the upload pop-up

The pop-up that opens when you upload an archive now has a cross on each file row, to drop that file from the upload. So a batch with more archives than your archive-task allowance can be cut down without picking the files again.  
For more details see [here](../../manual/08_Manage_Data_Storage/8.2._Upload_Download_data.md#upload-data).

***

## Fallback node types are not offered for a node pool

[#5024](https://github.com/epam/cloud-pipeline/issues/5024)

Picking a node pool on the **Launch** page now hides the **Fallback node types** control, since a run on a pool takes the pool's own instance type. The resume-run dialog of a run on a pool hides it too. See [Manage Pipeline](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#configuration).

***

## Node pools are shared by permission, and configured by JSON

The **HOT NODE POOLS** tab is now open to every user, holding the pools that user has been granted a permission on. A **READ** permission lists the pool and opens its settings read-only; a **WRITE** permission lists it as well and allows the same editing an administrator, a **ROLE_RUN_ADMIN** or the pool's own user has. Removing a pool is still for those three alone. An administrator, or the user a pool belongs to, grants the permissions on a new **Permissions** tab of any existing pool's form, whatever that pool's mode and type; nobody else sees the tab, since nobody else may change a pool's grants. Who may *run* on a pool is unchanged - that stays the pool's own **Filters**. See [Pool permissions](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pool-permissions).

The pool form's plain **AMI** text field is replaced by **AMI Configuration**, and a **Launch configuration** field is added beside it. Both take a JSON object, so the whole of a pool's `amiConfiguration` and `launchConfig` can be set from the GUI instead of only the image name. Each now has its own tab of the pop-up, rather than sitting in its body: the tabs are **Info**, **AMI Configuration**, **Launch configuration** and, for an existing pool, **Permissions**, and the tab bar stays in place while the tab's own content scrolls. The form checks that the text is a valid JSON object, and offers each field only where the API would keep what it holds - the **Launch configuration** tab for a **Shareable node** pool alone, and **AMI Configuration** for any pool that is not backed by a capacity reservation. The two also differ in what the API does with an unknown key: `launchConfig` fails the request, `amiConfiguration` drops the key silently. Either field is five lines high while it is empty, and opens as tall as the configuration it holds, so an existing pool's JSON is read without scrolling inside the field. See [Pool creation](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pool-creation).

A pool's **Pool type** is editable once the pool exists, and **Launch configuration** is shown for a **Shareable node** pool rather than shown disabled for the rest. Switching the type away from **Shareable node** drops the launch configuration the pool stored; switching back puts the one the pool was opened with into the field again, and saving a shareable pool with that field empty gives it the platform's default configuration rather than none. A **CREATE** or **SAVE** the platform refuses no longer closes the form either: the reason is reported at the foot of its **Schedule** section as well as in the usual notification, and everything entered stays there to be corrected. See [Edit existing pool](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#edit-existing-pool).

***

## Notable Bug fixes

### #5025 A node pool's permission mask was always "all permissions"

[#5025](https://github.com/epam/cloud-pipeline/issues/5025)

Previously, `GET /cluster/pool`, `GET /cluster/pool/{id}` and `POST /cluster/pool/filter` returned every node pool with the "all permissions" mask, whoever asked for it, and so did an update of a pool: none of them computed the caller's own permissions. A pool was already a permission-managed object - read, write and owner could be granted on it - but its mask reported nothing of that.
Now, those four report the permissions their caller actually holds on each pool. **ROLE_ADMIN** and **ROLE_RUN_ADMIN** hold every permission on every pool, **ROLE_CLUSTER_READER** holds read on every pool, a pool's owner holds every permission on that pool, and anybody else holds what has been granted on the pool itself.
Reading a pool's grant list back also works now. `GET /permissions?aclClass=NODE_POOL` used to fail with a server error for every caller, the administrator included, because the pool manager declared the operation unsupported - so a pool could be shared but the sharing could never be reviewed. It now answers, to whoever may read that pool, as it does for any other platform object.

Please note, the roles scoped to every pool also reach what reading or writing a pool allows elsewhere: a **ROLE_RUN_ADMIN** may now manage a pool's permissions, change its owner and edit a pool's metadata, as it could already edit and remove the pool itself, and both **ROLE_RUN_ADMIN** and **ROLE_CLUSTER_READER** may now read a pool's metadata, its grant list and the capacity reservation that backs it.
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#node-pools-management).

### SSH to a run accepts a key from a group-writable home folder

A run with SSH keeps an `authorized_keys` file for the run owner out of the home folder, in `/var/run/cp_auth_keys/<owner>/`, for the Cloud Pipeline Remote extension for VS Code and Cursor. Previously, the command that serves this file to `sshd` also served `~/.ssh/authorized_keys` of the user, and so `sshd` did not check the owner and the permissions of that file, as it does for its own `~/.ssh/authorized_keys`. On a shared home folder that a group can write to, e.g. on NFS, another member of the group could add a key there, and log in to the run as that user.
Now, the command serves only the file in `/var/run/cp_auth_keys`. `sshd` reads `~/.ssh/authorized_keys` itself, with its checks.

### A committed image keeps the VS Code extension key of the run owner

Previously, a run committed to an image kept `/var/run/cp_auth_keys`, with the key the Cloud Pipeline Remote extension authorized for the run owner. That user could then log in, with that key, to the runs of other users started from the image.
Now, the commit removes `/var/run/cp_auth_keys`, as it does `/root/.ssh`. When a run starts from an image committed before this change, it removes the keys of all users except the run owner from that folder.

### Searching capacity block offerings in a region that does not support them failed the whole search

Previously, `POST /cluster/capacity-reservation/offerings` failed outright when searched against a region AWS has not rolled Capacity Blocks for ML out to yet - the same way it still fails on any other unexpected AWS error - rather than answering that the candidate has no offerings, the way a candidate instance type AWS does not sell as a capacity block at all already does.
Now, that region-level refusal is treated the same as the instance-type one: the candidate contributes no offerings instead of failing the whole search.
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#browsing-capacity-block-offerings).

### #5039 Search: a run that cannot be indexed stops the indexing of all the new runs

[#5039](https://github.com/epam/cloud-pipeline/issues/5039)

The search service (`cp-search`) indexes an entity after each change of it, e.g. a new line in a run's log. Each cycle, it takes up to 1000 pending changes of a type (`CP_SEARCH_CHUNK_SIZE`), builds a document for each entity they belong to, and sends the documents to the search Elasticsearch (`cp-search-elk`). The changes of an entity are removed once its document is stored.  
Previously, a document that could not be stored kept its changes, and the service took them again at each cycle. An entity can have thousands of changes, so they could fill the whole cycle: then no other entity of that type was indexed again. This happened with runs whose logs have very long lines. A run document holds the last 1000 lines of the log, so it could take hundreds of MB. That is more than Elasticsearch accepts in one request (100 MB by default), so the request failed with "Broken pipe" at each cycle, and no new run appeared in the search. The log still said "Successfully finished RUN synchronization".  
Now:

- the service takes the oldest changes first
- a request to Elasticsearch holds at most 10 MB of documents (`CP_SEARCH_BULK_REQUEST_MAX_SIZE`, in bytes). A larger document is sent in a request of its own
- if a request fails in a way that a document can cause, e.g. "Broken pipe", while Elasticsearch is available, its documents are sent again one by one, to find the document that fails. If Elasticsearch is not available, the cycle stops, and no attempt is counted
- after 3 failed cycles in a row for an entity (`CP_SEARCH_ENTITY_MAX_FAILED_ATTEMPTS`), the service removes the pending changes of that entity, and logs an error with the type and ID of the entity. The entity is indexed again at its next change. A cycle counts as failed only if the documents of the entity fail by themselves: Elasticsearch rejects them as invalid (400) or too large (413), or Elasticsearch breaks the connection while the document is sent ("Broken pipe", "Connection reset", "Connection closed"). A failure of Elasticsearch itself - e.g. a full disk that blocks the writes (403), too many requests (429), an error 5xx or a timeout - is not counted, and the changes are kept. With `0`, the service keeps the changes and tries again at each cycle, as before. The service counts the cycles in memory, so a restart starts the count again
- a run document holds at most 2 MB of the run log (`CP_SEARCH_RUN_LOG_SIZE`, in bytes): the newest lines that fit, and the first line that does not fit is cut to the bytes left. It still holds at most the 1000 newest lines (`CP_SEARCH_RUN_LOG_LINES_SIZE`). So the search finds a run only by the text of these lines
- a cycle with documents that are not stored logs "Finished RUN synchronization with errors" and their number
- with OpenSearch (`CP_SEARCH_ELK_VERSION=V7`), a request that holds a document that is not stored no longer fails as a whole. As with Elasticsearch 6, each document of the request is stored or reported on its own, so the pending changes of the stored documents are removed, and only the other documents are tried again. The billing service (`cp-billing-srv`) on OpenSearch now logs each document that is not stored, instead of one "Partial error during index sync" for the whole request. Also, when the files of a data storage are indexed, a file that is not stored no longer stops the indexing of the whole storage, which kept its previous index. As with Elasticsearch 6, the new index replaces the previous one without that file, and the log says how many files are not stored. Likewise, the NFS observer removes its event files also when some of their files are not stored: those files are indexed again at their next change. And `POST /index/document` of the search service no longer fails if some of the documents are not stored

To set one of these values, add the environment variable to the search service, e.g. to the `cp-config-global` ConfigMap, and restart the service.

### #5049 Search: the index preferences have no defaults, and the Azure blob files are not found

[#5049](https://github.com/epam/cloud-pipeline/issues/5049)

Previously, **`search.elastic.index.type.prefix`**, the indices of the search documents of each type, had no default value. The global search and the faceted search read their indices from it, so without it they failed with "Index filtering is not configured". The installer sets it, but it set the Azure blob files to `cp-az-file*`, while the search service (`cp-search`) writes them to `cp-az-blob-<storage id>`, so a search did not find the files of the Azure blob storages. The installer also set **`search.elastic.index.common.prefix`** to `cp-*`, which the search does not use, and which also matches the indices of other services, e.g. the billing.  
Now:

- **`search.elastic.index.type.prefix`** has a default that holds every document type, with the index names that the search service writes, e.g. `cp-pipeline-run`, `cp-s3-file*`, `cp-az-blob*`, `cp-folder`
- the installer sets the Azure blob files to `cp-az-blob*`, and no longer sets **`search.elastic.index.common.prefix`**

See details in [12.10. Manage system-level settings](../../manual/12_Manage_Settings/12.10._Manage_system-level_settings.md#search).

Please note: a default does not replace a value that is already set, and a value that is set replaces the whole default. On a deployment that the installer has set up, **`AZ_BLOB_FILE`** is `cp-az-file*`, so the files of the Azure blob storages are not found until it is fixed. Compare the value of **`search.elastic.index.type.prefix`** (**Settings** > **Preferences** > **Search**) with the default, and fix the names that differ, or set it to the default:

```json
{
    "PIPELINE_RUN": "cp-pipeline-run",
    "S3_FILE": "cp-s3-file*",
    "AZ_BLOB_FILE": "cp-az-blob*",
    "NFS_FILE": "cp-nfs-file*",
    "GS_FILE": "cp-gs-file*",
    "S3_STORAGE": "cp-s3-storage",
    "AZ_BLOB_STORAGE": "cp-az-storage",
    "NFS_STORAGE": "cp-nfs-storage",
    "GS_STORAGE": "cp-gs-storage",
    "TOOL": "cp-tool",
    "DOCKER_REGISTRY": "cp-docker-registry",
    "TOOL_GROUP": "cp-tool-group",
    "FOLDER": "cp-folder",
    "CONFIGURATION": "cp-run-configuration",
    "PIPELINE": "cp-pipeline",
    "ISSUE": "cp-issue",
    "METADATA_ENTITY": "cp-metadata-entity",
    "PIPELINE_CODE": "cp-pipeline-code*"
}
```

**`search.elastic.index.common.prefix`** can be deleted.
