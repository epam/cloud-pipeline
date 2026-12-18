# [MANUAL] ML Block pool offering search and selection

Test verifies that the `ML Block` mode of a hot node pool lets the user search AWS for a capacity
block offering and select one. The case stops once the offering is selected and the read-only
`Configuration` fields are filled - it never clicks `CREATE`, because that would file a purchase of
a non-refundable AWS Capacity Block.

**Prerequisites**:

- non-admin user with `ROLE_NODE_POOL_MANAGER` role
- an AWS cloud region registered in the platform that currently sells at least one instance type as
  an AWS Capacity Block for ML, with AWS able to return an offering for a small node count (e.g. `1`)

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the non-admin user from the prerequisites | |
| 2 | Open the **Cluster state** page | |
| 3 | Click the **HOT NODE POOLS** tab | |
| 4 | Click the "**+ Create**" button | The *Create hot node pool* dialog opens |
| 5 | Click the **Mode** dropdown list and select `ML Block` | The section below "Pool type" is renamed `ML Block`|
| 6 | Specify "_Search from_" - a day in the future (e.g. tomorrow) | |
| 7 | Specify `1` for "_Duration (days)_" | The error from step 7 disappears - `1` day is accepted |
| 8 | Click the **Search in region** dropdown list and select the AWS region from the prerequisites | |
| 9 | Click the "**+ Add instance type**" button | A candidate row appears, with an _Instance type_ dropdown and a _Nodes count_ field set to `1` by default|
| 10 | Select an instance type from the prerequisites in the row's _Instance type_ dropdown | A blue offering alert renders beside the row, showing the availability zone, the instance type, the offering's time window and its up-front price (`$`-prefixed) |
| 11 | Click the offering alert from step 10 | The alert turns green |
| 12 | Click the **CANCEL** button | The dialog closes without creating a pool |
