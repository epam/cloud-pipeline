# Cloud Pipeline v.0.26 - Release notes

***

- [ML Block mode for a hot node pool](#ml-block-mode-for-a-hot-node-pool)
- [VS Code extension: updates and version](#vs-code-extension-updates-and-version)
- [Notable Bug fixes](#notable-bug-fixes)
    - [#5025 A node pool's permission mask was always "all permissions"](#5025-a-node-pools-permission-mask-was-always-all-permissions)
    - [SSH to a run accepts a key from a group-writable home folder](#ssh-to-a-run-accepts-a-key-from-a-group-writable-home-folder)
    - [A committed image keeps the VS Code extension key of the run owner](#a-committed-image-keeps-the-vs-code-extension-key-of-the-run-owner)

***

## ML Block mode for a hot node pool

Creating a hot node pool now offers a third **Mode**, **ML Block**, beside **Default** and **Future dated**: a pool backed by an AWS Capacity Block for ML, bought whole for a fixed window AWS currently has for sale, rather than searched for over a date range the way a **Future dated** reservation is.

In this mode, the **Search from** / **Search until** / **Duration (days)** fields (the last with a 1-day minimum, rather than 14, and **Search until** optional, unlike a **Future dated** reservation's) are joined by a **Search in region** field and one or more candidate instance types, each with a nodes count - the region moves into this section because it is itself a search criterion, and the pool's own **Region** field becomes read-only. As the candidates, the window, the duration or the region change, the platform searches AWS for offerings matching each candidate and shows them as cards, each listing the offering's availability zone, instance type, window and up-front price, in that order - or **No offerings** once a search has settled and found none. Each offering is its own card to pick, whether a row shows one or several. Picking one fills the pool's **Instance type** and **Nodes count** read-only from that exact offering, and **CREATE** is refused until one is picked. Changing **Search in region** clears the candidates, the search results and the pick.

An offering's window, and a purchased block's own granted window, are now shown converted to the viewer's own local time - an earlier release rendered the backend's UTC wall-clock values as if they were already local, understating a window's start and end by the viewer's own offset from UTC.

Picking a day for **Search from** / **Search until** - in either a **Future dated** or an **ML Block** reservation - now sends that day's true start and end instant, computed in the viewer's own zone, rather than the day's wall-clock boundary sent as if the viewer were already in UTC; a viewer elsewhere could otherwise search, or request, a window off by their own offset from the day they actually picked.

The up-front fee is non-refundable, and a purchased block cannot be cancelled - it simply ends at its fixed time. See [ML Block node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#ml-block-node-pools).

## VS Code extension: updates and version

The Cloud Pipeline Remote extension checks every 10 minutes whether the platform has another build of it. If so, it offers to download and install it from the platform, and then to reload the window. It offers an update once per window.  
In the current version, this works for the extension downloaded from the platform: the platform reports the commit each build of the extension is made of in the `components` of `GET /app/info`, and the extension gets the address to download its update from.  
The update is downloaded with no sign-in, so its file must be in the **`api.security.public.urls`** of the API. `/cloud-pipeline-remote.vsix` is there by default. A deployment with a branded extension (`VSC_EXTENSION_NAME` is set) serves it as `/<brand>-remote.vsix` - the brand in lower case, with `-` in place of spaces and other symbols, e.g. `/my-brand-remote.vsix` for `My Brand` - and has to add that path to the list itself, via `CP_API_SECURITY_PUBLIC_URLS`. Otherwise the update offer fails to download.  
The new command **Cloud Pipeline: Check for Updates** checks the platform at once and says what it found: an update to install, that the extension is up to date, or why it cannot check. It offers an update even after the user picked **Later**. **Cloud Pipeline: Show Version** shows the version of the extension: the platform version and the commit.  
For a branded extension, both commands carry the brand in place of "Cloud Pipeline", e.g. `<brand>: Check for Updates`.  
For more details see [here](../../manual/15_Interactive_services/15.5._VSCode_interactions.md#updates).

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
