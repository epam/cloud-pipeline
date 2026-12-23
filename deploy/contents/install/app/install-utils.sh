# Copyright 2017-2024 EPAM Systems, Inc. (https://www.epam.com/)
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

export CP_AWS="aws"
export CP_AZURE="az"
export CP_GOOGLE="gcp"
export CP_NA="NA"
export CP_DOLLAR='$'

export OTHER_PACKAGES_PATH="${INSTALL_SCRIPT_PATH}/../../other-packages"
export VERSION_FILE_PATH="${INSTALL_SCRIPT_PATH}/../../version.txt"

function realpath { 
    echo $(cd $(dirname $1); pwd)/$(basename $1); 
}

function escape_string {
    echo "$1" | sed -E ':a;N;$!ba;s/\r{0,1}\n/\\n/g' | sed 's/"/\\"/g'
}

function id_from_arn {
    local arn="$1"
    echo $arn | cut -d/ -f2
}

# Will return amount of availble disk volume, mounted to the "$1" location
# If "$1" is not specified - "/" will be used by default
function get_available_disk {
    local mount_path="${1:-/}"
    if [ -d "$mount_path" ]; then
        df -m "$mount_path" | sed 1d | awk '{ print $4 }'
    else
        echo "0"
    fi
}

function check_enough_disk {
    local min_disk="$1"
    shift
    local mount_locations="$@"

    for location in $mount_locations; do
        if [ ! -d "$location" ]; then
            print_info "${location} does not exist, skipping free disk volume check"
            continue
        fi
        local location_free_volume="$(get_available_disk "$location")"
        print_info "${location} has ${location_free_volume}MB free (required: ${min_disk}MB)"
        (( "$location_free_volume" < "$min_disk" )) && return 1
    done
    return 0
}

function str_to_lower_case {
    local str="$1"
    [ -z "$str" ] && return
    
    echo "$str" | tr '[:upper:]' '[:lower:]'
}

# Converts any existing environment variable name to the lower case
function var_to_lower_case {
    local var_name="$1"
    [ -z "$var_name" ] && return

    local var_value="${!var_name}"
    var_name_lower="$(str_to_lower_case "$var_name")"
    unset "$var_name"
    unset "$var_name_lower"
    declare -xg "${var_name_lower}"="${var_value}"
}

# In certain cases - upper case http(s)/no_proxy variables are not consumed correctly
# But it is common to see such approach, during the installation startup
# So we rewrite them to the lower case
function fix_http_proxies {
    var_to_lower_case "HTTP_PROXY"
    var_to_lower_case "HTTPS_PROXY"
    var_to_lower_case "FTP_PROXY"
    var_to_lower_case "NO_PROXY"
}

function escape_comma_separated_values {
    local value="$1"
    IFS="," read -ra v_arr <<< "$value"
    value=""
    for v_item in "${v_arr[@]}"; do
        value="\"$(echo $v_item)\",$value"
    done
    # Remove last comma
    value="${value: : -1}"
    echo "$value"
}

function run_preflight {
    local args_number=$1
    if [ $args_number == 0 ]; then
        print_err "No arguments provided, refusing to perform any action"
        return 1
    fi
    if [[ $EUID -ne 0 ]]; then
        print_err "Installation shall be run as a root user"
        return 1
    fi
    if ! grep -q centos /etc/os-release && ! grep -q amzn /etc/os-release; then
        print_err "Unsupported Linux distribution. Centos 7 and above or Amazon Linux 2/2023 and above shall be used"
        return 1
    fi
    fix_http_proxies
    return 0
}

function check_params_present {
    local update_config_on_success="$1"
    shift

    local all_params_set=0
    for param_name in $@; do
        local param_value="${!param_name}"
        if [ -z "$param_value" ]; then
            print_warn "$param_name is not set"
            all_params_set=1
        elif [ "$update_config_on_success" == "update_config" ]; then
            update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "$param_name" \
                                "$param_value"
        fi
    done

    if [ $all_params_set -eq 0 ] && [ "$update_config_on_success" == "update_config" ]; then
        init_kube_config_map
    fi
    return $all_params_set
}

function init_cloud_config {
    export CP_CLOUD_EXTERNAL_HOST=""
    export CP_CLOUD_INTERNAL_HOST=""
    export CP_CLOUD_INSTANCE_TYPE=""
    export CP_CLOUD_REGION_ID=""
    export CP_CLOUD_PLATFORM=""

    local azure_meta_url="-H Metadata:true \"http://169.254.169.254/metadata/instance?api-version=2017-12-01\""
    local aws_meta_token=$(curl -s -X PUT "http://169.254.169.254/latest/api/token" -H "X-aws-ec2-metadata-token-ttl-seconds: 21600")
    local aws_meta_url="http://169.254.169.254/latest/meta-data/"
    local aws_meta_url_dynamic="http://169.254.169.254/latest/dynamic/instance-identity/document"
    local gcp_meta_url="-H Metadata-Flavor:Google http://metadata.google.internal/computeMetadata/v1/instance"

    [ $(eval "curl -s -H \"X-aws-ec2-metadata-token: $aws_meta_token\" $aws_meta_url -o /dev/null -w \"%{http_code}\"") == "200" ] && CP_CLOUD_PLATFORM=$CP_AWS
    [ $(eval "curl -s $azure_meta_url -o /dev/null -w \"%{http_code}\"") == "200" ] && CP_CLOUD_PLATFORM=$CP_AZURE
    [ $(eval "curl -s $gcp_meta_url -o /dev/null -w \"%{http_code}\"") == "301" ] && CP_CLOUD_PLATFORM=$CP_GOOGLE

    if [ -z "$CP_CLOUD_PLATFORM" ]; then
        print_err "Current cloud provider cannot be detected"
        CP_CLOUD_PLATFORM=$CP_NA
        return 1
    fi

    if [ "$CP_CLOUD_PLATFORM" == "$CP_AZURE" ]; then
        local metadata=$(eval "curl -s $azure_meta_url | jq -r '[.compute.location,.compute.vmSize,.network.interface[0].ipv4.ipAddress[0].privateIpAddress,.network.interface[0].ipv4.ipAddress[0].publicIpAddress] | @tsv'")
        CP_CLOUD_REGION_ID=$(echo $metadata | cut -f1 -d' ')
        CP_CLOUD_INSTANCE_TYPE=$(echo $metadata | cut -f2 -d' ')
        CP_CLOUD_INTERNAL_HOST=$(echo $metadata | cut -f3 -d' ')
        CP_CLOUD_EXTERNAL_HOST=$(echo $metadata | cut -f4 -d' ')
    fi
    if [ "$CP_CLOUD_PLATFORM" == "$CP_AWS" ]; then
        CP_CLOUD_REGION_ID=$(curl -s -H "X-aws-ec2-metadata-token: $aws_meta_token" -f $aws_meta_url_dynamic | grep region | cut -d\" -f4)
        CP_CLOUD_INSTANCE_TYPE=$(curl -s -H "X-aws-ec2-metadata-token: $aws_meta_token" -f $aws_meta_url/instance-type)
        CP_CLOUD_INTERNAL_HOST=$(curl -s -H "X-aws-ec2-metadata-token: $aws_meta_token" -f $aws_meta_url/local-ipv4)
        CP_CLOUD_EXTERNAL_HOST=$(curl -s -H "X-aws-ec2-metadata-token: $aws_meta_token" -f $aws_meta_url/public-ipv4)
    fi
    if [ "$CP_CLOUD_PLATFORM" == "$CP_GOOGLE" ]; then
        CP_CLOUD_REGION_ID=$(basename $(curl -s $gcp_meta_url/zone))
        CP_CLOUD_INSTANCE_TYPE=$(basename $(curl -s $gcp_meta_url/machine-type))
        #TODO: handle errors
        CP_CLOUD_INTERNAL_HOST=$(curl -s $gcp_meta_url/network-interfaces/0/ip)
        CP_CLOUD_EXTERNAL_HOST=$(curl -s $gcp_meta_url/network-interfaces/0/access-configs/0/external-ip)
    fi

    # Check cloud images manifest file and use it if exists
    export CP_CLOUD_IMAGES_MANIFEST_FILE="$INSTALL_SCRIPT_PATH/../../cloud-images-manifest.txt"
    if [ -f "$CP_CLOUD_IMAGES_MANIFEST_FILE" ]; then
        while IFS=, read -r cloud_provider cloud_region cloud_image_id cloud_image_name cloud_image_date
        do
            # Check if current entry corresponds to the detected cloud provider/region
            if [ "$cloud_provider" == "$CP_CLOUD_PLATFORM" ] && [ "$cloud_region" ==  "$CP_CLOUD_REGION_ID" ]; then
                # Check if it is GPU or Common image (we rely here on a convention that GPU or Common suffix will be present in the image name)
                if [[ "$cloud_image_name" == *"Common" ]]; then
                    export CP_PREF_CLUSTER_INSTANCE_IMAGE="$cloud_image_id"
                fi
                if [[ "$cloud_image_name" == *"GPU" ]]; then
                    export CP_PREF_CLUSTER_INSTANCE_IMAGE_GPU="$cloud_image_id"
                fi
                if [[ "$cloud_image_name" == *"Common_Win" ]]; then
                    export CP_PREF_CLUSTER_INSTANCE_IMAGE_WIN="$cloud_image_id"
                fi
            fi
        done < $CP_CLOUD_IMAGES_MANIFEST_FILE

        if [ -z "$CP_PREF_CLUSTER_INSTANCE_IMAGE" ]; then
            print_warn "Common image is not defined in the manifest: $CP_CLOUD_IMAGES_MANIFEST_FILE"
        fi

        if [ -z "$CP_PREF_CLUSTER_INSTANCE_IMAGE_GPU" ]; then
            print_warn "GPU image is not defined in the manifest: $CP_CLOUD_IMAGES_MANIFEST_FILE"
        fi

        if [ -z "$CP_PREF_CLUSTER_INSTANCE_IMAGE_WIN" ]; then
            print_warn "Common Windows image is not defined in the manifest: $CP_CLOUD_IMAGES_MANIFEST_FILE"
        fi
    else
        print_warn "Cloud images manifest file not found at $CP_CLOUD_IMAGES_MANIFEST_FILE"
    fi

    echo    "Cloud config is initialized with:"
    echo    "Platform: $CP_CLOUD_PLATFORM"
    echo    "Region: $CP_CLOUD_REGION_ID"
    echo    "Instance type: $CP_CLOUD_INSTANCE_TYPE"
    echo    "Internal host address: $CP_CLOUD_INTERNAL_HOST"
    echo    "External host address: $CP_CLOUD_EXTERNAL_HOST"
    echo    "Common image ID: $CP_PREF_CLUSTER_INSTANCE_IMAGE"
    echo    "GPU image ID: $CP_PREF_CLUSTER_INSTANCE_IMAGE_GPU"
    echo    "Common Windows image ID: $CP_PREF_CLUSTER_INSTANCE_IMAGE_WIN"

}

function validate_cloud_config {
    if [ "$CP_CLOUD_PLATFORM" == "$CP_AWS" ]; then
         # Validate mandatory parameters for AWS
        if [ -z "$CP_AWS_KMS_ARN" ]; then
            print_err "Default encryption key ARN for AWS KMS service is not defined, but it is required for the configuration. Please specify it using \"--env CP_AWS_KMS_ARN=\" option"
            return 1
        fi

        export CP_CLOUD_CREDENTIALS_FILE=${CP_CLOUD_CREDENTIALS_FILE:-$CP_CLOUD_CREDENTIALS_LOCATION}
        mkdir -p $(dirname $CP_CLOUD_CREDENTIALS_FILE)
        local aws_meta_token=$(curl -s -X PUT "http://169.254.169.254/latest/api/token" -H "X-aws-ec2-metadata-token-ttl-seconds: 21600")
        export CP_AWS_INSTANCE_PROFILE_STATUS=$(curl -H "X-aws-ec2-metadata-token: $aws_meta_token" --max-time 3 --silent --fail http://169.254.169.254/latest/meta-data/iam/info | jq -r '.Code')
        export CP_AWS_INSTANCE_PROFILE_ARN=$(curl -H "X-aws-ec2-metadata-token: $aws_meta_token" --max-time 3 --silent --fail http://169.254.169.254/latest/meta-data/iam/info | jq -r '.InstanceProfileArn')
        local cp_aws_auth_type_used="cred"
        if [ "$CP_AWS_ACCESS_KEY_ID" ] && [ "$CP_AWS_SECRET_ACCESS_KEY" ]; then
            print_info "AWS access keys are defined via parameters"

cat > $CP_CLOUD_CREDENTIALS_FILE <<EOF
[default]
aws_access_key_id = $CP_AWS_ACCESS_KEY_ID
aws_secret_access_key = $CP_AWS_SECRET_ACCESS_KEY
EOF

        elif [ -f "$CP_CLOUD_CREDENTIALS_FILE" ]; then
            print_info "AWS access keys are defined via CP_CLOUD_CREDENTIALS_FILE"
        elif [ "$CP_AWS_INSTANCE_PROFILE_STATUS" == "Success" ] && [ "$CP_AWS_INSTANCE_PROFILE_ARN" ]; then
            print_info "AWS access keys are NOT defined, but an instance IAM role is available ($CP_AWS_INSTANCE_PROFILE_ARN). It will be used for the authentication"
            echo "Instance Role Stub" > "$CP_CLOUD_CREDENTIALS_FILE"
            cp_aws_auth_type_used="role"
            update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "CP_AWS_INSTANCE_PROFILE_ARN" \
                                "$CP_AWS_INSTANCE_PROFILE_ARN"
        elif [ -f ~/.aws/credentials ]; then
            print_info "AWS access keys are defined via ~/.aws/credentials"
            export CP_CLOUD_CREDENTIALS_FILE=~/.aws/credentials
        else
            echo "AWS access keys are not defined, please use -env option to define:"
            echo "1. CP_AWS_ACCESS_KEY_ID and CP_AWS_SECRET_ACCESS_KEY variables pair"
            echo "2. OR CP_CLOUD_CREDENTIALS_FILE path to the aws credentials"
            echo "3. OR create ~/.aws/credentials to be used by default"
            return 1
        fi

        # These variables are exposed to the pods - to point SDKs to the custom credentials location, unless IAM Profile is used
        # For java sdk v1 and v2 - different variables were used: https://docs.amazonaws.cn/en_us/sdk-for-java/v2/migration-guide/client-credential.html
        if [ "$cp_aws_auth_type_used" == "cred" ]; then
            update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                    "AWS_SHARED_CREDENTIALS_FILE" \
                                    "$CP_CLOUD_CREDENTIALS_LOCATION"

            update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                    "AWS_CREDENTIAL_PROFILES_FILE" \
                                    "$CP_CLOUD_CREDENTIALS_LOCATION"
        fi

        if [ -z "$CP_PREF_CLUSTER_SSH_KEY_NAME" ]; then
            print_err "Name of the SSH key, used to access cluster nodes is not defined, but it is required for the configuration. Please specify it using \"-env CP_PREF_CLUSTER_SSH_KEY_NAME=\" option"
            return 1
        fi
        if [ -z "$CP_PREF_STORAGE_TEMP_CREDENTIALS_ROLE" ]; then
            print_warn "Name of temporary credentials role is  NOT set. \"pipe storage ...\" commands will NOT work correctly. Please specify it using \"-env CP_PREF_STORAGE_TEMP_CREDENTIALS_ROLE=\" option"
        fi
        

    elif [ "$CP_CLOUD_PLATFORM" == "$CP_AZURE" ]; then
        if [ -f "$CP_CLOUD_CREDENTIALS_FILE" ]; then
            print_info "Azure access keys are defined via CP_CLOUD_CREDENTIALS_FILE"
        elif [ ! -z $CP_AZURE_PROFILE_FILE ] && [ ! -z $CP_AZURE_ACCESS_TOKEN_FILE ]; then
            print_info "Azure access keys are defined via CP_AZURE_PROFILE_FILE and CP_AZURE_ACCESS_TOKEN_FILE env vars"
        elif [ -f /root/.azure/azureProfile.json ] && [ -f /root/.azure/accessTokens.json ]; then
            print_info "Azure access keys are defined via CLI auth files"
            export CP_AZURE_PROFILE_FILE="/root/.azure/azureProfile.json"
            export CP_AZURE_ACCESS_TOKEN_FILE="/root/.azure/accessTokens.json"
        else
            print_err "Azure access keys are not defined, please use -env option to define CP_CLOUD_CREDENTIALS_FILE path to the azure credentials"
            return 1
        fi
        # FIXME: this can be generated automatically for Azure/GCP (ssh private/public) if not specified on the command line
        if [ -z "$CP_CLUSTER_SSH_PUB" ]; then
            print_err "Path to the SSH public key (used to access cloud nodes) is not defined, but it is required for the configuration. Please specify it using \"-env CP_CLUSTER_SSH_PUB=\" option"
            return 1
        fi
        if [ -z "$CP_AZURE_STORAGE_ACCOUNT" ] || [ -z "$CP_AZURE_STORAGE_KEY" ]; then
            print_err "Azure storage account name or key is not defined, but it is required for the configuration. Please specify it using \"-env CP_AZURE_STORAGE_ACCOUNT=\" and \"-env CP_AZURE_STORAGE_KEY=\" option"
            return 1
        fi
        if [ -z "$CP_AZURE_DEFAULT_RESOURCE_GROUP" ]; then
            print_err "Default Azure resource group is not defined, but it is required for the configuration. Please specify it using \"-env CP_AZURE_DEFAULT_RESOURCE_GROUP=\" option"
            return 1
        fi
        if [ -z "$CP_AZURE_SUBSCRIPTION_ID" ]; then
            print_err "Azure subscription ID is not defined, but it is required for the configuration. Please specify it using \"-env CP_AZURE_SUBSCRIPTION_ID=\" option"
            return 1
        fi
        if [ -z "$CP_AZURE_OFFER_DURABLE_ID" ]; then
            print_err "Azure durable ID is not defined, but it is required for the configuration. Please specify it using \"-env CP_AZURE_OFFER_DURABLE_ID=\" option"
            return 1
        fi
    elif [ "$CP_CLOUD_PLATFORM" == "$CP_GOOGLE" ]; then
        if [ -f "$CP_CLOUD_CREDENTIALS_FILE" ]; then
            print_info "GCP credentials json file is defined via CP_CLOUD_CREDENTIALS_FILE"
        elif [ -f "$GOOGLE_APPLICATION_CREDENTIALS" ]; then
            print_info "Using application default GCP credentials json file defined via GOOGLE_APPLICATION_CREDENTIALS environment variable."
            export CP_CLOUD_CREDENTIALS_FILE="$GOOGLE_APPLICATION_CREDENTIALS"
        else
            print_err "GCP credentials json file is defined, please use -env option to define CP_CLOUD_CREDENTIALS_FILE path to the GCP credentials"
            return 1
        fi
        if [ -z "$CP_CLUSTER_SSH_PUB" ]; then
            print_err "Path to the SSH public key (used to access cloud nodes) is not defined, but it is required for the configuration. Please specify it using \"-env CP_CLUSTER_SSH_PUB=\" option"
            return 1
        fi
        if [ -z "$CP_GCP_PROJECT" ]; then
            print_warn "GCP project is not defined. Reading project from credentials file. You can specify deployment GCP project using \"-env CP_GCP_PROJECT=\" option"
            export CP_GCP_PROJECT=$(cat "$CP_CLOUD_CREDENTIALS_FILE" | jq ".project_id")
            if [ -z "$CP_GCP_PROJECT" ]; then
                print_err "Failed to read GCP project from the credentials file. Please check that correct credentials file is specified using \"-env CP_CLOUD_CREDENTIALS_FILE=\" option or specify GCP project using \"-env CP_GCP_PROJECT\" option"
                return 1
            fi
        fi
        if [ -z "$CP_PREF_STORAGE_TEMP_CREDENTIALS_ROLE" ]; then
            print_warn "Name of temporary credentials service account is  NOT set. \"pipe storage ...\" commands will NOT work correctly. Please specify it using \"-env CP_PREF_STORAGE_TEMP_CREDENTIALS_ROLE=\" option"
        fi
        if [ -z "$CP_GCP_APPLICATION_NAME" ]; then
            print_warn "GCP Application name is not specified, default value \"Cloud Pipeline\" will be used. You can specify it using \"-env CP_GCP_APPLICATION_NAME=\" option"
            export CP_GCP_APPLICATION_NAME="Cloud Pipeline"
        fi
        if [ -z "$CP_GCP_CUSTOM_INSTANCE_TYPES" ]; then
            print_warn "List of custom instance types for GCP is not provided. You will have to add GPU instance types manually."
        fi
    else
        print_err "Unsupported Cloud Provider ($CP_CLOUD_PLATFORM)"
        return 1
    fi

    # Cloud common
    if [ -z "$CP_PREF_CLUSTER_INSTANCE_IMAGE" ]; then
        if is_deployment_type_requested classic; then
            print_err "Default cluster nodes image ID is not defined, but it is required for the configuration. Please specify it using \"-env CP_PREF_CLUSTER_INSTANCE_IMAGE=\" option"
            return 1
        else
            print_warn "Default cluster nodes image ID is not defined, will be used by default. If it shall be different - please specify it using \"-env CP_PREF_CLUSTER_INSTANCE_IMAGE=\" option"
        fi
    fi
    if [ -z "$CP_PREF_CLUSTER_INSTANCE_IMAGE_GPU" ]; then
        print_warn "Default GPU cluster nodes image ID is not defined, $CP_PREF_CLUSTER_INSTANCE_IMAGE will be used by default. If it shall be different - please specify it using \"-env CP_PREF_CLUSTER_INSTANCE_IMAGE_GPU=\" option"
        export CP_PREF_CLUSTER_INSTANCE_IMAGE_GPU=$CP_PREF_CLUSTER_INSTANCE_IMAGE
    fi
    if [ -z "$CP_PREF_CLUSTER_INSTANCE_IMAGE_WIN" ]; then
        print_warn "Default Windows cluster nodes image ID is not defined, $CP_PREF_CLUSTER_INSTANCE_IMAGE will be used by default. If it shall be different - please specify it using \"-env CP_PREF_CLUSTER_INSTANCE_IMAGE_WIN=\" option"
        export CP_PREF_CLUSTER_INSTANCE_IMAGE_WIN=$CP_PREF_CLUSTER_INSTANCE_IMAGE
    fi
    if [ -z "$CP_PREF_CLUSTER_INSTANCE_SECURITY_GROUPS" ]; then
        if [ "$CP_CLOUD_PLATFORM" != "$CP_GOOGLE" ]; then
            print_err "Default list of security groups is not defined, but it is required for the configuration. Please specify it using \"-env CP_PREF_CLUSTER_INSTANCE_SECURITY_GROUPS=\" option (comma separated list is accepted)"
            return 1
        fi
    else
        export CP_PREF_CLUSTER_INSTANCE_SECURITY_GROUPS="$(escape_comma_separated_values "$CP_PREF_CLUSTER_INSTANCE_SECURITY_GROUPS")"
    fi
    if [ -z "$CP_CLOUD_REGION_FILE_STORAGE_HOSTS" ]; then
        print_warn "File storage hosts parameter is not set. File storage mounts WILL NOT be available. Please specify it using \"-env CP_CLOUD_REGION_FILE_STORAGE_HOSTS=\" option (comma separated list is accepted)"
    fi


    if [ -f $CP_CLOUD_CREDENTIALS_FILE ]; then
        mkdir -p $(dirname $CP_CLOUD_CREDENTIALS_LOCATION)
        # \ in the beginning of cp - bypasses any alias (e.g. cp -i) that may introduce interactive prompt for overwiting the destination
        \cp "$CP_CLOUD_CREDENTIALS_FILE" "$CP_CLOUD_CREDENTIALS_LOCATION" &>/dev/null
    fi

    return 0
}

function init_kube_config_map {
    print_info "Trying to delete existing config map, if it exists"
    kubectl delete configmap cp-config-global

    print_info "Creating a new config map"
    kubectl create configmap cp-config-global \
                            --from-env-file=$CP_INSTALL_CONFIG_FILE
}   

function init_kube_secrets {
    # Cloud creds
    print_info "Trying to delete existing cloud secret, if it exists"
    kubectl delete secret cp-cloud-credentials

    print_info "Creating a new cloud secret"
    if [ "$CP_CLOUD_PLATFORM" == "$CP_AZURE" ] && [ ! -z $CP_AZURE_PROFILE_FILE ] && [ ! -z $CP_AZURE_ACCESS_TOKEN_FILE ]; then
        # Create credentials secret for azure from user auth files if it is specified instead of service-principal
        kubectl create secret generic cp-cloud-credentials \
                                --from-file=$CP_AZURE_PROFILE_FILE --from-file=$CP_AZURE_ACCESS_TOKEN_FILE
        export CP_CLOUD_CREDENTIALS_LOCATION=""
    else
        kubectl create secret generic cp-cloud-credentials \
                                --from-file=$CP_CLOUD_CREDENTIALS_LOCATION
        rm -f $CP_CLOUD_CREDENTIALS_LOCATION
    fi


    # SSH creds
    print_info "Trying to delete existing cluster SSH secret, if it exists"
    kubectl delete secret cp-cluster-ssh-key

    print_info "Creating cluster SSH secret"
    local _ssh_key_name=/tmp/$(basename $CP_PREF_COMMIT_DEPLOY_KEY)
    local _ssh_pub_name=/tmp/$(basename $CP_PREF_CLUSTER_SSH_KEY_PATH)
    \cp $CP_CLUSTER_SSH_KEY $_ssh_key_name

    if [ -f "$CP_CLUSTER_SSH_PUB" ]; then
        \cp $CP_CLUSTER_SSH_PUB $_ssh_pub_name
    else
        print_warn "CP_CLUSTER_SSH_PUB is not defined correctly, but as the upstream passed - considering this as \"fine\". CP_CLUSTER_SSH_PUB will be stubbed"
        echo "CP_CLUSTER_SSH_PUB: STUB" > $_ssh_pub_name
    fi
    

    kubectl create secret generic cp-cluster-ssh-key \
                                --from-file=$_ssh_key_name \
                                --from-file=$_ssh_pub_name

    rm -f $_ssh_key_name
    rm -f $_ssh_pub_name

    # create empty kube secret to store region credentials for WebDav service
    kubectl delete secret cp-region-creds-secret
    kubectl create secret generic cp-region-creds-secret
}

function update_config_value {
    local config_file="$1"
    local name="$2"
    local value="$3"
    sed -i "/${name}=/d" $config_file
    echo "${name}=${value}" >> $config_file
}

function load_install_config {
    if [ -z $1 ] || [ ! -f $1 ]; then
        print_err "Unable to load config from \"$1\" as it does not exist"
        return 1
    fi

    set -o allexport

    source $1

    set +o allexport
}

function append_install_config {
    local file_to_append="$1"
    local main_install_config="${2:-$CP_INSTALL_CONFIG_FILE}"
    if [ -z "$file_to_append" ] || [ ! -f "$file_to_append" ]; then
        print_error "File to append to the installation config is provided or does not exist. Provided value is \"$file_to_append\""
        return 1
    fi

    while IFS="=" read -r append_key append_value; do
        update_config_value "$main_install_config" \
                            "$append_key" \
                            "$append_value" 
    done < "$file_to_append"
}

function parse_env_option {
    local key_value="$1"
    IFS="=" read -r key value <<< "${key_value}"
    
    key=${key//[^a-zA-Z_0-9]/_}
    if [ -z $value ]; then
        value="1"
    fi

    declare -xg "${key}"="${value}"
    export __parse_env_option_result__="${key}"
}

function set_service_host {
    local service_host_name="$1"
    local service_host_internal_name="$2"
    local service_host_value="${!service_host_name}"
    local service_host_internal_value=""
    if [ "$service_host_internal_name" ]; then
        service_host_internal_value="${!service_host_internal_name}"
    fi

    if [ "$service_host_value" ]; then
        print_info "$service_host_name is set explicitly to $service_host_value"
    elif   [ "$CP_GLOBAL_EXTERNAL_HOST" ]; then
        print_info "$service_host_name is set explicitly to the global value $service_host_value"
        service_host_value=$CP_GLOBAL_EXTERNAL_HOST
    elif   [ "$CP_CLOUD_EXTERNAL_HOST" ]; then
        print_info "$service_host_name is set to the default cloud instance's external address $service_host_value"
        service_host_value=$CP_CLOUD_EXTERNAL_HOST
    elif   [ "$CP_CLOUD_INTERNAL_HOST" ]; then
        print_info "$service_host_name is set to the default cloud instance's internal address $service_host_value"
        service_host_value=$CP_CLOUD_INTERNAL_HOST
    elif [ "$service_host_internal_value" ]; then
        print_warn "$service_host_name cannot be determined - cluster internal name ($service_host_internal_value) will be used by default. This may cause network access issues"
        service_host_value=$service_host_internal_value
    else
        print_warn "$service_host_name cannot be determined and internal name is not set as well, \"localhost\" will be used. This may cause isntallation and network access issues"
        service_host_value="localhost"
    fi

    if [ "$service_host_value" ]; then
        print_info "$service_host_name is set to $service_host_value"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                "$service_host_name" \
                "$service_host_value"
        declare -xg "${service_host_name}"="${service_host_value}"
    else
        print_err "$service_host_name cannot be determined"
        return 1
    fi
}

function array_contains_or_empty () {
    local search_string="$1"
    shift
    local arr=($@)
    
    if [ -z "$arr" ] || [ ${#arr[@]} == 0 ]; then
        return 0
    fi
    
    for item in "${arr[@]}"; do [[ "$item" == "$search_string" ]] && return 0; done
    return 1
}

function enable_service {
    parse_env_option "$1"
    services_count=$((services_count+1))
    if [ -n "${CP_SERVICES_ENABLED}" ]; then
        export CP_SERVICES_ENABLED="${CP_SERVICES_ENABLED},${1}"
    else
        export CP_SERVICES_ENABLED="${1}"
    fi
}

function enable_all_services {
    export CP_INSTALL_SERVICES_ALL=1
    export CP_SERVICES_ENABLED="all"
}

function is_module_available_in_point_in_time_configuration {
  local point_in_time_configuration_module="${1}"

  if [ $CP_POINT_IN_TIME_CONFIGURATION_DIR ]; then
     local pitc_metadata_file="$CP_POINT_IN_TIME_CONFIGURATION_DIR/_pitc.csv"

     if [ -z $CP_POINT_IN_TIME_CONFIGURATION_MODULES ] || [[ $CP_POINT_IN_TIME_CONFIGURATION_MODULES == *"$point_in_time_configuration_module"* ]]; then
        while IFS="," read -r data module_file exit_code; do
        if [ "$point_in_time_configuration_module" == "$data" ] && [ -s "$CP_POINT_IN_TIME_CONFIGURATION_DIR/$module_file" ] && [ $exit_code -eq 0 ]; then
           echo $CP_POINT_IN_TIME_CONFIGURATION_DIR/$module_file
           return 0
        fi
        done < "$pitc_metadata_file"
     fi
  fi
  return 1
}

function enable_services_from_point_in_time_configuration {
    local point_in_time_configuration_service_file=$(is_module_available_in_point_in_time_configuration services)
    if [ "$point_in_time_configuration_service_file" ]; then
        print_info "Services from point-in-time configuration: $point_in_time_configuration_service_file will be installed."
        while read -r key; do
            enable_service "$key"
        done < <(cat "$point_in_time_configuration_service_file" | jq -r '.[]')
    fi
}

function set_preferences_from_point_in_time_configuration {
    local point_in_time_configuration_preference_file=$(is_module_available_in_point_in_time_configuration system_preferences)
    if [ "$point_in_time_configuration_preference_file" ]; then
        print_info "Preferences from point-in-time configuration: ${point_in_time_configuration_preference_file} will be installed."
        local PREF_NAMES_TO_FILTER_OUT="${CP_POINT_IN_TIME_CONFIGURATION_PREFERENCES_FILTEROUT:-git.token|cluster.networks.config|git.repository.hook.url}"
        local payload
        if [ "${PREF_NAMES_TO_FILTER_OUT}" ]; then
          payload=$(jq --arg PREF_NAMES_TO_FILTER_OUT "$PREF_NAMES_TO_FILTER_OUT" '[.[] | select(has("value")) | select( .name | test($PREF_NAMES_TO_FILTER_OUT) | not) ]' $point_in_time_configuration_preference_file)
        else
          payload=$(jq '[.[] | select(has("value")) ]' $point_in_time_configuration_preference_file)
        fi
        call_api "/preferences" "$CP_API_JWT_ADMIN" "$payload"
    fi
}

function import_users_from_point_in_time_configuration {
  local point_in_time_configuration_users_file=$(is_module_available_in_point_in_time_configuration users)
  if [ "$point_in_time_configuration_users_file" ]; then
      print_info "Users from point-in-time configuration: ${point_in_time_configuration_users_file} will be imported."
      call_api "/users/import?createUser=true&createGroup=true" "$CP_API_JWT_ADMIN" "$point_in_time_configuration_users_file" "users"
  fi
}

function init_service_versions {
    # Initialize per-service image version variables.
    # Each variable falls back to CP_VERSION if not explicitly set,
    # preserving the default behaviour while allowing individual services
    # to be pinned to a different version via -env or the install-config file.
    # leader-elector shares CP_API_SRV_VERSION because it is always
    # deployed together with api-srv and released as the same image build.
    export CP_LEADER_ELECTOR_VERSION="${CP_LEADER_ELECTOR_VERSION:-$CP_VERSION}"
    export CP_API_SRV_VERSION="${CP_API_SRV_VERSION:-$CP_VERSION}"
    export CP_BILLING_SRV_VERSION="${CP_BILLING_SRV_VERSION:-$CP_VERSION}"
    export CP_BKP_WORKER_VERSION="${CP_BKP_WORKER_VERSION:-$CP_VERSION}"
    export CP_CLAIR_DOCKER_VERSION="${CP_CLAIR_DOCKER_VERSION:-$CP_VERSION}"
    export CP_DAV_VERSION="${CP_DAV_VERSION:-$CP_VERSION}"
    export CP_DEPLOYMENT_AUTOSCALER_VERSION="${CP_DEPLOYMENT_AUTOSCALER_VERSION:-$CP_VERSION}"
    export CP_DOCKER_COMP_VERSION="${CP_DOCKER_COMP_VERSION:-$CP_VERSION}"
    export CP_DOCKER_REGISTRY_VERSION="${CP_DOCKER_REGISTRY_VERSION:-$CP_VERSION}"
    export CP_EDGE_VERSION="${CP_EDGE_VERSION:-$CP_VERSION}"
    export CP_GIT_VERSION="${CP_GIT_VERSION:-$CP_VERSION}"
    export CP_GIT_SYNC_VERSION="${CP_GIT_SYNC_VERSION:-$CP_VERSION}"
    export CP_GITLAB_READER_VERSION="${CP_GITLAB_READER_VERSION:-$CP_VERSION}"
    export CP_HEAPSTER_VERSION="${CP_HEAPSTER_VERSION:-$CP_VERSION}"
    export CP_IDP_VERSION="${CP_IDP_VERSION:-$CP_VERSION}"
    export CP_MLFLOW_VERSION="${CP_MLFLOW_VERSION:-$CP_VERSION}"
    export CP_MONITORING_SRV_VERSION="${CP_MONITORING_SRV_VERSION:-$CP_VERSION}"
    export CP_NODE_LOGGER_VERSION="${CP_NODE_LOGGER_VERSION:-$CP_VERSION}"
    export CP_NODE_REPORTER_VERSION="${CP_NODE_REPORTER_VERSION:-$CP_VERSION}"
    export CP_NOTIFIER_VERSION="${CP_NOTIFIER_VERSION:-$CP_VERSION}"
    export CP_RUN_CLEANUP_JOB_VERSION="${CP_RUN_CLEANUP_JOB_VERSION:-$CP_VERSION}"
    export CP_RUN_POLICY_MANAGER_VERSION="${CP_RUN_POLICY_MANAGER_VERSION:-$CP_VERSION}"
    export CP_SEARCH_SRV_VERSION="${CP_SEARCH_SRV_VERSION:-$CP_VERSION}"
    export CP_SEARCH_ELK_CLUSTER_VERSION="${CP_SEARCH_ELK_CLUSTER_VERSION:-$CP_VERSION}"
    export CP_SEARCH_ELK_CURATOR_VERSION="${CP_SEARCH_ELK_CURATOR_VERSION:-$CP_VERSION}"
    export CP_SHARE_SRV_VERSION="${CP_SHARE_SRV_VERSION:-$CP_VERSION}"
    export CP_STATPING_MONITOR_VERSION="${CP_STATPING_MONITOR_VERSION:-$CP_VERSION}"
    export CP_TINYPROXY_VERSION="${CP_TINYPROXY_VERSION:-$CP_VERSION}"
    export CP_VM_MONITOR_VERSION="${CP_VM_MONITOR_VERSION:-$CP_VERSION}"
}

function parse_options {
    local services_count=0
    export CP_SERVICES_ENABLED=
    POSITIONAL=()
    EXPLICIT_ENV_OPTIONS=()
    export CP_DOCKERS_TO_INIT=
    while [[ $# -gt 0 ]]
    do
    key="$1"

    case $key in
        -id|--deployment-id)
        export CP_DEPLOYMENT_ID="$2"
        shift # past argument
        shift # past value
        ;;
        -c|--install-config)
        export CP_INSTALL_CONFIG_FILE="$2"
        shift # past argument
        shift # past value
        ;;
        -m|--install-kube-master)
        export CP_INSTALL_KUBE_MASTER=1
        shift # past argument
        ;;
        -jc|--join-cluseter)
        export CP_JOIN_KUBE_CLUSTER=1
        shift # past argument
        ;;
        -e|--erase-data)
        export CP_FORCE_DATA_ERASE=1
        shift # past argument
        ;;
        -n|--external-host-dns)
        export CP_REGISTER_EXTERNAL_NAMES_IN_CLUSTER_DNS=1
        shift # past argument
        ;;
        --keep-kubedm-proxies)
        export CP_KUBE_KEEP_KUBEADM_PROXIES=1
        shift # past argument
        ;;
        -d|--docker)
        CP_DOCKERS_TO_INIT="$CP_DOCKERS_TO_INIT $2"
        shift # past argument
        shift # past value
        ;;
        -s|--service)
        enable_service "$2"
        shift # past argument
        shift # past value
        ;;
        -env|--environment)
        # Here we only collect list of var=value options. The will applied (exported) after the config file (CP_INSTALL_CONFIG_FILE) will be sourced
        # so command line options will have higher priority compared to the file
        EXPLICIT_ENV_OPTIONS+=("$2")
        shift # past argument
        shift # past value
        ;;
        -dt|--deployment-type)
        # New variable for K8s deployment type for example: classic, aws-native(Amazon Elastic Kubernetes Service), etc.
        export CP_DEPLOYMENT_TYPE="$2"
        shift # past argument
        shift # past value
        ;;
        -pc|--point-in-time-configuration)
        export CP_POINT_IN_TIME_CONFIGURATION_DIR="$2"
        shift # past argument
        shift # past value
        ;;
        -pcm|--point-in-time-configuration-modules)
        export CP_POINT_IN_TIME_CONFIGURATION_MODULES="$2"
        shift # past argument
        shift # past value
        ;;
        *)    # unknown option
        POSITIONAL+=("$1") # save it in an array for later
        shift # past argument
        ;;
    esac
    done
    set -- "${POSITIONAL[@]}" # restore positional parameters

    local cp_bad_command_msg="\"install\" or \"remove\" command shall be specified"
    if [[ "$#" == 0 ]] || [[ "$#" > 1 ]]; then
        cp_bad_command=1 
    elif [ "$1" != "install" ] && [ "$1" != "remove" ]; then
        cp_bad_command=1 
    fi

    if [ "$cp_bad_command" ]; then
        echo $cp_bad_command_msg
        return 1
    fi

    export CP_INSTALLER_COMMAND="$1"

    if [ -f "$VERSION_FILE_PATH" ]; then
        export CP_VERSION=$(cat "$VERSION_FILE_PATH")
        print_info "Version $CP_VERSION is being configured"
    else
        print_err "Unable to find an installation version file spec at $VERSION_FILE_PATH"
        return 1
    fi

    if [ -z "$CP_INSTALL_CONFIG_FILE" ]; then
        local point_in_time_configuration_install_config=$(is_module_available_in_point_in_time_configuration configmap)
        if [ "$point_in_time_configuration_install_config" ]; then
            print_info "install-config from point-in-time configuration: ${point_in_time_configuration_install_config} will be used."
            print_warn "To prevent data changes in $point_in_time_configuration_install_config it will be copied to Temp directory before processing"
            install_config_temp_dir=$(mktemp -d)
            local CONFIG_VARIABLES_TO_FILTER_OUT="${CP_POINT_IN_TIME_CONFIGURATION_CONFIGMAP_FILTEROUT:-CP_API_JWT_ADMIN|GITLAB_IMP_TOKEN|GITLAB_ROOT_TOKEN}"
            cp "$point_in_time_configuration_install_config" "$install_config_temp_dir/$(basename $point_in_time_configuration_install_config)"
            if [ "${CONFIG_VARIABLES_TO_FILTER_OUT}" ]; then
                sed -i -E "/$CONFIG_VARIABLES_TO_FILTER_OUT/d" "$install_config_temp_dir/$(basename $point_in_time_configuration_install_config)"
            fi
            CP_INSTALL_CONFIG_FILE="$install_config_temp_dir/install-config"
        else
            print_warn "-c|--install-config : path to the installation config not set - default configuration will be used"
            export CP_INSTALL_CONFIG_FILE="$INSTALL_SCRIPT_PATH/../install-config"
            mkdir -p $(dirname $CP_INSTALL_CONFIG_FILE)
        fi
    fi
    load_install_config "$CP_INSTALL_CONFIG_FILE"
    if [ $? -ne 0 ]; then
        print_err "Unable to load config from $CP_INSTALL_CONFIG_FILE"
        return 1
    fi

    if [ -z "$CP_CLOUD_CONFIG_PATH" ]; then
        print_warn "-a|--cloud-config : path to the cloud specific config not set - default configuration will be used"
        export CP_CLOUD_CONFIG_PATH="$INSTALL_SCRIPT_PATH/../cloud-configs/$CP_CLOUD_PLATFORM"
        export CP_CLOUD_CONFIG_FILE="$CP_CLOUD_CONFIG_PATH/cloud-config"
    fi
    # Cloud-specific config file is loaded to the environment and also appended to the $CP_INSTALL_CONFIG_FILE to make it's content available in the pods
    load_install_config "$CP_CLOUD_CONFIG_FILE" && \
    append_install_config "$CP_CLOUD_CONFIG_FILE"
    if [ $? -ne 0 ]; then
        print_err "Unable to load config from $CP_CLOUD_CONFIG_FILE"
        return 1
    fi

    # Add cloud platform information
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_CLOUD_PLATFORM" \
                        "$CP_CLOUD_PLATFORM"
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_CLOUD_REGION_ID" \
                        "$CP_CLOUD_REGION_ID"
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_CLOUD_INSTANCE_TYPE" \
                        "$CP_CLOUD_INSTANCE_TYPE"

     # Once all config files are loaded - apply command line parameters to override config files values
    for exp_env_option in "${EXPLICIT_ENV_OPTIONS[@]}"; do
        parse_env_option "$exp_env_option"
        if [ -z "$__parse_env_option_result__" ]; then continue; fi
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "$__parse_env_option_result__" \
                            "${!__parse_env_option_result__}"
    done

    if [ -z "$CP_CLUSTER_SSH_KEY" ] || [ ! -f "$CP_CLUSTER_SSH_KEY" ]; then
        print_err "Cluster SSH private key (used to access cloud nodes) is not defined or does not exist. Please specify a valid location using \"-env CP_CLUSTER_SSH_KEY=\""
        return 1
    fi

    if [ "$CP_CLOUD_PLATFORM" == "$CP_GOOGLE" ]; then
        if [ -z "$CP_PREF_CLUSTER_INSTANCE_NETWORK" ] || [ -z "$CP_PREF_CLUSTER_INSTANCE_SUBNETWORK" ]; then
            print_err "Network configuration for GCP cloud is required. Please specify a valid network using \"-env CP_PREF_CLUSTER_INSTANCE_NETWORK=\" and \"-env CP_PREF_CLUSTER_INSTANCE_SUBNETWORK=\""
            return 1
        fi
    fi

    set_service_host "CP_API_SRV_EXTERNAL_HOST" "CP_API_SRV_INTERNAL_HOST" && \
    set_service_host "CP_IDP_EXTERNAL_HOST" "CP_IDP_INTERNAL_HOST"  && \
    set_service_host "CP_DOCKER_EXTERNAL_HOST" "CP_DOCKER_INTERNAL_HOST" && \
    set_service_host "CP_EDGE_EXTERNAL_HOST" "CP_EDGE_INTERNAL_HOST"  && \
    set_service_host "CP_GITLAB_EXTERNAL_HOST" "CP_GITLAB_INTERNAL_HOST" && \
    set_service_host "CP_SHARE_SRV_EXTERNAL_HOST" "CP_SHARE_SRV_INTERNAL_HOST" && \
    set_service_host "CP_MLFLOW_EXTERNAL_HOST" "CP_API_SRV_EXTERNAL_HOST"

    if [ $? -ne 0 ]; then
        print_err "Unrecoverable error occured while setting services hosts, exiting"
        return 1
    fi

    if [ -z $CP_API_SRV_EXTERNAL_PORT ]; then
        print_warn "CP_API_SRV_EXTERNAL_PORT : API Service external port is not set - cluster internal port will be used by default"
    else
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_API_SRV_EXTERNAL_PORT" \
                            "$CP_API_SRV_EXTERNAL_PORT"
    fi

    if [ -z $CP_IDP_EXTERNAL_PORT ]; then
        print_warn "CP_IDP_EXTERNAL_HOST : IdP Service external port is not set - cluster internal port will be used by default"
    else
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_IDP_EXTERNAL_PORT" \
                            "$CP_IDP_EXTERNAL_PORT"
    fi

    if [ -z $CP_EDGE_EXTERNAL_PORT ]; then
        print_warn "CP_EDGE_EXTERNAL_PORT : EDGE Service external port is not set - cluster internal port will be used by default"
    else
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_EDGE_EXTERNAL_PORT" \
                            "$CP_EDGE_EXTERNAL_PORT"
    fi

    enable_services_from_point_in_time_configuration

    if [ $services_count == 0 ]; then
        print_warn "No specific services are specified, ALL will be installed"
        enable_all_services
    fi

    # WARN: Note that in some cases it can be suitable to define CP_OVERWRITE_SERVICES_ENABLED as -env option during a deploy
    # (f.i. In case of redeploy of existing deployment CP_OVERWRITE_SERVICES_ENABLED variable can be used to identify already deployed services that need to be proxied by edge service)
    # In this case this variable would be propagated to the current session and available here, because of function parse_env_option
    if [ -n "$CP_OVERWRITE_SERVICES_ENABLED" ]; then
        export CP_SERVICES_ENABLED=$CP_OVERWRITE_SERVICES_ENABLED
    fi
    #Propagate this variable in the ConfigMap to be used by Cloud-Pipeline services (e.g. edge) during runtime
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_SERVICES_ENABLED" \
                        "$CP_SERVICES_ENABLED"
    

    if [ -z "$CP_DEPLOYMENT_ID" ]; then
        export CP_DEPLOYMENT_ID=$(head /dev/urandom | tr -dc a-z | head -c 10)
        print_warn "Deployment ID is not set. Random ID will be used: ${CP_DEPLOYMENT_ID}. Please specify it using \"-id | --deployment-id\" option"
    fi
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_DEPLOYMENT_ID" \
                        "$CP_DEPLOYMENT_ID"


    export CP_DEPLOYMENT_TYPE="${CP_DEPLOYMENT_TYPE:-classic}"
    if [ "$CP_DEPLOYMENT_TYPE" != "aws-native" ] && [ "$CP_DEPLOYMENT_TYPE" != "classic" ]; then
        print_err "-dt / --deployment-type value $CP_DEPLOYMENT_TYPE is not supported! Supported values is: 'aws-native', 'classic'"
        return 1
    fi
    print_info "Deployment type: $CP_DEPLOYMENT_TYPE configured"
    # Check if required variables were specified.
    # Define additional variables for aws-native deployment type.
    if is_deployment_type_requested aws-native ; then
        if [ -z "$CP_KUBE_CLUSTER_NAME" ] || [ -z "$CP_KUBE_EXTERNAL_HOST" ] || [ -z "$CP_CSI_DRIVER_TYPE" ] || [ -z "$CP_CSI_EXECUTION_ROLE" ] || [ -z "$CP_SYSTEM_FILESYSTEM_ID" ] || [ -z "$CP_MAIN_SERVICE_ROLE" ] ; then
            print_err "For AWS native deployment you must set variable CP_KUBE_CLUSTER_NAME, CP_KUBE_EXTERNAL_HOST, CP_MAIN_SERVICE_ROLE, CP_CSI_DRIVER_TYPE, CP_SYSTEM_FILESYSTEM_ID and CP_CSI_EXECUTION_ROLE to mount EFS or FSx filesystem"
            return 1
        fi
        export CP_KUBE_DNS_DEPLOYMENT_NAME="coredns"
        export CP_EDGE_KUBE_SERVICES_TYPE="${CP_EDGE_KUBE_SERVICES_TYPE:-elb}"
    else
        # A classic deployment installs kube-dns, but a cluster brought up by a current kubeadm runs coredns,
        # so a name provided for this branch explicitly wins over the default
        export CP_KUBE_DNS_DEPLOYMENT_NAME="${CP_KUBE_DNS_DEPLOYMENT_NAME:-kube-dns}"
    fi
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_DEPLOYMENT_TYPE" \
                        "$CP_DEPLOYMENT_TYPE"
    # Propagate the DNS deployment name in the ConfigMap, the API uses it to restart the DNS after a NAT route change
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_KUBE_DNS_DEPLOYMENT_NAME" \
                        "$CP_KUBE_DNS_DEPLOYMENT_NAME"

    return 0
}

function is_kube_node_ready {
  local node_name=$1
  local node_status=$(kubectl get no "$node_name" -o json 2>/dev/null \
                            | jq '.status.conditions[] | select(.type=="Ready") | .status' -r)
  if [ "${node_status}" != "True" ]; then
      return 1
  fi
  return 0
}

function wait_kube_node_to_be_ready {
    node_name=$1
    threshold=${2:-30}
    count=1
    while [ $count -lt "$threshold" ]
    do
        count=$((count + 1))
        if is_kube_node_ready "$node_name"; then
            print_ok "Node $node_name is ready"
            return 0
        fi
        print_info "Waiting $node_name to be ready..."
        sleep 5
    done
    print_err "After $count attempts, $node_name still isn't ready."
    return 1
}

function get_kube_node_ip_list {
    local node_name="$1"
    local node_name_ext=$(kubectl get no "$node_name" -o json 2>/dev/null \
                            | jq '.status.addresses[] | select(.type=="ExternalIP") | .address' -r)
    local node_name_int=$(kubectl get no "$node_name" -o json 2>/dev/null \
                            | jq '.status.addresses[] | select(.type=="InternalIP") | .address' -r)
    echo $node_name_ext $node_name_int
}

function get_svc_preferred_external_ip {
    local source_explicit_ip="$1"
    local source_kube_node_name="$2"
    local source_kube_node_label="$3"

    local source_explicit_ip_value=
    local source_kube_node_name_value=
    local source_kube_node_label_value=
    local source_selected_ip=
    
    if [ "$source_explicit_ip" ]; then
        source_explicit_ip_value="${!source_explicit_ip}"
    fi
    if [ "$source_kube_node_name" ]; then
        source_kube_node_name_value="${!source_kube_node_name}"
        if [ "$source_kube_node_name_value" ]; then
            source_kube_node_name_value="$(get_kube_node_ip_list $source_kube_node_name_value)"
        fi
    fi
    if [ "$source_kube_node_label" ]; then
        source_kube_node_label_value="$source_kube_node_label"
        local source_kube_node_label_names_item_ip=
        source_kube_node_label_names=$(kubectl get no --selector "$source_kube_node_label_value" -o jsonpath='{.items[*].metadata.name}' 2>/dev/null)
        for source_kube_node_label_names_item in $source_kube_node_label_names; do
            source_kube_node_label_names_item_ip="$source_kube_node_label_names_item_ip $(get_kube_node_ip_list $source_kube_node_label_names_item)"
        done
        source_kube_node_label_value=$(echo $source_kube_node_label_names_item_ip)
    fi

    # CP_PREFERRED_SERVICE_EXTERNAL_IP_SOURCE can be one of:
    # - source_explicit_ip: defines explicit list of IPs
    # - source_kube_node_name: defines explicit name of the kube node
    # - source_kube_node_label: defines label, that will be used for search
    if [ "$CP_PREFERRED_SERVICE_EXTERNAL_IP_SOURCE" ]; then
        preferred_source_var_name="${CP_PREFERRED_SERVICE_EXTERNAL_IP_SOURCE}_value"
        source_selected_ip=${!preferred_source_var_name}
        if [ "$source_selected_ip" ]; then
            echo "$source_selected_ip"
            return 0
        fi
    fi

    # Otherwise check options one by one
    if [ "$source_explicit_ip_value" ]; then
        echo $source_explicit_ip_value
        return 0
    elif [ "$source_kube_node_name_value" ]; then
        echo $source_kube_node_name_value
        return 0
    elif [ "$source_kube_node_label_value" ]; then
        echo $source_kube_node_label_value
        return 0
    else
        return 1
    fi
}

function is_kube_dns_configured_for_custom_entries {
   kubectl get deployment ${CP_KUBE_DNS_DEPLOYMENT_NAME} -n kube-system -o yaml | grep -q "hostsdir=/etc/hosts.d"
   return $?
}

function prepare_kube_dns {
    local static_names="$1"

    if ! is_kube_dns_configured_for_custom_entries; then
        # 1. Grant "kube-dns" permissions to list the pods
        print_info "Granting 'clusterrole view' permissions to 'system:serviceaccount:kube-system:kube-dns'"
        kubectl create clusterrolebinding kube-dns-viewer-binding \
                                            --clusterrole view \
                                            --user system:serviceaccount:kube-system:kube-dns
        if [ $? -ne 0 ]; then
            print_warn "Unable to create clusterrolebinding for the kube-dns cluster viewer role. Deployment will proceed, but the pods DNS sync process won't work properly"
        fi

        # 2. Mount hosts config map into dnsmasq
        print_info "Configuring kube-dns for custom entries support"

        # Setting auth-zone allows to bypass IPv6 DNS query AAAA
        # https://unix.stackexchange.com/questions/720570/why-would-nslookup-return-a-response-then-timeout
        if [ "$CP_KUBE_DNS_AUTH_ZONE" ]; then
            _dnsmasq_auth_zone="{
                                    \"op\": \"add\",
                                    \"path\": \"/spec/template/spec/containers/1/args/-\",
                                    \"value\": \"--auth-zone=$CP_KUBE_DNS_AUTH_ZONE\"
                                },"
        fi

        kubectl patch deployment kube-dns \
            --namespace kube-system \
            --type='json' \
            -p="[
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/shareProcessNamespace\",
                        \"value\": true
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/volumes/-\",
                        \"value\": {
                            \"configMap\": {
                                \"name\": \"cp-dnsmasq-hosts\",
                                \"optional\": true
                            },
                            \"name\": \"cp-dnsmasq-hosts\"
                        }
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/volumes/-\",
                        \"value\": {
                            \"emptyDir\": {},
                            \"name\": \"cp-dnsmasq-pods\"
                        }
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/containers/1/volumeMounts/-\",
                        \"value\": {
                            \"mountPath\": \"/etc/hosts.d/hosts\",
                            \"name\": \"cp-dnsmasq-hosts\"
                        }
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/containers/1/volumeMounts/-\",
                        \"value\": {
                            \"mountPath\": \"/etc/hosts.d/pods\",
                            \"name\": \"cp-dnsmasq-pods\"
                        }
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/containers/1/args/-\",
                        \"value\": \"--dns-forward-max=5000\"
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/containers/1/args/-\",
                        \"value\": \"--hostsdir=/etc/hosts.d/hosts\"
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/containers/1/args/-\",
                        \"value\": \"--hostsdir=/etc/hosts.d/pods\"
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/containers/1/args/-\",
                        \"value\": \"--bind-interfaces\"
                    }, $_dnsmasq_auth_zone
                    {
                        \"op\": \"replace\",
                        \"path\": \"/spec/template/spec/containers/2/image\",
                        \"value\": \"gcr.io/google-containers/k8s-dns-sidecar:1.15.11\"
                    },
                    {
                        \"op\": \"add\",
                        \"path\": \"/spec/template/spec/containers/-\",
                        \"value\": {
                            \"command\": [
                                \"python\",
                                \"/sync-hosts.py\"
                            ],
                            \"image\": \"${CP_DOCKER_DIST_SRV}lifescience/cloud-pipeline:dns-hosts-sync-$CP_VERSION\",
                            \"imagePullPolicy\": \"IfNotPresent\",
                            \"name\": \"pods\",
                            \"volumeMounts\": [
                                {
                                    \"mountPath\": \"/etc/hosts.d/pods\",
                                    \"name\": \"cp-dnsmasq-pods\"
                                }
                            ]
                        }
                    }
                ]"
        if [ $? -ne 0 ]; then
            print_err "Unable to patch kube-dns deployment"
            return 1
        fi

        # 3. Wait for the pods restart
        kubectl rollout status deployment/kube-dns -n kube-system -w
        # Just in case...
        sleep 10
        
        print_ok "kube-dns is configured for custom entries support"
    else
        print_info "kube-dns seems to be already configured for custom entries support"
    fi

    # 2. Add ${static_names} to the kube-dns
    local custom_name_registration_results=0
    IFS="," read -ra static_names_arr <<< "$static_names"

    if [ "${#static_names_arr[@]}" == "0" ]; then
        print_info "Static custom DNS entries registration is not requested, skipping"
        return 0
    fi

    for name_pair in "${static_names_arr[@]}"; do
        static_name=
        static_ip=
        IFS="=" read -r static_name static_ip <<< "$name_pair"
        if [ "$static_name" ] && [ "$static_ip" ]; then
            register_custom_name_in_dns "$static_name" --ip "$static_ip"
            custom_name_registration_results=$?
        else
            print_warn "Cannot parse $name_pair name or ip is empty"
        fi
    done

    if [ $custom_name_registration_results -ne 0 ]; then
        print_err "Errors occured while registering custom DNS entries. Some of the names may not be resolved"
    else
        print_ok "All custom DNS entries are registered"
    fi
}

function get_kube_resource_spec_file_by_type {
    local original_spec_location="$1"
    local resource_type="$2"

    if [ "$resource_type" == "--svc" ]; then
        if [ -f "$original_spec_location" ]; then
            echo "$original_spec_location"
            return 0
        fi
        local spec_dir="$(dirname $original_spec_location)"
        local spec_file="$(basename $original_spec_location)"

        local spec_ext="${spec_file##*.}"
        local spec_file="${spec_file%.*}"
        local spec_suffix="${CP_KUBE_SERVICES_TYPE:-"node-port"}"
        
        echo "${spec_dir}/${spec_file}-${spec_suffix}.${spec_ext}"

    elif [ "$resource_type" == "--ktz" ]; then
        local spec_dir="$(basename $original_spec_location)"
        template_file="/tmp/cp_kube_res_${spec_dir}_${RANDOM}.yaml"
        kustomize build "$original_spec_location" > "$template_file"
        echo "$template_file"
    else
        local resolved_spec_location="$original_spec_location"
        # Here we should be dealing with dpl files
        if is_deployment_type_requested aws-native; then
            local spec_dir="$(dirname $original_spec_location)"
            local spec_file="$(basename $original_spec_location)"

            local spec_ext="${spec_file##*.}"
            local spec_file="${spec_file%.*}"
            local spec_suffix="awsn"
            local resolved_spec_location="${spec_dir}/${spec_file}-${spec_suffix}.${spec_ext}"
            if [ ! -f "${resolved_spec_location}" ]; then
                resolved_spec_location="$original_spec_location"
            fi
        fi
        echo "$resolved_spec_location"
    fi
}

function set_kube_service_external_ip {
    local result_var="$1"
    local source_explicit_ip="$2"
    local source_kube_node_name="$3"
    local source_kube_node_label="$4"

    if [ "$CP_KUBE_SERVICES_TYPE" != "external-ip" ]; then
        print_info "Services mode type is not \"external-ip\", external ip list WILL NOT be applied"
        return 0
    fi

    local result_ip_list=$(get_svc_preferred_external_ip "$source_explicit_ip" \
                                                        "$source_kube_node_name" \
                                                        "$source_kube_node_label")

    if [ -z "$result_ip_list" ]; then
        return 1
    fi

    local result_ip_list_yml=
    for result_ip in $result_ip_list; do
        result_ip_list_yml="${result_ip_list_yml}  - ${result_ip}\n"
    done
    result_ip_list_yml="$(echo -e "$result_ip_list_yml")"
    declare -xg "${result_var}"="${result_ip_list_yml}"
    return 0
}

function create_kube_resource {
    local spec_location="$1"
    local resource_type="$2"
    local action="${3:-create}"

    spec_file="$(get_kube_resource_spec_file_by_type "$spec_location" "$resource_type")"
    print_ok "Configured $spec_file as resource that will be applied."

    local updated_spec_file="/tmp/envsubsted_$(basename "${spec_file}")"
    envsubst < "$spec_file" > "$updated_spec_file"
    kubectl "${action}" -f "$updated_spec_file"
    rm -f "$updated_spec_file"
}

function register_svc_custom_names_in_cluster {
    local service_name="$1"
    local custom_name="$2"

    if [ "$CP_REGISTER_EXTERNAL_NAMES_IN_CLUSTER_DNS" == "1" ]; then
        register_custom_name_in_dns "$custom_name" --svc "$service_name"
        return $?
    else
        print_info "Custom name $custom_name DNS registration is skipped for $service_name as it was not requested. To make it work please specify \"-n|--external-host-dns\" option"
        return 0
    fi
}

function register_custom_name_in_dns {
    local custom_name="$1"
    # custom_target_type can be --ip <ip> or --svc <kube_svc_name>
    local custom_target_type="$2"
    local custom_target_value="$3"

    if [ "$custom_target_type" == "--svc" ]; then
        # If it is svc - get the cluster ip
        custom_target_value=$(get_service_cluster_ip "${custom_target_value}")
    fi

    print_info "Registering DNS entry $custom_name as $custom_target_value (source type: $custom_target_type)"
    print_info "CP_KUBE_DNS_DEPLOYMENT_NAME configured as ${CP_KUBE_DNS_DEPLOYMENT_NAME}."
    if [ "${CP_KUBE_DNS_DEPLOYMENT_NAME}" == "kube-dns" ]; then
        # Check config map with hosts exists
        if kubectl get cm cp-dnsmasq-hosts -n kube-system > /dev/null 2>&1; then
            # If so - add new/update existing entry
            current_custom_names="$(kubectl get cm cp-dnsmasq-hosts -n kube-system -o json | jq -r '.data.hosts')"
            if [ $? -ne 0 ]; then
                print_err "Unable to get current list of custom entries from cp-dnsmasq-hosts map. $custom_name for $custom_target_value WILL NOT be registered"
                return 1
            fi
            # Delete existing entry
            if grep -q " $custom_name" <<< "$current_custom_names"; then
                current_custom_names="$(sed "/ $custom_name/d" <<< "$current_custom_names")"
            fi
            # And add an update one
            current_custom_names="$current_custom_names\n${custom_target_value} ${custom_name}"
            # Escape the newlines
            current_custom_names="$(escape_string "$current_custom_names")"
            # Apply changes to the configmap
            kubectl patch cm cp-dnsmasq-hosts \
                -n kube-system \
                --type merge \
                -p "{\"data\":{\"hosts\":\"${current_custom_names}\"}}"
            if [ $? -ne 0 ]; then
                print_err "Unable to patch cp-dnsmasq-hosts map with $custom_name for ${custom_target_value}. Entry WILL NOT be registered"
                print_info "================"
                print_info "$current_custom_names"
                print_info "================"
                echo
                return 1
            fi

        else
            # Else create it from scratch
    cat <<EOF | kubectl apply -f -
apiVersion: v1
kind: ConfigMap
metadata:
  name: cp-dnsmasq-hosts
  namespace: kube-system
data:
  hosts: |
    ${custom_target_value} ${custom_name}
EOF
             if [ $? -ne 0 ]; then
                print_err "Unable to create cp-dnsmasq-hosts map with $custom_name for ${custom_target_value}. Entry WILL NOT be registered"
                return 1
            fi
        fi

        # Check if kube-dns is configured (e.g. if kube was deployed prior to this functionality added)
        if ! is_kube_dns_configured_for_custom_entries; then
            prepare_kube_dns
        fi

    elif [ "${CP_KUBE_DNS_DEPLOYMENT_NAME}" == "coredns" ]; then
      #TODO: is there a better way to compile the Corefile? right now it seems to be a fuzzy solution
      local compiled_corefile="/tmp/coredns-conf-${RANDOM}"
      local current_custom_names_file="/tmp/coredns-custom-hosts-${RANDOM}"

      kubectl get cm coredns -n kube-system -o json | jq -r '.data.Corefile' | grep -Pzo  '.*hosts.*(.*\n)*' | grep -Pzo '\s+\d+\.\d+\.\d+\.\d+.*' > $current_custom_names_file
      sed -i "/ $custom_name/d" $current_custom_names_file && \
      sed -i '/^$/d' $current_custom_names_file && \
      sed -i -e 's/^/    /' $current_custom_names_file

      cat > $compiled_corefile <<-EOF
apiVersion: v1
kind: ConfigMap
metadata:
  name: coredns
  namespace: kube-system
data:
  Corefile: |
    .:53 {
        errors
        health {
            lameduck 5s
        }
        ready
        kubernetes cluster.local in-addr.arpa ip6.arpa {
          pods insecure
          fallthrough in-addr.arpa ip6.arpa
        }
        hosts {
EOF

cat $current_custom_names_file >> $compiled_corefile

cat >> $compiled_corefile <<-EOF
            ${custom_target_value} ${custom_name}
            fallthrough
        }
        prometheus :9153
        forward . /etc/resolv.conf
        cache 30
        loop
        reload
        loadbalance
    }
EOF
      kubectl replace -f $compiled_corefile
      rm -rf $current_custom_names_file $compiled_corefile
    else
      print_err "Unsupported kube dns deployment type: ${CP_KUBE_DNS_DEPLOYMENT_NAME}."
      return 1
    fi

    # Trigger dns update (rollout)
    kubectl patch deployment ${CP_KUBE_DNS_DEPLOYMENT_NAME} \
        -n kube-system \
        --patch "{\"spec\": {\"template\": {\"metadata\": {\"annotations\": {\"cp-updated\": \"$(date)\"}}}}}"

    if [ $? -ne 0 ]; then
        print_err "Unable to trigger kube-dns redeployment map after adding $custom_name for ${custom_target_value}"
        return 1
    fi

    # Wait for the pods restart
    kubectl rollout status deployment/${CP_KUBE_DNS_DEPLOYMENT_NAME} -n kube-system -w
    # Just in case...
    sleep 10

    print_ok "Custom entry $custom_name for ${custom_target_value} is registered in the DNS"
}

function expose_cluster_port {
    local service_name="$1"
    local cluster_port="$2"
    local container_port="$3"

    kubectl patch svc "$service_name" \
        --type='json' \
        -p="[{\"op\":\"add\",\"path\":\"/spec/ports/-\",\"value\":{\"port\": $cluster_port, \"targetPort\": $container_port, \"name\": \"${service_name}-${cluster_port}-to-${container_port}\"}}]"
    
    if [ $? -ne 0 ]; then
        print_warn "Unable to expose port ${cluster_port} -> ${container_port} for the ${service_name} service. May be it is already exposed"
    else
        print_ok "Exposed port ${cluster_port} -> ${container_port} for the ${service_name} service"
    fi
}

function check_pod_is_ready {
    local pod_name="$1"
    stuck_pod=$(kubectl get pods $pod_name -o json | jq -r 'select(.status.phase != "Running" or ([ .status.conditions[] | select(.type == "Ready" and .status == "False") ] | length ) == 1 ) | .metadata.name')
    if [ -z "$stuck_pod" ]; then
        return 0
    else
        return 1
    fi
}

function check_pod_exists {
    local pod_name="$1"
    kubectl get pods $pod_name >/dev/null 2>&1
    return $?
}

function wait_for_deletion {
    local DEPLOYMENT_NAME=$1

    pods=$(get_deployment_pods $DEPLOYMENT_NAME)
    for p in $pods; do
        print_info "Waiting for pod \"$p\" final deletion and cleanup..."
        while check_pod_exists "$p"; do
            sleep 10
        done
        print_info "Pod $p is deleted"
    done
}

function wait_for_deployment {
    local DEPLOYMENT_NAME=$1
    sleep 5

    print_info "Waiting for deployment/pod $DEPLOYMENT_NAME creation..."
    set -o pipefail
    while "true"; do
        pods=$(get_deployment_pods $DEPLOYMENT_NAME)
        [ $? -eq 0 ] && [ "$pods" ] && break
    done
    set +o pipefail

    print_info "Deployment/pod $DEPLOYMENT_NAME created"
    for p in $pods; do
        print_info "Waiting for pod \"$p\" readiness..."
        while ! check_pod_is_ready "$p"; do
            sleep 10
        done
        print_ok "Pod $p is ready"
    done
}

function wait_for_service {
    local service_endpoint="$1"
    local expected_code="${2:-200}"
    sleep 5

    print_info "Waiting for service $service_endpoint and expecting HTTP $expected_code ..."
    while "true"; do
        service_response_code=$(curl -k -s -o /dev/null -I -w "%{http_code}" "$service_endpoint")
        if [ "$service_response_code" == "$expected_code" ]; then
            print_ok "Service $service_endpoint started (returned HTTP $service_response_code)"
            return
        fi
        sleep 10
    done
}

function execute_deployment_command {
    local DEPLOYMENT_NAME=$1
    local CONTAINER_NAME=$2
    local CMD="$3"
    # Pod propagation regulates on which amount of pods this command will be executed.
    # Should be one of [ALL, SINGLE_POD] or empty
    # ALL - command will run for all pods
    # SINGLE_POD - command will be executed only for first pod from the list
    local POD_PROPAGATION="${4:-ALL}"

    if [ "$CONTAINER_NAME" != "default" ]; then
        CONTAINER_NAME="--container $CONTAINER_NAME"
    else
        CONTAINER_NAME=
    fi

    pods=$(get_deployment_pods $DEPLOYMENT_NAME)
    if [ "$POD_PROPAGATION" == "SINGLE_POD" ]; then
        pods=(${pods[0]})
    fi

    for p in $pods; do
        bash -c "kubectl exec -i $CONTAINER_NAME $p -- $CMD"
    done
}

function delete_deployment_pods {
    local DEPLOYMENT_NAME=$1

    pods=$(get_deployment_pods $DEPLOYMENT_NAME)
    for p in $pods; do
        kubectl delete po $p --grace-period=0 --force
    done
}

function get_deployment_pods() {
    DEPLOYMENT_NAME=$1
    # Since pod name is: {deployment-name}-{replica-set-hash}-{pod-hash} we can assume that all pods that have such
    # name is related to the specific deployment
    _pods=$(kubectl get po 2>/dev/null | grep "^${DEPLOYMENT_NAME}" | cut -f1 -d' ' | grep -E "^${DEPLOYMENT_NAME}-[a-zA-Z0-9]+-[a-zA-Z0-9]+$")
    echo $_pods
}

function create_user_and_db {
    local DEPLOYMENT_NAME=$1
    local USERNAME=$2
    local PASSWORD=$3
    local DBNAME=$4

    if [ "$CP_FORCE_DATA_ERASE" ]; then
        print_info "Dropping user \"$USERNAME\" and database \"$DBNAME\""
        execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"DROP DATABASE $DBNAME;\""
        execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"DROP OWNED BY $USERNAME;\""
        execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"DROP USER $USERNAME;\""
    fi

    execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"CREATE EXTENSION IF NOT EXISTS pg_trgm;\""
    
    print_info "Creating user $USERNAME"
    execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"CREATE USER $USERNAME CREATEDB;\""
    execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"ALTER USER $USERNAME WITH SUPERUSER;\""

    print_info "Setting password for user $USERNAME"
    execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"ALTER USER $USERNAME WITH PASSWORD '$PASSWORD';\""

    print_info "Creating database $DBNAME"
    execute_deployment_command $DEPLOYMENT_NAME default "psql -U postgres -c \"CREATE DATABASE $DBNAME OWNER $USERNAME;\""
}

function delete_deployment_and_service {
    local NAME=$1
    local DATA_DIRS="$2"

    if kubectl get deployments $NAME &> /dev/null; then
        kubectl delete deployments $NAME --grace-period=0 --force
        delete_deployment_pods "$NAME"
    fi

    if kubectl get po $NAME &> /dev/null; then
        kubectl delete po $NAME --grace-period=0 --force
    fi

    wait_for_deletion $NAME

    if kubectl get svc $NAME &> /dev/null; then
        kubectl delete svc $NAME
    fi

    if [ "$CP_FORCE_DATA_ERASE" ]; then
        local secrets_template=${NAME//[^a-zA-Z_0-9]/-}
        for kube_secret in $(kubectl get secrets  2>/dev/null| grep "$secrets_template" | cut -f1 -d' '); do
            kubectl delete secrets "$kube_secret"
        done
        if [ "$DATA_DIRS" ]; then
            rm -rf $DATA_DIRS
            print_info "Directory(ies) removed: $DATA_DIRS"
        fi
    fi
}

function delete_cron_job_pods {
    local CRON_JOB_NAME=$1

    pods=$(get_cron_job_pods $CRON_JOB_NAME)
    for p in $pods; do
        kubectl delete po $p --grace-period=0 --force
    done
}

function get_cron_job_pods {
    local CRON_JOB_NAME=$1
    # CronJob pods are named {cronjob-name}-{schedule-timestamp}-{pod-hash}
    _pods=$(kubectl get po 2>/dev/null | grep "^${CRON_JOB_NAME}-" | cut -f1 -d' ')
    echo $_pods
}

function delete_cron_job {
    local NAME=$1
    local DATA_DIRS="$2"

    if kubectl get cronjob $NAME &> /dev/null; then
        kubectl delete cronjob $NAME --grace-period=0 --force
        delete_cron_job_pods "$NAME"
    fi

    if kubectl get po $NAME &> /dev/null; then
        kubectl delete po $NAME --grace-period=0 --force
    fi

    wait_for_deletion $NAME

    if [ "$CP_FORCE_DATA_ERASE" ]; then
        local secrets_template=${NAME//[^a-zA-Z_0-9]/-}
        for kube_secret in $(kubectl get secrets  2>/dev/null| grep "$secrets_template" | cut -f1 -d' '); do
            kubectl delete secrets "$kube_secret"
        done
        if [ "$DATA_DIRS" ]; then
            rm -rf $DATA_DIRS
            print_info "Directory(ies) removed: $DATA_DIRS"
        fi
    fi
}

function get_service_cluster_ip {
    local service_name="$1"
    local search_namespace="$2"
    [ ! "$search_namespace" ] && search_namespace="default"

    cluster_ip=$(kubectl get svc --namespace=$search_namespace $service_name -o jsonpath='{.spec.clusterIP}' 2>/dev/null)
    echo "$cluster_ip"
}

function is_ip {
    [[ $1 =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] && return 0
    return 1
}

function generate_self_signed_ca {
    local ca_cert_path="$CP_COMMON_CERT_DIR/ca-public-cert.pem"
    local ca_key_path="$CP_COMMON_CERT_DIR/ca-private-key.pem"

    if [ -f $ca_cert_path ] && [ -f $ca_key_path ]; then
        print_warn "-> CA Certificate ($ca_cert_path) and private key ($ca_key_path) already exist, new pair will NOT be generated"
        return 0
    fi

    mkdir -p "$CP_COMMON_CERT_DIR"
    openssl req -x509 \
                -new \
                -newkey rsa:2048 \
                -nodes \
                -subj "/CN=Cloud-Pipeline-$CP_DEPLOYMENT_ID" \
                -keyout $ca_key_path \
                -out $ca_cert_path \
                -days ${CP_COMMON_PKI_DURATION:-7300}
}

function generate_self_signed_key_pair {
    local force_self_sign="$1"
    if [ "$force_self_sign" == "force_self_sign" ]; then
        force_self_sign="true"
        shift
    fi

    local key_path="$1"
    shift

    local cert_path="$1"
    shift

    local subject="$1"
    shift

    local names=""
    if is_ip $subject; then 
        names="IP:$subject"
    else
        names="DNS:$subject"
    fi
    
    for name in "$@"; do
        if is_ip $name; then
            san_name="IP:$name"
        else
            san_name="DNS:$name"
        fi
        names="$names,$san_name"
    done
    
    openssl_config_options="/etc/ssl/openssl.cnf /usr/lib/ssl/openssl.cnf /etc/pki/tls/openssl.cnf"
    for openssl_config in $openssl_config_options; do
        if [ -f $openssl_config ]; then
            openssl_config_file=$openssl_config
            break
        fi
    done

    if [ -z "$openssl_config_file" ]; then
        print_err "OpenSSL config file not found, cannot generate self-signed certificate"
        return 1
    fi

    local key_dir=$(dirname $key_path)
    local cert_dir=$(dirname $cert_path)
    mkdir -p $key_dir
    mkdir -p $cert_dir

    if [ -f $key_path ] && [ -f $cert_path ]; then
        print_warn "-> Certificate ($cert_path) and private key ($key_path) already exist, new pair will NOT be generated"
    elif [ ! -f $key_path ] && [ -f $cert_path ]; then
        print_warn "-> Certificate ($cert_path) already exists but a private key ($key_path) DOES NOT exist, new pair will NOT be generated"
    else
        if [ "$CP_COMMON_SSL_SELF_SIGNED" == "true" ] || [ "$force_self_sign" == "true" ]; then
            openssl req -x509 -new -newkey rsa:2048 -nodes -subj "/CN=$subject" \
                            -keyout $key_path \
                            -out $cert_path \
                            -days ${CP_COMMON_PKI_DURATION:-7300} \
                            -reqexts SAN \
                            -extensions SAN \
                            -config <(cat $openssl_config_file \
                                <(printf "\n[SAN]\nsubjectAltName=$names"))
        else
            generate_self_signed_ca

            local csr_dir=$(dirname $cert_path)
            local csr_path=${csr_dir}/$(basename $cert_path).csr
            openssl req -new -newkey rsa:2048 -nodes -subj "/CN=$subject" \
                            -keyout $key_path \
                            -out $csr_path \
                            -reqexts SAN \
                            -extensions SAN \
                            -config <(cat $openssl_config_file \
                                <(printf "\n[SAN]\nsubjectAltName=$names"))
            openssl x509 -req \
                            -in $csr_path  \
                            -out $cert_path \
                            -days ${CP_COMMON_PKI_DURATION:-7300} \
                            -CA "$CP_COMMON_CERT_DIR/ca-public-cert.pem" \
                            -CAkey "$CP_COMMON_CERT_DIR/ca-private-key.pem" \
                            -CAcreateserial \
                            -extensions SAN \
                            -extfile <(cat $openssl_config_file \
                                <(printf "\n[SAN]\nsubjectAltName=$names"))

            # Add CA cert to the generated PEM
            cat "$CP_COMMON_CERT_DIR/ca-public-cert.pem" >> $cert_path
        fi
    fi
}

function generate_rsa_key_pair {
    local key_path="$1"
    local pub_path="$2"
    local stringify="$3"
    local cert_path="$4"

    if [ -f $key_path ] && [ -f $pub_path ]; then
        print_warn "-> Public key ($pub_path) and private key ($key_path) already exist, new RSA pair will NOT be generated"
    else
        openssl genpkey -algorithm RSA -out $key_path.tmp -pkeyopt rsa_keygen_bits:1024
        openssl rsa -pubout -in $key_path.tmp -out $pub_path.tmp

        if [ "$cert_path" ]; then
            openssl req -x509 -new -nodes -subj "/CN=Cloud pipeline" \
                        -days ${CP_COMMON_PKI_DURATION:-7300} \
                        -sha256 \
                        -extensions v3_ca \
                        -key $key_path.tmp \
                        -out $cert_path
        fi

        if [ "$stringify" == "stringify" ]; then
            # Remove first and last line (e.g. BEGIN/END CERTIFICATE) and also remove new lines
            sed '$d' < $key_path.tmp | sed "1d" | tr -d '\n' > $key_path
            sed '$d' < $pub_path.tmp | sed "1d" | tr -d '\n' > $pub_path
            rm -f $key_path.tmp $pub_path.tmp
        else
            mv $key_path.tmp $key_path
            mv $pub_path.tmp $pub_path
        fi
    fi
}

function is_service_requested {
    local service=${1//[^a-zA-Z_0-9]/_}
    [ "${!service}" == "1" ] || [ "$CP_INSTALL_SERVICES_ALL" == "1" ]
    return $?
}

function is_deployment_type_requested {
    local dt=$1
    [ "${dt}" == "$CP_DEPLOYMENT_TYPE" ]
    return $?
}

function is_install_requested {
    [ "$CP_INSTALLER_COMMAND" = "install" ]
    return $?
}


function generate_ssl_sso_certificates {
    local service_name="$1"
    local certificate_path="$2"
    local service_external_host="$3"
    local service_internal_host="$4"
    local certificate_name="$5"

    print_info "-> Creating self-signed SSL certificate for ${service_name} Service (${service_external_host}, ${service_internal_host})"
    generate_self_signed_key_pair   ${certificate_path}/ssl-private-key.pem \
                                    ${certificate_path}/ssl-public-cert.pem \
                                    ${service_external_host} \
                                    ${service_internal_host} && \
    openssl pkcs12 -export  -in ${certificate_path}/ssl-public-cert.pem \
                            -inkey ${certificate_path}/ssl-private-key.pem \
                            -out ${certificate_path}/cp-${certificate_name}-srv-ssl.p12 \
                            -name ssl \
                            -password pass:changeit

    print_info "-> Creating self-signed SSO certificate for ${service_name} Service (${service_external_host}, ${service_internal_host})"
    generate_self_signed_key_pair   force_self_sign \
                                        ${certificate_path}/sso-private-key.pem \
                                        ${certificate_path}/sso-public-cert.pem \
                                        ${service_external_host} \
                                        ${service_internal_host} && \
    openssl pkcs12 -export  -in ${certificate_path}/sso-public-cert.pem \
                                -inkey ${certificate_path}/sso-private-key.pem \
                                -out ${certificate_path}/cp-${certificate_name}-srv-sso.p12 \
                                -name sso \
                                -password pass:changeit
}

function configure_idp_metadata {
    local service_name="${1}"
    local metadata_file="${2}"
    local idp_external_host="${3}"
    local idp_external_port="${4}"
    local idp_internal_host="${5}"
    local idp_internal_port="${6}"
    local service_sso_endpoint_id="${7}"
    local certificate_dir="${8}"

    local metadata_exists=0
    local metadata_dir=$(dirname "${metadata_file}")

    print_info "-> Configuring SSO metadata for the ${service_name} Service"
    if [ -f "${metadata_file}" ]; then
        print_warn "SSO Metadata already exists at ${metadata_file}, it will be reused"
        metadata_exists=1
    else
        print_info "-> Trying to configure SSO metadata using basic IdP (from https://${idp_internal_host}:${idp_internal_port}/metadata)"
        mkdir -p "${metadata_dir}"
        # Note: HOST header is substituted with the external address, to generate valid binding URLs in the metadata file
        curl    "https://${idp_internal_host}:${idp_internal_port}/metadata" \
                    -o "${metadata_file}" \
                    -H "Host: ${idp_external_host}:${idp_external_port}" \
                    -s \
                    -k
        if [ $? -eq 0 ] && [ -f "${metadata_file}" ]; then
            metadata_exists=1
            idp_register_app "${service_sso_endpoint_id}" "${certificate_dir}/sso-public-cert.pem"
        fi
    fi

    if [ -z "$metadata_exists" ]; then
        print_warn "SSO Metadata was not provided explicitly and/or error occurred while getting it from the basic IdP"
        print_warn "${service_name} Service will attempt to start without metadata, but may fail to initialize"
    fi
}
