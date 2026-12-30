# Deployment autoscaler

> [Issue #2639](https://github.com/epam/cloud-pipeline/issues/2639)

Deployment autoscaler horizontally autoscales both kubernetes deployments and kubernetes nodes in order to achieve some predefined target utilization.

## Deployment

In order to deploy deployment autoscaler for some kubernetes deployment use the following code snippet.

```bash
# Download deployment autoscaler resources
CP_WORKDIR="$(mktemp -d)"
CP_URL="https://raw.githubusercontent.com/epam/cloud-pipeline/release/0.16/deploy/contents/k8s/cp-deployment-autoscaler"
wget "${CP_URL}/cp-deployment-autoscaler-sa.yaml" -O "${CP_WORKDIR}/cp-deployment-autoscaler-sa.yaml"
wget "${CP_URL}/cp-deployment-autoscaler-dpl.yaml" -O "${CP_WORKDIR}/cp-deployment-autoscaler-dpl.yaml"
wget "${CP_URL}/config.json" -O "${CP_WORKDIR}/config.json"
# The platform's docker and kubernetes installer, for a custom instance init script
wget "https://raw.githubusercontent.com/epam/cloud-pipeline/release/0.16/scripts/autoscaling/init_multicloud_install_docker.sh" \
    -O "${CP_WORKDIR}/init_multicloud_install_docker.sh"

# Specify autoscaler settings
# The autoscaler runs in the namespace of the deployments it scales (its target.namespace)
export CP_DEPLOYMENT_AUTOSCALER_NAMESPACE="default"
export CP_DEPLOYMENT_AUTOSCALER_DEPLOYMENT_NAME="cp-api-srv-autoscaler"
export CP_DEPLOYMENT_AUTOSCALER_CONFIGMAP_NAME="${CP_DEPLOYMENT_AUTOSCALER_DEPLOYMENT_NAME}-config"
export CP_DEPLOYMENT_AUTOSCALER_CONFIG_FILE="${CP_WORKDIR}/config.json"
# Optional: a custom instance init script, see "Instance init script" below
export CP_DEPLOYMENT_AUTOSCALER_INIT_SCRIPT_FILE=""
export CP_DOCKER_DIST_SRV="${CP_DOCKER_DIST_SRV:-"quay.io/"}"
export CP_VERSION="${CP_VERSION:-"0.16"}"

# Prepare autoscaler configuration
nano "${CP_DEPLOYMENT_AUTOSCALER_CONFIG_FILE}"

# Create or replace autoscaler configuration
kubectl -n "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" create cm "${CP_DEPLOYMENT_AUTOSCALER_CONFIGMAP_NAME}" \
    --from-file="${CP_DEPLOYMENT_AUTOSCALER_CONFIG_FILE}" --dry-run -o yaml \
    | kubectl apply -f -
if [ "${CP_DEPLOYMENT_AUTOSCALER_INIT_SCRIPT_FILE}" ]; then
  kubectl -n "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" create cm "${CP_DEPLOYMENT_AUTOSCALER_CONFIGMAP_NAME}-init-script" \
      --from-file=init_multicloud.sh="${CP_DEPLOYMENT_AUTOSCALER_INIT_SCRIPT_FILE}" \
      --from-file=init_multicloud_install_docker.sh="${CP_WORKDIR}/init_multicloud_install_docker.sh" \
      --dry-run -o yaml \
      | kubectl apply -f -
fi

# Optional: the CA certificates of the docker registries, which node.docker_registry_certs refers to
# as /etc/docker-registry-certs/<file>. A registry's certificate is, for example, the one a platform node has
# in /etc/docker/certs.d/<registry>/ca.crt
export CP_DEPLOYMENT_AUTOSCALER_DOCKER_REGISTRY_CERTS_DIR=""
if [ "${CP_DEPLOYMENT_AUTOSCALER_DOCKER_REGISTRY_CERTS_DIR}" ]; then
  kubectl -n "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" create cm "${CP_DEPLOYMENT_AUTOSCALER_CONFIGMAP_NAME}-docker-registry-certs" \
      --from-file="${CP_DEPLOYMENT_AUTOSCALER_DOCKER_REGISTRY_CERTS_DIR}" --dry-run -o yaml \
      | kubectl apply -f -
fi

# The cloud credentials, if the autoscaler does not run in the default namespace.
# Without them the instance profile of the autoscaler's node is used.
if [ "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" != "default" ]; then
  kubectl get secret cp-cloud-credentials -o json \
      | jq 'del(.metadata.namespace, .metadata.uid, .metadata.resourceVersion, .metadata.creationTimestamp, .metadata.selfLink)' \
      | kubectl -n "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" apply -f -
fi

# Create or replace the autoscaler service account and deployment.
# An existing deployment is deleted first: its spec.selector cannot be changed in place,
# and the one of an autoscaler installed before differs
envsubst < "${CP_WORKDIR}/cp-deployment-autoscaler-sa.yaml" | kubectl apply -f -
# The old autoscaler's pod is waited for, so that two autoscalers never scale at the same time
if kubectl -n "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" get deploy "${CP_DEPLOYMENT_AUTOSCALER_DEPLOYMENT_NAME}"; then
  kubectl -n "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" delete deploy "${CP_DEPLOYMENT_AUTOSCALER_DEPLOYMENT_NAME}"
  while kubectl -n "${CP_DEPLOYMENT_AUTOSCALER_NAMESPACE}" get pods -o name \
          | grep -q "^pod/${CP_DEPLOYMENT_AUTOSCALER_DEPLOYMENT_NAME}-"; do
    sleep 5
  done
fi
envsubst < "${CP_WORKDIR}/cp-deployment-autoscaler-dpl.yaml" | kubectl apply -f -

# The autoscaler runs on a node with the following label, usually the master
kubectl label node "$(hostname)" cloud-pipeline/cp-deployment-autoscaler=true --overwrite

# Cleanup resources
rm -rf "${CP_WORKDIR}"
```

## Configuration

Deployment autoscaler parameter descriptions can be found in the following code snippet.

```json
{
  "target": {
    // Specifies kubernetes namespace of the deployments to autoscale. Defaults to "default".
    "namespace": "default",

    // Specifies kubernetes deployments to autoscale
    "deployments": [
      "cp-api-srv"
    ],
    
    // Specifies kubernetes labels of deployment nodes
    "labels": {
      "cloud-pipeline/cp-api-srv": "true"
    },
    
    // Specifies kubernetes labels of deployment transient nodes
    "transient_labels": {
      "cloud-pipeline/persistence": "transient"
    },

    // Specifies kubernetes taints of deployment transient nodes, as kubelet --register-with-taints items:
    // <key>[=<value>]:<NoSchedule|PreferNoSchedule|NoExecute>. The deployment shall tolerate them.
    // They keep the other pods off the nodes which the autoscaler launches. Defaults to none.
    "taints": [
      "cloud-pipeline/cp-api-srv=true:NoSchedule"
    ],
    
    // Specifies tags of deployment instances
    "tags": {
      "cloud-pipeline/environment": "dev",
      "cloud-pipeline/deployment": "cp-api-srv"
    },
    
    // Specifies tags of deployment transient instances
    "transient_tags": {
      "cloud-pipeline/persistence": "transient"
    },
    
    // Specifies kubernetes deployment labels to check for reserved pods
    "reserved_labels": [
      "cp-api-srv/service-leader"
    ],
    
    // Specifies instances which cannot be scaled down
    "forbidden_instances": [
      "i-12345678901234567"
    ],
    
    // Specifies kubernetes nodes which cannot be scaled down
    "forbidden_nodes": [
      "ip-123-45-6-789.eu-central-1.compute.internal"
    ]
  },
  "trigger": {
    // Specifies cluster nodes per target replicas coefficient.
    // The autoscaler tries to minimize a difference between 
    // the actual and target coefficient value by scaling replicas.
    // 0 disables it, for a deployment which load does not depend on the cluster size:
    // then replicas are scaled up by the threshold triggers below
    // and scaled down to limit.min_replicas_number when none of them fires.
    "cluster_nodes_per_target_replicas": 100,
    
    // Specifies target replicas per target nodes coefficient.
    // The autoscaler tries to minimize a difference between 
    // the actual and target coefficient value by scaling nodes.
    "target_replicas_per_target_nodes": 1,
    
    // Specifies number of memory pressured target nodes 
    // which triggers nodes/replicas scaling.
    "memory_pressured_nodes": 1,
    
    // Specifies number of disk pressured target nodes 
    // which triggers nodes/replicas scaling.
    "disk_pressured_nodes": 1,
    
    // Specifies number of pid pressured target nodes 
    // which triggers nodes/replicas scaling.
    "pid_pressured_nodes": 1,
    
    "cpu_utilization": {
      // Specifies percent of target nodes cpu utilization
      // which triggers nodes/replicas scaling ↑.
      "max": 90,
      
      // Specifies cpu utilization monitoring period in seconds.
      "monitoring_period": 600
    },
    
    "memory_utilization": {
      // Specifies percent of target nodes memory utilization  
      // which triggers nodes/replicas scaling ↑.
      "max": 90,
      
      // Specifies memory utilization monitoring period in seconds.
      "monitoring_period": 600
    }
  },
  "rules": {
    // Specifies how to handle instances which doesn't have corresponding nodes:
    //   SKIP - skips such instances explicit processing.
    //   STOP - terminates such instances.
    "on_lost_instances" : "SKIP|STOP",
    
    // Specifies how to handle nodes which doesn't have corresponding instances:
    //   SKIP - skips such nodes explicit processing.
    //   STOP - deletes such nodes.
    "on_lost_nodes": "SKIP|STOP",
    
    "on_threshold_trigger": {
      // Specifies how many extra replicas can be scaled ↑ if some threshold triggers.
      "extra_replicas": 2,
      
      // Specifies how many extra nodes can be scaled ↑ if some threshold triggers.
      "extra_nodes": 2
    }
  },
  "limit": {
    // Specifies minimum number of deployment nodes.
    "min_nodes_number": 1,
    
    // Specifies maximum number of deployment nodes.
    "max_nodes_number": 10,
    
    // Specifies minimum number of deployment replicas.
    "min_replicas_number": 1,
        
    // Specifies maximum number of deployment replicas.
    "max_replicas_number": 10,
    
    // Specifies minimum interval between two consequent scalings in seconds.
    "min_scale_interval": 300,
    
    // Specifies minimum trigger duration before scaling in seconds.
    "min_triggers_duration": 60
  },
  "instance": { 
    "instance_cloud": "aws",
    "instance_region": "eu-central-1",
    "instance_image": "ami-12345678901234567",
    "instance_type": "m5.xlarge",
    "instance_disk": 500,
    "instance_sshkey": "deploykey",
    "instance_subnet": "subnet-12345678",
    "instance_security_groups": [
      "sg-12345678"
    ],
    // Specifies instance profile of deployment instances. Empty launches them without one.
    "instance_role": "arn:aws:iam::123456789012:instance-profile/Cloud-Pipeline-Service",
    "instance_name": "cp-deployment-autoscaler-instance",
    "instance_init_script": "/opt/deployment-autoscaler/init_multicloud.sh"
  },
  "node": {
    "kube_token": "12345678901234567890123",
    "kube_ip": "123.45.6.789",
    "kube_port": "6443",
    "kube_dns_ip": "10.96.0.10",
    // Specifies shared lustre file system to mount on deployment nodes. Empty skips mounting.
    "aws_fs_url": "fs-12345678901234567.fsx.eu-central-1.amazonaws.com@tcp:/12345678",

    // Specifies shared file system mount point on deployment nodes. Defaults to /opt.
    "fs_mount_point": "/opt",

    // Specifies where docker and kubernetes are downloaded from, if the instance image has none.
    "global_distribution_url": "https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/",

    // Specifies /etc/hosts entries of deployment nodes, in the shape of the cloud region's well_known_hosts.
    // For example, the docker registry's host resolves to its cluster service. Defaults to none.
    "well_known_hosts": [
      {"host": "registry.example.com", "ip": "10.96.0.100"}
    ],

    // Specifies CA certificates of the docker registries which deployment nodes pull from:
    // a registry (host[:port]) and a PEM file in the autoscaler container.
    // A node gets each one as /etc/docker/certs.d/<registry>/ca.crt. Defaults to none.
    "docker_registry_certs": {
      "registry.example.com:443": "/etc/docker-registry-certs/registry.crt"
    },
    "http_proxy": "",
    "https_proxy": "",
    "no_proxy": ""
  },
  "timeout": {
    // Specifies node scaling ↑ polling timeout.
    "scale_up_node_timeout": 900,
    
    // Specifies node scaling ↑ polling delay.
    "scale_up_node_delay": 10,
    
    // Specifies instances scaling ↑ polling timeout.
    "scale_up_instance_timeout": 60,
    
    // Specifies instances scaling ↑ polling delay.
    "scale_up_instance_delay": 10,
    
    // Specifies node scaling ↓ polling timeout.
    // It is never less than the longest termination grace period of the node's pods.
    "scale_down_node_timeout": 120,
    
    // Specifies node scaling ↓ polling delay.
    "scale_down_node_delay": 10
  },
  "misc": {
    "boto3_retry_count": 10
  }
}
```

## Behaviour notes

- The configuration is checked when it is read. A missing required parameter, a timeout or a delay which is not
  a positive number, a mount point which is not a plain absolute path (`""` included), or a distribution URL
  which is not `https://` (`""` included) stops the scaling step with an error. Otherwise an explicit `0` or `""`
  is kept, where a missing parameter gets its default: `trigger.cluster_nodes_per_target_replicas` of `0`
  disables that trigger, and `node.aws_fs_url` of `""` skips the shared file system.
- The values which go into the instance init script (the `node` section, the labels and the taints) cannot
  contain `"`, `$`, `` ` ``, `\` or a line break: an instance is not launched with such a value.
- The user data of an instance is limited to 16 KB by the cloud. The init script and the docker and kubernetes
  installer take about 6 KB of it, and each docker registry certificate about 2 KB: about 4 certificates fit.
  An instance whose user data exceeds the limit is not launched.

- Target nodes are the nodes which have any of `target.labels`. The nodes which the autoscaler
  launches get `target.labels`, `target.transient_labels` and `target.taints`. Only the transient
  nodes are scaled down, so the nodes of the deployment which exist before the autoscaler are kept.
- A transient node which has a running pod of another workload (in any namespace, except daemon set and
  static pods) is reserved and is not scaled down. Give the deployment its own node label, which nothing else selects,
  and taint its transient nodes, so that other pods do not land on them.
- To scale nodes down, the nodes without target pods are selected first. A node is cordoned and its
  pods are deleted, each with its own termination grace period, before the node and its instance
  are deleted.
- The deployment shall run one replica per node (`trigger.target_replicas_per_target_nodes` of 1),
  for example with the pod anti-affinity by `kubernetes.io/hostname`. Otherwise a new replica can be
  scheduled to an existing node, and the new node stays unused.
- The scaling triggers are the target nodes' pressure conditions and cpu and memory utilization
  from `cp-heapster-elk` (written by heapster or by `cp-metrics-collector`), or from the AWS OpenSearch
  domain that takes its place. Pending pods do not trigger scaling.
- The address of `cp-heapster-elk` or the domain comes from `cp-config-global`, which exists in the `default`
  namespace only. In another namespace, set `CP_HEAPSTER_ELK_INTERNAL_SCHEME`, `CP_HEAPSTER_ELK_INTERNAL_HOST`,
  `CP_HEAPSTER_ELK_INTERNAL_PORT` and `CP_HEAPSTER_ELK_AUTH_SECRET` in the `env` of the deployment to use a domain.

## Instance init script

The autoscaler launches an instance with `instance.instance_init_script` as its user data, which
joins the instance to the cluster. The image's own script `/opt/deployment-autoscaler/init_multicloud.sh`
expects an image with docker, kubeadm and kubelet (the cluster's version) installed, such as the
platform's cluster node image, or installs them as the platform's node init script does: with
`init_multicloud_install_docker.sh` (`scripts/autoscaling`, put beside the init script in the image and packed with it
into the user data), which downloads docker and kubernetes from `node.global_distribution_url`
(`https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/` by default). It loads the system pods' images as the platform's node init script does: the ones of
`node.global_distribution_url` for the node's kubernetes version (for 1.15.4, flannel 0.26.4 among them, tagged as the
0.11.0 which the canal daemon set runs), or, only if a download fails, the ones the image has in
`/opt/docker-system-images`. It mounts `node.aws_fs_url` to `node.fs_mount_point` with the lustre
client, which it installs on Amazon Linux 2 and 2023.

A custom script is put into the `<configmap name>-init-script` configmap (see `CP_DEPLOYMENT_AUTOSCALER_INIT_SCRIPT_FILE`
above) and set as `"instance_init_script": "/etc/init-script/init_multicloud.sh"`. To install docker and
kubernetes, the configmap shall also have `init_multicloud_install_docker.sh`. The files packed beside the
script are in its directory: `well_known_hosts`, the lines to append to `/etc/hosts`, and
`docker-certs/<registry>/ca.crt`, the certificates to copy to `/etc/docker/certs.d/`. It gets the same
placeholders: `@KUBE_IP@`, `@KUBE_PORT@`, `@KUBE_TOKEN@`, `@KUBE_DNS_IP@`, `@KUBE_LABELS@`,
`@KUBE_TAINTS@`, `@AWS_FS_URL@`, `@FS_MOUNT_POINT@`, `@GLOBAL_DISTRIBUTION_URL@`, `@HTTP_PROXY@`, `@HTTPS_PROXY@` and `@NO_PROXY@`.

## Example: a deployment in its own namespace

A web application `my-app` in the `my-app` namespace, which shares its node `ip-10-0-0-1` with other
workloads (a database, its cache) and needs the platform's shared file system:

```bash
# A node label only my-app selects, put on the node it runs on now
kubectl label node ip-10-0-0-1 my-app/app=true

# my-app runs one replica per node, on the nodes with the label, including the tainted transient ones
kubectl -n my-app patch deploy my-app --type merge -p '{
  "spec": {"template": {"spec": {
    "nodeSelector": {"my-app/app": "true"},
    "tolerations": [{"key": "my-app/app", "operator": "Equal", "value": "true", "effect": "NoSchedule"}],
    "affinity": {"podAntiAffinity": {"requiredDuringSchedulingIgnoredDuringExecution": [{
      "labelSelector": {"matchLabels": {"app": "my-app"}},
      "topologyKey": "kubernetes.io/hostname"}]}}}}}}'
```

```json
{
  "target": {
    "namespace": "my-app",
    "deployments": ["my-app"],
    "labels": {"my-app/app": "true"},
    "transient_labels": {"cloud-pipeline/persistence": "transient"},
    "taints": ["my-app/app=true:NoSchedule"],
    "tags": {"cloud-pipeline/deployment": "my-app"},
    "transient_tags": {"cloud-pipeline/persistence": "transient"},
    "reserved_labels": ["my-app/leader"],
    "forbidden_instances": ["i-00000000000000000"],
    "forbidden_nodes": ["ip-10-0-0-1"]
  },
  "trigger": {
    "cluster_nodes_per_target_replicas": 0,
    "target_replicas_per_target_nodes": 1,
    "memory_pressured_nodes": 1,
    "disk_pressured_nodes": 1,
    "pid_pressured_nodes": 1,
    "cpu_utilization": {"max": 80, "monitoring_period": 600},
    "memory_utilization": {"max": 80, "monitoring_period": 600}
  },
  "rules": {
    "on_lost_instances": "SKIP",
    "on_lost_nodes": "SKIP",
    "on_threshold_trigger": {"extra_replicas": 1, "extra_nodes": 1}
  },
  "limit": {
    "min_nodes_number": 1,
    "max_nodes_number": 4,
    "min_replicas_number": 1,
    "max_replicas_number": 4,
    "min_scale_interval": 900,
    "min_triggers_duration": 300
  },
  "timeout": {
    "scale_down_node_timeout": 1900
  }
}
```

The `instance`, `node` and `misc` sections are the same as for any other deployment.

## Tests

The image runs Python 3.12 on Rocky Linux 9.8. The tests run on Python 3.12, with the image's requirements:

```bash
cd deploy/docker/cp-deployment-autoscaler
python3.12 -m venv /tmp/cp-deployment-autoscaler-venv
/tmp/cp-deployment-autoscaler-venv/bin/pip install -r requirements.txt pytest
/tmp/cp-deployment-autoscaler-venv/bin/python -m pytest tests
```
