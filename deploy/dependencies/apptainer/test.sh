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

# Tests publish.sh against a stub aws CLI, which records its calls and answers as told, and a scratch git
# history (older -> newer): the build goes to the folder of its Apptainer version; a build of an older commit
# does not replace a newer one; an unclear answer of S3, a wrong checksum or a build info without a version
# publish nothing. The workflow runs it before the build. Needs git.
#
# Usage: test.sh

set -uo pipefail

PUBLISH="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/publish.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "${WORK:?}"' EXIT
export GIT_AUTHOR_NAME=test GIT_AUTHOR_EMAIL=test@localhost GIT_COMMITTER_NAME=test GIT_COMMITTER_EMAIL=test@localhost

mkdir -p "$WORK/bin" "$WORK/dist" "$WORK/repo"
git -C "$WORK/repo" init -q
git -C "$WORK/repo" commit -q --allow-empty -m older && OLDER="$(git -C "$WORK/repo" rev-parse HEAD)"
git -C "$WORK/repo" commit -q --allow-empty -m newer && NEWER="$(git -C "$WORK/repo" rev-parse HEAD)"
git clone -q --depth 1 "file://$WORK/repo" "$WORK/shallow"
UNKNOWN=1111111111111111111111111111111111111111

# The stub: AWS_STUB_INFO answers head-object (exists, missing or denied) for BUILD-INFO.txt;
# AWS_STUB_PUBLISHED is the commit of the published build
cat > "$WORK/bin/aws" <<'EOF'
#!/bin/bash
echo "aws $*" >> "$AWS_STUB_CALLS"
if [ "$1 $2" = "s3api head-object" ]; then
    case "$AWS_STUB_INFO" in
        exists) echo '{"ContentLength": 1}' ;;
        missing) echo 'An error occurred (404) when calling the HeadObject operation: Not Found' >&2; exit 254 ;;
        *) echo 'An error occurred (403) when calling the HeadObject operation: Forbidden' >&2; exit 254 ;;
    esac
elif [ "$1 $2" = "s3 cp" ] && [ "${*: -1}" = - ]; then
    printf 'Apptainer distribution for /var/lib/apptainer\ncommit: %s\n' "$AWS_STUB_PUBLISHED"
fi
EOF
chmod +x "$WORK/bin/aws"
echo distribution > "$WORK/dist/apptainer.tgz"
(cd "$WORK/dist" && sha256sum apptainer.tgz > apptainer.tgz.sha256)

TARGET="s3://cloud-pipeline-oss-builds/tools/apptainer/1.6.1"
UPLOAD="aws s3 cp --no-progress $WORK/dist/apptainer.tgz $TARGET/apptainer.tgz"
UPLOAD_SHA256="aws s3 cp --no-progress $WORK/dist/apptainer.tgz.sha256 $TARGET/apptainer.tgz.sha256"
UPLOAD_INFO="aws s3 cp --no-progress $WORK/dist/BUILD-INFO.txt $TARGET/BUILD-INFO.txt"
failed=0
calls=""

# publish <case> <commit of this build> <info> <published commit> <expected exit code> [<apptainer version>]
# GIT_DIR_OF_TEST: the history publish.sh compares commits in (default: the scratch history)
publish() {
    local case="$1" code version="${6-1.6.1}"
    {
        printf 'Apptainer distribution for /var/lib/apptainer\ncommit: %s\nsources:\n' "$2"
        [ -n "$version" ] && printf '  apptainer %s 93f6ac63\n' "$version"
        printf '  go 1.26.10 ccfe7ae8\n'
    } > "$WORK/dist/BUILD-INFO.txt"
    : > "$WORK/calls"
    PATH="$WORK/bin:$PATH" AWS_STUB_CALLS="$WORK/calls" AWS_STUB_INFO="$3" AWS_STUB_PUBLISHED="$4" \
        CP_PUBLISH_GIT_DIR="${GIT_DIR_OF_TEST:-$WORK/repo}" bash "$PUBLISH" "$WORK/dist" > "$WORK/out" 2>&1
    code=$?
    calls="$(cat "$WORK/calls")"
    if [ "$code" -ne "$5" ]; then
        echo "[FAIL] $case: exit code $code, expected $5: $(tail -2 "$WORK/out")"
        failed=1
        return 1
    fi
}
# expect <case> <what> <command...>: the command succeeds
expect() {
    local case="$1" what="$2"
    shift 2
    if "$@"; then echo "[OK]   $case: $what"; else echo "[FAIL] $case: not $what"; failed=1; fi
}
called() { grep -qxF "$1" <<< "$calls"; }
all_published() { called "$UPLOAD" && called "$UPLOAD_SHA256" && called "$UPLOAD_INFO"; }
warned() { grep -q "::warning::$1" "$WORK/out"; }
no_upload() { ! grep -q "s3 cp --no-progress" <<< "$calls"; }
checks_its_version_folder() {
    called "aws s3api head-object --bucket cloud-pipeline-oss-builds --key tools/apptainer/1.6.1/BUILD-INFO.txt"
}

if publish "first publication" "$NEWER" missing "" 0; then
    expect "first publication" "it checks the folder of its version" checks_its_version_folder
    expect "first publication" "the distribution, its checksum and build info are published" all_published
fi
if publish "another version" "$NEWER" missing "" 0 1.7.0; then
    expect "another version" "it goes to the folder of that version" \
        called "aws s3 cp --no-progress $WORK/dist/apptainer.tgz s3://cloud-pipeline-oss-builds/tools/apptainer/1.7.0/apptainer.tgz"
fi
if publish "build of a newer commit" "$NEWER" exists "$OLDER" 0; then
    expect "build of a newer commit" "it replaces the older build" all_published
fi
if publish "build of an older commit" "$OLDER" exists "$NEWER" 0; then
    expect "build of an older commit" "the newer build stays" no_upload
fi
if publish "same commit again" "$NEWER" exists "$NEWER" 0; then
    expect "same commit again" "it is published again" called "$UPLOAD"
fi
if publish "published commit not in the history" "$NEWER" exists "$UNKNOWN" 0; then
    expect "published commit not in the history" "it is replaced" called "$UPLOAD"
fi
if publish "published build info without a commit" "$NEWER" exists "" 0; then
    expect "published build info without a commit" "it is replaced, with a warning" warned ".*has no commit"
    expect "published build info without a commit" "the distribution is published" called "$UPLOAD"
fi
if publish "commit of this build not in the history" "$UNKNOWN" exists "$OLDER" 1; then
    expect "commit of this build not in the history" "aws is not called" test -z "$calls"
fi
if GIT_DIR_OF_TEST="$WORK/shallow" publish "shallow history" "$NEWER" exists "$OLDER" 1; then
    expect "shallow history" "aws is not called" test -z "$calls"
fi
if publish "build info without a version" "$NEWER" missing "" 1 ""; then
    expect "build info without a version" "aws is not called" test -z "$calls"
fi
if publish "unclear answer about the build info" "$NEWER" denied "" 1; then
    expect "unclear answer about the build info" "nothing is copied" no_upload
fi
echo corrupted >> "$WORK/dist/apptainer.tgz"
if publish "wrong checksum" "$NEWER" exists "$OLDER" 1; then
    expect "wrong checksum" "aws is not called" test -z "$calls"
fi

[ "$failed" -eq 0 ] && echo "==== passed" || echo "==== FAILED"
exit "$failed"
