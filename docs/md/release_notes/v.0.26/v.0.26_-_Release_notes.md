# Cloud Pipeline v.0.26 - Release notes

- [Fallback node types only where they apply](#fallback-node-types-only-where-they-apply)

***

- [Notable Bug fixes](#notable-bug-fixes)

***

## Fallback node types only where they apply

[#5024](https://github.com/epam/cloud-pipeline/issues/5024)

The **Fallback node types** control was offered wherever the feature is enabled at all (the `cluster.fallback.instance.types.max.count` preference other than `-1`) - including for a **Spot** run and for a run on a node pool. A run on a pool cannot use them at all: it takes a node of the pool's own instance type, and for a capacity-block pool the reservation was bought for that very type, so no other type can be substituted.

The control is now offered only for an **On-demand** run on a plain node type. Selecting **Spot**, or a node type from the **Pools** group, hides it and drops whatever was selected - and nothing is sent in the run payload or saved to the configuration in that case. The same applies to a tool's **Execution defaults** and to the resume-run dialog.

See [Manage Pipeline](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#configuration) and [Edit a Tool settings](../../manual/10_Manage_Tools/10.4._Edit_a_Tool.md#edit-a-tool-settings).

## Notable Bug fixes
