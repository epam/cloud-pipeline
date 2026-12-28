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

# Docker Hub's library/rockylinux has no 9.8 tag: the image of the Rocky Linux project
ARG BASE_IMAGE=rockylinux/rockylinux:9.8
FROM ${BASE_IMAGE}

# Common applications. procps-ng and gawk: the task wrapper of Nextflow (.command.run) collects the metrics of a
# task (.command.trace) with ps and awk
RUN dnf install -y --allowerasing \
                   wget \
                   git \
                   curl \
                   java-21-openjdk-headless \
                   graphviz \
                   procps-ng \
                   gawk \
                   which && \
    dnf clean all

# Stick to a specific version, as the installation script at get.nextflow.io may be upgraded without a notification
# NXF_VER will be considered in the installation script
ARG NEXTFLOW_VERSION=26.10.9
ENV NXF_VER="$NEXTFLOW_VERSION"
ENV NXF_HOME_ROOT="/opt/nextflow"
ENV NXF_HOME="$NXF_HOME_ROOT/$NXF_VER"
ENV JAVA_HOME="/usr/lib/jvm/jre-21"

# Always use sge setup to leverge multi-node autoscaled capabilities
ENV CP_CAP_SGE="true"

# Always use DinD's "container" mode to allow docker-based workflows
ENV CP_CAP_DIND_CONTAINER="true"

# Redefine default analysis and input location to /common, which will be shared across nodes. These values can be also changed during startup
ENV ANALYSIS_DIR="/common/analysis"
ENV INPUT_DIR="/common/input"
ENV SCRIPTS_DIR="/common/scripts"

# Install nextflow itlself into $NXF_HOME
RUN mkdir -p $NXF_HOME && \
    cd $NXF_HOME_ROOT && \
    curl -fsSL get.nextflow.io | bash && \
    mv nextflow "$NXF_HOME/nextflow"

# Nextflow run view: the nf-weblog plugin sends the events of the tasks. It is installed into $NXF_HOME/plugins
# here, and /usr/bin/nextflow names this version (NXF_PLUGINS_DEFAULT) for a run with the run view, so that the run
# neither downloads it nor asks the plugin registry for it
ARG NF_WEBLOG_PLUGIN_VERSION=1.3.0
ENV CP_NF_WEBLOG_PLUGIN="nf-weblog@$NF_WEBLOG_PLUGIN_VERSION"
RUN "$NXF_HOME/nextflow" plugin install "$CP_NF_WEBLOG_PLUGIN"

ADD default.config /etc/nextflow/default.config

ADD nextflow /usr/bin/nextflow
RUN chmod +x /usr/bin/nextflow

# Nextflow run view: nf-weblog-handler sends the task events of a run to the API. It runs with the Python of the
# platform, which a run installs at its start
ADD nf-weblog-handler /opt/nf-weblog-handler
RUN chmod +x /opt/nf-weblog-handler/nf-weblog-handler.sh

# Nextflow run view by default: /usr/bin/nextflow starts nf-weblog-handler for "nextflow run", and the handler syncs
# the task files in batches. A run parameter with the same name overrides these values, e.g.
# CP_NF_WEBLOG_HANDLER_ENABLED=0 runs Nextflow without the weblog. The page of a run opens in the Nextflow view
# only with the CP_RUN_ENGINE_TYPE=NEXTFLOW run parameter: the GUI reads the parameters of the run, not this environment
ENV CP_NF_WEBLOG_HANDLER_ENABLED="1"
ENV CP_SYNC_TO_STORAGE_BATCH_MODE="1"
