# The API database on Amazon RDS

By default, `pipectl` runs the API database as the `cp-api-db` pod: PostgreSQL 16.4, with its data in
`/opt/postgresql/data` on one node. The database can be an Amazon RDS for PostgreSQL instance instead. It holds two
databases: `pipeline` for the API, the notifier and the search service, and `clair` for Clair, the docker image
scanner.

This page covers a new deployment on RDS and the manual move of an existing `cp-api-db` to RDS.

## Version

Use **RDS for PostgreSQL 18.7** (parameter group family `postgres18`).

It was tested with:

* the API tests, on PostgreSQL 18.7 over SSL, with a `pipeline` role that is not a superuser: all the Flyway
  migrations from an empty database, and the database tests of the API and of the search service
* a dump of a PostgreSQL 16.4 `pipeline` and `clair` (Clair v4) database, restored into 18.7 with the commands on this
  page
* a move of a 0.16 `pipeline` database into an RDS 18.7 instance with the commands on this page: the API ran on it
  over SSL, then it was rolled back and moved again
* Clair v2 (2.1.8) and Clair v4 (4.7.4), each on a new database on an RDS 18.7 instance, over SSL: both scanned an
  `ubuntu:20.04` image and found vulnerabilities
* a move of a Clair v2 database with test data from PostgreSQL 16.4 to 18.7 in docker, without SSL: Clair v2 started
  on it and read the moved data

At start, the API logs a warning that PostgreSQL 18.7 is newer than the latest version its Flyway supports (15). The
same warning is logged for 16.4. It does not stop the API.

## Rules

* Use the platform images of a 0.16 build that has [#5201](https://github.com/epam/cloud-pipeline/issues/5201).
  Earlier images ignore `PSG_CONNECT_PARAMS` and `CP_CLAIR_DATABASE_SSL_MODE`.
* Name the API database and its role `pipeline`, as in `cp-api-db`. Do not use the RDS master user for the
  services.
* Set `CP_CLAIR_VERSION` in every `pipectl` run: without it, `pipectl` installs Clair v4. Use `v2` for a new
  deployment. When you move an existing one, keep its version, see [Before](#before).
* RDS for PostgreSQL 15 and later accepts only SSL connections (`rds.force_ssl=1`). Set
  `PSG_CONNECT_PARAMS=?sslmode=require` and `CP_CLAIR_DATABASE_SSL_MODE=require`.
* `PSG_CONNECT_PARAMS` is added to the end of the JDBC URL, so it starts with `?`. Give it one option only: a
  value with `&` is lost when `pipectl` reads its config file back.
* Use only letters and digits in the passwords of the `pipeline` and `clair` roles. `pipectl` reads its config
  file with bash, and Clair puts its password into its config without quotes.
* Without `-s`, `pipectl` installs every service, `cp-api-db` too. So list each service to install with `-s`, and
  leave out `cp-api-db`. Without `-s cp-api-db`, `pipectl` does not create the `pipeline` and `clair` roles and
  databases, and `-e` (`CP_FORCE_DATA_ERASE`) does not drop them. You manage them on RDS yourself.
* Every later `pipectl` run needs the same RDS values, as `-env` options or in the `-c` config file. Without them,
  the services connect to `cp-api-db` again.
* Leave `cp-api-db` out of the deployments that `cp-vm-monitor` checks: set `CP_VM_MONITOR_DEPLOY_NAMES` to its
  default list (`monitor.k8s.deployment.names` in `deploy/docker/cp-vm-monitor/config/application.properties`)
  without `cp-api-db`.

## Settings

The `pipectl` parameters of the database, with `cp-api-db` and with RDS. The `cp-api-db` column has the defaults of
the install config, except the passwords and the Clair version; a deployment can have other values.

| Parameter | `cp-api-db` | RDS |
|---|---|---|
| `PSG_HOST` | `cp-api-db.default.svc.cluster.local` | the endpoint of the instance |
| `PSG_PORT` | `5432` | `5432` |
| `PSG_DB` | `pipeline` | `pipeline` |
| `PSG_USER` | `pipeline` | `pipeline` |
| `PSG_PASS` | the current value | the password of the `pipeline` role on RDS |
| `PSG_CONNECT_PARAMS` | not set | `?sslmode=require` |
| `CP_CLAIR_VERSION` | the current version | the same version; `v2` for a new deployment |
| `CP_CLAIR_DATABASE_HOST` | `cp-api-db.default.svc.cluster.local` | the endpoint of the instance |
| `CP_CLAIR_DATABASE_PORT` | `5432` | `5432` |
| `CP_CLAIR_DATABASE_DATABASE` | `clair` | `clair` |
| `CP_CLAIR_DATABASE_USERNAME` | `clair` | `clair` |
| `CP_CLAIR_DATABASE_PASSWORD` | the current value | the password of the `clair` role on RDS |
| `CP_CLAIR_DATABASE_SSL_MODE` | not set: Clair uses `disable` | `require` |
| `CP_VM_MONITOR_DEPLOY_NAMES` | not set: `cp-vm-monitor` checks its default list, `cp-api-db` too | `cp-api-srv,cp-notifier,cp-git,cp-git-sync,cp-edge,cp-docker-registry,cp-docker-comp,cp-clair,cp-search-elk,cp-search-srv,cp-heapster-elk,cp-heapster,cp-dav` |

Where to find the values:

* The current values of a deployment are in its `cp-config-global` config map, for example
  `kubectl get configmap cp-config-global -o jsonpath='{.data.PSG_HOST}'`. A missing key is "not set".
* The endpoint of the instance is on the "Connectivity & security" tab of the instance in the RDS console, or:
  `aws rds describe-db-instances --db-instance-identifier <instance> --query 'DBInstances[0].Endpoint.Address' --output text`
* The passwords of the `pipeline` and `clair` roles on RDS are the ones you set in
  [Create the roles and the databases](#create-the-roles-and-the-databases).

## Create the RDS instance

1. Create an RDS for PostgreSQL instance of the version above, in the VPC of the cluster. Keep the default port
   `5432`: the commands on this page use it. Its security group must allow port `5432` from the cluster nodes, and
   from the host you run `psql` and `pg_restore` on.
2. The default parameter group works. In your own group, keep `rds.accepted_password_auth_method` at `md5+scram`:
   Clair v2 needs MD5. `cp-api-db` runs with `max_connections=100`: check that the instance class
   gives at least that many (`SHOW max_connections;` in `psql`).
3. Turn on automated backups.

The commands below run the PostgreSQL 18 client in docker, on any host that can reach the instance.
`RDS_HOST` is the endpoint of the instance, `RDS_MASTER` is its master user.

```bash
export RDS_HOST=<the RDS endpoint>
export RDS_MASTER=<the RDS master user>
rds_psql() {
    docker run --rm -i -e PGPASSWORD -e PGSSLMODE=require postgres:18 \
        psql -h "$RDS_HOST" -v ON_ERROR_STOP=1 "$@"
}
```

## Create the roles and the databases

Run this as the master user. The master user of RDS is not a superuser: it must be a member of a role before it can
create a database owned by that role, so the script grants each role to it.

The `clair` role gets an MD5 password: Clair v2 cannot sign in with the default type (SCRAM). PostgreSQL 18 warns that
MD5 passwords are deprecated.

```bash
PGPASSWORD=<master password> rds_psql -U "$RDS_MASTER" -d postgres <<'EOF'
CREATE ROLE pipeline LOGIN PASSWORD '<pipeline password>';
GRANT pipeline TO CURRENT_USER;
CREATE DATABASE pipeline OWNER pipeline;
SET password_encryption = 'md5';
CREATE ROLE clair LOGIN PASSWORD '<clair password>';
RESET password_encryption;
GRANT clair TO CURRENT_USER;
CREATE DATABASE clair OWNER clair;
EOF
```

To change the `clair` password later, run both lines in one session:

```sql
SET password_encryption = 'md5';
ALTER ROLE clair PASSWORD '<clair password>';
```

The API creates its `pipeline` schema at the first start. Clair creates its tables at its first start.

## New deployment on RDS

Add these options to the `pipectl` command, and leave out `-s cp-api-db`:

```bash
-env PSG_HOST=<the RDS endpoint> \
-env PSG_PORT=5432 \
-env PSG_DB=pipeline \
-env PSG_USER=pipeline \
-env PSG_PASS=<pipeline password> \
-env 'PSG_CONNECT_PARAMS=?sslmode=require' \
-env CP_CLAIR_VERSION=v2 \
-env CP_CLAIR_DATABASE_HOST=<the RDS endpoint> \
-env CP_CLAIR_DATABASE_PORT=5432 \
-env CP_CLAIR_DATABASE_DATABASE=clair \
-env CP_CLAIR_DATABASE_USERNAME=clair \
-env CP_CLAIR_DATABASE_PASSWORD=<clair password> \
-env CP_CLAIR_DATABASE_SSL_MODE=require \
-env CP_VM_MONITOR_DEPLOY_NAMES=<the list from Settings above>
```

## Move an existing cp-api-db to RDS

The move is manual. The services are down from the backup to the switch, so plan a maintenance window. The
`cp-api-db` data directory is not changed: it stays as the rollback point.

Run the `kubectl` commands on a host with access to the cluster. Keep the files in one working directory.

### Before

1. Check that the services use `cp-api-db`. These commands must print `cp-api-db.default.svc.cluster.local` twice:

    ```bash
    kubectl get configmap cp-config-global -o jsonpath='{.data.PSG_HOST}{"\n"}'
    kubectl get configmap cp-config-global -o jsonpath='{.data.CP_CLAIR_DATABASE_HOST}{"\n"}'
    ```

    If one prints another name, that database runs in another deployment, and the commands below do not apply as
    written: they would copy the `cp-api-db` database, not the one in use.
2. Check which Clair version runs:

    ```bash
    kubectl get deploy cp-clair -o jsonpath='{.spec.template.spec.containers[0].image}{"\n"}'
    ```

    `clair-v4-<version>` is v4, `clair-<version>` is v2. The two versions do not share a database format, so keep the
    version. If it is v4, use `CP_CLAIR_VERSION=v4` where this page has `v2`.
3. Check the size of the databases. The dump and the restore take time in proportion to it:

    ```bash
    CP_API_DB_POD=$(kubectl get po -l cloud-pipeline/cp-api-db=true -o jsonpath='{.items[0].metadata.name}')
    kubectl exec "$CP_API_DB_POD" -- psql -U postgres -Atc \
        "SELECT datname, pg_size_pretty(pg_database_size(datname)) FROM pg_database WHERE datname IN ('pipeline', 'clair')"
    ```

4. Create the RDS instance, and the roles and the databases on it (see above). Give it more storage than the databases
   use now, with room to grow.
5. Save this query as `rowcounts.sql`. It prints the exact row count of every table:

    ```sql
    SELECT table_schema || '.' || table_name AS table_name,
           (xpath('/row/c/text()',
                  query_to_xml(format('SELECT count(*) AS c FROM %I.%I', table_schema, table_name), false, true, '')))[1]::text::bigint AS rows
    FROM information_schema.tables
    WHERE table_type = 'BASE TABLE' AND table_schema NOT IN ('pg_catalog', 'information_schema')
    ORDER BY 1;
    ```

### Back up

1. Find the pods of the deployment autoscalers. The first column is the namespace. The name of the deployment is
   the name of the pod without its last two `-` parts:

    ```bash
    kubectl get po -A -l cloud-pipeline/cp-deployment-autoscaler
    ```

    Note them, and scale each one to `0` (`kubectl scale deploy <name> -n <namespace> --replicas=0`). Otherwise
    they start the API again.
2. Save the config map, for the rollback. The file holds the passwords: keep it where only you can read it.

    ```bash
    kubectl get configmap cp-config-global -o yaml > cp-config-global.yaml
    ```

3. Save the replica counts, then stop every service that writes to the database:

    ```bash
    CP_DB_CLIENTS="cp-api-srv cp-notifier cp-search-srv cp-search-srv-nfs-only cp-clair"
    for d in $CP_DB_CLIENTS; do
        kubectl get deploy "$d" -o jsonpath='{.metadata.name} {.spec.replicas}{"\n"}' 2>/dev/null
    done > replicas.txt
    cat replicas.txt
    while read -r d n; do kubectl scale deploy "$d" --replicas=0; done < replicas.txt
    ```

4. Check that no one is connected to the two databases. The query must return no rows:

    ```bash
    kubectl exec "$CP_API_DB_POD" -- psql -U postgres -Atc \
        "SELECT datname, usename, client_addr FROM pg_stat_activity WHERE datname IN ('pipeline', 'clair')"
    ```

5. Dump both databases, check that each dump reads to its end, and count the rows:

    ```bash
    for db in pipeline clair; do
        kubectl exec "$CP_API_DB_POD" -- pg_dump -U postgres -Fc -d "$db" > "$db.dump"
        docker run --rm -v "$PWD":/d postgres:18 pg_restore -f /dev/null "/d/$db.dump" && echo "$db.dump is OK"
        kubectl exec -i "$CP_API_DB_POD" -- psql -U postgres -d "$db" -At -F' ' < rowcounts.sql > "$db.source.txt"
    done
    kubectl exec "$CP_API_DB_POD" -- psql -U postgres -d pipeline -Atc \
        "SELECT version FROM pipeline.schema_version ORDER BY installed_rank DESC LIMIT 1"
    ```

6. Copy the dumps to a safe place outside the cluster.

### Migrate

Restore each dump as the owner of its database. `--no-owner` makes that role the owner of every object. The roles
of `cp-api-db` are not copied: RDS has no superuser to restore them.

```bash
restore() {  # <database> <password>
    docker run --rm -v "$PWD":/d -e PGPASSWORD="$2" -e PGSSLMODE=require postgres:18 \
        pg_restore -h "$RDS_HOST" -U "$1" -d "$1" --no-owner --role="$1" --exit-on-error "/d/$1.dump"
}
restore pipeline '<pipeline password>'
restore clair '<clair password>'
```

If a restore fails, run `DROP DATABASE <db>;` and `CREATE DATABASE <db> OWNER <db>;` as the master user, and
restore again. The role stays.

### Check

The row counts on RDS must match the ones from `cp-api-db`:

```bash
check() {  # <database> <password>
    PGPASSWORD="$2" rds_psql -U "$1" -d "$1" -At -F' ' < rowcounts.sql > "$1.rds.txt"
    diff "$1.source.txt" "$1.rds.txt" && echo "$1: the row counts match"
}
check pipeline '<pipeline password>'
check clair '<clair password>'
PGPASSWORD='<pipeline password>' rds_psql -U pipeline -d pipeline -Atc \
    "SELECT version FROM pipeline.schema_version ORDER BY installed_rank DESC LIMIT 1"
```

The last `schema_version` must be the same as on `cp-api-db`.

### Switch

1. Edit the `cp-config-global` config map (`kubectl edit configmap cp-config-global`). Use the RDS column of
   [Settings](#settings):
    * change `PSG_HOST`, `PSG_PASS`, `CP_CLAIR_DATABASE_HOST` and `CP_CLAIR_DATABASE_PASSWORD`
    * set `PSG_CONNECT_PARAMS`, `CP_CLAIR_DATABASE_SSL_MODE` and `CP_VM_MONITOR_DEPLOY_NAMES`, adding the ones the
      config map does not have

    Every `pipectl` run builds this config map again from its config file. So put the same values, and
    `CP_CLAIR_VERSION`, into the `pipectl` options or the `-c` config file for later runs.

2. Stop `cp-api-db` and its backup worker, so a service that still points to it fails at once:

    ```bash
    kubectl scale deploy cp-bkp-worker-cp-api-db --replicas=0
    kubectl scale deploy cp-api-db --replicas=0
    ```

3. Start the services again, then restart `cp-vm-monitor` so it reads the new list:

    ```bash
    while read -r d n; do kubectl scale deploy "$d" --replicas="$n"; done < replicas.txt
    kubectl scale deploy cp-vm-monitor --replicas=0 && kubectl scale deploy cp-vm-monitor --replicas=1
    ```

4. Check the platform:
    * the `cp-api-srv` pod becomes ready, and its log (`kubectl logs deploy/cp-api-srv -c cp-api-srv`) has no
      Flyway or database errors
    * you can sign in, and open runs, pipelines and data storages
    * `cp-notifier` and `cp-search-srv` start, and their logs have no database errors
    * a security scan of one tool version finishes
5. Scale the deployment autoscalers back up, if there are any.

### Roll back

Roll back while users are still away: data written to RDS after the switch is lost.

1. Scale the deployment autoscalers to `0`, if there are any (see [Back up](#back-up), step 1). Then stop the
   services, with the `replicas.txt` saved at the backup:

    ```bash
    while read -r d n; do kubectl scale deploy "$d" --replicas=0; done < replicas.txt
    ```

2. Edit `cp-config-global` back to the values in `cp-config-global.yaml`, saved at the backup:
    * set `PSG_HOST`, `PSG_PASS`, `CP_CLAIR_DATABASE_HOST` and `CP_CLAIR_DATABASE_PASSWORD` back
    * set `PSG_CONNECT_PARAMS`, `CP_CLAIR_DATABASE_SSL_MODE` and `CP_VM_MONITOR_DEPLOY_NAMES` back, and delete the
      ones that `cp-config-global.yaml` does not have

    Make the same changes in the `pipectl` options and in the `-c` config file. `pipectl` writes the `-env` values
    into that file in place of the old ones, so check the file itself. Do not just delete the host and password
    lines: Clair has no default for them. Keep `CP_CLAIR_VERSION` as it is.

3. Start `cp-api-db` and its backup worker, then the services:

    ```bash
    kubectl scale deploy cp-api-db --replicas=1
    kubectl scale deploy cp-bkp-worker-cp-api-db --replicas=1
    while read -r d n; do kubectl scale deploy "$d" --replicas="$n"; done < replicas.txt
    kubectl scale deploy cp-vm-monitor --replicas=0 && kubectl scale deploy cp-vm-monitor --replicas=1
    ```

4. Check the platform, as in [Switch](#switch), step 4.
5. Scale the deployment autoscalers back up, if there are any.

### After

* RDS automated backups replace `cp-bkp-worker-cp-api-db`. Take a manual snapshot of the instance after the switch.
* Keep `cp-api-db`, scaled to `0`, and its data directory `/opt/postgresql/data` for an agreed time. Then remove
  the `cp-api-db` and `cp-bkp-worker-cp-api-db` deployments, the `cp-api-db` service and the data directory on its
  node.

## Known limits

* Clair v2 works on RDS only while PostgreSQL supports MD5 passwords.
* The first load of the vulnerability data of Clair v4 can need a lot of storage and memory: in a test, its database
  grew over 14 GB, and it took 14 GB of memory.
* The helper scripts of the GUI tests in `e2e/gui/scripts/` run SQL in the `cp-api-db` pod, so they do not work with
  RDS.
