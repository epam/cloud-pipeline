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

export KUBE_IP="@KUBE_IP@"
export KUBE_PORT="@KUBE_PORT@"
export KUBE_TOKEN="@KUBE_TOKEN@"
export KUBE_DNS_IP="@KUBE_DNS_IP@"
export KUBE_LABELS="@KUBE_LABELS@"
export AWS_FS_URL="@AWS_FS_URL@"
export http_proxy="@HTTP_PROXY@"
export https_proxy="@HTTPS_PROXY@"
export no_proxy="@NO_PROXY@"

GLOBAL_DISTRIBUTION_URL="@GLOBAL_DISTRIBUTION_URL@"
if [ ! "$GLOBAL_DISTRIBUTION_URL" ] || [[ "$GLOBAL_DISTRIBUTION_URL" == "@"*"@" ]]; then
  GLOBAL_DISTRIBUTION_URL="https://cloud-pipeline-oss-builds.s3.us-east-1.amazonaws.com/"
fi
if [[ "$GLOBAL_DISTRIBUTION_URL" != */ ]]; then
  GLOBAL_DISTRIBUTION_URL="${GLOBAL_DISTRIBUTION_URL}/"
fi
export GLOBAL_DISTRIBUTION_URL
_WO="--timeout=10 --waitretry=1 --tries=10 -q"

# The image has neither docker nor the kubelet, so they are installed as scripts/autoscaling/init_multicloud_v1.37.4.sh does.
# Docker goes outside /opt, since the shared file system is mounted over /opt below.
export CP_DOCKER_HOME="/usr/local/docker"
export CP_KUBE_VERSION="1.37.4"
export CP_DOCKER_VERSION="28.5.2"
wget $_WO "${GLOBAL_DISTRIBUTION_URL}tools/scripts/init_multicloud_install_docker.sh" -O /tmp/init_multicloud_install_docker.sh
source /tmp/init_multicloud_install_docker.sh

CP_CRI_DOCKERD_VERSION="0.4.11"
wget $_WO "${GLOBAL_DISTRIBUTION_URL}tools/cri-dockerd/${CP_CRI_DOCKERD_VERSION}/cri-dockerd-${CP_CRI_DOCKERD_VERSION}.amd64.tgz" -O /tmp/cri-dockerd.tgz
tar --extract --file /tmp/cri-dockerd.tgz --strip-components 1 --directory /usr/bin cri-dockerd/cri-dockerd
chmod +x /usr/bin/cri-dockerd
rm -f /tmp/cri-dockerd.tgz

cat > /usr/lib/systemd/system/cri-docker.service << EOF
[Unit]
Description=CRI Interface for Docker Application Container Engine
After=docker.service
Requires=docker.service

[Service]
Type=notify
Restart=always
Delegate=yes
KillMode=process
ExecStart=/usr/bin/cri-dockerd --container-runtime-endpoint unix:///var/run/cri-dockerd.sock --network-plugin=cni --pod-infra-container-image registry.k8s.io/pause:3.10.2

[Install]
WantedBy=multi-user.target
EOF

mkdir -p /etc/docker
cat <<EOT > /etc/docker/daemon.json
{
  "exec-opts": ["native.cgroupdriver=systemd"],
  "storage-driver": "overlay2"
}
EOT

mkdir -p /etc/systemd/system/docker.service.d
cat > /etc/systemd/system/docker.service.d/http-proxy.conf << EOF
  [Service]
  Environment="http_proxy=$http_proxy" "https_proxy=$https_proxy" "no_proxy=$no_proxy"
EOF

_KUBE_CGROUP_V1_ARGS=""
# the kubelet refuses a cgroup v1 host by default, and the current node images boot cgroup v1
if [[ "$(stat -fc %T /sys/fs/cgroup)" != "cgroup2fs" ]]; then
  _KUBE_CGROUP_V1_ARGS="--fail-cgroupv1=false"
fi
echo "KUBELET_EXTRA_ARGS=--node-labels $KUBE_LABELS $_KUBE_CGROUP_V1_ARGS" >> /etc/sysconfig/kubelet

systemctl daemon-reload
systemctl enable docker
systemctl enable cri-docker
systemctl enable kubelet
systemctl start docker
systemctl start cri-docker

# kube-proxy and pause come from the distribution; where a download fails, the node pulls the image from the registry
for _image in registry.k8s.io-kube-proxy-v1.37.4.tar registry.k8s.io-pause-3.10.2.tar; do
  wget $_WO "${GLOBAL_DISTRIBUTION_URL}tools/kube/1.37.4/docker/$_image" -O "/tmp/$_image" && docker load -i "/tmp/$_image"
  rm -f "/tmp/$_image"
done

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

kubeadm join --token "$KUBE_TOKEN" "$KUBE_IP:$KUBE_PORT" --discovery-token-unsafe-skip-ca-verification --cri-socket unix:///var/run/cri-dockerd.sock --ignore-preflight-errors all --node-name "$_KUBE_NODE_NAME"
systemctl start kubelet

command -v nc || yum install -y nc
update_nameserver "$KUBE_DNS_IP" "infinity"

if [[ $cloud == *"EC2"* ]]; then
    yum install -y lustre-client
    mkdir -p /opt
    mount -t lustre -o noatime,flock "$AWS_FS_URL" /opt
    echo "$AWS_FS_URL /opt lustre defaults,noatime,flock,_netdev 0 0" >> /etc/fstab
elif [[ $cloud == *"Microsoft"* ]]; then
    echo "WARNING: Azure shared file system mounting is not yet supported."
    # todo: Implement
elif [[ $gcloud_header == *"Google"* ]]; then
    echo "WARNING: Google Cloud shared file system mounting is not yet supported."
    # todo: Implement
fi
