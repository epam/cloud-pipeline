# Move the monitoring Elasticsearch to AWS OpenSearch

For an AWS deployment that keeps its monitoring data in `cp-heapster-elk`, the Elasticsearch 5 in the cluster: the node and run metrics, the GPU statistics and the network events. After the move this data is in an Amazon OpenSearch Service domain. Run the commands on the Kubernetes master, as `root`.

- `cp-metrics-collector` writes the node and run metrics to the domain. `cp-heapster` cannot, and is removed with `cp-heapster-elk`.
- The data is not copied. The charts start empty on the domain, and the history stays in the old cluster.
- The search Elasticsearch, `cp-search-elk`, is not affected.

A new deployment needs only steps 2, 3 and 5: create the domain, check it, and pass the settings of step 4 to the first `pipectl install`.

## 1. Check the deployment

```bash
kubectl get deploy cp-heapster-elk cp-heapster cp-metrics-collector
kubectl get cm cp-config-global -o jsonpath='{.data.CP_HEAPSTER_ELK_INTERNAL_HOST}:{.data.CP_HEAPSTER_ELK_INTERNAL_PORT}{"\n"}'
kubectl get nodes -l cloud-pipeline/cp-heapster-elk=true -o name
kubectl get pods --all-namespaces -l cloud-pipeline/cp-deployment-autoscaler
```

Expected: `cp-heapster-elk` with `cp-heapster`, `cp-metrics-collector` or both, its address, its node, and the deployment autoscalers, if there are any:

```
NAME              READY   UP-TO-DATE   AVAILABLE   AGE
cp-heapster-elk   1/1     1            1           ...
cp-heapster       1/1     1            1           ...
Error from server (NotFound): deployments.extensions "cp-metrics-collector" not found
cp-heapster-elk.default.svc.cluster.local:30094
node/<node>
No resources found.
```

The size of the data, on that node: `du -sh /local/heapster-elk/data`.

## 2. Create the domain

Create an Amazon OpenSearch Service domain:

- **Engine**: OpenSearch **3.9**, the version the platform is tested with. OpenSearch 2 is not supported.
- **Deployment**: **Domain without standby**. **Multi-AZ with Standby** is not tested.
- **Storage**: at least 1.5 times the size of step 1 for each copy of the data (see the replicas below).
- **Network**: **VPC access**, in the VPC of the cluster. The security group of the domain allows TCP `443` from the cluster nodes.
- **Fine-grained access control**: on, with a master user of the internal user database. The platform logs in as this user. Its name and password may hold only letters, digits and `-_.@%+`: `pipectl` refuses others.
- **Access policy**: **Only use fine-grained access control**.

Choose the number of replicas, `CP_HEAPSTER_ELK_MAX_REPLICAS`. A replica is a second copy of an index on another data node: the metrics stay available when one data node fails.

| Value | Copies of each index | Use it for |
|---|---|---|
| `0` | 1, as in `cp-heapster-elk` | the least storage |
| `1` (default) | 2, or 1 if the domain has one data node | most domains |
| `2` | up to 3, one per data node | a domain in 3 Availability Zones. **Multi-AZ with Standby** requires it |

An index has one shard. A changed value applies to the indices created after it.

## 3. Check the domain from the cluster

```bash
read -rp 'Domain endpoint, without https://: ' OS_HOST
read -rsp 'Master user, as user:password: ' OS_AUTH; echo
curl -s --max-time 20 -w '\n%{http_code}\n' -u "$OS_AUTH" "https://$OS_HOST/" | grep -E '"number"|^[0-9]{3}$'
```

Expected:

```
    "number" : "3.9.0",
200
```

`000`: the network or the security group. `401`: the user or the password.

## 4. Switch

The API restarts: plan a short break for the users.

```bash
~/.pipe/pipectl install \
    <the options of the last install of this deployment> \
    -env CP_HEAPSTER_ELK_TYPE=opensearch \
    -env CP_HEAPSTER_ELK_INTERNAL_SCHEME=https \
    -env CP_HEAPSTER_ELK_INTERNAL_HOST=<domain endpoint, without https://> \
    -env CP_HEAPSTER_ELK_INTERNAL_PORT=443 \
    -env CP_HEAPSTER_ELK_AUTH_SECRET=<user>:<password> \
    -env CP_HEAPSTER_ELK_MAX_REPLICAS=1 \
    -s cp-heapster -s cp-api-srv -s cp-monitoring-srv -s cp-tinyproxy -s cp-vm-monitor
```

Leave out the services that the deployment does not have. `-s cp-heapster` removes `cp-heapster-elk` and `cp-heapster`, and installs `cp-metrics-collector`.

**Pass the same `-env` options to every later `pipectl install` of this deployment, for any service.** Each run builds the `cp-config-global` ConfigMap again. A run without them writes the settings of `cp-heapster-elk` there, and every service that restarts later loses the monitoring data. With an own install config (`-c`), `pipectl` saves the options in that file, and they stay there.

`CP_HEAPSTER_ELK_AUTH_SECRET` is stored in plain text, as the other passwords of the platform: in the install config and in the `cp-config-global` ConfigMap.

If `CP_VM_MONITOR_DEPLOY_NAMES` is set, replace `cp-heapster-elk` and `cp-heapster` in it with `cp-metrics-collector`. Otherwise `cp-vm-monitor` reports them as missing.

### Deployment autoscalers

`pipectl` does not install them. Install each one again with the image of the new version: see `deploy/contents/k8s/cp-deployment-autoscaler/README.md`. An autoscaler in the `default` namespace takes the settings from `cp-config-global`. In another namespace, add them:

```bash
kubectl -n <namespace> set env deploy/<autoscaler> \
    CP_HEAPSTER_ELK_INTERNAL_SCHEME=https CP_HEAPSTER_ELK_INTERNAL_HOST="$OS_HOST" \
    CP_HEAPSTER_ELK_INTERNAL_PORT=443 CP_HEAPSTER_ELK_AUTH_SECRET="$OS_AUTH"
```

## 5. Check

A few minutes later:

```bash
kubectl get deploy cp-heapster-elk cp-heapster cp-metrics-collector
kubectl logs deploy/cp-metrics-collector | grep -E 'Collecting|Batch' | sed -n '1p;$p'
curl -s -u "$OS_AUTH" "https://$OS_HOST/_cat/indices/heapster-*,cp-gpu-monitor-*,cp-network-events-*?h=index,health,pri,rep,docs.count&s=index"
```

Expected: only the collector runs, it writes to the domain with `0 rejected`, and the indices are `green`:

```
NAME                   READY   UP-TO-DATE   AVAILABLE   AGE
cp-metrics-collector   1/1     1            1           ...
Error from server (NotFound): deployments.extensions "cp-heapster-elk" not found
Error from server (NotFound): deployments.extensions "cp-heapster" not found
... INFO metrics_collector: Collecting every 30 s from https://10.96.0.1:443 into https://<domain endpoint>:443, index heapster-YYYY.MM.dd
... INFO metrics_collector: Batch 1798550880: 5 of 5 nodes scraped, 460 documents written, 0 rejected, in 0.4 s
cp-gpu-monitor-2026.12.29           green 1 1   80
cp-network-events-2026.12.29-000001 green 1 1  112
heapster-2026.12.29                 green 1 1 3160
```

The fourth column is the number of replicas: `0` on a domain with one data node. `cp-gpu-monitor-*` is there only if the **`monitoring.gpu.usage.enable`** preference is on, and `cp-network-events-*` only if `CP_TP_NETWORK_EVENT_SCRAPPER_ENABLED` is `true`.

The last column is the number of documents. It can stay at `0` until something searches the index: for the exact number, use `https://$OS_HOST/<index>/_count`. Network events are written only with `CP_TP_LOG_LEVEL` set to `Connect` or `Info`; the default is `Error`.

Then, in the GUI:

- the **Monitor** page of a node and of a run shows the CPU, memory, network and disk charts from the time of the switch;
- the GPU charts of a run on a GPU node are filled in, if the GPU statistics are on.

For an autoscaler, `kubectl -n <namespace> logs deploy/<autoscaler> --tail=100 | grep -A3 'Nodes utilization:'` shows the CPU and memory utilization of its nodes. `?` for every node means that it gets no metrics.

The idle check of the runs averages the CPU load of the last **`system.max.idle.timeout.minutes`** (30 by default). For that time after the switch it has less data, so it can report a run as idle too early.

## Rollback

**1.** Remove the collector first: `pipectl` leaves it running. If it writes to `cp-heapster-elk` beside `cp-heapster`, the charts show the average of both.

```bash
kubectl delete deploy cp-metrics-collector
```

**2.** If you changed `CP_VM_MONITOR_DEPLOY_NAMES` in step 4, put `cp-heapster-elk` and `cp-heapster` back in it.

With the install config that comes with `pipectl`, run `pipectl` without the `-env` options of step 4:

```bash
~/.pipe/pipectl install \
    <the options of the last install of this deployment, without the ones of step 4> \
    -s cp-heapster -s cp-api-srv -s cp-monitoring-srv -s cp-tinyproxy -s cp-vm-monitor
kubectl get deploy cp-heapster-elk cp-heapster
```

With an own install config (`-c`), first set all of these in the file. Edit it: `pipectl` reads an empty `-env` value as `1`.

```
CP_HEAPSTER_ELK_TYPE=elasticsearch
CP_HEAPSTER_ELK_INTERNAL_SCHEME=http
CP_HEAPSTER_ELK_INTERNAL_HOST=cp-heapster-elk.default.svc.cluster.local
CP_HEAPSTER_ELK_INTERNAL_PORT=30094
CP_HEAPSTER_ELK_AUTH_SECRET=
```

Expected: both deployments `1/1`.

**3.** Restart the autoscalers: `kubectl rollout restart deploy/<autoscaler>`. In another namespace, remove the added settings instead:

```bash
kubectl -n <namespace> set env deploy/<autoscaler> \
    CP_HEAPSTER_ELK_INTERNAL_SCHEME- CP_HEAPSTER_ELK_INTERNAL_HOST- \
    CP_HEAPSTER_ELK_INTERNAL_PORT- CP_HEAPSTER_ELK_AUTH_SECRET-
```

`cp-heapster-elk` starts with its data from before the switch. The API then deletes the days older than **`system.resource.monitoring.stats.retention.period`** (3 days by default), as always. The data written to the domain stays there.

If the collector wrote to `cp-heapster-elk` before the move, switch to it again: steps 2 and 5 of [Replace heapster with cp-metrics-collector](migrate_heapster_to_metrics_collector.md).

## After the move

Once a rollback is no longer needed, remove `/local/heapster-elk/data` on the node of step 1.
