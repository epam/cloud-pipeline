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

# Building 'maintenance' page
FROM node:26-alpine AS maintenance

ENV CP_MAINTENANCE_PUBLIC_URL="/maintenance"

WORKDIR /etc/maintenance

COPY ./maintenance/ui/package*.json ./

RUN npm ci

COPY ./maintenance/ui .

RUN npm run build

FROM rockylinux/rockylinux:9.8

ENV PATH $PATH:/usr/local/openresty/bin:/usr/local/openresty/nginx/sbin:/etc/ssh-proxy/node/bin/

# This shall be set during deployment
ENV JWT_PUB_KEY /etc/nginx/jwt-public-key.pem

# Install common
# nmap-ncat provides "nc" on Rocky Linux 9, gettext the "envsubst" that init calls,
# openssh-clients the "ssh" that wetty runs through sshpass, libxcrypt-compat the libcrypt.so.1
# that the "crypt" module of the Python 3.12 below links, libatomic the libatomic.so.1 that the node.js 26 binary links
RUN dnf install -y unzip \
                   git \
                   wget \
                   epel-release \
                   zlib-devel \
                   cronie \
                   sshpass \
                   perl \
                   nmap-ncat \
                   gcc \
                   make \
                   bzip2 \
                   bzip2-devel \
                   xz \
                   xz-devel \
                   ncurses-devel \
                   procps-ng \
                   patch \
                   gettext \
                   openssh-clients \
                   libxcrypt-compat \
                   libatomic && \
    dnf group install -y "Development Tools" && \
    dnf clean all

# Python 3.12 runs sync-routes.py and maintenance.py: the platform's Python 3.12 distribution (python3.12.tar.gz of the
# public Cloud Pipeline bucket, self-contained CPython 3.12). /usr/bin/python3 stays the system one, for dnf.
# requests and urllib3 are the versions of pipe-common, pykube-ng provides the "pykube" module of pykube 0.15
ARG CP_PYTHON3_DIST_URL="https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/python/3/python3.12.tar.gz"
RUN wget -q $CP_PYTHON3_DIST_URL -O python3.tgz && \
    tar -xzf python3.tgz -C /usr/local/ && \
    rm -f python3.tgz && \
    ln -sf /usr/local/python3.12/bin/python3.12 /usr/local/bin/python3 && \
    ln -sf /usr/local/python3.12/bin/pip3.12 /usr/local/bin/pip3 && \
    pip3 install --no-cache-dir rsa==4.9.1 \
                                pykube-ng==23.6.0 \
                                requests==2.34.2 \
                                urllib3==2.8.0

# Openresty + http_connect module
RUN dnf install -y  pcre-devel \
                    openssl-devel \
                    perl-Digest-MD5

# The module's core patch shall match the nginx version bundled into OpenResty: 103100 covers
# nginx 1.31.0 ~ 1.31.9. Unlike nginx's own tunnel module, it keeps accepting HTTP/1.0 CONNECT
# and replies "200 Connection Established", which the "pipe" CLI relies on (see issue #4991)
ARG CP_PROXY_CONNECT_MODULE_COMMIT="086976efcbf5216113bd8ef1029e10711cb99d27"
ARG CP_PROXY_CONNECT_MODULE_PATCH="proxy_connect_rewrite_103100.patch"
RUN cd /tmp && \
    git clone https://github.com/sidoruka/ngx_http_proxy_connect_module.git && \
    cd ngx_http_proxy_connect_module && \
    git checkout ${CP_PROXY_CONNECT_MODULE_COMMIT}

# OpenResty X.Y.Z.N bundles nginx X.Y.Z
ARG CP_OPENRESTY_VERSION="1.31.9.1"
RUN     cd /tmp && \
        wget -q https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/nginx/openresty-${CP_OPENRESTY_VERSION}.tar.gz && \
        tar -zxf openresty-${CP_OPENRESTY_VERSION}.tar.gz && \
        rm -f openresty-${CP_OPENRESTY_VERSION}.tar.gz && \
        cd openresty-${CP_OPENRESTY_VERSION} && \
        ./configure --with-stream_ssl_preread_module --with-http_sub_module --add-module=/tmp/ngx_http_proxy_connect_module -j$(nproc) && \
        (cd build/nginx-${CP_OPENRESTY_VERSION%.*}/ && git apply /tmp/ngx_http_proxy_connect_module/patch/${CP_PROXY_CONNECT_MODULE_PATCH}) && \
        make -j$(nproc) && \
        make install && \
        cd /tmp && \
        rm -rf openresty-${CP_OPENRESTY_VERSION} ngx_http_proxy_connect_module

# Install LUA JWT
# FIXME: fork the distribution
RUN opm get cdbattags/lua-resty-jwt=0.2.0
# Install LUA HTTP Client
RUN opm get pintsized/lua-resty-http=0.12
# Install URL parsing library
RUN opm get 3scale/lua-resty-url=0.3.3

# Configure cron and sync routes script
ADD	crontab.sh /etc/sync-routes/crontab.sh
ADD sync-routes.sh /etc/sync-routes/sync-routes.sh
ADD	sync-routes.py /etc/sync-routes/sync-routes.py
RUN touch /var/log/sync-routes.log && \
    touch /var/log/wetty.log

# Configure nginx
## Main config file
ADD	nginx.conf /etc/nginx/nginx.conf
ADD endpoints-config /etc/nginx/endpoints-config
ADD static /etc/nginx/static
ADD mime.types /etc/nginx/mime.types

## Logs dir
RUN mkdir -p /etc/nginx/logs/

## Routes direcotory
RUN	mkdir -p /etc/nginx/sites-enabled/

## Cookie validation
ADD validate_cookie.lua /etc/nginx/validate_cookie.lua
ADD validate_cookie_ssh.lua /etc/nginx/validate_cookie_ssh.lua
ADD validate_cookie_dav.lua /etc/nginx/validate_cookie_dav.lua
ADD validate_cookie_fsbrowser.lua /etc/nginx/validate_cookie_fsbrowser.lua
ADD create_cookie_dav.lua /etc/nginx/create_cookie_dav.lua
COPY maintenance*.lua /etc/nginx/

## DAV auth page
ADD dav-auth /etc/nginx/dav/webdav/auth-sso

# Install SSH proxy
## Install node.js: the official linux-x64 build, unpacked to /etc/ssh-proxy/node (on the PATH above).
## CP_NODEJS_DIST_SHA256 is the checksum of that file in https://nodejs.org/dist/v26.14.0/SHASUMS256.txt,
## so a mirror (or a CP_NODEJS_DIST_URL pointing to nodejs.org) serves the same file
ARG CP_NODEJS_DIST_URL="https://cloud-pipeline-oss-builds.s3.amazonaws.com/tools/nodejs/node-v26.14.0-linux-x64.tar.xz"
ARG CP_NODEJS_DIST_SHA256="9d71dc178e15eb59247e7acfc863b1ad501d0c8feffbec81ff775d43cfb0e8f1"
RUN mkdir -p /etc/ssh-proxy/node && \
    cd /etc/ssh-proxy/ && \
    wget -q "$CP_NODEJS_DIST_URL" -O node.tar.xz && \
    echo "$CP_NODEJS_DIST_SHA256  node.tar.xz" | sha256sum -c - && \
    tar xfJ node.tar.xz -C /etc/ssh-proxy/node --strip-components=1 && \
    rm -f node.tar.xz && \
    node --version

## Install wetty
ADD wetty /etc/ssh-proxy/wetty
RUN cd /etc/ssh-proxy/wetty && \
    npm install && \
    npm run build && \
    cd /

## Install maintenance page
COPY --from=maintenance /etc/maintenance/build /etc/nginx/maintenance

# Configure maintenance cron and refresh script
COPY maintenance/scripts/* /etc/maintenance/
RUN touch /var/log/maintenance.log

## Disable tls checks for wetty -> API
ENV NODE_TLS_REJECT_UNAUTHORIZED=0

ADD init /init
RUN chmod +x /init

ADD liveness.sh /liveness.sh
RUN chmod +x /liveness.sh

ADD ingress-config /etc/nginx/ingress

RUN wget -q https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/filebeat/filebeat-6.8.3-x86_64.rpm \
    && rpm -vi filebeat-6.8.3-x86_64.rpm && rm -rf filebeat-6.8.3-x86_64.rpm

COPY filebeat-config/elasticsearch/* /etc/filebeat/
RUN chmod go-w /etc/filebeat/*

RUN cd /tmp \
    && wget -q https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/filebeat/filebeat-oss-7.10.0-linux-x86_64.tar.gz \
    && tar -xzf /tmp/filebeat-oss-7.10.0-linux-x86_64.tar.gz -C /opt/ \
    && rm -f /tmp/filebeat-oss-7.10.0-linux-x86_64.tar.gz \
    && mv /opt/filebeat-7.10.0-linux-x86_64 /opt/filebeat-oss

COPY filebeat-config/opensearch/* /opt/filebeat-oss/

# Install SQUID

RUN dnf install -y squid
COPY squid.conf.tmpl /etc/squid/squid.conf.tmpl