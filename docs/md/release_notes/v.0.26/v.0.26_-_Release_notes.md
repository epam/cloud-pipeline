# Cloud Pipeline v.0.26 - Release notes

- [Fallback node types are not offered for a node pool](#fallback-node-types-are-not-offered-for-a-node-pool)

***

- [Notable Bug fixes](#notable-bug-fixes)

***

## Fallback node types are not offered for a node pool

[#5024](https://github.com/epam/cloud-pipeline/issues/5024)

Picking a node pool on the **Launch** page now hides the **Fallback node types** control, since a run on a pool takes the pool's own instance type. The resume-run dialog of a run on a pool hides it too. See [Manage Pipeline](../../manual/06_Manage_Pipeline/6._Manage_Pipeline.md#configuration).

## Notable Bug fixes
