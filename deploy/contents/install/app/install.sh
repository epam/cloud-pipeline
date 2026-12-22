#!/bin/bash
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


##########
# Preflight setup
##########
INSTALL_SCRIPT_PATH="$( cd "$(dirname "$0")" ; pwd -P )"
export K8S_SPECS_HOME=${K8S_SPECS_HOME:-"$INSTALL_SCRIPT_PATH/../../k8s"}

source format-utils.sh
source install-utils.sh
source configure-utils.sh
source docker-utils.sh

print_ok "[Running preflight and dependencies checks]"
run_preflight $# || { print_err "Preflight checks failed, exiting"; exit 1; }
. install-common.sh
if ! init_cloud_config; then
    print_warn "Unable to determine cloud configuration, defaults will be used but installation may fail"
fi
echo

##########
# Configuration setup
##########
print_ok "[Running configuration setup]"

# This function parses any valid command line options and sources install-config file
parse_options "$@"
if [ $? -ne 0 ]; then
    print_err "Unable to setup installation configuration, exiting"
    exit 1
fi

init_service_versions
echo

##########
# Validate any extra configuration
##########
if ! validate_cloud_config; then
    print_err "Some of the configuration parameters are not set, or not set correctly, refusing to proceed. Please review any output above"
    exit 1
fi

##########
# Install kube master
##########

if is_deployment_type_requested classic; then
    print_ok "[Setting up Kube master]"

    KUBE_MASTER_IS_INSTALLED=0;
    kubectl get no >/dev/null 2>&1 && { KUBE_MASTER_IS_INSTALLED=1;  }

    if [ "$KUBE_MASTER_IS_INSTALLED" != 1 ] && [ "$CP_INSTALL_KUBE_MASTER" != 1 ]; then
    print_err "Kube master is not installed or cannot be accessed. Please run installation with -m|--install-kube-master to install master node or enable access to the master from a current node"
    exit 1
    fi

    if [ "$CP_INSTALL_KUBE_MASTER" == 1 ]; then
        if [ "$KUBE_MASTER_IS_INSTALLED" == 1 ]; then
            print_info "Kube master is already installed, skipping installation"
        else
            print_info "Starting Kube master installation"
            . install-master.sh
            if [ $? -ne 0 ]; then
                print_err "Errors occured during master installation - please review any output above"
                print_err "Aborting installation"
                exit 1
            fi

            export CP_KUBE_MIN_DNS_REPLICAS=${CP_KUBE_MIN_DNS_REPLICAS:-1}
            print_info "-> Enabling DNS autoscaling with a minimal replicas count: $CP_KUBE_MIN_DNS_REPLICAS"
            kubectl delete configmap "dns-autoscaler" --namespace "kube-system"
            delete_deployment_and_service "dns-autoscaler"
            create_kube_resource $K8S_SPECS_HOME/cp-dns-autoscale/cp-dns-autoscale-dpl.yaml
            print_info "-> Waiting for the DNS autoscaler to initialize"
            wait_for_deployment "dns-autoscaler"

            print_info "-> Configuring Kube DNS well-known entries"
            prepare_kube_dns "$CP_DNS_STATIC_ENTRIES"
        fi
    else
        print_info "Kube master installation skipped"
    fi
    echo

    # Initialize kube master host address
    print_ok "[Initialize Kube API address]"
    export CP_KUBE_EXTERNAL_HOST=${CP_KUBE_EXTERNAL_HOST:-${!CP_KUBE_EXTERNAL_HOST_TYPE}}
    update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_KUBE_EXTERNAL_HOST" \
                        "$CP_KUBE_EXTERNAL_HOST"

    CP_KUBE_INTERNAL_HOST=${CP_KUBE_INTERNAL_HOST:-"kubernetes.default.svc.cluster.local"}
    print_info "-> Kube API address is set to external: \"$CP_KUBE_EXTERNAL_HOST:$CP_KUBE_EXTERNAL_PORT\", internal: \"$CP_KUBE_INTERNAL_HOST:$CP_KUBE_INTERNAL_PORT\""

    CP_KUBE_DNS_HOST=$(get_service_cluster_ip "kube-dns" "kube-system")
    if ! grep $CP_KUBE_DNS_HOST /etc/resolv.conf -q; then
        sed -i "1s/^/nameserver $CP_KUBE_DNS_HOST\n/" /etc/resolv.conf
        print_info "-> Kube DNS is set to /etc/resolv.conf (nameserver $CP_KUBE_DNS_HOST)"
    fi

    if [ -z "$CP_PREF_CLUSTER_PROXIES_DNS_POST" ]; then
        export CP_PREF_CLUSTER_PROXIES_DNS_POST="$CP_KUBE_DNS_HOST"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_PREF_CLUSTER_PROXIES_DNS_POST" \
                        "$CP_PREF_CLUSTER_PROXIES_DNS_POST"
        print_warn "DNS proxy is not defined, kube-dns $CP_PREF_CLUSTER_PROXIES_DNS_POST will be used for all nodes. If other behavior is expected -please specify it using \"--env CP_PREF_CLUSTER_PROXIES_DNS_POST=\" option"
    fi
    echo

    # Get kubeadm token
    print_ok "[Configuring kubeadm credentials]"

    set -o pipefail
    export CP_KUBE_KUBEADM_TOKEN=$(kubeadm token list | tail -n 1 | cut -f1 -d' ')
    set +o pipefail
    if [ $? -ne 0 ]; then
        print_err "Errors occurred during retrieval of the kubeadm token. Please review any output above, exiting"
        exit 1
    else
        print_info "-> kubeadm token retrieved: $CP_KUBE_KUBEADM_TOKEN"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_KUBE_KUBEADM_TOKEN" \
                            "$CP_KUBE_KUBEADM_TOKEN"
    fi
    echo

    set -o pipefail
    export CP_KUBE_KUBEADM_CERT_HASH="$(openssl x509 -in /etc/kubernetes/pki/ca.crt -noout -pubkey | openssl rsa -pubin -outform DER 2>/dev/null | sha256sum | cut -d' ' -f1)"
    set +o pipefail
    if [ $? -ne 0 ]; then
        print_err "Errors occurred during retrieval of the kubeadm cert hash. Please review any output above, exiting"
        exit 1
    else
        print_info "-> kubeadm cert hash retrieved: $CP_KUBE_KUBEADM_CERT_HASH"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_KUBE_KUBEADM_CERT_HASH" \
                            "$CP_KUBE_KUBEADM_CERT_HASH"
    fi
    echo

    # Get kube account token
    print_ok "[Configuring kube node credentials]"

    set -o pipefail
    export CP_KUBE_NODE_TOKEN="$(kubectl --namespace=kube-system describe sa canal \
    | grep Tokens \
    | cut -d: -f2 \
    | xargs kubectl --namespace=kube-system get secret -o json \
    | jq -r '.data.token' \
    | base64 --decode)"
    set +o pipefail
    if [ $? -ne 0 ]; then
        print_err "Errors occurred during retrieval of the kube node token. Please review any output above, exiting"
        exit 1
    else
        print_info "-> kube node token retrieved: $CP_KUBE_ACCOUNT_TOKEN"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_KUBE_NODE_TOKEN" \
                            "$CP_KUBE_NODE_TOKEN"
    fi
    echo
elif is_deployment_type_requested aws-native; then
  print_info "-> Configuring access to the EKS cluster."
  aws eks update-kubeconfig --region "$CP_CLOUD_REGION_ID" --name "$CP_KUBE_CLUSTER_NAME"

  if [ $? -ne 0 ]; then
      print_err "Something was wrong, cannot configure kubeconfig for the EKS cluster."
      exit 1
  fi

  export CP_KUBE_KUBEADM_CERT_HASH="empty"
  export CP_KUBE_KUBEADM_TOKEN="empty"
  export CP_KUBE_NODE_TOKEN="empty"
  print_info "-> CP_KUBE_NODE_TOKEN, CP_KUBE_KUBEADM_TOKEN, CP_KUBE_KUBEADM_CERT_HASH will be set as 'empty' for '$CP_DEPLOYMENT_TYPE' deployment type"
  update_config_value "$CP_INSTALL_CONFIG_FILE" \
                      "CP_KUBE_KUBEADM_CERT_HASH" \
                      "$CP_KUBE_KUBEADM_CERT_HASH"
  update_config_value "$CP_INSTALL_CONFIG_FILE" \
                      "CP_KUBE_KUBEADM_TOKEN" \
                      "$CP_KUBE_KUBEADM_TOKEN"
  update_config_value "$CP_INSTALL_CONFIG_FILE" \
                      "CP_KUBE_NODE_TOKEN" \
                      "$CP_KUBE_NODE_TOKEN"
fi

if [ "$CP_JOIN_KUBE_CLUSTER" == "1" ]; then
    print_info "-> -jc|--join-cluster was provided, will try to join kube cluster with current instance"
    if is_deployment_type_requested aws-native ; then
        print_info "-> Joining EKS cluster..."
        if [ ! -f /etc/eks/bootstrap.sh ]; then
            print_err "Script /etc/eks/bootstrap.sh could not be found. Can't join EKS cluster. Did you use eks optimized AMI for this node?"
            exit 1
        fi

        /etc/eks/bootstrap.sh "$CP_KUBE_CLUSTER_NAME" --kubelet-extra-args "--node-labels=cloud-pipeline/cp-jump-server=true"
        if [ $? -ne 0 ]; then
            print_err "/etc/eks/bootstrap.sh failed to join node to the cluster."
            exit 1
        else
            _node_name="$HOSTNAME"
            wait_kube_node_to_be_ready "$_node_name"
            if [ $? -ne 0 ]; then
                print_err "Fail to join $_node_name in cluster $CP_KUBE_CLUSTER_NAME."
                exit 1
            fi
        fi

        CP_KUBE_DNS_HOST=$(get_service_cluster_ip "kube-dns" "kube-system")
        if ! grep $CP_KUBE_DNS_HOST /etc/resolv.conf -q; then
            sed -i "1s/^/nameserver $CP_KUBE_DNS_HOST\n/" /etc/resolv.conf
            print_info "-> Kube DNS is set to /etc/resolv.conf (nameserver $CP_KUBE_DNS_HOST)"
        fi
    else
        print_warn "-> There is no realization for cluster joining procedure for '$CP_DEPLOYMENT_TYPE' deployment type"
    fi
    if [ -z "$CP_PREF_CLUSTER_PROXIES_DNS_POST" ]; then
        export CP_PREF_CLUSTER_PROXIES_DNS_POST="$CP_KUBE_DNS_HOST"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                        "CP_PREF_CLUSTER_PROXIES_DNS_POST" \
                        "$CP_PREF_CLUSTER_PROXIES_DNS_POST"
        print_warn "DNS proxy is not defined, kube-dns $CP_PREF_CLUSTER_PROXIES_DNS_POST will be used for all nodes. If other behavior is expected -please specify it using \"--env CP_PREF_CLUSTER_PROXIES_DNS_POST=\" option"
    fi
fi

##########
# Setup config for Kube
##########
print_ok "[Creating Kube config map from \"$CP_INSTALL_CONFIG_FILE\"]"

# Cloud Credentials are set as a kubernetes secret
init_kube_secrets

# All config environment variables are set as a kubernetes configmap
init_kube_config_map
echo

##########
# Assign Kube nodes roles
##########
print_ok "[Creating roles to the Kube nodes]"

if is_deployment_type_requested classic; then
    KUBE_MASTER_NODE_NAME=$(kubectl get nodes --show-labels | grep -E 'node-role.kubernetes.io/(master|control-plane)' | cut -f1 -d' ')
elif is_deployment_type_requested aws-native; then
    KUBE_MASTER_NODE_NAME=$(kubectl get nodes --show-labels | grep "cloud-pipeline/node-group-type=system" | cut -f1 -d' ')
fi

# Allow to schedule API DB to the master
CP_DB_KUBE_NODE_NAME=${CP_DB_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-api-db to $CP_DB_KUBE_NODE_NAME"
kubectl label nodes "$CP_DB_KUBE_NODE_NAME" cloud-pipeline/cp-api-db="true" --overwrite

# Allow to schedule API Service to the master
CP_API_SRV_KUBE_NODE_NAME=${CP_API_SRV_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-api-srv to $CP_API_SRV_KUBE_NODE_NAME"
kubectl label nodes "$CP_API_SRV_KUBE_NODE_NAME" cloud-pipeline/cp-api-srv="true" --overwrite

# Allow to schedule GitLab DB to the master
CP_GITLAB_DB_KUBE_NODE_NAME=${CP_GITLAB_DB_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-gitlab-db to $CP_GITLAB_DB_KUBE_NODE_NAME"
kubectl label nodes "$CP_GITLAB_DB_KUBE_NODE_NAME" cloud-pipeline/cp-gitlab-db="true" --overwrite

# Allow to schedule GitLab to the master
CP_GITLAB_KUBE_NODE_NAME=${CP_GITLAB_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-git to $CP_GITLAB_KUBE_NODE_NAME"
kubectl label nodes "$CP_GITLAB_KUBE_NODE_NAME" cloud-pipeline/cp-git="true" --overwrite

# Allow to schedule GitLab to API sync job to the master
CP_SYNC_GIT_KUBE_NODE_NAME=${CP_SYNC_GIT_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-git-sync to $CP_SYNC_GIT_KUBE_NODE_NAME"
kubectl label nodes "$CP_SYNC_GIT_KUBE_NODE_NAME" cloud-pipeline/cp-git-sync="true" --overwrite

# Allow to schedule basic IdP to the master
CP_IDP_KUBE_NODE_NAME=${CP_IDP_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-idp to $CP_IDP_KUBE_NODE_NAME"
kubectl label nodes "$CP_IDP_KUBE_NODE_NAME" cloud-pipeline/cp-idp="true" --overwrite

# Allow to schedule EDGE to the master
CP_EDGE_KUBE_NODE_NAME=${CP_EDGE_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-edge to $CP_EDGE_KUBE_NODE_NAME"
kubectl label nodes "$CP_EDGE_KUBE_NODE_NAME" cloud-pipeline/cp-edge="true" --overwrite
kubectl label nodes "$CP_EDGE_KUBE_NODE_NAME" cloud-pipeline/role="EDGE" --overwrite
kubectl label nodes "$CP_EDGE_KUBE_NODE_NAME" cloud-pipeline/region="$CP_CLOUD_REGION_ID" --overwrite

# Allow to schedule notifier to the master
CP_NOTIFIER_KUBE_NODE_NAME=${CP_NOTIFIER_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-notifier to $CP_NOTIFIER_KUBE_NODE_NAME"
kubectl label nodes "$CP_NOTIFIER_KUBE_NODE_NAME" cloud-pipeline/cp-notifier="true" --overwrite

# Allow to schedule Docker registry to the master
CP_DOCKER_KUBE_NODE_NAME=${CP_DOCKER_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-docker-registry to $CP_DOCKER_KUBE_NODE_NAME"
kubectl label nodes "$CP_DOCKER_KUBE_NODE_NAME" cloud-pipeline/cp-docker-registry="true" --overwrite

# Allow to schedule Docker comp scanner to the master
CP_DOCKER_COMP_KUBE_NODE_NAME=${CP_DOCKER_COMP_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-docker-comp to $CP_DOCKER_COMP_KUBE_NODE_NAME"
kubectl label nodes "$CP_DOCKER_COMP_KUBE_NODE_NAME" cloud-pipeline/cp-docker-comp="true" --overwrite

# Allow to schedule GitLab Reader scanner to the master
CP_GITLAB_READER_NODE_NAME=${CP_GITLAB_READER_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-gitlab-reader to $CP_GITLAB_READER_NODE_NAME"
kubectl label nodes "$CP_GITLAB_READER_NODE_NAME" cloud-pipeline/cp-gitlab-reader="true" --overwrite

# Allow to schedule Clair scanner to the master
CP_CLAIR_KUBE_NODE_NAME=${CP_CLAIR_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-clair to $CP_CLAIR_KUBE_NODE_NAME"
kubectl label nodes "$CP_CLAIR_KUBE_NODE_NAME" cloud-pipeline/cp-clair="true" --overwrite

# Allow to schedule Search ELK to the master
CP_SEARCH_ELK_KUBE_NODE_NAME=${CP_SEARCH_ELK_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-search-elk to $CP_SEARCH_ELK_KUBE_NODE_NAME"
kubectl label nodes "$CP_SEARCH_ELK_KUBE_NODE_NAME" cloud-pipeline/cp-search-elk="true" --overwrite

# Allow to schedule Search service to the master
CP_SEARCH_KUBE_NODE_NAME=${CP_SEARCH_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-search-srv to $CP_SEARCH_KUBE_NODE_NAME"
kubectl label nodes "$CP_SEARCH_KUBE_NODE_NAME" cloud-pipeline/cp-search-srv="true" --overwrite

# Allow to schedule Heapster ELK to the master
CP_HEAPSTER_ELK_KUBE_NODE_NAME=${CP_HEAPSTER_ELK_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-heapster-elk to $CP_HEAPSTER_ELK_KUBE_NODE_NAME"
kubectl label nodes "$CP_HEAPSTER_ELK_KUBE_NODE_NAME" cloud-pipeline/cp-heapster-elk="true" --overwrite

# Allow to schedule Heapster service to the master
CP_HEAPSTER_KUBE_NODE_NAME=${CP_HEAPSTER_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-heapster to $CP_HEAPSTER_KUBE_NODE_NAME"
kubectl label nodes "$CP_HEAPSTER_KUBE_NODE_NAME" cloud-pipeline/cp-heapster="true" --overwrite

# Allow to schedule VM Monitor service to the master
CP_VM_MONITOR_KUBE_NODE_NAME=${CP_VM_MONITOR_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-vm-monitor to $CP_VM_MONITOR_KUBE_NODE_NAME"
kubectl label nodes "$CP_VM_MONITOR_KUBE_NODE_NAME" cloud-pipeline/cp-vm-monitor="true" --overwrite

# Allow to schedule Drive Mapping service to the master
CP_DRIVE_MAPPING_KUBE_NODE_NAME=${CP_DRIVE_MAPPING_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-dav to $CP_DRIVE_MAPPING_KUBE_NODE_NAME"
kubectl label nodes "$CP_DRIVE_MAPPING_KUBE_NODE_NAME" cloud-pipeline/cp-dav="true" --overwrite

# Allow to schedule Share service to the master
CP_SHARE_SRV_KUBE_NODE_NAME=${CP_SHARE_SRV_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-share-srv to $CP_SHARE_SRV_KUBE_NODE_NAME"
kubectl label nodes "$CP_SHARE_SRV_KUBE_NODE_NAME" cloud-pipeline/cp-share-srv="true" --overwrite

# Allow to schedule Billing service to the master
CP_BILLING_SRV_KUBE_NODE_NAME=${CP_BILLING_SRV_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-billing-srv to $CP_SHARE_SRV_KUBE_NODE_NAME"
kubectl label nodes "$CP_BILLING_SRV_KUBE_NODE_NAME" cloud-pipeline/cp-billing-srv="true" --overwrite

# Allow to schedule Share service to the master
CP_TP_KUBE_NODE_NAME=${CP_TP_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-tinyproxy to $CP_TP_KUBE_NODE_NAME"
kubectl label nodes "$CP_TP_KUBE_NODE_NAME" cloud-pipeline/cp-tinyproxy="true" --overwrite

# Allow to schedule policy-manager service to the master
CP_POLICY_MANAGER_KUBE_NODE_NAME=${CP_POLICY_MANAGER_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-run-policy-manager to $CP_POLICY_MANAGER_KUBE_NODE_NAME"
kubectl label nodes "$CP_POLICY_MANAGER_KUBE_NODE_NAME" cloud-pipeline/cp-run-policy-manager="true" --overwrite

# Allow to schedule Monitoring Service to the master
CP_MONITORING_SRV_KUBE_NODE_NAME=${CP_MONITORING_SRV_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-monitoring-srv to $CP_MONITORING_SRV_KUBE_NODE_NAME"
kubectl label nodes "$CP_MONITORING_SRV_KUBE_NODE_NAME" cloud-pipeline/cp-monitoring-srv="true" --overwrite

# Allow to schedule Storage Lifecycle Service to the master
CP_STORAGE_LIFECYCLE_SERVICE_KUBE_NODE_NAME=${CP_STORAGE_LIFECYCLE_SERVICE_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-storage-lifecycle-service to $CP_STORAGE_LIFECYCLE_SERVICE_KUBE_NODE_NAME"
kubectl label nodes "$CP_STORAGE_LIFECYCLE_SERVICE_KUBE_NODE_NAME" cloud-pipeline/cp-storage-lifecycle-service="true" --overwrite

# Allow to schedule Storage Async Task Service to the master
CP_STORAGE_ASYNC_TASK_SERVICE_KUBE_NODE_NAME=${CP_STORAGE_ASYNC_TASK_SERVICE_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-storage-async-task-service to $CP_STORAGE_ASYNC_TASK_SERVICE_KUBE_NODE_NAME"
kubectl label nodes "$CP_STORAGE_ASYNC_TASK_SERVICE_KUBE_NODE_NAME" cloud-pipeline/cp-storage-async-task-service="true" --overwrite

# Allow to schedule MLFlow to the master
MLFLOW_KUBE_NODE_NAME=${MLFLOW_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-storage-lifecycle-service to $MLFLOW_KUBE_NODE_NAME"
kubectl label nodes "$MLFLOW_KUBE_NODE_NAME" cloud-pipeline/cp-mlflow="true" --overwrite


# Allow to schedule Run cleanup job to the master
CLEANUP_RUN_JOB_KUBE_NODE_NAME=${CLEANUP_RUN_JOB_KUBE_NODE_NAME:-$KUBE_MASTER_NODE_NAME}
print_info "-> Assigning cloud-pipeline/cp-run-cleanup-job to $CLEANUP_RUN_JOB_KUBE_NODE_NAME"
kubectl label nodes "$CLEANUP_RUN_JOB_KUBE_NODE_NAME" cloud-pipeline/cp-run-cleanup-job="true" --overwrite


echo

##########
# Login docker distr registry
##########
print_ok "[Setting up docker distr registry credentials]"

if [ -z "$CP_DOCKER_DIST_SRV" ]; then
    print_warn "CP_DOCKER_DIST_SRV is not set, https://index.docker.io/v1/ is used to authenticate against docker dist registry and create a kube secret"
    export CP_DOCKER_DIST_SRV="https://index.docker.io/v1/"
fi

if [ "${CP_DOCKER_DIST_SRV: -1}" != "/" ]; then
    echo "CP_DOCKER_DIST_SRV doesn't end with '/': ${CP_DOCKER_DIST_SRV}, will additionally add it."
    export CP_DOCKER_DIST_SRV="${CP_DOCKER_DIST_SRV}/"
fi

if [ -z "$CP_DOCKER_DIST_USER" ] || [ -z "$CP_DOCKER_DIST_PASS" ]; then
    print_warn "CP_DOCKER_DIST_USER or CP_DOCKER_DIST_PASS is not set, proceeding without registry authentication"
else
    print_info "Logging docker into $CP_DOCKER_DIST_SRV as $CP_DOCKER_DIST_USER"
    docker login "$CP_DOCKER_DIST_SRV" \
                -u "$CP_DOCKER_DIST_USER" \
                -p "$CP_DOCKER_DIST_PASS"
    if [ $? -ne 0 ]; then
        print_err "Error occured while logging into the distr docker regsitry, exiting"
        exit 1
    fi
    print_info "Trying to delete previous kube secret if exists"
    kubectl delete secret cp-distr-docker-registry-secret

    print_info "Creating kube secret to pull images from $CP_DOCKER_DIST_SRV on behalf of $CP_DOCKER_DIST_USER"
    kubectl create secret   docker-registry \
                            cp-distr-docker-registry-secret \
                            --docker-server="$CP_DOCKER_DIST_SRV" \
                            --docker-username="$CP_DOCKER_DIST_USER" \
                            --docker-password="$CP_DOCKER_DIST_PASS" \
                            --docker-email="noone@nowhere.com"
fi
echo

# For aws-native deployment
if is_deployment_type_requested aws-native; then

   create_kube_resource "$K8S_SPECS_HOME"/cp-main-service-account/cp-main-service-account.yaml --res "delete"
   create_kube_resource "$K8S_SPECS_HOME"/cp-main-service-account/cp-main-service-account.yaml

   if [ "$CP_CSI_DRIVER_TYPE" = "efs" ]; then
      print_ok "[Starting install CSI driver in AWS EKS deployment]"
      create_kube_resource "$K8S_SPECS_HOME"/cp-system-fs-efs --ktz "delete"
      create_kube_resource "$K8S_SPECS_HOME"/cp-system-fs-efs --ktz
   elif [ "$CP_CSI_DRIVER_TYPE" = "fsx" ]; then
      print_ok "[Starting install FSX CSI driver in AWS EKS deployment]"
      create_kube_resource "$K8S_SPECS_HOME"/cp-system-fs-fsx --ktz "delete"
      create_kube_resource "$K8S_SPECS_HOME"/cp-system-fs-fsx --ktz
   else
      print_err "Unsupported CP_CSI_DRIVER_TYPE was provided."
      exit 1
   fi

fi


##########
# Run Pods
##########
CP_INSTALL_SUMMARY=

if is_install_requested; then
    CP_INSTALL_SUMMARY="\n[Summary]\nInstalled services are accessible via the following endpoints:"
fi

# API postgres db
if is_service_requested cp-api-db; then
    print_ok "[Starting postgres DB deployment]"

    print_info "-> Deleting existing instance of postgres DB"
    delete_deployment_and_service   "cp-api-db" \
                                    "/opt/postgresql"
    delete_deployment_and_service   "cp-bkp-worker-cp-api-db"


    if is_install_requested; then
        print_info "-> Deploying postgres DB"
        create_kube_resource $K8S_SPECS_HOME/cp-api-db/cp-api-db-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-api-db/cp-api-db-svc.yaml --svc

        print_info "-> Waiting for postgres DB to initialize"
        wait_for_deployment "cp-api-db"

        # Install the PSQL backup service
        export CP_BKP_SERVICE_NAME="cp-api-db"
        export CP_BKP_SERVICE_WD="/opt/postgresql/data/bkp"
        create_kube_resource $K8S_SPECS_HOME/cp-bkp-worker/cp-bkp-worker-dpl.yaml
        unset CP_BKP_SERVICE_NAME
        unset CP_BKP_SERVICE_WD

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-api-db: $PSG_HOST:$PSG_PORT"
    fi
    echo
fi

# SAML IdP
if is_service_requested cp-idp; then
    print_ok "[Starting IdP deployment]"

    print_info "-> Deleting existing instance of IdP"
    delete_deployment_and_service   "cp-idp" \
                                    "/opt/idp"

    if is_install_requested; then
        print_info "-> Creating self-signed SSL certificate for IdP (${CP_IDP_EXTERNAL_HOST}, ${CP_IDP_INTERNAL_HOST})"
        generate_self_signed_key_pair   $CP_IDP_CERT_DIR/ssl-private-key.pem \
                                        $CP_IDP_CERT_DIR/ssl-public-cert.pem \
                                        $CP_IDP_EXTERNAL_HOST \
                                        $CP_IDP_INTERNAL_HOST

        print_info "-> Creating self-signed certificate for IdP (${CP_IDP_EXTERNAL_HOST}, ${CP_IDP_INTERNAL_HOST})"
        generate_self_signed_key_pair   force_self_sign \
                                        $CP_IDP_CERT_DIR/idp-private-key.pem \
                                        $CP_IDP_CERT_DIR/idp-public-cert.pem \
                                        $CP_IDP_EXTERNAL_HOST \
                                        $CP_IDP_INTERNAL_HOST

        print_info "-> Deploying IdP"
        set_kube_service_external_ip CP_IDP_SVC_EXTERNAL_IP_LIST \
                                     CP_IDP_NODE_IP \
                                     CP_IDP_KUBE_NODE_NAME \
                                     "cloud-pipeline/cp-idp"
        if [ $? -ne 0 ]; then
            print_err "$CP_KUBE_SERVICES_TYPE services mode type is set, but set_kube_service_external_ip failed for cp-idp"
            exit 1
        fi
        create_kube_resource $K8S_SPECS_HOME/cp-idp/cp-idp-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-idp/cp-idp-svc.yaml --svc
        expose_cluster_port "cp-idp" \
                            "${CP_IDP_EXTERNAL_PORT}" \
                            "8080"
        register_svc_custom_names_in_cluster "cp-idp" "$CP_IDP_EXTERNAL_HOST"

        print_info "-> Waiting for IdP to initialize"
        wait_for_deployment "cp-idp"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-idp:"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nUsers auth:     https://$CP_IDP_EXTERNAL_HOST:$CP_IDP_EXTERNAL_PORT"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nAdministrating: https://$CP_IDP_EXTERNAL_HOST:$CP_IDP_EXTERNAL_PORT/admin"
    fi
    echo
fi

# Node logger - uploads compute host node logs (kubelet/docker/etc..) to the system bucket
print_ok "[Starting Node logger daemonset deployment]"

print_info "-> Deleting existing instance of Node logger daemonset"
kubectl delete daemonset cp-node-logger

print_info "-> Deploying Node logger daemonset"
create_kube_resource $K8S_SPECS_HOME/cp-node-logger/cp-node-logger-ds.yaml


# Heapster (CPU Utilization monitoring)
if is_service_requested cp-heapster; then
    print_ok "[Starting Heapster (CPU Utilization monitoring) service deployment]"

    print_info "-> Deleting existing instance of Heapster ELK service"
    delete_deployment_and_service   "cp-heapster-elk" \
                                    "/opt/heapster-elk"

    print_info "-> Deleting existing instance of Heapster service"
    delete_deployment_and_service   "cp-heapster" \
                                    "/opt/heapster"

    if is_install_requested; then
        print_info "-> Deploying Heapster ELK service"
        create_kube_resource $K8S_SPECS_HOME/cp-heapster/cp-heapster-elk-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-heapster/cp-heapster-elk-svc.yaml

        print_info "-> Waiting for Heapster ELK service to initialize"
        wait_for_deployment "cp-heapster-elk"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-heapster-elk:"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nElastic:   http://$CP_HEAPSTER_ELK_INTERNAL_HOST:$CP_HEAPSTER_ELK_INTERNAL_PORT"

        print_info "-> Deploying Heapster service"
        create_kube_resource $K8S_SPECS_HOME/cp-heapster/cp-heapster-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-heapster/cp-heapster-svc.yaml

        print_info "-> Waiting for Heapster service to initialize"
        wait_for_deployment "cp-heapster"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-heapster: http://$CP_HEAPSTER_INTERNAL_HOST:$CP_HEAPSTER_INTERNAL_PORT"
    fi
    echo
fi

# API Service
# FIXME 1. GPU spot nodes cannot start in AWS. Invalid AZ is seleted. On-demand works fine
if is_service_requested cp-api-srv; then
    print_ok "[Starting API Service deployment]"

    print_info "-> Deleting existing instance of API Service"
    delete_deployment_and_service   "cp-api-srv" \
                                    "/opt/api"
    delete_deployment_and_service   "cp-bkp-worker-cp-api-srv"

    if is_install_requested; then
        if is_service_requested cp-api-db; then
            print_info "-> Creating postgres DB user and schema for API Service"
            create_user_and_db  "cp-api-db" \
                                "$PSG_USER" \
                                "$PSG_PASS" \
                                "$PSG_DB"
        else
            print_warn "-> API DB is not requested to be deployed. Assume it is already prepared, or it is an external service and preconfigured with all required settings (PSG_USER, PSG_PASS, PSG_DB) in advance."
        fi


        generate_ssl_sso_certificates   "API" \
                                        "${CP_API_SRV_CERT_DIR}" \
                                        "${CP_API_SRV_EXTERNAL_HOST}" \
                                        "${CP_API_SRV_INTERNAL_HOST}" \
                                        "api"

        configure_idp_metadata  "API" \
                                "${CP_API_SRV_FED_META_DIR}/cp-api-srv-fed-meta.xml" \
                                "${CP_IDP_EXTERNAL_HOST}" \
                                "${CP_IDP_EXTERNAL_PORT}" \
                                "${CP_IDP_INTERNAL_HOST}" \
                                "${CP_IDP_INTERNAL_PORT}" \
                                "${CP_API_SRV_SSO_ENDPOINT_ID:-https://${CP_API_SRV_EXTERNAL_HOST}:${CP_API_SRV_EXTERNAL_PORT}/pipeline/}" \
                                "${CP_API_SRV_CERT_DIR}"

        print_info "-> Creating RSA key pair (JWT signing)"
        generate_rsa_key_pair   $CP_API_SRV_CERT_DIR/jwt.key.private \
                                $CP_API_SRV_CERT_DIR/jwt.key.public \
                                "stringify" \
                                $CP_API_SRV_CERT_DIR/jwt.key.x509

        print_info "-> Deploying API Service"
        set_kube_service_external_ip CP_API_SRV_SVC_EXTERNAL_IP_LIST \
                                     CP_API_SRV_NODE_IP \
                                     CP_API_SRV_KUBE_NODE_NAME \
                                     "cloud-pipeline/cp-api-srv"
        if [ $? -ne 0 ]; then
            print_err "$CP_KUBE_SERVICES_TYPE services mode type is set, but set_kube_service_external_ip failed for cp-api-srv"
            exit 1
        fi
        create_kube_resource $K8S_SPECS_HOME/cp-api-srv/cp-api-srv-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-api-srv/cp-api-srv-svc.yaml --svc
        expose_cluster_port "cp-api-srv" \
                            "${CP_API_SRV_EXTERNAL_PORT}" \
                            "8080"
        register_svc_custom_names_in_cluster "cp-api-srv" "$CP_API_SRV_EXTERNAL_HOST"

        print_info "-> Waiting for API Service to initialize"
        wait_for_deployment "cp-api-srv"

        print_info "-> Generating admin JWT token for admin user \"$CP_DEFAULT_ADMIN_NAME\""
        CP_API_JWT_ADMIN=$(execute_deployment_command cp-api-srv cp-api-srv "java  -jar /opt/api/jwt-generator.jar \
                                                                            --private $CP_API_SRV_CERT_DIR/jwt.key.private \
                                                                            --expires 94608000 \
                                                                            --claim user_id=1 \
                                                                            --claim user_name=$CP_DEFAULT_ADMIN_NAME \
                                                                            --claim role=ROLE_ADMIN \
                                                                            --claim group=ADMIN" "SINGLE_POD")
        if [ $? -ne 0 ]; then
            print_err "Error ocurred while generating admin JWT token, docker registry and edge services cannot be configured to integrate with the API Services"
        else
            export CP_API_JWT_ADMIN
            update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "CP_API_JWT_ADMIN" \
                                "$CP_API_JWT_ADMIN"
            init_kube_config_map
        fi

        print_info "-> Adding default Cloud region configuration"
        api_register_region
        if [ $? -ne 0 ]; then
            print_err "Error ocurred while adding default Cloud region configuration. This can be done manually using the GUI"
        else
            print_ok "Default Cloud region configuration is added"
        fi

        print_info "-> Setting API preference configuration"
        api_setup_base_preferences

        print_info "-> Adding system folder"
        api_register_system_folder

        if [ $? -eq 0 ]; then
            print_info "-> Attaching system storage"
            api_register_system_storage
        fi

        print_info "-> Registering Email templates (Email notification service itself will be installed afterwards)"
        api_register_email_templates

        # if -env CP_CUSTOM_USERS_SPEC= is specified - it will be used, otherwise default one will be tried ($OTHER_PACKAGES_PATH/prerequisites/users.json)
        print_info "-> Registering custom users in IdP and API services"
        api_register_custom_users "$CP_CUSTOM_USERS_SPEC"

        # Here we wait for the price list sync, this is required by the downstream services to manage the instance types configurations            
        if [ -z "$CP_CLOUD_REGION_INTERNAL_ID" ]; then
            print_warn "CP_CLOUD_REGION_INTERNAL_ID is not defined, assuming that a cloud region is not registered correctly previously. WILL NOT wait for price lists synchonization"
        else
            default_instance_type_poll_attempts=100
            default_instance_type_poll_timeout=10
            print_info "-> Verifying that all instance types are synced to the API DB (will poll $default_instance_type_poll_attempts times for the default instance type: ${CP_PREF_CLUSTER_INSTANCE_TYPE})"

            default_instance_type_result=1
            while [ $default_instance_type_result -ne 0 ] || [ ! "$default_instance_type_details" ]; do
                if [ "$default_instance_type_poll_attempts" == 0 ]; then
                    print_err "Unable to get information on the $CP_PREF_CLUSTER_INSTANCE_TYPE instance type after $default_instance_type_poll_attempts attempts"
                    break
                fi

                default_instance_type_details="$(api_get_cluster_instance_details "$CP_PREF_CLUSTER_INSTANCE_TYPE" "$CP_CLOUD_REGION_INTERNAL_ID")"
                default_instance_type_result=$?

                sleep $default_instance_type_poll_timeout
                default_instance_type_poll_attempts=$((default_instance_type_poll_attempts-1))
            done
            if [ "$default_instance_type_result" -eq 0 ]; then
                print_ok "Price list is synchronized to the API DB"
            fi
        fi

        # Install the API assets backup service
        export CP_BKP_SERVICE_NAME="cp-api-srv"
        export CP_BKP_SERVICE_WD="/opt/api/logs/bkp"
        export CP_BKP_SERVICE_KUBECTL_ARGS="-c cp-api-srv"
        create_kube_resource $K8S_SPECS_HOME/cp-bkp-worker/cp-bkp-worker-dpl.yaml
        unset CP_BKP_SERVICE_NAME
        unset CP_BKP_SERVICE_WD
        unset CP_BKP_SERVICE_KUBECTL_ARGS

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-api-srv: https://$CP_API_SRV_EXTERNAL_HOST:$CP_API_SRV_EXTERNAL_PORT/pipeline/"
    fi
    echo
fi

# Docker registry
if is_service_requested cp-docker-registry; then
    print_ok "[Starting Docker registry deployment]"

    check_enough_disk "${CP_KUBE_MASTER_DOCKER_MIN_DISK_MB:-102400}" \
                      "$CP_KUBE_MASTER_DOCKER_PATH" "/var/lib/docker"

    if [ $? -ne 0 ]; then
        print_err "!!! Docker images storage does not provide enough space (see above), subsequent images transfer (and overall installation) may fail !!!"
    fi

    print_info "-> Deleting existing instance of Docker registry"
    delete_deployment_and_service   "cp-docker-registry" \
                                    "/opt/docker-registry" \
                                    "/etc/docker/certs.d/*"

    if is_install_requested; then
        print_info "-> Creating self-signed certificate for Docker registry (${CP_DOCKER_EXTERNAL_HOST}, ${CP_DOCKER_INTERNAL_HOST})"
        generate_self_signed_key_pair   $CP_DOCKER_CERT_DIR/docker-private-key.pem \
                                        $CP_DOCKER_CERT_DIR/docker-public-cert.pem \
                                        $CP_DOCKER_EXTERNAL_HOST \
                                        $CP_DOCKER_INTERNAL_HOST

        print_info "-> Deploying Docker registry"
        set_kube_service_external_ip CP_DOCKER_SVC_EXTERNAL_IP_LIST \
                                     CP_DOCKER_NODE_IP \
                                     CP_DOCKER_KUBE_NODE_NAME \
                                     "cloud-pipeline/cp-docker-registry"
        if [ $? -ne 0 ]; then
            print_err "$CP_KUBE_SERVICES_TYPE services mode type is set, but set_kube_service_external_ip failed for cp-docker-registry"
            exit 1
        fi
        create_kube_resource $K8S_SPECS_HOME/cp-docker-registry/cp-docker-registry-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-docker-registry/cp-docker-registry-svc.yaml --svc
        expose_cluster_port "cp-docker-registry" \
                            "${CP_DOCKER_EXTERNAL_PORT}" \
                            "443"
        register_svc_custom_names_in_cluster "cp-docker-registry" "$CP_DOCKER_EXTERNAL_HOST"

        print_info "-> Waiting for Docker registry to initialize"
        wait_for_deployment "cp-docker-registry"

        print_info "-> Register docker registry in API Service"
        api_register_docker_registry
        CP_DOCKER_INSTALLED=$?
        if [ $CP_DOCKER_INSTALLED -ne 0 ]; then
            print_err "Default docker registry registration failed. You can configure it manually through the Cloud Pipeline GUI/API"
        fi

        print_info "-> Push base tools images into the docker registry"

        # if CP_DOCKER_MANIFEST_PATH provided explicitly - use it, otherwise check for the manifest
        # from point-in-time configuration or use default value
        if [ -z "${CP_DOCKER_MANIFEST_PATH}" ]; then
          docker_manifest_from_point_in_time_configuration=$(is_module_available_in_point_in_time_configuration tools)
          if [ "${docker_manifest_from_point_in_time_configuration}" ]; then
             CP_DOCKER_MANIFEST_PATH=$(dirname "$docker_manifest_from_point_in_time_configuration")
          else
             CP_DOCKER_MANIFEST_PATH="$INSTALL_SCRIPT_PATH/../../dockers-manifest"
          fi   
        fi

        if [ $CP_DOCKER_INSTALLED -eq 0 ] && [ -d "$CP_DOCKER_MANIFEST_PATH" ]; then
            docker_push_manifest "$(realpath $CP_DOCKER_MANIFEST_PATH)" "$CP_DOCKER_REGISTRY_ID"
            if [ $? -ne 0 ]; then
                print_err "Errors occured during dockers push/registritation. Some of the images may not be registered"
            else
                print_ok "All docker images are registered"
            fi
        else
            print_err "Default docker registry was not registered correctly or a manifest file is not available ($CP_DOCKER_MANIFEST_PATH), base tools images WILL NOT be pushed"
        fi
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-docker-registry: $CP_DOCKER_EXTERNAL_HOST:$CP_DOCKER_EXTERNAL_PORT"
    fi
    echo
fi

# EDGE
if is_service_requested cp-edge; then
    print_ok "[Starting EDGE deployment]"

    print_info "-> Deleting existing instance of EDGE"
    delete_deployment_and_service   "cp-edge" \
                                    "/opt/edge"

    if is_install_requested; then
        print_info "-> Creating self-signed SSL certificate for EDGE (${CP_EDGE_EXTERNAL_HOST}, ${CP_EDGE_INTERNAL_HOST})"
        generate_self_signed_key_pair   $CP_EDGE_CERT_DIR/ssl-private-key.pem \
                                        $CP_EDGE_CERT_DIR/ssl-public-cert.pem \
                                        $CP_EDGE_EXTERNAL_HOST \
                                        $CP_EDGE_INTERNAL_HOST

        export EDGE_EXTERNAL_SCHEMA="https"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "EDGE_EXTERNAL_SCHEMA" \
                                "$EDGE_EXTERNAL_SCHEMA"

        export API_EXTERNAL="https://$CP_API_SRV_EXTERNAL_HOST:$CP_API_SRV_EXTERNAL_PORT/pipeline/restapi/"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "API_EXTERNAL" \
                                "$API_EXTERNAL"

        export EDGE_EXTERNAL="$CP_EDGE_EXTERNAL_HOST:$CP_EDGE_EXTERNAL_PORT"
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "EDGE_EXTERNAL" \
                                "$EDGE_EXTERNAL"

        init_kube_config_map

        print_ok "-> EDGE addresses parameters set:"
        print_ok "   EDGE_EXTERNAL_SCHEMA:  $EDGE_EXTERNAL_SCHEMA"
        print_ok "   API_EXTERNAL:          $API_EXTERNAL"
        print_ok "   EDGE_EXTERNAL:         $EDGE_EXTERNAL"

        print_info "-> Deploying EDGE"
        # If the "ingress" service type is used - EDGE shall still use "external-ip" or "node-port", as EDGE will act as an ingress proxy
        # By default, "external-ip" is used. Unless overridden by "$CP_EDGE_KUBE_SERVICES_TYPE"
        # After the external ip is set - CP_KUBE_SERVICES_TYPE is reverted back to "ingress"
        CP_KUBE_SERVICES_TYPE_BKP="$CP_KUBE_SERVICES_TYPE"
        if [ "$CP_KUBE_SERVICES_TYPE" == "ingress" ]; then
            export CP_KUBE_SERVICES_TYPE="${CP_EDGE_KUBE_SERVICES_TYPE:-external-ip}"
            print_info "\"ingress\" service types are used for the deployment. EDGE will be deployed as ${CP_KUBE_SERVICES_TYPE}. If this is not desired, override this by setting \"-env CP_EDGE_KUBE_SERVICES_TYPE=\""
        fi

        set_kube_service_external_ip CP_EDGE_SVC_EXTERNAL_IP_LIST \
                                     CP_EDGE_NODE_IP \
                                     CP_EDGE_KUBE_NODE_NAME \
                                     "cloud-pipeline/cp-edge"
        if [ $? -ne 0 ]; then
            print_err "$CP_KUBE_SERVICES_TYPE services mode type is set, but set_kube_service_external_ip failed for cp-edge"
            exit 1
        fi
        create_kube_resource $K8S_SPECS_HOME/cp-edge/cp-edge-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-edge/cp-edge-svc.yaml --svc
        expose_cluster_port "cp-edge" \
                            "${CP_EDGE_EXTERNAL_PORT}" \
                            "8080"
        expose_cluster_port "cp-edge" \
                            "${CP_EDGE_WEB_EXTERNAL_PORT}" \
                            "8181"
        expose_cluster_port "cp-edge" \
                            "${CP_EDGE_CONNECT_EXTERNAL_PORT}" \
                            "8282"
        register_svc_custom_names_in_cluster "cp-edge" "$CP_EDGE_EXTERNAL_HOST"

        print_info "-> Waiting for EDGE to initialize"
        wait_for_deployment "cp-edge"

        print_info "-> Setting EDGE Service labels:"
        __edge_external_host__="cloud-pipeline/external-host=$CP_EDGE_EXTERNAL_HOST"
        echo $__edge_external_host__
        kubectl label svc cp-edge $__edge_external_host__

        __edge_external_port__="cloud-pipeline/external-port=$CP_EDGE_EXTERNAL_PORT"
        echo $__edge_external_port__
        kubectl label svc cp-edge $__edge_external_port__

        __edge_external_schema__="cloud-pipeline/external-scheme=$EDGE_EXTERNAL_SCHEMA"
        echo $__edge_external_schema__
        kubectl label svc cp-edge $__edge_external_schema__

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-edge: $EDGE_EXTERNAL_SCHEMA://$CP_EDGE_EXTERNAL_HOST:$CP_EDGE_EXTERNAL_PORT"

        export CP_KUBE_SERVICES_TYPE="$CP_KUBE_SERVICES_TYPE_BKP"
        unset CP_KUBE_SERVICES_TYPE_BKP
    fi
    echo
fi

# Gitlab postgres db
if is_service_requested cp-gitlab-db; then
    print_ok "[Starting GitLab postgres DB deployment]"

    if [ "$CP_GITLAB_VERSION" == "9" ]; then
        if [ "$GITLAB_DATABASE_VERSION" != "9.6" ]; then
            print_warn "CP_GITLAB_VERSION is 9 and GITLAB_DATABASE_VERSION is $GITLAB_DATABASE_VERSION, but probably should be 9.6! Installation will continue, but may fail."
        fi
    elif [ "$CP_GITLAB_VERSION" == "15" ]; then
        if [ "$GITLAB_DATABASE_VERSION" != "12.4" ]; then
            print_warn "CP_GITLAB_VERSION is 15 and GITLAB_DATABASE_VERSION is $GITLAB_DATABASE_VERSION, but probably should be 12.4! Installation will continue, but may fail."
        fi
    elif [ "$CP_GITLAB_VERSION" == "17" ]; then
        if [ "$GITLAB_DATABASE_VERSION" != "14.11" ]; then
            print_warn "CP_GITLAB_VERSION is 17 and GITLAB_DATABASE_VERSION is $GITLAB_DATABASE_VERSION, but probably should be 14.11! Installation will continue, but may fail."
        fi
    elif [ "$CP_GITLAB_VERSION" == "19" ]; then
        # GitLab 19 supports PostgreSQL 17 only, so any 17.x image tag will do
        if [ "${GITLAB_DATABASE_VERSION%%.*}" != "17" ]; then
            print_warn "CP_GITLAB_VERSION is 19 and GITLAB_DATABASE_VERSION is $GITLAB_DATABASE_VERSION, but probably should be 17! Installation will continue, but may fail."
        fi
    fi

    print_info "-> Deleting existing instance of GitLab postgres DB"
    delete_deployment_and_service   "cp-gitlab-db" \
                                    "/opt/gitlab-postgresql"
    delete_deployment_and_service   "cp-bkp-worker-cp-gitlab-db"

    if is_install_requested; then
        print_info "-> Deploying Gitlab postgres DB"
        create_kube_resource $K8S_SPECS_HOME/cp-gitlab-db/cp-gitlab-db-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-gitlab-db/cp-gitlab-db-svc.yaml

        print_info "-> Waiting for Gitlab postgres DB to initialize"
        wait_for_deployment "cp-gitlab-db"

        # Install the PSQL backup service
        export CP_BKP_SERVICE_NAME="cp-gitlab-db"
        export CP_BKP_SERVICE_WD="/opt/gitlab-postgresql/data/bkp"
        create_kube_resource $K8S_SPECS_HOME/cp-bkp-worker/cp-bkp-worker-dpl.yaml
        unset CP_BKP_SERVICE_NAME
        unset CP_BKP_SERVICE_WD

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-gitlab-db: $GITLAB_DATABASE_HOST:$GITLAB_DATABASE_PORT"
    fi
    echo
fi

# GitLab
# FIXME 1. External IP is used to configure client credentials in a container. Fix API?
if is_service_requested cp-git; then
    print_ok "[Starting GitLab deployment]"

    print_info "-> Deleting existing instance of GitLab"
    delete_deployment_and_service   "cp-git" \
                                    "/opt/gitlab"
    delete_deployment_and_service   "cp-bkp-worker-cp-git"

    if is_install_requested; then
        # GitLab 17 and later: the database gets the amcheck extension (18.4 and later require it),
        # there is no session API, the default root password is too weak, and a new token needs an expiry date
        gitlab_17_or_later="false"
        if [[ "$CP_GITLAB_VERSION" =~ ^[0-9]+$ ]] && [ "$CP_GITLAB_VERSION" -ge 17 ]; then
            gitlab_17_or_later="true"
        fi

      if is_service_requested cp-gitlab-db; then
          print_info "-> Creating postgres DB user and schema for GitLab"
          create_user_and_db  "cp-gitlab-db" \
                              "$GITLAB_DATABASE_USERNAME" \
                              "$GITLAB_DATABASE_PASSWORD" \
                              "$GITLAB_DATABASE_DATABASE"
      else
          print_warn "-> GitLab DB is not requested to be deployed. Assume it is already prepared, or it is an external service and preconfigured with all required settings (GITLAB_DATABASE_USERNAME, GITLAB_DATABASE_PASSWORD, GITLAB_DATABASE_DATABASE) in advance."
      fi

        # GitLab 18.4 and later require amcheck in their database. GitLab creates it only in the PostgreSQL bundled
        # into its image. It is created for 17 too, so that a later upgrade finds it
        if [ "$gitlab_17_or_later" == "true" ]; then
            print_info "-> Creating the amcheck extension in the GitLab database $GITLAB_DATABASE_DATABASE"
            if [ -z "$(get_deployment_pods cp-gitlab-db)" ] || \
               ! execute_deployment_command "cp-gitlab-db" default "psql -U postgres -d $GITLAB_DATABASE_DATABASE -c \"CREATE EXTENSION IF NOT EXISTS amcheck;\""; then
                print_warn "Unable to create the amcheck extension in the GitLab database $GITLAB_DATABASE_DATABASE: no cp-gitlab-db pod was found, or psql failed. GitLab 18.4 and later require it. Create it as the PostgreSQL superuser: CREATE EXTENSION IF NOT EXISTS amcheck;"
            fi
        fi

        print_info "-> Creating self-signed SSL certificate for GitLab (${CP_GITLAB_EXTERNAL_HOST}, ${CP_GITLAB_INTERNAL_HOST})"
        generate_self_signed_key_pair   $CP_GITLAB_CERT_DIR/ssl-private-key.pem \
                                        $CP_GITLAB_CERT_DIR/ssl-public-cert.pem \
                                        $CP_GITLAB_EXTERNAL_HOST \
                                        $CP_GITLAB_INTERNAL_HOST

        print_info "-> Creating self-signed SSO certificate for GitLab (${CP_GITLAB_EXTERNAL_HOST}, ${CP_GITLAB_INTERNAL_HOST})"
        generate_self_signed_key_pair   force_self_sign \
                                        $CP_GITLAB_CERT_DIR/sso-private-key.pem \
                                        $CP_GITLAB_CERT_DIR/sso-public-cert.pem \
                                        $CP_GITLAB_EXTERNAL_HOST \
                                        $CP_GITLAB_INTERNAL_HOST

        print_info "-> Deploying GitLab"

        # GitLab accepts at most 365 days. One day less leaves a margin for a time zone gap
        gitlab_token_lifetime_days=364

        if [ "$gitlab_17_or_later" == "true" ]; then
            export CP_GITLAB_SESSION_API_DISABLE="true"
            if [ "$GITLAB_ROOT_PASSWORD" == "Passw0rd" ]; then
                print_ok "CP_GITLAB_VERSION is $CP_GITLAB_VERSION and GITLAB_ROOT_PASSWORD was not provided, will generate random password."
                GITLAB_ROOT_PASSWORD=$(openssl rand -hex 8)
                export GITLAB_ROOT_PASSWORD
                update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                               "GITLAB_ROOT_PASSWORD" \
                                               "$GITLAB_ROOT_PASSWORD"
                init_kube_config_map
            fi
        fi

        set_kube_service_external_ip CP_GITLAB_SVC_EXTERNAL_IP_LIST \
                                     CP_GITLAB_NODE_IP \
                                     CP_GITLAB_KUBE_NODE_NAME \
                                     "cloud-pipeline/cp-git"
        if [ $? -ne 0 ]; then
            print_err "$CP_KUBE_SERVICES_TYPE services mode type is set, but set_kube_service_external_ip failed for cp-git"
            exit 1
        fi
        create_kube_resource $K8S_SPECS_HOME/cp-git/cp-git-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-git/cp-git-svc.yaml --svc
        expose_cluster_port "cp-git" \
                            "${CP_GITLAB_EXTERNAL_PORT}" \
                            "${CP_GITLAB_INTERNAL_PORT}"
        register_svc_custom_names_in_cluster "cp-git" "$CP_GITLAB_EXTERNAL_HOST"

        # For gitlab we are waiting for endpoint to be alive (return redirect to IdP) as kube readiness probe cannot handle redirects
        print_info "-> Waiting for GitLab to initialize"
        wait_for_service "https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/" "302"

        GITLAB_ROOT_TOKEN=""
        GITLAB_ROOT_TOKEN_ATTEMPTS=60
        CP_GITLAB_INIT_TIMEOUT=30
        if [ -z "$CP_GITLAB_SESSION_API_DISABLE" ] || [ "$CP_GITLAB_SESSION_API_DISABLE" != "true" ]; then
            print_info "-> Getting GitLab root's private_token (gitlab will be pinged $GITLAB_ROOT_TOKEN_ATTEMPTS times as it may still be not initialized...)"
            while [ -z "$GITLAB_ROOT_TOKEN" ] || [ "$GITLAB_ROOT_TOKEN" == "null" ]; do
                if [ "$GITLAB_ROOT_TOKEN_ATTEMPTS" == 0 ]; then
                    print_err "Unable to get GitLab root's private_token after $GITLAB_ROOT_TOKEN_ATTEMPTS attempts"
                    break
                fi
                GITLAB_ROOT_TOKEN=$(curl -k https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/api/v4/session -s -F "login=$GITLAB_ROOT_USER" -F "password=$GITLAB_ROOT_PASSWORD" | jq -r '.private_token')
                sleep 10
                GITLAB_ROOT_TOKEN_ATTEMPTS=$((GITLAB_ROOT_TOKEN_ATTEMPTS-1))
            done
        else
            print_info "-> Setting GitLab root's private_token"
            gitlab_token_expiration=""
            if [ "$gitlab_17_or_later" == "true" ]; then
              gitlab_token_expiration=", expires_at: ${gitlab_token_lifetime_days}.days.from_now"
            fi

            GITLAB_ROOT_TOKEN=$(openssl rand -hex 20)
            gitlab_access_tokens_scopes=${CP_GITLAB_ACCESS_TOKEN_SCOPES:-"'read_user','read_repository','api','read_api','write_repository','sudo'"}
            gitlab_set_token_cmd="token=User.find_by_username('$GITLAB_ROOT_USER').personal_access_tokens.create(scopes:[$gitlab_access_tokens_scopes], name:'CloudPipelineRootToken'$gitlab_token_expiration); token.set_token('$GITLAB_ROOT_TOKEN'); token.save!"
            gitlab_set_token_response=$(execute_deployment_command cp-git cp-git "gitlab-rails runner \"$gitlab_set_token_cmd\"")
            if [ $? -ne 0 ]; then
                print_err "Error occurred during adding GitLab root's private_token"
                print_err "$gitlab_set_token_response"
            else
                print_ok "GitLab root's private_token successfully added"
            fi
        fi

        if [ "$GITLAB_ROOT_TOKEN" ] && [ "$GITLAB_ROOT_TOKEN" != "null" ]; then
            print_ok "GitLab token retrieved: $GITLAB_ROOT_TOKEN"
            export GITLAB_ROOT_TOKEN
            update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "GITLAB_ROOT_TOKEN" \
                                "$GITLAB_ROOT_TOKEN"
            init_kube_config_map

            print_info "Waiting $CP_GITLAB_INIT_TIMEOUT seconds, before getting impersonation token (while root token is retrieved - gitlab may still fail with 502)"
            sleep $CP_GITLAB_INIT_TIMEOUT

            if [ "$CP_GITLAB_VERSION" != "9" ]; then
                # Enable web hooks to enable repository indexing for elastic search agent
                print_info "-> Enabling allow_local_requests_from_web_hooks_and_services in GitLab settings..."
                curl -k \
                     --request PUT --header "PRIVATE-TOKEN: $GITLAB_ROOT_TOKEN" \
                     "https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/api/v4/application/settings?allow_local_requests_from_web_hooks_and_services=true" &> /dev/null

                # Disable signup to restrict anyone with network access to the gitlab to register in the gitlab
                print_info "-> Disable signup_enabled in GitLab settings..."
                curl -k \
                     --request PUT --header "PRIVATE-TOKEN: $GITLAB_ROOT_TOKEN" \
                     "https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/api/v4/application/settings?signup_enabled=false" &> /dev/null
            fi

            print_info "-> Getting GitLab root's impersonation token"
            if [ "$gitlab_17_or_later" == "true" ]; then
                GITLAB_IMP_TOKEN=$(curl -k \
                                      --request POST \
                                      --silent \
                                      --header "PRIVATE-TOKEN: $GITLAB_ROOT_TOKEN" \
                                      --data "name=CloudPipeline" \
                                      --data "expires_at=$(date -u +%Y-%m-%d -d "+${gitlab_token_lifetime_days} days")" \
                                      --data "scopes[]=api" https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/api/v4/users/1/impersonation_tokens | jq -r '.token')

            else
                GITLAB_IMP_TOKEN=$(curl -k \
                                      --request POST \
                                      --silent \
                                      --header "PRIVATE-TOKEN: $GITLAB_ROOT_TOKEN" \
                                      --data "name=CloudPipeline" \
                                      --data "scopes[]=api" https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/api/v4/users/1/impersonation_tokens | jq -r '.token')
            fi

            if [ "$GITLAB_IMP_TOKEN" ] && [ "$GITLAB_IMP_TOKEN" != "null" ]; then
                print_ok "GitLab impersonation token retrieved: $GITLAB_IMP_TOKEN"
                export GITLAB_IMP_TOKEN
                update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                    "GITLAB_IMP_TOKEN" \
                                    "$GITLAB_IMP_TOKEN"
                init_kube_config_map

                print_info "-> Setting trust for GitLab SSL certificate in API Services"
                execute_deployment_command cp-api-srv cp-api-srv "/update-trust $CP_GITLAB_CERT_DIR/ssl-public-cert.pem cp-git"

                print_info "-> Register GitLab in API Services"
                print_info "Waiting $CP_GITLAB_INIT_TIMEOUT seconds, before registration (while health endpoint reported OK - gitlab may still fail with 502)"
                sleep $CP_GITLAB_INIT_TIMEOUT
                api_register_gitlab "$GITLAB_IMP_TOKEN"

                idp_register_app "${CP_GITLAB_SSO_ENDPOINT_ID:-https://${CP_GITLAB_EXTERNAL_HOST}:${CP_GITLAB_EXTERNAL_PORT}}" \
                                 "$CP_GITLAB_CERT_DIR/sso-public-cert.pem"

                print_info "-> Registering DataTransfer pipeline"
                api_register_data_transfer_pipeline

                print_info "-> Registering System Jobs pipeline"
                api_register_system_jobs_pipeline
            else
                print_err "Error occured while getting GitLab root's impersonation token (https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/). GitLab won't be registered, but this can be done manually from the Cloud Pipeline GUI/API"
            fi
        else
            print_err "Error occured while getting GitLab root's private_token (https://$CP_GITLAB_INTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/). GitLab won't be registered, but this can be done manually from the Cloud Pipeline GUI/API"
        fi

        # Install the GitLab backup service
        export CP_BKP_SERVICE_NAME="cp-git"
        export CP_BKP_SERVICE_WD="/opt/gitlab/data/bkp"
        create_kube_resource $K8S_SPECS_HOME/cp-bkp-worker/cp-bkp-worker-dpl.yaml
        unset CP_BKP_SERVICE_NAME
        unset CP_BKP_SERVICE_WD

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-git:"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nSAML Auth:       https://$CP_GITLAB_EXTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nLogin/Pass Auth: https://$CP_GITLAB_EXTERNAL_HOST:$CP_GITLAB_EXTERNAL_PORT/users/sign_in?auto_sign_in=false"
    fi
    echo
fi

# Git Sync
if is_service_requested cp-git-sync; then
    print_ok "[Starting Git Sync deployment]"

    print_info "-> Deleting existing instance of Git Sync"
    delete_deployment_and_service   "cp-git-sync" \
                                    "/opt/git-sync"

    if is_install_requested; then
        if [ -z "$CP_API_JWT_ADMIN" ]; then
            print_warn "API JWT token is not set via (CP_API_JWT_ADMIN). Process will proceed"
            print_warn "Make sure CP_API_JWT_ADMIN is available in the Kube \"cp-config-global\" configmap, otherwise - rerun cp-api and cp-git-sync deployment"
        fi
        print_info "-> Deploying Git Sync"
        create_kube_resource $K8S_SPECS_HOME/cp-git-sync/cp-git-sync-dpl.yaml

        print_info "-> Waiting for Git Sync to initialize"
        wait_for_deployment "cp-git-sync"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-git-sync: deployed"
    fi
    echo
fi

# GitLab Reader
if is_service_requested cp-gitlab-reader; then
    print_ok "[Starting GitLab Reader deployment]"

    print_info "-> Deleting existing instance of GitLab Reader"
    delete_deployment_and_service   "cp-gitlab-reader" \
                                    "/opt/gitlab-reader"

    if is_install_requested; then
        print_info "-> Deploying cp-gitlab-reader"
        create_kube_resource $K8S_SPECS_HOME/cp-gitlab-reader/cp-gitlab-reader-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-gitlab-reader/cp-gitlab-reader-svc.yaml

        print_info "-> Waiting for GitLab Reader to initialize"
        wait_for_deployment "cp-gitlab-reader"
        api_register_git_reader
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-gitlab-reader: deployed"
    fi
    echo
fi

# Docker comp scanner
if is_service_requested cp-docker-comp; then
    print_ok "[Starting Docker components scanner deployment]"

    print_info "-> Deleting existing instance of Docker components scanner"
    delete_deployment_and_service   "cp-docker-comp" \
                                    "/opt/docker-comp"

    if is_install_requested; then
        print_info "-> Deploying Docker components scanner"
        create_kube_resource $K8S_SPECS_HOME/cp-docker-comp/cp-docker-comp-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-docker-comp/cp-docker-comp-svc.yaml

        print_info "-> Waiting for Docker components scanner to initialize"
        wait_for_deployment "cp-docker-comp"

        CP_DOCKER_COMP_INIT_TIMEOUT=30
        print_info "-> Register Docker components scanner in API Services"
        print_info "Waiting $CP_DOCKER_COMP_INIT_TIMEOUT seconds, before registration (no health endpoint available to validate correctly)"
        sleep $CP_DOCKER_COMP_INIT_TIMEOUT
        api_register_docker_comp

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-docker-comp: http://${CP_DOCKER_COMP_INTERNAL_HOST}:${CP_DOCKER_COMP_INTERNAL_PORT}/dockercompscan/"
    fi
    echo
fi

# Clair
if is_service_requested cp-clair; then
    print_ok "[Starting Clair deployment]"

    if [ ! -n "${CP_CLAIR_VERSION}" ]; then 
        CP_CLAIR_VERSION="v4";
    fi
    if [ "${CP_CLAIR_VERSION}" == "v4" ] || [ "${CP_CLAIR_VERSION}" == "V4" ]; then
        CP_CLAIR_DOCKER_NAME="clair-v4"
        CP_CLAIR_HEALTH_ENDPOINT="/healthz"
    elif [ "${CP_CLAIR_VERSION}" == "v2" ] || [ "${CP_CLAIR_VERSION}" == "V2" ]; then
    	  CP_CLAIR_DOCKER_NAME="clair"
    	  CP_CLAIR_HEALTH_ENDPOINT="/health"
    else
    	  print_err "Unexpected Clair version: ${CP_CLAIR_VERSION}."
    	  exit 1
    fi

    print_info "-> Deleting existing instance of Clair"
    delete_deployment_and_service   "cp-clair" \
                                    "/opt/clair"

    if is_install_requested; then
        if is_service_requested cp-api-db; then
            print_info "-> Creating postgres DB user and schema for Clair"
            create_user_and_db  "cp-api-db" \
                                "$CP_CLAIR_DATABASE_USERNAME" \
                                "$CP_CLAIR_DATABASE_PASSWORD" \
                                "$CP_CLAIR_DATABASE_DATABASE"
        else
            print_warn "-> API DB is not requested to be deployed. Assume it is already prepared, or it is an external service and preconfigured with all required settings (CP_CLAIR_DATABASE_USERNAME, CP_CLAIR_DATABASE_PASSWORD, CP_CLAIR_DATABASE_DATABASE) in advance."
        fi

        print_info "-> Deploying Clair"

        export CP_CLAIR_DOCKER_NAME
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_CLAIR_DOCKER_NAME" \
                            "$CP_CLAIR_DOCKER_NAME"
        export CP_CLAIR_HEALTH_ENDPOINT
        update_config_value "$CP_INSTALL_CONFIG_FILE" \
                            "CP_CLAIR_HEALTH_ENDPOINT" \
                            "$CP_CLAIR_HEALTH_ENDPOINT"
        init_kube_config_map

        create_kube_resource $K8S_SPECS_HOME/cp-clair/cp-clair-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-clair/cp-clair-svc.yaml

        print_info "-> Waiting for Clair to initialize"
        wait_for_deployment "cp-clair"

        print_info "-> Register Clair in API Services"
        api_register_clair

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-clair: http://${CP_CLAIR_INTERNAL_HOST}:${CP_CLAIR_INTERNAL_PORT}"
    fi
    echo
fi

# Notifier
if is_service_requested cp-notifier; then
    print_ok "[Starting Email notifier deployment]"

    print_info "-> Deleting existing instance of the Email notifier"
    delete_deployment_and_service   "cp-notifier" \
                                    "/opt/notifier"

    if is_install_requested; then
        # SMTP is considered as a default notifier type
        if [ "$CP_NOTIFIER_SMTP_ENABLE" != "true" ] && [ "$CP_NOTIFIER_AZ_ENABLE" != "true" ]; then
            export CP_NOTIFIER_SMTP_ENABLE="true"
            update_config_value "$CP_INSTALL_CONFIG_FILE" \
                                "CP_NOTIFIER_SMTP_ENABLE" \
                                "$CP_NOTIFIER_SMTP_ENABLE"
        fi
        if [ "$CP_NOTIFIER_AZ_ENABLE" == "true" ]; then
            CP_NOTIFIER_PARAMETERS_LIST="CP_NOTIFIER_AZ_CLIENT_ID \
                                         CP_NOTIFIER_AZ_CLIENT_SECRET \
                                         CP_NOTIFIER_AZ_TENANT_ID \
                                         CP_NOTIFIER_AZ_SENDER"
        fi
        if [ "$CP_NOTIFIER_SMTP_ENABLE" == "true" ]; then
            CP_NOTIFIER_PARAMETERS_LIST="CP_NOTIFIER_SMTP_SERVER_HOST \
                                         CP_NOTIFIER_SMTP_SERVER_PORT \
                                         CP_NOTIFIER_SMTP_FROM \
                                         CP_NOTIFIER_SMTP_USER \
                                         CP_NOTIFIER_SMTP_PASS"
        fi
        if ! check_params_present "update_config" $CP_NOTIFIER_PARAMETERS_LIST; then
            print_err "Not all the notifier parameters are set ("$CP_NOTIFIER_PARAMETERS_LIST"). Email notifier service WILL NOT be installed. Please rerun installation with \"-s cp-notifier\" and all the parameters specified"
        else
            print_info "-> Deploying Email notifier"
            create_kube_resource $K8S_SPECS_HOME/cp-notifier/cp-notifier-dpl.yaml

            print_info "-> Waiting for the Email notifier to initialize"
            wait_for_deployment "cp-notifier"

            CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-notifier: deployed"
        fi
    fi
    echo
fi

# Search
if is_service_requested cp-search; then
    print_ok "[Starting Search service deployment]"

    print_info "-> Deleting existing instance of Search service"
    delete_deployment_and_service   "cp-search-srv" \
                                    "/opt/search"

    print_info "-> Deleting existing instance of Search ELK service"
    delete_deployment_and_service   "cp-search-elk" \
                                    "/opt/search-elk"



    if is_install_requested; then
        print_info "-> Deploying Search ELK service"
        if [ "$CP_SEARCH_ELK_TYPE" == "elasticsearch" ]; then
          create_kube_resource $K8S_SPECS_HOME/cp-search/cp-search-elk-dpl.yaml
          create_kube_resource $K8S_SPECS_HOME/cp-search/cp-search-elk-svc.yaml
          print_info "-> Waiting for Search ELK service to initialize"
          wait_for_deployment "cp-search-elk"
        else
          print_info "-> CP_SEARCH_ELK_DEPLOYMENT_TYPE was configured as '$CP_SEARCH_ELK_DEPLOYMENT_TYPE', cp-search-elk will not be deployed"
        fi

        create_kube_resource $K8S_SPECS_HOME/cp-search/cp-search-elk-curator-dpl.yaml
        print_info "-> Waiting for Search ELK curator service to initialize"
        wait_for_deployment "cp-search-elk-curator"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-search-elk:"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nElastic:   $CP_SEARCH_ELK_INTERNAL_SCHEME://$CP_SEARCH_ELK_INTERNAL_HOST:$CP_SEARCH_ELK_ELASTIC_INTERNAL_PORT"

        print_info "-> Deploying Search service"
        create_kube_resource $K8S_SPECS_HOME/cp-search/cp-search-srv-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-search/cp-search-srv-svc.yaml

        print_info "-> Waiting for Search service to initialize"
        wait_for_deployment "cp-search-srv"

        print_info "-> Registering Search service in API"
        api_register_search

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-search-srv: http://$CP_SEARCH_INTERNAL_HOST:$CP_SEARCH_INTERNAL_PORT"
    fi
    echo
fi

# VM Monitor
if is_service_requested cp-vm-monitor; then
    print_ok "[Starting VM Monitor service deployment]"

    print_info "-> Deleting existing instance of VM Monitor service"
    delete_deployment_and_service   "cp-vm-monitor" \
                                    "/opt/vm-monitor"
    if is_install_requested; then
        print_info "-> Deploying VM Monitor service"
        create_kube_resource $K8S_SPECS_HOME/cp-vm-monitor/cp-vm-monitor-dpl.yaml

        print_info "-> Waiting for VM Monitor service to initialize"
        wait_for_deployment "cp-vm-monitor"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-vm-monitor: deployed"
    fi
    echo
fi

# WebDav
if is_service_requested cp-dav; then
    print_ok "[Starting Drive Mapping service deployment]"

    print_info "-> Deleting existing instance of Drive Mapping service"
    delete_deployment_and_service   "cp-dav" \
                                    "/opt/dav"

    if is_install_requested; then
        print_info "-> Deploying Drive Mapping service"
        create_kube_resource $K8S_SPECS_HOME/cp-dav/cp-dav-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-dav/cp-dav-svc.yaml

        print_info "-> Waiting for Drive Mapping service to initialize"
        wait_for_deployment "cp-dav"

        print_info "-> Registering Drive Mapping service in API"
        api_register_drive_mapping

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-dav:"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nDrive Mapping (internal):      http://${CP_DAV_INTERNAL_HOST}:${CP_DAV_INTERNAL_PORT}/${CP_DAV_URL_PATH}"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nDrive Mapping (external):      ${CP_DAV_EXTERNAL_MAPPING_URL}"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nDrive Mapping Auth (external): ${CP_DAV_EXTERNAL_AUTH_URL}"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nSMB Auth (internal):           http://${CP_DAV_INTERNAL_HOST}:${CP_SMB_AUTH_PORT}/auth"
        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nSMB Auth (external):           ${CP_SMB_EXTERNAL_AUTH_URL}"
    fi
    echo
fi

# Share Service
if is_service_requested cp-share-srv; then
    print_ok "[Starting Share Service deployment]"

    print_info "-> Deleting existing instance of Share Service"
    delete_deployment_and_service   "cp-share-srv" \
                                    "/opt/share-srv"
    if is_install_requested; then
        generate_ssl_sso_certificates   "Share" \
                                        "${CP_SHARE_SRV_CERT_DIR}" \
                                        "${CP_SHARE_SRV_EXTERNAL_HOST}" \
                                        "${CP_SHARE_SRV_INTERNAL_HOST}" \
                                        "share"

        configure_idp_metadata  "Share" \
                                "${CP_SHARE_SRV_FED_META_DIR}/cp-share-srv-fed-meta.xml" \
                                "${CP_IDP_EXTERNAL_HOST}" \
                                "${CP_IDP_EXTERNAL_PORT}" \
                                "${CP_IDP_INTERNAL_HOST}" \
                                "${CP_IDP_INTERNAL_PORT}" \
                                "${CP_SHARE_SRV_SAML_ENDPOINT_ID:-https://${CP_SHARE_SRV_EXTERNAL_HOST}:${CP_SHARE_SRV_EXTERNAL_PORT}/proxy/}" \
                                "${CP_SHARE_SRV_CERT_DIR}"

        print_info "-> Deploying Share Service service"

        set_kube_service_external_ip CP_SHARE_SRV_SVC_EXTERNAL_IP_LIST \
                                     CP_SHARE_SRV_NODE_IP \
                                     CP_SHARE_SRV_KUBE_NODE_NAME \
                                     "cloud-pipeline/cp-share-srv"
        if [ $? -ne 0 ]; then
            print_err "$CP_KUBE_SERVICES_TYPE services mode type is set, but set_kube_service_external_ip failed for cp-share-srv"
            exit 1
        fi

        create_kube_resource $K8S_SPECS_HOME/cp-share-srv/cp-share-srv-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-share-srv/cp-share-srv-svc.yaml --svc
        expose_cluster_port "cp-share-srv" \
                            "${CP_SHARE_SRV_EXTERNAL_PORT}" \
                            "8080"
        register_svc_custom_names_in_cluster "cp-share-srv" "$CP_SHARE_SRV_EXTERNAL_HOST"

        print_info "-> Waiting for Share Service to initialize"
        wait_for_deployment "cp-share-srv"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\nShare Service: deployed"

        print_info "-> Registering Share Service in API"
        # Copy Share service metadata to API sso folder
        cp "${CP_SHARE_SRV_FED_META_DIR}/cp-share-srv-fed-meta.xml" "${CP_API_SRV_FED_META_DIR}/cp-share-srv-fed-meta.xml"
        api_register_share_service

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-share-srv: https://$CP_SHARE_SRV_EXTERNAL_HOST:$CP_SHARE_SRV_EXTERNAL_PORT/proxy/"
    fi
    echo
fi

# Tinyproxy
if is_service_requested cp-tinyproxy; then
    print_ok "[Starting Tinyproxy deployment]"

    print_info "-> Deleting existing instance of Tinyproxy"
    delete_deployment_and_service   "cp-tinyproxy" \
                                    "/opt/tinyproxy"

    if is_install_requested; then
        print_info "-> Deploying Tinyproxy"
        create_kube_resource $K8S_SPECS_HOME/cp-tinyproxy/cp-tinyproxy-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-tinyproxy/cp-tinyproxy-svc.yaml

        print_info "-> Waiting for Tinyproxy to initialize"
        wait_for_deployment "cp-tinyproxy"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-tinyproxy: Use http://${CP_TP_INTERNAL_HOST}:${CP_TP_INTERNAL_PORT} as an egress proxy"
    fi
    echo

    print_ok "[Starting Tinyproxy (sensitive) deployment]"
    print_info "-> Deleting existing instance of Tinyproxy (sensitive)"
    delete_deployment_and_service   "cp-sensitive-proxy" \
                                    "/opt/sensitive-proxy"

    if is_install_requested; then
        print_info "-> Deploying Tinyproxy"
        create_kube_resource $K8S_SPECS_HOME/cp-sensitive-proxy/cp-sensitive-proxy-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-sensitive-proxy/cp-sensitive-proxy-svc.yaml

        print_info "-> Waiting for Tinyproxy (sensitive) to initialize"
        wait_for_deployment "cp-sensitive-proxy"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-sensitive-proxy: Use http://${CP_SP_INTERNAL_HOST}:${CP_SP_INTERNAL_PORT} as an egress proxy"
    fi
    echo
fi

#Billing Service
if is_service_requested cp-billing-srv; then
    print_ok "[Starting Billing service deployment]"

    print_info "-> Deleting existing instance of Billing service"
    delete_deployment_and_service   "cp-billing-srv" \
                                    "/opt/billing"

    if is_install_requested; then
        print_info "-> Deploying Billing service"
        create_kube_resource $K8S_SPECS_HOME/cp-billing-srv/cp-billing-srv-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-billing-srv/cp-billing-srv-svc.yaml

        print_info "-> Waiting for Billing service to initialize"
        wait_for_deployment "cp-billing-srv"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-billing-srv: http://$CP_BILLING_INTERNAL_HOST:$CP_BILLING_INTERNAL_PORT"
    fi
    echo
fi

# Node reporter - serve node metrics api as well as monitor and report OOM related events
if is_service_requested cp-node-reporter; then
  print_ok "[Starting Node reporter daemonset deployment]"

  print_info "-> Deleting existing instance of Node reporter daemonset"
  kubectl delete daemonset cp-node-reporter
  if is_install_requested; then
    print_info "-> Deploying Node reporter daemonset"
    create_kube_resource $K8S_SPECS_HOME/cp-node-reporter/cp-node-reporter.yaml
  fi
fi

# Run-policy manager - monitor and manage network policies to implement restrictions on inter-run connections
if is_service_requested cp-run-policy-manager; then
  print_ok "[Starting run-policy manager deployment]"
  print_info "-> Deleting existing instance of run-policy manager"
  delete_deployment_and_service "cp-run-policy-manager" \
                                  "/opt/run-policy-manager"
  if is_install_requested; then
    print_info "-> Deploying run-policy manager"
    create_kube_resource $K8S_SPECS_HOME/cp-run-policy-manager/cp-run-policy-manager-dpl.yaml
    wait_for_deployment "cp-run-policy-manager"
  fi
fi

# Monitoring Service
if is_service_requested cp-monitoring-srv; then
    print_ok "[Starting Monitoring service deployment]"

    print_info "-> Deleting existing instance of Monitoring service"
    delete_deployment_and_service   "cp-monitoring-srv" \
                                    "/opt/monitoring"
    if is_install_requested; then
        print_info "-> Deploying Monitoring service"
        create_kube_resource $K8S_SPECS_HOME/cp-monitoring-srv/cp-monitoring-srv-dpl.yaml

        print_info "-> Waiting for Monitoring service to initialize"
        wait_for_deployment "cp-monitoring-srv"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-monitoring-srv: deployed"
    fi
    echo
fi

# Storage Lifecycle Service
if is_service_requested cp-storage-lifecycle-service; then
    print_ok "[Starting Storage Lifecycle Service deployment]"

    print_info "-> Deleting existing instance of Storage Lifecycle Service service"
    delete_deployment_and_service   "cp-storage-lifecycle-service" \
                                    "/opt/cp-sls"
    if is_install_requested; then
        print_info "-> Deploying cp-storage-lifecycle-service service"
        create_kube_resource $K8S_SPECS_HOME/cp-storage-lifecycle-service/cp-storage-lifecycle-service-dpl.yaml

        print_info "-> Waiting for cp-storage-lifecycle-service to initialize"
        wait_for_deployment "cp-storage-lifecycle-service"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-storage-lifecycle-service: deployed"
    fi
    echo
fi

# Storage Async Task Service
if is_service_requested cp-storage-async-task-service; then
    print_ok "[Starting Storage Async Task Service deployment]"

    print_info "-> Deleting existing instance of Storage Async Task Service service"
    delete_deployment_and_service   "cp-storage-async-task-service" \
                                    "/opt/cp-sats"
    if is_install_requested; then
        print_info "-> Deploying cp-storage-async-task-service service"
        create_kube_resource $K8S_SPECS_HOME/cp-storage-async-task-service/cp-storage-async-task-service-dpl.yaml

        print_info "-> Waiting for cp-storage-async-task-service to initialize"
        wait_for_deployment "cp-storage-async-task-service"

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-storage-async-task-service: deployed"
    fi
    echo
fi

# MLFlow
if is_service_requested cp-mlflow; then
    print_ok "[Starting MLFlow deployment]"

    print_info "-> Deleting existing instance of MLFlow"
    delete_deployment_and_service   "cp-mlflow" \
                                    "/opt/mlflow"

    if is_install_requested; then
        if is_service_requested cp-api-db; then
            print_info "-> Creating postgres DB user and schema for MLFlow"
            create_user_and_db  "cp-api-db" \
                                "$CP_MLFLOW_DATABASE_USERNAME" \
                                "$CP_MLFLOW_DATABASE_PASSWORD" \
                                "$CP_MLFLOW_DATABASE_NAME"
        else
            print_warn "-> API DB is not requested to be deployed. Assume it is already prepared, or it is an external service and preconfigured with all required settings (CP_MLFLOW_DATABASE_USERNAME, CP_MLFLOW_DATABASE_PASSWORD, CP_MLFLOW_DATABASE_NAME) in advance."
        fi

        print_info "-> Deploying MLFlow"

        create_kube_resource $K8S_SPECS_HOME/cp-mlflow/cp-mlflow-dpl.yaml
        create_kube_resource $K8S_SPECS_HOME/cp-mlflow/cp-mlflow-svc.yaml

        print_info "-> Waiting for MLFlow to initialize"
        wait_for_deployment "cp-mlflow"

        print_info "-> Register MLFlow in API Services"
        api_register_mlflow

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-mlflow: http://${CP_MLFLOW_INTERNAL_HOST}:${CP_MLFLOW_INTERNAL_PORT}/mlflow"
    fi
    echo
fi

# Run cleanup cron job
if is_service_requested cp-run-cleanup-job; then
    print_ok "[Starting Run Cleanup Job deployment]"

    print_info "-> Deleting existing instance of cp-run-cleanup-job"
    delete_cron_job "cp-run-cleanup-job" \
                    "/opt/cp-run-cleanup-job"

    if is_install_requested; then
        print_info "-> Deploying cp-run-cleanup-job service"
        # Run every day by default
        export CP_CLEANUP_RUNS_CRON_SCHEDULE="${CP_CLEANUP_RUNS_CRON_SCHEDULE:-0 0 * * *}"
        create_kube_resource $K8S_SPECS_HOME/cp-run-cleanup-job/cp-run-cleanup-job-config.yaml
        # batch/v1beta1 CronJob is the only one on Kubernetes 1.15 and is gone since 1.25
        if [ -z "$CP_KUBE_CRONJOB_API_VERSION" ]; then
            if kubectl api-versions | grep -qx batch/v1beta1; then
                export CP_KUBE_CRONJOB_API_VERSION=batch/v1beta1
            else
                export CP_KUBE_CRONJOB_API_VERSION=batch/v1
            fi
        fi
        create_kube_resource $K8S_SPECS_HOME/cp-run-cleanup-job/cp-run-cleanup-job-cron.yaml

        CP_INSTALL_SUMMARY="$CP_INSTALL_SUMMARY\ncp-run-cleanup-job: deployed"
    fi
    echo
fi


set_preferences_from_point_in_time_configuration
import_users_from_point_in_time_configuration

print_ok "Installation done"
echo -e $CP_INSTALL_SUMMARY
