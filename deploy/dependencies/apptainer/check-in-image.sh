#!/bin/sh
# Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#    http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

# Runs in a privileged container of a base image, started by check.sh, with the tarball in /dist. Installs
# squashfs-tools as workflows/pipe-common/shell/apptainer_setup does, unpacks the distribution into
# /var/lib/apptainer as a run does, then checks it. POSIX sh: the base images differ.

PREFIX=/var/lib/apptainer
A="$PREFIX/bin/apptainer"
# A public registry without the rate limits of Docker Hub
IMAGE_URI="docker://public.ecr.aws/docker/library/alpine:3.20"
TEST_USER=cptester
FAILED=0

pass() { echo "[OK] $*"; }
fail() { echo "[FAIL] $*"; FAILED=1; }

OS="$( (. /etc/os-release && echo "$PRETTY_NAME") 2>/dev/null || cat /etc/system-release)"
echo "==== $OS, glibc $(ldd --version 2>&1 | head -1 | awk '{ print $NF }')"

# CentOS 7 is out of support: its packages are only in the vault
if grep -qs 'CentOS Linux 7' /etc/os-release; then
    sed -i -e 's/^mirrorlist=/#mirrorlist=/' -e 's|^#\{0,1\}baseurl=http://mirror.centos.org|baseurl=http://vault.centos.org|' \
        /etc/yum.repos.d/CentOS-*.repo
fi
# squashfs-tools, as apptainer_setup installs it; the rest is for the check itself (the minimal images lack
# tar, find, useradd and su; setpriv)
if command -v apt-get > /dev/null; then
    apt-get update -qq > /tmp/packages.log 2>&1 \
        && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq squashfs-tools ca-certificates >> /tmp/packages.log 2>&1 \
        && { command -v setpriv > /dev/null || apt-get install -y -qq setpriv >> /tmp/packages.log 2>&1; }
else
    yum install -y -q squashfs-tools tar gzip findutils shadow-utils util-linux > /tmp/packages.log 2>&1
fi
if [ $? -eq 0 ]; then
    pass "squashfs-tools installed: $(command -v mksquashfs)"
else
    fail "packages not installed: $(tail -2 /tmp/packages.log)"
    exit 1
fi

mkdir -p "$(dirname "$PREFIX")"
tar -xzf /dist/apptainer.tgz -C "$(dirname "$PREFIX")" || { fail "apptainer.tgz does not unpack"; exit 1; }
"$A" --version > /dev/null 2>&1 || { fail "$A does not start"; exit 1; }
pass "$("$A" --version)"

# Libraries: nothing outside glibc, and all of it in the image
for f in $(find "$PREFIX/bin" "$PREFIX/libexec" -type f); do
    head -c 4 "$f" | grep -q 'ELF' || continue
    for lib in $(ldd "$f" 2>/dev/null | awk '/not found/ { print $1 }'); do
        fail "${f#$PREFIX/} needs $lib, which this image lacks"
    done
done

STARTER_SUID="$PREFIX/libexec/apptainer/bin/starter-suid"
if [ "$(stat -c '%u %a' "$STARTER_SUID")" = "0 4755" ]; then
    pass "starter-suid is setuid root once unpacked"
else
    fail "starter-suid is not setuid root once unpacked: $(stat -c '%U %a' "$STARTER_SUID")"
fi

# The option that CP_CAP_APPTAINER_MOUNT_FS sets
if "$A" config global --set "mount hostfs" yes && grep -qx 'mount hostfs = yes' "$PREFIX/etc/apptainer/apptainer.conf"; then
    pass "config global sets 'mount hostfs'"
    "$A" config global --set "mount hostfs" no
else
    fail "config global does not set 'mount hostfs'"
fi

# An OCI image to SIF, with the mksquashfs of the image, then run by root
cd /tmp || exit 1
if "$A" -s pull /tmp/alpine.sif "$IMAGE_URI" > /tmp/pull.log 2>&1; then
    pass "pull of $IMAGE_URI"
else
    fail "pull of $IMAGE_URI: $(tail -3 /tmp/pull.log)"
    exit 1
fi
chmod 644 /tmp/alpine.sif
RELEASE="$("$A" -s exec /tmp/alpine.sif cat /etc/alpine-release 2>/tmp/exec.log)"
if [ -n "$RELEASE" ]; then
    pass "exec as root: alpine $RELEASE"
else
    fail "exec as root: $(tail -3 /tmp/exec.log)"
fi

# A build with %post: it runs a nested container with all the capabilities of the kernel for root, whatever
# apptainer.conf says. Then as a root without one of them, as under a container runtime older than the kernel
# (e.g. Docker 20.10 on Linux 5.9 and later), which the starter is patched for
printf 'Bootstrap: localimage\nFrom: /tmp/alpine.sif\n%%post\n    echo built > /built\n' > /tmp/built.def
LESS_CAPS="setpriv --bounding-set=-sys_boot --"
for runner in "" "$LESS_CAPS"; do
    case="${runner:+ without CAP_SYS_BOOT}"
    rm -rf /tmp/built.sif /tmp/built-sandbox
    if $runner "$A" -s build /tmp/built.sif /tmp/built.def > /tmp/build.log 2>&1 \
            && [ "$("$A" -s exec /tmp/built.sif cat /built)" = built ]; then
        pass "build with %post as root$case"
    else
        fail "build with %post as root$case: $(tail -3 /tmp/build.log)"
    fi
    if $runner "$A" -s build --sandbox /tmp/built-sandbox /tmp/built.def > /tmp/build.log 2>&1 \
            && [ "$(cat /tmp/built-sandbox/built)" = built ]; then
        pass "build --sandbox with %post as root$case"
    else
        fail "build --sandbox with %post as root$case: $(tail -3 /tmp/build.log)"
    fi
    [ -n "$runner" ] || continue
    if $runner "$A" -s exec /tmp/alpine.sif true > /tmp/exec.log 2>&1; then
        pass "exec as root$case"
    else
        fail "exec as root$case: $(tail -3 /tmp/exec.log)"
    fi
done

# Another user, as a run with CP_EXEC_AS_OWNER or an SSH session of the owner: the setuid starter
useradd -m "$TEST_USER" > /dev/null 2>&1 || { fail "useradd $TEST_USER"; exit 1; }
UID_OUTSIDE="$(id -u "$TEST_USER")"
UID_INSIDE="$(su -s /bin/sh "$TEST_USER" -c "cd /tmp && $A -s exec /tmp/alpine.sif id -u" 2>/tmp/user.log)"
if [ "$UID_INSIDE" = "$UID_OUTSIDE" ]; then
    pass "exec as $TEST_USER (uid $UID_INSIDE)"
else
    fail "exec as $TEST_USER: uid '$UID_INSIDE', expected $UID_OUTSIDE: $(tail -3 /tmp/user.log)"
fi
if su -s /bin/sh "$TEST_USER" -c "cd /tmp && $A -d exec /tmp/alpine.sif true" 2>&1 | grep -q 'starter-suid'; then
    pass "the run as $TEST_USER takes the setuid starter"
else
    fail "the run as $TEST_USER does not take the setuid starter"
fi

[ "$FAILED" -eq 0 ] && echo "==== passed: $OS" || echo "==== FAILED: $OS"
exit "$FAILED"
