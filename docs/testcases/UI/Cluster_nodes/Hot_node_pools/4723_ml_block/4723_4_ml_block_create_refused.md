# [MANUAL] [Negative] ML Block pool cannot be created without a chosen offering

Test verifies that `CREATE` stays refused for a new `ML Block` hot node pool until an offering is
selected, that leaving `Search until` empty does not block it, and that losing the selected
offering to a re-search refuses `CREATE` again. 

**Prerequisites**:

- non-admin user with `ROLE_NODE_POOL_MANAGER` role
- an AWS cloud region registered in the platform with a capacity-block catalogue and an offering
  AWS can return for a small node count (e.g. `1`)

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the non-admin user from the prerequisites | |
| 2 | Open the **Cluster state** page | |
| 3 | Click the **HOT NODE POOLS** tab | |
| 4 | Click the "**+ Create**" button | |
| 5 | Click the **Mode** dropdown list and select `ML Block` | |
| 6 | Specify "_Search from_" - a day in the future (e.g. tomorrow) | |
| 7 | Specify `1` for "_Duration (days)_" | |
| 8 | Click the **Search in region** dropdown list and select the AWS region from the prerequisites | |
| 9 | Click the "**+ Add instance type**" button, then select an instance type | <ul><li> The offering alert appears but it isn't selected <li> The **CREATE** button is disabled |
| 10 | Click the offering alert| <ul><li> The alert turns green; <li> The **CREATE** button becomes enabled |
| 11 | Change the row's _Nodes count_ to a different value | <ul><li> The alert loses its green highlight <li> The **CREATE** button becomes disabled again |
| 12 | Click the **CANCEL** button | The dialog closes without creating a pool |
