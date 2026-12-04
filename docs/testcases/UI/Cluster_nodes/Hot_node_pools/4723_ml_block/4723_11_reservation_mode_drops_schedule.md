# [MANUAL] A schedule from Default mode is not sent for a reservation pool

Test verifies that weekly schedule entries added in `Default` mode are dropped when the pool is
created in a reservation mode: they neither block **CREATE** nor are saved with the pool. The case
uses `Future dated` mode, because creating an `ML Block` pool would purchase a capacity block.

**Prerequisites**:

- admin user able to create hot node pools
- a cloud region registered in the platform that supports `Future dated` reservations

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the admin user from the prerequisites | |
| 2 | Open the **Cluster state** page | |
| 3 | Click the **HOT NODE POOLS** tab | |
| 4 | Click the "**+ Create**" button | The dialog opens in `Default` mode |
| 5 | Specify a pool name | |
| 6 | Click the "**+ Add schedule**" button and leave the new schedule entry incomplete (e.g. set only its start day) | |
| 7 | Click the "**+ Add schedule**" button again and fill in a complete entry (e.g. `Monday 09:00` to `Friday 18:00`) | |
| 8 | Click the **Mode** dropdown list and select `Future dated` | The schedule rows are replaced with `Search from:`, `Search until:` and `Duration (days):` |
| 9 | Specify "_Search from_" - a day 7 days from today, "_Search until_" - a day 30 days from today, and `14` for "_Duration (days)_" | |
| 10 | In the **Configuration** section, select the region from the prerequisites, an instance type with at least 32 vCPUs from an allowed family (e.g. `m5.8xlarge`), specify `1` for "_Nodes count_" and `20` for "_Disk_" | |
| 11 | Click the **CREATE** button | The dialog closes with no error. Neither the incomplete entry from step 6 nor the message `A node pool backed by a capacity reservation cannot follow a schedule` is reported. A tile for the new pool appears |
| 12 | Look at the new pool's tile | The tile lists no schedule entries - the `Monday` to `Friday` entry from step 7 is not there |

**After**:

- Delete the pool created at step 11 (confirm the forced deletion if the dialog asks for it)
