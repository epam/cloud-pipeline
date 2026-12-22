ARG BASE_IMAGE=rockylinux/rockylinux:9.8
FROM ${BASE_IMAGE}

# Rocky Linux 9 has curl-minimal: --allowerasing replaces it with the full curl
RUN dnf install -y --allowerasing \
                   wget \
                   git \
                   curl && \
    dnf clean all

# nginx comes from the nginx.org mainline repository, as Rocky Linux 9 has nginx 1.26 at most.
# Its sample "default.conf" server would listen on port 80 next to the mirror's server, so it is removed
ARG CP_NGINX_VERSION="1.31.11"
RUN printf '%s\n' '[nginx-mainline]' \
                  'name=nginx mainline repo' \
                  'baseurl=https://nginx.org/packages/mainline/centos/$releasever/$basearch/' \
                  'gpgcheck=1' \
                  'enabled=1' \
                  'gpgkey=https://nginx.org/keys/nginx_signing.key' \
                  'module_hotfixes=true' > /etc/yum.repos.d/nginx.repo && \
    dnf install -y nginx-${CP_NGINX_VERSION} && \
    dnf clean all && \
    rm -f /etc/nginx/conf.d/default.conf
ADD nginx.conf /etc/nginx/nginx.conf
ADD init /init
RUN chmod +x /init
