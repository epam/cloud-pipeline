#!/bin/bash

function update_nameserver {
  local nameserver="$1"
  local ping_times="$2"

  local is_nameserver_reachable="0"
  if [ "$nameserver" ] && [[ "$nameserver" != "@"*"@" ]]; then
    if [ "$ping_times" ]; then
      if [ "$ping_times" == "infinity" ]; then
        ping_times=86400
      fi
      for i in $(seq 1 $ping_times); do
        echo "Pinging nameserver $nameserver on port 53"
        if nc -z -w 1 $nameserver 53 ; then
          echo "nameserver $nameserver can be reached on port 53"
          is_nameserver_reachable="1"
          break
        fi
      done

      if [ "$is_nameserver_reachable" != "1" ]; then
        echo "Elapsed $ping_times retries, but $nameserver can NOT be reached on port 53"
      fi
    fi

    cp /etc/resolv.conf /etc/resolv.conf.backup
    chattr -i /etc/resolv.conf
    sed -i '/nameserver/d' /etc/resolv.conf
    echo "nameserver $nameserver" >> /etc/resolv.conf
    chattr +i /etc/resolv.conf
  fi
}

user_data_log="/var/log/user_data.log"
exec > "$user_data_log" 2>&1

# The directory of this script, where the files packed beside it are
_INIT_DIR="$(cd "$(dirname "$0")" && pwd)"

export KUBE_IP="@KUBE_IP@"
export KUBE_PORT="@KUBE_PORT@"
export KUBE_TOKEN="@KUBE_TOKEN@"
export KUBE_DNS_IP="@KUBE_DNS_IP@"
export KUBE_LABELS="@KUBE_LABELS@"
export KUBE_TAINTS="@KUBE_TAINTS@"
export AWS_FS_URL="@AWS_FS_URL@"
export FS_MOUNT_POINT="@FS_MOUNT_POINT@"
# The proxies can be cluster services (<service>.<namespace>.svc.cluster.local), which resolve
# only after the node joins the cluster and uses its DNS. So, as the platform's node init script does,
# docker and kubernetes are installed and the system images are downloaded without them,
# docker uses them, and this script exports them after the cluster DNS is set
_HTTP_PROXY="@HTTP_PROXY@"
_HTTPS_PROXY="@HTTPS_PROXY@"
_NO_PROXY="@NO_PROXY@"
[[ "$_HTTP_PROXY" == "@"*"@" ]] && _HTTP_PROXY=""
[[ "$_HTTPS_PROXY" == "@"*"@" ]] && _HTTPS_PROXY=""
[[ "$_NO_PROXY" == "@"*"@" ]] && _NO_PROXY=""
unset http_proxy https_proxy no_proxy HTTP_PROXY HTTPS_PROXY NO_PROXY
GLOBAL_DISTRIBUTION_URL="@GLOBAL_DISTRIBUTION_URL@"
if [ -z "$GLOBAL_DISTRIBUTION_URL" ] || [[ "$GLOBAL_DISTRIBUTION_URL" == "@"*"@" ]]; then
    GLOBAL_DISTRIBUTION_URL="https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/"
fi
export GLOBAL_DISTRIBUTION_URL="${GLOBAL_DISTRIBUTION_URL%/}/"

# The platform's cluster node images do not have docker and kubernetes:
# the platform's node init script installs them at boot, with the same installer
if ! command -v kubeadm &> /dev/null || ! systemctl cat docker.service &> /dev/null; then
    echo "> [$(date)] Installing docker and kubernetes from ${GLOBAL_DISTRIBUTION_URL}"
    # The platform's installer (scripts/autoscaling/init_multicloud_install_docker.sh) is packed beside this script
    _docker_install_sh="$_INIT_DIR/init_multicloud_install_docker.sh"
    if [ ! -s "$_docker_install_sh" ]; then
        _docker_install_sh="/tmp/init_multicloud_install_docker.sh"
        wget --timeout=10 --waitretry=1 --tries=10 -q \
            "${GLOBAL_DISTRIBUTION_URL}scripts/init_multicloud_install_docker.sh" -O "$_docker_install_sh"
    fi
    if [ -s "$_docker_install_sh" ]; then
        # Not under /opt (the installer's default): the shared file system can be mounted there
        export CP_DOCKER_HOME="${CP_DOCKER_HOME:-/usr/local/lib/cp-docker}"
        pushd /tmp > /dev/null
        source "$_docker_install_sh"
        popd > /dev/null
    else
        echo "Docker and kubernetes installer cannot be downloaded"
    fi
fi

# The hosts which shall resolve to cluster addresses, e.g. the docker registry, as the cloud region's
# well_known_hosts do for the platform's nodes
if [ -s "$_INIT_DIR/well_known_hosts" ]; then
    cat "$_INIT_DIR/well_known_hosts" >> /etc/hosts
fi

# The CA certificates of the docker registries: docker-certs/<registry>/ca.crt
mkdir -p /etc/docker
if [ -d "$_INIT_DIR/docker-certs" ]; then
    mkdir -p /etc/docker/certs.d
    cp -r "$_INIT_DIR/docker-certs/." /etc/docker/certs.d/
fi

cat <<EOT > /etc/docker/daemon.json
{
  "exec-opts": ["native.cgroupdriver=systemd"],
  "storage-driver": "overlay2"
}
EOT

if [ "$_HTTP_PROXY" ] || [ "$_HTTPS_PROXY" ]; then
    mkdir -p /etc/systemd/system/docker.service.d
    cat > /etc/systemd/system/docker.service.d/http-proxy.conf << EOF
[Service]
Environment="http_proxy=$_HTTP_PROXY" "https_proxy=$_HTTPS_PROXY" "no_proxy=$_NO_PROXY"
EOF
fi

KUBELET_EXTRA_ARGS="--node-labels $KUBE_LABELS"
if [ "$KUBE_TAINTS" ]; then
    # Keeps the other workloads off the deployment nodes: the deployment shall tolerate these taints
    KUBELET_EXTRA_ARGS="$KUBELET_EXTRA_ARGS --register-with-taints $KUBE_TAINTS"
fi
echo "KUBELET_EXTRA_ARGS=$KUBELET_EXTRA_ARGS" >> /etc/sysconfig/kubelet

systemctl daemon-reload
systemctl enable docker
systemctl enable kubelet
systemctl start docker

# The system pods' images, as the platform's node init script loads them: downloaded from the distribution
# for the node's kubernetes version or, only if that fails, the ones the cluster node image has. Then the pod
# network starts without pulling them from public registries, which a node behind a proxy may not reach before
# it joins. The cluster node image's ones are not loaded beside the downloaded ones: its flannel can be v0.11.0
_SYS_IMGS_DOWNLOADED="${_SYS_IMGS_DOWNLOADED:-/tmp/docker-system-images}"
_SYS_IMGS_OF_IMAGE="${_SYS_IMGS_OF_IMAGE:-/opt/docker-system-images}"
_KUBE_VERSION="$(kubelet --version 2>/dev/null | grep -oE "[0-9]+\.[0-9]+\.[0-9]+")"
_SYS_IMGS=""
mkdir -p "$_SYS_IMGS_DOWNLOADED"
if [ "$_KUBE_VERSION" == "1.15.4" ]; then
    _SYS_IMGS="$_SYS_IMGS_DOWNLOADED"
    # The same images as the platform's node init script (scripts/autoscaling/init_multicloud_v1.15.4.ext.sh).
    # Its flannel is v0.26.4, tagged as the v0.11.0 which the canal daemon set runs: v0.11.0 itself announces
    # a VXLAN MAC address that systemd (MACAddressPolicy=persistent) then changes, so the node gets no pod network
    for _DOCKER_SYS_IMG in calico-node-v3.14.1 calico-pod2daemon-flexvol-v3.14.1 calico-cni-v3.14.1 \
                           k8s.gcr.io-kube-proxy-v1.15.4 ghcr.io-flannel-io-flannel-v0.26.4 k8s.gcr.io-pause-3.1; do
        if ! wget --timeout=10 --waitretry=1 --tries=10 -q \
                "${GLOBAL_DISTRIBUTION_URL}tools/kube/${_KUBE_VERSION}/docker/${_DOCKER_SYS_IMG}.tar" \
                -O "${_SYS_IMGS_DOWNLOADED:?}/${_DOCKER_SYS_IMG:?}.tar"; then
            echo "System image ${_DOCKER_SYS_IMG} cannot be downloaded"
            _SYS_IMGS=""
        fi
    done
fi
if [ -z "$_SYS_IMGS" ] && [ -d "$_SYS_IMGS_OF_IMAGE" ]; then
    echo "The system images of the cluster node image are used"
    _SYS_IMGS="$_SYS_IMGS_OF_IMAGE"
fi
if [ "$_SYS_IMGS" ]; then
    for _DOCKER_SYS_IMG in "$_SYS_IMGS"/*.tar; do
        [ -s "$_DOCKER_SYS_IMG" ] && echo "Loading $_DOCKER_SYS_IMG" && docker load -i "$_DOCKER_SYS_IMG"
    done
fi
rm -rf "${_SYS_IMGS_DOWNLOADED:?}"

cloud="$(curl --head -s "http://169.254.169.254/latest/dynamic/instance-identity/document" | grep Server | cut -f2 -d:)"
gcloud_header="$(curl --head -s "http://169.254.169.254/latest/dynamic/instance-identity/document" | grep Metadata-Flavor | cut -f2 -d:)"
if [[ $cloud == *"EC2"* ]]; then
    _CLOUD_INSTANCE_ID="$(curl -s "http://169.254.169.254/latest/dynamic/instance-identity/document" | grep instanceId | cut -d\" -f4)"
    _KUBE_NODE_NAME="$_CLOUD_INSTANCE_ID"
elif [[ $cloud == *"Microsoft"* ]]; then
    _CLOUD_INSTANCE_ID="$(curl -H Metadata:true -s "http://169.254.169.254/metadata/instance/compute/name?api-version=2018-10-01&format=text")"
    _KUBE_NODE_NAME="$(echo "$_CLOUD_INSTANCE_ID" | grep -xE "[a-zA-Z0-9\-]{1,256}" &> /dev/null && echo "$_CLOUD_INSTANCE_ID" || hostname)"
elif [[ $gcloud_header == *"Google"* ]]; then
    _CLOUD_INSTANCE_ID="$(curl -H "Metadata-Flavor:Google" "http://169.254.169.254/computeMetadata/v1/instance/name")"
    _KUBE_NODE_NAME="$_CLOUD_INSTANCE_ID"
fi

kubeadm join --token "$KUBE_TOKEN" "$KUBE_IP:$KUBE_PORT" --discovery-token-unsafe-skip-ca-verification --ignore-preflight-errors all --node-name "$_KUBE_NODE_NAME"
systemctl start kubelet

yum install -y nc
update_nameserver "$KUBE_DNS_IP" "infinity"

[ "$_HTTP_PROXY" ] && export http_proxy="$_HTTP_PROXY"
[ "$_HTTPS_PROXY" ] && export https_proxy="$_HTTPS_PROXY"
[ "$_NO_PROXY" ] && export no_proxy="$_NO_PROXY"

if [ -z "$AWS_FS_URL" ] || [[ "$AWS_FS_URL" == "@"*"@" ]]; then
    echo "Shared file system is not configured. Its mounting is skipped."
elif [[ $cloud == *"EC2"* ]]; then
    FS_MOUNT_POINT="${FS_MOUNT_POINT:-/opt}"
    if ! command -v mount.lustre &> /dev/null; then
        if command -v amazon-linux-extras &> /dev/null; then
            # Amazon Linux 2
            amazon-linux-extras install -y lustre2.10 || amazon-linux-extras install -y lustre
        fi
        # Amazon Linux 2 and 2023 (on 2023 lustre-client is in the distribution repositories)
        yum install -y lustre-client --disablerepo=kubernetes
    fi
    mkdir -p "$FS_MOUNT_POINT"
    mount -t lustre -o noatime,flock "$AWS_FS_URL" "$FS_MOUNT_POINT"
    echo "$AWS_FS_URL $FS_MOUNT_POINT lustre defaults,noatime,flock,_netdev 0 0" >> /etc/fstab
elif [[ $cloud == *"Microsoft"* ]]; then
    echo "WARNING: Azure shared file system mounting is not yet supported."
    # todo: Implement
elif [[ $gcloud_header == *"Google"* ]]; then
    echo "WARNING: Google Cloud shared file system mounting is not yet supported."
    # todo: Implement
fi
