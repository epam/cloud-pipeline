# [MANUAL] [Negative] Retry after a failed capacity block catalogue fetch

Test verifies that a failed fetch of a region's capacity block instance types shows an inline error
with a **Retry** button, keeps "**+ Add instance type**" disabled, and that **Retry** fetches the
list again without leaving `ML Block` mode. The case never clicks `CREATE`.

**Prerequisites**:

- admin user able to create hot node pools
- an AWS cloud region registered in the platform with a capacity-block catalogue
- a browser with developer tools that can block a request URL (e.g. Chrome: _DevTools_ ->
  _Network_ -> _Block request URL_)

**Preparations**:

1. Open a new browser tab, so the platform has not fetched any capacity block catalogue in it yet

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the admin user from the prerequisites | |
| 2 | Open the **Cluster state** page | |
| 3 | Click the **HOT NODE POOLS** tab | |
| 4 | Open the browser developer tools and block request URLs matching `capacity-reservation/instance-types` | |
| 5 | Click the "**+ Create**" button | |
| 6 | Click the **Mode** dropdown list and select `ML Block` | |
| 7 | Click the **Search in region** dropdown list and select the AWS region from the prerequisites | Below "_Instance types:_", a red error alert appears with a small **Retry** button inside it. The "**+ Add instance type**" button is disabled |
| 8 | Unblock the request URL from step 4 in the developer tools | |
| 9 | Click the **Retry** button in the alert | `Fetching instance types...` with a spinner appears beside "_Instance types:_". Once it disappears, the error alert is gone and "**+ Add instance type**" is enabled |
| 10 | Click the "**+ Add instance type**" button and open the row's _Instance type_ dropdown | The list holds the region's capacity-block instance types |
| 11 | Click the **CANCEL** button | The dialog closes without creating a pool |
