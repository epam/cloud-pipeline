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

# The configuration steps of init.sh, sourced by it, and by the tests in tests/.

# Adds the cloud credentials of the snapshot repositories to the keystore.
# The keystore tool runs with an empty ES_JAVA_OPTS: the options of the Elasticsearch node, e.g. its GC
# settings, are not meant for it. Only the keystore command gets the empty value - ES_JAVA_OPTS itself is
# left as it is, for the node.
function elk_add_keystore_secrets() {
    local _keystore="${ELK_KEYSTORE_BIN:-bin/elasticsearch-keystore}"
    if [ "$CP_CLOUD_PLATFORM" == 'aws' ]; then
        echo $(get-aws-profile.sh --key) | ES_JAVA_OPTS="" "$_keystore" add s3.client.default.access_key -f
        echo $(get-aws-profile.sh --secret) | ES_JAVA_OPTS="" "$_keystore" add s3.client.default.secret_key -f
    elif [ "$CP_CLOUD_PLATFORM" == 'gcp' ]; then
        echo "$CP_CLOUD_CREDENTIALS_LOCATION" | ES_JAVA_OPTS="" "$_keystore" add gcs.client.default.credentials_file -f
    elif [ "$CP_CLOUD_PLATFORM" == 'az' ]; then
        echo "$CP_AZURE_STORAGE_ACCOUNT" | ES_JAVA_OPTS="" "$_keystore" add azure.client.default.account -f
        echo "$CP_AZURE_STORAGE_KEY" | ES_JAVA_OPTS="" "$_keystore" add azure.client.default.key -f
    fi
}

# Splits the given JVM options into the _ELK_JAVA_OPTS array: at any whitespace, newlines included, as
# bin/elasticsearch splits ES_JAVA_OPTS, but without glob expansion - an option such as
# -Dhttp.nonProxyHosts=*.example.com stays as it is.
function _elk_split_java_opts() {
    _ELK_JAVA_OPTS=()
    # read -d '' reads up to the end of the input, and fails there: that is expected
    read -r -d '' -a _ELK_JAVA_OPTS <<< "$1" || true
}

# Prints the given JVM options without -Xms and -Xmx: CP_SEARCH_ELK_HEAP_SIZE sets the heap, in jvm.options.
function elk_java_opts_without_heap() {
    local _option
    local _result=()
    _elk_split_java_opts "$1"
    for _option in "${_ELK_JAVA_OPTS[@]}"; do
        case "$_option" in
            -Xms*|-Xmx*) ;;
            *) _result+=("$_option") ;;
        esac
    done
    printf '%s\n' "${_result[*]}"
}

# Succeeds when the given JVM options have an option starting with the given prefix.
function _elk_java_opts_have() {
    local _option
    _elk_split_java_opts "$1"
    for _option in "${_ELK_JAVA_OPTS[@]}"; do
        case "$_option" in
            "$2"*) return 0 ;;
        esac
    done
    return 1
}

# Succeeds when the given JVM options set the heap with -Xms or -Xmx.
function elk_java_opts_have_heap() {
    _elk_java_opts_have "$1" -Xms || _elk_java_opts_have "$1" -Xmx
}

# Prints the given JVM options with -XX:ActiveProcessorCount set to the given processors, unless they set it
# already or the given processors are not a whole number from 1 to 9999. The processors setting of
# Elasticsearch sizes its own thread pools only: the JVM sizes its GC and compiler threads from the CPUs it
# counts, 1 in a pod without a CPU limit on a cgroup v1 node.
function elk_java_opts_with_processors() {
    if ! _elk_is_processors "$2" || _elk_java_opts_have "$1" -XX:ActiveProcessorCount=; then
        printf '%s\n' "$1"
    elif [ -z "$1" ]; then
        printf '%s\n' "-XX:ActiveProcessorCount=$2"
    else
        printf '%s\n' "$1 -XX:ActiveProcessorCount=$2"
    fi
}

# Prints the CPUs of the container: the CPU quota of its cgroup, or the CPUs it may run on.
# On a cgroup v1 node, the JVM of Elasticsearch 6.8 counts a pod without a CPU limit as 1 CPU, from the CPU
# shares of its cgroup.
function elk_detect_processors() {
    local _cgroup_root="${ELK_CGROUP_ROOT:-/sys/fs/cgroup}"
    local _quota=""
    local _period=""
    if [ -f "$_cgroup_root/cpu.max" ]; then
        read -r _quota _period < "$_cgroup_root/cpu.max"
    elif [ -f "$_cgroup_root/cpu/cpu.cfs_quota_us" ] && [ -f "$_cgroup_root/cpu/cpu.cfs_period_us" ]; then
        _quota="$(cat "$_cgroup_root/cpu/cpu.cfs_quota_us")"
        _period="$(cat "$_cgroup_root/cpu/cpu.cfs_period_us")"
    fi
    if [[ "$_quota" =~ ^[0-9]+$ ]] && [[ "$_period" =~ ^[0-9]+$ ]] && [ "$_quota" -gt 0 ] && [ "$_period" -gt 0 ]; then
        echo $(( (_quota + _period - 1) / _period ))
    else
        nproc
    fi
}

# Prints the value of the last of the given JVM options that starts with the given prefix: the JVM takes the
# last one too.
function _elk_java_opts_value() {
    local _option
    local _value=""
    _elk_split_java_opts "$1"
    for _option in "${_ELK_JAVA_OPTS[@]}"; do
        case "$_option" in
            "$2"*) _value="${_option#"$2"}" ;;
        esac
    done
    printf '%s' "$_value"
}

# Succeeds when the given value is a whole number from 1 to 9999: Elasticsearch fails to start with processors
# that are not a whole number of 1 or more, and the JVM with such an -XX:ActiveProcessorCount but -1. The upper
# bound keeps a mistyped value from overflowing the int of both.
function _elk_is_processors() {
    [[ "$1" =~ ^[1-9][0-9]{0,3}$ ]]
}

# Prints the processors setting for elasticsearch.yml: CP_SEARCH_ELK_PROCESSORS, the
# -XX:ActiveProcessorCount of ES_JAVA_OPTS, or the detected CPUs. A value that is not a whole number from 1 to
# 9999 is logged and skipped.
# Prints nothing when the processors environment variable is set: the docker entrypoint of Elasticsearch
# passes it as -Eprocessors already.
function elk_processors() {
    if [ -n "$processors" ]; then
        return 0
    fi
    if [ -n "$CP_SEARCH_ELK_PROCESSORS" ]; then
        if _elk_is_processors "$CP_SEARCH_ELK_PROCESSORS"; then
            echo "$CP_SEARCH_ELK_PROCESSORS"
            return 0
        fi
        _elk_log "Ignoring CP_SEARCH_ELK_PROCESSORS=$CP_SEARCH_ELK_PROCESSORS, it is not a whole number from 1 to 9999" >&2
    fi
    local _jvm_processors
    _jvm_processors="$(_elk_java_opts_value "$ES_JAVA_OPTS" -XX:ActiveProcessorCount=)"
    if _elk_is_processors "$_jvm_processors"; then
        echo "$_jvm_processors"
    else
        elk_detect_processors
    fi
}

function _elk_log() {
    if declare -F msg >/dev/null; then
        msg "$*"
    else
        echo "$*"
    fi
}

# Configures the node in the given config directory: elasticsearch.yml, the heap in jvm.options, and the
# ES_JAVA_OPTS that bin/elasticsearch passes to the JVM after jvm.options.
function elk_configure() {
    local _config_dir="$1"
    local _yml_processors
    _yml_processors="$(elk_processors)"
    elk_write_elasticsearch_yml "$_config_dir/elasticsearch.yml" "$_yml_processors"

    # The processors environment variable, if set, is passed by the docker entrypoint of Elasticsearch
    local _processors="${processors:-$_yml_processors}"
    if _elk_is_processors "$_processors"; then
        _elk_log "Elasticsearch processors: $_processors"
    else
        _elk_log "Elasticsearch processors: the processors environment variable, $_processors, is not a whole number from 1 to 9999"
    fi

    local _heap_size="${CP_SEARCH_ELK_HEAP_SIZE:-4g}"
    sed -i "s/Xms1g/Xms$_heap_size/g" "$_config_dir/jvm.options"
    sed -i "s/Xmx1g/Xmx$_heap_size/g" "$_config_dir/jvm.options"

    # ES_JAVA_OPTS comes after jvm.options, so its -Xms/-Xmx would win over CP_SEARCH_ELK_HEAP_SIZE
    if elk_java_opts_have_heap "$ES_JAVA_OPTS"; then
        _elk_log "Ignoring -Xms/-Xmx in ES_JAVA_OPTS, the heap is CP_SEARCH_ELK_HEAP_SIZE ($_heap_size)"
        ES_JAVA_OPTS="$(elk_java_opts_without_heap "$ES_JAVA_OPTS")"
    fi
    ES_JAVA_OPTS="$(elk_java_opts_with_processors "$ES_JAVA_OPTS" "$_processors")"
    export ES_JAVA_OPTS
}

# Writes elasticsearch.yml: a single node when ES_NODE_NAME is empty, a cluster node otherwise. The processors
# are the second argument, if given, or elk_processors.
function elk_write_elasticsearch_yml() {
    local _config="$1"
    local _processors
    if [ "$#" -ge 2 ]; then
        _processors="$2"
    else
        _processors="$(elk_processors)"
    fi
    if [[ -z "$ES_NODE_NAME" ]]; then
        cat <<EOF >"$_config"
cluster.name: "docker-cluster"
network.host: 0.0.0.0

path.logs: "$ES_LOG_DIR"
path.data: "$ES_DATA_DIR"
path.repo: ["$ES_BACKUP_DIR"]
EOF
    else
        cat <<EOF >"$_config"
cluster.name: "search-elk-cluster"
network.host: 0.0.0.0
node.name: "$ES_NODE_NAME"

discovery.zen.minimum_master_nodes: 1
discovery.zen.ping.unicast.hosts: "$CP_SEARCH_ELK_INTERNAL_HOST:$CP_SEARCH_ELK_TRANSPORT_INTERNAL_PORT"

node.master: "$ES_MASTER_NODE"
node.data: "$ES_DATA_NODE"
node.ingest: "$ES_INGEST_NODE"

path.logs: "$ES_LOG_DIR"
path.data: "$ES_DATA_DIR"
path.repo: ["$ES_BACKUP_DIR"]
EOF
    fi
    if [ -n "$_processors" ]; then
        printf '\nprocessors: %s\n' "$_processors" >>"$_config"
    fi
}
