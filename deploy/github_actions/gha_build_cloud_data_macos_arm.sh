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

# Builds the Cloud Data app for MacOS (Apple silicon), signed and notarized when CLOUD_DATA_REQUIRES_SIGNING is
# "true", and uploads it for the distribution build (get_cloud_data_macos in gha_pack_dist.sh).
# It runs in a job of its own, in parallel with the pipe CLI one (gha_build_macos_arm.sh)

set -e

CLOUD_PIPELINE_BUILD_NUMBER=$(($CLOUD_PIPELINE_BUILD_NUMBER_SEED+$GITHUB_RUN_NUMBER))

./gradlew -PbuildNumber=${CLOUD_PIPELINE_BUILD_NUMBER}.${GITHUB_SHA} \
          -Pprofile=release \
          cloud-pipeline-webdav-client:buildMacArm \
          --no-daemon

pip install awscli

CLOUD_DATA_DIST_NAME="cloud-data-macos-arm64.${CLOUD_PIPELINE_BUILD_NUMBER}.zip"
cp cloud-pipeline-webdav-client/out/cloud-data-macos-arm64.zip "$CLOUD_DATA_DIST_NAME"
if [ "$GITHUB_REPOSITORY" == "epam/cloud-pipeline" ]; then
    if [ "$GITHUB_REF_NAME" == "develop" ] || [ "$GITHUB_REF_NAME" == "master" ] || [[ "$GITHUB_REF_NAME" == "release/"* ]] || [[ "$GITHUB_REF_NAME" == "stage/"* ]] || [[ "$GITHUB_REF_NAME" == "vscode-ext" ]] || [[ "$GITHUB_REF_NAME" == "java21_migration" ]] ; then
        aws s3 cp --no-progress "$CLOUD_DATA_DIST_NAME" s3://cloud-pipeline-oss-builds/temp/
    fi
fi
