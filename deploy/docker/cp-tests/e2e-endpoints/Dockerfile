# Copyright 2017-2019 EPAM Systems, Inc. (https://www.epam.com/)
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

ARG BASE_IMAGE=rockylinux/rockylinux:9.8
FROM ${BASE_IMAGE}

# CP_CA_CERT_URL (optional): the URL of the platform's CA certificate, e.g. https://<platform>/pipeline/ca.pem, if
# the platform's TLS certificate is not signed by a public CA. It is trusted in the image
ARG CP_CA_CERT_URL=""
RUN if [ "$CP_CA_CERT_URL" ]; then \
        curl -sfk "$CP_CA_CERT_URL" > /etc/pki/ca-trust/source/anchors/cp-ca.pem && \
        update-ca-trust extract; \
    fi && \
    ln -s /etc/ssl/certs/ca-bundle.crt /etc/cp-certs.pem
ENV REQUESTS_CA_BUNDLE=/etc/cp-certs.pem

# EPEL: the tests install stress from it.
# Rocky Linux 9 has curl-minimal and coreutils-single: --allowerasing replaces them with the full packages
RUN yum install -y epel-release && \
    yum install -y --allowerasing \
                   curl \
                   wget \
                   bzip2 \
                   gcc \
                   zlib-devel \
                   bzip2-devel \
                   xz-devel \
                   make \
                   ncurses-devel \
                   unzip \
                   git \
                   python3 \
                   fuse \
                   tzdata \
                   acl \
                   openssh-server \
                   yum-utils \
                   procps-ng \
                   findutils && \
    yum install -y --allowerasing coreutils && \
    yum clean all

# nginx comes from the nginx.org mainline repository, as Rocky Linux 9 has nginx 1.26 at most.
# Its sample "default.conf" server would listen on port 80 next to the endpoint's server, so it is removed
ARG CP_NGINX_VERSION="1.31.11"
RUN printf '%s\n' '[nginx-mainline]' \
                  'name=nginx mainline repo' \
                  'baseurl=https://nginx.org/packages/mainline/centos/$releasever/$basearch/' \
                  'gpgcheck=1' \
                  'enabled=1' \
                  'gpgkey=https://nginx.org/keys/nginx_signing.key' \
                  'module_hotfixes=true' > /etc/yum.repos.d/nginx.repo && \
    yum install -y nginx-${CP_NGINX_VERSION} && \
    yum clean all && \
    rm -f /etc/nginx/conf.d/default.conf

RUN mkdir /hosted
COPY index.html /hosted/
COPY jwt-decode.js /hosted/
RUN chmod -R 777 /hosted

ADD	nginx.conf /etc/nginx/nginx.conf

ADD	start.sh /start.sh
RUN chmod 777 /start.sh
