#!/bin/bash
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

# Runs in quay.io/pypa/manylinux2014_x86_64 (glibc 2.17), started by build.sh. Builds Apptainer of sources.txt
# with the Go of sources.txt into /var/lib/apptainer, checks the result and packs /out/apptainer.tgz.

set -euo pipefail

RECIPE=/recipe
OUT=/out
SRC=/tmp/src
BUILD=/tmp/build
# The runs install it here: the prefix is compiled in, the configuration and the starter are found by it
PREFIX=/var/lib/apptainer
STAGE=/tmp/stage
JOBS="$(nproc)"

mkdir -p "$SRC" "$BUILD" "$STAGE" "$OUT"

log() { echo "==== $(date -u +%H:%M:%S) $*"; }

source_field() {
    awk -v name="$1" -v field="$2" '$1 == name { print $field }' "$RECIPE/sources.txt"
}

# Downloads a source of sources.txt, checks its SHA256, unpacks it into $BUILD and prints the unpacked folder.
# Runs in $(...), where bash turns off -e: each step returns on its own error.
fetch() {
    local name="$1" sha url file top
    sha="$(source_field "$name" 3)"
    url="$(source_field "$name" 4)"
    [ -n "$sha" ] && [ -n "$url" ] || { echo "[ERROR] no source '$name' in sources.txt" >&2; return 1; }
    file="$SRC/$(basename "$url")"
    curl -fsSL --retry 5 --retry-delay 10 -o "$file" "$url" || { echo "[ERROR] download of $url" >&2; return 1; }
    echo "$sha  $file" | sha256sum -c - >&2 || { echo "[ERROR] SHA256 of $file" >&2; return 1; }
    tar -xf "$file" -C "$BUILD" || { echo "[ERROR] unpacking $file" >&2; return 1; }
    top="$(tar -tf "$file" | sed -n 1p)"
    [ -n "$top" ] || { echo "[ERROR] $file is empty" >&2; return 1; }
    echo "$BUILD/${top%%/*}"
}

log "go $(source_field go 2)"
go_dir="$(fetch go)"
export PATH="$go_dir/bin:$PATH"
# The Go of sources.txt, and the Go modules vendored in the Apptainer sources: nothing else is downloaded
export GOTOOLCHAIN=local GOPROXY=off GOFLAGS=-mod=vendor
go version

log "apptainer $(source_field apptainer 2)"
dir="$(fetch apptainer)"
cd "$dir"
# The starter requests no capability that the process does not hold: otherwise, where the container runtime is older
# than the kernel, every container of root fails, "apptainer build" with %post included
for patch_file in "$RECIPE"/patches/*.patch; do
    [ -f "$patch_file" ] || continue
    patch -p1 < "$patch_file"
done
# --with-suid: a user other than root runs containers with the setuid starter, as with the Singularity of the
# platform, so the kernel of the node needs no unprivileged user namespaces. Without libsubid and seccomp: their
# libraries are not on every image. The FUSE tools that upstream bundles (squashfuse, fuse2fs, fuse-overlayfs) are
# for the unprivileged mode only, and mksquashfs comes from the squashfs-tools of the image.
# builddir stays in the sources (the default): Go finds the module of Apptainer from there
./mconfig --with-suid --without-libsubid --without-seccomp --prefix="$PREFIX"
make -C builddir -j"$JOBS"
make -C builddir install DESTDIR="$STAGE"
# Smaller download at every run start: no debug sections. Go keeps its own tables for the stack traces. strip writes
# the files anew, so the setuid starter gets its mode back
find "$STAGE$PREFIX/bin" "$STAGE$PREFIX/libexec" -type f -exec sh -c 'readelf -h "$1" > /dev/null 2>&1 && strip --strip-debug "$1"' _ {} \;
chmod 4755 "$STAGE$PREFIX/libexec/apptainer/bin/starter-suid"
LICENSES="$STAGE$PREFIX/share/licenses"
mkdir -p "$LICENSES/apptainer" "$LICENSES/go"
cp LICENSE.md LICENSE_DEPENDENCIES.md LICENSE_THIRD_PARTY.md "$LICENSES/apptainer/"
cp "$go_dir/LICENSE" "$LICENSES/go/"
cd /

log "checks"
P="$STAGE$PREFIX"
failed=0
# No shared library outside glibc: the runs install nothing for Apptainer itself
GLIBC_LIBS='^(libc\.so\.6|libm\.so\.6|libpthread\.so\.0|libdl\.so\.2|libutil\.so\.1|librt\.so\.1|libresolv\.so\.2|ld-linux-x86-64\.so\.2)$'
for f in $(find "$P/bin" "$P/libexec" -type f); do
    readelf -h "$f" > /dev/null 2>&1 || continue
    for lib in $(readelf -d "$f" | sed -n 's/.*Shared library: \[\(.*\)\]/\1/p'); do
        if ! [[ "$lib" =~ $GLIBC_LIBS ]]; then
            echo "[ERROR] ${f#$P/} needs $lib"
            failed=1
        fi
    done
done
STARTER_SUID="$P/libexec/apptainer/bin/starter-suid"
if [ "$(stat -c '%u %a' "$STARTER_SUID" 2>/dev/null)" != "0 4755" ]; then
    echo "[ERROR] libexec/apptainer/bin/starter-suid is not setuid root: $(stat -c '%U %a' "$STARTER_SUID" 2>&1)"
    failed=1
fi
if ! grep -qx 'allow setuid = yes' "$P/etc/apptainer/apptainer.conf"; then
    echo "[ERROR] etc/apptainer/apptainer.conf does not allow setuid"
    failed=1
fi
for link in apptainer singularity run-singularity; do
    [ -e "$P/bin/$link" ] || { echo "[ERROR] no bin/$link"; failed=1; }
done
# A setuid build refuses to run from another path than its prefix: run it from there, as the runs do
cp -a "$P" "$PREFIX"
"$PREFIX/bin/apptainer" --version || { echo "[ERROR] bin/apptainer does not start"; failed=1; }
rm -rf "$PREFIX"
[ "$failed" -eq 0 ] || exit 1

log "pack"
{
    echo "Apptainer distribution for $PREFIX"
    echo "commit: $GIT_COMMIT"
    echo "build image: $BUILD_IMAGE"
    echo "built: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "sources:"
    grep -vE '^(#|$)' "$RECIPE/sources.txt" | awk '{ print "  " $1 " " $2 " " $3 }'
    echo "patches:"
    (cd "$RECIPE/patches" && for f in *.patch; do if [ -f "$f" ]; then echo "  $(sha256sum "$f" | cut -d' ' -f1)  $f"; fi; done)
} > "$P/BUILD-INFO.txt"
cp "$P/BUILD-INFO.txt" "$OUT/BUILD-INFO.txt"
# Owned by root, with the setuid bit of the starter: the runs unpack it as root, which keeps both
tar --numeric-owner --owner=0 --group=0 -C "$STAGE$(dirname "$PREFIX")" -czf "$OUT/apptainer.tgz" "$(basename "$PREFIX")"
(cd "$OUT" && sha256sum apptainer.tgz > apptainer.tgz.sha256)
log "done: $(du -h "$OUT/apptainer.tgz" | cut -f1)"
