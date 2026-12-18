# [MANUAL] ML Block window hints

Test verifies that the `Search from` and `Duration (days)` hints of an `ML Block` hot node pool describe the `ML Block` rules, and that a `Future dated` pool keeps its own hints.
The case never clicks `CREATE`.

**Prerequisites**:

- non-admin user with `ROLE_NODE_POOL_MANAGER` role

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the non-admin user from the prerequisites | |
| 2 | Open the **Cluster state** page | |
| 3 | Click the **HOT NODE POOLS** tab | |
| 4 | Click the **+ Create** button | |
| 5 | Click the **Mode** dropdown list and select `ML Block` | |
| 6 | Hover over the hint icon beside _Search from_ | The hint says `The earliest day the capacity block may start - the search is sent as that day's own start, 00:00. The cloud provider (AWS) lists the offerings of the requested Duration that start on or after it. The cloud provider (AWS) sells capacity blocks that start no more than 8 weeks from today.`|
| 7 | Hover over the hint icon beside _Duration (days)_ | The hint says `How long the capacity block lasts, in whole days. The cloud provider (AWS) sells 1 to 14 days, or 7-day steps (21, 28, ...) up to 182 days.` |
| 8 | Click the **Mode** dropdown list and select `Future dated` | |
| 9 | Hover over the hint icon beside _Search from_ | The hint says `The earliest day the reservation may begin - the request is sent as that day's own start, 00:00. Together with Search until it defines a search window: the cloud provider (AWS) reserves the requested Duration somewhere inside that window, as soon as matching capacity is available. The granted dates are shown on the pool once the reservation is made. Must be between 6 and 121 days from today.` |
| 10 | Hover over the hint icon beside _Search until_ | The hint says `The end of the search window - the reservation must finish by then. The window has to be at least as long as Duration; the provider picks the actual start inside it, so these two dates are not the reservation's own bounds.` |
| 11 | Hover over the hint icon beside _Duration (days)_ | The hint says `How long the capacity is committed for, in whole days, minimum 14. Search until is sent as that day's own end, 23:59:59.999, so the window must span more than this many days - an N-day duration needs N+1 calendar days between Search from and Search until.` |
| 12 | Click the **CANCEL** button | The dialog closes without creating a pool |
