# A tool the dev sandbox registers, library/centos:7, as the file's name says: CentOS 7, as the
# platform's own library/centos:7 is (deploy/docker/cp-tools/base/centos/vanilla), with the package
# repositories moved to the CentOS vault, the old mirrors being gone, and the packages launch.sh
# installs when they are missing.
#
# Every <image>-<tag>.Dockerfile in this directory is built on the master and pushed to the
# master's registry as <image>:<tag>, in the library group. A tool the platform publishes needs no
# file here: CP_SANDBOX_TOOLS_LIST names it, and install-services.sh pulls it as it is.

FROM centos:7

RUN sed -i 's/^#baseurl=/baseurl=/g' /etc/yum.repos.d/*.repo && \
    sed -i 's/^metalink=/#metalink=/g' /etc/yum.repos.d/*.repo && \
    sed -i 's/^mirrorlist=/#mirrorlist=/g' /etc/yum.repos.d/*.repo && \
    sed -i 's/mirror.centos.org/vault.centos.org/g' /etc/yum.repos.d/*.repo

RUN yum install -y acl curl fuse git tzdata unzip wget which && \
    yum clean all
