# [MANUAL] [Negative] Server-side limits are shown on an ML Block candidate row

Test verifies that the `ML Block` form leaves the capacity block duration and nodes count limits to
the server, and that the server's own message is shown in full on the candidate row. The case uses
one candidate row, never clicks `CREATE`, and so never purchases anything.

**Prerequisites**:

- admin user able to create hot node pools
- an AWS cloud region registered in the platform with a capacity-block catalogue

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the admin user from the prerequisites | |
| 2 | Open the **Cluster state** page | |
| 3 | Click the **HOT NODE POOLS** tab | |
| 4 | Click the "**+ Create**" button | |
| 5 | Click the **Mode** dropdown list and select `ML Block` | |
| 6 | Specify "_Search from_" - a day in the future (e.g. tomorrow), and leave "_Search until_" empty | |
| 7 | Specify `20` for "_Duration (days)_" | No error is shown under "_Duration (days)_" |
| 8 | Click the **Search in region** dropdown list and select the AWS region from the prerequisites | |
| 9 | Click the "**+ Add instance type**" button, then select an instance type and specify `1` in the row's _Nodes count_ field | After the search settles, the row shows a red error alert with the full message `Capacity block duration must be a whole number of days, in 1-day steps up to 14 days or 7-day steps up to 182 days; 480 hours is neither.` |
| 10 | Specify `21` for "_Duration (days)_" | The row is searched again; the error disappears, and the row shows either offering alerts or a `No offerings` warning |
| 11 | Specify `100` in the row's _Nodes count_ field | After the search settles, the row shows a red error alert with the full message `Capacity block instance count must be an integer between 1 and 64; 100 is not.` |
| 12 | Click the **CANCEL** button | The dialog closes without creating a pool |
