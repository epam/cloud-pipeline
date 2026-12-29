# Copyright 2017-2023 EPAM Systems, Inc. (https://www.epam.com/)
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


FROM elasticsearch:6.8.3

RUN sed -i 's/^#baseurl=/baseurl=/g' /etc/yum.repos.d/*.repo && \
    sed -i 's/^metalink=/#metalink=/g' /etc/yum.repos.d/*.repo && \
    sed -i 's/^mirrorlist=/#mirrorlist=/g' /etc/yum.repos.d/*.repo && \
    sed -i 's/mirror.centos.org/vault.centos.org/g' /etc/yum.repos.d/*.repo


RUN ES_JAVA_OPTS=""; echo "y" | bin/elasticsearch-plugin install repository-s3
RUN ES_JAVA_OPTS=""; echo "y" | bin/elasticsearch-plugin install repository-azure
RUN ES_JAVA_OPTS=""; echo "y" | bin/elasticsearch-plugin install repository-gcs

RUN wget https://packages.elastic.co/curator/5/centos/7/Packages/elasticsearch-curator-5.8.1-1.x86_64.rpm && \
    rpm -vi elasticsearch-curator-5.8.1-1.x86_64.rpm && \
    rm elasticsearch-curator-5.8.1-1.x86_64.rpm && mkdir /root/.curator
RUN yum install cronie gettext -q -y

COPY curator.yml /root/.curator/
COPY curator-actions-template.yml /root/.curator/

COPY get-aws-profile.sh /usr/local/bin/
RUN chmod +x /usr/local/bin/get-aws-profile.sh

RUN wget -q "https://cloud-pipeline-oss-builds.s3.amazonaws.com/tools/jq/jq-1.6/jq-linux64" -O /usr/bin/jq && \
    chmod +x /usr/bin/jq

COPY pipelines /etc/search-elk/pipelines
COPY templates /etc/search-elk/templates
COPY policies /etc/search-elk/policies

COPY elk-config.sh /
COPY init.sh /
RUN chmod +x /init.sh
