# Move the search Elasticsearch to AWS OpenSearch

For an AWS deployment whose search services use `cp-search-elk`, the Elasticsearch 6.8 in the cluster. After the move they use an Amazon OpenSearch Service domain: the global search, the billing reports, the system logs and the storage request statistics. Run the commands on the Kubernetes master, as `root`.

The data is copied from `cp-search-elk` to the domain while the platform still runs on `cp-search-elk`. Then `pipectl` switches the services to the domain. `cp-search-elk` is removed, and its data stays on its node for a rollback.

The deployment must already run a 0.16 version whose curator image has the copy script: `kubectl exec deploy/cp-search-elk-curator -- ls /opt/copy-indices.py`. Update it first, if it does not.

A new deployment needs only steps 2 and 6: create the domain, and pass the settings of step 6 to its first `pipectl install`.

## 1. Check the deployment

```bash
kubectl get deploy cp-search-elk cp-search-elk-curator
kubectl get cm cp-config-global -o jsonpath='{.data.CP_SEARCH_ELK_TYPE} {.data.CP_SEARCH_ELK_INTERNAL_HOST}:{.data.CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT}{"\n"}'
kubectl get nodes -l cloud-pipeline/cp-search-elk=true -o name
ES=$(kubectl get cm cp-config-global -o jsonpath='http://{.data.CP_SEARCH_ELK_INTERNAL_HOST}:{.data.CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT}')
kubectl exec deploy/cp-search-elk-curator -- curl -s "$ES/_cat/indices?h=index,docs.count,store.size&s=index"
```

Expected: both deployments `1/1`, type `elasticsearch`, the node of `cp-search-elk`, and its indices with their document counts:

```
NAME                    READY   UP-TO-DATE   AVAILABLE   AGE
cp-search-elk           1/1     1            1           ...
cp-search-elk-curator   1/1     1            1           ...
elasticsearch cp-search-elk.default.svc.cluster.local:30091
node/<node>
cp-billing-pipeline-run-2026-12   1520 1.1mb
cp-pipeline-run                  48210  52mb
...
security_log-2026.12.24-000031    9312 4.2mb
```

The size of all the data, on that node: `du -sh /opt/search-elk/data`.

## 2. Create the domain

Create an Amazon OpenSearch Service domain:

- **Engine**: OpenSearch **2.19**. The platform does not work with OpenSearch 3.
- **Compatibility mode**: on (**Enable compatibility mode**, or `--advanced-options override_main_response_version=true` of `aws opensearch create-domain`). The domain then reports version 7.10.2, which the curator and Filebeat need. For a domain that exists already: `PUT _cluster/settings` with `{"persistent": {"compatibility.override_main_response_version": true}}`.
- **Deployment**: without **Multi-AZ with Standby**. The platform creates its indices without replicas, as on `cp-search-elk`. Storage: at least 1.5 times the size of `/opt/search-elk/data`.
- **Network**: **VPC access**, in the VPC of the cluster. Its security group allows TCP `443` from the cluster nodes.
- **Fine-grained access control**: on, with a master user of the internal user database. The platform logs in as this user. Its name and password may hold only letters, digits and `-_.@%+`: the installer reads the install config with a shell, and stops otherwise.
- **Access policy**: **Only use fine-grained access control**.

**Snapshots of the security logs** (optional). Without them, the curator does not back up the security logs, and still deletes the indices older than `CP_SECURITY_LOGS_ROLLOVER_DAYS`. To have them:

1. Create an IAM role for the domain: trusted entity `es.amazonaws.com`, with `s3:ListBucket` on the system bucket (`CP_PREF_STORAGE_SYSTEM_STORAGE_NAME`) and `s3:GetObject`, `s3:PutObject`, `s3:DeleteObject` on `arn:aws:s3:::<system bucket>/opensearch/log_backup_repo/*`.
2. Allow the IAM identity of the platform `iam:PassRole` on that role, and `es:ESHttpPut` on `arn:aws:es:<region>:<account>:domain/<domain>/*`. This identity is the user of the cloud credentials of the deployment (the `cp-cloud-credentials` secret), or the instance role of the node of `cp-search-elk-curator` if there are none.
3. In the domain, map that identity to the `manage_snapshots` role: **OpenSearch Dashboards** > **Security** > **Roles** > `manage_snapshots` > **Mapped users**. The ARN of an IAM user goes under **Users**, the ARN of a role under **Backend roles**.
4. If the system bucket is encrypted with a KMS key, allow the role of item 1 `kms:GenerateDataKey` and `kms:Decrypt` on that key, in the key policy too.

The curator then keeps the snapshots in `s3://<system bucket>/opensearch/log_backup_repo`.

## 3. Check the domain from the cluster

```bash
read -rp 'Domain endpoint, without https://: ' OS_HOST
read -rsp 'Master user, as user:password: ' OS_AUTH; echo
kubectl exec deploy/cp-search-elk-curator -- curl -s --max-time 20 -w '\n%{http_code}\n' -u "$OS_AUTH" "https://$OS_HOST/" \
    | grep -E '"number"|^[0-9]{3}$'
```

Expected: `"number" : "7.10.2",` and `200`. `000`: the network or the security group. `401`: the user or the password. Another number: the compatibility mode is off.

The commands of steps 5 and 6 use `ES` of step 1, and `OS_HOST` and `OS_AUTH` of this step. In a new shell, run these three lines again.

## 4. Back up

A snapshot of all the indices of `cp-search-elk`, to `s3://<system bucket>/opensearch_migration`:

```bash
kubectl exec deploy/cp-search-elk-curator -- bash -c '
ES=http://$CP_SEARCH_ELK_INTERNAL_HOST:$CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT
curl -s -XPUT "$ES/_snapshot/opensearch_migration" -H "Content-Type: application/json" \
     -d "{\"type\": \"s3\", \"settings\": {\"bucket\": \"$CP_PREF_STORAGE_SYSTEM_STORAGE_NAME\", \"base_path\": \"opensearch_migration\"}}"; echo
curl -s -XPUT "$ES/_snapshot/opensearch_migration/before-opensearch?wait_for_completion=true" -H "Content-Type: application/json" \
     -d "{\"indices\": \"*,-.*\", \"include_global_state\": false}" | jq -c ".snapshot | {state, shards}"'
```

Expected:

```
{"acknowledged":true}
{"state":"SUCCESS","shards":{"total":42,"failed":0,"successful":42}}
```

OpenSearch 2 cannot restore this snapshot: it is for a rollback to `cp-search-elk`.

## 5. Copy the data

```bash
nohup kubectl exec deploy/cp-search-elk-curator -- python3 /opt/copy-indices.py \
    --source "$ES" --target "https://$OS_HOST:443" --target-auth "$OS_AUTH" > copy-indices.log 2>&1 &
tail -f copy-indices.log
```

The script creates each index on the domain with the mapping, the analysis and the aliases of `cp-search-elk`, and copies its documents. The `security_log` alias is not copied: the curator creates it on the domain in step 6, with a new index. The script ends with the document counts:

```
Copying cp-billing-pipeline-run-2026-12
...
index                                                              source       target   failed
cp-billing-pipeline-run-2026-12                                      1520         1520        0
cp-pipeline-run                                                     48210        48210        0
...
security_log-2026.12.24-000031                                       9320         9312        0
```

Expected: the same counts and `0` failed. The services keep writing to `cp-search-elk` during the copy, so the newest indices may be a few documents behind. The documents written after the copy are not on the domain: run the same command again just before step 6. A second run writes all the documents again, by id, and removes a storage index that the search service has rebuilt under another name since the first run. Do not run the copy after step 6.

The copied `security_log` indices get a new creation date on the domain. So the curator deletes them `CP_SECURITY_LOGS_ROLLOVER_DAYS` (31 by default) after the copy, not after their first day.

## 6. Switch

The API, EDGE and the other services in the list restart: plan a short break for the users.

```bash
~/.pipe/pipectl install \
    <the options of the last install of this deployment> \
    -env CP_SEARCH_ELK_TYPE=opensearch \
    -env CP_SEARCH_ELK_INTERNAL_HOST=<domain endpoint, without https://> \
    -env CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT=443 \
    -env CP_SEARCH_ELK_INTERNAL_SCHEME=https \
    -env CP_SEARCH_ELK_AUTH_SECRET=<user>:<password> \
    -env CP_SEARCH_ELK_BACKUP_SERVICE_ROLE_ARN=<ARN of the snapshot role of step 2> \
    -s cp-search -s cp-api-srv -s cp-edge -s cp-tinyproxy -s cp-billing-srv -s cp-vm-monitor
```

Leave out `CP_SEARCH_ELK_BACKUP_SERVICE_ROLE_ARN` without snapshots. Do not add `-e` (`--erase-data`): it deletes `/opt/search-elk`, the data of the rollback.

Each `pipectl install` builds the `cp-config-global` ConfigMap again, from its install config and its `-env` options. With the install config that comes with `pipectl`, pass the same `-env` options to every later `pipectl install` of this deployment, for any service. A run without them writes the settings of `cp-search-elk` to the ConfigMap: the services it deploys, and every service pod that restarts later, lose the search and the logs. With an own install config (`-c`), `pipectl` writes the `-env` values to that file, and they stay there.

`CP_SEARCH_ELK_AUTH_SECRET` is stored in plain text, as the other passwords of the platform: in the install config and in the `cp-config-global` ConfigMap.

## 7. Check

```bash
kubectl get deploy cp-search-elk cp-search-elk-curator cp-search-srv
kubectl logs deploy/cp-search-elk-curator | grep -A1 -E 'compatibility mode|Security log index|^[0-9]{3}$|ERROR|Traceback'
kubectl exec deploy/cp-search-elk-curator -- bash -c \
    'curl -s -u "$CP_SEARCH_ELK_AUTH_SECRET" "https://$CP_SEARCH_ELK_INTERNAL_HOST/_cat/indices/security_log-*?h=index,docs.count&s=index"'
```

Expected:

```
Error from server (NotFound): deployments.extensions "cp-search-elk" not found
NAME                    READY   UP-TO-DATE   AVAILABLE   AGE
cp-search-elk-curator   1/1     1            1           ...
cp-search-srv           1/1     1            1           ...
[...] OpenSearch reports version 7.10.2: the compatibility mode is on
[...] Security log index is ready: security_log writes to security_log-2026.12.24-000032
200
security_log-2026.12.24-000031 9320
security_log-2026.12.24-000032 15
```

The `200` line and the line after it are the answer to the registration of the snapshot repository; they are absent without snapshots. Another code, or a `Traceback`, means the registration failed: the line after it says why, see the snapshot items of step 2. The new `security_log` index gets new documents within a minute of a sign-in.

Then, in the GUI:

- the global search finds a run, a tool and a file that it found before;
- the billing reports show the months before the switch;
- **Settings** > **System logs** shows the events before the switch, and a new sign-in;
- **Settings** > **Preferences** > **Search**: **`search.elastic.host`** is the domain endpoint, **`search.elastic.port`** `443`, **`search.elastic.scheme`** `https` and **`search.elastic.version`** `V7`.

## Rollback

With the install config that comes with `pipectl`, run it without the `-env` options of step 6:

```bash
~/.pipe/pipectl install \
    <the options of the last install of this deployment, without the ones of step 6> \
    -s cp-search -s cp-api-srv -s cp-edge -s cp-tinyproxy -s cp-billing-srv -s cp-vm-monitor
kubectl get deploy cp-search-elk
```

Expected: `cp-search-elk` `1/1`, with its data of before the switch. The data written to the domain after the switch stays there.

With an own install config (`-c`), set there `CP_SEARCH_ELK_TYPE=elasticsearch`, the host, port and scheme of step 1 (`cp-search-elk.default.svc.cluster.local`, `30091`, `http`), and empty `CP_SEARCH_ELK_AUTH_SECRET=` and `CP_SEARCH_ELK_BACKUP_SERVICE_ROLE_ARN=`. Edit the file: `pipectl` reads an empty `-env` value as `1`.

If `/opt/search-elk/data` is lost, restore the snapshot of step 4 once `cp-search-elk` runs:

```bash
kubectl exec deploy/cp-search-elk-curator -- bash -c '
ES=http://$CP_SEARCH_ELK_INTERNAL_HOST:$CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT
curl -s -XPUT "$ES/_snapshot/opensearch_migration" -H "Content-Type: application/json" \
     -d "{\"type\": \"s3\", \"settings\": {\"bucket\": \"$CP_PREF_STORAGE_SYSTEM_STORAGE_NAME\", \"base_path\": \"opensearch_migration\"}}"; echo
curl -s -XDELETE "$ES/*,-.*"; echo
curl -s -XPOST "$ES/_snapshot/opensearch_migration/before-opensearch/_restore?wait_for_completion=true" -H "Content-Type: application/json" \
     -d "{\"indices\": \"*,-.*\", \"include_global_state\": false}" | jq -c ".snapshot.shards // ."'
kubectl rollout restart deploy/cp-search-elk-curator
```

Expected: `{"acknowledged":true}` twice, and the shards with `"failed":0`. The services keep writing while the command runs. If a write creates an index between the delete and the restore, the restore fails with an error that names it: run the command again. The restart makes the curator check the `security_log` alias again.

## After the move

Once a rollback is no longer needed, remove `/opt/search-elk/data` and `/opt/search-elk/backup` on the node of step 1. Keep `/opt/search-elk/log`: the curator writes its log there.

The folders `opensearch_migration` and `log_backup_repo` of the system bucket hold the snapshots of `cp-search-elk`. Only Elasticsearch 6 or 7 can restore them, and `log_backup_repo` holds the only copy of the security logs older than `CP_SECURITY_LOGS_ROLLOVER_DAYS`. Remove them only if those logs need not be kept.
