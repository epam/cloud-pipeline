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

# Publishes a checked Apptainer distribution where the runs download it: apptainer.tgz in
# s3://cloud-pipeline-oss-builds/tools/apptainer/<version>/, with its .sha256 and BUILD-INFO.txt (the commit and
# the versions it was built from). <version> is the Apptainer version of BUILD-INFO.txt, so a new version is
# published beside the older ones, which the runs that pin them keep.
#
# It does not replace a build of a newer commit: the commit of the published build must be an ancestor of the
# commit of this one (or the same), in the full git history of this repository. A published build of a commit
# that is not in it, or without a commit, is replaced, with a warning.
#
# Needs the aws CLI with credentials: s3:ListBucket on the bucket (so that a missing file reads as missing),
# s3:GetObject and s3:PutObject on the prefix.
#
# Usage: publish.sh <folder with apptainer.tgz>
# CP_APPTAINER_PUBLISH_BUCKET and CP_APPTAINER_PUBLISH_PREFIX override the target, CP_PUBLISH_GIT_DIR the
# repository.

set -euo pipefail

DIST_DIR="$(cd "${1:?usage: $0 <folder with apptainer.tgz>}" && pwd)"
(cd "$DIST_DIR" && sha256sum -c apptainer.tgz.sha256)
VERSION="$(awk '$1 == "apptainer" { print $2 }' "$DIST_DIR/BUILD-INFO.txt")"
COMMIT="$(sed -n 's/^commit: //p' "$DIST_DIR/BUILD-INFO.txt")"
[ -n "$VERSION" ] || { echo "[ERROR] no apptainer version in $DIST_DIR/BUILD-INFO.txt" >&2; exit 1; }
[ -n "$COMMIT" ] || { echo "[ERROR] no commit in $DIST_DIR/BUILD-INFO.txt" >&2; exit 1; }

BUCKET="${CP_APPTAINER_PUBLISH_BUCKET:-cloud-pipeline-oss-builds}"
PREFIX="${CP_APPTAINER_PUBLISH_PREFIX:-tools/apptainer/$VERSION}"
GIT_DIR_OF_REPO="${CP_PUBLISH_GIT_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && git rev-parse --show-toplevel)}"
TARGET="s3://$BUCKET/$PREFIX"
INFO_KEY="$PREFIX/BUILD-INFO.txt"

# Without the commit of this build, or with a shallow history, an older build could not be told from a newer one
if ! git -C "$GIT_DIR_OF_REPO" cat-file -e "$COMMIT^{commit}" 2>/dev/null; then
    echo "[ERROR] the commit of this build, $COMMIT, is not in the history of $GIT_DIR_OF_REPO" >&2
    exit 1
fi
if [ "$(git -C "$GIT_DIR_OF_REPO" rev-parse --is-shallow-repository)" != false ]; then
    echo "[ERROR] $GIT_DIR_OF_REPO has a shallow history: the published build cannot be compared with this one" >&2
    exit 1
fi

# Prints "exists" or "missing" for a key; stops on any other answer, as a guess could replace a newer build
state_of() {
    local answer
    if answer="$(aws s3api head-object --bucket "$BUCKET" --key "$1" 2>&1)"; then
        echo exists
    elif grep -qE '\(404\)|Not Found' <<< "$answer"; then
        echo missing
    else
        echo "[ERROR] cannot check s3://$BUCKET/$1: $answer" >&2
        exit 1
    fi
}

info_state="$(state_of "$INFO_KEY")"
if [ "$info_state" = exists ]; then
    published="$(aws s3 cp --quiet "s3://$BUCKET/$INFO_KEY" - | sed -n 's/^commit: //p')"
    if [ -z "$published" ]; then
        echo "::warning::s3://$BUCKET/$INFO_KEY has no commit: replacing the build it describes"
    elif [ "$published" != "$COMMIT" ]; then
        set +e
        git -C "$GIT_DIR_OF_REPO" merge-base --is-ancestor "$published" "$COMMIT" 2>/dev/null
        ancestry=$?
        set -e
        case "$ancestry" in
            0) echo "Replacing the build of $published, an ancestor of $COMMIT" ;;
            1) echo "::notice::not published: the published build of $published is not older than $COMMIT"
               exit 0 ;;
            *) echo "::warning::the published build of $published is not in the history of this repository (as this commit is): replacing it" ;;
        esac
    fi
fi

aws s3 cp --no-progress "$DIST_DIR/apptainer.tgz" "$TARGET/apptainer.tgz"
aws s3 cp --no-progress "$DIST_DIR/apptainer.tgz.sha256" "$TARGET/apptainer.tgz.sha256"
aws s3 cp --no-progress "$DIST_DIR/BUILD-INFO.txt" "$TARGET/BUILD-INFO.txt"
echo "Published $TARGET/apptainer.tgz:"
cat "$DIST_DIR/BUILD-INFO.txt"
