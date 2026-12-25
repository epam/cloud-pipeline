# Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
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

# The platform's own Python 3.12, as cp-edge and cp-metrics-collector install it: the pypi3 mirror the
# platform installs its packages from is built with this very distribution
ARG CP_PYTHON3_DIST_URL="https://s3.amazonaws.com/cloud-pipeline-oss-builds/tools/python/3/python3.12.tar.gz"

# procps-ng is in the centos:7 base but not in this one. Nothing here runs ps: it is kept so that the two
# processes can be looked at by hand, since their output goes to files rather than to the container's log
RUN dnf install -y procps-ng && \
    dnf clean all && \
    curl -sSfL "$CP_PYTHON3_DIST_URL" -o /tmp/python3.tgz && \
    tar -xzf /tmp/python3.tgz -C /usr/local/ && \
    rm -f /tmp/python3.tgz && \
    ln -sf /usr/local/python3.12/bin/python3.12 /usr/local/bin/python3 && \
    ln -sf /usr/local/python3.12/bin/pip3.12 /usr/local/bin/pip3

ADD requirements.txt /requirements.txt

RUN pip3 install --no-cache-dir -r /requirements.txt

RUN mkdir /elector

ADD election.py /elector/election.py
ADD endpoint.py /elector/endpoint.py
ADD init /elector/init

RUN chmod +x /elector/init

EXPOSE 4040

CMD ["/elector/init"]
