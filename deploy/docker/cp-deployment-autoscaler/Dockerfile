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

ARG BASE_IMAGE="rockylinux/rockylinux:9.8"

FROM $BASE_IMAGE

ARG CP_PYTHON3_DIST_URL="https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/python/3/python3.12.tar.gz"
ENV DEPLOYMENT_AUTOSCALER_HOME=/opt/deployment-autoscaler \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1
ENV PYTHONPATH="${DEPLOYMENT_AUTOSCALER_HOME}"

RUN curl -sSfL "$CP_PYTHON3_DIST_URL" -o /tmp/python3.tgz && \
    tar -xzf /tmp/python3.tgz -C /usr/local/ && \
    rm -f /tmp/python3.tgz && \
    ln -sf /usr/local/python3.12/bin/python3.12 /usr/local/bin/python3

COPY requirements.txt ${DEPLOYMENT_AUTOSCALER_HOME}/requirements.txt
RUN python3 -m pip install --no-cache-dir -r ${DEPLOYMENT_AUTOSCALER_HOME}/requirements.txt

COPY autoscale_deploy.py ${DEPLOYMENT_AUTOSCALER_HOME}/autoscale_deploy.py
COPY autoscaler ${DEPLOYMENT_AUTOSCALER_HOME}/autoscaler
COPY init_multicloud.sh ${DEPLOYMENT_AUTOSCALER_HOME}/init_multicloud.sh
# Copied from scripts/autoscaling before the build
COPY init_multicloud_install_docker.sh ${DEPLOYMENT_AUTOSCALER_HOME}/init_multicloud_install_docker.sh

WORKDIR ${DEPLOYMENT_AUTOSCALER_HOME}
CMD ["python3", "/opt/deployment-autoscaler/autoscale_deploy.py"]
