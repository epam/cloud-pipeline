# cp-dns-hosts-sync

A sidecar of the cluster DNS pod. It watches the `type=pipeline` pods and keeps a hosts file that
resolves each pod name to its pod IP, so a run is reachable by its pod name (`pipeline-<runId>`)
from anywhere in the cluster.

It works next to either DNS server:

- **dnsmasq** (the `kube-dns` pod) reads the file through `--hostsdir`. The sidecar sends dnsmasq a
  `SIGHUP` after each write, so the pod needs `shareProcessNamespace: true`.
- **CoreDNS** reads the file through its `hosts` plugin, which rereads the file by itself every
  5 seconds. The sidecar does not signal it.

With the `mem-file` and `file` methods, the file is written to a temporary dotfile next to it, then
renamed over it. This way, neither server reads a half-written file. The `dir` method still writes
each pod's file in place.

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `CP_DNSMASQ_SYNC_DNS_SERVER` | `dnsmasq` | `dnsmasq` or `coredns`: which server reads the file, and so whether to signal it |
| `CP_DNSMASQ_SYNC_HOSTS_PERSIST_METHOD` | `mem-file` | `mem-file`, `file` or `dir`. `coredns` takes only the first two, as its `hosts` plugin reads one file |
| `CP_DNSMASQ_SYNC_HOSTS_FILE` | `/etc/hosts.d/pods/hosts` | the file, for `mem-file` and `file` |
| `CP_DNSMASQ_SYNC_HOSTS_DIR` | `/etc/hosts.d/pods` | the directory with one file per pod, for `dir` |
| `CP_DNSMASQ_SYNC_HOSTS_MAPPING_METHOD` | `pod-phase` | `pod-phase` drops a pod once it has finished, `event-action` only once it is deleted |
| `CP_DNSMASQ_SYNC_DELAY` | `1` | seconds to collect pod events before each write |
| `CP_DNSMASQ_SYNC_INIT_DELAY` | `1` | the same, for the first write |
| `CP_DNSMASQ_SYNC_ERROR_DELAY` | `10` | seconds to wait after a failure |
| `CP_DNSMASQ_SYNC_STATIC_HOSTS_FILE` | none | a hosts file, such as the mounted `cp-dnsmasq-hosts` ConfigMap, whose lines go first into the file, for `mem-file` only |
| `CP_DNSMASQ_SYNC_STATIC_HOSTS_CHECK_DELAY` | `5` | seconds between checks of the static file while no pod changes, at least 1 |
| `CP_DNSMASQ_SYNC_LOG_LEVEL` | `INFO` | the Python logging level |
| `CP_KUBE_NAMESPACE` | `default` | the namespace whose pods are watched |

The DNS pod's service account must be allowed to list and watch pods in `CP_KUBE_NAMESPACE`.
The sidecar does not check the API server certificate.

## Wiring it into CoreDNS

A server block can hold only one `hosts` plugin, and it reads one file, so the sidecar writes the
static entries and the pods into that one file:

- Mount one `emptyDir` volume at `/etc/hosts.d/pods` in both the `coredns` container and the sidecar.
- Mount the `cp-dnsmasq-hosts` ConfigMap, `optional: true`, at `/etc/hosts.d/static` in the sidecar.
- Set `CP_DNSMASQ_SYNC_DNS_SERVER=coredns` and
  `CP_DNSMASQ_SYNC_STATIC_HOSTS_FILE=/etc/hosts.d/static/hosts` on the sidecar.
- Point the `hosts` plugin at the file:

```
hosts /etc/hosts.d/pods/hosts {
    ttl 5
    fallthrough
}
```

Lower the `ttl`: its default is 3600 seconds, which is too long for pod IPs that get reused.

The sidecar rereads the static file before each write and, while no pod changes, every
`CP_DNSMASQ_SYNC_STATIC_HOSTS_CHECK_DELAY` seconds. If the file cannot be read, the sidecar logs a warning and
keeps the static entries it wrote last; a missing file counts as empty. So an edit of the ConfigMap shows up without a
restart: kubelet updates the mounted copy within about a minute, and CoreDNS rereads the file within
5 seconds after the sidecar writes it.

`deploy/contents/install/app/install-utils.sh` → `prepare_kube_dns` does this wiring for `kube-dns`
only today. Its `register_custom_name_in_dns` rebuilds the whole CoreDNS Corefile with a bare
`hosts {` block, so registering a custom name drops the file and the `ttl` above.

## Tests

```
python -m pip install -r requirements.txt pytest
python -m pytest tests
```

The CI's `dns-hosts-sync-tests` job (`.github/workflows/backend_tests.yml`) runs them, whenever this directory changes.
