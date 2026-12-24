# Dev sandbox

A throw-away AWS sandbox for live testing: a Kubernetes 1.15.4 master on EC2, in a shared AWS
account, tagged with the developer it belongs to and the time it expires. `scripts/sandbox.sh`
checks the account, builds the host image the master starts from, creates the master, opens a
tunnel between it and the containers on your workstation, runs the platform's API and its GUI
there against it, shows it, extends it and removes it.

The expiry is a tag, and nothing in `sandbox.sh` acts on it. The reaper in `lambda/`, which a
person deploys once per account and region, terminates the instances that have expired ("The
reaper", below). Without it, an expired sandbox runs, and costs, until `down` removes it.

## What you need

- **Docker and git.** Every AWS step runs in a tools image (`docker/tools.Dockerfile`: AWS CLI v2,
  the Session Manager plugin, OpenSSH, jq, kubectl 1.15), built on first use and again whenever
  `docker/` changes. Docker must be able to mount your home directory, which holds the checkout and
  `~/.aws`.
- **In the AWS account**, all of it already there. `sandbox.sh check` looks at each item below, and
  `up` and `ami` run it before they launch anything, and launch nothing when an item fails. Of the
  credentials it sees only that they work, not what they may do; of the instance types, only that
  the zone offers them, not that they are x86_64:
  - a VPC, and an available subnet in it with free addresses;
  - a way from that subnet to the internet. The instances get no public IP, and they download
    packages, Docker, the Kubernetes RPMs and the system images from the internet (the Amazon Linux
    repositories and the `cloud-pipeline-oss-builds` S3 bucket), and reach SSM through it too. The
    subnet's route table, its own or else the VPC's main one, needs an active `0.0.0.0/0` route to
    a NAT gateway that is available. A route to an internet gateway is refused; any other
    target, such as a transit gateway, is taken on trust, with a warning. A subnet that gives
    instances a public IP on launch gets a warning too: the sandbox's own instances ask for none,
    but the platform's workers take the subnet's default;
  - one or more security groups in the VPC: at least one of them allows all traffic from itself,
    for the master and the workers, and one allows outbound TCP 443 to `0.0.0.0/0`;
  - an instance profile for the master and the image builder, whose role has
    `AmazonSSMManagedInstanceCore` attached. One for the workers is optional; without that policy
    the workers only cannot be reached through SSM, which `check` warns about;
  - the master and worker instance types offered in the subnet's availability zone;
  - credentials of your own that may make the calls the scripts make:
    - `check`, which only reads: `sts:GetCallerIdentity`, `ec2:DescribeVpcs`,
      `ec2:DescribeSubnets`, `ec2:DescribeRouteTables`, `ec2:DescribeNatGateways`,
      `ec2:DescribeSecurityGroups`, `ec2:DescribeInstanceTypeOfferings`, `iam:GetInstanceProfile`
      and `iam:ListAttachedRolePolicies`. Without the two IAM ones, `check` warns that it could
      not look at the instance profiles, and passes;
    - the other commands: `ec2:RunInstances`, `ec2:CreateTags`, `ec2:DescribeInstances`,
      `ec2:DescribeImages`, `ec2:CreateImage`, `ec2:RebootInstances`, `ec2:TerminateInstances`,
      `ec2:DeleteTags` (for `ami --rebuild`), `iam:PassRole` on the instance profiles' roles,
      `ssm:GetParameter`, `ssm:DescribeInstanceInformation`, `ssm:SendCommand`,
      `ssm:GetCommandInvocation`, and `ssm:StartSession` on the instances and on the
      `AWS-StartSSHSession` document;
    - `services` and `down`, for the key pair the platform's nodes start with:
      `ec2:DescribeKeyPairs`, `ec2:ImportKeyPair`, `ec2:CreateTags` on key pairs, and
      `ec2:DeleteKeyPair`. The API that `services` runs makes its own calls with the same
      credentials: it starts and stops the platform's nodes;
    - `services`, for the storage role ("Storage access", below): `sts:AssumeRole` on the role
      `CP_SANDBOX_STORAGE_ROLE` names, whose trust names the principal of these credentials.
      Without it, `services` warns, and the GUI cannot upload to a storage or download from one;
    - `services --with async-tasks` and `down`, for the sandbox's own archive bucket:
      `s3:ListAllMyBuckets`, which takes `Resource: "*"`, and `s3:CreateBucket`,
      `s3:GetBucketTagging`, `s3:PutBucketTagging`, `s3:PutBucketCORS`, `s3:ListBucket`,
      `s3:DeleteObject` and `s3:DeleteBucket` on `cp-sandbox-*` buckets.

    Prefer a profile with short-lived credentials, such as SSO or a role it assumes, or the keys
    of an IAM user of their own with only these permissions. The API that `services` runs hands
    its credentials to every run's pod, and its log holds them ("A run", below). `check` warns of
    long-term keys: an access key ID that starts with `AKIA`, or no session token.
- **For `services`**, Docker that gives a container `/dev/net/tun` and `NET_ADMIN`, as Docker
  Desktop and Colima do, and room for the images it uses, about 2 GB: PostgreSQL's, the API's,
  and the JDK the jar is built with, besides Gradle's cache. `services --with` needs about 1.3 GB
  more, for Elasticsearch's image, and, on an arm64 workstation, Docker that runs amd64 images:
  `docker run --rm --platform linux/amd64 alpine uname -m` prints `x86_64`.
- **For `ui`**, room for Node's image, about 1.3 GB, and for `client/node_modules`, about 800 MB,
  in each checkout it runs from.
- **The reaper**, in the account and region, unless someone has deployed it already: it
  terminates what has expired ("The reaper", below).

## Config

`.env.sandbox.local` in the repository root, gitignored. The first command you run copies the
template, `sandbox.env.example`, there and stops; fill it in. A command names the keys still
missing, never their values.

Docker reads the file as `--env-file`: `KEY=value` or `KEY="value"`, no `export`, and no comment
after a value. Credentials are either `AWS_PROFILE`, a profile in `~/.aws` (mounted read-only), or
the key variables.

Working in a git worktree, the scripts use the worktree's own `.env.sandbox.local` when there is
one, and otherwise the main checkout's. `CP_SANDBOX_ENV_FILE` points them at another file.

## Commands

```bash
S=.agents/skills/dev-sandbox/scripts/sandbox.sh

$S check                 # check the config against the account; changes nothing
$S ami                   # find the shared host image, or build it if this version has none
$S ami --rebuild         # list what a new build would replace
$S ami --rebuild --yes   # build a new host image, and take the version's tag off the old one
$S up                    # launch the master and install Kubernetes on it
$S connect               # open the tunnel to the master, for the containers on your workstation
$S connect --stop        # close it
$S services              # run the API from this checkout, here, against the sandbox, and configure it
$S services --with all   # and the billing, search, monitoring and storage async task services
$S services --with billing,search --search-url https://<host>
                         # with a search server of your own, an AWS OpenSearch domain say
$S services --idp        # and an identity provider of the sandbox's own, to sign in through
$S services --pipe-common-from-checkout
                         # and serve the runs this checkout's pipe-common, not the published build's
$S services --build      # build the jars again first
$S services --stop       # remove the containers services runs
$S services --log        # the API's log, its tokens and credentials blanked out
$S services --log search # the log of another: db, elasticsearch, billing, search, monitoring, async-tasks
$S api GET whoami        # one call to the API's REST API, as its admin ("A run", below)
$S ui                    # run this checkout's GUI against the API, at http://localhost:3100/ say
$S ui --port 3200        # on that port
$S ui --stop             # remove its container
$S status                # local sandboxes, their containers and networks, and your instances
$S extend --hours 24     # move the expiry 24 hours later
$S down                  # list what would be removed
$S down --yes            # terminate the instances, delete the key pair and the archive bucket,
                         # remove the local state and the containers, network and volumes
$S services --source ../other-checkout
                         # build and run the code of another checkout, a release branch's say

.agents/skills/dev-sandbox/scripts/tools.sh --sandbox <name> kubectl get nodes
```

Every command takes `--source <dir>`: the top level of another checkout, whose code `services`
and `ui` build and run, and whose deployment files `up` and `services` read, in place of the
checkout these scripts are in. The config and the local state stay those of the scripts' checkout.
It is how a branch without these scripts, a release branch say, is run against a sandbox: run the
scripts of a checkout that has them, with `--source` naming the branch's worktree. The code there
has to be one the scripts know how to run: `ui`, for one, runs `npm start`.

- `--name <name>` picks a sandbox; without it, a command uses the only local one. A new sandbox is
  named `<owner>-<4 random characters>`; `up --new` starts another one next to it.
- `up` runs `check`, finds the host image (building it first if there is none), launches the
  master from it, and waits until SSM reports it online. It then copies
  `scripts/host/install-master.sh` to the master with Run Command, together with the sandbox's
  kubeadm config and the network plugin `deploy/contents/k8s/kube-system/canal.yaml`, and runs it
  there: Docker 20.10.24, the Kubernetes 1.15.4 RPMs and the system images, `kubeadm init`, and the
  network plugin, until the master node is `Ready`. The system images hold every image the master
  runs, so it pulls none. Of them, `install-master.sh` checks only the network plugin's flannel
  image: before `kubeadm init`, it stops when Docker lacks a flannel image that `canal.yaml` names.
  Last, it copies the master's kubeconfig and join token into the local state over SSH through a
  Session Manager session, so that they never pass through the account's Run Command history, and
  points the kubeconfig at the address the tunnel gives the master's Kubernetes API ("The tunnel",
  below). Allow 10 to 15 minutes, and 20 more when the host image has to be built first.
- `up` is safe to run again: it picks up the running master instead of launching a second one, and
  `install-master.sh` skips what it has done already, and undoes a `kubeadm init` that stopped
  half-way before it runs another. For a master that runs already, `up` skips `check`. It launches
  nothing when `check` fails, when it cannot list the sandbox's instances, or when another owner's
  instances carry the name. A refused `up` leaves no local state behind.
- `--dry-run` on any command prints the AWS calls, and the Docker calls that would change
  something, and changes nothing, locally or in AWS.
- `scripts/tools.sh <command>` runs any command in the tools image with the same mounts and config,
  for example `scripts/tools.sh aws sts get-caller-identity`. With `--sandbox <name>` first, the
  container joins the sandbox's Docker network, with `KUBECONFIG` set to its kubeconfig, so that
  `kubectl` reaches the master through the tunnel.
- On the instances, the scripts log to `/var/log/cp-sandbox/`, which only root can read.
  `kubeadm-init.log` there holds the join token.

## The tunnel

The master has no public address, so nothing on your workstation reaches it directly. `connect`
opens SSH to it through a Session Manager session (`AWS-StartSSHSession`), with the sandbox's
key, and keeps it open in a container: `cp-sandbox-<name>-tunnel`, which runs the tools image
detached on a Docker network of the sandbox's own, `cp-sandbox-<name>`. The session carries three
forwards:

| From | To | For |
|---|---|---|
| `cp-sandbox-<name>-master:6443`, on the network: the tunnel container's alias there | the master's Kubernetes API | the containers on the network: the kubeconfig in the local state names this address, and the API server's certificate carries the name |
| `<private IP>:9999` on the master | `api:9999` on the network | the platform's nodes, which reach the API on the master's private address: a container on the network named, or aliased, `api` serves them |
| a SOCKS proxy at `cp-sandbox-<name>-master:1080`, on the network | whatever address the master connects to | the containers on the network, which reach the VPC through it: the API's container routes the VPC's addresses there ("Local services", below) |

- Start a container on the network to use the tunnel: `docker run --network cp-sandbox-<name>
  ...`, or a Compose service on that network as an external one. `scripts/tools.sh --sandbox
  <name>` runs a tools container there.
- `connect` checks the sandbox before it starts anything: the master named in the local state
  runs, and up has fetched its kubeconfig. Once the container runs, it waits up to three minutes
  for `kubectl get nodes` to answer through the tunnel, checks over SSH that the master listens on
  `<private IP>:9999`, which `install-master.sh` lets sshd do (`GatewayPorts clientspecified`),
  and that the SOCKS proxy reaches the master's Kubernetes API at its private address. It prints
  the nodes. When a check fails, it shows the end of the tunnel's log and removes the container.
- `connect` is safe to run again: it leaves a tunnel container that runs, checks it again, and
  replaces one that has stopped.
- The tunnel opens SSH again when a session ends, as when Session Manager closes one. After five
  sessions in a row that each ended within a minute, it gives up and the container stops; `connect`
  starts it again. It does not come back by itself after Docker restarts.
- Before each session, the tunnel ends every SSH session on the master that still listens on
  `<private IP>:9999`, and its log names them. A session that ends without closing its connection,
  as when `connect --stop` removes the container, stays on the master with its forward
  until Session Manager closes the connection, many minutes later, and until then no new session
  can bind the port. Only a tunnel's session listens there.
- The tunnel keeps the credentials it started with: the config's values, and a copy of `~/.aws` as
  it was then. A session that is open stays open, but once those credentials expire, one that ends
  cannot open again, even after you renew them, and the tunnel gives up. Renew them, then run
  `connect` again.
- The master's `<private IP>:9999` is open to whatever its security groups let in, and those allow
  all traffic between their members: in a shared account, other developers' instances in the same
  groups can reach the API on your workstation through it too. The other way, any container on
  the sandbox's network reaches the VPC through the SOCKS proxy, as the master would.
- The tunnel container holds the config in its environment, as every tools container does. Its
  log is `docker logs cp-sandbox-<name>-tunnel`.
- `connect --stop` removes the tunnel container and leaves the network, for the containers still
  attached to it. `down --yes` removes both, after the instances: every container, network and
  volume labelled `cp-sandbox=<name>`. A network or a volume that a container without that label
  still uses is left, and named.
- `connect` runs the scripts of the checkout you run it from, mounted into the container. Removing
  that checkout, a worktree say, breaks the tunnel the next time it starts.

## Local services

`services` runs the platform's API on your workstation, built from the checkout you run it from,
or the one `--source` names, against the sandbox, with the tunnel open (`connect`). It runs two
containers on the sandbox's network, both labelled `cp-sandbox=<name>`, and five more with
`--with all` ("Billing, search and monitoring" and "Storage async tasks", below):

| Container | On the network as | What |
|---|---|---|
| `cp-sandbox-<name>-db` | `db` | PostgreSQL of the version the platform's installer deploys, `PSG_VERSION` in `deploy/contents/install/install-config`, its data in the volume `cp-sandbox-<name>-db` |
| `cp-sandbox-<name>-api` | `api` | the API, on Java 21, serving HTTPS on port 9999: the tunnel's remote forward leads the master's `<private IP>:9999` there, for the platform's nodes |

In order, `services`:

1. builds the API's jar and jwt-generator's, when either is missing or with `--build`, with
   Gradle in Docker: `./gradlew :api:bootJar :jwt-generator:shadowJar`, the lightest build
   that gives a runnable jar. It serves `launch.sh` and `init.sh` from the checkout, and no UI.
   Gradle runs as you, so that what it writes in the checkout stays yours, with its home and cache
   in `.gradle-home` in the local state root;
2. builds the API's image, `docker/api.Dockerfile`, when it has changed: Java 21, Python 3.12 with
   the packages of `scripts/autoscaling/requirements.txt` and pipe-common, for the node scripts
   the API runs, OpenSSH's client, for what the API does on a run's node ("A run", below), and
   tun2socks;
3. in the tools image, `services-prepare`:
   - looks up the VPC's address ranges, and refuses a sandbox network that overlaps them;
   - imports the sandbox's SSH key as the EC2 key pair `cp-sandbox-<name>`, tagged as the
     sandbox's, which the platform starts its nodes with;
   - makes the API's TLS key and its JWT key pair, and picks the sandbox's block of run IDs;
   - writes `api.properties`: `api/profiles/dev/application.properties` with the database, the
     node scripts of the checkout (`scripts/autoscaling/aws/`), the master
     (`kube.master.ip`, the join token, the CA cert hash), `kube.cluster.name`
     (`cp-sandbox-<name>`, which only EKS nodes use, but without which `nodeup.py` fails), and
     the API's address on the master for `api.host`, the launch and init script URLs, and the
     URLs of the scripts the API runs on a run's node, under `commit-run-scripts/`, which the jar
     holds;
4. mints two tokens for the platform's admin, `pipe_admin`, with jwt-generator: the one the
   scripts and the services use, valid 30 days, and the one the master's registry notifies the API
   with ("The registry", below);
5. in the tools image, `services-master`: runs `scripts/host/install-services.sh` on the master
   with Run Command:
   - a Docker registry, `registry:2.8.3` on port 5000, with a self-signed certificate for the
     master's private address, a login, and notifications to the API ("The registry", below);
   - its tools, from two sources ("The tools", below): every
     `scripts/host/dockers/<image>-<tag>.Dockerfile`, built on the master and pushed as
     `library/<image>:<tag>`, and every image `CP_SANDBOX_TOOLS_LIST` names, pulled from the
     platform's published tool images and pushed under the name its tag gives;
   - the files a run's `launch.sh` downloads (pipe-common, `pipe`, gpustat, fsbrowser), taken
     from a published build of the platform and served at `http://<private IP>:8090/`. The build
     is the newest `cloud-pipeline.<version>.tgz` under
     `https://cloud-pipeline-oss-builds.s3.amazonaws.com/builds/develop/`, unless
     `CP_SANDBOX_DISTRIBUTION_URL` names another; so pipe-common and `pipe` need no local build.
     With `--pipe-common-from-checkout`, pipe-common is this checkout's ("pipe-common from the
     checkout", below).

   Then it fetches the registry's certificate and its user's password over SSH;
6. starts the database, and then the API, which takes three to four minutes to start, Flyway
   creating the schema the first time;
7. moves the sequences of run IDs and pool node IDs (`pipeline.s_pipeline_run`,
   `pipeline.s_free_nodes`) to the sandbox's block: the node scripts find a node's instance by its
   `Name` tag, the run ID, across the whole region, so each sandbox takes 100000 IDs of its own,
   at random, from 100000000 up;
8. through the API's REST API, as the admin, `services-configure`: the region from the config,
   as the default one, with the key pair; the preferences below; the master's registry, with its
   certificate and its user's login, without the platform's own registry authentication, its tool
   group `library` and each of its tools. It prints what the API reads back.

| Preference | Value |
|---|---|
| `cluster.networks.config` | the region, the subnet, the security groups, the host image, `scripts/autoscaling/init_multicloud_v1.15.4_al2023.sh`, the worker instance profile, and the sandbox's four tags with `cp-sandbox-role=worker` |
| `cluster.allowed.instance.types`, `.docker`, `cluster.instance.type` | `CP_SANDBOX_WORKER_INSTANCE_TYPE`, the only type the API launches |
| `cluster.max.size` | 2 |
| `cluster.spot` | false: on-demand nodes |
| `cluster.keep.alive.policy`, `cluster.keep.alive.minutes` | `IDLE_MINUTES` and 5: a node goes once it has been idle 5 minutes, where the platform's default policy would keep it until the end of its first hour |
| `base.api.host` | `https://<private IP>:9999/pipeline/restapi/` |
| `base.pipe.distributions.url` | `http://<private IP>:8090/` |
| `commit.username`, `commit.deploy.key` | `ec2-user`, and `/root/.ssh/cp-sandbox-node-key.pem`, the copy of the sandbox's SSH key that the API's container keeps: what the API logs in to a run's node with. Neither is visible, as the platform's installer sets them |
| `commit.additional.envs.to.clean` | the API's default, `CP_EXEC_TIMEOUT`, and `CP_ACCOUNT_ID_<region ID>`, `CP_ACCOUNT_KEY_<region ID>`, `CP_ACCOUNT_TOKEN_<region ID>`: a commit blanks them in the image's environment, so that the AWS credentials a run's container holds ("A run", below) do not go to the master's registry with it |

- `services` is safe to run again: the master's steps skip what is done, a database that runs
  is left, an API that runs on the same image, jar and settings is left, and the configuration
  creates only what is missing. It sets the preferences again, so run it after `extend`: the
  worker tag `cp-sandbox-expires` comes from the sandbox's expiry at the time.
- The API reaches the VPC as if it ran there: its container routes the VPC's addresses through
  the tunnel's SOCKS proxy, with tun2socks, for the API and the node scripts it runs. The API
  checks `base.api.host` and `base.pipe.distributions.url` when they are set, and reaches the
  registry, at the master's private address, and a connection to `<private IP>:9999` there comes
  back to the API itself through the tunnel. Anything else, AWS included, goes from your
  workstation, with your credentials.
- tun2socks accepts a TCP connection before the SOCKS proxy has reached the address, so a check
  that only connects passes whatever listens there: `nodeup.py`'s wait for port 8888 on a new
  node passes as soon as the node runs. What `nodeup.py` waits for next, the node joining the
  cluster and turning `Ready`, holds.
- The API's REST API takes the admin token in `admin-token.secret`; there is no sign-in, unless
  `services --idp` has given the sandbox an identity provider ("An identity provider", below), and
  the API serves no UI: `sandbox.sh ui` runs the GUI ("The GUI", below). From a container on the
  network: `https://api:9999/pipeline/restapi/`, with the API's certificate, `api-tls.crt`.
- The API's container gets the config as its environment, and `~/.aws` read-only, as the tools
  containers do: never `docker inspect` it. Its log holds secrets once it starts nodes and runs:
  the join token, on the node scripts' command lines, the tokens it issues them, and the spec of
  every run's pod, with your AWS credentials ("A run", below). `sandbox.sh services --log [--tail
  <lines>]` shows it with those blanked out: the values of the variables whose names say they
  are secret, AWS access key IDs, the API's tokens, the join token, long runs of base64, and
  words of 40 base64 characters, as AWS secret keys are, git commit hashes among them. Read it
  that way, not with `docker logs`.
- The API keeps the credentials it started with: the config's values, and a copy of `~/.aws` as it
  was then. `services` starts it again when the config file has changed since; after renewing
  credentials in `~/.aws`, run `services --stop`, then `services`.
- The distribution files are served to anyone that the security groups let in: in a shared
  account, other developers' instances in the same groups too. The registry takes the login of
  its user only ("The registry", below).
- `services --stop` removes the containers it runs, the optional services' among them; the
  volumes and the network stay, and `down --yes` removes them, the API's container first, so that
  it starts no node while the instances go. The API's container runs a copy of the jar, so
  building again while it runs leaves it alone; run `services` again to start the new jar.

### The registry

The master's registry, `cp-sandbox-registry`, runs on the master's network with the settings
`install-services.sh` writes into `/etc/cp-sandbox/registry/config.yml`, which only root can read:
the settings of a deployment's registry (`deploy/docker/cp-docker-registry/*/update_config.sh`)
that apply here.

- **Deletes are enabled**, as on a deployment: deleting a tool version through the platform deletes
  its manifest.
- **It takes a login**: one user, `pipe_admin`, with a password of 40 hex digits that
  `install-services.sh` makes once, and the bcrypt hash of it in the registry's htpasswd file.
  The API logs in to it with that user, as it does to an external registry: `services-configure`
  registers the registry with the login, or sets it again on one registered already. The API keeps
  a Kubernetes pull secret of it, which every run's pod gets, and hands it to a commit, which logs
  in on the run's node before it pushes. Docker on the master is logged in as root, so a push by
  hand there works; anywhere else, `docker login` first.
- **It notifies the API** of every push and delete, as a deployment's registry does: at
  `https://<private IP>:9999/pipeline/restapi/dockerRegistry/notify`, the master's forward to the
  API, with the `Registry-Path` header and the same media types ignored, and a timeout of 10
  seconds, for the tunnel. The API records each version it hears of, with its digest, so digest
  aliases, digest pinning and the version attributes behave as on a deployment. It keeps an event
  only when it names the user who pushed, which is why the registry takes a login; without the
  tunnel, the registry queues its events and sends them later. An event from before
  `services-configure` has registered the registry, as those of the sandbox's own tools on the first
  `services`, the API refuses, and logs `Registry with name '<private IP>:5000' not found`; their
  registration records each version with its digest all the same ("The tools", below). The registry
  trusts the API's certificate, and that one alone, for it.
- **The token it notifies with is one of its own**, the admin's, as a deployment's: minted for
  the rest of the sandbox's life and an hour more, at least an hour, and minted again once
  `extend` has moved the sandbox's expiry past it, on the next `services`. It goes to the master
  over SSH, never through Run Command, into `/etc/cp-sandbox/registry/notify-token.secret`, and
  from there into `config.yml`, both root's alone, and into the registry's log, which prints its
  settings as it starts.
- The registry is started again when its image, its options, its settings, its certificate or its
  login change: its container carries a hash of them, `cp-sandbox-config`. A sandbox made before
  any of these gets them on its next `services`. A push or a pull that is under way when it starts
  again fails.
- Where the login and the token are: the password in `/etc/cp-sandbox/registry/password.secret`
  and root's Docker config on the master, in `registry-password.secret` in the local state, and in
  the API's database and its Kubernetes secret; the token in `registry-token.secret` in the local
  state, and in `notify-token.secret`, the registry's settings and its log on the master. The
  hash of the password is made with the `crypt` of the system's `/usr/bin/python3`, as the
  platform's Python 3.12 on the master has no `libcrypt.so.1` to load it. A commit hands the password to the
  run's node on the command line it runs there, as it would a deployment's external registry's;
  the API's log is read with it blanked out (`services --log`), as a word of 40 base64
  characters.

### The tools

A sandbox's tools come from two places, and `install-services.sh` pushes both into the master's
registry, in the tool group `library`:

- **`scripts/host/dockers/<image>-<tag>.Dockerfile`** — built on the master and pushed as
  `library/<image>:<tag>`, so `centos-7.Dockerfile` gives `library/centos:7`. A file name with no
  dash in it takes the tag `latest`. Add a Dockerfile to the directory and the next `services` run
  builds it; change one and only its own tool is built again, the hash of each sitting in
  `/var/lib/cp-sandbox/tools/` on the master. This is where a tool the platform does not publish
  goes.
- **`CP_SANDBOX_TOOLS_LIST`** — the platform's own published **base** tool images, which
  `deploy/docker/build-dockers.sh` builds from `deploy/docker/cp-tools/base/` and publishes as
  `cloud-pipeline:tools-base-<name>-<tag>-<version>`. Each entry is pulled as it is, never rebuilt,
  and pushed under the name its tag gives: the `tools-base-` prefix and the version go, and what is
  left is the tool. An entry with no registry in it comes from `quay.io/lifescience`. A published
  image whose tag carries another prefix — `tools-mlops-`, `tools-system-` — is refused; it goes in
  through a Dockerfile.

  | Entry | Pushed as |
  |---|---|
  | `cloud-pipeline:tools-base-rockylinux-8-0.25` | `library/rockylinux:8` |
  | `cloud-pipeline:tools-base-centos-7-0.25` | `library/centos:7` |
  | `cloud-pipeline:tools-base-ubuntu-18.04-0.25` | `library/ubuntu:18.04` |
  | `cloud-pipeline:tools-base-nextflow-0.25` | `library/nextflow:latest` |

  Those are the names the platform's own build gives the same images — the third argument of each
  `build_and_push_tool` in `deploy/docker/build-dockers.sh`, and `manifest_pretty_names` in
  `.github/workflows/build-pipectl.yml` where that workflow builds one — so the sandbox serves them
  under the names a deployment does. A tag that holds more than a name and a version does not
  round-trip —
  `tools-base-centos-7-optimized-0.25` would become `library/centos-7:optimized` — so such an image
  goes in through a Dockerfile instead.

- `services` works out the names before it touches the master, and stops when an entry carries no
  tag, when its tag is not one of those images, when a Dockerfile's name is no name for an image, or
  when the two sources would give the same image and tag twice. Two tags of one image are no
  conflict: they are the versions of a single tool, and it is registered once.
- Both sources leave alone a tool the registry holds already: a pulled one always, and a built one
  while the master still holds the hash of the Dockerfile it came from and that file has not
  changed. So a `services` run that adds a tool neither builds nor pulls the others — but a sandbox
  made before this change holds no hashes, and builds each of its own tools once more to record
  them.
- **`services-configure` registers every tool with the API** rather than leaving it to the
  registry's push notification: on a first run every push happens before the registry itself is
  registered, and an event the API cannot place a registry for is refused. A tool pushed by hand
  later is registered by the notification, as on a deployment — and so is one a later `services`
  adds, the registry being registered by then. The registration that follows then has nothing to
  do: it passes over a tool it already sees in the API's tree, and where the notification arrives
  after it has read that tree, the API refuses the registration and `services` takes that refusal
  for the answer, saying so.
- The master's root volume is 30 GB and holds the Kubernetes system images too, and each tool lands
  on it twice — in Docker's storage and in the registry's own. A few bases fit; a list of CUDA
  images does not.
- A tool arrives with no `spec.json` of the platform's — no default command, no disk size — so pass
  `hddSize` and `cmdTemplate` on a launch ("A run", below).

### pipe-common from the checkout

`services --pipe-common-from-checkout` serves the runs this checkout's `workflows/pipe-common` in
place of the published build's, so that a change to it, or to `scripts/commit-run-scripts/` that
needs one to it, can be tried live.

- `services-master` packs the directory as the root build's `buildPipe` does, its contents at the
  archive's root, without the caches Python and pytest leave there, and copies it to the master
  over SSH. `install-services.sh` serves it as `pipe-common.tar.gz`, and keeps the build's beside
  it, `pipe-common.tar.gz.published`. `services` without the option serves the build's again.
- Every run that downloads pipe-common gets it: `launch.sh`, which installs it in every job
  container, and the commit and pause scripts on a run's node. A run started before keeps what it
  installed.
- `services` prints which one the runs get, with the archive's SHA-256, and `state.json` records it
  (`distribution_pipe_common`). The API's container takes the checkout's pipe-common for the node
  scripts it runs either way.

### An identity provider

A sandbox has no identity provider of its own until it is asked for one: the API's container writes
metadata of a provider that is not there, which its SAML setup needs to start at all, and the REST
API takes the admin's token alone. `services --idp` runs one, so that what depends on a sign-in can
be tried live — the attribute and the group mapping (`saml.user.attributes`,
`saml.authorities.attribute.names`), user auto-creation, the blocked-user attribute.

`services --idp` runs the platform's own identity provider, `cp-idp`, beside the API and signs the
sandbox in through it. Nothing outside the sandbox is involved: it makes every key, registers the
API with the provider, and hands the API the provider's metadata.

| Container | On the network as | What |
|---|---|---|
| `cp-sandbox-<name>-idp` | `idp` | the `cp-idp` image a deployment runs, `IDP_IMAGE` in `scripts/lib/common.sh`, serving HTTPS on 8080 there and published at `https://localhost:8443/` here; its users in the volume `cp-sandbox-<name>-idp` |

In order, `services --idp`:

1. makes three self-signed key pairs, once per sandbox, in `idp-pki/` of the local state and
   beside it: the provider's HTTPS pair and its signing pair, both naming `localhost`, and the
   service provider's own pair, `api-sso-*.pem`, which the API signs its requests with. The
   API's TLS certificate is left to Tomcat, so the platform's nodes keep reaching it at the
   master's address;
2. starts the container, its keys mounted read-only under the names its init script reads them by,
   and waits for it to serve its metadata;
3. registers the API with it — `saml-idp add-connection <issuer> --certificate …`, as the
   platform's installer does — with the issuer `server.ssl.endpoint.id` names and the certificate
   from step 1, which is what makes the provider accept the API's signed requests;
4. writes its metadata to `idp-metadata.xml` in the local state, where the API's container reads
   it. It is fetched inside the container with the `Host` header of the published address, as the
   installer fetches it, so that the sign-in URLs it carries are the ones a browser reaches;
5. publishes the API's port on `127.0.0.1`, for the browser to reach the sign-in and to post the
   assertion back to. **Whoever reaches that port signs in**: run `services --stop` once the check
   is over, as you would `ui --stop`.

- **Sign in at `https://localhost:9999/pipeline/`** as `pipe_admin`, whose password the image sets
  to `pipe_admin`. That user is the platform's admin, and a sandbox's database has it already, so
  the sign-in lands without anything else. `https://localhost:8443/admin` manages the provider's
  own users. In its container, as the platform's installer adds one:
  `saml-idp add-user <name> <password> --firstName <first> --lastName <last> --email <mail>
  --groups <role> --profileDatabase /opt/idp/pdb/saml-idp-profiles.json` — the profile database has
  to be named, since `docker exec` does not get the variable the image's own init script exports,
  and the attributes are what `saml.user.attributes` maps. The platform needs the user too
  (`sandbox.sh api POST user`, above). Both addresses are self-signed, so a browser asks twice.
- `services --idp` again leaves a provider that runs on the same image and keys, and the keys are
  made once, so what is registered with it stays valid. `services` without `--idp` leaves the
  provider running and the API signing in through it. `services --log idp` shows its log;
  `services --stop` removes it with the rest, **and its metadata with it**, so that a later
  `services` does not start an API that waits for a provider no longer there — `services --idp`
  sets it up again; `down --yes` removes its volume too.
- Its container gets none of the config, and so none of the developer's credentials.
- **One sandbox at a time runs `--idp` here**: its ports, 9999 for the API and 8443 for the
  provider, are fixed, as the dev profile's `server.ssl.endpoint.id` names the first. Stop the
  other sandbox's services first.

### Billing, search and monitoring

`services --with billing,search,monitoring`, or `--with all`, runs those of the platform's services
too, each built from its module in the checkout, with an Elasticsearch they share, on the
sandbox's network, labelled `cp-sandbox=<name>`:

| Container | On the network as | What |
|---|---|---|
| `cp-sandbox-<name>-elasticsearch` | `elasticsearch` | Elasticsearch of the version the platform's search runs, the image `deploy/docker/cp-search-elk/Dockerfile` starts `FROM`: one node, its data in the volume `cp-sandbox-<name>-elasticsearch` |
| `cp-sandbox-<name>-billing` | `billing` | `billing-report-agent`: bills the runs, into the `cp-billing-*` indices, once a day, at midnight UTC (below); its storage billing stays off, as its module's settings have it, though its count of the requests to storages runs |
| `cp-sandbox-<name>-search` | `search` | `elasticsearch-agent`: indexes the platform's objects, read from the API's database and its REST API |
| `cp-sandbox-<name>-monitoring` | `monitoring` | `monitoring-service`: the platform's monitors, through the REST API, with the kubeconfig for the cluster |

- A service runs in the API's image, from a copy of its module's jar in the local state, which
  `./gradlew :<module>:bootJar` builds when it is missing, or with `--build`. Its settings,
  `<service>.properties` in the local state, are its module's
  `src/main/resources/application.properties` with the REST API at
  `https://api:9999/pipeline/restapi/`, the Elasticsearch at `elasticsearch:9200`, and, for
  search, the database, with its NFS events synchronizer off, as the platform's search deployment
  has it: on, it fails to start without a bucket of events, which the module's settings leave
  empty.
- The services take the admin's token from `admin-token.secret` (`docker/service-entrypoint.sh`),
  and get no AWS credentials: neither the config nor `~/.aws`.
- With billing or search, `services` points the API's search at the Elasticsearch: the
  `search.elastic.*` preferences that the platform's installer sets (`api_register_search` in
  `deploy/contents/install/app/configure-utils.sh`), read from the checkout, with the
  Elasticsearch's address in place of the platform's. The API's searches and billing reports read
  them.
- The Elasticsearch image is built for amd64 only, so on an arm64 workstation Docker runs it
  emulated. `services` starts it with the database, and waits for it, up to 10 minutes, once the
  API is configured. Then it starts each service, and waits up to 5 minutes for its log to say that
  it has started. It stops at the first that does not, and shows the end of its log.
  `services --log <billing|search|monitoring|elasticsearch>` shows a log, blanked out as the
  API's is.
- A run of `services` leaves a service that runs on the same jar and settings and has started,
  and starts one again otherwise, a service that failed to start but runs on among them. A run
  without `--with` leaves the services that run as they are.
- While the platform has no data storage, as the sandbox's has none at first, the API answers
  the list of storages with no payload, and on every cycle the billing service's count of storage
  requests and the search service's file synchronizers log a `NullPointerException` where they
  read it. Their other synchronizers go on: search indexes the runs, the tools and the registry.
- Billing runs on the schedule of the platform's billing image, `sync.billing.schedule` in
  `deploy/docker/cp-billing-srv/config/application.properties`, which `services` reads from the
  checkout: once a day, at midnight UTC, the containers' time zone. A sync bills the days that
  have ended, of the runs active since the sync before it, so a run shows in the `cp-billing-*`
  indices after the midnight that follows it. The module's own schedule, every 3 minutes, would
  never bill the last day of a run, nor any run that starts and ends on one day.
- Nothing of them is published on the workstation. Reach them from a container on the network:
  `tools.sh --sandbox <name> curl -s http://elasticsearch:9200/_cat/indices`.

### A search server of your own

`services --search-url http(s)://<host>[:<port>]` has the API, billing and search use that search
server in place of the sandbox's Elasticsearch: an AWS OpenSearch domain, say. The URL takes no
path; without a port, it is 443 for https and 80 for http. This workstation and its containers
reach the server directly, not through the tunnel, so it needs a public endpoint: a domain with
VPC access only does not answer, even in the sandbox's VPC.

- `CP_SANDBOX_SEARCH_AUTH=user:password` in the config is the server's basic auth, for a domain
  with fine-grained access control, its master user say; without it, `services` asks with none.
  `services` writes it to `search-auth.secret` in the local state, and the containers' entrypoints
  export it as `ELASTICSEARCH_CLIENT_AUTH`, which Spring reads `elasticsearch.client.auth` from: it
  goes to no settings file and to no command line. The API's and async-tasks' containers get the
  whole config, as they get the AWS keys, so `docker inspect` of either shows the password too.
- `services` asks the server at `/` for its version first, from this workstation, and stops when
  it does not answer: check the URL, the auth, and that the server's access policy lets your
  address in. OpenSearch, and Elasticsearch 7, take the `V7` client, Elasticsearch 6 the `V6`:
  `elasticsearch.client.version` of billing and search, and the API's `search.elastic.version`;
  billing and search also create their indices from that version's templates. Any other version
  stops it.
- The API's `search.elastic.*` preferences point at the server, as with `--with billing` or
  `search` above, with or without those services.
- Monitoring keeps the sandbox's Elasticsearch, which `services` still runs for it: it is not the
  platform's search.
- A run without `--search-url` removes `search-auth.secret` and points the preferences at the
  sandbox's Elasticsearch again. With none of billing, search or monitoring, that Elasticsearch
  does not run, so the API's searches fail until a run with one of them.
- A change to the config starts the services that run again, as it does the API, so a new
  password takes effect.
- What the services write stays on the server: `down` removes nothing of it.

### Storage access

The GUI uploads to a storage and downloads from it with credentials the API makes by assuming the
region's `tempCredentialsRole`, and the API gives every bucket it creates the region's CORS rules,
which let a browser upload. `services` sets the region's `tempCredentialsRole` to the IAM role
`CP_SANDBOX_STORAGE_ROLE` names, a name in the config's account or an ARN, and its CORS rules to
the GUI's origins: `https://localhost:*` (`--idp`) and `http://localhost:*` (`ui`), any port, as
`ui` takes a free one.

- **The role is one that exists**, shared by the account's sandboxes: `services` neither makes it
  nor changes it, and `down` leaves it. The API assumes it with the config's credentials, so its
  trust names their principal, and it needs to list, read, write and delete objects in the
  buckets the GUI reaches. `services` assumes it once, and warns where it cannot.
- Without `CP_SANDBOX_STORAGE_ROLE`, `services` warns and goes on, and the GUI cannot upload to a
  storage or download from one.
- **Name a storage you create in the GUI so that the role reaches it**, `cp-sandbox-<name>-<anything>`
  being the usual. A bucket the platform did not create has no CORS rules from the region.
- **Delete the storages you create in the GUI, in the GUI**, before `down`: they are real buckets,
  and `down` leaves them, and what is in them.
- storage-async-task-service assumes the role too. A `CP_SANDBOX_ASYNC_TASKS_BUCKET` encrypted with a
  customer-managed KMS key is out of its reach unless the role may use the key.

### Storage async tasks

`services --with async-tasks`, or `--with all`, runs storage-async-task-service too, which runs the
storages' download and extract tasks: `cp-sandbox-<name>-async-tasks`, on the network as
`async-tasks`, labelled `cp-sandbox=<name>`.

- It runs in the API's image: `python -m sats.app` from the checkout's `storage-async-task-service`
  and `workflows/pipe-common`, mounted read-only, in a virtual environment of its own with the
  packages of `storage-async-task-service/requirements.txt`, against
  `https://api:9999/pipeline/restapi/`.
- It takes the admin's token as the other services do, and, unlike them, **gets the developer's AWS
  credentials**, the config and `~/.aws`, as the API does, to assume the storage role with
  ("Storage access", above), or to reach the buckets with when there is none. Its container holds
  the config in its environment.
- The archives of "download as archive" go to the bucket `CP_SANDBOX_ASYNC_TASKS_BUCKET` names,
  one that exists, in the sandbox's region, since a link to an archive is signed for the region of
  its storage: `services` refuses a bucket of another region, and `down` leaves it and what is in
  it. Without it, `services` makes the sandbox's own, `cp-sandbox-<name>-archives`, tagged as the
  sandbox's, with the GUI's CORS rules, and `down` deletes it with what is in it. `services`
  registers the bucket as an S3 storage once, creating nothing in the cloud and applying no
  storage policy, which would change the bucket's versioning and lifecycle rules, and names it as
  `tasks.storageDownloadAsArchive.destinationStorageId` in `system.async.tasks.config`, keeping the
  rest of the preference.
- `services` waits up to 5 minutes for its log to say `Starting with <n> slot(s)`, which it logs
  once it has its API client and starts its loop, and stops when it exits first. A run leaves
  one that runs on the same image, config and code, and starts it again otherwise; started again,
  it queues again the tasks it was running.
- NFS storages are not supported: the service mounts a share itself, which takes a privileged
  container.

## The GUI

`sandbox.sh ui` runs the GUI of the checkout you run it from, `client/`, against the API that
`services` runs: `npm start` in Node's image of the version `client/.nvmrc` names, or `npm run
serve` for an older checkout (the last item below), in the container `cp-sandbox-<name>-ui` on the
sandbox's network, labelled `cp-sandbox=<name>`. It waits for the first compile, which takes
several minutes, and prints where the GUI is: `http://localhost:3100/`, or the next free port.
`ui --stop` removes the container; `down --yes` does too.

- **The ports.** The GUI's is the one `--port` names, or the one the sandbox's GUI has already, or
  the first free from 3100; the proxy's, the one it has, or the first free from 9199. So the GUIs
  of several sandboxes run side by side, and each keeps its address while it runs.
- The GUI's requests go to its dev proxy, `client/scripts/dev-proxy.js`, at
  `http://localhost:9199/pipeline/` say, which forwards them to the API at
  `https://api:9999/pipeline/` on the network, with its certificate unchecked, and the admin's
  token on each (`client/scripts/dev-proxy.md`). There is no sign-in: **everyone who reaches
  the proxy acts as the platform's admin.** Both ports are published on `127.0.0.1` only, from
  the ports of the `verify-client-live` skill, so a developer's own `npm start` keeps its own, and
  the proxy answers the GUI's origin alone, `http://localhost:3100` say (`PROXY_CORS_ORIGIN`), so
  that a page of another site in your browser cannot read what it answers. It does not check the
  `Host` a request names, so a site whose name it makes resolve to `127.0.0.1` could still reach
  it from your browser: stop the GUI (`ui --stop`) once you are done with it.
- `ui` sets every setting of the dev proxy, an empty one where unset (`PROXY_TARGET`, `PROXY_PORT`,
  `PROXY_DISABLED` among them): `client/.env` and the other `.env` files of the checkout, which
  the client reads too, set only what the environment does not, so none of them sends the token
  anywhere else. The rest of what they set takes effect, as in a developer's own `npm start`.
- The dev server and the proxy listen on every address in the container, so that the ports
  published reach them, and watch the mounted checkout by polling: a change to a file of
  `client/` compiles again, within seconds. `ui` waits for the first compile, and fails, with the
  end of the log, when it fails, the dev server running on to compile again once the file is
  fixed.
- It runs as you, with `client/` of the checkout mounted read and write: webpack keeps its cache
  in `client/node_modules/.cache`. When `client/node_modules` is missing, as in a new worktree, it
  installs it first with `npm ci`, in the same image, with npm's cache in `.npm-cache` in the local
  state root. A `node_modules` installed by a Node on macOS may not run there; remove it, and `ui`
  installs it again.
- It gets the admin's token alone, `admin-token.secret`, mounted read-only;
  `docker/ui-entrypoint.sh` reads it into the proxy's environment as it starts. The container's
  settings hold no secret, and its log neither: `docker logs cp-sandbox-<name>-ui` is safe.
- `ui` leaves a GUI that runs on the same checkout and settings, and starts one that does not
  again, as one started from another worktree. Like the tunnel, it runs what the checkout holds:
  removing the checkout breaks it.
- **An older checkout**, whose `client/package.json` has a `serve` script and no `start`, as
  release/0.16's, has no dev server: `ui` builds the GUI with a 4 GB heap (`UI_BUILD_HEAP_MB` in
  `lib/ui.sh`), not the 6 GB its `npm run build` asks for, then runs `npm run serve`. That serves
  the GUI at `http://localhost:3100/pipeline/` say, and forwards its requests to the API with
  the admin's token, on one port. It listens on `127.0.0.1` in the container and answers any
  page, so `docker/ui-forward.js` forwards the published port to it for the GUI alone: it
  answers 403 to a request whose `Host` or `Origin` is not `localhost` or `127.0.0.1` on that
  port, or that the browser marks as from another site, and drops the CORS headers of the
  answers. A change to a file is not built again: `ui --stop`, then `ui`. A build that stops
  with no error was killed for memory: give Docker more, or lower the heap. With no
  `package-lock.json`, `node_modules` comes from `npm install --no-package-lock`.

## A run

`sandbox.sh api <method> <path> [<json body>]` makes one call to the API's REST API, as its
admin, from a tools container on the sandbox's network, at `<path>` under
`https://api:9999/pipeline/restapi/`. It writes the payload, with the string values of the keys
that name a secret blanked out (a run's `sshPassword`, the `API_TOKEN` among its `envVars`), and
of the `{name, value}` pairs whose name does; `--jq <filter>` picks from it, with an empty
environment. Then what it writes, and its errors, go through what `services --log` blanks out, a
line at a time, so a git commit hash in the answer is blanked out too. The token never leaves its
file.

To launch the sandbox's tool on a node of its own, and follow it:

```bash
S=.agents/skills/dev-sandbox/scripts/sandbox.sh
$S api --jq .id POST run '{"dockerImage": "<private IP>:5000/library/centos:7",
  "instanceType": "<CP_SANDBOX_WORKER_INSTANCE_TYPE>", "hddSize": 20, "isSpot": false,
  "cloudRegionId": <the region ID services prints>, "timeout": 0,
  "cmdTemplate": "echo hello from $(hostname) && sleep 30"}'
$S api --jq '{status, endDate, node: .instance.nodeId}' GET run/<id>
$S api --jq '.[] | "\(.date) \(.task.name) \(.logText)"' GET run/<id>/logs
.agents/skills/dev-sandbox/scripts/tools.sh --sandbox <name> kubectl get nodes,pods -o wide
```

After its first start, the API takes a few minutes more to load the region's price list, its
instance offers; until it has, a launch fails with `Instance type '<type>' is not allowed`. Its
log says `Inserted <count> instance offers` once it is done (`services --log`).

The API starts a node for the run with `nodeup.py`: an instance from the host image, tagged
`Name=<run ID>` and with the sandbox's four tags, `cp-sandbox-role=worker`, which joins the master.
Its pod pulls the tool from the master's registry, with the API's pull secret of the registry's
login, and the tool's `launch.sh`, downloaded from the API through the tunnel, reaches the API
there too. On a `t3.medium`, the node was
`Ready` 3 minutes after the launch, and the run `SUCCESS` 6 minutes after it. Once the node has
been idle 5 minutes, the API runs `nodedown.py`, which terminates the instance tagged with the
run's ID.

While a run is `RUNNING`, what the API does on its node over SSH works too, as on the platform:
commit, pause and so resume, and the container's size and layer count, which a client checks
before a commit (`GET run/<id>/commit/check`, `GET run/<id>/layers`). The network bandwidth limit
is set up the same way, but only the platform's network monitor starts it, and it has not been
tried here. The API logs in to the node as `ec2-user`, with the sandbox's SSH key, which the node
starts with as its key pair, and runs a script it serves from
`https://<private IP>:9999/pipeline/commit-run-scripts/`, as root, in a login shell. The commit
and pause scripts install pipe-common there, for the host image's Python 3.12 ("The host image",
below), so on a sandbox whose master started from an image without it, they fail: make the
sandbox again. A commit logs in to the master's registry on the node and pushes the image there,
with the AWS credentials of the run's environment blanked out (`commit.additional.envs.to.clean`,
above); the registry notifies the API of the push, and the API records the new version with its
digest ("The registry", above). Its files keep `/etc/cp_env.sh` all the same, which `launch.sh`
writes with every variable of the run but the AWS key ID and secret key, and which a commit does
not clean: the run's `API_TOKEN`, an admin's token here, among them, and the session token of
temporary credentials. Anyone who can pull from the master's registry can read them, so commit
only what you would hand them. A pause commits the
container on the node, and stops the instance; a resume starts it again, and the run goes on in
that image. For a run long enough to do it, give it a longer `cmdTemplate`, such as `sleep 1800`.
The registry's ID is the one `services` prints:

```bash
$S api --jq .commitStatus POST run/<id>/commit '{"registryToCommitId": <registry ID>,
  "newImageName": "library/centos:committed"}'
$S api --jq '{status, commitStatus}' GET run/<id>
$S api --jq .status POST run/<id>/pause
$S api --jq .status POST run/<id>/resume
```

The API hands every run's container the AWS credentials it runs with, as the platform's
deployments hand it those of their instance role: here they are yours, from the config, as
`CP_ACCOUNT_ID_<region>`, `CP_ACCOUNT_KEY_<region>` and, for temporary ones,
`CP_ACCOUNT_TOKEN_<region>`. They are in the pod's spec, which the API logs, which Kubernetes
keeps in etcd on the master, and which the node holds; and in the container's environment. Never
print a run pod's spec or environment: no `kubectl get pod -o yaml` or `-o json`, no `kubectl
describe pod`, no `env` in the container. `down` terminates the instances, and their volumes go
with them.

## The host image

Masters and the platform's workers start from one image, shared by everyone in the account: stock
Amazon Linux 2023 as `scripts/host/prepare-host.sh` leaves it (the packages, the legacy iptables,
btrfs, Python 2, the platform's Python 3.12, jq, the kernel settings, SELinux permissive and cgroup
v1), rebooted into cgroup v1. Its version is the start of the SHA-256 of `prepare-host.sh`, so a
change to that script makes a new version, which the next `ami` or `up` builds. A sandbox's workers
start from the image its master did, which `services` puts in `cluster.networks.config`: one made
before a new version keeps the old one until it is made again.

`python3` on `PATH` is the platform's Python 3.12, `/usr/local/bin/python3`, as in the platform's
own images: the commit and pause scripts that the API runs on a node, in a login shell as root,
take `python3` when there is one, and install pipe-common for it from the platform's mirror. For
the system's Python 3.9, pipe-common asks for packages the mirror does not have. `/usr/local/bin`
comes before `/usr/bin` in sudo's `PATH`, and in the one that the platform's node init script
writes into root's `.bashrc`, which a login shell reads last. The system's Python stays
`/usr/bin/python3`, which dnf, cloud-init and the AWS CLI name.

A build launches a builder instance tagged `cp-sandbox=ami-<version>`, runs `prepare-host.sh` on it
with Run Command, reboots it, checks that it runs on cgroup v1, creates the image and terminates the
builder, about 20 minutes in all. The builder is terminated when the build fails, too. Before the
image is taken, `prepare-host.sh seal` empties the machine ID and removes the SSH host keys, which
every instance started from the image then makes for itself.

A build refuses to start while an instance that has not expired carries the builder's name: wait
for the other build to end. A builder past its 3-hour expiry is taken for one left over from a build
that stopped, and left alone; the reaper terminates it, where one is deployed, and otherwise, when
it is yours, remove it with `down --name ami-<version>`.

The scripts never deregister an image. `ami --rebuild --yes` builds a new one, then takes the
`cp-sandbox-ami` tag off the old one and tags it `cp-sandbox-ami-replaced=<version>`; deregister it
by hand once nothing uses it.

## Tags

Every instance, volume and network interface the scripts create carries, and so do the key pair
`services` imports and the archive bucket it makes; `cluster.networks.config`
gives the same to the nodes the platform starts:

| Tag | Value |
|---|---|
| `cp-sandbox` | the sandbox name, or `ami-<version>` for an image builder |
| `cp-sandbox-owner` | `CP_SANDBOX_OWNER` |
| `cp-sandbox-role` | `master`, `worker` (the platform's nodes, and the key pair they start with), `archives` (the archive bucket), or `ami-builder` |
| `cp-sandbox-expires` | UTC, ISO-8601: creation plus `CP_SANDBOX_TTL_HOURS` (48 by default), or plus 3 hours for a builder |

A host image and its snapshot carry `cp-sandbox-ami=<version>`, and `cp-sandbox-ami-built-by` with
the owner who built it.

`extend` and `down` act only on instances that carry both the sandbox's own `cp-sandbox` value and
your `cp-sandbox-owner`, and `down` deletes only a key pair and an archive bucket
that carry both; it lists any others with the same name as left alone. `extend` moves the expiry tag on the instances only, not on
their volumes and network interfaces, nor on the key pair.

## The reaper

`lambda/reaper.py`, a Lambda function that `lambda/template.yaml` runs every hour. It acts on the
instances of its own region, whoever owns them, and terminates:

- every instance whose `cp-sandbox-expires` has passed: a master, a worker or an image builder,
  pending, running, stopping or stopped;
- every worker (`cp-sandbox-role=worker`) whose sandbox has no master that is pending or running:
  no instance with the same `cp-sandbox` and `cp-sandbox-owner` tags and
  `cp-sandbox-role=master`. A master the same run terminates for its expiry counts as gone.

It leaves alone every instance without a `cp-sandbox` tag, and an instance whose
`cp-sandbox-expires` is missing or is not a time, unless it is a worker without a master. It
touches no image, and none of what `down` removes besides the instances: the key pair, the local
state and the containers stay, and `down --yes` removes them. Its role may describe instances,
terminate only those with a `cp-sandbox` tag, and write its own log.

So, where it runs:

- `extend` a sandbox before it expires, or the reaper takes it within the hour after.
- A worker that the API starts carries the expiry that `services` last put into
  `cluster.networks.config`. Run `services` after `extend`, or a worker started since goes when
  the old expiry passes.
- The log, `/aws/lambda/<stack name>`, kept 30 days, has one line for each instance on each run:
  `terminate`, `would terminate`, `could not terminate` or `keep`, with the instance's ID, its
  four sandbox tags, its state and the reason; and `skip` for an instance without a
  `cp-sandbox` tag that EC2 returned all the same. A run that could not terminate an instance
  ends in an error, after trying the others.

### Deploying it

A person deploys it, once per account and region the sandboxes run in, from the repository root,
with the config's credentials. It needs:

- an S3 bucket in that region that you may write to and read from, for its code;
- the rights to create, with CloudFormation, an IAM role and pass it to Lambda
  (`iam:PassRole`), a Lambda function and the permission that lets EventBridge invoke it
  (`lambda:AddPermission`), an EventBridge rule and a CloudWatch log group. The function runs
  outside the account's VPCs, and needs none of what "What you need" lists.

```bash
.agents/skills/dev-sandbox/scripts/tools.sh bash -c 'cd .agents/skills/dev-sandbox/lambda &&
  aws cloudformation package --template-file template.yaml --s3-bucket "$0" \
    --s3-prefix cp-sandbox-reaper --output-template-file /tmp/packaged.yaml &&
  aws cloudformation deploy --template-file /tmp/packaged.yaml --stack-name cp-sandbox-reaper \
    --capabilities CAPABILITY_IAM --no-fail-on-empty-changeset \
    --parameter-overrides DryRun=true' <bucket>
```

- `package` zips `reaper.py` and uploads it to the bucket, named by a hash of its content, and
  writes the template with the object in place of the file. Run it in `lambda/`, as above:
  started elsewhere, it uploads the bare file, which Lambda cannot run.
- The function is named after the stack. With `DryRun=true`, also the template's default, it logs
  what it would terminate and terminates nothing. Once its log shows what you expect, run the
  command again with `DryRun=false`. To update the function to the `reaper.py` of your checkout
  later, run it with the value the stack has.
- `aws cloudformation delete-stack --stack-name cp-sandbox-reaper` removes it; the code stays in
  the bucket.

## Local state

`.agents/sandboxes.local/<name>/` in the main checkout, gitignored, so it outlives any worktree.
`CP_SANDBOX_STATE_DIR` points the scripts at another directory. Beside the sandboxes, `.gradle-home`
holds Gradle's home and cache for the builds of `services`, and `.npm-cache` npm's cache for the
`npm ci` of `ui`.

| File | Holds |
|---|---|
| `state.json` | the instance, region, AMI, private IP, created, expires; the Kubernetes API port, the hash of the cluster CA's public key, and the name the API server's certificate carries for the tunnel; while the tunnel works, its container and network, the Kubernetes API's address on the network, the API port's address on the master and where it leads, and the SOCKS proxy: `connect` writes these once its checks pass, and they go when a check fails, when the tunnel gives up, and on `connect --stop`; once `services` has run, the VPC's ranges, the subnet's zone, the key pair, the registry's path, the distribution's address and source, which pipe-common it serves, the API's address and the block of run IDs |
| `ssh-key.pem`, `ssh-key.pem.pub` | the sandbox's SSH key; the public half reaches the master through its user data, and the platform's nodes as the key pair `services` imports; the API's container keeps a copy, which the API logs in to the nodes with |
| `known_hosts` | the master's SSH host key, recorded the first time |
| `kubeconfig.secret` | the master's `admin.conf`: cluster-admin, for `https://cp-sandbox-<name>-master:6443`, through the tunnel |
| `kube-join-token.secret` | the token the platform's nodes join the cluster with |
| `api.properties`, `api.env` | the API's settings and its container's environment, which `services` writes again on every run; no secret: the API's container reads the keys and the join token from their files |
| `api-tls-key.pem`, `api-tls.crt` | the API's TLS key and certificate, for `api` and the master's private address |
| `jwt-private-key.pem`, `jwt-public-key.pem` | the key pair the API signs and checks its tokens with |
| `admin-token.secret` | a token for the platform's admin, `pipe_admin` |
| `registry-token.secret`, `registry-token.until` | the admin's token the master's registry notifies the API with, and when it expires, in seconds |
| `registry-ca.crt` | the certificate of the registry on the master |
| `registry-password.secret` | the password of the registry's user, `pipe_admin`, which the API logs in to the registry with |
| `idp-pki/` | for `services --idp`: the keys of the identity provider the sandbox runs, under the names its image reads them by, and the certificate of the service provider registered with it |
| `api-sso-private-key.pem`, `api-sso-public-cert.pem` | for `services --idp`: the key pair the API signs its SAML authentication requests with, which that provider has the certificate of |
| `idp-metadata.xml` | for `services --idp`: that provider's metadata, which the API's container reads, with the sign-in URLs a browser reaches it by. No secret |
| `api.jar` | the copy of the jar the API's container runs |
| `<service>.properties`, `<service>.jar` | for `services --with`: the settings of the billing, search or monitoring service, which `services` writes again on every run that names the service in `--with`, and the copy of the jar its container runs; no secret |
| `search-auth.secret` | for `services --search-url`: the search server's `user:password`, `CP_SANDBOX_SEARCH_AUTH`, which the API's and the services' containers read |

`state.json` holds no secret. Every file that does ends in `.pem` or `.secret`, readable by you
only, and those are among the files agents must not read.

## Checks

From the repository root, both in Docker, neither touching AWS:

```bash
.agents/skills/dev-sandbox/scripts/test/sandbox-test.sh

docker run --rm -v "$PWD/.agents/skills/dev-sandbox:/mnt:ro" -w /mnt koalaman/shellcheck:stable \
    -x $(cd .agents/skills/dev-sandbox && find . -name '*.sh')
```

`sandbox-test.sh` runs every command under `--dry-run` against a made-up config, and the Docker
steps of `connect`, `services`, `ui` and `down` with `docker` stubbed. Then, in the tools image, it runs
`in-tools-test.sh`, `check-test.sh`, `ami-test.sh`, `connect-test.sh` and `services-test.sh`: the
libraries and the commands, with AWS, Run Command, SSH, kubectl and the API's REST API replaced
by the stubs in `stubs.sh` and the tests; `services-test.sh` reads the search preferences from the
checkout's own installer, the billing schedule from its billing image's settings, the names of the
credential variables and the default that a commit blanks from the API's `SystemParams` and
`SystemPreferences`, and checks the scripts the API's settings name against
`scripts/commit-run-scripts/` and `api/build.gradle`.
`api-entrypoint-test.sh` runs the entrypoints of the API's image, and the GUI's, with
what they call stubbed. Last, `host-test.sh` runs the host scripts twice each,
as root in a container of their own, with every command that would change the host or reach the
network replaced by a stub, checks which `python3` a login shell as root finds once
`prepare-host.sh` has run, with the `PATH` a node's root gets, and runs `install-master.sh` on
`deploy/`'s `canal.yaml` too, to
check which flannel image it looks for; and `services-host-test.sh` does the same for
`install-services.sh`, in `python:3.12`, since it needs Python 3, as the master has, and compares
the media types the registry's notifications ignore with those of the deployment's registry.
The registry's settings it leaves are then tried with the registry's own image, for real, on a
Docker network of its own: it answers its user and no one else, takes a delete, and configures
its notifications to the API. Then it runs
the reaper's tests, `lambda/test/`, with pytest and EC2 replaced by botocore's `Stubber`, and
`cfn-lint` over `lambda/template.yaml`, both in an image built from
`docker/lambda-test.Dockerfile`, again when that file changes.
