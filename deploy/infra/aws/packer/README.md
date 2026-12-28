# Build using packer

## Source AMI

If a source AMI is not provided explicitly - the latest Amazon Linux 2023 AMI with the 6.1 kernel
(`al2023-ami-2023.*-kernel-6.1-x86_64`, owned by `amazon`) is resolved automatically in the target region.

To use the AMI with another kernel - pass `--kernel-version` to the wrapper, or set `kernel_version` in
`$TYPE/ami.pkrvars.hcl`: `6.1` (default), `6.12` or `6.18`. It only selects the source AMI: in the
`$TYPE/ami.pkrvars.hcl` file, a `source_ami` wins over it.

To pin a specific base image instead - pass `--source-ami` to the wrapper or set `source_ami`
in `$TYPE/ami.pkrvars.hcl`. Note that the AMI lookup requires `ec2:DescribeImages` permissions.

## Instance type of the temporary instance

The image is built on a temporary instance of the `instance_type` from `$TYPE/ami.pkrvars.hcl`: `m6i.large` for `cpu`
and `g5.xlarge` for `gpu`. Not every region, or availability zone, offers these types. If the zone of the subnet does
not offer the type, `RunInstances` fails with an `Unsupported` error, e.g. `g5.xlarge` in `us-west-1`.
To pick another type, pass `--instance-type` to the wrapper, together with a single `--type`, or set `instance_type` in
`$TYPE/ami.pkrvars.hcl`. The type shall be `x86_64`, as the source AMI and the packages are. For `gpu`, any `x86_64`
type with an Nvidia GPU, which the driver version supports, may be used: `gpu/install-deps.sh` does not depend on the
GPU model, e.g. `g4dn.xlarge` builds an image for the `g5` nodes too.
To list the zones of a region, which offer a type:

```
aws ec2 describe-instance-type-offerings --region us-west-1 --location-type availability-zone \
    --filters Name=instance-type,Values=g5.xlarge --query 'InstanceTypeOfferings[].Location' --output text
```

## Resulting AMI name and tags

The AMI is named `CloudPipeline-$TYPE-$TIMESTAMP` and is tagged with `OS_Version`, `Base_AMI_Name`,
`Type`, `SHA` and, for the `gpu` type, `Nvidia_Driver_Version`. Packer applies those tags with a `CreateTags`
call, once the AMI is available, to the AMI and to its snapshots.

## Image contents and the user data

`$TYPE/install-deps.sh` prepares Amazon Linux 2023 for the nodes: `nc`, `tc`, `iptables-legacy`, `lvm2` and `jq`
from the packages of Amazon Linux 2023, a static `btrfs` (with `mkfs.btrfs`), the cgroup v1 hierarchy and a permissive
SELinux. The `gpu` type also gets the Nvidia driver, Fabric Manager and `nvidia-persistenced`.

The image has two Pythons for the commit and the pause of a run, which run on the node:

* the platform's Python 3.12 in `/usr/local/python3.12`, which they use if `/usr/local/python3.12/bin/python3.12`
  exists. `python3` and `pip3` are linked to it only where the base image has no `python3`, so on Amazon Linux 2023
  `python3` stays its Python 3.9, and `pip3` is not linked to Python 3.12
* Python 2 (Miniconda2) in `/opt/conda`, linked as `python2`, `python`, `pip2` and `pip`, which they use otherwise

Each download goes into a temporary folder first. If a download, an unpack or a check of the result fails, the build
stops, and no AMI is created.

Docker and the kubelet are not in the image: the `init_multicloud_v1.15.4_al2023.sh` user data installs them, when a
node starts. Set it as the `init_script` of the image in the `amis` list of the region in `cluster.networks.config`,
e.g. `"init_script": "/opt/api/scripts/init_multicloud_v1.15.4_al2023.sh"`.

`init_multicloud_v1.37.4.sh` joins a Kubernetes 1.37 cluster the same way. Since this image boots cgroup v1 (see above),
that template starts the kubelet with `--fail-cgroupv1=false`: the kubelet still runs on cgroup v1, but marks that support deprecated.

The image does not pre-load the Kubernetes system images (Calico, Flannel, `kube-proxy`, `pause`) into
`/opt/docker-system-images`, as the Amazon Linux 2 images of `deploy/infra/aws/install-*-node.sh` do. The user data
downloads them when a node starts, and falls back to that folder only if the download fails: so on this image, a node
then has no local copy of them.

## Connection to the temporary instance

Packer provisions the image over ssh. The way the ssh connection is established is controlled
by `ssh_interface` (`--ssh-interface`):

| Value | Connection | Requirements |
|---|---|---|
| `session_manager` (default) | A tunnel via SSM, no inbound access to the instance | `iam_instance_profile` with `AmazonSSMManagedInstanceCore`, `iam:PassRole` for the build identity, `session-manager-plugin` installed next to packer, outbound `443` to the SSM endpoints |
| `private_ip` | A direct ssh connection to the private IP of the instance | Inbound access to port `22` from the packer host, which shall be able to reach the private IP, i.e. run in the same VPC or via peering/VPN |

`private_ip` requires no IAM permissions at all - `--instance-profile` becomes optional and is not
requested from AWS. This is the option to use, if the build identity is not allowed to pass roles.
Public IPs are not used in either case.

## Security group and SSH key pair

By default packer creates a temporary security group and a temporary key pair for the temporary
instance and removes them afterwards. Existing ones may be used instead:

| Variable | Wrapper option | Default |
|---|---|---|
| `security_group_ids` | `--security-group-ids sg-xxx[,sg-yyy]` | *empty*, i.e. a temporary security group is created |
| `temporary_security_group_source_cidrs` | `--temporary-sg-source-cidrs CIDR[,CIDR]` | *empty*, i.e. packer allows `0.0.0.0/0` |
| `ssh_keypair_name` | `--ssh-keypair-name` | *empty*, i.e. a temporary key pair is created |
| `ssh_private_key_file` | `--ssh-private-key-file` | *empty* |

`ssh_keypair_name` and `ssh_private_key_file` shall be set together - the private key, which matches
the key pair, is required to connect to the instance.

Inbound rules depend on `ssh_interface`:

* `session_manager` - **no inbound rules are required at all**
* `private_ip` - inbound TCP `22` from the packer host is required. A temporary security group allows
  it from `0.0.0.0/0`, unless `temporary_security_group_source_cidrs` narrows that down. Note that
  a custom `security_group_ids` is used as is, i.e. packer does not add any rules to it, so it shall
  already allow the ssh access

`temporary_security_group_source_cidrs` is ignored, when `security_group_ids` is set.

In both cases the security group shall allow outbound traffic to:

* `443`/`80` for the packages, which are installed by `$TYPE/install-deps.sh`: Amazon Linux 2023 repositories,
  `cloud-pipeline-oss-builds.s3.*` and, for the `gpu` type, the Nvidia locations
  (see [Nvidia driver](#nvidia-driver-gpu) - an internal mirror may be used instead)
* `443` for the SSM endpoints (`ssm`, `ssmmessages`, `ec2messages`) - for the `session_manager`
  interface only, otherwise the instance does not register in SSM and the build fails waiting
  for the ssh connection

The subnet shall also have a route to those destinations, i.e. a NAT/Internet gateway or the corresponding
VPC endpoints.

## IAM permissions of the build identity

The identity, which runs packer, requires the following permissions. They are the calls, which the packer
`amazon` plugin makes with the settings of `ami.pkr.hcl`, as checked against the plugin v1.8.4 (the version, which
`packer init` installs for `>= 1.2.8` at the time of writing):

* Always:
  * `ec2:DescribeRegions` - the region is validated before the build
  * `ec2:DescribeImages` - the source AMI lookup, the check of the new AMI name and the wait for the new AMI
  * `ec2:DescribeSubnets` - the VPC and the availability zone of `subnet_id`
  * `ec2:DescribeSecurityGroups` - the check of `security_group_ids`, or the wait for the temporary security group
  * `ec2:RunInstances`, `ec2:DescribeInstances`, `ec2:StopInstances` and `ec2:TerminateInstances` - the temporary instance
  * `ec2:DescribeVolumes` - the check for the volumes, which the temporary instance leaves behind (without it,
    packer logs an error)
  * `ec2:CreateImage` and `ec2:CreateTags` - the AMI and its tags. No `snapshot_tags` are set, but packer applies
    the AMI tags to the snapshots of the AMI as well, so `CreateTags` covers the snapshots too
* A temporary key pair, i.e. no `ssh_keypair_name`: `ec2:CreateKeyPair` and `ec2:DeleteKeyPair`
* A temporary security group, i.e. no `security_group_ids`: `ec2:CreateSecurityGroup` and
  `ec2:DeleteSecurityGroup`, plus `ec2:AuthorizeSecurityGroupIngress` for the `private_ip` interface only (the ssh
  rule; with `session_manager`, packer adds no rule)
* The `session_manager` interface only, as `private_ip` does not use an instance profile:
  * `iam:PassRole` for the role behind `iam_instance_profile` - otherwise `RunInstances` is rejected
  * `ssm:StartSession` for the instance and the `AWS-StartPortForwardingSession` document, and `ssm:TerminateSession`
  * `ec2:DescribeInstanceStatus` allows packer to close the SSM tunnel gracefully, instead of leaving
    it idle for ~20 minutes
* An account, which encrypts the EBS volumes by default with a customer managed KMS key: `kms:CreateGrant`,
  `kms:Decrypt`, `kms:DescribeKey`, `kms:GenerateDataKeyWithoutPlaintext` and `kms:ReEncrypt*` for that key, as the
  volumes of the temporary instance are encrypted with it
* No IAM read permissions: `skip_profile_validation = true` is set, so packer does not call
  `iam:GetInstanceProfile` to check the profile upfront. Without it the build fails immediately with
  `Couldn't find specified instance profile: ... AccessDenied ... iam:GetInstanceProfile`,
  even though the profile exists and is usable
* No `ec2:ModifyImageAttribute`: the AMI gets no description (see the tags above), and is not shared
* No `ssm:GetConnectionStatus`: packer calls it only with `session_manager_reconnect_on_reboot`, which is not set

## Nvidia driver (gpu)

| Variable | Environment variable | Default |
|---|---|---|
| `nvidia_driver_version` | `NVIDIA_DRIVER_VERSION` | `595.58.03` |
| `nvidia_driver_url_prefix` | `NVIDIA_DRIVER_URL_PREFIX` | *empty*, i.e. the public Nvidia locations |

Both may be set via the wrapper (`--nvidia-driver-version`, `--nvidia-driver-url-prefix`),
via `$TYPE/ami.pkrvars.hcl` or via the corresponding environment variable, if `gpu/install-deps.sh`
is executed directly. The driver version is recorded in the `Nvidia_Driver_Version` tag of the
resulting AMI.

### Default (public Nvidia locations)

If `nvidia_driver_url_prefix` is not set, the driver runfile and the rpm packages are downloaded from Nvidia:

* `https://us.download.nvidia.com/tesla/$version/NVIDIA-Linux-$(arch)-$version.run`
* `https://developer.download.nvidia.com/compute/cuda/repos/amzn2023/x86_64/<package>-$version-1.amzn2023.x86_64.rpm`
  for `nvidia-fabricmanager`, `nvidia-persistenced` and the package with `libnvidia-cfg`, which `nvidia-persistenced`
  requires: `libnvidia-cfg` for the drivers before 610, and `nvidia-driver-common` for 610 and later, as Nvidia
  no longer ships a separate `libnvidia-cfg` package since then

The 610 and later `nvidia-driver-common` packages enable `nvidia-powerd` (Dynamic Boost, for notebook GPUs) via
a systemd preset. `gpu/install-deps.sh` disables it.

The `gpu` image requires Fabric Manager, so only a driver version with a `nvidia-fabricmanager-$version` package in
that repository is supported. The 620 drivers are not: Nvidia ships Fabric Manager for them as the
`nvidia-fabricmanager-direct` package, which does not follow the driver version, with a `libnvidia-fmdrv-$version`
package, and these scripts do not install those. To list the driver versions, which have the package:

```
curl -s https://developer.download.nvidia.com/compute/cuda/repos/amzn2023/x86_64/ \
    | grep -oE 'nvidia-fabricmanager-[0-9.]+-1\.amzn2023\.x86_64\.rpm' \
    | sed -E 's/^nvidia-fabricmanager-//; s/-1\.amzn2023.*//' | sort -u -V | tail
```

A version from this list also needs its runfile at `https://us.download.nvidia.com/tesla/$version/`, which some
versions do not have, e.g. `610.43.02`. To check a version:

```
VERSION=615.71.10
curl -s -o /dev/null -I -L -w '%{http_code}\n' \
    "https://us.download.nvidia.com/tesla/$VERSION/NVIDIA-Linux-x86_64-$VERSION.run"   # 200, if it exists
```

### Custom location (e.g. an internal mirror)

If `nvidia_driver_url_prefix` is set, e.g. to `https://server/tools/nvidia/drivers/`, everything is
taken from a single archive at `$nvidia_driver_url_prefix/$version.tgz`, e.g.
`https://server/tools/nvidia/drivers/595.58.03.tgz`. The archive is unpacked and:

* exactly one `*.run` file is expected at any depth - it is installed as the driver (the build fails otherwise)
* all `*.rpm` files found are installed in a single `yum install` call, so that dependencies between
  them are resolved (at least one is expected, as `nvidia-fabricmanager` and `nvidia-persistenced`
  are enabled afterwards)

To create such an archive from the public Nvidia locations, with the same files as the default download:

```
VERSION=615.71.10
RPM_URL=https://developer.download.nvidia.com/compute/cuda/repos/amzn2023/x86_64

# libnvidia-cfg for the drivers before 610, nvidia-driver-common for 610 and later
if [ "${VERSION%%.*}" -ge 610 ]; then CFG_PACKAGE=nvidia-driver-common; else CFG_PACKAGE=libnvidia-cfg; fi

mkdir "nvidia-$VERSION"
curl -f -L -o "nvidia-$VERSION/NVIDIA-Linux-x86_64-$VERSION.run" \
    "https://us.download.nvidia.com/tesla/$VERSION/NVIDIA-Linux-x86_64-$VERSION.run"
for PACKAGE in nvidia-fabricmanager "$CFG_PACKAGE" nvidia-persistenced; do
    curl -f -L -o "nvidia-$VERSION/$PACKAGE-$VERSION-1.amzn2023.x86_64.rpm" \
        "$RPM_URL/$PACKAGE-$VERSION-1.amzn2023.x86_64.rpm"
done
# COPYFILE_DISABLE=1 stops the macOS tar from adding "._*" files, i.e. a second "*.run" file, to the archive
COPYFILE_DISABLE=1 tar -czf "$VERSION.tgz" -C "nvidia-$VERSION" .
```

Then upload `$VERSION.tgz` to the location, so that it is served as `$nvidia_driver_url_prefix/$VERSION.tgz`.

## Build using wrapper

Run `build.sh` with `bash` from this directory: the file is not executable, and it uses the `cpu/` and `gpu/` paths
relative to it. With `--type all` (or no `--type`), it builds the `cpu` image and then the `gpu` image, also when the
`cpu` build fails, and exits with a non-zero code if any of the builds failed.

```
cd cloud-pipeline/deploy/infra/aws/packer

# Make sure "--instance-profile" grants "AmazonSSMManagedInstanceCore" policy access or similar.
# It is not required, if "--ssh-interface private_ip" is used
bash build.sh --region us-east-1 \
         --instance-profile SSM_Role \
         --subnet-id subnet-xxxxxxx \
         --type cpu|gpu|all \
         [--source-ami ami-xxxxxxx | --kernel-version 6.1|6.12|6.18] \
         [--instance-type g4dn.xlarge] \
         [--ssh-interface session_manager|private_ip] \
         [--security-group-ids sg-xxxxxxx,sg-yyyyyyy] \
         [--temporary-sg-source-cidrs 10.0.0.0/8] \
         [--ssh-keypair-name my-key --ssh-private-key-file ~/.ssh/my-key.pem] \
         [--nvidia-driver-version 595.58.03] \
         [--nvidia-driver-url-prefix https://server/tools/nvidia/drivers/]
```

## Install packer
```
cd ~
wget -q https://releases.hashicorp.com/packer/1.14.3/packer_1.14.3_linux_amd64.zip
unzip packer_1.14.3_linux_amd64.zip
```

## Build AMI
```
TYPE="cpu|gpu"
cd cloud-pipeline/deploy/infra/aws/packer

# Modify "$TYPE/ami.pkrvars.hcl" file with the actual parameters
# Make sure "iam_instance_profile" grants "AmazonSSMManagedInstanceCore" policy access or similar
~/packer init .
~/packer build --var-file="$TYPE/ami.pkrvars.hcl" .
```
