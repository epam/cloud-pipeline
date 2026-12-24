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

FROM rockylinux/rockylinux:9.8

# 1. TinyProxy (HTTP proxy)
RUN dnf install wget \
                gcc \
                bzip2 \
                procps-ng \
                make -y

RUN mkdir -p /opt/tinyproxy && \
    cd /opt/tinyproxy && \
    wget https://github.com/tinyproxy/tinyproxy/releases/download/1.11.2/tinyproxy-1.11.2.tar.gz -O tinyproxy.tgz && \
    tar -zxf tinyproxy.tgz && \
    rm -f tinyproxy.tgz && \
    cd tinyproxy* && \
    ./autogen.sh && \
    ./configure && \
    make && \
    make install

# This is a template file to format usage statistics (curl tinyproxy.stats)
# See http://tinyproxy.github.io/: "StatHost" option
ADD stats.json /opt/tinyproxy/stats.json

# 2. NGINX (TCP/UDP forward proxy and SMTP proxy)
# nginx comes from the nginx.org mainline repository, as Rocky Linux 9 has nginx 1.26 at most.
# Its "stream" and "mail" modules are built in, so there are no "nginx-mod-*" packages to install
ARG CP_NGINX_VERSION="1.31.11"
RUN printf '%s\n' '[nginx-mainline]' \
                  'name=nginx mainline repo' \
                  'baseurl=https://nginx.org/packages/mainline/centos/$releasever/$basearch/' \
                  'gpgcheck=1' \
                  'enabled=1' \
                  'gpgkey=https://nginx.org/keys/nginx_signing.key' \
                  'module_hotfixes=true' > /etc/yum.repos.d/nginx.repo && \
    dnf install -y nginx-${CP_NGINX_VERSION}

# 3. SMTP proxy setup
ENV PATH=$PATH:/opt/local/mamba/bin \
    MAMBA_ROOT_PREFIX=/opt/local/mamba

RUN dnf install -y gettext && \
    mkdir -p /opt/local/mamba && \
    cd /opt/local/mamba && \
    curl -Ls https://micro.mamba.pm/api/micromamba/linux-64/latest | tar -xvj bin/micromamba && \
    eval "$(micromamba shell hook --shell bash)" && \
    micromamba create -y -n auth-srv python=3.7 && \
    micromamba activate auth-srv && \
    pip install dnspython requests
ADD smtp-auth-srv.py /opt/smtp/smtp-auth-srv.py

# 4. Add file beat logging
RUN wget -q https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/filebeat/filebeat-6.8.3-x86_64.rpm \
    && rpm -vi filebeat-6.8.3-x86_64.rpm && rm -rf filebeat-6.8.3-x86_64.rpm
ADD filebeat/elasticsearch/filebeat-template.yml /etc/filebeat/

RUN cd /tmp \
    && wget -q https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/filebeat/filebeat-oss-7.10.0-linux-x86_64.tar.gz \
    && tar -xzf /tmp/filebeat-oss-7.10.0-linux-x86_64.tar.gz -C /opt/ \
    && rm -f /tmp/filebeat-oss-7.10.0-linux-x86_64.tar.gz \
    && mv /opt/filebeat-7.10.0-linux-x86_64 /opt/filebeat-oss
ADD filebeat/opensearch/filebeat-template.yml /opt/filebeat-oss/

RUN dnf install python3 python3-pip -y \
    && python3 -m pip install elasticsearch5 pykube
ADD network-event-scrapper /opt/network-event-scrapper

ADD init /init
RUN chmod +x /init
