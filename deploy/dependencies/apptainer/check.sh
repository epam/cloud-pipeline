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

# Checks a built Apptainer distribution in a base image: unpacked into /var/lib/apptainer as a run does, it pulls
# an image and runs it, as root and as another user (through the setuid starter). Needs Docker. The container is
# privileged, as the job containers are: Apptainer mounts the images with loop devices. The repository is mounted
# too: root gets its capabilities by workflows/pipe-common/shell/apptainer_root_capabilities, as in a run.
#
# Usage: check.sh <image> <folder with apptainer.tgz>
# e.g.   check.sh centos:7 /tmp/apptainer

set -euo pipefail

IMAGE="${1:?usage: $0 <image> <folder with apptainer.tgz>}"
DIST_DIR="$(cd "${2:?usage: $0 <image> <folder with apptainer.tgz>}" && pwd)"
REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"

if command -v sha256sum > /dev/null; then
    (cd "$DIST_DIR" && sha256sum -c apptainer.tgz.sha256)
else
    (cd "$DIST_DIR" && shasum -a 256 -c apptainer.tgz.sha256)
fi

docker run --rm --platform linux/amd64 --privileged \
    -v "$DIST_DIR":/dist:ro \
    -v "$REPO_DIR":/repo:ro \
    "$IMAGE" \
    sh /repo/deploy/dependencies/apptainer/check-in-image.sh
