# [MANUAL] [Negative] No offering search when Search until is before Search from

Test verifies that an `ML Block` hot node pool does not search for offerings while `Search until`
is before `Search from`, shows an error for it, and searches again once the window is fixed. The
case never clicks `CREATE`.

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
| 6 | Specify "_Search from_" - a day 10 days from today | |
| 7 | Specify "_Search until_" - a day 5 days from today | The error `Search until date should be after the search from date` is displayed |
| 8 | Specify `1` for "_Duration (days)_" | |
| 9 | Click the **Search in region** dropdown list and select the AWS region from the prerequisites | |
| 10 | Click the "**+ Add instance type**" button, then select an instance type and specify `1` in the row's _Nodes count_ field | No `Search for offerings...` indicator appears, and the row shows no offering, no `No offerings` warning and no error |
| 11 | Specify "_Search until_" - a day 20 days from today | The error from step 7 disappears. Shortly after, `Search for offerings...` with a spinner appears on the "Instance types:" line; once it disappears, the row shows either offering alerts or a `No offerings` warning |
| 12 | Clear "_Search until_" | The row is searched again; it shows either offering alerts or a `No offerings` warning - an empty **Search until** does not block the search |
| 13 | Click the **CANCEL** button | The dialog closes without creating a pool |
