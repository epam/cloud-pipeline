#!/bin/bash
# Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

# Builds the Cloud Data app for MacOS (Apple silicon) on a MacOS host, without docker:
#   out/cloud-data-macos-arm64.zip
# Run by the ":cloud-pipeline-webdav-client:buildMacArm" Gradle task, which also copies the zip into the API static files.
# CLOUD_DATA_APP_VERSION is the platform version the app reports - the one "./gradlew -q printVersion" prints.
# Set CLOUD_DATA_REQUIRES_SIGNING=true (and the MAC_SIGN_* variables sign_mac.sh reads)
# to sign and notarize the app before it is zipped.

CP_CLOUD_DATA_SOURCES_DIR="${CP_CLOUD_DATA_SOURCES_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)}"
cd "$CP_CLOUD_DATA_SOURCES_DIR" || exit 1
CLOUD_DATA_COMMIT_HASH=$(git log --pretty=tformat:"%H" -n1 .)

version_file="scripts/PublishVersionPlugin.js"
cp "$version_file" /tmp/version.bkp
trap 'cp /tmp/version.bkp "$CP_CLOUD_DATA_SOURCES_DIR/$version_file"' EXIT
sed -i '' "s/1111111111111111111111111111111111111111/$CLOUD_DATA_COMMIT_HASH/g" "$version_file"

if ! npm install; then
    echo "Unable to install the dependencies of Cloud Data for MacOS"
    exit 1
fi
npm run package:macos -- --arch=arm64

if [ $? -ne 0 ]; then
    echo "Unable to build UI for MacOS"
    exit 1
fi

if [ "$CLOUD_DATA_REQUIRES_SIGNING" == "true" ]; then
    bash sign_mac.sh "$CP_CLOUD_DATA_SOURCES_DIR/out/cloud-data-darwin-arm64/cloud-data.app"
    if [ $? -ne 0 ]; then
        echo "Unable to sign Cloud Data for MacOS"
        exit 1
    fi
fi

cd out || exit 1
rm -f cloud-data-macos-arm64.zip
ditto -c -k --keepParent cloud-data-darwin-arm64 cloud-data-macos-arm64.zip
