# [MANUAL] ML Block window hints

Test verifies that the `Search from`, `Search until` and `Duration (days)` hints of an `ML Block`
hot node pool describe the `ML Block` rules, and that a `Future dated` pool keeps its own hints.
The case never clicks `CREATE`.

**Prerequisites**:

- admin user able to create hot node pools

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the admin user from the prerequisites | |
| 2 | Open the **Cluster state** page | |
| 3 | Click the **HOT NODE POOLS** tab | |
| 4 | Click the "**+ Create**" button | |
| 5 | Click the **Mode** dropdown list and select `ML Block` | |
| 6 | Hover over the hint icon beside "_Search from_" | The hint says the cloud provider (AWS) lists the offerings of the requested **Duration** that start on or after that day, and sells capacity blocks that start no more than 8 weeks from today. It does not mention 6 to 121 days |
| 7 | Hover over the hint icon beside "_Search until_" | The hint starts with `Optional.` and says that leaving the field empty searches without an end limit |
| 8 | Hover over the hint icon beside "_Duration (days)_" | The hint says the cloud provider (AWS) sells 1 to 14 days, or 7-day steps (21, 28, ...) up to 182 days, and that an N-day duration needs N+1 calendar days between **Search from** and **Search until** when **Search until** is set. It does not mention a minimum of 14 days |
| 9 | Click the **Mode** dropdown list and select `Future dated` | |
| 10 | Hover over the hint icon beside "_Search from_" | The hint says the day must be between 6 and 121 days from today |
| 11 | Hover over the hint icon beside "_Duration (days)_" | The hint says the duration is in whole days, minimum 14 |
| 12 | Click the **CANCEL** button | The dialog closes without creating a pool |
