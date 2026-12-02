# Cloud Pipeline v.0.26 - Release notes

***

- [Notable Bug fixes](#notable-bug-fixes)
    - [#5025 A node pool's permission mask was always "all permissions"](#5025-a-node-pools-permission-mask-was-always-all-permissions)

***

## Notable Bug fixes

### #5025 A node pool's permission mask was always "all permissions"

[#5025](https://github.com/epam/cloud-pipeline/issues/5025)

Previously, `GET /cluster/pool`, `GET /cluster/pool/{id}` and `POST /cluster/pool/filter` returned every node pool with the "all permissions" mask, whoever asked for it, and so did an update of a pool: none of them computed the caller's own permissions. A pool was already a permission-managed object - read, write and owner could be granted on it - but its mask reported nothing of that.
Now, those four report the permissions their caller actually holds on each pool. **ROLE_ADMIN** and **ROLE_RUN_ADMIN** hold every permission on every pool, **ROLE_CLUSTER_READER** holds read on every pool, a pool's owner holds every permission on that pool, and anybody else holds what has been granted on the pool itself.
Please note, the roles scoped to every pool also reach what reading a pool allows elsewhere: a **ROLE_RUN_ADMIN** may now manage a pool's permissions, change its owner and edit the pool's metadata, as it could already edit and remove the pool itself, and both **ROLE_RUN_ADMIN** and **ROLE_CLUSTER_READER** may now read a pool's permissions, its metadata and the capacity reservation that backs it.
See details in [9.1. Hot node pools](../../manual/09_Manage_Cluster_nodes/9.1._Hot_node_pools.md#node-pools-management).
