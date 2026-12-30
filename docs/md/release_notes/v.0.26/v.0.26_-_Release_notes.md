# Cloud Pipeline v.0.26 - Release notes

- [#5166 Placing a run by its own node selector is a privilege](#5166-placing-a-run-by-its-own-node-selector-is-a-privilege)
- [#5171 Favourite storage folders](#5171-favourite-storage-folders)
- [Fallback node types are not offered for a node pool](#fallback-node-types-are-not-offered-for-a-node-pool)
- [A node pool sets the launch parameters it needs](#a-node-pool-sets-the-launch-parameters-it-needs)

***

- [ML Block mode for a hot node pool](#ml-block-mode-for-a-hot-node-pool)
- [Hot node pool form: calendar limits, a minimum node count and the ML Block duration rule](#hot-node-pool-form-calendar-limits-a-minimum-node-count-and-the-ml-block-duration-rule)
- [Capacity reservation policies may also apply to an administrator's own request](#capacity-reservation-policies-may-also-apply-to-an-administrators-own-request)
- [VS Code extension: updates and version](#vs-code-extension-updates-and-version)
- [Remove a file from the upload pop-up](#remove-a-file-from-the-upload-pop-up)
- [Packer node images: the instance type of the build](#packer-node-images-the-instance-type-of-the-build)
- [Service endpoints accept the `Authorization: Bearer` header](#service-endpoints-accept-the-authorization-bearer-header)
- [#4906 Kubelet metrics collector in place of heapster](#4906-kubelet-metrics-collector-in-place-of-heapster)
- [#4997 One Kubernetes client version across the platform](#4997-one-kubernetes-client-version-across-the-platform)
- [#5006 The NAT gateway restarts the DNS deployment by its configured name](#5006-the-nat-gateway-restarts-the-dns-deployment-by-its-configured-name)
- [Binding a run to a node pool from the CLI, and unique node pool names](#binding-a-run-to-a-node-pool-from-the-cli-and-unique-node-pool-names)
- [Node pools are shared by permission, and configured by JSON](#node-pools-are-shared-by-permission-and-configured-by-json)
- [#5202 A shareable node pool can't be autoscaled](#5202-a-shareable-node-pool-cant-be-autoscaled)
- [Tool version deletion: the tag only or the whole image](#tool-version-deletion-the-tag-only-or-the-whole-image)
- [#5001 A node bootstrap template that joins a 1.37 cluster](#5001-a-node-bootstrap-template-that-joins-a-137-cluster)
- [#4999 Kubelet log collection on Kubernetes 1.37+](#4999-kubelet-log-collection-on-kubernetes-137)
- [#5011 The leader elector on Rocky Linux 9, reaching the Deployment API of Kubernetes 1.37](#5011-the-leader-elector-on-rocky-linux-9-reaching-the-deployment-api-of-kubernetes-137)
- [#5010 The run policy manager: Python 3.12 and a current Kubernetes client](#5010-the-run-policy-manager-python-312-and-a-current-kubernetes-client)
- [#5009 The deployment autoscaler on Kubernetes 1.37](#5009-the-deployment-autoscaler-on-kubernetes-137)
- [#5143 Apptainer run capability](#5143-apptainer-run-capability)
- [#5158 ROLE_LIBRARY_ADMIN: an administrator of the whole Library](#5158-role_library_admin-an-administrator-of-the-whole-library)
- [#5216 AL2023 nodes: the kernel preemption mode](#5216-al2023-nodes-the-kernel-preemption-mode)
- [#5217 Packer node images: the kernel version](#5217-packer-node-images-the-kernel-version)
- [Notable Bug fixes](#notable-bug-fixes)
    - [#5025 A node pool's permission mask was always "all permissions"](#5025-a-node-pools-permission-mask-was-always-all-permissions)
    - [SSH to a run accepts a key from a group-writable home folder](#ssh-to-a-run-accepts-a-key-from-a-group-writable-home-folder)
    - [A committed image keeps the VS Code extension key of the run owner](#a-committed-image-keeps-the-vs-code-extension-key-of-the-run-owner)
    - [Searching capacity block offerings in a region that does not support them failed the whole search](#searching-capacity-block-offerings-in-a-region-that-does-not-support-them-failed-the-whole-search)
    - [#5039 Search: a run that cannot be indexed stops the indexing of all the new runs](#5039-search-a-run-that-cannot-be-indexed-stops-the-indexing-of-all-the-new-runs)
    - [#5049 Search: the index preferences have no defaults, and the Azure blob files are not found](#5049-search-the-index-preferences-have-no-defaults-and-the-azure-blob-files-are-not-found)
    - [Packer GPU node images for Amazon Linux 2023: the 610 and later Nvidia drivers fail to install](#packer-gpu-node-images-for-amazon-linux-2023-the-610-and-later-nvidia-drivers-fail-to-install)
    - [#5067 Search: an entity that fails to load, e.g. a tool whose owner was deleted, is never indexed](#5067-search-an-entity-that-fails-to-load-eg-a-tool-whose-owner-was-deleted-is-never-indexed)
    - [#5054 Disk autoscaling could never attach a disk by node name for a shareable node pool](#5054-disk-autoscaling-could-never-attach-a-disk-by-node-name-for-a-shareable-node-pool)
    - [#5098 A node pool shared by permission could not be saved at all if it had a schedule](#5098-a-node-pool-shared-by-permission-could-not-be-saved-at-all-if-it-had-a-schedule)
    - [#5017 An empty kube node token stopped every node launch, on every cloud](#5017-an-empty-kube-node-token-stopped-every-node-launch-on-every-cloud)
    - [#5121 A run bound to a node pool waited for a pool node that was already free](#5121-a-run-bound-to-a-node-pool-waited-for-a-pool-node-that-was-already-free)
    - [#5117 A run on a node pool backed by a capacity reservation could be paused, and then never resumed](#5117-a-run-on-a-node-pool-backed-by-a-capacity-reservation-could-be-paused-and-then-never-resumed)
    - [#4591 A run on a shareable node pool requested 1 byte of RAM unless its RAM request was changed](#4591-a-run-on-a-shareable-node-pool-requested-1-byte-of-ram-unless-its-ram-request-was-changed)
    - [#5127 A run that never asked to share a node could be given a shareable pool's node, whole](#5127-a-run-that-never-asked-to-share-a-node-could-be-given-a-shareable-pools-node-whole)
    - [#5153 Pools usage counted no runs on a shareable node pool](#5153-pools-usage-counted-no-runs-on-a-shareable-node-pool)
    - [#5132 A cluster run could be committed, and a committed image kept the Grid Engine of its run](#5132-a-cluster-run-could-be-committed-and-a-committed-image-kept-the-grid-engine-of-its-run)
    - [#5137 A shareable node pool's Filters restricted no run](#5137-a-shareable-node-pools-filters-restricted-no-run)
    - [#5134 A shareable node pool's node was scaled down while its runs were still using it, and the pool reported no usage](#5134-a-shareable-node-pools-node-was-scaled-down-while-its-runs-were-still-using-it-and-the-pool-reported-no-usage)

***

## ML Block mode for a hot node pool

Creating a hot node pool now offers a third **Mode**, **ML Block**, beside **Default** and **Future dated**: a pool backed by an AWS Capacity Block for ML, bought whole for a fixed window AWS currently has for sale, rather than searched for over a date range the way a **Future dated** reservation is.

In this mode, the **Search from** field (with a 1-day minimum **Duration (days)**, rather than 14 - a capacity-block search needs no **Search until**, since an end to the window finds nothing extra) is joined by a **Search in region** field and one or more candidate instance types, each with a nodes count - the region moves into this section because it is itself a search criterion. As the candidates, the window, the duration or the region change, the platform searches AWS for offerings matching each candidate and shows them as cards, each listing the offering's availability zone, instance type, window and up-front price, in that order - or **No offerings** once a search has settled and found none. Each offering is its own card to pick, whether a row shows one or several. Picking one is what fills the pool's **Region**, **Price type**, **Instance type** and **Nodes count** - none of the four has anything of its own to show before then - and **CREATE** is refused until one is picked. Changing **Search in region** clears the candidates, the search results and the pick.

An offering's window, and a purchased block's own granted window, are now shown converted to the viewer's own local time - an earlier release rendered the backend's UTC wall-clock values as if they were already local, understating a window's start and end by the viewer's own offset from UTC.

Picking a day for **Search from** - in either a **Future dated** or an **ML Block** reservation - or for **Search until**, in a **Future dated** one, now sends that day's true start and end instant, computed in the viewer's own zone, rather than the day's wall-clock boundary sent as if the viewer were already in UTC; a viewer elsewhere could otherwise search, or request, a window off by their own offset from the day they actually picked.

The up-front fee is non-refundable, and a purchased block cannot be cancelled - it simply ends at its fixed time. See [ML Block node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#ml-block-node-pools).

## Hot node pool form: calendar limits, a minimum node count and the ML Block duration rule

For **Future dated** and **ML Block** pools, the calendars now disable the days the platform would reject, and the form checks more limits before **CREATE**: at least 32 vCPU for a **Future dated** pool, and for an **ML Block** pool a valid **Duration (days)**, at most 64 nodes per candidate, a limited number of candidates (`cluster.capacity.block.offering.candidates.max.count`) and only the instance types you may launch. A new **ML Block** pool takes its **Region**, **Price type**, **Instance type** and **Nodes count** from the chosen offering only. See [Future dated node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#future-dated-node-pools) and [ML Block node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#ml-block-node-pools).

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

## Packer node images: the instance type of the build

The `deploy/infra/aws/packer/build.sh` wrapper now takes `--instance-type`, the type of the temporary instance that builds the node image, in place of the `instance_type` of `$TYPE/ami.pkrvars.hcl` (`m6i.large` for `cpu`, `g5.xlarge` for `gpu`). Use it where the zone of the subnet does not offer the default type, e.g. `--type gpu --instance-type g4dn.xlarge` in `us-west-1`, which has no `g5`: there the build failed with an `Unsupported` error. The option needs a single `--type`, `cpu` or `gpu`.  
For more details see `deploy/infra/aws/packer/README.md`.

## Service endpoints accept the `Authorization: Bearer` header

Previously, the edge took the access token for a run's service endpoint only from the `bearer` cookie or from a header named `bearer`. A request with the standard `Authorization: Bearer <token>` header was treated as having no token and redirected to the sign-in page. So MCP clients, SDKs and gateways (e.g. AWS Bedrock AgentCore Gateway), which send the token that way, could not call an endpoint.

Now the edge also takes the token from `Authorization: Bearer <token>`, after the `bearer` cookie and the `bearer` header, which work as before. The token is checked the same way as the others: an invalid token, or the token of a user the run is not shared with, gets `401`. No `bearer` cookie is set from the header, and the header is passed on to the service as it is.  
Also, in the maintenance mode, the edge no longer writes the token of an `Authorization: Bearer` header to its log.  
For more details see [15.1. Starting an Interactive application](../../manual/15_Interactive_services/15.1._Starting_an_Interactive_application.md#calling-a-service-from-a-script-or-an-api-client).

***

## #4906 Kubelet metrics collector in place of heapster

The monitoring data behind the node and run charts, the idle, network and overload run notifications, the free disk check before a commit or a pause, and the deployment autoscaler come from heapster **1.5.4**. heapster is retired, and it reads kubelet endpoints that current Kubernetes releases no longer serve.

In the current version, a new service, `cp-metrics-collector`, reads each kubelet's stats summary and cAdvisor metrics and writes documents of heapster's shape into the same `heapster-*` indices of `cp-heapster-elk`, so the platform reads them unchanged. Over 30 minutes side by side with heapster on a Kubernetes **1.15.4** deployment, the CPU, memory, network and disk averages that the platform's monitors, charts and autoscaler read agreed within 1% on the 5 nodes that ran the whole time. The collector's rates cover even 30-second steps: for the network series of 1 KB/s or more on those nodes, its averages match the traffic counters within 2%, where heapster's were off by up to 16%. A pod's memory is lower by its pause container's few hundred KB. The service's README lists where its documents still differ from heapster's. It works on Kubernetes **1.15** and on current releases (checked on **1.15.4** and **1.37.0**).

Before heapster is removed, the collector can run beside it under another index name, and its compare tool shows, per node and pod, how the two differ. `pipectl` does not install it yet: see [Replace heapster with cp-metrics-collector](../../operation/migrate_heapster_to_metrics_collector.md) for the steps, and `deploy/docker/cp-metrics-collector/README.md` for the service.

***

## #4997 One Kubernetes client version across the platform

[#4997](https://github.com/epam/cloud-pipeline/issues/4997)

The API, `monitoring-service` and `vm-monitor` talked to Kubernetes through two old versions of the fabric8 client, 3.0.3 and 4.6.1. In the current version all of them use **7.9.0**. The shared model no longer depends on fabric8 at all, so the billing, search, data transfer and data sharing services no longer carry it either.

The API now sends all its Kubernetes calls through that client, including the two it made by its own HTTP client before: the update of the NFS network policy (`networking.k8s.io/v1`) and the restart of a deployment (`apps/v1`). Both API versions are served by Kubernetes **1.15** and by current releases. As a result, the `kube.deployment.api.url.prefix` property of the API, set by the `CP_API_KUBE_DEPLOYMENT_API_URL_PREFIX` variable, is removed: a deployment is always restarted through `apps/v1`, which was the property's default.

***

## #5166 Placing a run by its own node selector is a privilege

[#5166](https://github.com/epam/cloud-pipeline/issues/5166)

A launch request may carry a `podAssignPolicy`, which places the run's pod by a node selector of its own and so
goes through none of the validation a run bound to a node pool with `CP_CAP_POOL_ID` passes - neither the pool's
instance type, region, disk and image checks, nor its **Filters**. Sending one now requires `ROLE_ADMIN` or the
`ROLE_ADVANCED_RUN_POLICY_MANAGER` role. Until now the privilege was needed only for a policy that both named a
selector other than `runid` **and** carried tolerations, so a policy on the `runid` selector was accepted from
anyone, whatever else it carried.

**Behaviour changes to expect on upgrade.** Each of these succeeds today and will start being refused:

- a user holding neither role sending a `podAssignPolicy` - directly, through a detached configuration, or
  stored in the `config.json` of a pipeline or the settings of a tool version
- a run carrying a toleration other than the two the platform adds itself
  (`node.kubernetes.io/unreachable` and `node.kubernetes.io/not-ready`) **alongside the platform's own `runid`
  selector**. Such a toleration was already refused alongside any other selector, a node pool's included, so a
  pool whose **Launch configuration** carries one is privileged to launch onto as it was before
- a request carrying both `CP_CAP_POOL_ID` and a `podAssignPolicy`, which until now was resolved silently: in
  favour of the pool for a shareable one, and in favour of the policy for every other pool type, which has no
  launch configuration to override it. This is refused for administrators too, as a malformed request, and so is
  a request whose policy comes with it while the pool is named by the configuration being launched. The reverse
  case, a request naming only a pool against a configuration that stores a policy, is still accepted
- an administrator launching on behalf of another user, unless that user also holds the privilege - the launch
  is validated in both identities
- a non-administrator setting, changing or removing the node selector **or the tolerations** in a shareable
  pool's **Launch configuration**; pool **WRITE** permission no longer carries either, since both decide where
  every run on the pool is placed. Pointing a pool's `pool_id` selector at another pool's ID is now refused
  outright, for administrators as well

Pinning a pool's selector, or giving it a toleration outside the platform's own two, remains possible for an
administrator, and makes launching onto that pool a privilege too, whatever the pool's own permissions grant. A
pool meant for ordinary users should be left on its default `pool_id` selector with no tolerations. See [Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#choosing-the-node-a-run-lands-on).

## #5171 Favourite storage folders

[#5171](https://github.com/epam/cloud-pipeline/issues/5171)

A star to the left of a storage path adds the folder, or at the root the storage itself, to the favourites. Favourites are listed first on the **All storages** page, which can also show only them, and in the Dashboard **Data** widget, where a favourite beyond the first page is no longer hidden. See [Manage Data Storage](../../manual/08_Manage_Data_Storage/8._Manage_Data_Storage.md#favourite-folders).

## #5006 The NAT gateway restarts the DNS deployment by its configured name

[#5006](https://github.com/epam/cloud-pipeline/issues/5006)

Making a NAT route resolvable ends with a restart of the cluster's DNS deployment, so that it picks up the new record. The API addressed that deployment as `kube-dns` — the name a `classic` deployment gets because the platform's own kubeadm configuration asks for it. An `aws-native` deployment, and any cluster left to kubeadm's own default, runs **CoreDNS** instead, whose deployment is named `coredns`: the restart failed with "not found", and the route never became `ACTIVE`.

In the current version the name comes from the new `nat.gateway.kube.dns.deployment.name` property of the API, set by the `CP_KUBE_DNS_DEPLOYMENT_NAME` variable the installer already resolves per deployment type, and `kube-dns` by default. The pods are still awaited by the `k8s-app=kube-dns` label, which CoreDNS keeps as well. An `aws-native` deployment resolves the name to `coredns`; a `classic` one resolves it to `kube-dns` unless `-env CP_KUBE_DNS_DEPLOYMENT_NAME=coredns` is passed at install time, which it now respects. The resolved name is kept in the installation config, so a re-install of the same deployment keeps it without the option being passed again.

The records themselves still go to the `cp-dnsmasq-hosts` ConfigMap, in the same format, and a CoreDNS deployment that reads that ConfigMap serves them through its `hosts` plugin — there the name is all a route needs to reach `ACTIVE`. Wiring that ConfigMap into CoreDNS is not part of an installation yet, and is tracked by [#5000](https://github.com/epam/cloud-pipeline/issues/5000).

***

## Fallback node types are not offered for a node pool

[#5024](https://github.com/epam/cloud-pipeline/issues/5024)

Picking a node pool on the **Launch** page now hides the **Fallback node types** control, since a run on a pool takes the pool's own instance type. The resume-run dialog of a run on a pool hides it too. See [Manage Pipeline](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#configuration).

## A node pool sets the launch parameters it needs

[#4591](https://github.com/epam/cloud-pipeline/issues/4591)

Picking a node pool on the **Launch** page now applies the pool's **Node type**, **Disk**, **Price type** and **Cloud Region**. If any of them differs from the form, a pop-up lists each change before it is applied. While the pool is selected, **Disk**, **Price type** and **Cloud Region** are read-only, and **Allow reschedule to different region in case of insufficient capacity** is turned off and read-only, since a pool lives in one region. A run on a pool always gets the pool's disk, so the launch pop-up no longer offers to enlarge it when the input data may not fit. See [Manage Pipeline](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#configuration).

***

## Binding a run to a node pool from the CLI, and unique node pool names

[#5109](https://github.com/epam/cloud-pipeline/issues/5109)

`pipe run` has two new, mutually exclusive options to bind a run to an explicit node pool: `--pool` (by name) or `--pool-id` (by ID). The pool supplies the instance type and the cloud region, so `-it` (`--instance-type`) and `-r` (`--region-id`) may be omitted - and must match the pool's own when given. This replaces the previous, preference-driven capacity block mechanism keyed by instance type (the `launch.reservation.parameters` system preference), which the CLI no longer reads. See [14.5. Manage pipeline executions via CLI](../../manual/14_CLI/14.5._Manage_pipeline_executions_via_CLI.md#launch-a-run-bound-to-a-node-pool).

A node pool's name is now unique. Upgrading to this version renames every duplicate but the first (by ID) of each name it finds, with a disambiguating suffix - a rename that is visible in the pool list, in notifications, and on the pool's own capacity reservation if it has one. See [Pool creation](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pool-creation).

***

## Node pools are shared by permission, and configured by JSON

The **HOT NODE POOLS** tab is now open to every user. A **READ** permission lists a pool read-only, and **WRITE** also allows editing it. Admins and pool owners manage the permissions on a new **Permissions** tab of the pool. See [Pool permissions](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pool-permissions).

A pool's **READ** permission now covers the pool's nodes as well - on the pool's own state, and on the **ALL NODES** tab of the **Cluster State** page. Previously a node could only be asked about through the job running on it, so a user granted a pool saw its nodes only while their own jobs held them, and saw an empty list for a pool sitting idle.

The grant stops at the node. A pool node running a job the user may not read is reported without that job: no run, and no pods on its **JOBS** tab, so the **Pipeline** column is empty - the jobs on a pool's nodes belong to whoever the pool's **Filters** admitted and keep their own permissions. Terminating a node is unchanged as well: it still needs an administrator, the **ROLE\_RUN\_ADMIN** role, or the permissions of the job on the node. A node also reports its pool as the new `poolId` field of the `/cluster/node/*` API methods, read from the `pool_id` label the pool sets on the node; it is `null` for a node that belongs to no pool.

The **AMI** field is replaced by the **AMI Configuration** JSON field, and a **Launch configuration** JSON field is added for a **Shareable node** pool. Each has its own tab, shown only to an administrator or a user with the **ROLE\_RUN\_ADMIN** role. See [Pool creation](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pool-creation).

**Pool type** can now be changed on an existing pool, and a refused **CREATE** or **SAVE** no longer closes the form. See [Edit existing pool](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#edit-existing-pool).

***

## #5202 A shareable node pool can't be autoscaled

[#5202](https://github.com/epam/cloud-pipeline/issues/5202)

A **Shareable node** pool now keeps a fixed nodes count. A pool can't be saved as both **Shareable node** and **Autoscaled** - on creation, on switching an autoscaled pool to **Shareable node**, or on setting **Autoscaled** for a shareable pool. Clearing **Autoscaled** in the same save is enough.

An existing shareable pool that was saved as autoscaled keeps its current nodes count: the autoscaler's resize of it is refused and logged, and the other pools are still resized. It can't be saved again until autoscaling is turned off.

See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#shareable-pool-runs-configuration).

***

## Tool version deletion: the tag only or the whole image

[#5038](https://github.com/epam/cloud-pipeline/issues/5038)

Several versions (tags) of a tool often point to the same image, e.g. `latest` and a version tag. Previously, the deletion of a version always deleted its image from the Docker registry. The registry then removed every other version that pointed to this image as well, but the GUI still listed such versions, and they could not be run.

In the current version, a version is deleted in one of two modes:

- **tag** - only the selected version is deleted. The image and the other versions that point to it are kept
- **digest** - the image is deleted, together with every version that points to it. These versions are now deleted from the tool as well, with their settings and scan results

When a version shares its image with other versions, the GUI confirmation dialog names them and lets you select **Delete tag only** (the default) or **Delete image**. The default version warning follows the selection: **Delete tag only** keeps a default version that points to the same image. A version that shares its image with no other version is deleted as before. For more details see [here](../../manual/10_Manage_Tools/10.4._Edit_a_Tool.md#versions-that-share-an-image).

The new `pipe delete-tool` command deletes a tool version from the CLI. It deletes only the tag by default, and the image with `--mode digest`. Also, `pipe view-tools` now shows the digest of a tool version. For more details see [here](../../manual/14_CLI/14.8._View_tools_definitions_via_CLI.md#delete-a-tool-version).

The `DELETE /tool/delete` API method has a new `mode` parameter: `TAG` or `DIGEST`. Without it, a version is deleted by `DIGEST`, as before.

***

## #5001 A node bootstrap template that joins a 1.37 cluster

[#5001](https://github.com/epam/cloud-pipeline/issues/5001)

A new node bootstrap template, `init_multicloud_v1.37.4.sh`, joins a Kubernetes **1.37.4** cluster on AWS, Azure or GCP: besides kubeadm, kubelet and kubectl 1.37.4, it installs cri-dockerd **0.4.11** and Docker **28.5.2** itself, and joins with `--cri-socket unix:///var/run/cri-dockerd.sock`, since 1.37 no longer talks to Docker through dockershim. The join verifies the cluster CA by its cert hash when the platform has one, and skips the verification otherwise, as the 1.15 templates always do. Name it as the `init_script` of an `amis[]` entry of the `cluster.networks.config` preference to use it. On a cgroup v1 host it starts the kubelet with `--fail-cgroupv1=false`, since the 1.37 kubelet refuses cgroup v1 by default.
The 1.15 templates are unchanged.
On such a node the kubelet logs to the systemd journal rather than to a file, and the CNI images are pulled from their registry rather than preloaded. See [#4999](#4999-kubelet-log-collection-on-kubernetes-137) for `cp-node-logger` picking up those journal logs.

The node Ready condition is now read by its `type` field on every cloud, rather than assumed to sit at a fixed position among a node's conditions: GCP (through `pipeline/autoscaling/kubeprovider.py`) and Azure read it this way now, matching how AWS already did.

***

## #4999 Kubelet log collection on Kubernetes 1.37+

[#4999](https://github.com/epam/cloud-pipeline/issues/4999)

On a Kubernetes 1.37+ node (see [#5001](#5001-a-node-bootstrap-template-that-joins-a-137-cluster)) kubelet logs to the systemd journal instead of a file, so `cp-node-logger` could not collect them. It now reads the journal with `journalctl` when `CP_LOGGER_LOG_PATH` is set to `journalctl`, instead of the default `kubelet.log` filename-based collection pre-1.26 nodes still use. The DaemonSet mounts `/var/log/journal` and `/run/log/journal` read-only and passes the node name through `NODE_NAME`.

***

## #5011 The leader elector on Rocky Linux 9, reaching the Deployment API of Kubernetes 1.37

[#5011](https://github.com/epam/cloud-pipeline/issues/5011)

`cp-leader-elector` is the sidecar of every API replica that elects the one replica running the scheduled tasks and the autoscaler. It wrote the election to two labels of the `cp-api-srv` deployment through `pykube` 0.15.0, whose `Deployment` is served by `extensions/v1beta1` — the group Kubernetes stopped serving Deployments from in 1.16. On a 1.37 cluster it could neither read nor write those labels, its endpoint on port 4040 answered 500, and `isMasterHost()` treats an unanswered endpoint as "no leader found, so this host is the leader": **every** API replica then ran every scheduled task and the autoscaler.

It now uses `pykube-ng` 23.6.0, whose `Deployment` is `apps/v1` — a group both 1.15 and 1.37 serve, so the elector works before and after a cluster upgrade. That client needs Python 3.8 or newer, so the image moved from CentOS 7 with Python 3.6 to **Rocky Linux 9 with Python 3.12**, and Flask went from 1.1.2 to 3.1.3 with it. Both pins match the ones the rest of the platform already uses, and the image unpacks the platform's own Python 3.12 distribution, as `cp-edge` and `cp-metrics-collector` do.

A leader label left without its election time label no longer stops the elector either. Reading the missing label raised a `TypeError` that the election round swallowed, so the recovery that takes the leadership over never ran, and the elector retried the same broken state every 5 seconds.

The container also shuts down on SIGTERM now. Its entrypoint ran the endpoint in the foreground, so the handler that stops both processes was never installed, and each restart of an API pod waited out the whole `terminationGracePeriodSeconds` before the sidecar was killed. Both processes now run in the background, and the entrypoint exits when either of them does, so Kubernetes restarts a container that has lost its endpoint instead of leaving it running and answering nothing.
***

## #5010 The run policy manager: Python 3.12 and a current Kubernetes client

[#5010](https://github.com/epam/cloud-pipeline/issues/5010)

`cp-run-policy-manager`, which keeps the Calico network policies that isolate the runs of different owners, now runs on Rocky Linux 9.8 with Python 3.12 and the Kubernetes Python client 37.0.3, in place of CentOS 7 with Python 3.6 and client 12.0.1. It writes the same `crd.projectcalico.org/v1` policies, which Calico 3.14 and Calico 3.33 both register, so its templates are unchanged.

Calico 3.33 adds `tier: default` to every stored policy. Before, the manager saw that as a changed policy and patched it on every poll, every 5 seconds by default. It now compares only the fields its template sets.

It still reads the node's kubeconfig, mounted from `/root/.kube`. Where none is mounted, as in the aws-native deployment, it now uses the pod's service account. Before, it read only a kubeconfig.

***

## #5009 The deployment autoscaler on Kubernetes 1.37

[#5009](https://github.com/epam/cloud-pipeline/issues/5009)

`cp-deployment-autoscaler`, which scales the platform's own deployments (e.g. `cp-api-srv`) and adds nodes for them, now runs on Rocky Linux 9.8 with Python 3.12 and pykube-ng 23.6.0, in place of Alpine with Python 3.8 and pykube 0.15.0. pykube 0.15.0 read deployments and replica sets from `extensions/v1beta1`, which Kubernetes 1.16 and later no longer serve. pykube-ng reads them from `apps/v1`, which Kubernetes 1.15 also serves, so the same image works on both versions. Its CPU and memory triggers still read the `heapster-YYYY.MM.DD` indices, which the metrics collector of [#4906](https://github.com/epam/cloud-pipeline/issues/4906) writes in the same shape.

The image now has two node templates. `instance.instance_init_script` in the autoscaler's `config.json` chooses one:

- `/opt/deployment-autoscaler/init_multicloud.sh` is for a 1.15 cluster. It is the default, and it is unchanged.
- `/opt/deployment-autoscaler/init_multicloud_v1.37.4.sh` is for a 1.37 cluster, on an Amazon Linux 2023 image. When a node starts, the template installs docker, kube 1.37.4 and cri-dockerd, and then joins the cluster through cri-dockerd. It downloads them from the new optional `node.distribution_url` (by default, the public `cloud-pipeline-oss-builds` bucket).

A new node's disk size now applies to the image's own root device, which the autoscaler reads from the image. Before, the size always went to `/dev/sda1`. On an image whose root device is `/dev/xvda`, as on Amazon Linux 2023, that added a second, empty disk and left the root disk small. If the image cannot be described, the autoscaler still uses `/dev/sda1`.

***

## #5143 Apptainer run capability

[#5143](https://github.com/epam/cloud-pipeline/issues/5143)

Previously, a run could run containers inside it only with Singularity 3.7.3, from 2021, or with Docker in Docker.

Now the "_Apptainer_" run capability (the `CP_CAP_APPTAINER` system parameter) installs Apptainer 1.6.1, the Linux Foundation continuation of Singularity, on every node of the run. It pulls from the Docker registries of the platform as the run owner, and it runs the containers of the run's owner too, through its setuid starter. Root can also build images, `%post` sections included; `apptainer build --fakeroot` is not supported. It cannot be selected together with "_Singularity_": both provide the `singularity` command. In the Nextflow tool image, Nextflow runs the processes with Apptainer. See details in [10.9. Run capabilities](../../manual/10_Manage_Tools/10.9._Run_capabilities.md#apptainer).

The distribution is built and checked by the `Build-Dependencies` workflow (`deploy/dependencies/apptainer`), and published to `tools/apptainer/1.6.1/apptainer.tgz` of the public distribution. Its starter carries a small patch: it requests no capability that the job container does not have, so that the containers of root also start where the container runtime is older than the kernel, e.g. Docker 20.10 on Linux 5.9 and later. A deployment with its own distribution URL needs that file there.

A new deployment gets `CP_CAP_APPTAINER` in the **`launch.system.parameters`** system preference, with `"passToWorkers": true`. An existing one needs that entry added, as the entry of `CP_CAP_SINGULARITY` is: the workers of a cluster run get only the system parameters that this preference passes to them, so without it only the master node of a cluster run has Apptainer. A single-node run gets Apptainer either way.

***

## #5158 ROLE_LIBRARY_ADMIN: an administrator of the whole Library

[#5158](https://github.com/epam/cloud-pipeline/issues/5158)

Previously, the scoped admin roles covered one kind of object each: **ROLE_STORAGE_ADMIN** the data storages, **ROLE_PIPELINE_ADMIN** the pipelines and the detached configurations. No role covered the folders, the projects or the metadata entities, so managing the whole Library needed **ROLE_ADMIN**.

Now the predefined **ROLE_LIBRARY_ADMIN** role acts as **ROLE_ADMIN** on every object of the Library, whatever permissions the object itself grants: the folders and projects, the pipelines and versioned storages, the detached configurations, the data storages of every type (AWS HealthOmics stores included) and the metadata entities. It reads, changes and deletes them, creates them at the root of the Library as well, manages their permissions and owners, and does not need the manager roles (**ROLE_FOLDER_MANAGER**, **ROLE_PIPELINE_MANAGER**, **ROLE_STORAGE_MANAGER**, **ROLE_ENTITIES_MANAGER** and the rest) to do so. The GUI shows it the Library as it shows it to an admin. A **ROLE_USER_ADMIN** cannot grant the role, as with the other admin roles. As for **ROLE_PIPELINE_ADMIN**, where a run takes its permissions from its pipeline (the default run visibility), the role also reads, changes and stops the runs of every pipeline - SSH to them stays with the run's owner and the admins.

What is not a Library object stays with **ROLE_ADMIN**: the entity classes of the metadata, the system dictionaries, the file share mounts, the storage request logs, creating an AWS HealthOmics reference store and the sensitive metadata keys, which the role does not see. The global search still shows the role only the objects it is granted, as for the other scoped roles.

Outside the API:

- `pipe` storage commands and `pipe storage mount` skip the storage path permissions for **ROLE_STORAGE_ADMIN** and **ROLE_LIBRARY_ADMIN**, as for an admin, and both roles may mount storages in a run where the mount is restricted (the `mount_restrictor`)
- `pipe storage du` counts the old file versions (`--generation`), and the archived objects, of any storage for **ROLE_STORAGE_ADMIN** and **ROLE_LIBRARY_ADMIN**, as for an admin. `pipe storage ls` and `pipe storage mount` with `--show-archive` show them the archived objects as well
- the Git synchronization (`syncgit.py`) gives the **ROLE_PIPELINE_ADMIN** and **ROLE_LIBRARY_ADMIN** groups maintainer access, and the **ROLE_PIPELINE_READER** group reporter access, to every pipeline repository. The group names are set with `--pipeline-admins-group`, `--library-admins-group` and `--pipeline-readers-group` of `syncgit.py configure`

See details in [13. Permissions](../../manual/13_Permissions/13._Permissions.md#library-admin-role).

***

## #5216 AL2023 nodes: the kernel preemption mode

[#5216](https://github.com/epam/cloud-pipeline/issues/5216)

On the Amazon Linux 2023 nodes with the 6.1 kernel, a task that loops inside the kernel could take the whole node down, as the kernel never took the CPU from it. For example, a killed process that released a file lock on a busy `FSx for Lustre` file system could fill the memory of the node, and the node became unavailable.

Now an administrator can set the preemption mode of the kernel for the new `AWS` nodes of a region that start with the `init_multicloud_v1.15.4_al2023.sh` or `init_multicloud_v1.37.4.sh` init script: add the `{ "name": "kernel_preempt", "path": "full" }` item to the `proxies` list of the region in the **`cluster.networks.config`** preference. In the `full` mode, such a task no longer stops the rest of the node. If the item is not set, nothing changes.

See details in [12.11. Advanced features via System Preferences](../../manual/12_Manage_Settings/12.11._Advanced_features.md#kernel-preemption-mode-of-the-aws-nodes).

***

## #5217 Packer node images: the kernel version

[#5217](https://github.com/epam/cloud-pipeline/issues/5217)

The `deploy/infra/aws/packer/build.sh` wrapper now takes `--kernel-version`, the kernel of the Amazon Linux 2023 AMI that the node image is built from: `6.1` (default), `6.12` or `6.18`. Previously, only the AMI with the 6.1 kernel was looked up.

The `gpu` image now installs the kernel packages of exactly the kernel it builds the Nvidia driver for. Previously, on an AMI with another kernel, the 6.1 kernel and its packages were installed as well, and the driver was not built for that second kernel.

For more details see `deploy/infra/aws/packer/README.md`.

***

## Notable Bug fixes

### #5025 A node pool's permission mask was always "all permissions"

[#5025](https://github.com/epam/cloud-pipeline/issues/5025)

Previously, `GET /cluster/pool`, `GET /cluster/pool/{id}` and `POST /cluster/pool/filter` returned every node pool with the "all permissions" mask, whoever asked for it, and so did an update of a pool: none of them computed the caller's own permissions. A pool was already a permission-managed object - read, write and owner could be granted on it - but its mask reported nothing of that.
Now, those four report the permissions their caller actually holds on each pool. **ROLE_ADMIN** and **ROLE_RUN_ADMIN** hold every permission on every pool, **ROLE_CLUSTER_READER** holds read on every pool, a pool's owner holds every permission on that pool, and anybody else holds what has been granted on the pool itself.
Reading a pool's grant list back also works now. `GET /permissions?aclClass=NODE_POOL` used to fail with a server error for every caller, the administrator included, because the pool manager declared the operation unsupported - so a pool could be shared but the sharing could never be reviewed. It now answers, to whoever may read that pool, as it does for any other platform object.

Please note, the roles scoped to every pool also reach what reading or writing a pool allows elsewhere: a **ROLE_RUN_ADMIN** may now manage a pool's permissions and change its owner through the API (in the GUI, the **Permissions** tab is shown to admins and the pool's owner only), and edit a pool's metadata, as it could already edit and remove the pool itself, and both **ROLE_RUN_ADMIN** and **ROLE_CLUSTER_READER** may now read a pool's metadata, its grant list and the capacity reservation that backs it.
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

### #5054 Disk autoscaling could never attach a disk by node name for a shareable node pool

[#5054](https://github.com/epam/cloud-pipeline/issues/5054)

The filesystem autoscaler (`fsautoscale.sh`) on a node shared by several runs needs to attach a new disk to the node itself, since there is no single run to attach it to. Previously, it decided this by checking the admin-maintained **`launch.reservation.parameters`** preference for a key matching the node's instance type - a mechanism that predates node pools becoming a first-class entity, and that the Capacity Reservation rework never populates, so the check could never reflect a `SHAREABLE_NODE` pool.
Now, the node's pool id is recorded on it when it is provisioned, and the autoscaler asks the platform for that pool's current type each time it is about to attach a disk, rather than relying on the preference. Because the type is read fresh at that moment rather than decided once at startup, switching a pool between **Standard** and **Shareable node** takes effect on its nodes already running.
This is wired up for AWS regions provisioned through `init_multicloud.sh`, `init_multicloud_v1.15.4.sh`, `init_multicloud_v1.15.4_al2023.sh` or `init_aws_native.sh` (EKS-native).
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#shareable-pool-runs-configuration).

**`search.elastic.index.common.prefix`** can be deleted.

### Packer GPU node images for Amazon Linux 2023: the 610 and later Nvidia drivers fail to install

Previously, the `gpu` image of the `deploy/infra/aws/packer` scripts always downloaded the `libnvidia-cfg` package of the Nvidia driver version, which `nvidia-persistenced` requires. Nvidia ships no such package for the 610 and later drivers, so the download failed, and with such a `nvidia_driver_version` (`--nvidia-driver-version`) no image was created.  
Now, for the 610 and later drivers, the `nvidia-driver-common` package is downloaded instead, which holds `libnvidia-cfg` since then. The drivers before 610, including the default `595.58.03`, get `libnvidia-cfg` as before.  
`deploy/infra/aws/packer/README.md` now also shows how to create the archive for `nvidia_driver_url_prefix` (`--nvidia-driver-url-prefix`), e.g. an internal mirror. The 610 and later `nvidia-driver-common` packages enable `nvidia-powerd`, which is for notebook GPUs only, so the build disables it.  
Please note: the image needs Fabric Manager, and the scripts install only the `nvidia-fabricmanager` package of the driver version. For the 620 drivers, Nvidia ships Fabric Manager as other packages (`nvidia-fabricmanager-direct` and `libnvidia-fmdrv`), so the 620 drivers are not supported.

### #5067 Search: an entity that fails to load, e.g. a tool whose owner was deleted, is never indexed

[#5067](https://github.com/epam/cloud-pipeline/issues/5067)

To index an entity, the search service (`cp-search`) loads it from the API, with its owner, metadata and permissions. Previously, if the API answered with an error, the service left the entity out, and kept its pending changes for the next cycle, where it failed again. So such an entity was never indexed, and its changes were never removed. This happened with:

- the tools and tool groups, and other entities, whose owner was deleted: the owner could not be loaded
- the tools whose image is no longer in the docker registry: the versions of the tool could not be loaded
- the runs of a deleted pipeline: the permissions of the pipeline could not be loaded
- the entities whose owner has a user name of digits only, e.g. `50082197`: the API reads such a name as a user ID, so the owner could not be loaded

The same happened if the service could not reach the API.  
Now:

- if the owner of an entity does not exist, the entity is indexed with the name of the owner only. This also covers an owner whose user name has digits only
- if the pipeline of a run was deleted, the run is indexed as visible to its owner only, as a run without a pipeline is
- if the image of a tool is no longer in its docker registry (404), the tool is indexed without versions
- if the API fails for an entity in any other way - it answers with another error, or cannot be reached - the cycle counts as failed for that entity. The service removes the pending changes of the entity, and logs an error with its type and ID, once it has failed in 3 cycles in a row (`CP_SEARCH_ENTITY_MAX_FAILED_ATTEMPTS`) and for at least 60 minutes since the first failure (`CP_SEARCH_ENTITY_LOAD_FAILED_MINUTES`). The API also answers with errors for every entity while its database, GitLab or a docker registry is down, so such an outage that is shorter than that removes nothing. Only if the pending changes of one entity fill the whole cycle of its type (`CP_SEARCH_CHUNK_SIZE`), so that no other entity of the type is indexed, are they removed after the 3 cycles, without waiting. If the pending changes of several such entities fill it together, the other entities of the type wait until these are removed, at most for the 60 minutes. The entity is indexed again at its next change
- if the API answers that a pipeline or a run configuration no longer exists, the service removes it from the search, with the code of a pipeline. Previously, it did not recognize this answer for them, so it failed for them at each cycle

### #5098 A node pool shared by permission could not be saved at all if it had a schedule

[#5098](https://github.com/epam/cloud-pipeline/issues/5098)

A node pool can be shared through its permissions, and **WRITE** on a pool allows editing it. Its schedule, however, was a separate object with its own endpoint (`/cluster/nodeSchedule`), available to **ROLE_ADMIN** and **ROLE_RUN_ADMIN** only, and the GUI saved the schedule before the pool. So a user who held **WRITE** on a pool with a schedule had every **SAVE** refused as not permitted - whatever they had changed, since the schedule was sent on every save - and could neither add a schedule to a pool that had none nor remove the one it had.  
Now the schedule travels inside the pool's own request, as its `schedule` field, and the permissions to change it are the permissions to change the pool: a pool's schedule has no owner, and nothing but the pool refers to it. Adding, changing and removing it all go through the pool, in one request, so a refused save no longer leaves a schedule behind - which also means a pool's schedule is removed when the pool stops following it, and when the pool is deleted.  
Please note, for a caller of `POST /cluster/pool` other than the GUI: the pool's request writes the pool's own schedule only, and `scheduleId` is gone from it - a request still sending that field is refused, naming it, rather than quietly ignored. A pool saved **without** a `schedule` is left following none, and the schedule it had is removed with it; previously the schedule was detached but the schedule itself stayed. So a request that means to leave the schedule alone has to carry it, and one that means to drop it carries no `schedule` at all - an empty one (`"schedule": {}`) is refused as a schedule with no entries. A pool's own payload still holds its schedule, as it did, so reading one is unchanged. `/cluster/nodeSchedule` is **deprecated** - nothing in the platform calls it any more - and keeps its current access, **ROLE_ADMIN** and **ROLE_RUN_ADMIN**, with its operations marked deprecated in the API documentation. Two of them now lead nowhere: a schedule created there can be attached to no pool, since a pool's request no longer names one by id, and deleting one only ever removes such a leftover, because a schedule a pool follows cannot be deleted at all. Rewriting a schedule a pool follows does still work there, by id, and is the reason to prefer the pool's own request: that one is checked against the permissions of the pool it changes.
A schedule now belongs to one pool. Nothing creates a schedule shared by two pools any more, and nothing but a request of the kind just described could ever have created one; if a platform does hold one, the pools sharing it cannot be saved or deleted until it is split, which the database refuses rather than letting one pool's edit reach another's schedule.
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pool-permissions).

### #5017 An empty kube node token stopped every node launch, on every cloud

[#5017](https://github.com/epam/cloud-pipeline/issues/5017)

The kube node token - the `kube.node.token` application property, set by the installer from the `CP_KUBE_NODE_TOKEN` parameter - is read by Windows nodes only. It was nevertheless passed to the node launch script unconditionally. The arguments of that script are joined into a single command line, so an empty token collapsed into nothing and the next argument was read as its value: the script refused the whole launch, and **no node started at all**, Linux nodes included.  
Now the token is passed only when it is set, and the launch script accepts its absence. A **Windows** node still needs it, and its launch is refused with `Kube node token is required to create a new windows node` when it is missing, rather than failing later inside the node.  
See details in [Windows runs support](../../operation/support_windows_runs.md#kube-node-token).

### #5121 A run bound to a node pool waited for a pool node that was already free

[#5121](https://github.com/epam/cloud-pipeline/issues/5121)

A run bound to a node pool by the `CP_CAP_POOL_ID` parameter could stay with "The run is waiting for pool ... to become available" while the pool's nodes were up and free. Two checks kept it off them:

- a run whose image config in `cluster.networks.config` carries an `IamInstanceProfile` never reuses an active node, and the image config's `permissions` were matched against the platform's own service account, which the autoscaler runs as, rather than against the run's owner. So an image config with `permissions` restricted no run unless it listed a role of that account, such as `ROLE_ADMIN`, and one without them restricted every run of its instance type, pool-bound runs included
- a free node of the pool had to match the run's requested disk within **`cluster.reassign.disk.delta`**, and its instance type and image, or the run failed

Now the `permissions` are matched against the roles and groups of the run's owner. A run bound to a pool takes a free node of that pool as it is, whatever its disk, instance type and image, and regardless of `CP_CREATE_NEW_NODE`, `CP_CAP_DEDICATED_INSTANCE`, an `IamInstanceProfile` and **`cluster.disable.reassign`** - the pool's nodes are the only place it may go. A free node of the pool is also kept for such a run rather than scaled down - except on a **Shareable node** pool, whose nodes are not given out this way at all, see [#5127](#5127-a-run-that-never-asked-to-share-a-node-could-be-given-a-shareable-pools-node-whole) below. The pool's filter and its reservation window still apply, and a Windows run is still never assigned a pool's node. A run that asks for a bigger disk than the pool's, or for a node image other than the pool's, is now refused at launch, as one asking for another instance type or region already was.  
Please note: a node that a pool launches still skips an image config with `docker_image`, and one with `permissions` that names no role of the platform's service account, since no run owns the node yet. Set such a node's AMI and `IamInstanceProfile` in the pool's own launch configuration.  
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#guaranteeing-a-runs-capacity).
### #5117 A run on a node pool backed by a capacity reservation could be paused, and then never resumed

[#5117](https://github.com/epam/cloud-pipeline/issues/5117)

A node pool backed by a capacity reservation runs at exactly the reserved size, and it keeps itself at that size: a node that leaves the cluster is replaced at once. Pausing a run stops its instance, which hands the reserved capacity back, so the pool launched a replacement node into that capacity while the run was still being paused - and the resume then had nothing left to start into. The run stayed `Paused` with a failed resume, for as long as the pool held the reservation, and its disks kept being paid for until it was stopped.  
Now such a run is not paused at all. This covers every pool whose launch configuration carries a `CapacityReservationSpecification` in its `additional_spec` - a pool backed by a capacity reservation while the reservation is scheduled or live, and also a pool an administrator pointed at a reservation by hand. A run that names such a pool in `CP_CAP_POOL_ID` is launched with pause disabled, the same way a run that does not own its node is: the **PAUSE** button is not offered for it, and neither an automatic action after an idle notification nor a maintenance rule pauses it. A request to pause a run that holds a node of such a pool is also rejected, which covers a run that was given one of those nodes without naming the pool, as well as a run launched before this release; for those runs an automatic action after an idle notification skips the pause instead of failing over it, and a maintenance rule that pauses them is refused. Once a reservation ends its specification is taken off the pool, so a run that was refused only at request time can be paused as before. Resuming a run that is already paused is unchanged.  
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#pools-backed-by-a-capacity-reservation).

### #4591 A run on a shareable node pool requested 1 byte of RAM unless its RAM request was changed

[#4591](https://github.com/epam/cloud-pipeline/issues/4591)

The **Launch** form holds the RAM request of a run on a shareable node pool in bytes, which is what the platform expects for the `CP_CAP_REQUESTS_RAM` parameter. Its smallest and default value, however, was the number `1`, a leftover from when the form held it in GiB. So a run whose RAM request was left as the form filled it in was launched with `CP_CAP_REQUESTS_RAM` set to `1` - one byte - while the RAM slider showed `1` GiB, so its container reserved practically no memory on the shared node. Only a value set by hand was sent in bytes.  
Now the smallest RAM request is one unit of the pool's `ramRequestsUnit`, `1 GiB` by default, and the form always sends the request in bytes.

### #5127 A run that never asked to share a node could be given a shareable pool's node, whole

[#5127](https://github.com/epam/cloud-pipeline/issues/5127)

A free node of a node pool is offered to any run the pool's filters admit, matched by instance type, and a pool whose **Pool type** is **Shareable node** was offered the same way. A run that never named such a pool - it only happened to ask for the pool's own instance type - could therefore be given one of its nodes. Such a run gets no part of the pool's launch configuration, which is what divides a shareable node between runs, so it took the whole node; and the node was relabelled with that run's id, which took it out of the pool as a place for further runs while it still counted towards the pool's size, so no replacement node was launched for the pool either. Once that run ended, the node went back to being scaled down as an ordinary run node - kept while the pool is active and within its node count, and terminated otherwise, with any other runs still sharing it.  
Now a shareable pool's node is given only to the runs that name the pool, by `CP_CAP_POOL_ID` or by picking it in the launch form. A run that did not name it gets a node of its own, as it would have had the pool not existed. A free node of a shareable pool is no longer held for a pending run either, since no pending run will be given one - holding it could only keep that run from an ordinary free node it could have used.  
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#shareable-pool-runs-configuration).

### #5148 AWS: the disk price was 0 once the price list listed multi-AZ EBS volumes

[#5148](https://github.com/epam/cloud-pipeline/issues/5148)

The AWS price list now carries an `EBS AZ Configuration` column, and for `gp3` it lists two storage offers: the usual single-AZ one, and one for multi-AZ volumes at twice the price. The platform estimates a disk price only from a single matching storage offer, so after a price list refresh `POST /pipeline/price` returned `diskPricePerHour` as `0`, and the **Launch** form showed no estimated price.  
Now the price list reader skips the multi-AZ offers: the platform never creates multi-AZ volumes. The disk price is estimated again after the next price list refresh of a region.

### #5153 Pools usage counted no runs on a shareable node pool

[#5153](https://github.com/epam/cloud-pipeline/issues/5153)

The node pool usage monitor finds a pool's runs by the pool's labels marked **monitored**, which are set on the pool's nodes. Those used to match the runs only because the pod assign policy of a capacity block run named the same label, and a run's pod carries the label of its pod assign policy. A run on a shareable node pool now takes that policy from the pool's launch configuration, `pool_id=<pool ID>` by default, so its pod never carried a monitored label. The **Pools usage** tab therefore showed no active and no pending runs for a shareable pool, and no CPU, RAM or GPU in use, however many runs shared its nodes; a shareable pool with no monitored label had no such statistics recorded at all.  
Now the runs of a shareable pool are found by the selector of the pool's own launch configuration, and the pool needs no monitored label for it. Any other pool is monitored by its monitored labels, as before.  
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#runs-and-resources-of-a-pool).

### #5132 A cluster run could be committed, and a committed image kept the Grid Engine of its run

[#5132](https://github.com/epam/cloud-pipeline/issues/5132)

The **COMMIT** button was hidden for the master run of a cluster with worker nodes and for its workers, but it was shown for the master run of an auto-scaled cluster, and the `POST /run/{runId}/commit` method accepted a commit of any cluster run. Such an image kept the cluster setup of its run.  
Now only a single node run can be committed: the **COMMIT** button is not shown for any cluster run, and the commit request for one is rejected. The request is also rejected for a run launched from another run, e.g. by `parent-id`, for which the **COMMIT** button was not shown already.  
Also, a commit of a run with `CP_CAP_SGE` set to `true` or `yes` removes the Grid Engine, which the run installed at its startup, from the committed image - its packages, its configuration with the name of the master host, its spools and the links to its binaries in `/bin`. Where `CP_CAP_SGE_PREINSTALLED` is `true` as well, the Grid Engine came with the image and is kept, except its configuration that the run made on a RedHat family image, `/opt/sge/default`, and the links in `/bin`.  
See details in [10.4. Edit a Tool](../../manual/10_Manage_Tools/10.4._Edit_a_Tool.md#commit-a-tool).

### #5137 A shareable node pool's Filters restricted no run

[#5137](https://github.com/epam/cloud-pipeline/issues/5137)

A node pool's **Filters** - **Run owner**, **Run owner group**, **Pipeline**, **Docker image**, **Run configuration** and **Parameter** - decide whose jobs the pool serves. On a pool whose **Pool type** is **Shareable node** they decided nothing: any run that named the pool reached its nodes whatever the filters said. The filters were matched in one place only, the autoscaler's own cycle over the pending jobs, and a run bound to a pool is placed by the pool's own `pool_id` node selector instead of by its run id, which keeps it out of that cycle altogether - so no filter was ever matched against it.

Now the pool's filters are checked when a run bound to a pool is launched - by the `CP_CAP_POOL_ID` parameter, or by picking the pool on the **Launch** form, which sets that parameter - for every pool type, and the launch is refused naming the filter that rejected it. Every run bound to a pool is checked, the workers a cluster launch starts with its master included - though a worker is bound only where `CP_CAP_POOL_ID` is named inheritable, which it is not by default, so the filters are normally asked about the master alone. Where it is made inheritable, every parameter a **Parameter** filter asks for a value of has to be named inheritable with it: otherwise the master starts, the first worker is refused, and the launch request ends with that error having created no workers at all. A node an autoscaled cluster adds later is launched as a run in its own right, so the filters apply to it. The autoscaler keeps its own check, which still covers a free pool node offered to a run that named no pool, and a filter edited after a run was launched.  
Please note: this supersedes what [Node pools backed by an AWS capacity reservation or capacity block](../v.0.25/v.0.25_-_Release_notes.md#node-pools-backed-by-an-aws-capacity-reservation-or-capacity-block) says in the **v.0.25** notes, where a run bound to a pool whose "own filter rejects the run" fails on the autoscaler's cycle, among the reasons a free pool node still cannot take it. That was so in 0.25. From this version the filters are met at launch, so a run the filters reject never starts, and the two reasons that remain on the autoscaler's side are the pool's reservation window having ended and the pool's end date having passed.  
Please also note: a run bound to a **Shareable node** pool whose nodes have no room for it waits indefinitely - its container is placed by the Kubernetes scheduler, so **`cluster.occupied.node.pool.wait.sec`** does not apply to it and the run is never failed. The repeating **LONG\_INIT** notification is the only sign of it. This is unchanged behaviour, previously undocumented.  
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#guaranteeing-a-runs-capacity).

### #5134 A shareable node pool's node was scaled down while its runs were still using it, and the pool reported no usage

[#5134](https://github.com/epam/cloud-pipeline/issues/5134)

Every part of the platform that measures how busy a node is read its own `runid` label and matched it against the runs that currently have a pod: that works for an ordinary node, and for a node a **Standard** pool's run claims, because either way the node is relabelled with that run's own id. A **Shareable node** pool's node keeps one `runid` label of its own, unique to that node, for its whole life - it is never relabelled, whichever of the pool's runs lands on it - so the match was never true for such a node, however many jobs were on it. The autoscaler therefore scaled it down with those runs still on it, whatever had happened to the pool meanwhile - deleted, past its schedule or its end date, or with its node count lowered - and the pool's **HOT NODE POOLS** card always showed `0` nodes assigned to jobs.  
Now a node is told occupied by the pods Kubernetes has actually scheduled onto it, not by its own label. A shareable pool's node with a run still on it is kept until it is actually empty, whatever has become of its pool, and the card's node-assigned count sees such a node correctly, counting it once no matter how many runs share it. The **FULL NODE POOL** notification is deliberately left alone: having a run on a shared node does not mean the node is out of room, so that pool type is not reported full.  
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#shareable-pool-runs-configuration).
