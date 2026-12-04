# [MANUAL] Pool Edit waits for the capacity reservations list

Test verifies that:

- a hot node pool's **Edit** button stays disabled while the page is still loading the capacity
  reservations, so an existing `ML Block` pool always opens in `ML Block` mode
- a failed reservations fetch leaves **Edit** enabled, and the pool still opens

**Prerequisites**:

- admin user able to edit hot node pools
- an existing `ML Block` hot node pool
- a browser with developer tools that can throttle the network and block a request URL (e.g.
  Chrome: _DevTools_ -> _Network_)

| Steps | Actions | Expected results |
| :---: | --- | --- |
| 1 | Login as the admin user from the prerequisites | |
| 2 | Open the browser developer tools and set the network throttling to a slow profile (e.g. `Slow 3G`) | |
| 3 | Open the **Cluster state** page and click the **HOT NODE POOLS** tab | The pool tiles appear. While the `/cluster/capacity-reservation` request is still pending in the _Network_ panel, the **Edit** button of every tile is disabled |
| 4 | Wait for the `/cluster/capacity-reservation` request to finish | The **Edit** buttons become enabled |
| 5 | Click the **Edit** button of the `ML Block` pool from the prerequisites | The edit dialog opens with `Mode:` showing `ML Block`, and the section below "Pool type" is titled `ML Block` |
| 6 | Click the **CANCEL** button | |
| 7 | Turn the network throttling off, and block request URLs matching `cluster/capacity-reservation` in the developer tools | |
| 8 | Reload the page | The pool tiles appear, and the **Edit** buttons become enabled even though the reservations request failed |
| 9 | Click the **Edit** button of any pool | The edit dialog opens |
| 10 | Click the **CANCEL** button | |

**After**:

- Unblock the request URL and turn the network throttling off in the developer tools
