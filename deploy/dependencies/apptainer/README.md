# Apptainer distribution

Builds `apptainer.tgz`: the Apptainer that the runs with the `CP_CAP_APPTAINER` capability install into
`/var/lib/apptainer` (`workflows/pipe-common/shell/apptainer_setup`). It unpacks to `apptainer/`, with
`bin/apptainer`, `bin/singularity` and `bin/run-singularity`.

- The versions are in `sources.txt`: Apptainer, and the Go that builds it, each checked by its SHA256. The Go
  modules come from the `vendor/` folder of the Apptainer sources; nothing else is downloaded.
- The build runs in `quay.io/pypa/manylinux2014_x86_64` (`glibc` 2.17), pinned by digest in `build.sh`, so it runs
  in any tool image with `glibc` 2.17 or later (CentOS 7 and later). It needs no library but `glibc`.
- The prefix `/var/lib/apptainer` is compiled in: the configuration (`etc/apptainer/apptainer.conf`) and the
  starters are found by it, so the distribution works there only.
- `--with-suid`: `libexec/apptainer/bin/starter-suid` is setuid root, and the tarball keeps it. A user other than
  root runs containers with it, as with the Singularity of the platform, so the node kernel needs no unprivileged
  user namespaces. A setuid Apptainer refuses to run from another path than its prefix.
- Not built: libsubid (`--fakeroot` with `/etc/subuid`) and seccomp, whose libraries are not on every image, and
  the FUSE tools that upstream bundles (squashfuse, fuse2fs, fuse-overlayfs, gocryptfs, PRoot), which the
  unprivileged mode needs. In a privileged job container, the images are mounted by the kernel.
- `patches/` are applied to the Apptainer sources before the build. `apptainer-1.6-starter-capabilities-held.patch`
  makes the starter request no capability that the process does not hold. Apptainer gives root all the capabilities
  of the kernel ("root default capabilities = full", and always for the nested container of a `%post` section). A
  container runtime older than the kernel grants a job container fewer of them, e.g. Docker 20.10 has no
  `CAP_PERFMON`, `CAP_BPF` and `CAP_CHECKPOINT_RESTORE` of Linux 5.9 and later. Without the patch, every container of
  root then fails: "Requesting capability set ... while permitted capability set is ...". The patch only drops
  capabilities from the request; the starter could not grant them anyway. So `--add-caps` with a capability that
  the job container does not have now drops it without an error. `BUILD-INFO.txt` lists the patches, with
  their SHA256.
- `mksquashfs`, which builds the SIF images, comes from the `squashfs-tools` package of the image, which
  `apptainer_setup` installs where it is missing.
- `share/licenses/` has the licenses of Apptainer, of the code it bundles, and of Go. `BUILD-INFO.txt` has the
  versions it was built from.

## Build and check

Needs Docker. On a host that is not x86-64 the build runs under emulation, and takes much longer.

```bash
deploy/dependencies/apptainer/build.sh /tmp/apptainer
deploy/dependencies/apptainer/check.sh centos:7 /tmp/apptainer
```

`check.sh` checks the SHA256 of the tarball, then, in a privileged container of the image, as a job container is:

- installs `squashfs-tools`, as `apptainer_setup` does, and unpacks the tarball into `/var/lib/apptainer`
- no library is missing, and `starter-suid` is setuid root
- `apptainer config global` sets the `mount hostfs` option, which `CP_CAP_APPTAINER_MOUNT_FS` turns on
- pulls `alpine` from the public ECR mirror of Docker Hub into a SIF file, and runs it as root and as another user,
  through the setuid starter
- builds an image with a `%post` section, to a SIF file and to a sandbox, as root, and does it again, and runs an
  image, as a root without `CAP_SYS_BOOT` (`setpriv --bounding-set`): a root that lacks a capability of the kernel,
  as under a container runtime older than the kernel. See `patches/` above

The workflow checks it in each image of `check-images.txt`: CentOS 7, Amazon Linux 2, Ubuntu 18.04, 20.04, 22.04
and 24.04, Rocky Linux 8 and 9, and Debian 12.

## Publish

On `develop`, the workflow publishes a build whose checks all pass with `publish.sh`, to
`s3://cloud-pipeline-oss-builds/tools/apptainer/<version>/`, where `<version>` is the Apptainer version of
`BUILD-INFO.txt`:

- `apptainer.tgz`, the file that `apptainer_setup` downloads by default from `tools/apptainer/1.6.1/`
- `apptainer.tgz.sha256` and `BUILD-INFO.txt`, the commit and the versions it was built from

A new Apptainer version goes to a folder of its own, beside the older ones, so a run that pins one with
`CP_APPTAINER_DISTR_URL` keeps it. Moving the runs to it is a change of the default URL in `apptainer_setup`.

It does not replace a build of a newer commit: the commit in the published `BUILD-INFO.txt` must be an ancestor of
the commit of the new build, or the same, in the full history of the repository. A published build of a commit that
is not in it, or without a commit, is replaced, with a warning. It stops, publishing nothing, when the commit of the
new build is not in the history, the history is shallow, the checksum is wrong, `BUILD-INFO.txt` has no Apptainer
version, or S3 gives an unclear answer. It needs `s3:ListBucket` on the bucket, so that a missing file reads as
missing, and `s3:GetObject` and `s3:PutObject` on `tools/apptainer/`.

`test.sh`, which the workflow runs before the build, tests `publish.sh` against a stub `aws` CLI and a scratch git
history.
