#!/bin/bash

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

######################################################
# COMMON FUNCTIONS
######################################################
function log {
      echo "=> [$(date)] $1"
}

function split_parameter_value {
      local _delimiters_list=(',' ' ' ';')
      unset SPLITTED_PARAM_DELIMITER
      declare -g SPLITTED_PARAM_DELIMITER
      for _item in "${_delimiters_list[@]}"
      do
            if [[ $1 == *$_item* ]];
            then
                  SPLITTED_PARAM_DELIMITER=$_item
                  break
            fi
      done

      unset SPLITTED_PARAM_VALUES
      declare -ga SPLITTED_PARAM_VALUES
      OIFS="$IFS"
      IFS=$SPLITTED_PARAM_DELIMITER
      read -a SPLITTED_PARAM_VALUES <<< "$1"
      IFS="$OIFS"
}


function get_local_path {
      local _LOCAL_PREFIX=$1
      local _REMOTE_URL=$2
      local _RELATIVE_PATH=$(echo $_REMOTE_URL | grep / | cut -d/ -f4-)
      local _ABSOLUTE_PATH=${_LOCAL_PREFIX%%/}/${_RELATIVE_PATH%%/}
      local _ABSOLUTE_PATH=${_ABSOLUTE_PATH%%/}
      echo $_ABSOLUTE_PATH
}

function clone_repository {
      local _REPOSITORY_URL=$1
      local _REPOSITORY_LOCAL_PATH=$2
      local _RETRIES_COUNT=$3
      local _RETRIES_TIMEOUT=$4
      local _CLONE_RESULT=0

      for _RETRY_ITERATION in $(seq 1 "$_RETRIES_COUNT");
      do
            git  -c http.sslVerify=false  clone "$_REPOSITORY_URL" "$_REPOSITORY_LOCAL_PATH" -q
            _CLONE_RESULT=$?

            if [ $_CLONE_RESULT -ne 0 ]; 
            then
                  echo "[WARNING] Try #${_RETRY_ITERATION}. Failed to clone ${_REPOSITORY_URL} to ${_REPOSITORY_LOCAL_PATH}"
                  sleep "$_RETRIES_TIMEOUT"
            else
                  break
            fi
      done

      return "$_CLONE_RESULT"
}

function download_file {
    local _FILE_URL=$1
    echo "Downloading ${_FILE_URL}"
    wget -q --no-check-certificate ${_FILE_URL} 2>/dev/null || curl -s -k -O ${_FILE_URL}
    _DOWNLOAD_RESULT=$?
    return "$_DOWNLOAD_RESULT"
}


function install_pip_package {
    local _DIST_NAME=$1

    ######################################################
    echo "Installing ${_DIST_NAME}"
    echo "-"
    ######################################################
    download_file ${DISTRIBUTION_URL}${_DIST_NAME}.tar.gz
     if [ "$_DOWNLOAD_RESULT" -ne 0 ];
        then
            echo "[ERROR] ${_DIST_NAME} download failed. Exiting"
            exit_init "$_DOWNLOAD_RESULT"
        fi
    $CP_PYTHON_PATH -m pip install $CP_PIP_EXTRA_ARGS ${_DIST_NAME}.tar.gz -q -I
    _INSTALL_RESULT=$?
    rm -f ${_DIST_NAME}.tar.gz
    if [ "$_INSTALL_RESULT" -ne 0 ];
    then
        echo "[ERROR] Failed to install ${_DIST_NAME}. Exiting"
        exit_init "$_INSTALL_RESULT"
    fi


}

function mount_nfs_if_required {
    local _CLUSTER_ID=$1
    _SETUP_RESULT=0
     if [ ! "$CP_CAP_NFS" = "true" ];
     then
            echo "Wait for NFS Server setup"
            cluster_wait_for_nfs "$_CLUSTER_ID" "$SHARED_FOLDER"
            _SETUP_RESULT=$?
            if [ "$_SETUP_RESULT" -ne 0 ];
            then
                echo "[ERROR] Mounting NFS failed. Exiting"
                exit_init "$_SETUP_RESULT"
            fi
     fi

}

function setup_nfs_if_required {

    ######################################################
    echo "Checking if it is a NFS server"
    echo "-"
    ######################################################
    _SETUP_RESULT=0
    if [ "$CP_CAP_NFS" = "true" ];
    then
          echo "Setup NFS Server"
          cluster_setup_shared_fs "$SHARED_FOLDER" "$PUBLISH_SHARED_FOLDER"
          _SETUP_RESULT=$?
          if [ "$_SETUP_RESULT" -ne 0 ];
          then
                echo "[ERROR] NFS mount failed. Exiting"
                exit_init "$_SETUP_RESULT"
          fi
          echo "------"
    fi

}

function check_cp_cap {
      _CAP="$1"
      if [ -z "$_CAP" ]; then
            return 1
      fi

      _CAP_VALUE=${!_CAP}
      if [ -z "$_CAP_VALUE" ]; then
            return 1
      fi

      if [ ${_CAP_VALUE,,} == 'true' ] || [ ${_CAP_VALUE,,} == 'yes' ]; then
            return 0
      else
            return 1
      fi
}

function cp_cap_publish {
      if [ -z "$cluster_role" ]; then
            return 0
      fi

      mkdir -p "$CP_CAP_SCRIPTS_DIR"
      _MASTER_CAP_INIT_PATH="$CP_CAP_SCRIPTS_DIR/master"
      _WORKER_CAP_INIT_PATH="$CP_CAP_SCRIPTS_DIR/worker"

      # We force DIND capability if the CP_CAP_KUBE is specified
      if check_cp_cap "CP_CAP_DIND_CONTAINER" || check_cp_cap "CP_CAP_KUBE"
      then
            echo "set -e" >> $_MASTER_CAP_INIT_PATH
            echo "set -e" >> $_WORKER_CAP_INIT_PATH

            _DIND_CONTAINER_INIT="dind_setup && docker_setup_credentials"
            echo "Requested DinD CONTAINER mode capability, setting init scripts:"
            echo "--> Master/Worker: $_DIND_CONTAINER_INIT"

            sed -i "/$_DIND_CONTAINER_INIT/d" $_MASTER_CAP_INIT_PATH
            echo "$_DIND_CONTAINER_INIT" >> $_MASTER_CAP_INIT_PATH

            sed -i "/$_DIND_CONTAINER_INIT/d" $_WORKER_CAP_INIT_PATH
            echo "$_DIND_CONTAINER_INIT" >> $_WORKER_CAP_INIT_PATH
      fi

      if check_cp_cap "CP_CAP_SGE"
      then
            echo "set -e" >> $_MASTER_CAP_INIT_PATH
            echo "set -e" >> $_WORKER_CAP_INIT_PATH

            _SGE_MASTER_INIT="sge_setup_master"
            _SGE_WORKER_INIT="sge_setup_worker"
            echo "Requested SGE capability, setting init scripts:"
            echo "--> Master: $_SGE_MASTER_INIT"
            echo "--> Worker: $_SGE_WORKER_INIT"

            sed -i "/$_SGE_MASTER_INIT/d" $_MASTER_CAP_INIT_PATH
            echo "$_SGE_MASTER_INIT" >> $_MASTER_CAP_INIT_PATH
            
            sed -i "/$_SGE_WORKER_INIT/d" $_WORKER_CAP_INIT_PATH
            echo "$_SGE_WORKER_INIT" >> $_WORKER_CAP_INIT_PATH
      fi

      if check_cp_cap "CP_CAP_SLURM"
      then
            echo "set -e" >> $_MASTER_CAP_INIT_PATH
            echo "set -e" >> $_WORKER_CAP_INIT_PATH

            _SLURM_MASTER_INIT="slurm_setup_master"
            _SLURM_WORKER_INIT="slurm_setup_worker"
            echo "Requested SLURM capability, setting init scripts:"
            echo "--> Master: $_SLURM_MASTER_INIT"
            echo "--> Worker: $_SLURM_WORKER_INIT"

            sed -i "/$_SLURM_MASTER_INIT/d" $_MASTER_CAP_INIT_PATH
            echo "$_SLURM_MASTER_INIT" >> $_MASTER_CAP_INIT_PATH

            sed -i "/$_SLURM_WORKER_INIT/d" $_WORKER_CAP_INIT_PATH
            echo "$_SLURM_WORKER_INIT" >> $_WORKER_CAP_INIT_PATH
      fi

      if check_cp_cap "CP_CAP_SPARK"
      then
            echo "set -e" >> $_MASTER_CAP_INIT_PATH
            echo "set -e" >> $_WORKER_CAP_INIT_PATH

            _SPARK_MASTER_INIT="spark_setup_master"
            _SPARK_WORKER_INIT="spark_setup_worker"
            echo "Requested Spark capability, setting init scripts:"
            echo "--> Master: $_SPARK_MASTER_INIT"
            echo "--> Worker: $_SPARK_WORKER_INIT"

            sed -i "/$_SPARK_MASTER_INIT/d" $_MASTER_CAP_INIT_PATH
            echo "$_SPARK_MASTER_INIT" >> $_MASTER_CAP_INIT_PATH
            
            sed -i "/$_SPARK_WORKER_INIT/d" $_WORKER_CAP_INIT_PATH
            echo "$_SPARK_WORKER_INIT" >> $_WORKER_CAP_INIT_PATH
      fi

      if check_cp_cap "CP_CAP_KUBE"
      then
            echo "set -e" >> $_MASTER_CAP_INIT_PATH
            echo "set -e" >> $_WORKER_CAP_INIT_PATH

            _KUBE_MASTER_INIT="kube_setup_master"
            _KUBE_WORKER_INIT="kube_setup_worker"
            echo "Requested Kubernetes capability, setting init scripts:"
            echo "--> Master: $_KUBE_MASTER_INIT"
            echo "--> Worker: $_KUBE_WORKER_INIT"

            sed -i "/$_KUBE_MASTER_INIT/d" $_MASTER_CAP_INIT_PATH
            echo "$_KUBE_MASTER_INIT" >> $_MASTER_CAP_INIT_PATH
            
            sed -i "/$_KUBE_WORKER_INIT/d" $_WORKER_CAP_INIT_PATH
            echo "$_KUBE_WORKER_INIT" >> $_WORKER_CAP_INIT_PATH
      fi
}

function cp_cap_init {
      if [ -z "$cluster_role" ]; then
            return 0
      fi

      _CAP_INIT_SCRIPT="$CP_CAP_SCRIPTS_DIR/$cluster_role"
      if [ -f "$_CAP_INIT_SCRIPT" ]
      then
            echo "--> Executing $_CAP_INIT_SCRIPT"
            chmod +x "$_CAP_INIT_SCRIPT"

            # Run as a job and await - hack to workaround accident job stopdue to PID1 issue
            eval "$_CAP_INIT_SCRIPT &"
            _CAP_INIT_PID=$!
            wait $_CAP_INIT_PID

            _CAP_INIT_SCRIPT_RESULT=$?
            if [ $_CAP_INIT_SCRIPT_RESULT -ne 0 ];
            then
                  echo "[ERROR] $_CAP_INIT_SCRIPT failed with $_CAP_INIT_SCRIPT_RESULT. Exiting"
                  exit_init "$_CAP_INIT_SCRIPT_RESULT"
            else
                  # Reload env vars, in case they were updated within cap init scripts
                  source "$CP_ENV_FILE_TO_SOURCE"
                  echo "--> Done $_CAP_INIT_SCRIPT"
            fi
      fi
}

# Verifies that a command is installed (binary exists and is exposed to $PATH)
function check_installed {
      local _COMMAND_TO_CHECK=$1
      command -v "$_COMMAND_TO_CHECK" >/dev/null 2>&1
      return $?
}

# Verifies that a package is installed into the package manager's db (might not be an executable and exposed to $PATH)
function check_package_installed {
      local _PACKAGE_TO_CHECK="$1"

      if [ "${CP_IGNORE_INSTALLED_PACKAGES,,}" == 'true' ] || [ "${CP_IGNORE_INSTALLED_PACKAGES,,}" == 'yes' ]; then
            return 1
      fi

      if check_installed "dpkg"; then
            dpkg -s "$_PACKAGE_TO_CHECK" &> /dev/null
            return $?
      elif check_installed "rpm"; then
            rpm -q "$_PACKAGE_TO_CHECK"  &> /dev/null
            return $?
      else
            # For the "unknown" managers - report that a package is not installed
            return 1
      fi
}

function check_python_module_installed {
      local _MODULE_TO_CHECK=$1
      $CP_PYTHON_PATH -m $_MODULE_TO_CHECK >/dev/null 2>&1
      return $?
}

# Whether pipe-common (the "pipeline" package) shall be installed into the platform's Python (CP_PYTHON_PATH).
# CP_PIPE_COMMON_ENABLED other than "true" skips the install only where that Python has the package already. The
# distribution has none, so that is only the case where the run kept the image's Python 3.12 (CP_PYTHON3_KEEP_PREINSTALLED,
# or a failed download) and it has the package. An image that has pipe-common for another Python only (e.g. Python 2,
# before 0.16) gets it installed all the same, as every platform script of the run needs it.
# The check runs isolated (-I), so a "pipeline" folder in the current folder or in PYTHONPATH is not taken for it.
function check_pipe_common_install_needed {
      if [ "$CP_PIPE_COMMON_ENABLED" == "true" ]; then
            return 0
      fi
      if "$CP_PYTHON_PATH" -I -c "import pipeline" >/dev/null 2>&1; then
            return 1
      fi
      echo "[WARN] CP_PIPE_COMMON_ENABLED is set to '$CP_PIPE_COMMON_ENABLED', but $CP_PYTHON_PATH has no 'pipeline' package: pipe-common will be installed"
      return 0
}

# Time limits of the apt-get, yum and apk calls: a call that hangs fails, and its caller's retries take over.
# E.g. "apt-get update" can stall for good after a delayed retry (Launchpad bug 2003851, seen with the apt of Ubuntu
# 22.04, 24.04 and Debian 12; apt 3.0.3 fixes one cause only).
# - CP_PKG_MANAGER_UPDATE_TIMEOUT_SEC: a refresh of the package lists, 600 by default, tried once more on a timeout
# - CP_PKG_MANAGER_INSTALL_TIMEOUT_SEC: an install or an upgrade, 3600 by default
# 0 means no limit. At the limit the call gets TERM, and KILL 60 s later where timeout takes -k. GNU timeout signals
# the whole process group (e.g. the apt download methods; dpkg runs in its own session), busybox the command only.

# Whether "timeout SECS COMMAND" works (GNU coreutils, busybox 1.30+; older busybox takes "-t SECS"), and with -k
# (not in busybox 1.30). Checked once
function check_pkg_manager_timeout_supported {
      if [ -z "$_CP_PKG_MANAGER_TIMEOUT_SUPPORTED" ]; then
            _CP_PKG_MANAGER_TIMEOUT_SUPPORTED=false
            _CP_PKG_MANAGER_TIMEOUT_KILL_ARGS=
            if check_installed "timeout"; then
                  if timeout -k 1 10 true >/dev/null 2>&1; then
                        _CP_PKG_MANAGER_TIMEOUT_SUPPORTED=true
                        _CP_PKG_MANAGER_TIMEOUT_KILL_ARGS="-k 60"
                  elif timeout 10 true >/dev/null 2>&1; then
                        _CP_PKG_MANAGER_TIMEOUT_SUPPORTED=true
                  fi
            fi
            if [ "$_CP_PKG_MANAGER_TIMEOUT_SUPPORTED" != "true" ]; then
                  echo "[WARN] No usable timeout command, the package manager calls run with no time limit" >&2
            fi
      fi
      [ "$_CP_PKG_MANAGER_TIMEOUT_SUPPORTED" == "true" ]
}

# Runs the command (the arguments after the first) with a limit of $1 seconds. Sets CP_PKG_MANAGER_TIMED_OUT
function run_pkg_manager_with_timeout {
      local _timeout_sec="$1"
      shift
      CP_PKG_MANAGER_TIMED_OUT=false
      if ! [[ "$_timeout_sec" =~ ^[0-9]+$ ]]; then
            echo "[WARN] The time limit '$_timeout_sec' is not a number of seconds, '$*' runs with no limit" >&2
            "$@"
            return $?
      fi
      if [ "$_timeout_sec" -eq 0 ] || ! check_pkg_manager_timeout_supported; then
            "$@"
            return $?
      fi
      local _start_sec=$SECONDS
      timeout $_CP_PKG_MANAGER_TIMEOUT_KILL_ARGS "$_timeout_sec" "$@"
      local _result=$?
      # GNU timeout exits with 124, busybox with the status of the stopped command
      if [ "$_result" -eq 124 ] || { [ "$_result" -ne 0 ] && [ $((SECONDS - _start_sec)) -ge "$_timeout_sec" ]; }; then
            CP_PKG_MANAGER_TIMED_OUT=true
            echo "[WARN] '$*' did not finish in $_timeout_sec seconds and was stopped" >&2
      fi
      return $_result
}

# Refreshes the package lists (the arguments are the command). Tried once more on a timeout: the apt stall depends on
# when the downloads fail, so the next refresh usually passes
function run_pkg_manager_update {
      local _timeout_sec="${CP_PKG_MANAGER_UPDATE_TIMEOUT_SEC:-600}"
      run_pkg_manager_with_timeout "$_timeout_sec" "$@"
      local _result=$?
      if [ "$CP_PKG_MANAGER_TIMED_OUT" == "true" ]; then
            echo "[WARN] Refreshing the package lists once more: $*" >&2
            run_pkg_manager_with_timeout "$_timeout_sec" "$@"
            _result=$?
      fi
      return $_result
}

# Installs or upgrades packages (the arguments are the command)
function run_pkg_manager_install {
      run_pkg_manager_with_timeout "${CP_PKG_MANAGER_INSTALL_TIMEOUT_SEC:-3600}" "$@"
}

function upgrade_installed_packages {
      local _UPGRADE_COMMAND_TEXT=
      check_installed "apt-get" && { _UPGRADE_COMMAND_TEXT="rm -rf /var/lib/apt/lists/; run_pkg_manager_update apt-get update -y -qq --allow-insecure-repositories; run_pkg_manager_install apt-get -y -qq --allow-unauthenticated -o Dpkg::Options::=\"--force-confdef\" -o Dpkg::Options::=\"--force-confold\" upgrade";  };
      check_installed "yum" && { _UPGRADE_COMMAND_TEXT="run_pkg_manager_install yum update -q -y";  };
      check_installed "apk" && { _UPGRADE_COMMAND_TEXT="run_pkg_manager_update apk update -q 1>/dev/null && run_pkg_manager_install apk upgrade -q 1>/dev/null";  };
      eval "$_UPGRADE_COMMAND_TEXT"
      return $?
}

function configure_package_manager_pip {
    # The Python 3 mirror (pypi3): pip runs with the platform's Python 3.12 only
    if [ -z "$CP_REPO_PYPI3_BASE_URL_DEFAULT" ]; then
        if [ "$CP_REPO_PYPI_BASE_URL_DEFAULT" ]; then
            echo "[WARN] CP_REPO_PYPI_BASE_URL_DEFAULT ($CP_REPO_PYPI_BASE_URL_DEFAULT) is ignored: it sets the mirror of the Python 2 packages. Use CP_REPO_PYPI3_BASE_URL_DEFAULT for a Python 3 mirror"
        fi
        # Converts regional s3 endpoints
        # https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/
        # to regional website s3 endpoints
        # http://cloud-pipeline-oss-builds.s3-website.us-east-1.amazonaws.com/
        _WEBSITE_DISTRIBUTION_URL="$(echo "$GLOBAL_DISTRIBUTION_URL" \
            | sed -r 's|^https?://(.*)\.s3\.(.*)\.amazonaws\.com(.*)|http://\1.s3-website.\2.amazonaws.com\3|g')"
        if [ "$_WEBSITE_DISTRIBUTION_URL" != "$GLOBAL_DISTRIBUTION_URL" ]; then
            # If the conversion was successful
            CP_REPO_PYPI3_BASE_URL_DEFAULT="${_WEBSITE_DISTRIBUTION_URL}tools/python/pypi3/simple"
        else
            CP_REPO_PYPI3_BASE_URL_DEFAULT="http://cloud-pipeline-oss-builds.s3-website.us-east-1.amazonaws.com/tools/python/pypi3/simple"
        fi
    fi
    if [ -z "$CP_REPO_PYPI3_TRUSTED_HOST_DEFAULT" ]; then
        CP_REPO_PYPI3_TRUSTED_HOST_DEFAULT="$(echo "$CP_REPO_PYPI3_BASE_URL_DEFAULT" | sed -r 's|^.*://([^/]*)/?.*$|\1|g')"
    fi
    export CP_REPO_PYPI3_BASE_URL_DEFAULT
    export CP_REPO_PYPI3_TRUSTED_HOST_DEFAULT
    export CP_PIP_EXTRA_ARGS="${CP_PIP_EXTRA_ARGS} --index-url $CP_REPO_PYPI3_BASE_URL_DEFAULT --trusted-host $CP_REPO_PYPI3_TRUSTED_HOST_DEFAULT"
    echo "Using pypi repository $CP_REPO_PYPI3_BASE_URL_DEFAULT ($CP_REPO_PYPI3_TRUSTED_HOST_DEFAULT)..."
}

function run_pre_common_commands {
      preference_value="$(get_pipe_preference_low_level "launch.pre.common.commands" "{}")"
      linux_commands=$(echo "$preference_value" | jq -r '.linux' | grep -v "^null$")
      if [ -z "$linux_commands" ]; then
        echo "Additional commands for Linux distribution were not found."
        return
      fi
      os_commands=$(echo "$linux_commands" | jq -r ".$CP_OS" | grep -v "^null$")
      if [ -z "$os_commands" ]; then
        echo "Additional commands for $CP_OS were not found."
        return
      fi
      os_ver_commands=$(echo "$os_commands" | jq -r ".[\"$CP_VER\"]" | grep -v "^null$")
      os_default_commands=$(echo "$os_commands" | jq -r ".default" | grep -v "^null$")
      if [ -z "$os_ver_commands" ] && [ -z "$os_default_commands" ] ; then
        echo "Additional commands for $CP_OS:$CP_VER were not found."
        return
      fi
      if [ "$os_ver_commands" ] && [ "$os_default_commands" ]; then
        commands=$( echo "$os_default_commands" "$os_ver_commands" | jq -s '.[0] * .[1]' | jq -r '.[] | .[] | select(length > 0) | @sh' )
      elif [ "$os_ver_commands" ]; then
        commands=$( echo "$os_ver_commands" | jq -r '.[] | .[] | select(length > 0) | @sh' )
      else
        commands=$( echo "$os_default_commands" | jq -r '.[] | .[] | select(length > 0) | @sh' )
      fi
      declare -a command_list="($commands)"
      if [ ${#command_list[@]} -eq 0 ]; then
        echo "Additional commands for $CP_OS:$CP_VER were not found."
        return
      fi
      echo "${#command_list[@]} additional commands were found for $CP_OS:$CP_VER"
      SUCCESS_COMMANDS_NUM=0
      for command in "${command_list[@]}"; do
        eval "$command"
        PRE_COMMAND_RESULT=$?
        if [ "$PRE_COMMAND_RESULT" -ne 0 ]; then
          echo "[WARN] '$command' command done with exit code $PRE_COMMAND_RESULT, review any issues above."
        else
          SUCCESS_COMMANDS_NUM=$((SUCCESS_COMMANDS_NUM+1))
        fi
      done
      echo "$SUCCESS_COMMANDS_NUM out of ${#command_list[@]} additional commands were successfully executed for $CP_OS:$CP_VER"
}

# This function define the distribution name and version
function define_distro_name_and_version {
      # Get the distro name and version
      CP_OS=
      CP_OS_FAMILY=
      CP_VER=
      # Codename is supported for Ubuntu only
      CP_OS_CODENAME=
      if [ -f /etc/os-release ]; then
            # freedesktop.org and systemd
            . /etc/os-release
            CP_OS=$ID
            CP_VER=$VERSION_ID
            CP_OS_CODENAME=$VERSION_CODENAME
      elif type lsb_release >/dev/null 2>&1; then
            # linuxbase.org
            CP_OS=$(lsb_release -si | tr '[:upper:]' '[:lower:]')
            CP_VER=$(lsb_release -sr | tr '[:upper:]' '[:lower:]')
            CP_OS_CODENAME=$(lsb_release -sc | tr '[:upper:]' '[:lower:]')
      elif [ -f /etc/lsb-release ]; then
            # For some versions of Debian/Ubuntu without lsb_release command
            . /etc/lsb-release
            CP_OS=$DISTRIB_ID
            CP_VER=$DISTRIB_RELEASE
            CP_OS_CODENAME=$DISTRIB_CODENAME
      elif [ -f /etc/debian_version ]; then
            # Older Debian/Ubuntu/etc.
            CP_OS=debian
            CP_VER=$(cat /etc/debian_version)
      else
            # Fall back to uname, e.g. "Linux <version>", also works for BSD, etc.
            CP_OS=$(uname -s)
            CP_VER=$(uname -r)
      fi

      case $CP_OS in
          ubuntu | debian)
            CP_OS_FAMILY=debian
            ;;
          centos | rocky | fedora | ol | amzn | rhel)
            CP_OS_FAMILY=rhel
            ;;
          *)
            CP_OS_FAMILY=linux
            ;;
      esac

      export CP_OS
      export CP_OS_FAMILY
      export CP_VER
      export CP_VER_MAJOR="${CP_VER%%.*}"
      export CP_OS_CODENAME


}

# This function handle any distro/version - specific package manager state, e.g. clean up or reconfigure
function configure_package_manager {
      # Perform any specific cleanup/configuration
      if [ "$CP_OS" == "debian" ] && [ "$CP_VER" == "8" ]; then
            echo "deb [check-valid-until=no] http://cdn-fastly.deb.debian.org/debian jessie main" > /etc/apt/sources.list.d/jessie.list
            echo "deb [check-valid-until=no] http://archive.debian.org/debian jessie-backports main" > /etc/apt/sources.list.d/jessie-backports.list
            sed -i '/deb http:\/\/deb.debian.org\/debian jessie-updates main/d' /etc/apt/sources.list
            mkdir -p /etc/apt/apt.conf.d/
            echo "Acquire::Check-Valid-Until false;" > /etc/apt/apt.conf.d/10-nocheckvalid
            run_pkg_manager_update apt-get update -y --allow-insecure-repositories
      fi

      # Add a mirror repo
      if [ "${CP_REPO_EXTRA_ENABLED,,}" == 'true' ]; then
            if [ "$CP_OS" == "ubuntu" ]; then
                  if [ -z "$CP_REPO_BASE_EXTRA_URL_UBUNTU" ] && [ "$CP_REPO_BASE_EXTRA_URL_DEFAULT" ]; then
                        CP_REPO_BASE_EXTRA_URL_UBUNTU="$CP_REPO_BASE_EXTRA_URL_DEFAULT/ubuntu"
                  fi
                  
                  if [ "$CP_REPO_BASE_EXTRA_URL_UBUNTU" ]; then
                        echo "Extra repositories mirror is being configured: $CP_REPO_BASE_EXTRA_URL_UBUNTU"

                        if [ "${CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS_UBUNTU,,}" == 'true' ] || \
                              ([ "${CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS_UBUNTU,,}" != 'false' ] && \
                              [ "${CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS,,}" == 'true' ]); then
                              echo "[INFO] Default repositories list (/etc/apt/sources.list) is requested to be delete via CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS"
                              echo "" > /etc/apt/sources.list
                        fi

                        if [ "$CP_OS_CODENAME" ]; then
                              mkdir -p /etc/apt/sources.list.d
                              cat > /etc/apt/sources.list.d/cloud-pipeline-extra.list<<EOF
deb ${CP_REPO_BASE_EXTRA_URL_UBUNTU} ${CP_OS_CODENAME} main restricted universe multiverse
deb ${CP_REPO_BASE_EXTRA_URL_UBUNTU} ${CP_OS_CODENAME}-security main restricted universe multiverse
deb ${CP_REPO_BASE_EXTRA_URL_UBUNTU} ${CP_OS_CODENAME}-updates main restricted universe multiverse
EOF
                        else
                              echo "[WARN] CP_OS_CODENAME is not avaialble for ${CP_OS}, extra repositories mirrors will not be configured"
                        fi
                  else
                        echo "[WARN] Extra repositories mirrors are requested for ${CP_OS}, but no URL is provided via CP_REPO_BASE_EXTRA_URL_UBUNTU or CP_REPO_BASE_EXTRA_URL_DEFAULT"
                  fi
            fi
            if [ "$CP_OS" == "rocky" ]; then
                  if [ -z "$CP_REPO_BASE_EXTRA_URL_ROCKY" ] && [ "$CP_REPO_BASE_EXTRA_URL_DEFAULT" ]; then
                        CP_REPO_BASE_EXTRA_URL_ROCKY="$CP_REPO_BASE_EXTRA_URL_DEFAULT/rocky"
                  fi
                  
                  if [ "$CP_REPO_BASE_EXTRA_URL_ROCKY" ]; then
                        echo "Extra repositories mirror is being configured: $CP_REPO_BASE_EXTRA_URL_ROCKY"

                        if [ "${CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS_ROCKY,,}" == 'true' ] || \
                              ([ "${CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS_ROCKY,,}" != 'false' ] && \
                              [ "${CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS,,}" == 'true' ]); then
                              echo "[INFO] Default repositories list (/etc/yum.repos.d/) is requested to be delete via CP_REPO_EXTRA_DISABLE_DEFAULT_REPOS"
                              # The default repo files are the ones of the rocky-repos package: Rocky-*.repo on Rocky Linux 8,
                              # rocky*.repo on 9 and later. A file that stays defines the same repo ids as
                              # cloud-pipeline-extra.repo. The other repo files (e.g. of the Rocky SIGs) are kept
                              local _rocky_default_repos=$(rpm -ql rocky-repos 2>/dev/null | grep '^/etc/yum.repos.d/.*\.repo$')
                              if [ "$_rocky_default_repos" ]; then
                                    rm -f $_rocky_default_repos
                              else
                                    rm -f /etc/yum.repos.d/Rocky-*.repo /etc/yum.repos.d/rocky*.repo
                              fi
                        fi

                        cat > /etc/yum.repos.d/cloud-pipeline-extra.repo <<EOF
[appstream]
name=Rocky Linux ${CP_VER} - AppStream
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/AppStream/\$basearch/os/
gpgcheck=0
enabled=1

[baseos]
name=Rocky Linux ${CP_VER} - BaseOS
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/BaseOS/\$basearch/os/
gpgcheck=0
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/BaseOS/\$basearch/os/
enabled=1

[extras]
name=Rocky Linux ${CP_VER} - Extras
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/extras/\$basearch/os/
gpgcheck=0
enabled=1

[ha]
name=Rocky Linux ${CP_VER} - HighAvailability
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/HighAvailability/\$basearch/os/
gpgcheck=0
enabled=0

[nfv]
name=Rocky Linux ${CP_VER} - NFV
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/nfv/\$basearch/os/
gpgcheck=0
enabled=0

[plus]
name=Rocky Linux ${CP_VER} - Plus
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/plus/\$basearch/os/
gpgcheck=0
enabled=1

[powertools]
name=Rocky Linux ${CP_VER} - PowerTools
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/PowerTools/\$basearch/os/
gpgcheck=0
enabled=1

[rt]
name=Rocky Linux ${CP_VER} - Realtime
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/RT/\$basearch/os/
gpgcheck=0
enabled=0

[resilient-storage]
name=Rocky Linux ${CP_VER} - ResilientStorage
baseurl=${CP_REPO_BASE_EXTRA_URL_ROCKY}/${CP_VER}/ResilientStorage/\$basearch/os/
gpgcheck=0
enabled=0
EOF
                  else
                        echo "[WARN] Extra repositories mirrors are requested for ${CP_OS}, but no URL is provided via CP_REPO_BASE_EXTRA_URL_ROCKY or CP_REPO_BASE_EXTRA_URL_DEFAULT"
                  fi
            fi
      fi

      # Add a Cloud Pipeline repo, which contains the required runtime packages
      CP_REPO_RETRY_COUNT=${CP_REPO_RETRY_COUNT:-3}
      if [ "${CP_REPO_ENABLED,,}" == 'true' ]; then
            # System package manager setup
            local CP_REPO_BASE_URL_DEFAULT="${CP_REPO_BASE_URL_DEFAULT:-"${GLOBAL_DISTRIBUTION_URL}tools/repos"}"
            local CP_REPO_BASE_URL="${CP_REPO_BASE_URL_DEFAULT}/${CP_OS}/${CP_VER}"
            # The public Cloud Pipeline yum repository has CentOS and Rocky Linux packages only (no rhel/<version>
            # folder). So RHEL and UBI images use it only if the repository of a deployment has their version, which is
            # checked once, within CP_REPO_ACCESS_TIMEOUT_SEC (30 s by default). Otherwise they keep their own
            # repositories
            local _CP_REPO_CHECK_TIMEOUT_SEC="${CP_REPO_ACCESS_TIMEOUT_SEC:-30}"
            [[ "$_CP_REPO_CHECK_TIMEOUT_SEC" =~ ^[1-9][0-9]*$ ]] || _CP_REPO_CHECK_TIMEOUT_SEC=30
            if [ "$CP_OS" == "rhel" ] && \
               ! curl -skf -o /dev/null --max-time "$_CP_REPO_CHECK_TIMEOUT_SEC" "${CP_REPO_BASE_URL}/cloud-pipeline.repo"; then
                  # As on CentOS and Rocky Linux: remove nvidia repositories, as they cause run initialization failure
                  # with or without the Cloud Pipeline repository
                  rm -f /etc/yum.repos.d/cuda.repo
                  echo "[INFO] The Cloud Pipeline repository has no packages for ${CP_OS} ${CP_VER} (${CP_REPO_BASE_URL}), it is not configured. The packages are installed from the repositories of the image"
            elif [ "$CP_OS" == "centos" ] || [ "$CP_OS" == "rocky" ] || [ "$CP_OS" == "rhel" ]; then
                  for _CP_REPO_RETRY_ITER in $(seq 1 $CP_REPO_RETRY_COUNT); do
                        # Remove nvidia repositories, as they cause run initialization failure
                        rm -f /etc/yum.repos.d/cuda.repo

                        CP_PKG_MANAGER_TIMED_OUT=false
                        curl -sk "${CP_REPO_BASE_URL}/cloud-pipeline.repo" > /etc/yum.repos.d/cloud-pipeline.repo && \
                        run_pkg_manager_install yum --disablerepo=* --enablerepo=cloud-pipeline install yum-priorities -y -q >> /var/log/yum.cp.log 2>&1

                        if [ $? -ne 0 ]; then
                              # The timeout warning went to the yum log
                              if [ "$CP_PKG_MANAGER_TIMED_OUT" == "true" ]; then
                                    echo "[WARN] (attempt: $_CP_REPO_RETRY_ITER) yum did not finish in time and was stopped, see /var/log/yum.cp.log"
                              fi
                              echo "[ERROR] (attempt: $_CP_REPO_RETRY_ITER) Failed to configure $CP_REPO_BASE_URL for the yum, removing the repo"
                              rm -f /etc/yum.repos.d/cloud-pipeline.repo
                        else
                              # If the CP repo was configured correctly - allow others fail
                              if ! check_installed "yum-config-manager"; then
                                    run_pkg_manager_install yum --disablerepo=* --enablerepo=cloud-pipeline install yum-utils -y -q >> /var/log/yum.cp.log 2>&1
                                    if [ "$CP_PKG_MANAGER_TIMED_OUT" == "true" ]; then
                                          echo "[WARN] yum did not finish in time and was stopped, see /var/log/yum.cp.log"
                                    fi
                              fi
                              yum-config-manager --save --setopt=\*.skip_if_unavailable=true >> /var/log/yum.cp.log 2>&1
                              # Disable "fastermirror" as it slows down the installtion and is not needed during the CP repo usage
                              if [ -f "/etc/yum/pluginconf.d/fastestmirror.conf" ]; then
                                    sed -i 's/enabled=1/enabled=0/g' /etc/yum/pluginconf.d/fastestmirror.conf
                              fi
                              # Use the "base" url for the other repos, as the mirrors may cause issues
                              for repo_file in /etc/yum.repos.d/*.repo; do
                                    sed -i '/download.example/d' "$repo_file"
                                    sed -i 's/mirror.centos.org/vault.centos.org/g' "$repo_file"
                                    if grep -q 'baseurl' "$repo_file"; then
                                          sed -i 's/^#baseurl=/baseurl=/g' "$repo_file"
                                          sed -i 's/^metalink=/#metalink=/g' "$repo_file"
                                          sed -i 's/^mirrorlist=/#mirrorlist=/g' "$repo_file"
                                    fi
                              done

                              break
                        fi
                  done
            elif [ "$CP_OS" == "debian" ] || [ "$CP_OS" == "ubuntu" ]; then
                  # Note: Keeping for backward compatability, further on use CP_REPO_MANAGER_EXTRA_CONFIG_DEB
                  if [ "$CP_REPO_ACCESS_TIMEOUT_SEC" ]; then
                        mkdir -p /etc/apt/apt.conf.d
                        echo "Acquire::http::timeout \"$CP_REPO_ACCESS_TIMEOUT_SEC\";" >> /etc/apt/apt.conf.d/99cp_timeouts
                        echo "Acquire::https::timeout \"$CP_REPO_ACCESS_TIMEOUT_SEC\";" >> /etc/apt/apt.conf.d/99cp_timeouts
                  fi
                  # CP_REPO_MANAGER_EXTRA_CONFIG_DEB shall be defined as a set of "key=value;"
                  # e.g. Acquire::http::timeout "10"; Acquire::https::Pipeline-Depth "0";
                  if [ "$CP_REPO_MANAGER_EXTRA_CONFIG_DEB" ]; then
                        mkdir -p /etc/apt/apt.conf.d
                        echo "$CP_REPO_MANAGER_EXTRA_CONFIG_DEB" >> /etc/apt/apt.conf.d/999cp_extra
                  fi
                  for _CP_REPO_RETRY_ITER in $(seq 1 $CP_REPO_RETRY_COUNT); do
                        # Remove nvidia repositories, as they cause run initialization failure
                        rm -f /etc/apt/sources.list.d/cuda.list \
                              /etc/apt/sources.list.d/nvidia-ml.list \
                              /etc/apt/sources.list.d/tensorRT.list

                        # The repo is trusted rather than checked with a key: apt 2.9+ (Ubuntu 25.10+) has no apt-key,
                        # and most capability scripts install from the repo without --allow-unauthenticated.
                        # The older runs put it into /etc/apt/sources.list, which a committed image may still carry
                        run_pkg_manager_update apt-get update -qq -y --allow-insecure-repositories && \
                        run_pkg_manager_install apt-get install curl apt-transport-https -y -qq && \
                        { [ ! -f /etc/apt/sources.list ] || sed -i "\|${CP_REPO_BASE_URL}|d" /etc/apt/sources.list; } && \
                        mkdir -p /etc/apt/sources.list.d && \
                        echo "deb [trusted=yes] ${CP_REPO_BASE_URL} stable main" > /etc/apt/sources.list.d/cloud-pipeline.list && \
                        run_pkg_manager_update apt-get update -qq -y --allow-insecure-repositories

                        if [ $? -ne 0 ]; then
                              echo "[ERROR] (attempt: $_CP_REPO_RETRY_ITER) Failed to configure $CP_REPO_BASE_URL for the apt, removing the repo"
                              rm -f /etc/apt/sources.list.d/cloud-pipeline.list
                              [ ! -f /etc/apt/sources.list ] || sed -i  "\|${CP_REPO_BASE_URL}|d" /etc/apt/sources.list
                        else
                              # Any specific handling might be needed here, like for the Centos
                              break
                        fi
                  done
            fi

            configure_package_manager_pip
      fi
}

# Generates apt-get or yum command to install specified list of packages (second argument)
# Result will be written into variable named by a second argument
function get_install_command_by_current_distr {
      local _RESULT_VAR="$1"
      local _TOOLS_TO_INSTALL="$2"
      local _INSTALL_COMMAND_TEXT=

      # Handle some distro-specific package names
      if [[ "$_TOOLS_TO_INSTALL" == *"ltdl"* ]]; then
            local _ltdl_lib_name=
            check_installed "apt-get" && _ltdl_lib_name="libltdl7"
            check_installed "yum" && _ltdl_lib_name="libtool-ltdl"
            _TOOLS_TO_INSTALL="$(sed "s/\( \|^\)ltdl\( \|$\)/ ${_ltdl_lib_name} /g" <<< "$_TOOLS_TO_INSTALL")"
      fi
      # Rocky Linux and RHEL name it procps-ng
      if [ "$CP_OS" == "rocky" ] || [ "$CP_OS" == "rhel" ]; then
            _TOOLS_TO_INSTALL="$(sed "s/\( \|^\)procps\( \|$\)/ procps-ng /g" <<< "$_TOOLS_TO_INSTALL")"
      fi

      local _TOOL_TO_CHECK=
      local _TOOLS_TO_INSTALL_VERIFIED=
      for _TOOL_TO_CHECK in $_TOOLS_TO_INSTALL; do
            check_package_installed "$_TOOL_TO_CHECK"
            if [ $? -ne 0 ]; then
                  # The RPM-based images (e.g. Rocky Linux, RHEL, Amazon Linux 2023) may have coreutils-single instead
                  # of coreutils, and curl-minimal instead of curl. Each has the commands of the full package, and yum
                  # fails the whole install if the full package is asked for next to it. Checked with rpm itself, as
                  # CP_IGNORE_INSTALLED_PACKAGES does not make the full package installable next to it
                  if [ "$_TOOL_TO_CHECK" == "coreutils" ] && \
                     check_installed "rpm" && rpm -q coreutils-single &> /dev/null; then
                        echo "[INFO] coreutils is not installed: the image has coreutils-single, which has the same commands" >&2
                        continue
                  fi
                  if [ "$_TOOL_TO_CHECK" == "curl" ] && \
                     check_installed "rpm" && rpm -q curl-minimal &> /dev/null; then
                        echo "[INFO] curl is not installed: the image has curl-minimal, its curl supports file, ftp(s) and http(s) only" >&2
                        continue
                  fi
                  _TOOLS_TO_INSTALL_VERIFIED="$_TOOLS_TO_INSTALL_VERIFIED $_TOOL_TO_CHECK"
            fi
      done

      if [ -z "$_TOOLS_TO_INSTALL_VERIFIED" ]; then
            _INSTALL_COMMAND_TEXT=
      else
            check_installed "apt-get" && { _INSTALL_COMMAND_TEXT="rm -rf /var/lib/apt/lists/; run_pkg_manager_update apt-get update -y -qq --allow-insecure-repositories; DEBIAN_FRONTEND=noninteractive run_pkg_manager_install apt-get -y -qq --allow-unauthenticated -o Dpkg::Options::=\"--force-confold\" install $_TOOLS_TO_INSTALL_VERIFIED";  };
            check_installed "apk" && { _INSTALL_COMMAND_TEXT="run_pkg_manager_update apk update -q 1>/dev/null; run_pkg_manager_install apk -q add $_TOOLS_TO_INSTALL_VERIFIED";  };
            if check_installed "yum"; then
                  # Centos and rocky 8+ throws "No available modular metadata for modular package" if all the other repos are disabled
                  if [ "$CP_REPO_ENABLED" == "true" ] && \
                     [ -f /etc/yum.repos.d/cloud-pipeline.repo ] && \
                     [ "$CP_VER" == "7" ]; then
                        _INSTALL_COMMAND_TEXT="yum clean all -q && run_pkg_manager_install yum --disablerepo=* --enablerepo=cloud-pipeline -y -q install $_TOOLS_TO_INSTALL_VERIFIED"
                  else
                        _INSTALL_COMMAND_TEXT="yum clean all -q && run_pkg_manager_install yum -y -q install $_TOOLS_TO_INSTALL_VERIFIED"
                  fi
            fi
      fi

      eval $_RESULT_VAR=\$_INSTALL_COMMAND_TEXT
}

function symlink_common_locations {
      local _OWNER="$1"
      local _OWNER_HOME="$2"

      # Grant OWNER passwordless sudo
      if check_cp_cap CP_CAP_SUDO_ENABLE || [[ "$_OWNER" == "root" ]]
      then
            echo "$_OWNER ALL=(ALL) NOPASSWD:ALL" >> /etc/sudoers
      fi
      user_create_home "$_OWNER" "$_OWNER_HOME"

      # Create symlinks to /cloud-data with mounted buckets into account's home dir
      mkdir -p /cloud-data/
      if [ -L $_OWNER_HOME/cloud-data ]; then
        unlink $_OWNER_HOME/cloud-data
      fi
      [ -d /cloud-data/ ] && ln -s -f /cloud-data/ $_OWNER_HOME/cloud-data || echo "/cloud-data/ not found, no buckets will be available"
      
      # Create symlinks to /common with cluster share fs into account's home dir
      mkdir -p "$SHARED_WORK_FOLDER"
      if [ -L $_OWNER_HOME/workdir ]; then
        unlink $_OWNER_HOME/workdir
      fi
      [ -d $SHARED_WORK_FOLDER ] && ln -s -f $SHARED_WORK_FOLDER $_OWNER_HOME/workdir || echo "$SHARED_WORK_FOLDER not found, no shared fs will be available in $_OWNER_HOME"
      
      # Create symlinks to /code-repository with gitfs repository into account's home dir
      local _REPOSITORY_MOUNT_SRC="${REPOSITORY_MOUNT}/${PIPELINE_NAME}/current"
      local _REPOSITORY_HOME="$_OWNER_HOME/code-repository"
      if [ ! -z "$GIT_REPO" ] && [ -d "$_REPOSITORY_MOUNT_SRC" ]; then
            if [ -L "$_REPOSITORY_HOME/${PIPELINE_NAME}" ]; then
                  unlink "$_REPOSITORY_HOME/${PIPELINE_NAME}"
            fi
            mkdir -p $_REPOSITORY_HOME
            if [ -d "$_REPOSITORY_MOUNT_SRC/src" ]; then
                  ln -s "$_REPOSITORY_MOUNT_SRC/src" "$_REPOSITORY_HOME/${PIPELINE_NAME}"
            else
                  ln -s "$_REPOSITORY_MOUNT_SRC" "$_REPOSITORY_HOME/${PIPELINE_NAME}"
            fi
      else
            echo "$_REPOSITORY_MOUNT_SRC not found, no code repository will be available"
      fi
}

function create_sys_dir {
      local _DIR_NAME="$1"
      mkdir -p "$_DIR_NAME"
      chmod g+rw "$_DIR_NAME" -R
      setfacl -d -m user::rwx -m group::rwx -m other::rx "$_DIR_NAME"
}

function initialise_wrappers {
    local _WRAPPING_COMMANDS="$1"
    local _WRAPPER="$2"
    local _WRAPPERS_BIN="$3"

    # Here we backup the current value of the $PATH and remove the $CP_USR_BIN (/usr/cpbin)
    # from the current $PATH value. This is required as COMMAND_PATH=$(command -v "$COMMAND") will get the wrapper path
    # instead of the real binary. This causes wrapper to call the wrapper in a recursion
    local _WRAPPERS_PATH_BKP="$PATH"
    export PATH=$(sed "s|$CP_USR_BIN||g" <<< "$PATH")

    IFS=',' read -r -a WRAPPING_COMMANDS_LIST <<< "$_WRAPPING_COMMANDS"
    for COMMAND in "${WRAPPING_COMMANDS_LIST[@]}"
    do
        COMMAND_PATH=$(command -v "$COMMAND")
        if [[ "$?" == 0 ]]
        then
            COMMAND_WRAPPER_PATH="$_WRAPPERS_BIN/$COMMAND"
            COMMAND_PERMISSIONS=$(stat -c %a "$COMMAND_PATH")
            if [[ "$?" == 0 ]]
            then
                echo "$COMMON_REPO_DIR/shell/$_WRAPPER \"$COMMAND_PATH\" \"\$@\"" > "$COMMAND_WRAPPER_PATH"
                chmod "$COMMAND_PERMISSIONS" "$COMMAND_WRAPPER_PATH"
            fi
        fi
    done

    # Restore the original $PATH, which was previosly modified to remove the $CP_USR_BIN (/usr/cpbin)
    export PATH="$_WRAPPERS_PATH_BKP"
}

# Whether a python3.12 is usable as the platform's Python: it runs, its version is 3.12, and it has pip, with the
# pip3.12 command next to it (/usr/local/bin/pip3 is linked to it). The version is read from its output, so a binary
# that exits with 0 whatever it is asked is not taken for it
function check_python3_preinstalled {
      local _python="$1"
      [ -x "$_python" ] && [ -x "${_python%/*}/pip3.12" ] || return 1
      [ "$("$_python" -I -c 'import sys; print("%d.%d" % sys.version_info[:2])' 2>/dev/null)" == "3.12" ] || return 1
      "$_python" -I -m pip --version &>/dev/null
}

# Installs the platform's Python 3.12 distribution into <install path>/python3.12, and links <install path>/bin/python3
# and pip3 to it
function install_python3_packages {
      local _install_path="$1"
      CP_PYTHON3_DISTRO_URL="${CP_PYTHON3_DISTRO_URL:-"${GLOBAL_DISTRIBUTION_URL}tools/python/3/python3.12.tar.gz"}"

      # CP_PYTHON3_KEEP_PREINSTALLED (true by default): a usable python3.12 that the image already has in
      # ${_install_path}/python3.12 is kept, with the packages it has (e.g. pipe-common built into the image or left by
      # a committed run), and no distro is downloaded. "false" replaces it with the distro, as does an unusable one
      if [ "$CP_PYTHON3_KEEP_PREINSTALLED" != "false" ] \
            && check_python3_preinstalled "${_install_path}/python3.12/bin/python3.12"; then
            ln -sf "${_install_path}/python3.12/bin/python3.12" "${_install_path}/bin/python3"
            ln -sf "${_install_path}/python3.12/bin/pip3.12"    "${_install_path}/bin/pip3"
            echo "Python3 of the image is kept in ${_install_path}/python3.12, set CP_PYTHON3_KEEP_PREINSTALLED=false to replace it with the distro"
            return 0
      fi

      # The distro is unpacked next to its place and swapped in only when it is complete: a failed download or unpack
      # keeps the python3.12, python3 and pip3 the image already has (e.g. one that is not kept above, as
      # CP_PYTHON3_KEEP_PREINSTALLED is "false" or it has no pip, or a python:3.x image).
      # A folder left by an init that was killed during the download is removed first, so a commit doesn't keep it
      rm -rf "${_install_path}"/.cp-python3.*
      local _tmp_install_dir
      _tmp_install_dir="$(mktemp -d "${_install_path}/.cp-python3.XXXXXX")" || {
            echo "[WARN] Unable to create a temporary folder in ${_install_path} for the python3 distro"
            return 1
      }
      echo "Getting python3 distro from $CP_PYTHON3_DISTRO_URL"
      # As download_file does: curl if there is no wget, and no certificate check, e.g. for a distribution URL with
      # an internal CA, or an image with no CA certificates
      if ! { wget -q --no-check-certificate "${CP_PYTHON3_DISTRO_URL}" -O "${_tmp_install_dir}/python3.tgz" &>/dev/null \
                  || curl -s -k -f "${CP_PYTHON3_DISTRO_URL}" -o "${_tmp_install_dir}/python3.tgz" &>/dev/null; } \
            || ! tar -zxf "${_tmp_install_dir}/python3.tgz" -C "${_tmp_install_dir}" \
            || [ ! -x "${_tmp_install_dir}/python3.12/bin/python3.12" ]; then
            rm -rf "${_tmp_install_dir}"
            echo "[WARN] Unable to install the python3 distro from $CP_PYTHON3_DISTRO_URL, keeping the python3 of the image"
            return 1
      fi
      # Not moved aside: on a committed image the old folder is in a lower layer, so a move would copy all of it.
      # The new folder is in the container's own layer, next to its place, so moving it in is a plain rename
      rm -rf "${_install_path}/python3.12"
      if ! mv "${_tmp_install_dir}/python3.12" "${_install_path}/python3.12"; then
            rm -rf "${_tmp_install_dir}"
            echo "[WARN] Unable to move the python3 distro into ${_install_path}/python3.12, the python3 and pip3 links are not changed"
            return 1
      fi
      # The distro has its OpenSSL built in, and /usr/local/openssl may be the image's own: only a distro that brings
      # an openssl folder (the previous python3.12.0 build) replaces it
      if [ -d "${_tmp_install_dir}/openssl" ]; then
            rm -rf "${_install_path}/openssl"
            mv "${_tmp_install_dir}/openssl" "${_install_path}/openssl"
      fi
      rm -rf "${_tmp_install_dir}"

      ln -sf "${_install_path}/python3.12/bin/python3.12" "${_install_path}/bin/python3"
      ln -sf "${_install_path}/python3.12/bin/pip3.12"    "${_install_path}/bin/pip3"
      echo "Python3 distro is installed into ${_install_path}/python3.12"
}

function list_storage_mounts() {
    local _MOUNT_ROOT="$1"
    echo $(df -T | awk 'index($2, "fuse")' | awk '{ print $7 }' | grep "^$_MOUNT_ROOT")
}

function update_user_limits() {
    local _MAX_NOPEN_LIMIT=$1
    local _MAX_PROCS_LIMIT=$2
    local _MAX_CORE_LIMIT=$3
    ulimit -n "$_MAX_NOPEN_LIMIT" -u "$_MAX_PROCS_LIMIT" -c "$_MAX_CORE_LIMIT"
cat <<EOT >> /etc/security/limits.conf
* soft nofile $_MAX_NOPEN_LIMIT
* hard nofile $_MAX_NOPEN_LIMIT
* soft nproc $_MAX_PROCS_LIMIT
* hard nproc $_MAX_PROCS_LIMIT
* soft core $_MAX_CORE_LIMIT
* hard core $_MAX_CORE_LIMIT
root soft nofile $_MAX_NOPEN_LIMIT
root hard nofile $_MAX_NOPEN_LIMIT
root soft nproc $_MAX_PROCS_LIMIT
root hard nproc $_MAX_PROCS_LIMIT
root soft core $_MAX_CORE_LIMIT
root hard core $_MAX_CORE_LIMIT
EOT
    if [[ -f "/etc/security/limits.d/20-nproc.conf" ]]; then
        # On centos this configuration file contains some default nproc limits
        # which overrides the ones we set in /etc/security/limits.conf.
        # To prevent this from happening we remove the limits beforehand.
        sed -i "\|nproc|d" "/etc/security/limits.d/20-nproc.conf"
    fi
}

function add_self_to_no_proxy() {
      local _self_hostname=$(hostname)
      # -I option prints all the IPs of the current machine, which are separated by a whitespace
      # The whitespace is then replaced with a comma
      # Notes:
      # -- hostname -I: prints the addresses with the trailing whitespace, so "echo" it to remove any leading/trailing spaces
      # -- Also "sed" is used to remove trailing comma, as this breakes "pipe storage ls/cp/etc."
      local _self_ips=$(echo $(hostname -I))
      local _self_no_proxy="${no_proxy},${_self_hostname},${_self_ips// /,}"
      _self_no_proxy=$(echo $_self_no_proxy | sed 's/,$//g')
      # "Embedded" Kube services domain is added to "no_proxy" as well
      local _kube_no_proxy="${CP_CAP_KUBE_DOMAIN:-.cp}"
      export no_proxy="${_self_no_proxy},${_kube_no_proxy}"
}

function get_pipe_preference_low_level() {
    # Returns Cloud Pipeline preference value similarly to get_pipe_preference
    # but doesn't require pipe commons to be installed. Therefore can be used
    # safely anywhere in launch.sh.
    local _preference="$1"
    local _default_value="$2"

    _value="$(curl -X GET \
                   --insecure \
                   -s \
                   --max-time 30 \
                   --header "Accept: application/json" \
                   --header "Authorization: Bearer $API_TOKEN" \
                   "$API/preferences/$_preference" \
        | jq -r '.payload.value // empty')"

    if [ "$?" == "0" ] && [ "$_value" ]; then
        echo "$_value"
    else
        echo "$_default_value"
    fi
}

function configureHyperThreading() {
    mount -o rw,remount /sys
    if [ "${CP_DISABLE_HYPER_THREADING:-false}" == 'true' ]; then
      _current_processor=-1
      declare -a used_cores
      cat /proc/cpuinfo | while read line; do
        if [[ "$line" == *"processor"* ]]; then
          _current_processor=`echo "$line" | awk '{ print $3 }'`
        elif [[ "$line" == *"core id"* ]]; then
          _current_core=`echo "$line" | awk '{ print $4 }'`
          if [[  "${used_cores}" == *"${_current_core}"* ]]; then
            if [ -f /sys/devices/system/cpu/cpu${_current_processor}/online ]; then
              echo 0 > /sys/devices/system/cpu/cpu${_current_processor}/online
            else
              echo "Processor $_current_processor marked as hyper-threaded, but file /sys/devices/system/cpu/cpu${_current_processor}/online doesn't exists"
            fi
          else
              used_cores="${used_cores} ${_current_core}"
          fi
        fi
      done
    else
      for cpu in `ls /sys/devices/system/cpu/ | grep -E 'cpu[0-9]+'`; do
        if [ -f /sys/devices/system/cpu/${cpu}/online ]; then
          echo 1 > /sys/devices/system/cpu/${cpu}/online
        fi
      done
    fi
}

function mark_run_as_completed() {
    pipe_log_info "Marking run as finished." "CleanupEnvironment"
    tag_run "$CP_CAP_RUN_WORK_FINISHED_TAG" "$(date +"%F %T.%3N" -u)"
}

function exit_stage() {
    local _EXIT_CODE="$1"
    local _RECOVERY_MODE="$2"

    if [ "$_RECOVERY_MODE" == "continue" ]; then
        tag_run "$CP_CAP_RECOVERY_TAG" "true"
        echo "Recovering from $_EXIT_CODE using continue recovery mode..."
        return "$_EXIT_CODE"
    fi
    if [ "$_RECOVERY_MODE" == "sleep" ]; then
        tag_run "$CP_CAP_RECOVERY_TAG" "true"
        echo "Recovering from $_EXIT_CODE using sleep recovery mode..."
        sleep 10000d
    fi

    echo "Exiting with $_EXIT_CODE..."
    exit "$_EXIT_CODE"
}

function exit_init {
    local _EXIT_CODE="$1"
    exit_stage "$_EXIT_CODE" "$CP_CAP_RECOVERY_MODE_INIT"
}

function exit_exec {
    local _EXIT_CODE="$1"
    exit_stage "$_EXIT_CODE" "$CP_CAP_RECOVERY_MODE_EXEC"
}

function exit_term {
    local _EXIT_CODE="$1"
    exit_stage "$_EXIT_CODE" "$CP_CAP_RECOVERY_MODE_TERM"
}

function call_api() {
    local _HTTP_METHOD="$1"
    local _API_METHOD="$2"
    local _HTTP_BODY="$3"

    echo "Calling $API$_API_METHOD..." >> "$LOG_DIR/launch.sh.call_api.log"
    if [[ "$_HTTP_BODY" ]]; then
        curl -f -s -k --max-time 30 \
            -X "$_HTTP_METHOD" \
            --header 'Accept: application/json' \
            --header 'Authorization: Bearer '"$API_TOKEN" \
            --header 'Content-Type: application/json' \
            --data "$_HTTP_BODY" \
            "$API$_API_METHOD" \
            >>"$LOG_DIR/launch.sh.call_api.log" 2>&1
    else
        curl -f -s -k --max-time 30 \
            -X "$_HTTP_METHOD" \
            --header 'Accept: application/json' \
            --header 'Authorization: Bearer '"$API_TOKEN" \
            --header 'Content-Type: application/json' \
            "$API$_API_METHOD" \
            2>>"$LOG_DIR/launch.sh.call_api.log"
    fi
}

function tag_run() {
    local _KEY="$1"
    local _VALUE="$2"
    call_api "POST" "run/$RUN_ID/tag?overwrite=false" '{
        "tags": {
            "'"$_KEY"'": "'"$_VALUE"'"
        }
    }'
}

######################################################


######################################################
# Init positional arguments
######################################################

GIT_REPO=$1
REPO_REVISION=$2
SCRIPT=$3
BRANCH=$4

######################################################

log "Start launch.sh"

if [ -z ${RUN_ON_PARENT_NODE+x} ];
then
    echo "Running only one job on a node"
    SINGLE_RUN=true;
else
    echo "Running a child job on the node"
    SINGLE_RUN=false;
fi

if check_cp_cap CP_CAP_RECOVERY || check_cp_cap RESUMED_RUN ; then
    export CP_CAP_RECOVERY_MODE_INIT="${CP_CAP_RECOVERY_MODE_INIT:-continue}"
    export CP_CAP_RECOVERY_MODE_EXEC="${CP_CAP_RECOVERY_MODE_EXEC:-sleep}"
else
    export CP_CAP_RECOVERY_MODE_INIT="${CP_CAP_RECOVERY_MODE_INIT:-exit}"
    export CP_CAP_RECOVERY_MODE_EXEC="${CP_CAP_RECOVERY_MODE_EXEC:-continue}"
fi
export CP_CAP_RECOVERY_MODE_TERM="${CP_CAP_RECOVERY_MODE_TERM:-exit}"
export CP_CAP_RECOVERY_TAG="${CP_CAP_RECOVERY_TAG:-RECOVERED}"

export CP_CAP_RUN_WORK_FINISHED_TAG="${CP_CAP_RUN_WORK_FINISHED_TAG:-WORK_FINISHED}"

######################################################
log "Configure Hyperthreading"
######################################################
configureHyperThreading

######################################################
log "Setup DNS options"
######################################################
# Check for ndots options
if [ "$CP_DNS_NDOTS" ]; then
    \cp /etc/resolv.conf /tmp/resolv.conf
    sed -i "s/ndots:[[:digit:]]/ndots:$CP_DNS_NDOTS/g" /tmp/resolv.conf
    \cp /tmp/resolv.conf /etc/resolv.conf
fi

######################################################
log "Install runtime dependencies"
echo "-"
######################################################

if [ -f /bin/bash ]; then
    ln -sf /bin/bash /bin/sh
fi

export GLOBAL_DISTRIBUTION_URL="${GLOBAL_DISTRIBUTION_URL:-"https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/"}"
echo "Using global distribution $GLOBAL_DISTRIBUTION_URL..."

# Check jq is installed
if ! jq --version > /dev/null 2>&1; then
    echo "Installing jq"
    # check curl or wget commands
    _JQ_INSTALL_RESULT=
    if check_installed "wget"; then
      wget -q --no-check-certificate "${GLOBAL_DISTRIBUTION_URL}tools/jq/jq-1.6/jq-linux64" -O /usr/bin/jq
      _JQ_INSTALL_RESULT=$?
    elif check_installed "curl"; then
      curl -s -k "${GLOBAL_DISTRIBUTION_URL}tools/jq/jq-1.6/jq-linux64" -o /usr/bin/jq
      _JQ_INSTALL_RESULT=$?
    else
      echo "[ERROR] 'wget' or 'curl' commands not found to install 'jq'."
    fi
    if [ "$_JQ_INSTALL_RESULT" -ne 0 ]; then
      echo "[ERROR] Unable to install 'jq', downstream setup may fail"
    fi
    chmod +x /usr/bin/jq
fi

# Define the name and version of the distribution
define_distro_name_and_version

# Invoke any additional commands for the distribution
run_pre_common_commands

# Perform any distro/version specific package manage configuration
configure_package_manager

# First check whether all packages upgrade required
if [ "${CP_UPGRADE_PACKAGES,,}" == 'true' ] || [ "${CP_UPGRADE_PACKAGES,,}" == 'yes' ]
then
      echo "Packages upgrade requested. Performing upgrade"
      upgrade_installed_packages
      _CP_UPGRADE_RESULT=$?
      if [ "$_CP_UPGRADE_RESULT" -ne 0 ]
      then
            echo "[WARN] Packages upgrade done with exit code $_CP_UPGRADE_RESULT, review any issues above"
            exit_init "$_DOWNLOAD_RESULT"
      else
            echo "Packages upgrade done"
      fi
fi

# Install dependencies
### First install whatever we need from the public repos
_DEPS_INSTALL_COMMAND=
_CP_INIT_DEPS_LIST="git curl wget fuse tzdata acl coreutils"
get_install_command_by_current_distr _DEPS_INSTALL_COMMAND "$_CP_INIT_DEPS_LIST"
eval "$_DEPS_INSTALL_COMMAND"

### Then Setup directory for any CP-specific binaries/wrapper
### and install any "private"/preferred packages
if [ -z "$CP_USR_BIN" ]; then
        export CP_USR_BIN="/usr/cpbin"
        echo "CP_USR_BIN is not defined, setting to ${CP_USR_BIN}"
fi
create_sys_dir $CP_USR_BIN
if [ "$CP_CAP_INSTALL_PRIVATE_DEPS" == "true" ]; then
      echo "[WARN] CP_CAP_INSTALL_PRIVATE_DEPS no longer has an effect: the runs use the platform's Python 3.12 (CP_PYTHON_PATH)"
fi

# The platform's Python 3.12 (CP_PYTHON_PATH) runs pipe-common and the platform scripts of the run. A usable one that
# the image has in /usr/local/python3.12 is kept, unless CP_PYTHON3_KEEP_PREINSTALLED is "false". Otherwise the distro
# is installed there. If that fails, the python3.12 that the image already has is used all the same: the one in
# /usr/local/python3.12, or else the one in PATH. If the image has neither, the run fails
install_python3_packages "/usr/local"

export CP_PYTHON_PATH="/usr/local/python3.12/bin/python3.12"
if [ ! -x "$CP_PYTHON_PATH" ]; then
      echo "[WARN] $CP_PYTHON_PATH not found, trying to get python3.12 from PATH"
      export CP_PYTHON_PATH="$(command -v python3.12)"
fi
if [ -z "$CP_PYTHON_PATH" ]; then
      echo "[ERROR] Python 3.12 environment not found, exiting."
      exit_init 1
fi
# There is no Python 2 any more. The old name stays for the user scripts that call it: it is the same Python 3.12
export CP_PYTHON2_PATH="$CP_PYTHON_PATH"
# Goes first, so python3, pip3 and the commands of the packages installed with them are the platform's ones for the
# command of the run and for its SSH sessions, whatever PATH the image sets
export PATH="/usr/local/python3.12/bin:$PATH"
echo "Python interpreter (CP_PYTHON_PATH): $CP_PYTHON_PATH"

check_python_module_installed "pip --version" || $CP_PYTHON_PATH -m ensurepip --upgrade

######################################################
log "Configure the dependencies if needed"
######################################################
# Disable wget's robots.txt default parsing, as it breaks
# the recursive download for certain sites
_CP_WGET_CONFIGS="/etc/wgetrc /usr/local/etc/wgetrc /root/.wgetrc /home/$OWNER/.wgetrc"
for _CP_WGET_CONF in $_CP_WGET_CONFIGS; do
      [ ! -f "$_CP_WGET_CONF" ] && continue
      sed -i '/robots/d' $_CP_WGET_CONF
      echo "robots = off" >> $_CP_WGET_CONF
done

echo "------"
echo

######################################################



######################################################
log "Init default variables if they are not set explicitly"
echo "-"
######################################################

export RUNS_ROOT='/runs'
export COMMON_ROOT='/common'
export SHARED_ROOT='/common'
export PUBLISH_SHARED_ROOT='/to-be-shared'
export CP_USE_PIPE_FOR_CP='true'

if [ -z "$RUN_ID" ] ;
then
    export RUN_ID="0"
    echo "RUN_ID is not defined, setting to ${RUN_ID}"
fi
if [ -z "$PIPELINE_NAME" ] ;
then
      export PIPELINE_NAME="DefaultPipeline"
      echo "PIPELINE_NAME is not defined, setting to ${PIPELINE_NAME}"
fi

# Setup common directory
if [ -z "$COMMON_DIR" ] ;
then
      export COMMON_DIR=$COMMON_ROOT
      echo "COMMON_DIR is not defined, setting to ${COMMON_DIR}"
fi

# Setup run directory
if [ -z "$RUN_DIR" ] ;
then
      export RUN_DIR="${RUNS_ROOT}/${PIPELINE_NAME}-${RUN_ID}"
      echo "RUN_DIR is not defined, setting to ${RUN_DIR}"
fi

if [ "$SINGLE_RUN" = true ] && [ "$RESUMED_RUN" != true ] ;
then
    echo "Cleaning any data in a runs root directory at ${RUNS_ROOT}"
    rm -Rf $RUNS_ROOT/*
    echo "Cleaning any data in a common root directory at ${COMMON_DIR}"
    rm -Rf $COMMON_DIR/*
fi
echo "Creating default run directory at ${RUN_DIR}"
create_sys_dir $RUN_DIR

# Setup common code directory
if [ -z "$COMMON_REPO_DIR" ] ;
    then
        export COMMON_REPO_DIR="${RUN_DIR}/CommonRepo"
        echo "COMMON_REPO_DIR is not defined, setting to ${COMMON_REPO_DIR}"
fi
echo "Creating default common code directory at ${COMMON_REPO_DIR}"
create_sys_dir $COMMON_REPO_DIR

# Setup log directory
if [ -z "$LOG_DIR" ] ;
    then 
        export LOG_DIR="${RUN_DIR}/logs"
        echo "LOG_DIR is not defined, setting to ${LOG_DIR}"
fi
echo "Creating default logs directory at ${LOG_DIR}"
create_sys_dir $LOG_DIR

# Setup tmp directory
if [ -z "$TMP_DIR" ] ;
    then 
        export TMP_DIR="${RUN_DIR}/tmp"
        echo "TMP_DIR is not defined, setting to ${TMP_DIR}"
fi
echo "Creating default tmp directory at ${TMP_DIR}"
create_sys_dir $TMP_DIR

# Setup analysis directory
if [ -z "$ANALYSIS_DIR" ] ;
    then 
        export ANALYSIS_DIR="${RUN_DIR}/analysis"
        echo "ANALYSIS_DIR is not defined, setting to ${ANALYSIS_DIR}"
fi
echo "Creating default analysis directory at ${ANALYSIS_DIR}"
create_sys_dir $ANALYSIS_DIR

# Setup input directory
if [ -z "$INPUT_DIR" ] ;
    then 
        export INPUT_DIR="${RUN_DIR}/input"
        echo "INPUT_DIR is not defined, setting to ${INPUT_DIR}"
fi
echo "Creating default input directory at ${INPUT_DIR}"
create_sys_dir $INPUT_DIR

# Setup config directory
if [ -z "$CONFIG_DIR" ] ;
    then 
        export CONFIG_DIR="${RUN_DIR}/config"
        echo "CONFIG_DIR is not defined, setting to ${CONFIG_DIR}"
fi
echo "Creating default config directory at ${CONFIG_DIR}"
create_sys_dir $CONFIG_DIR

# Setup scripts directory
if [ -z "$SCRIPTS_DIR" ] ;
    then 
        export SCRIPTS_DIR="${RUN_DIR}/scripts"
        echo "SCRIPTS_DIR is not defined, setting to ${SCRIPTS_DIR}"
fi
echo "Creating default scripts directory at ${SCRIPTS_DIR}. Please use 'SCRIPTS_DIR' variable to run pipeline script"
create_sys_dir $SCRIPTS_DIR

# Setup cluster specific variables directory
if [ -z "$SHARED_FOLDER" ] ;
    then
        export SHARED_FOLDER="${SHARED_ROOT}"
        echo "SHARED_FOLDER is not defined, setting to ${SHARED_ROOT}"
fi
create_sys_dir "$SHARED_FOLDER"

if [ -z "$SHARED_WORK_FOLDER" ] ;
    then
        export SHARED_WORK_FOLDER="${SHARED_FOLDER}/workdir"
        echo "SHARED_WORK_FOLDER is not defined, setting to ${SHARED_WORK_FOLDER}"
fi
create_sys_dir "$SHARED_WORK_FOLDER"

if [ -z "$PUBLISH_SHARED_FOLDER" ] ;
    then
        export PUBLISH_SHARED_FOLDER="${PUBLISH_SHARED_ROOT}"
        echo "PUBLISH_SHARED_FOLDER is not defined, setting to ${PUBLISH_SHARED_ROOT}"
fi
rm -Rf $PUBLISH_SHARED_FOLDER

if [ -z "$DEFAULT_HOSTFILE" ] ;
    then
        export DEFAULT_HOSTFILE="${SHARED_FOLDER}/hostfile"
        echo "DEFAULT_HOSTFILE is not defined, setting to ${DEFAULT_HOSTFILE}"
fi

if [ -z "$REPOSITORY_MOUNT" ] ;
    then
        export REPOSITORY_MOUNT="/code-repository"
        echo "REPOSITORY_MOUNT is not defined, setting to ${REPOSITORY_MOUNT}"
fi

echo "Cleaning any data in common repository mount point directory: ${REPOSITORY_MOUNT}"
rm -Rf $REPOSITORY_MOUNT
create_sys_dir ${REPOSITORY_MOUNT}

if [ -z "$MAX_PROCS_LIMIT" ] ;
    then
        export MAX_PROCS_LIMIT="65536"
        echo "MAX_PROCS_LIMIT is not defined, setting to ${MAX_PROCS_LIMIT}"
fi

if [ -z "$MAX_NOPEN_LIMIT" ] ;
    then
        export MAX_NOPEN_LIMIT="65536"
        echo "MAX_NOPEN_LIMIT is not defined, setting to ${MAX_NOPEN_LIMIT}"
fi

if [ -z "$MAX_CORE_LIMIT" ] ;
    then
        export MAX_CORE_LIMIT="unlimited"
        echo "MAX_CORE_LIMIT is not defined, setting to ${MAX_CORE_LIMIT}"
fi

if [ -z "$CP_CAP_ENV_UMASK" ] ;
    then
        export CP_CAP_ENV_UMASK="0002"
        echo "CP_CAP_ENV_UMASK is not defined, setting to ${CP_CAP_ENV_UMASK}"
fi

if [ -z "$CP_CAP_SUDO_ENABLE" ] ;
    then
        export CP_CAP_SUDO_ENABLE="true"
        echo "CP_CAP_SUDO_ENABLE is not defined, setting to ${CP_CAP_SUDO_ENABLE}"
fi

# Setup max open files and max processes limits for a current session and all ssh sessions, as default limit is 1024
update_user_limits $MAX_NOPEN_LIMIT $MAX_PROCS_LIMIT $MAX_CORE_LIMIT

# default 0002 - will result into 775 (dir) and 664 (file) permissions
_CP_ENV_UMASK="umask ${CP_CAP_ENV_UMASK:-0002}"
eval "$_CP_ENV_UMASK"

# Current jobs hostname and IPs shall be added to the no_proxy, otherwise any http request to "self" will fail
add_self_to_no_proxy

# We need to make sure that the DIND and SYSTEMD are available if the Kubernetes is requested
if check_cp_cap "CP_CAP_KUBE"; then
      export CP_CAP_DIND_CONTAINER="true"
      export CP_CAP_SYSTEMD_CONTAINER="true"
fi

# We need to make sure that the Systemd is enabled if we use DCV
if check_cp_cap "CP_CAP_DCV"; then
      export CP_CAP_SYSTEMD_CONTAINER="true"
fi

# Get general run information from the API
CP_API_RUN_INFO_JSON=$(call_api "GET" "run/$RUN_ID")
export CP_API_POD_IP=$(echo "$CP_API_RUN_INFO_JSON" | jq -r '.payload.podIP')
if [ "$CP_API_POD_IP" == "null" ]; then
      unset CP_API_POD_IP
fi

echo "------"
echo
######################################################


######################################################
log "Configure owner account"
echo "-"
######################################################
if [ "$OWNER" ]
then

      # Crop OWNER account by @ if present
	IFS='@' read -r -a owner_info <<< "$OWNER"
	export OWNER="${owner_info[0]}"
	export OWNER_HOME="${OWNER_HOME:-/home/$OWNER}"

      export _OWNER_CONFIGURED=1

      # Create OWNER account if not exists
	if id "$OWNER" >/dev/null 2>&1
	then
		echo "User ${OWNER} already exists"
	else
            if check_installed "useradd"; then
                  useradd -s "/bin/bash" "$OWNER" -G root -d "$OWNER_HOME"
            elif check_installed "adduser"; then
                  adduser -s "/bin/bash" $OWNER -d "$OWNER_HOME" -D -G root
            else
                  echo "Cannot add user $OWNER. useradd and adduser commands not installed"
                  export _OWNER_CONFIGURED=0
            fi
		echo "$OWNER:$OWNER" | chpasswd
	fi
else
	echo "OWNER is not set - skipping owner account configuration"
fi


echo "------"
echo
######################################################


######################################################
log "Configure sudo"
echo "-"
######################################################

if check_cp_cap CP_CAP_SUDO_ENABLE; then
    SUDO_INSTALL_COMMAND=
    get_install_command_by_current_distr SUDO_INSTALL_COMMAND "sudo"
    if [ -z "$SUDO_INSTALL_COMMAND" ]; then
        echo "Unable to setup sudo, package manager not found (apt-get/yum/apk)"
    else
        # Install sudo
        eval "$SUDO_INSTALL_COMMAND"
    fi
fi

######################################################

######################################################
log "Setting up SSH server"
echo "-"
######################################################

SSH_SERVER_EXEC_PATH='/usr/sbin/sshd'

# Check whether ssh server installed, if not - install it
if ! [ -f $SSH_SERVER_EXEC_PATH ] ;
then
    # Check which package manager to use for SSH Server installation
    SSH_INSTALL_COMMAND=
    get_install_command_by_current_distr SSH_INSTALL_COMMAND "openssh-server"

    if [ -z "$SSH_INSTALL_COMMAND" ] ;
    then
        echo "Unable to setup ssh server, package manager not found (apt-get/yum/apk)"
    else
        # Install ssh server
        eval "$SSH_INSTALL_COMMAND"
    fi
fi

# Generate server side keys
rm -f /etc/ssh/*key*
/usr/bin/ssh-keygen -A

# Set default root password if it exists
if [ -z "$SSH_PASS" ];
then
      echo "No default root password specified"
else
      echo "root:${SSH_PASS}" | chpasswd
fi

# Disable strict host checking
mkdir -p /root/.ssh
echo "StrictHostKeyChecking no" >> /root/.ssh/config
chmod 700 /root/.ssh
chmod 600 /root/.ssh/*

# Check if installation is done and launch ssh server
if [ -f $SSH_SERVER_EXEC_PATH ] ;
then
    mkdir -p /run/sshd && chmod 0755 /run/sshd
    
    sed -i '/PasswordAuthentication/d' /etc/ssh/sshd_config
    echo "PasswordAuthentication yes" >> /etc/ssh/sshd_config

    sed -i '/PermitRootLogin/d' /etc/ssh/sshd_config
    echo "PermitRootLogin yes" >> /etc/ssh/sshd_config

    # Pre-create a local (non-NFS) authorized_keys store so that AuthorizedKeysCommand
    # can serve keys even when the home directory is NFS-mounted with UID squashing or
    # group-write bits that sshd's StrictModes would otherwise reject.
    # The command serves the store only: sshd still reads ~/.ssh/authorized_keys itself,
    # with the StrictModes checks, so a key another user wrote there is not accepted.
    _CP_AUTH_KEYS_DIR="/var/run/cp_auth_keys"
    # An image committed before the commit removed the store may still hold the keys of other users:
    # keep only the run owner's ones, e.g. of this run before it was paused.
    # A plain loop: an image may have no "find". The names are compared as they are, not as patterns.
    for _cp_keys_entry in "$_CP_AUTH_KEYS_DIR"/* "$_CP_AUTH_KEYS_DIR"/.[!.]* "$_CP_AUTH_KEYS_DIR"/..?*; do
        { [ -e "$_cp_keys_entry" ] || [ -L "$_cp_keys_entry" ]; } || continue
        if [ -n "$OWNER" ] && [ "${_cp_keys_entry##*/}" = "$OWNER" ]; then
            continue
        fi
        rm -rf "$_cp_keys_entry"
    done
    mkdir -p "$_CP_AUTH_KEYS_DIR"
    chmod 755 "$_CP_AUTH_KEYS_DIR"
    if [ -n "$OWNER" ]; then
        mkdir -p "$_CP_AUTH_KEYS_DIR/$OWNER"
        chown "$OWNER" "$_CP_AUTH_KEYS_DIR/$OWNER"
        chmod 700 "$_CP_AUTH_KEYS_DIR/$OWNER"
        touch "$_CP_AUTH_KEYS_DIR/$OWNER/authorized_keys"
        chown "$OWNER" "$_CP_AUTH_KEYS_DIR/$OWNER/authorized_keys"
        chmod 600 "$_CP_AUTH_KEYS_DIR/$OWNER/authorized_keys"
    fi
    cat > /etc/ssh/fetch_auth_keys.sh << 'CP_FETCH_KEYS_EOF'
#!/bin/bash
user="${1//[^a-zA-Z0-9._-]/}"
[ -n "$user" ] || exit 1
cat "/var/run/cp_auth_keys/$user/authorized_keys" 2>/dev/null
CP_FETCH_KEYS_EOF
    chmod 755 /etc/ssh/fetch_auth_keys.sh
    sed -i '/AuthorizedKeysCommand\b/d' /etc/ssh/sshd_config
    sed -i '/AuthorizedKeysCommandUser/d' /etc/ssh/sshd_config
    echo "AuthorizedKeysCommand /etc/ssh/fetch_auth_keys.sh %u" >> /etc/ssh/sshd_config
    echo "AuthorizedKeysCommandUser root" >> /etc/ssh/sshd_config

    # Allow clients to be idle for 1 hour (30 sec * 120 times)
    CP_CAP_SSH_CLIENT_ALIVE_INTERVAL=${CP_CAP_SSH_CLIENT_ALIVE_INTERVAL:-30}
    sed -i '/ClientAliveInterval/d' /etc/ssh/sshd_config
    echo "ClientAliveInterval $CP_CAP_SSH_CLIENT_ALIVE_INTERVAL" >> /etc/ssh/sshd_config
    
    CP_CAP_SSH_CLIENT_ALIVE_COUNT_MAX=${CP_CAP_SSH_CLIENT_ALIVE_COUNT_MAX:-120}
    sed -i '/ClientAliveCountMax/d' /etc/ssh/sshd_config
    echo "ClientAliveCountMax $CP_CAP_SSH_CLIENT_ALIVE_COUNT_MAX" >> /etc/ssh/sshd_config

    eval "$SSH_SERVER_EXEC_PATH"
    echo "SSH server is started"
else
    echo "$SSH_SERVER_EXEC_PATH not found, ssh server will not be started"
fi

echo "------"
echo
######################################################


######################################################
log "Installing pipeline packages and code"
echo "-"
######################################################
CP_PIPE_COMMON_ENABLED=${CP_PIPE_COMMON_ENABLED:-"true"}
if check_pipe_common_install_needed; then
      if [ -z "$DISTRIBUTION_URL" ]; then
            echo "[ERROR] Distribution URL is not defined. Exiting"
            exit_init 1
      else
            cd $COMMON_REPO_DIR
            # Fixed setuptools version to be compatible with the pipe-common package: 81.0.0 is the last one with pkg_resources
            $CP_PYTHON_PATH -m pip install $CP_PIP_EXTRA_ARGS -I -q setuptools==81.0.0
            download_file ${DISTRIBUTION_URL}pipe-common.tar.gz
            _DOWNLOAD_RESULT=$?
            if [ "$_DOWNLOAD_RESULT" -ne 0 ];
            then
                  echo "[ERROR] Main repository download failed. Exiting"
                  exit_init "$_DOWNLOAD_RESULT"
            fi
            _INSTALL_RESULT=0
            tar xf pipe-common.tar.gz
            $CP_PYTHON_PATH -m pip install $CP_PIP_EXTRA_ARGS . -q -I
            _INSTALL_RESULT=$?
            if [ "$_INSTALL_RESULT" -ne 0 ];
            then
                  echo "[ERROR] Main repository install failed. Exiting"
                  exit_init "$_INSTALL_RESULT"
            fi
            cd -
      fi
fi
# Init path for shell scripts from common repository
if [ -d $COMMON_REPO_DIR/shell ]; then
    chmod +x $COMMON_REPO_DIR/shell/*
    export PATH=$PATH:$COMMON_REPO_DIR/shell
    if check_cp_cap CP_CAP_SUDO_ENABLE; then
        # Add common repo scripts to sudo PATH
        _SUDO_PATH="$(sudo printenv | grep -e "^PATH=")"
        _SUDO_PATH="${_SUDO_PATH#PATH=}"
        echo "Defaults        secure_path=\"$_SUDO_PATH:$COMMON_REPO_DIR/shell\"" >> /etc/sudoers.d/cpsudoers
    fi
fi

# Install pipe CLI
CP_PIPE_CLI_ENABLED=${CP_PIPE_CLI_ENABLED:-"true"}
if [ "$CP_PIPE_CLI_ENABLED" == "true" ]; then
      if [ "$CP_PIPELINE_CLI_FROM_DIST_TAR" ]; then
            install_pip_package PipelineCLI
      else
            log "Installing 'pipe' CLI"
            echo "-"
            CP_PIPELINE_CLI_BINARY_NAME="${CP_PIPELINE_CLI_BINARY_NAME:-pipe}"
            if [ "$CP_PIPELINE_CLI_BINARY_NAME" == "pipe-el6" ]; then
                  echo "[WARN] The pipe-el6 build of the 'pipe' CLI (CentOS 6) is no longer published, the 'pipe' build is installed instead. It needs glibc 2.17 or later"
                  CP_PIPELINE_CLI_BINARY_NAME="pipe"
            fi
            download_file "${DISTRIBUTION_URL}${CP_PIPELINE_CLI_BINARY_NAME}"
            if [ $? -ne 0 ]; then
                  echo "[ERROR] 'pipe' CLI download failed. Exiting"
                  exit_init 1
            fi

            # Clean any known locations, where previous verssion of the pipe might reside (E.g. committed by the user)
            rm -f /bin/pipe
            rm -f /usr/bin/pipe
            rm -f /usr/local/bin/pipe
            rm -f /sbin/pipe
            rm -f /usr/sbin/pipe
            rm -f /usr/local/sbin/pipe
            rm -f ${CP_USR_BIN}/pipe

            # Install into the PATH locationse
            cp pipe /usr/bin/
            cp pipe ${CP_USR_BIN}/
            chmod +x /usr/bin/pipe ${CP_USR_BIN}/pipe
            rm -f pipe
      fi
fi

# Install FS Browser
if [ ! -z "$CP_SENSITIVE_RUN" ]; then
      echo "Run is sensitive, FSBrowser will not be installed"
elif [ "$CP_FSBROWSER_ENABLED" == "true" ]; then
      log "Setup FSBrowser"
      echo "-"

      echo "Installing fsbrowser"
      CP_FSBROWSER_NAME=${CP_FSBROWSER_NAME:-fsbrowser.tar.gz}

      download_file "${DISTRIBUTION_URL}${CP_FSBROWSER_NAME}"
      if [ $? -ne 0 ]; then
            echo "[ERROR] Unable to install FSBrowser"
            exit_init 1
      fi

      rm -f /bin/fsbrowser
      rm -f /usr/bin/fsbrowser
      rm -f /usr/local/bin/fsbrowser
      rm -f /sbin/fsbrowser
      rm -f /usr/sbin/fsbrowser
      rm -f /usr/local/sbin/fsbrowser

      tar -xf "$CP_FSBROWSER_NAME" -C ${CP_USR_BIN}/
      rm -f "$CP_FSBROWSER_NAME"

      CP_FSBROWSER_BIN=${CP_USR_BIN}/fsbrowser-cli/fsbrowser-cli
      if [ -f "$CP_FSBROWSER_BIN" ]; then
            ln -sf $CP_FSBROWSER_BIN $CP_USR_BIN/fsbrowser
            ln -sf $CP_FSBROWSER_BIN /usr/bin/fsbrowser
      fi

      fsbrowser_setup "$REPO_REVISION" "$RESUMED_RUN"
      echo "------"
      echo
fi


# Install gpustat
if [ "$CP_GPUSTAT_ENABLED" != "false" ]; then
      log "Setup gpustat"
      echo "-"

      echo "Installing gpustat"
      CP_GPUSTAT_NAME=${CP_GPUSTAT_NAME:-gpustat.tar.gz}

      download_file "${DISTRIBUTION_URL}${CP_GPUSTAT_NAME}"
      if [ $? -ne 0 ]; then
            echo "[ERROR] Unable to download gpustat"
            exit_init 1
      fi

      CP_GPUSTAT_INSTALL_DIR=${CP_GPUSTAT_INSTALL_DIR:-${CP_USR_BIN}/gpustat-dist}
      rm -rf $CP_GPUSTAT_INSTALL_DIR
      rm -rf /tmp/gpustat
      tar -xf "$CP_GPUSTAT_NAME" -C /tmp
      rm -f "$CP_GPUSTAT_NAME"
      mv /tmp/gpustat $CP_GPUSTAT_INSTALL_DIR

      rm -f /usr/bin/gpustat
      rm -f /usr/bin/gpustat-web
      CP_GPUSTAT_BIN=$CP_GPUSTAT_INSTALL_DIR/cli/cli
      if [ -f "$CP_GPUSTAT_BIN" ]; then
            ln -sf $CP_GPUSTAT_BIN $CP_USR_BIN/gpustat
            ln -sf $CP_GPUSTAT_BIN /usr/bin/gpustat
      fi
      CP_GPUSTAT_WEB_BIN=$CP_GPUSTAT_INSTALL_DIR/app/app
      if [ -f "$CP_GPUSTAT_WEB_BIN" ]; then
            ln -sf $CP_GPUSTAT_WEB_BIN $CP_USR_BIN/gpustat-web
            ln -sf $CP_GPUSTAT_WEB_BIN /usr/bin/gpustat-web
      fi
      echo "gpustat installation done" 

      if [ -z "$cluster_role" ] || [ "$cluster_role" = "master" ]; then
            if check_installed "nvidia-smi"; then
                  echo "Starting gpustat server for GPU as a background thread. See /var/log/gpustat-gpu.log"
                  nohup gpustat_setup --home-dir $CP_GPUSTAT_INSTALL_DIR \
                                      --port "${CP_GPUSTAT_PORT_GPU:-8092}" \
                                      --type gpu \
                                      --multi-host > /var/log/gpustat-gpu.log 2>&1 &
            fi
            if [ "$CP_GPUSTAT_ENABLED_SCHEDULERS" != "false" ]; then
                  if check_cp_cap "CP_CAP_SGE"; then
                        echo "Starting gpustat server for SGE as a background thread. See /var/log/gpustat-sge.log"
                        nohup gpustat_setup --home-dir $CP_GPUSTAT_INSTALL_DIR \
                                          --port "${CP_GPUSTAT_PORT_SGE:-8093}" \
                                          --type sge > /var/log/gpustat-sge.log 2>&1 &
                  fi
                  if check_cp_cap "CP_CAP_SLURM"; then
                        echo "Starting gpustat server for SLURM as a background thread. See /var/log/gpustat-slurm.log"
                        nohup gpustat_setup --home-dir $CP_GPUSTAT_INSTALL_DIR \
                                          --port "${CP_GPUSTAT_PORT_SLURM:-8094}" \
                                          --type slurm > /var/log/gpustat-slurm.log 2>&1 &
                  fi
                  if check_cp_cap "CP_CAP_KUBE"; then
                        echo "Starting gpustat server for KUBE as a background thread. See /var/log/gpustat-kube.log"
                        nohup gpustat_setup --home-dir $CP_GPUSTAT_INSTALL_DIR \
                                          --port "${CP_GPUSTAT_PORT_KUBE:-8095}" \
                                          --type kube > /var/log/gpustat-kube.log 2>&1 &
                  fi
            fi
      else
            echo "Will not run the gpustat server for a non-master node"
      fi
      echo "------"
      echo
fi

######################################################
log "Setting up Gitlab credentials"
echo "-"
######################################################
set_git_credentials

_GIT_CREDS_RESULT=$?

if [ ${_GIT_CREDS_RESULT} -ne 0 ];
then
    echo "Failed to get user's Gitlab credentials"
fi
echo "------"

# check whether we shall get code from repository before executing a command or not
if [ -z "$GIT_REPO" ] ;
then
      echo "GIT_REPO is not defined, skipping clone"
elif  [ "$RESUMED_RUN" == true ] ;
then
      echo "Skipping pipeline repository clone for a resumed run"
else
      # clone current pipeline repo
      clone_repository $GIT_REPO $SCRIPTS_DIR 3 10
      _CLONE_RESULT=$?
      if [ "$_CLONE_RESULT" -ne 0 ];
      then
            echo "[ERROR] Pipeline repository clone failed. Exiting"
            exit_init "$_CLONE_RESULT"
      fi
      cd $SCRIPTS_DIR

      if [ -z "$BRANCH" ]
      then
            git -c http.sslVerify=false checkout $REPO_REVISION -q
      else
            git -c http.sslVerify=false checkout -b $BRANCH $REPO_REVISION -q
      fi
      cd -
fi

# Apply MAC/networking tweaks if requested
change_mac

echo "------"
echo
######################################################


######################################################
log "Setting up general motd config"
echo "-"
######################################################
motd_setup init

if [ "$CP_SENSITIVE_RUN" == "true" ]; then
      motd_setup add "WARNING: Sensitive data is mounted
This applies a number of restrictions:
* No Internet access
* All the data storages are available in a read-only mode
* You are not allowed to extract the data from the job's filesystem"
fi

echo "------"
echo
######################################################



######################################################
log "Getting data storage rules"
echo "-"
######################################################

# Get rules using pipe_storage_rules command and store to $RUN_DIR/config/storage_rules.json folder
DATA_STORAGE_RULES_PATH=$CONFIG_DIR/storage_rules.json
DATA_STORAGE_RULES=$(pipe_storage_rules)
# Check if storage_rules.json is empty, if so - print warning that no data will be downloaded
if [ "$DATA_STORAGE_RULES" ]; 
then
      echo "Data storage rules retrieved, stored in ${DATA_STORAGE_RULES_PATH}"
      echo "${DATA_STORAGE_RULES}"
      echo $DATA_STORAGE_RULES > $DATA_STORAGE_RULES_PATH
else
      echo "No data storage rules defined, if any remote output path is specified - data will not be uploaded"
fi

echo "------"
echo
######################################################


######################################################
log "Checking if cluster configuration is needed"
echo "-"
######################################################

export CP_CAP_SCRIPTS_DIR="${SHARED_FOLDER}/cap_scripts"
export CLOUD_PIPELINE_NODE_CORES=$(nproc)

TOTAL_NODES=$(($node_count+1))
export CLOUD_PIPELINE_CLUSTER_CORES=$(($CLOUD_PIPELINE_NODE_CORES * $TOTAL_NODES))

# Check if this is a cluster master run 
_SETUP_RESULT=0
if [ "$cluster_role" = "master" ] && ([ ! -z "$node_count" ] && (( "$node_count" > 0 )) || [ "$CP_CAP_AUTOSCALE" = "true" ]);
then
    setup_nfs_if_required
    mount_nfs_if_required "$RUN_ID"

    # Check for requested cloud pipeline cluster capabilities
    cp_cap_publish

    echo "Waiting for cluster of $node_count nodes"
    ssh_setup_global_keys
    cluster_setup_workers "$node_count"
    _SETUP_RESULT=$?

elif [ "$cluster_role" = "worker" ] && [ "$parent_id" ];
then
    setup_nfs_if_required
    mount_nfs_if_required "$parent_id"
    cluster_setup_client "$parent_id" "$SHARED_FOLDER"
    _SETUP_RESULT=$?
elif [ -z "$cluster_role" ] || [ "$cluster_role" = "master" ];
then 
      # If this is a common run (not a cluster - still publish scripts for CAPs)
      export cluster_role="master"
      cp_cap_publish

      ssh_setup_global_keys
fi

if [ "$_SETUP_RESULT" -ne 0 ];
then
    echo "[ERROR] Cluster setup failed. Exiting"
    exit_init "$_SETUP_RESULT"
fi

if [ "${OWNER}" ] && [ -d /root/.ssh ]; then
    rm -rf /home/${OWNER}/.ssh && \
    mkdir -p /home/${OWNER}/.ssh && \
    cp /root/.ssh/* /home/${OWNER}/.ssh/ && \
    chown -R ${OWNER} /home/${OWNER}/.ssh
    ssh_fix_permissions /home/${OWNER}/.ssh
    echo "Passworldess SSH for ${OWNER} is configured"
else
    echo "[ERROR] Failed to configure passworldess SSH for \"${OWNER}\""
fi
# Double check that root's SSH permissions are correct
ssh_fix_permissions /root/.ssh

echo "------"
echo
######################################################



######################################################
# Setup cluster users sharing if required
######################################################

log "Setup cluster users sharing"
echo "-"

if check_cp_cap CP_CAP_SHARE_USERS; then
    "$CP_PYTHON_PATH" "$COMMON_REPO_DIR/scripts/configure_shared_users.py"
else
    echo "Cluster users sharing is not requested"
fi

echo "------"
echo
######################################################



######################################################
# Setup users synchronization if required
######################################################

log "Setup users synchronization"
echo "-"

if check_cp_cap CP_CAP_SYNC_USERS; then
    nohup "$CP_PYTHON_PATH" "$COMMON_REPO_DIR/scripts/sync_users.py" &
else
    echo "Users synchronization is not requested"
fi

echo "------"
echo
######################################################



CP_DATA_LOCALIZATION_ENABLED=${CP_DATA_LOCALIZATION_ENABLED:-"true"}
if [ "$CP_DATA_LOCALIZATION_ENABLED" == "true" ]; then
      if [ "$RESUMED_RUN" == true ]; then
            echo "Skipping data localization for resumed run"
      else
            ######################################################
            log "Checking if remote data needs localizing"
            echo "-"
            ######################################################
            LOCALIZATION_TASK_NAME="InputData"
            INPUT_ENV_FILE=${RUN_DIR}/input-env.txt

            upload_inputs "${INPUT_ENV_FILE}" "${LOCALIZATION_TASK_NAME}"

            if [ $? -ne 0 ]; then
                  echo "Failed to upload input data"
                  exit_init 1
            fi
            echo

            [ -f "${INPUT_ENV_FILE}" ] && source "${INPUT_ENV_FILE}"

            ######################################################
            log "Checking if any data is defined by the config files and shall be localized"
            echo "-"
            ######################################################
            localize_inputs_from_files "${LOCALIZATION_TASK_NAME}"
            if [ $? -ne 0 ]; then
                  echo "Failed to localize data from the config files"
                  if [ "$CP_LOCALIZE_FROM_FILES_KEEP_JOB_ON_FAILURE" == "true" ]; then
                        echo "--> It is requested to continue running on config files based localization failure"
                  else
                        exit_init 1
                  fi
            fi
            echo
      fi
fi
echo "------"
echo
######################################################


######################################################
log "Setting up Gitlab credentials"
echo "-"
######################################################
set_git_credentials

_GIT_CREDS_RESULT=$?

if [ ${_GIT_CREDS_RESULT} -ne 0 ];
then
    echo "Failed to get user's Gitlab credentials"
fi
echo "------"
######################################################

MOUNT_GIT_TASK_NAME="MountRepository"
GITFS_INSTALL=0

PIPELINE_MOUNT=${REPOSITORY_MOUNT}/${PIPELINE_NAME}

command -v gitfs >/dev/null 2>&1 && { GITFS_INSTALL=1;  };

if [ $GITFS_INSTALL -ne 0 ] && [ ! -z "$GIT_REPO" ];
then
    $CP_PYTHON_PATH $COMMON_REPO_DIR/scripts/check_pipeline_permission.py --pipeline_id ${PIPELINE_ID} --permission 'WRITE'
    _IS_ALLOWED=$?
    if [ $_IS_ALLOWED -ne 0 ];
    then
        pipe_log_info "User is not allowed to modify GIT repository." $MOUNT_GIT_TASK_NAME
    else
        pipe_log_info "GitFs is installed. Will try to mount git repository." $MOUNT_GIT_TASK_NAME
        mkdir -p ${PIPELINE_MOUNT}
        gitfs  "$GIT_REPO" "${PIPELINE_MOUNT}" -o log=${LOG_DIR}/gitfs.log,allow_other=true
        _MOUNT_RESULT=$?
        if [ $_MOUNT_RESULT -ne 0 ];
            then
                pipe_log_warn "[WARNING]. Failed to mount GIT repo to ${PIPELINE_MOUNT}" $MOUNT_GIT_TASK_NAME
            else
                pipe_log_success "Mounted git repository to ${PIPELINE_MOUNT}" $MOUNT_GIT_TASK_NAME
        fi
    fi
fi


######################################################
log "Store allowed environment variables to /etc/profile for further reuse when SSHing"
echo "-"
######################################################

export CP_ENV_FILE_TO_SOURCE="${CP_ENV_FILE_TO_SOURCE:-/etc/cp_env.sh}"
export CP_USER_ENV_FILE_TO_SOURCE="${CP_USER_ENV_FILE_TO_SOURCE:-/etc/cp_env_user.sh}"

# Clean all previous saved envs, e.g. if container was committed
rm -f $CP_ENV_FILE_TO_SOURCE $CP_USER_ENV_FILE_TO_SOURCE

for var in $(compgen -e)
do
	if    [ ${#var} -lt 2 ] || \
            [[ "$var" == "SECURE_ENV_VARS" ]] || \
            [[ "$var" == "KUBERNETES_"* ]] || \
            [[ "$var" == "EDGE_SERVICE_"* ]] || \
            [[ "$var" == "HOME" ]] || \
            [[ "$var" == "PWD" ]] || \
            [[ "$var" == "AWSACCESSKEYID" ]] || \
            [[ "$var" == "AWSSECRETACCESSKEY" ]] || \
            [[ "$var" == "CP_ACCOUNT_ID_"* ]] || \
            [[ "$var" == "CP_ACCOUNT_KEY_"* ]] || \
            [[ "$var" == "CP_CREDENTIALS_FILE_CONTENT_"* ]] || \
            [[ $SECURE_ENV_VARS == *"$var"* ]]; then
		continue
	fi
      _var_value="\"${!var}\""
      if [[ "$var" == "PATH" ]]; then
            _var_value="\"${!var}:\${$var}\""
      fi
	echo "export $var=$_var_value" >> $CP_ENV_FILE_TO_SOURCE
done

# Read attributes from the user profile and append them to the global env file
env_setup_user_profile "$CP_USER_ENV_FILE_TO_SOURCE"
if [ $? -eq 0 ]; then
      source "$CP_USER_ENV_FILE_TO_SOURCE"
      cat "$CP_USER_ENV_FILE_TO_SOURCE" >> $CP_ENV_FILE_TO_SOURCE
fi

_CP_ENV_SOURCE_COMMAND="source $CP_ENV_FILE_TO_SOURCE"
_CP_ENV_SUDO_ALIAS="alias sudo='sudo -E'"

sed -i "\|$_CP_ENV_SOURCE_COMMAND|d" /etc/profile
echo "$_CP_ENV_SOURCE_COMMAND" >> /etc/profile

sed -i "\|$_CP_ENV_SUDO_ALIAS|d" /etc/profile
echo "$_CP_ENV_SUDO_ALIAS" >> /etc/profile

# All ulimits are configured in update_user_limits procedure
sed -i "\|ulimit|d" /etc/profile

# umask may be present in the existing file, so we are replacing it the updated value
sed -i "s/umask [[:digit:]]\+/$_CP_ENV_UMASK/" /etc/profile

_GLOBAL_BASHRC_PATHS=()

if [ -f "/etc/bash.bashrc" ]; then
    _GLOBAL_BASHRC_PATHS=("${_GLOBAL_BASHRC_PATHS[@]}" "/etc/bash.bashrc")
fi

if [ -f "/etc/bashrc" ]; then
    _GLOBAL_BASHRC_PATHS=("${_GLOBAL_BASHRC_PATHS[@]}" "/etc/bashrc")
fi

if [ ! -f "/etc/bash.bashrc" ] && [ ! -f "/etc/bashrc" ]; then
    _GLOBAL_BASHRC_PATHS=("${_GLOBAL_BASHRC_PATHS[@]}" "/etc/bash.bashrc")
    touch "/etc/bash.bashrc"
    echo >> "/etc/bash.bashrc"
    ln -s "/etc/bash.bashrc" "/etc/bashrc"
fi

for _GLOBAL_BASHRC_PATH in "${_GLOBAL_BASHRC_PATHS[@]}"
do
    sed -i "s/umask [[:digit:]]\+/$_CP_ENV_UMASK/" "$_GLOBAL_BASHRC_PATH"
    sed -i "1i$_CP_ENV_UMASK" "$_GLOBAL_BASHRC_PATH"

    # All ulimits are configured in update_user_limits procedure
    sed -i "\|ulimit|d" "$_GLOBAL_BASHRC_PATH"

    sed -i "\|$_CP_ENV_SOURCE_COMMAND|d" "$_GLOBAL_BASHRC_PATH"
    sed -i "1i$_CP_ENV_SOURCE_COMMAND\n" "$_GLOBAL_BASHRC_PATH"

    sed -i "\|$_CP_ENV_SUDO_ALIAS|d" "$_GLOBAL_BASHRC_PATH"
    sed -i "1i$_CP_ENV_SUDO_ALIAS" "$_GLOBAL_BASHRC_PATH"
done

echo "Finished setting environment variables to /etc/profile"

echo "------"
echo
######################################################


######################################################
log "Checking if remote data storages shall be mounted"
echo "------"
######################################################
MOUNT_DATA_STORAGES_TASK_NAME="MountDataStorages"
DATA_STORAGE_MOUNT_ROOT="${CP_STORAGE_MOUNT_ROOT_DIR:-/cloud-data}"
CP_DATA_STORAGE_MOUNT_KEEP_JOB_ON_FAILURE=${CP_DATA_STORAGE_MOUNT_KEEP_JOB_ON_FAILURE:-true}

echo "Cleaning any data in common storage mount point directory: ${DATA_STORAGE_MOUNT_ROOT}"
rm -Rf $DATA_STORAGE_MOUNT_ROOT
create_sys_dir $DATA_STORAGE_MOUNT_ROOT
if ! mount_storages $DATA_STORAGE_MOUNT_ROOT $TMP_DIR $MOUNT_DATA_STORAGES_TASK_NAME; then
    if check_cp_cap CP_DATA_STORAGE_MOUNT_KEEP_JOB_ON_FAILURE; then
        echo "--> It is requested to continue running on storage mount failure"
    else
        exit_init 1
    fi
fi

echo "------"
echo
######################################################


######################################################
log "Create restriction wrappers"
echo "-"
######################################################

initialise_wrappers "$CP_RESTRICTING_PACKAGE_MANAGERS" "package_manager_restrictor" "$CP_USR_BIN"

if [[ "$CP_ALLOWED_MOUNT_TRANSFER_SIZE" ]]
then
    MOUNTED_PATHS=$(list_storage_mounts "$DATA_STORAGE_MOUNT_ROOT")
    initialise_wrappers "cp,mv" "transfer_restrictor \"$MOUNTED_PATHS\" \"$DATA_STORAGE_MOUNT_ROOT\"" "$CP_USR_BIN"
fi

echo "export PATH=\"$CP_USR_BIN:\${PATH}\"" >> "$CP_ENV_FILE_TO_SOURCE"

echo "Finished creating restriction wrappers"

echo "------"
echo
######################################################


######################################################
log "Symlink common locations for OWNER and root"
echo "-"
######################################################

if [ "$OWNER" ] && [ "$OWNER_HOME" ] && [ $_OWNER_CONFIGURED -ne 0 ]
then
      symlink_common_locations "$OWNER" "$OWNER_HOME"
      # Just double check the permissions for the OWNER on the OWNER_HOME
      user_create_home "$OWNER" "$OWNER_HOME"
else
      echo "Owner $OWNER account is not configured, no symlinks will be created"
fi

# Symlink for root as well
symlink_common_locations "root" "/root"

echo "------"
echo
######################################################



######################################################
log "Setup personal SSH keys"
echo "-"
######################################################

if [ "$OWNER" ]
then
      ssh_setup_personal_keys
else
      echo "Owner $OWNER account is not set, personal SSH keys will NOT be configured"
fi

echo "------"
echo
######################################################



######################################################
# Setup native DinD
######################################################

log "Setup DinD (native)"
echo "-"

# DinD container mode is set for all cluster nodes via cp_cap_publish
# as the $CP_CAP_DIND_CONTAINER parameter will not be available for workers
# Same approach as for SGE
if [ "$CP_CAP_DIND_NATIVE" == "true" ] && check_installed "docker"; then
      _DIND_DEPS_INSTALL_COMMAND=
      get_install_command_by_current_distr _DIND_DEPS_INSTALL_COMMAND "ltdl"
      eval "$_DIND_DEPS_INSTALL_COMMAND"
      # Skipping registry certificate configuration for the "native" mode as is shall be inherited from the host node
      docker_setup_credentials --skip-cert
else
    echo "DinD (native) configuration is not requested"
fi

######################################################


######################################################
# Setup systemd if required
######################################################

log "Setup Systemd"
echo "-"

# Force SystemD capability if the Kubernetes is requested
if ( check_cp_cap "CP_CAP_SYSTEMD_CONTAINER" || check_cp_cap "CP_CAP_KUBE" ) \
    && check_installed "systemctl" && \
    ( [ "$CP_OS" == "centos" ] || [ "$CP_OS" == "rocky" ] || [ "$CP_OS" == "rhel" ] ); then

        # Make sure sysctl is available
        _SYSCTL_INSTALL_COMMAND=
        get_install_command_by_current_distr _SYSCTL_INSTALL_COMMAND "procps"
        eval "$_SYSCTL_INSTALL_COMMAND"

        _SYSTEMCTL_STATUS=$(systemctl &> /dev/null; $?)
        if [ "$_SYSTEMCTL_STATUS" -eq 0 ]; then
            echo "Systemd already active, skipping installation"
        else
            _CONTAINER_DOCKER_ENV_EXPORTING="export container=docker"
            _IGNORING_CHROOT_ENV_EXPORTING="export SYSTEMD_IGNORE_CHROOT=1"
            _REMOVING_SYSTEMD_UNIT_PROBLEM_FILES_COMMAND='(cd /lib/systemd/system/sysinit.target.wants/; \
            for i in *; do \
              [ $i == systemd-tmpfiles-setup.service ] || rm -f $i; \
            done); \
            rm -f /lib/systemd/system/multi-user.target.wants/*;\
            rm -f /etc/systemd/system/*.wants/*;\
            rm -f /lib/systemd/system/local-fs.target.wants/*; \
            rm -f /lib/systemd/system/sockets.target.wants/*udev*; \
            rm -f /lib/systemd/system/sockets.target.wants/*initctl*; \
            rm -f /lib/systemd/system/basic.target.wants/*;\
            rm -f /lib/systemd/system/anaconda.target.wants/*;'

            echo $_CONTAINER_DOCKER_ENV_EXPORTING >> /etc/cp_env.sh
            eval "$_CONTAINER_DOCKER_ENV_EXPORTING"
            echo $_IGNORING_CHROOT_ENV_EXPORTING >> /etc/cp_env.sh
            eval "$_IGNORING_CHROOT_ENV_EXPORTING"
            eval "$_REMOVING_SYSTEMD_UNIT_PROBLEM_FILES_COMMAND"
            /usr/lib/systemd/systemd --system &

            # This directory does not exist by default
            # If it is missing - systemctl will throw "Failed to get D-Bus connection: Operation not permitted"
            # See: https://serverfault.com/a/925694
            mkdir /run/systemd/system
        fi
else
    echo "Systemd is not requested, skipping installation"
fi

######################################################



######################################################
# Setup "modules" support
######################################################

log "Setup Environment Modules support"
echo "-"

if [ "$CP_CAP_MODULES" == "true" ]; then
      modules_setup
      source /etc/profile.d/modules.sh
else
    echo "Environment Modules support is not requested"
fi

######################################################

######################################################
# Setup NoMachine
######################################################

log "Setup NoMachine environment"
echo "-"

if [ "$CP_CAP_DESKTOP_NM" == "true" ]; then
      nomachine_setup
else
    echo "NoMachine support is not requested"
fi

######################################################

######################################################
# Setup Nice DCV
######################################################

log "Setup NICE DCV environment"
echo "-"

if [ "$CP_CAP_DCV" == "true" ]; then
      nice_dcv_setup
else
    echo "Nice DCV support is not requested"
fi

######################################################

######################################################
# Setup "EFA" support
######################################################

log "Check if AWS EFA support is needed"
echo "-"
if [ "$CP_CAP_EFA_ENABLED" == "true" ]; then
    echo "EFA support is requested, proceeding with installation..."
    _LSPCI_INSTALL_COMMAND=
    get_install_command_by_current_distr _LSPCI_INSTALL_COMMAND "pciutils"
    eval "$_LSPCI_INSTALL_COMMAND"
    if [ `lspci | grep -E "EFA|efa|Elastic Fabric Adapter" | wc -l` -gt 0 ]; then
          efa_setup
    else
        echo "AWS EFA device cannot be found, drivers won't be installed"
    fi
else
    echo "EFA support is not requested"
fi

######################################################

######################################################
# Setup "Singularity" support
######################################################

log "Setup Singularity support"
echo "-"

if [ "$CP_CAP_SINGULARITY" == "true" ]; then
      singularity_setup
else
      echo "Singularity support is not requested"
fi

######################################################

######################################################
# Setup "Apptainer" support
######################################################

log "Setup Apptainer support"
echo "-"

# After Singularity: apptainer_setup leaves the "singularity" command to it, if both are requested
if [ "$CP_CAP_APPTAINER" == "true" ]; then
      apptainer_setup
else
      echo "Apptainer support is not requested"
fi

######################################################


######################################################
# Install additional packages
######################################################

log "Install additional packages"
echo "-"

if [ "$CP_PIPE_COMMON_ENABLED" != "false" ]; then
      EXTRA_PKG_INSTALL_COMMAND=
      EXTRA_PKG_DISTRO_INSTALL_COMMAND=
      if [ "$CP_CAP_EXTRA_PKG" ]; then
            get_install_command_by_current_distr EXTRA_PKG_INSTALL_COMMAND "$CP_CAP_EXTRA_PKG"
      fi
      if ([ "$CP_OS" == "centos" ] || [ "$CP_OS" == "rocky" ] || [ "$CP_OS" == "rhel" ]) && [ "$CP_CAP_EXTRA_PKG_RHEL" ]; then
            get_install_command_by_current_distr EXTRA_PKG_DISTRO_INSTALL_COMMAND "$CP_CAP_EXTRA_PKG_RHEL"
      elif ([ "$CP_OS" == "debian" ] || [ "$CP_OS" == "ubuntu" ]) && [ "$CP_CAP_EXTRA_PKG_DEB" ]; then
            get_install_command_by_current_distr EXTRA_PKG_DISTRO_INSTALL_COMMAND "$CP_CAP_EXTRA_PKG_DEB"
      fi

      if [ "$EXTRA_PKG_INSTALL_COMMAND" ]; then
            echo "Installing COMMON extra packages: $CP_CAP_EXTRA_PKG"
            eval "$EXTRA_PKG_INSTALL_COMMAND"
      fi

      if [ "$EXTRA_PKG_DISTRO_INSTALL_COMMAND" ]; then
            echo "Installing extra packages for ${CP_OS}: ${CP_CAP_EXTRA_PKG_RHEL}${CP_CAP_EXTRA_PKG_DEB}"
            eval "$EXTRA_PKG_DISTRO_INSTALL_COMMAND"
      fi
else
      echo "CP_PIPE_COMMON_ENABLED is set to false, no extra packages will be installed to speed up the init process"
fi

######################################################

######################################################
# Enable NFS observer
######################################################

log "Setup NFS events observer"
echo "-"

if [ "$CP_CAP_NFS_MNT_OBSERVER_DISABLED" == "true" ]; then
    echo "NFS events observer is not requested"
elif [ "$CP_SENSITIVE_RUN" == "true" ]; then
    echo "NFS event watching is disabled for sensitive runs"
else
    inotify_watchers=${CP_CAP_NFS_MNT_OBSERVER_RUN_WATCHERS:-65535}
    sysctl -w fs.inotify.max_user_watches=$inotify_watchers
    sysctl -w fs.inotify.max_queued_events=$((inotify_watchers*2))
    nohup $CP_PYTHON_PATH -u $COMMON_REPO_DIR/scripts/watch_mount_shares.py 1>/dev/null 2> $LOG_DIR/.nohup.nfswatcher.log &
fi

######################################################

######################################################
# Enable API_TOKEN refresher
######################################################

log "Setup API_TOKEN refresher"
echo "-"

if [ "$CP_API_TOKEN_REFRESHER_DISABLED" == "true" ]; then
    echo "API_TOKEN refresh is not requested"
else
    nohup $CP_PYTHON_PATH -u $COMMON_REPO_DIR/scripts/token_expiration_refresher.py &> $LOG_DIR/.nohup.token.refresher.log &
fi

######################################################


######################################################
# Enable mount restrictor
######################################################

log "Setup mount restrictor"
echo "-"

if [ "$CP_MOUNT_RESTRICTOR_DISABLED" != "true" ]; then
      initialise_wrappers "mount" "mount_restrictor" "$CP_USR_BIN"
fi

######################################################


######################################################
# Custom shells
######################################################

log "Setup custom shells"
echo "-"

if [ "$CP_CAP_SHELL_LIST" ]; then
      custom_shells_setup "$CP_CAP_SHELL_LIST"
fi


######################################################

######################################################
log "Executing task"
echo "-"
######################################################

# If any of those exist - it may prevent users to connect via SSH
rm -f /{var/run,etc,run}/nologin

# Check whether there are any capabilities init scripts available and execute them before main SCRIPT
if [ "$CP_CAP_DELAY_SETUP" != "true" ]; then
      cp_cap_init
fi

# Configure docker wrapper
if check_cp_cap CP_CAP_DIND_CONTAINER && ! check_cp_cap CP_CAP_DIND_CONTAINER_NO_VARS
then
    DEFAULT_ENV_FILE="/etc/docker/default.env.file"
    pipe_get_preference "launch.dind.container.vars" | tr ',' '\n' > "$DEFAULT_ENV_FILE"
    initialise_wrappers "docker" "docker_wrapper \"$DEFAULT_ENV_FILE\"" "$CP_USR_BIN"
fi

echo "Prepare profile credentials"
$CP_PYTHON_PATH $COMMON_REPO_DIR/scripts/profiles_credentials_writer.py --script-path=$COMMON_REPO_DIR/scripts/credentials_process.py --python-path=$CP_PYTHON_PATH --config-file=$HOME/.aws/config --log-dir=$LOG_DIR 1>/dev/null 2>$LOG_DIR/profile.credentials.writer.log
_PROFILE_CREDENTIALS_WRITER_RESULT=$?
if [ "$_PROFILE_CREDENTIALS_WRITER_RESULT" -ne 0 ];
then
      echo "[ERROR] Failed to write profile credentials"
fi

# As some environments do not support "sleep infinity" command - it is substituted with "sleep 10000d"
SCRIPT="${SCRIPT/sleep infinity/sleep 10000d}"

# Execute task and get result exit code
if [ ! -d "$ANALYSIS_DIR" ]; then
      mkdir -p "$ANALYSIS_DIR"
fi
cd $ANALYSIS_DIR
echo "CWD is now at $ANALYSIS_DIR"

# Apply the "custom fixes" script, which contains very specific modifications to fix the docker images
# This is used, when we don't want to fix some issue on a docker-per-docker basis
custom_fixes

# Setup custom capabilities, defined by the user (see https://github.com/epam/cloud-pipeline/issues/2234)
custom_cap_setup

# Tell the environment that initilization phase is finished and a source script is going to be executed
pipe_log SUCCESS "Environment initialization finished" "InitializeEnvironment"

echo "Command text:"
echo "${SCRIPT}"

if [ ! -z "${CP_EXEC_TIMEOUT}" ] && [ "${CP_EXEC_TIMEOUT}" -gt 0 ];
then
  timeout ${CP_EXEC_TIMEOUT}m bash -c "${SCRIPT}"
  CP_EXEC_RESULT=$?
  if [ $CP_EXEC_RESULT -eq 124 ];
  then
    echo "Timeout was elapsed"
  fi
else
  bash -c "${SCRIPT}"
  CP_EXEC_RESULT=$?
fi

if [ "$CP_EXEC_RESULT" != "0" ]; then
    exit_exec "$CP_EXEC_RESULT"
fi

echo "------"
echo
######################################################





######################################################
log "Finalizing execution"
echo "-"
######################################################

# clear mounted GIT repo
if [ ${GITFS_INSTALL} -ne 0 ] && [ ! -z "${GIT_REPO}" ];
then
    umount -l ${PIPELINE_MOUNT}
fi


echo "Check if output vars exist and upload data to remote"
FINALIZATION_TASK_NAME="OutputData"

CP_OUTPUTS_RESULT=0
if [[ -s $DATA_STORAGE_RULES_PATH ]] && [[ ! -z "$(ls -A ${ANALYSIS_DIR})" ]];
then 
      download_outputs $DATA_STORAGE_RULES_PATH $FINALIZATION_TASK_NAME
      CP_OUTPUTS_RESULT=$?
else
      echo "No data storage rules defined, skipping ${FINALIZATION_TASK_NAME} step"
fi

if [ "$CP_CAP_RECOVERY_MODE_TERM" != "sleep" ]; then
    # It may happen that the shared filesystem may cause a job to "hang" indefinitely
    # even if the script has exited. To address this, tag the run as completed and then API
    # will watch for it in ResourceMonitoringManager.processStuckRuns and terminate it if it was configured
    mark_run_as_completed
fi

if [ "$CP_CAP_KEEP_FAILED_RUN" ] && \
   ( ! ([ $CP_EXEC_RESULT -eq 0 ] || [ $CP_EXEC_RESULT -eq 124 ]) || \
   [ $CP_OUTPUTS_RESULT -ne 0 ]); then
      echo "Script execution has failed or the outputs were not tansferred. The job will keep running for $CP_CAP_KEEP_FAILED_RUN"
      sleep $CP_CAP_KEEP_FAILED_RUN
      echo "Failure waiting timeout has been reached, proceeding with the cleanup and termination"
fi

if ! check_cp_cap "CP_CAP_SKIP_UMOUNT" && check_installed "umount"; then
      CP_CAP_UMOUNT_TYPES="${CP_CAP_UMOUNT_TYPES:-cifs,fuse,nfs,nfs4,lustre}"
      echo "Unmounting all storage mounts"
      umount -t "$CP_CAP_UMOUNT_TYPES" -lfa
      echo "Finished unmounting process"
fi

if [ "$SINGLE_RUN" = true ] && [ "$cluster_role_type" != "additional" ]; then
    echo "Cleaning any data in a runs root directory at ${RUNS_ROOT}"
    rm -Rf $RUNS_ROOT/*
    echo "Cleaning any data in a common root directory at ${COMMON_ROOT}"
    rm -Rf $COMMON_ROOT/*
else
    echo "Cleaning run directory at ${RUN_DIR}"
    rm -Rf $RUN_DIR
fi

if [ "$CP_EXEC_RESULT" != "0" ]; then
    exit_term "$CP_EXEC_RESULT"
else
    echo "Exiting with $CP_EXEC_RESULT..."
    exit "$CP_EXEC_RESULT"
fi

######################################################

log "End launch.sh"
