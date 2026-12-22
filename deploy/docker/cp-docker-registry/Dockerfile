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

# The registry stays on docker/distribution 2.7.1: its static binary, default config and entrypoint are taken
# as is from the upstream image, while the OS (and nginx) move to a supported Alpine release
ARG CP_REGISTRY_IMAGE="registry:2.7.1"
FROM ${CP_REGISTRY_IMAGE} AS registry

FROM alpine:3.25.1

RUN apk add --no-cache ca-certificates
COPY --from=registry /bin/registry /bin/registry
COPY --from=registry /etc/docker/registry/config.yml /etc/docker/registry/config.yml
COPY --from=registry /entrypoint.sh /entrypoint.sh
VOLUME ["/var/lib/registry"]
EXPOSE 5000

ADD update_config.sh /update_config.sh
RUN chmod +x /update_config.sh

# nginx comes from the nginx.org mainline repository, the "@nginx" tag keeps Alpine's own nginx package out.
# nginx_signing.rsa.pub is the key of https://nginx.org/keys/nginx_signing.rsa.pub, its modulus checked
# against the one https://nginx.org/en/linux_packages.html#Alpine gives
ARG CP_NGINX_VERSION="1.31.11-r1"
ADD nginx_signing.rsa.pub /etc/apk/keys/nginx_signing.rsa.pub
RUN echo "@nginx https://nginx.org/packages/mainline/alpine/v3.25/main" >> /etc/apk/repositories && \
    apk add --no-cache nginx@nginx=${CP_NGINX_VERSION} \
                       gettext && \
    mkdir -p /run/nginx
ADD update_nginx_config.sh /update_nginx_config.sh
RUN chmod +x /update_nginx_config.sh

# A repair of the broken tags requires bash, curl and jq, while openssl signs the storage requests
# of a fallback removal of the tag files, see repair-dangling-tags.sh; sha256sum, base64, od, flock,
# crond and crontab are provided by a busybox
RUN apk add --no-cache bash \
                       curl \
                       jq \
                       openssl
ADD repair-dangling-tags.sh /repair-dangling-tags.sh
ADD setup_cron.sh /setup_cron.sh
RUN chmod +x /repair-dangling-tags.sh /setup_cron.sh

ENTRYPOINT ["/bin/sh", "-c"]
CMD ["/update_nginx_config.sh; /update_config.sh; /setup_cron.sh; /entrypoint.sh /etc/docker/registry/config.yml"]