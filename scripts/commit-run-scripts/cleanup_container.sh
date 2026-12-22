#!/bin/bash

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

function check_installed {
      local _COMMAND_TO_CHECK=$1
      command -v "$_COMMAND_TO_CHECK" >/dev/null 2>&1
      return $?
}

CLEANUP_USER=$1
ADDITIONAL_ENVS_TO_CLEAN_UP=$2

IFS="@" read -r -a owner_info <<< "$OWNER"

find /root -type l -delete
find /home/${owner_info[0]} -type l -delete

if [[ "$CLEANUP_USER" = true || "$CLEANUP_USER" = TRUE ]]; then
    if check_installed "userdel"; then
        userdel -r -f ${owner_info[0]}
    elif check_installed "deluser"; then
        deluser --remove-home ${owner_info[0]}
    fi
fi

rm -rf /root/.ssh/
# The SSH keys launch.sh authorizes out of the home folders, e.g. the VS Code extension key of the run owner
rm -rf /var/run/cp_auth_keys
rm -rf /code-repository
rm -rf /common
rm -rf /cloud-data
rm -rf /root/.pipe/

# SGE installed at the run startup (see sge_setup_master) keeps the config of the committed run's cluster,
# e.g. its master host name. The stdout of this script is the list of envs to unset, so the output is dropped.
# The same value checks as launch.sh does for CP_CAP_SGE, and the SGE setup for CP_CAP_SGE_PREINSTALLED
if [[ "${CP_CAP_SGE,,}" == "true" || "${CP_CAP_SGE,,}" == "yes" ]]; then
    # The same distribution check as the SGE setup does, where both yum and apt-get are found it is redhat
    if check_installed "yum"; then
        if [[ "$CP_CAP_SGE_PREINSTALLED" != "true" ]]; then
            yum remove -y -q gridengine-* > /dev/null 2>&1
            rm -rf /opt/sge/*
        fi
        rm -rf /opt/sge/default
        rm -rf /etc/rc.d/init.d/*.CLOUD_PIPELINE
    elif check_installed "apt-get"; then
        # The cell and the spools are made by the setup, the spool roots belong to the packages
        rm -rf /var/lib/gridengine/default /var/spool/gridengine/spooldb /var/spool/gridengine/execd/*
        if [[ "$CP_CAP_SGE_PREINSTALLED" != "true" ]]; then
            apt-get remove gridengine-client gridengine-common gridengine-master gridengine-exec --purge -y > /dev/null 2>&1
            rm -rf /var/lib/gridengine /var/spool/gridengine
        fi
    fi
    # The links the SGE setup adds into /bin for its binaries. Not by find, as a minimal image may have none
    for _sge_link in /bin/*; do
        if [[ -L "$_sge_link" && "$(readlink "$_sge_link")" == /opt/sge/* ]]; then
            rm -f "$_sge_link"
        fi
    done
fi

PARAM_TYPE_SUFFIX="_PARAM_TYPE"
ENV_TO_CLEAN_COUNT=$(env | grep ${PARAM_TYPE_SUFFIX} | wc -l)

ENVS_TO_UNSET=""

if [[ $ENV_TO_CLEAN_COUNT -ne 0 ]]; then
    while IFS= read -r line
    do
        PARAM_TYPE_NAME=$(awk -F "=" '{print $1}' <<< $line)
        PARAM_NAME=${PARAM_TYPE_NAME%$PARAM_TYPE_SUFFIX}
        ENVS_TO_UNSET="$ENVS_TO_UNSET $PARAM_TYPE_NAME= $PARAM_NAME= "
    done <<< "$(env | grep ${PARAM_TYPE_SUFFIX})"
fi

if [[ ! -z $ADDITIONAL_ENVS_TO_CLEAN_UP && $ADDITIONAL_ENVS_TO_CLEAN_UP != "NONE" ]] ; then
  IFS=","
  for env_value in $ADDITIONAL_ENVS_TO_CLEAN_UP; do
    ENVS_TO_UNSET="$ENVS_TO_UNSET $env_value= "
  done
fi

echo $ENVS_TO_UNSET
