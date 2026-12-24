#!/usr/bin/env bash
# shellcheck source-path=SCRIPTDIR
#
# Checks of the steps of services in the tools image — services-prepare, services-sequences,
# services-wait and services-configure — and of what down says and does of the sandbox's key pair,
# with AWS, Run Command, SSH and the API's REST API replaced by the stubs in stubs.sh and here.
# openssl is real. Runs in the tools image, started by sandbox-test.sh with a throw-away state
# directory; it makes no AWS call.
set -euo pipefail
# As in-tools.sh, which the commands run under.
shopt -s inherit_errexit

TEST_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
# shellcheck source=stubs.sh
. "$TEST_DIR/stubs.sh"

# The checkout the tests run from, as tools.sh passes it in, for the files read as they are there.
REAL_REPO_ROOT=${SANDBOX_REPO_ROOT:?is set by tools.sh}
SANDBOX_REPO_ROOT=$STUB_DIR/repo
API_CALLS=$STUB_DIR/api-calls
LISTING_DIR=$STUB_DIR/listing
PROFILE=$SANDBOX_REPO_ROOT/$DEV_PROFILE
API_WAIT_SECONDS=0
API_POLL_SECONDS=0

# The dev profile, as api/profiles/dev/application.properties has the keys services changes, and
# the settings of the optional services' modules, with the keys services changes in any of them.
fake_repo() {
  local service module
  mkdir -p "$(dirname "$PROFILE")"
  cat >"$PROFILE" <<'EOF'
#tomcat configuration
server.port=9999
database.url=jdbc:postgresql://localhost:5432/pipeline
monitoring.elasticsearch.url=
cluster.nodeup.script=
cluster.nodedown.script=
cluster.reassign.script=
cluster.node.terminate.script=
api.host=
launch.script.url.linux=
init.script.url.linux=
launch.script.url.windows=
commit.run.scripts.root.url=
commit.run.script.starter.url=
container.layers.script.url=
container.size.script.url=
limit.run.bandwidth.script.url=
pause.run.script.url=
jwt.key.public=${CP_API_JWT_KEY_PUBLIC}
kube.master.ip=
kube.kubeadm.token=
kube.kubeadm.cert.hash=
kube.node.token=
kube.cluster.name=
server.ssl.endpoint.id=https://localhost:9999/pipeline/
EOF
  for service in $JAR_SERVICES; do
    module=$(service_module "$service")
    mkdir -p "$SANDBOX_REPO_ROOT/$module/$(dirname "$SERVICE_SETTINGS")"
    cat >"$SANDBOX_REPO_ROOT/$module/$SERVICE_SETTINGS" <<EOF
# The settings of $module
cloud.pipeline.host=
cloud.pipeline.token=
elasticsearch.client.url=localhost
elasticsearch.client.port=9200
elasticsearch.client.scheme=http
sync.run.index.mapping=classpath:/templates/V6/pipeline_run.json
database.url=
sync.run.disable=true
sync.storage.s3.disable=true
es.host=\${CP_HEAPSTER_ELK_INTERNAL_HOST:cp-heapster-elk.default.svc.cluster.local}
es.port=30094
platform.usage.credits.monitor.execution.timestamp.file=/opt/monitoring/last.txt
sync.billing.schedule=0 */3 * ? * *
EOF
  done
  mkdir -p "$(dirname "$SANDBOX_REPO_ROOT/$BILLING_DEPLOY_SETTINGS")"
  cat >"$SANDBOX_REPO_ROOT/$BILLING_DEPLOY_SETTINGS" <<'EOF'
sync.billing.center.key=${CP_BILLING_CENTER_KEY:billing-group}
sync.billing.schedule=${CP_BILLING_SYNC_SCHEDULE:0 30 1 ? * *}
EOF
}

# up_state <name>: the local state up and connect leave for a master that is installed.
up_state() {
  state_set "$1" name "$1" region eu-west-1 instance_id i-master private_ip 10.0.0.7 \
    ami ami-host expires 2030-01-01T00:00:00Z kube_ca_cert_hash "$FAKE_HASH" \
    tunnel_socks "cp-sandbox-$1-master:1080"
  : >"$(ssh_key_file "$1")"
  printf 'ssh-ed25519 AAAAfake cp-sandbox-%s\n' "$1" >"$(ssh_key_file "$1").pub"
  admin_conf >"$(kubeconfig_file "$1")"
  printf '%s\n' "$FAKE_TOKEN" >"$(join_token_file "$1")"
}

# The API's REST API, stubbed: records "<method> <path> <body>", and answers from the api queue for
# that method and path, or from API_ANSWERS, else with null; an answer written !<message> fails, as
# a call the API refuses does. The real one stays as real_api_call.
eval "real_api_call() $(declare -f api_call | sed 1d)"
declare -A API_ANSWERS=()
api_call() {
  local answer
  printf '%s %s %s\n' "$2" "$3" "${4-}" >>"$API_CALLS"
  answer=$(next_answer "api.${2}.${3//\//_}" "${API_ANSWERS["$2 $3"]-null}")
  if [[ $answer == '!'* ]]; then
    die "$2 $3: ${answer#!}"
  fi
  printf '%s\n' "$answer"
}

api_called() {   # api_called <method path prefix>: the recorded calls starting with it
  grep -F -- "$1" "$API_CALLS" || true
}

# The S3 listing of the platform's builds, as curl would fetch it.
curl() {
  cat "$LISTING_DIR/listing.xml"
}

test_render_properties() {
  local rendered
  fake_repo
  rendered=$(render_properties "$PROFILE" "database.url=jdbc:postgresql://db:5432/pipeline" \
    "api.host=https://10.0.0.7:9999/pipeline/restapi/" "new.key=added")
  check "render_properties sets a key the profile has where the profile has it" \
    "$(grep -n '^database.url=' <<<"$rendered")" '3:database.url=jdbc:postgresql://db:5432/pipeline'
  # shellcheck disable=SC2016 # the placeholder is the profile's, not this shell's
  check "and keeps the profile's other lines, comments and placeholders as they are" \
    "$(grep -c -e '^#tomcat configuration$' -e '^server.port=9999$' -e '^jwt.key.public=${CP_API_JWT_KEY_PUBLIC}$' <<<"$rendered")" 3
  check "and adds a key the profile does not have at the end, once" \
    "$(tail -n 1 <<<"$rendered") $(grep -c '^api.host=' <<<"$rendered")" 'new.key=added 1'
}

test_cidrs_overlap() {
  local pairs=(
    "172.31.0.0/16 172.31.5.0/24 yes" "172.31.0.0/16 172.18.0.0/16 no" "10.0.0.0/8 10.255.255.0/24 yes"
    "172.31.0.0/16 172.30.255.255/32 no" "172.31.0.0/16 172.32.0.0/16 no" "192.168.0.0/20 192.168.15.1/32 yes")
  local pair actual=''
  for pair in "${pairs[@]}"; do
    read -r first second _ <<<"$pair"
    if cidrs_overlap "$first" "$second"; then actual+="yes "; else actual+="no "; fi
  done
  check "cidrs_overlap tells ranges that share an address from those that do not" "$actual" 'yes no yes no no yes '
  SERVICES_NAME=dev-svc
  run_command check_docker_subnets "10.0.0.0/16 10.1.0.0/16" "172.18.0.0/16 fd00::/64"
  check "check_docker_subnets passes a Docker network outside the VPC, and skips IPv6" "$RUN_STATUS" 0
  run_command check_docker_subnets "10.0.0.0/16 10.1.0.0/16" "10.1.128.0/20"
  check "check_docker_subnets refuses a Docker network inside the VPC, and says what to do" \
    "$RUN_STATUS $(logged 'has the addresses 10.1.128.0/20, which overlap the VPC'"'"'s 10.1.0.0/16') $(logged 'docker network create --label cp-sandbox=dev-svc --subnet')" \
    '1 1 1'
}

test_newest_distribution() {
  local bucket=https://cloud-pipeline-oss-builds.s3.amazonaws.com
  mkdir -p "$LISTING_DIR"
  printf '%s' '<ListBucketResult><Contents><Key>builds/develop/cloud-pipeline.0.17.0.22593.a249.tgz</Key><LastModified>2026-10-12T16:37:39.000Z</LastModified><Size>1</Size></Contents><Contents><Key>builds/develop/pipectl.0.17.0.22596.c800</Key><LastModified>2026-10-13T14:43:23.000Z</LastModified></Contents><Contents><Key>builds/develop/cloud-pipeline.0.17.0.22596.c800.tgz</Key><LastModified>2026-10-13T13:51:47.000Z</LastModified></Contents><Contents><Key>builds/develop/cloud-pipeline.0.17.0.9999.f00.tgz</Key><LastModified>2026-01-01T00:00:00.000Z</LastModified></Contents></ListBucketResult>' \
    >"$LISTING_DIR/listing.xml"
  check "the newest build under the prefix is the one published last, of the distributions only" \
    "$(distribution_source)" "$bucket/builds/develop/cloud-pipeline.0.17.0.22596.c800.tgz"
  check "CP_SANDBOX_DISTRIBUTION_URL names another" \
    "$(CP_SANDBOX_DISTRIBUTION_URL=https://example.com/cloud-pipeline.1.tgz distribution_source)" \
    https://example.com/cloud-pipeline.1.tgz
  printf '%s' '<ListBucketResult><Contents><Key>builds/develop/pipectl.0.17.0.1.abc</Key><LastModified>2026-10-13T14:43:23.000Z</LastModified></Contents></ListBucketResult>' \
    >"$LISTING_DIR/listing.xml"
  run_command distribution_source
  check "a listing without a distribution fails, and says where it looked" \
    "$RUN_STATUS $(logged "no cloud-pipeline.<version>.tgz under $bucket/builds/develop/")" '1 1'
}

test_key_pair() {
  local tags
  reset_stubs
  up_state dev-svc
  run_command ensure_key_pair dev-svc
  check "a sandbox without a key pair gets one, its SSH key's public half, tagged as the sandbox's" \
    "$RUN_STATUS $(called 'ec2 import-key-pair' | grep -c -- "--key-name cp-sandbox-dev-svc --public-key-material fileb://$(ssh_key_file dev-svc).pub" || true)" '0 1'
  tags=$(called 'ec2 import-key-pair' | sed -E "s/.*--tag-specifications (\[.*\]) --query.*/\1/")
  check "the key pair carries the sandbox's tags, role worker, and its expiry" \
    "$(jq -c '.[0].ResourceType, (.[0].Tags | from_entries | [.["cp-sandbox"], .["cp-sandbox-owner"], .["cp-sandbox-role"], .["cp-sandbox-expires"]])' <<<"$tags" | paste -sd ' ')" \
    "\"key-pair\" [\"dev-svc\",\"$ME\",\"worker\",\"2030-01-01T00:00:00Z\"]"
  check "and the state names it" "$(state_get dev-svc key_pair)" cp-sandbox-dev-svc

  STUB_OUTPUT["ec2 describe-key-pairs"]=$(jq -cn --arg me "$ME" '[[{Key: "cp-sandbox", Value: "dev-svc"}, {Key: "cp-sandbox-owner", Value: $me}]]')
  run_command ensure_key_pair dev-svc
  check "the sandbox's own key pair is kept" "$RUN_STATUS $(called 'ec2 import-key-pair')" '0 '
  STUB_OUTPUT["ec2 describe-key-pairs"]='[[{"Key": "cp-sandbox", "Value": "dev-svc"}, {"Key": "cp-sandbox-owner", "Value": "someone@example.com"}]]'
  run_command ensure_key_pair dev-svc
  check "a key pair of the name that is not the sandbox's own is refused" \
    "$RUN_STATUS $(logged 'the EC2 key pair cp-sandbox-dev-svc is there, but not tagged') $(called 'ec2 import-key-pair')" '1 1 '
  state_remove dev-svc
  reset_stubs
}

test_storage_role() {
  local arn=arn:aws:iam::123456789012:role/cp-storage
  reset_stubs
  up_state dev-svc
  CP_SANDBOX_STORAGE_ROLE=cp-storage
  run_command ensure_storage_role dev-svc
  check "a role name is taken as one of the config's account, and recorded" \
    "$RUN_STATUS $(state_get dev-svc storage_role) $(logged warning)" "0 $arn 0"
  check "the config's credentials assume it once, asking for nothing but the session's ARN" \
    "$(called 'sts assume-role')" \
    "sts assume-role --role-arn $arn --role-session-name cp-sandbox-dev-svc-check --duration-seconds 900 --query AssumedRoleUser.Arn --output text"

  : >"$CALLS"
  CP_SANDBOX_STORAGE_ROLE=arn:aws:iam::123456789012:role/team/cp-storage
  STUB_ERROR["sts assume-role"]=AccessDenied
  run_command ensure_storage_role dev-svc
  check "an ARN is taken as it is, and one the credentials cannot assume is recorded, with a warning" \
    "$RUN_STATUS $(state_get dev-svc storage_role) $(called 'sts get-caller-identity' | wc -l | tr -d ' ') $(logged "warning: the config's credentials cannot assume $CP_SANDBOX_STORAGE_ROLE")" \
    '0 arn:aws:iam::123456789012:role/team/cp-storage 0 1'
  unset "STUB_ERROR[sts assume-role]"

  : >"$CALLS"
  CP_SANDBOX_STORAGE_ROLE=
  run_command ensure_storage_role dev-svc
  check "without one, it warns, records none, and calls nothing" \
    "$RUN_STATUS $(logged 'warning: CP_SANDBOX_STORAGE_ROLE names no role') $(wc -l <"$CALLS" | tr -d ' ') $(state_get dev-svc storage_role)" '0 1 0 '
  state_remove dev-svc
  reset_stubs
}

test_archive_bucket() {
  local bucket=cp-sandbox-dev-svc-archives
  reset_stubs
  up_state dev-svc
  run_command ensure_archive_bucket dev-svc
  check "a sandbox without its archive bucket gets one, in its region" \
    "$RUN_STATUS $(called "s3api create-bucket --bucket $bucket --create-bucket-configuration LocationConstraint=eu-west-1" | wc -l | tr -d ' ')" '0 1'
  check "tagged as the sandbox's, role archives" \
    "$(called "s3api put-bucket-tagging --bucket $bucket" | sed -E 's/.*--tagging //' | jq -c '.TagSet | from_entries | [.["cp-sandbox"], .["cp-sandbox-owner"], .["cp-sandbox-role"]]')" \
    "[\"dev-svc\",\"$ME\",\"archives\"]"
  check "with the CORS rules the GUI uploads by, from its origins alone" \
    "$(called "s3api put-bucket-cors --bucket $bucket" | sed -E 's/.*--cors-configuration //' | jq -c '.CORSRules[0] | [.AllowedOrigins, .AllowedMethods]')" \
    '[["https://localhost:9999","http://localhost:3100"],["HEAD","GET","DELETE","PUT","POST"]]'

  : >"$CALLS"
  SANDBOX_REGION=us-east-1
  run_command ensure_archive_bucket dev-svc
  check "in us-east-1, with no location constraint, which that region refuses" \
    "$RUN_STATUS $(called 's3api create-bucket')" "0 s3api create-bucket --bucket $bucket"
  SANDBOX_REGION=eu-west-1

  : >"$CALLS"
  STUB_ERROR["s3api put-bucket-tagging"]=AccessDenied
  run_command ensure_archive_bucket dev-svc
  check "a bucket it cannot tag is deleted again, and it stops" \
    "$RUN_STATUS $(called "s3api delete-bucket --bucket $bucket" | wc -l | tr -d ' ') $(called 's3api put-bucket-cors' | wc -l | tr -d ' ') $(logged "could not tag the bucket $bucket")" '1 1 0 1'
  unset "STUB_ERROR[s3api put-bucket-tagging]"

  : >"$CALLS"
  STUB_OUTPUT["s3api list-buckets"]=1
  STUB_OUTPUT["s3api get-bucket-tagging"]=$(jq -cn --arg me "$ME" '[{Key: "cp-sandbox", Value: "dev-svc"}, {Key: "cp-sandbox-owner", Value: $me}]')
  run_command ensure_archive_bucket dev-svc
  check "the sandbox's own bucket is kept as it is" \
    "$RUN_STATUS $(grep -c -e create-bucket -e put-bucket "$CALLS" || true)" '0 0'
  STUB_OUTPUT["s3api get-bucket-tagging"]='[]'
  run_command ensure_archive_bucket dev-svc
  check "a bucket of the name that is not the sandbox's own is refused" \
    "$RUN_STATUS $(logged "the bucket $bucket is there, but not tagged")" '1 1'
  state_remove dev-svc
  reset_stubs
}

test_services_prepare() {
  local name=dev-svc dir cert_before base_before
  reset_stubs
  fake_repo
  up_state "$name"
  dir=$(state_dir "$name")
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "172.18.0.0/16 "
  check "services-prepare succeeds" "$RUN_STATUS" 0
  check "and leaves the master to services-master" "$(wc -l <"$SSM_COMMANDS") $(wc -l <"$SSH_COMMANDS")" '0 0'
  check "it records the VPC, the zone, the key pair, the build, the registry and the API's address" \
    "$(jq -c '[.vpc_cidrs, .subnet_zone, .key_pair, .distribution_source, .distribution_url, .registry_path, .api_url]' "$(state_file "$name")")" \
    '["10.0.0.0/16 10.1.0.0/16","eu-west-1a","cp-sandbox-dev-svc","https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz","http://10.0.0.7:8090/","10.0.0.7:5000","https://10.0.0.7:9999/pipeline/restapi/"]'
  check "and a block of run IDs, above the floor, on a block's boundary" \
    "$(jq -r '.run_id_base | tonumber | (. >= 100000000 and . < 2100000000 and . % 100000 == 0)' "$(state_file "$name")")" true
  check "the API's certificate is for api and the master's private address, its key for its owner only" \
    "$(openssl x509 -in "$dir/api-tls.crt" -noout -checkip 10.0.0.7 | grep -c 'does match') $(openssl x509 -in "$dir/api-tls.crt" -noout -checkhost api | grep -c 'does match') $(stat -c %a "$dir/api-tls-key.pem")" \
    '1 1 600'
  check "the JWT key pair is RSA, the private half PKCS#8 and for its owner only" \
    "$(head -n 1 "$dir/jwt-private-key.pem") $(head -n 1 "$dir/jwt-public-key.pem") $(stat -c %a "$dir/jwt-private-key.pem")" \
    '-----BEGIN PRIVATE KEY----- -----BEGIN PUBLIC KEY----- 600'
  check "api.properties is the dev profile with the sandbox's database, node scripts, master, cluster name and addresses" \
    "$(grep -E '^(database.url|monitoring.elasticsearch.url|cluster.nodeup.script|cluster.node.terminate.script|api.host|launch.script.url.linux|init.script.url.linux|kube.master.ip|kube.kubeadm.token|kube.kubeadm.cert.hash|kube.node.token|kube.cluster.name)=' "$dir/api.properties" | paste -sd '|')" \
    "database.url=jdbc:postgresql://db:5432/pipeline|monitoring.elasticsearch.url=localhost|cluster.nodeup.script=$SANDBOX_REPO_ROOT/scripts/autoscaling/aws/nodeup.py|cluster.node.terminate.script=$SANDBOX_REPO_ROOT/scripts/autoscaling/aws/terminate_node.py|api.host=https://10.0.0.7:9999/pipeline/restapi/|launch.script.url.linux=https://10.0.0.7:9999/pipeline/launch.sh|init.script.url.linux=https://10.0.0.7:9999/pipeline/init.sh|kube.master.ip=10.0.0.7:6443|kube.kubeadm.token=\${CP_KUBE_KUBEADM_TOKEN}|kube.kubeadm.cert.hash=$FAKE_HASH|kube.node.token=not-used-by-linux-nodes|kube.cluster.name=cp-sandbox-dev-svc"
  check "and the scripts the API runs on a run's node over SSH, as the API serves them at the master's address, each set once" \
    "$(grep -E '^(commit.run.scripts.root.url|commit.run.script.starter.url|container.layers.script.url|container.size.script.url|limit.run.bandwidth.script.url|pause.run.script.url)=' "$dir/api.properties" | paste -sd '|')" \
    "commit.run.scripts.root.url=https://10.0.0.7:9999/pipeline/commit-run-scripts/|commit.run.script.starter.url=https://10.0.0.7:9999/pipeline/commit-run-scripts/commit_run_starter.sh|container.layers.script.url=https://10.0.0.7:9999/pipeline/commit-run-scripts/container_layers_count.sh|container.size.script.url=https://10.0.0.7:9999/pipeline/commit-run-scripts/container_size.sh|limit.run.bandwidth.script.url=https://10.0.0.7:9999/pipeline/commit-run-scripts/limit_bandwidth.sh|pause.run.script.url=https://10.0.0.7:9999/pipeline/commit-run-scripts/pause_run.sh"
  # shellcheck disable=SC2016 # $rootDir is the build file's, not this shell's
  check "each is a script of the checkout's scripts/commit-run-scripts/, which the API's build puts where the URLs name" \
    "$(sed -n -E 's#^[a-z.]+=https://10\.0\.0\.7:9999/pipeline/commit-run-scripts/(.+)$#\1#p' "$dir/api.properties" |
      while read -r script; do [[ -f $REAL_REPO_ROOT/scripts/commit-run-scripts/$script ]] && echo "$script"; done | wc -l | tr -d ' ') $(grep -c 'into "$rootDir/api/src/main/resources/static/commit-run-scripts"' "$REAL_REPO_ROOT/api/build.gradle")" \
    '5 1'
  check "api.properties and api.env hold no secret: the join token and the keys stay in their files" \
    "$(grep -c -e "$FAKE_TOKEN" -e "$(sed -n 2p "$dir/jwt-private-key.pem")" "$dir/api.properties" "$dir/api.env" "$(state_file "$name")" | cut -d: -f2 | paste -sd ' ')" \
    '0 0 0'
  check "api.env gives the container the state, the VPC, the SOCKS proxy, the master, where to keep the SSH key and pipe-common's code" \
    "$(paste -sd '|' "$dir/api.env")" \
    "SANDBOX_DIR=$dir|SANDBOX_VPC_CIDRS=10.0.0.0/16 10.1.0.0/16|SANDBOX_SOCKS_PROXY=cp-sandbox-dev-svc-master:1080|SANDBOX_MASTER_IP=10.0.0.7|SANDBOX_NODE_SSH_KEY=/root/.ssh/cp-sandbox-node-key.pem|PYTHONPATH=$SANDBOX_REPO_ROOT/workflows/pipe-common"

  cert_before=$(openssl x509 -in "$dir/api-tls.crt" -noout -fingerprint)
  base_before=$(state_get "$name" run_id_base)
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets ""
  check "a second services-prepare keeps the keys, the certificate and the block of run IDs" \
    "$RUN_STATUS $([[ $(openssl x509 -in "$dir/api-tls.crt" -noout -fingerprint) == "$cert_before" ]] && echo kept) $(logged 'Made the API') $([[ $(state_get "$name" run_id_base) == "$base_before" ]] && echo same)" \
    '0 kept 0 same'

  state_set "$name" private_ip 10.0.0.8
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets ""
  check "a master at another address gets a certificate for it" \
    "$RUN_STATUS $(openssl x509 -in "$dir/api-tls.crt" -noout -checkip 10.0.0.8 | grep -c 'does match')" '0 1'

  run_command cmd_services_prepare --name "$name" --docker-subnets "10.0.3.0/24"
  check "services-prepare refuses a Docker network inside the VPC, before it changes anything" \
    "$RUN_STATUS $(logged 'overlap the VPC') $(called 'ec2 import-key-pair')$(wc -l <"$SSM_COMMANDS")" '1 1 0'

  state_unset "$name" tunnel_socks
  run_command cmd_services_prepare --name "$name"
  check "services-prepare needs a tunnel that connect checked the SOCKS proxy of, before it changes anything" \
    "$RUN_STATUS $(logged 'has no SOCKS proxy, which the API reaches the VPC through: run sandbox.sh connect --stop, then sandbox.sh connect') $(wc -l <"$CALLS")" \
    '1 1 0'
  state_set "$name" tunnel_socks cp-sandbox-dev-svc-master:1080

  rm "$(join_token_file "$name")"
  run_command cmd_services_prepare --name "$name"
  check "services-prepare needs the join token up fetched" \
    "$RUN_STATUS $(logged 'has no kube-join-token.secret in its local state: run up')" '1 1'
  state_remove "$name"
  reset_stubs
}

# The service provider address the API names, read from the checkout's own dev profile and from
# made-up ones: what an identity provider signs its assertions for, and what services --idp refuses
# when a browser here cannot reach it.
test_sp_endpoint() {
  local name=dev-idp
  reset_stubs
  SANDBOX_REPO_ROOT=$REAL_REPO_ROOT
  run_command sp_endpoint_id
  SANDBOX_REPO_ROOT=$STUB_DIR/repo
  check "the API's service provider address is read from $DEV_PROFILE of the checkout: a browser's, on the API's port" \
    "$RUN_STATUS $(cat "$RUN_LOG")" "0 https://localhost:$SERVICES_API_PORT/pipeline/"

  fake_repo
  up_state "$name"
  printf 'server.port=9999\nserver.ssl.endpoint.id=https://cp-api-srv:9999/pipeline/\n' >"$PROFILE"
  run_command cmd_services_prepare --name "$name" --docker-subnets "" --idp
  check "a service provider a browser here does not reach is refused" \
    "$RUN_STATUS $(logged 'which a browser here does not reach')" '1 1'

  printf 'server.port=9999\nserver.ssl.endpoint.id=http://localhost:9999/pipeline/\n' >"$PROFILE"
  run_command cmd_services_prepare --name "$name" --docker-subnets "" --idp
  check "and one that is not https, which is all the API serves" \
    "$RUN_STATUS $(logged 'which a browser here does not reach')" '1 1'

  printf 'server.port=9999\n' >"$PROFILE"
  run_command cmd_services_prepare --name "$name" --docker-subnets "" --idp
  check "and a profile naming no service provider at all" \
    "$RUN_STATUS $(logged 'names no server.ssl.endpoint.id')" '1 1'
  state_remove "$name"
  reset_stubs
}

# What services-prepare --idp leaves for the sandbox's own identity provider: its keys, and the
# service provider's key pair, which only the sandbox signs with.
test_sandbox_idp() {
  local name=dev-own dir pki
  reset_stubs
  fake_repo
  up_state "$name"
  dir=$(state_dir "$name")
  pki=$dir/idp-pki
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --idp
  check "services-prepare --idp makes the identity provider's two key pairs, under the names its image reads them by" \
    "$RUN_STATUS $(find "$pki" -maxdepth 1 -type f -exec basename {} \; | LC_ALL=C sort | paste -sd ' ')" \
    '0 api-sso-public-cert.pem idp-private-key.pem idp-public-cert.pem ssl-private-key.pem ssl-public-cert.pem'
  check "and the service provider's own key pair, its private half for its owner only" \
    "$([[ -f $dir/api-sso-private-key.pem ]] && echo made) $(stat -c %a "$dir/api-sso-private-key.pem") $(stat -c %a "$pki/$IDP_SIGNING_KEY_NAME")" \
    'made 600 600'
  check "the certificate the identity provider serves HTTPS with, and the one the API signs with, carry localhost, which the browser reaches both by" \
    "$(openssl x509 -in "$pki/$IDP_SSL_CERT_NAME" -noout -checkhost localhost | grep -c 'does match') $(openssl x509 -in "$dir/api-sso-public-cert.pem" -noout -checkhost localhost | grep -c 'does match')" \
    '1 1'
  check "the service provider's certificate is where the identity provider's container reads it, and is the same one" \
    "$(cmp -s "$pki/api-sso-public-cert.pem" "$dir/api-sso-public-cert.pem" && echo same)" same
  check "the API's own TLS certificate is left for Tomcat, a different key from the one it signs with" \
    "$(cmp -s "$dir/api-tls.crt" "$dir/api-sso-public-cert.pem" && echo same || echo other)" other

  cp "$pki/$IDP_SIGNING_CERT_NAME" "$STUB_DIR/idp-cert-before"
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --idp
  check "a second run keeps them, so that what is registered with it stays valid" \
    "$RUN_STATUS $(cmp -s "$pki/$IDP_SIGNING_CERT_NAME" "$STUB_DIR/idp-cert-before" && echo kept)" '0 kept'

  state_remove "$name"
  reset_stubs
}

# master_state <name>: the local state services-master starts from: what up, connect and
# services-prepare leave, and the registry's token the host mints.
master_state() {
  up_state "$1"
  state_set "$1" distribution_source https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz
  printf 'eyJhbGciOiJSUzUxMiJ9.eyJzdWIiOiJub3RpZnkifQ.c2ln\n' >"$(registry_token_file "$1")"
  printf 'the API certificate\n' >"$(api_tls_cert_file "$1")"
}

test_services_master() {
  local name=dev-mst commands password
  reset_stubs
  master_state "$name"
  run_command cmd_services_master --name "$name"
  check "services-master succeeds" "$RUN_STATUS" 0
  check "it copies the registry's token to the master over SSH, for root only, and never through Run Command" \
    "$(grep -c "^sudo sh -c 'umask 077 && mkdir -p /etc/cp-sandbox/registry && cat >/etc/cp-sandbox/registry/notify-token.secret.part && mv -f /etc/cp-sandbox/registry/notify-token.secret.part /etc/cp-sandbox/registry/notify-token.secret'$" "$SSH_COMMANDS") $(cat "$STUB_DIR/ssh-file.notify-token.secret") $(grep -c 'eyJhbGciOiJSUzUxMiJ9.eyJzdWIiOiJub3RpZnkifQ' "$SSM_COMMANDS" || true)" \
    '1 eyJhbGciOiJSUzUxMiJ9.eyJzdWIiOiJub3RpZnkifQ.c2ln 0'
  commands=$(cat "$SSM_COMMANDS")
  check "it copies install-services.sh, the tools' Dockerfiles and the API's certificate, then runs it with the address, the build, every Dockerfile, the images CP_SANDBOX_TOOLS_LIST names, and where the registry notifies the API" \
    "$(grep -c '^# copy install-services.sh centos-7.Dockerfile api-tls.crt to /opt/cp-sandbox' <<<"$commands") $(grep -c 'bash /opt/cp-sandbox/install-services.sh 10.0.0.7 https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz --dockerfile /opt/cp-sandbox/centos-7.Dockerfile --tool cloud-pipeline:tools-base-rockylinux-8-0.25 --notify-url https://10.0.0.7:9999/pipeline/restapi/dockerRegistry/notify --api-cert /opt/cp-sandbox/api-tls.crt >>/var/log/cp-sandbox/install-services.log' <<<"$commands")" \
    '1 1'
  check "and says which tools the master's registry gets" \
    "$(logged 'its tools (library/centos:7 library/rockylinux:8)')" 1
  check "it fetches the registry's certificate over SSH, as root" \
    "$(grep -c '^sudo cat /etc/cp-sandbox/registry/registry.crt$' "$SSH_COMMANDS") $(head -n 1 "$(registry_cert_file "$name")")" \
    '1 -----BEGIN CERTIFICATE-----'
  password=$(registry_password_file "$name")
  check "and its user's password, into the local state, for its owner only" \
    "$(grep -c '^sudo cat /etc/cp-sandbox/registry/password.secret$' "$SSH_COMMANDS") $(cat "$password") $(stat -c %a "$password")" \
    "1 $FAKE_REGISTRY_PASSWORD 600"
  check "the state says the runs get the build's pipe-common, and no output holds the token or the password" \
    "$(state_get "$name" distribution_pipe_common) $(logged 'eyJhbGciOiJSUzUxMiJ9.eyJzdWIiOiJub3RpZnkifQ') $(logged "$FAKE_REGISTRY_PASSWORD")" 'published 0 0'

  FAKE_REGISTRY_PASSWORD='not a password' run_command cmd_services_master --name "$name"
  check "a master that holds no password for the registry fails, and says so" \
    "$RUN_STATUS $(logged '/etc/cp-sandbox/registry/password.secret on i-master holds no password')" '1 1'
  rm "$(registry_token_file "$name")"
  run_command cmd_services_master --name "$name"
  check "without the registry's token, it fails before anything reaches the master" \
    "$RUN_STATUS $(logged "sandbox $name has no registry-token.secret: run sandbox.sh services") $(wc -l <"$SSM_COMMANDS") $(wc -l <"$SSH_COMMANDS")" \
    '1 1 0 0'
  rm -f "$STUB_DIR"/ssh-file.*
  state_remove "$name"
  reset_stubs
}

test_services_tools_list() {
  local name=dev-tls real_scripts_dir
  reset_stubs
  master_state "$name"
  CP_SANDBOX_TOOLS_LIST='cloud-pipeline:tools-base-ubuntu-18.04-0.25, quay.io/lifescience/cloud-pipeline:tools-base-nextflow-0.25'
  run_command cmd_services_master --name "$name"
  check "every image the list names goes to the master, spaces after the commas and all, as the tool its tag gives" \
    "$RUN_STATUS $(grep -c -- '--dockerfile /opt/cp-sandbox/centos-7.Dockerfile --tool cloud-pipeline:tools-base-ubuntu-18.04-0.25 --tool quay.io/lifescience/cloud-pipeline:tools-base-nextflow-0.25 ' "$SSM_COMMANDS") $(logged 'its tools (library/centos:7 library/ubuntu:18.04 library/nextflow:latest)')" \
    '0 1 1'

  CP_SANDBOX_TOOLS_LIST=none
  run_command cmd_services_master --name "$name"
  check "with none, the master gets the tools of host/dockers/ alone" \
    "$RUN_STATUS $(grep -c -- '--tool ' "$SSM_COMMANDS" || true) $(logged 'its tools (library/centos:7)')" '0 0 1'

  CP_SANDBOX_TOOLS_LIST='cloud-pipeline:tools-base-ubuntu-16.04-0.25,cloud-pipeline:tools-base-ubuntu-18.04-0.25'
  run_command cmd_services_master --name "$name"
  check "two tags of one image are no conflict: both go, as the versions of one tool" \
    "$RUN_STATUS $(logged 'its tools (library/centos:7 library/ubuntu:16.04 library/ubuntu:18.04)')" '0 1'

  reset_stubs
  master_state "$name"
  CP_SANDBOX_TOOLS_LIST=cloud-pipeline:tools-base-centos-7-0.25
  run_command cmd_services_master --name "$name"
  check "a list that names the image and tag a Dockerfile gives too fails, before anything reaches the master" \
    "$RUN_STATUS $(logged 'the sandbox is asked for the tool library/centos:7 twice') $(wc -l <"$SSM_COMMANDS") $(wc -l <"$SSH_COMMANDS")" \
    '1 1 0 0'
  CP_SANDBOX_TOOLS_LIST='cloud-pipeline:tools-base-rockylinux-8-0.25,cloud-pipeline'
  run_command cmd_services_master --name "$name"
  check "and so does one whose entry carries no tag, naming the file to fix" \
    "$RUN_STATUS $(logged "CP_SANDBOX_TOOLS_LIST in $SANDBOX_ENV_FILE names cloud-pipeline without a tag") $(wc -l <"$SSM_COMMANDS") $(wc -l <"$SSH_COMMANDS")" \
    '1 1 0 0'
  CP_SANDBOX_TOOLS_LIST='cloud-pipeline:tools-mlops-cp-mlflow-0.25'
  run_command cmd_services_master --name "$name"
  check "or a tag the platform publishes under another prefix, as its mlops tools are" \
    "$RUN_STATUS $(logged 'whose tag does not start with tools-base-')" '1 1'
  CP_SANDBOX_TOOLS_LIST='cloud-pipeline:tools-base-rockylinux'
  run_command cmd_services_master --name "$name"
  check "or one that holds no version after the prefix" \
    "$RUN_STATUS $(logged 'whose tag holds nothing but tools-base- and a name')" '1 1'
  CP_SANDBOX_TOOLS_LIST='cloud-pipeline:tools-base-Rocky-8-0.25'
  run_command cmd_services_master --name "$name"
  check "or one whose tag gives no name for an image, which the master would be the one to refuse" \
    "$RUN_STATUS $(logged 'gives the tool library/Rocky:8, which is no name for a Docker image') $(wc -l <"$SSM_COMMANDS")" \
    '1 1 0'

  # A dockers directory of the test's own, in the throw-away state: both cases below stop in
  # sandbox_tools, before anything else of SCRIPTS_DIR is read.
  CP_SANDBOX_TOOLS_LIST=none
  real_scripts_dir=$SCRIPTS_DIR
  SCRIPTS_DIR=$STUB_DIR/scripts
  mkdir -p "$SCRIPTS_DIR/$TOOLS_DOCKERS_DIR"
  printf 'FROM scratch\n' >"$SCRIPTS_DIR/$TOOLS_DOCKERS_DIR/Rocky-8.Dockerfile"
  run_command cmd_services_master --name "$name"
  check "a Dockerfile whose name is no name for an image fails here, not on the master" \
    "$RUN_STATUS $(logged 'gives the tool library/Rocky:8, which is no name for a Docker image') $(wc -l <"$SSM_COMMANDS") $(wc -l <"$SSH_COMMANDS")" \
    '1 1 0 0'
  for dockerfile in -foo a--b foo-; do
    printf 'FROM scratch\n' >"$SCRIPTS_DIR/$TOOLS_DOCKERS_DIR/$dockerfile.Dockerfile"
    run_command cmd_services_master --name "$name"
    check "and so does $dockerfile.Dockerfile, whose separators Docker takes nowhere near an end" \
      "$RUN_STATUS $(logged 'which is no name for a Docker image') $(wc -l <"$SSM_COMMANDS") $(wc -l <"$SSH_COMMANDS")" \
      '1 1 0 0'
    rm -f "$SCRIPTS_DIR/$TOOLS_DOCKERS_DIR/$dockerfile.Dockerfile"
  done
  rm -f "$SCRIPTS_DIR/$TOOLS_DOCKERS_DIR/Rocky-8.Dockerfile"
  run_command cmd_services_master --name "$name"
  check "and a sandbox the two sources leave with no tool at all fails too" \
    "$RUN_STATUS $(logged 'the sandbox would get no tool') $(wc -l <"$SSM_COMMANDS") $(wc -l <"$SSH_COMMANDS")" \
    '1 1 0 0'
  rm -rf "$STUB_DIR/scripts"
  SCRIPTS_DIR=$real_scripts_dir
  reset_config
  state_remove "$name"
  reset_stubs
}

# fake_pipe_common: the checkout's workflows/pipe-common, with the caches Python and pytest leave.
fake_pipe_common() {
  local dir=$SANDBOX_REPO_ROOT/$PIPE_COMMON_DIR
  rm -rf "$dir"
  mkdir -p "$dir/pipeline/__pycache__" "$dir/shell" "$dir/.pytest_cache"
  printf 'from setuptools import setup\n' >"$dir/setup.py"
  printf '# the package\n' >"$dir/pipeline/__init__.py"
  printf 'cache\n' | tee "$dir/pipeline/__pycache__/__init__.cpython-312.pyc" "$dir/pipeline/old.pyc" \
    "$dir/.pytest_cache/v" >/dev/null
  printf '#!/bin/bash\n' >"$dir/shell/script.sh"
  chmod 0755 "$dir/shell/script.sh"
}

test_pipe_common_from_checkout() {
  local name=dev-pc archive hash
  reset_stubs
  fake_repo
  fake_pipe_common
  master_state "$name"
  run_command cmd_services_master --name "$name" --pipe-common-from-checkout
  check "services-master --pipe-common-from-checkout succeeds" "$RUN_STATUS" 0
  check "it copies the checkout's pipe-common to the master over SSH, for root only" \
    "$(grep -c "^sudo sh -c 'umask 077 && mkdir -p /opt/cp-sandbox && cat >/opt/cp-sandbox/pipe-common.tar.gz.part && mv -f /opt/cp-sandbox/pipe-common.tar.gz.part /opt/cp-sandbox/pipe-common.tar.gz'$" "$SSH_COMMANDS")" 1
  archive=$STUB_DIR/ssh-file.pipe-common.tar.gz
  check "the archive holds what the directory holds, at its root, without the caches, owned by root" \
    "$(tar -tzf "$archive" | paste -sd ' ') | $(tar -tvzf "$archive" | awk '{print $2}' | sort -u | paste -sd ' ') | $(tar -tvzf "$archive" shell/script.sh | cut -c1-10)" \
    'pipeline/ pipeline/__init__.py setup.py shell/ shell/script.sh | 0/0 | -rwxr-xr-x'
  hash=$(sha256sum "$archive" | cut -d' ' -f1)
  check "install-services.sh serves it in place of the build's" \
    "$(grep -c 'bash /opt/cp-sandbox/install-services.sh 10.0.0.7 https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz --dockerfile /opt/cp-sandbox/centos-7.Dockerfile --tool cloud-pipeline:tools-base-rockylinux-8-0.25 --notify-url https://10.0.0.7:9999/pipeline/restapi/dockerRegistry/notify --api-cert /opt/cp-sandbox/api-tls.crt --pipe-common /opt/cp-sandbox/pipe-common.tar.gz >>' "$SSM_COMMANDS")" 1
  check "the state records the archive's hash, and says where the runs get pipe-common" \
    "$(state_get "$name" distribution_pipe_common) $(logged 'and pipe-common from this checkout.')" "checkout $hash 1"
  pack_pipe_common "$STUB_DIR/again.tar.gz"
  check "the same files make the same archive" "$(sha256sum "$STUB_DIR/again.tar.gz" | cut -d' ' -f1)" "$hash"

  run_command cmd_services_master --name "$name"
  check "without it, nothing is copied, the build's is served, and the state says so" \
    "$RUN_STATUS $(grep -c 'pipe-common.tar.gz' "$SSH_COMMANDS") $(grep -c -- '--pipe-common' "$SSM_COMMANDS") $(state_get "$name" distribution_pipe_common)" \
    '0 0 0 published'

  rm "$SANDBOX_REPO_ROOT/$PIPE_COMMON_DIR/setup.py"
  run_command cmd_services_master --name "$name" --pipe-common-from-checkout
  check "a checkout without pipe-common's setup.py is refused, before install-services.sh runs" \
    "$RUN_STATUS $(logged "$PIPE_COMMON_DIR in $SANDBOX_REPO_ROOT has no setup.py") $(grep -c 'bash /opt/cp-sandbox/install-services.sh' "$SSM_COMMANDS")" \
    '1 1 0'
  rm -rf "${SANDBOX_REPO_ROOT:?}/$PIPE_COMMON_DIR" "$STUB_DIR"/ssh-file.* "$STUB_DIR/again.tar.gz"
  state_remove "$name"
  reset_stubs
}

test_optional_services() {
  check "--with takes the services in any order, and lists them in their own" \
    "$(optional_services monitoring,billing) | $(optional_services search,search) | $(optional_services all) | $(optional_services all,search)" \
    'billing monitoring | search | billing search monitoring async-tasks | billing search monitoring async-tasks'
  run_command optional_services billing,mail
  check "and refuses a word that is not a service" \
    "$RUN_STATUS $(logged '--with: no service mail; the services are billing search monitoring async-tasks, or all')" '1 1'
  check "jar_services keeps the jars among them, in their order" \
    "$(jar_services 'billing async-tasks search') | [$(jar_services async-tasks)] | [$(jar_services '')]" \
    'billing search | [] | []'
  run_command services_options --name dev-svc --with search,billing
  check "services_options sets them" "$RUN_STATUS" 0
  services_options --name dev-svc --with search,billing
  check "as words" "$SERVICES_WITH" 'billing search'
  check "which with_service finds" \
    "$(with_service search && echo yes) $(with_service monitoring search && echo yes) $(with_service monitoring || echo no)" \
    'yes yes no'
  services_options --name dev-svc
  check "and none without --with" "[$SERVICES_WITH]" '[]'
}

test_service_settings() {
  local name=dev-svc dir service
  reset_stubs
  fake_repo
  up_state "$name"
  dir=$(state_dir "$name")
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with all
  check "services-prepare --with all succeeds" "$RUN_STATUS" 0
  check "and writes no settings for async-tasks, which has none, and reads no bucket without one" \
    "$([[ -e $dir/async-tasks.properties ]] && echo written) $(called 's3api get-bucket-location')" ' '
  # shellcheck disable=SC2016 # the placeholder is the services' settings', not this shell's
  for service in billing search monitoring; do
    check "the $service service reaches the API on the network, with the token its container exports" \
      "$(grep -E '^cloud.pipeline.(host|token)=' "$dir/$service.properties" | paste -sd '|' -)" \
      'cloud.pipeline.host=https://api:9999/pipeline/restapi/|cloud.pipeline.token=${CP_API_JWT_ADMIN}'
    check "and keeps the rest of its module's settings, with a word on where they came from" \
      "$(grep -c -e "^# The settings of $(service_module "$service")$" -e '^sync.storage.s3.disable=true$' "$dir/$service.properties") $(head -n 1 "$dir/$service.properties")" \
      "2 # Written by sandbox.sh services for sandbox $name: $(service_module "$service")/$SERVICE_SETTINGS, with the settings below it"
  done
  check "billing and search write to the sandbox's Elasticsearch" \
    "$(grep -hE '^elasticsearch.client.(url|port|scheme)=' "$dir/billing.properties" "$dir/search.properties" | sort -u | paste -sd '|' -)" \
    'elasticsearch.client.port=9200|elasticsearch.client.scheme=http|elasticsearch.client.url=elasticsearch'
  check "billing bills runs" "$(grep '^sync.run.disable=' "$dir/billing.properties")" 'sync.run.disable=false'
  check "on the schedule the platform's billing image has by default, and only billing" \
    "$(grep -h '^sync.billing.schedule=' "$dir/billing.properties" "$dir/search.properties" "$dir/monitoring.properties" | paste -sd '|' -)" \
    'sync.billing.schedule=0 30 1 ? * *|sync.billing.schedule=0 */3 * ? * *|sync.billing.schedule=0 */3 * ? * *'
  check "search reads the API's database" "$(grep '^database.url=' "$dir/search.properties")" \
    'database.url=jdbc:postgresql://db:5432/pipeline'
  check "search runs without the NFS events synchronizer, which needs a bucket of events" \
    "$(grep -c '^sync.nfs-file.observer.sync.disable=true$' "$dir/search.properties" "$dir/billing.properties" "$dir/monitoring.properties" | cut -d: -f2 | paste -sd ' ' -)" \
    '1 0 0'
  check "monitoring writes to the sandbox's Elasticsearch, and keeps the credits' time in its working directory" \
    "$(grep -E '^(es.host|es.port|platform.usage.credits.monitor.execution.timestamp.file)=' "$dir/monitoring.properties" | paste -sd '|' -)" \
    'es.host=elasticsearch|es.port=9200|platform.usage.credits.monitor.execution.timestamp.file=lastPlatformUsageCreditsMonitorTime.txt'
  check "the others' Elasticsearch settings stay as their modules have them" \
    "$(grep -c '^elasticsearch.client.url=localhost$' "$dir/monitoring.properties") $(grep -c '^es.port=30094$' "$dir/billing.properties" "$dir/search.properties" | cut -d: -f2 | paste -sd ' ' -)" \
    '1 1 1'
  check "the settings hold no secret" \
    "$(grep -c -e "$FAKE_TOKEN" -e 'eyJ' "$dir/billing.properties" "$dir/search.properties" "$dir/monitoring.properties" | cut -d: -f2 | paste -sd ' ' -)" \
    '0 0 0'

  rm -f "$dir"/*.properties
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets ""
  check "services-prepare writes no service's settings without --with" \
    "$RUN_STATUS $(find "$dir" -name '*.properties' ! -name api.properties | wc -l)" '0 0'

  rm -f "$SANDBOX_REPO_ROOT/elasticsearch-agent/$SERVICE_SETTINGS"
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with search
  check "it fails when a module has no settings" \
    "$RUN_STATUS $(logged "elasticsearch-agent/$SERVICE_SETTINGS is not in $SANDBOX_REPO_ROOT")" '1 1'

  rm -f "$SANDBOX_REPO_ROOT/$BILLING_DEPLOY_SETTINGS" "$dir"/*.properties
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with billing
  check "it fails when the billing image has no settings, says so, and writes no billing settings" \
    "$RUN_STATUS $(logged "$BILLING_DEPLOY_SETTINGS is not in $SANDBOX_REPO_ROOT") $(find "$dir" -name billing.properties | wc -l)" \
    '1 1 0'
  # shellcheck disable=SC2016 # the placeholder is the image's settings', not this shell's
  printf 'sync.billing.schedule=${CP_BILLING_SYNC_SCHEDULE}\n' >"$SANDBOX_REPO_ROOT/$BILLING_DEPLOY_SETTINGS"
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with billing
  check "it fails when the image's schedule is a variable with no default, and writes no billing settings" \
    "$RUN_STATUS $(logged "$BILLING_DEPLOY_SETTINGS in $SANDBOX_REPO_ROOT gives sync.billing.schedule no value") $(find "$dir" -name billing.properties | wc -l)" \
    '1 1 0'
  state_remove "$name"
  reset_stubs
}

# The billing image's schedule, read from the checkout's own settings, and from made-up ones.
test_async_tasks_bucket() {
  local name=dev-svc
  reset_stubs
  CP_SANDBOX_ASYNC_TASKS_BUCKET=cp-sandbox-archives
  STUB_OUTPUT["s3api get-bucket-location"]=eu-west-1
  run_command check_async_tasks_bucket
  check "a bucket in the sandbox's region passes" \
    "$RUN_STATUS $(called 's3api get-bucket-location' | grep -c -- '--bucket cp-sandbox-archives --query LocationConstraint' || true)" '0 1'
  STUB_OUTPUT["s3api get-bucket-location"]=EU
  run_command check_async_tasks_bucket
  check "a bucket of the old EU constraint is in eu-west-1" "$RUN_STATUS" 0
  STUB_OUTPUT["s3api get-bucket-location"]=None
  run_command check_async_tasks_bucket
  check "a bucket with no location constraint is in us-east-1, and refused in another region" \
    "$RUN_STATUS $(logged 'is in us-east-1, and the sandbox in eu-west-1: name a bucket in eu-west-1')" '1 1'
  SANDBOX_REGION=us-east-1
  run_command check_async_tasks_bucket
  check "and passes in us-east-1" "$RUN_STATUS" 0
  SANDBOX_REGION=eu-west-1
  STUB_ERROR["s3api get-bucket-location"]=NoSuchBucket
  run_command check_async_tasks_bucket
  check "a bucket that cannot be read fails" \
    "$RUN_STATUS $(logged 'could not read the region of the bucket cp-sandbox-archives')" '1 1'

  reset_stubs
  CP_SANDBOX_ASYNC_TASKS_BUCKET=cp-sandbox-archives
  STUB_OUTPUT["s3api get-bucket-location"]=us-west-2
  fake_repo
  up_state "$name"
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with async-tasks
  check "services-prepare --with async-tasks checks the bucket's region" \
    "$RUN_STATUS $(logged 'is in us-west-2, and the sandbox in eu-west-1')" '1 1'
  CP_SANDBOX_ASYNC_TASKS_BUCKET=
  state_remove "$name"
  reset_stubs
}

test_billing_schedule() {
  local file=$STUB_DIR/repo/$BILLING_DEPLOY_SETTINGS
  SANDBOX_REPO_ROOT=$REAL_REPO_ROOT
  run_command billing_schedule
  SANDBOX_REPO_ROOT=$STUB_DIR/repo
  check "the billing image's schedule is read from $BILLING_DEPLOY_SETTINGS: once a day, at midnight" \
    "$RUN_STATUS $(cat "$RUN_LOG")" '0 0 0 0 ? * *'
  mkdir -p "$(dirname "$file")"
  # shellcheck disable=SC2016 # the placeholders are the image's settings', not this shell's
  printf 'sync.billing.schedule=${A:0 0 1 ? * *}\nsync.billing.schedule=${B_2:0 0 2 ? * *}\n' >"$file"
  run_command billing_schedule
  check "of the key's lines, the last counts, as in Java's properties, and its default is taken" \
    "$RUN_STATUS $(cat "$RUN_LOG")" '0 0 0 2 ? * *'
  printf 'sync.billing.schedule=0 0 3 ? * *\n' >"$file"
  run_command billing_schedule
  check "a plain value is taken as it is" "$RUN_STATUS $(cat "$RUN_LOG")" '0 0 0 3 ? * *'
  printf 'sync.billing.center.key=billing-group\n' >"$file"
  run_command billing_schedule
  check "without the key, it fails and says so" \
    "$RUN_STATUS $(logged "$BILLING_DEPLOY_SETTINGS in $SANDBOX_REPO_ROOT gives sync.billing.schedule no value")" '1 1'
  rm -f "$file"
}

# The installer's search preferences, read from the checkout's own configure-utils.sh, and from
# made-up ones.
test_search_preferences() {
  local preferences installer=$STUB_DIR/repo/$INSTALLER_UTILS
  SANDBOX_REPO_ROOT=$REAL_REPO_ROOT
  run_command search_preferences
  preferences=$(grep '^\[' "$RUN_LOG" || true)
  SANDBOX_REPO_ROOT=$STUB_DIR/repo
  check "the installer's search preferences are read from $INSTALLER_UTILS" "$RUN_STATUS" 0
  check "with the sandbox's Elasticsearch in place of the platform's, and the installer's visibility" \
    "$(jq -c '[.[] | select(.name | test("^search.elastic.(scheme|host|port)$")) | [.name, .value, .visible]]' <<<"$preferences")" \
    '[["search.elastic.scheme","http",true],["search.elastic.host","elasticsearch",true],["search.elastic.port","9200",false]]'
  check "the index of each kind of document, as the installer's here-document has it" \
    "$(jq -r '.[] | select(.name == "search.elastic.index.type.prefix") | .value | fromjson | [.PIPELINE_RUN, .TOOL] | join(" ")' <<<"$preferences")" \
    'cp-pipeline-run cp-tool'
  check "each preference once, none with a value from the installer's config, and only search ones" \
    "$(jq -r '[length == (map(.name) | unique | length), all(.[]; (.value | contains("$") | not) and (.name | startswith("search.elastic.")))] | join(" ")' <<<"$preferences")" \
    'true true'
  check "every preference the installer sets is there" \
    "$(jq -r 'map(.name) | contains(["search.elastic.allowed.users.field", "search.elastic.allowed.groups.field", "search.elastic.type.field"])' <<<"$preferences")" \
    true

  mkdir -p "$(dirname "$installer")"
  cat >"$installer" <<'INSTALLER'
function api_register_other {
    api_set_preference "search.elastic.host" "not-this-one" "false"
}

function api_register_search {
    api_set_preference "search.elastic.scheme" "http" "false"
    api_set_preference "search.elastic.scheme" "${CP_SEARCH_ELK_INTERNAL_SCHEME:-http}" "true"
    api_set_preference "search.elastic.hide.deleted" "${CP_SEARCH_HIDE_DELETED:-true}" "false"
    api_set_preference "search.elastic.type.field" "doc_type" "false"
local search_elastic_index_type_prefix="{}"
read -r -d '' search_elastic_index_type_prefix <<-EOF
	{
	    "TOOL": "cp-tool"
	}
EOF
    search_elastic_index_type_prefix="$(escape_string "$search_elastic_index_type_prefix")"
    api_set_preference "search.elastic.index.type.prefix" "$search_elastic_index_type_prefix" "false"
    api_set_preference "git.repository.indexing.enabled" "true" "false"
}

function api_register_after {
    api_set_preference "search.elastic.port" "1" "false"
}
INSTALLER
  run_command search_preferences
  check "only the installer's search function is read, and a value from its config, but the address, is left and named" \
    "$RUN_STATUS $(grep '^\[' "$RUN_LOG" | jq -c 'map([.name, .value, .visible])') $(logged 'Left as the API has them, since the installer sets them from its config: search.elastic.hide.deleted.')" \
    '0 [["search.elastic.scheme","http",true],["search.elastic.type.field","doc_type",false],["search.elastic.index.type.prefix","{\"TOOL\":\"cp-tool\"}",false],["search.elastic.version","V6",false]] 1'
  printf 'function api_register_search {\n}\n' >"$installer"
  run_command search_preferences
  check "an installer whose search function sets nothing is refused" \
    "$RUN_STATUS $(logged 'api_register_search in deploy/contents/install/app/configure-utils.sh sets no search preference')" '1 1'
  rm -f "$installer"
  run_command search_preferences
  check "and so is a checkout without the installer" "$RUN_STATUS $(logged "$INSTALLER_UTILS is not in")" '1 1'
}

# What curl is asked of the search server, and answers: its arguments and its stdin, recorded, and
# SEARCH_ANSWER, or a failure, as --fail has it, when SEARCH_ANSWER is empty. SEARCH_SECRET is the
# password of the auth, which no output may hold.
SEARCH_ANSWER=
SEARCH_SECRET=search-password-that-must-never-be-printed
search_curl() {
  printf '%s\n' "$*" >"$STUB_DIR/search-curl-args"
  cat >"$STUB_DIR/search-curl-stdin"
  [[ -n $SEARCH_ANSWER ]] || { echo 'curl: (22) The requested URL returned error: 401' >&2; return 22; }
  printf '%s\n' "$SEARCH_ANSWER"
}
eval "listing_curl() $(declare -f curl | sed 1d)"

# --search-url: the search server's address, the client its answer at / calls for, and the auth
# curl asks with.
test_search_url() {
  local name=dev-svc case distribution number expected
  services_options --name "$name"
  check "without --search-url, the search is the sandbox's own Elasticsearch" \
    "$SEARCH_SCHEME://$SEARCH_HOST:$SEARCH_PORT [$SERVICES_SEARCH_URL]" 'http://elasticsearch:9200 []'
  services_options --name "$name" --search-url https://search-x.eu-west-1.es.amazonaws.com/
  check "an https URL without a port is on 443, and is written again with it" \
    "$SEARCH_SCHEME $SEARCH_HOST $SEARCH_PORT $SERVICES_SEARCH_URL" \
    'https search-x.eu-west-1.es.amazonaws.com 443 https://search-x.eu-west-1.es.amazonaws.com:443'
  services_options --name "$name" --search-url http://10.0.0.9:9200
  check "an http URL keeps its port" "$SEARCH_SCHEME $SEARCH_PORT $SERVICES_SEARCH_URL" 'http 9200 http://10.0.0.9:9200'
  services_options --name "$name" --search-url http://search-x
  check "and is on 80 without one" "$SEARCH_PORT" 80
  run_command services_options --name "$name" --search-url https://search-x/path
  check "a URL with a path is refused" \
    "$RUN_STATUS $(logged '--search-url https://search-x/path is not http://<host>[:<port>] or https://<host>[:<port>]')" '1 1'
  run_command services_options --name "$name" --search-url search-x:443
  check "and so is one without a scheme" "$RUN_STATUS $(logged '--search-url search-x:443 is not')" '1 1'

  eval "curl() $(declare -f search_curl | sed 1d)"
  services_options --name "$name" --search-url https://search-x.eu-west-1.es.amazonaws.com
  # Elasticsearch names no distribution; OpenSearch does, in compatibility mode too.
  for case in 'opensearch 7.10.2 V7' 'opensearch 2.19.0 V7' 'none 7.10.2 V7' 'none 6.8.23 V6'; do
    read -r distribution number expected <<<"$case"
    SEARCH_ANSWER=$(jq -cn --arg distribution "$distribution" --arg number "$number" \
      '{version: ({number: $number} + if $distribution == "none" then {} else {distribution: $distribution} end)}')
    run_command search_version
    check "a server that answers version $number, distribution $distribution, takes the $expected client" \
      "$RUN_STATUS $(cat "$RUN_LOG")" "0 $expected"
  done
  SEARCH_ANSWER='{"version": {"number": "8.11.0"}}'
  run_command search_version
  check "Elasticsearch 8 is refused, and named" \
    "$RUN_STATUS $(logged "the search server at https://search-x.eu-west-1.es.amazonaws.com:443 is elasticsearch 8.11.0, which the platform's services do not speak: Elasticsearch 6 or 7, or OpenSearch")" '1 1'
  SEARCH_ANSWER='<html>not a search server</html>'
  run_command search_version
  check "and so is an answer that is not a search server's" "$RUN_STATUS $(logged 'of no version')" '1 1'

  SEARCH_ANSWER=
  CP_SANDBOX_SEARCH_AUTH="cpadmin:pa\"ss\\$SEARCH_SECRET"
  run_command search_version
  check "a server that refuses the auth stops it, says what to check, and prints no password" \
    "$RUN_STATUS $(logged "the search server at https://search-x.eu-west-1.es.amazonaws.com:443 does not answer, or refuses CP_SANDBOX_SEARCH_AUTH") $(logged "$SEARCH_SECRET")" \
    '1 1 0'
  check "curl reads the auth from a config on its stdin, its quote and backslash escaped" \
    "$(cat "$STUB_DIR/search-curl-stdin")" "user = \"cpadmin:pa\\\"ss\\\\$SEARCH_SECRET\""
  check "and has none of it on its command line, which asks for the server's root" \
    "$(grep -c "$SEARCH_SECRET" "$STUB_DIR/search-curl-args" || true) $(cat "$STUB_DIR/search-curl-args")" \
    '0 --silent --show-error --fail --max-time 30 --config - https://search-x.eu-west-1.es.amazonaws.com:443/'
  CP_SANDBOX_SEARCH_AUTH=
  SEARCH_ANSWER='{"version": {"number": "6.8.23"}}'
  run_command search_version
  check "without auth, curl's config is empty" "$RUN_STATUS [$(cat "$STUB_DIR/search-curl-stdin")]" '0 []'
  eval "curl() $(declare -f listing_curl | sed 1d)"
  SEARCH_ANSWER=
  services_options --name "$name"
}

# services-prepare --search-url: the settings of billing and search, and the auth file, for the
# search server; its own Elasticsearch for monitoring.
test_search_url_settings() {
  local name=dev-svc dir file
  reset_stubs
  fake_repo
  up_state "$name"
  dir=$(state_dir "$name")
  file=$(search_auth_file "$name")
  eval "curl() $(declare -f search_curl | sed 1d)"
  SEARCH_ANSWER='{"version": {"distribution": "opensearch", "number": "7.10.2"}}'
  CP_SANDBOX_SEARCH_AUTH="cpadmin:$SEARCH_SECRET"
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with all \
    --search-url https://search-x.eu-west-1.es.amazonaws.com
  check "services-prepare --search-url succeeds, and says which client the server takes" \
    "$RUN_STATUS $(logged "Sandbox $name: the search server at https://search-x.eu-west-1.es.amazonaws.com:443 takes the V7 client.")" '0 1'
  check "billing and search write to that server, with its client" \
    "$(grep -hE '^elasticsearch.client.(url|port|scheme|version)=' "$dir/billing.properties" "$dir/search.properties" | sort -u | paste -sd '|' -)" \
    'elasticsearch.client.port=443|elasticsearch.client.scheme=https|elasticsearch.client.url=search-x.eu-west-1.es.amazonaws.com|elasticsearch.client.version=V7'
  check "and create their indices from that version's templates" \
    "$(grep -h '\.index\.mapping=' "$dir/billing.properties" "$dir/search.properties" | sort -u)" \
    'sync.run.index.mapping=classpath:/templates/V7/pipeline_run.json'
  check "monitoring keeps the sandbox's Elasticsearch" \
    "$(grep -E '^es.(host|port)=' "$dir/monitoring.properties" | paste -sd '|' -)" 'es.host=elasticsearch|es.port=9200'
  # shellcheck disable=SC2012 # the mode, as ls shows it on Linux
  check "the auth goes to its own file, for its owner only, and to no settings" \
    "$(cat "$file") $(ls -l "$file" | cut -c1-10) $(grep -c "$SEARCH_SECRET" "$dir"/*.properties | cut -d: -f2 | paste -sd ' ' -)" \
    "cpadmin:$SEARCH_SECRET -rw------- 0 0 0 0"

  CP_SANDBOX_SEARCH_AUTH=
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with search \
    --search-url https://search-x.eu-west-1.es.amazonaws.com
  check "a config without auth leaves no auth file" "$RUN_STATUS $([[ -e $file ]] && echo kept)" '0 '

  CP_SANDBOX_SEARCH_AUTH="cpadmin:$SEARCH_SECRET"
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with search \
    --search-url https://search-x.eu-west-1.es.amazonaws.com
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with search
  check "nor does a run without --search-url, which writes to the sandbox's Elasticsearch again, with the module's client and templates" \
    "$RUN_STATUS $([[ -e $file ]] && echo kept) $(grep -E '^elasticsearch.client.(url|version)=|\.index\.mapping=' "$dir/search.properties" | paste -sd '|' -)" \
    '0  elasticsearch.client.url=elasticsearch|sync.run.index.mapping=classpath:/templates/V6/pipeline_run.json'

  CP_SANDBOX_SEARCH_AUTH=cpadmin
  rm -f "$STUB_DIR/search-curl-args"
  run_command search_version
  check "an auth without a password is refused, before curl would ask for one" \
    "$RUN_STATUS $(logged 'CP_SANDBOX_SEARCH_AUTH is not user:password') $([[ -e $STUB_DIR/search-curl-args ]] && echo asked)" '1 1 '
  CP_SANDBOX_SEARCH_AUTH="cpadmin:$SEARCH_SECRET"

  local service module mappings mapping count=0 missing=''
  services_options --name "$name" --search-url https://search-x.eu-west-1.es.amazonaws.com
  SANDBOX_REPO_ROOT=$REAL_REPO_ROOT SEARCH_VERSION=V7
  for service in billing search; do
    module=$(service_module "$service")
    mappings=$(search_mappings "$service")
    while IFS= read -r mapping; do
      count=$((count + 1))
      mapping=${mapping#*=classpath:}
      [[ -f $REAL_REPO_ROOT/$module/src/main/resources$mapping ]] || missing+=" $module$mapping"
    done <<<"$mappings"
  done
  SANDBOX_REPO_ROOT=$STUB_DIR/repo
  check "every V7 template the modules' mappings then name is in the module, one for each V6 mapping" \
    "[$missing] $count" \
    "[] $(cat "$REAL_REPO_ROOT"/{billing-report-agent,elasticsearch-agent}/"$SERVICE_SETTINGS" | grep -c '\.index\.mapping=.*/templates/V6/')"
  services_options --name "$name"

  SEARCH_ANSWER=
  CP_SANDBOX_DISTRIBUTION_URL=https://example.com/builds/cloud-pipeline.0.17.0.1.abc.tgz \
    run_command cmd_services_prepare --name "$name" --docker-subnets "" --with search \
    --search-url https://search-x.eu-west-1.es.amazonaws.com
  check "a server that does not answer stops it before the API's settings" \
    "$RUN_STATUS $(logged 'does not answer, or refuses CP_SANDBOX_SEARCH_AUTH') $(logged "wrote the API's settings")" '1 1 0'
  eval "curl() $(declare -f listing_curl | sed 1d)"
  CP_SANDBOX_SEARCH_AUTH=
  state_remove "$name"
  reset_stubs
}

# The installer's search preferences, pointed at the server --search-url names.
test_search_url_preferences() {
  local preferences
  SANDBOX_REPO_ROOT=$REAL_REPO_ROOT
  services_options --name dev-svc --search-url https://search-x.eu-west-1.es.amazonaws.com
  SEARCH_VERSION=V7
  run_command search_preferences
  preferences=$(grep '^\[' "$RUN_LOG" || true)
  SANDBOX_REPO_ROOT=$STUB_DIR/repo
  check "the API's search is that server, with its client" \
    "$RUN_STATUS $(jq -c '[.[] | select(.name | test("^search.elastic.(scheme|host|port|version)$")) | [.name, .value]] | sort' <<<"$preferences")" \
    '0 [["search.elastic.host","search-x.eu-west-1.es.amazonaws.com"],["search.elastic.port","443"],["search.elastic.scheme","https"],["search.elastic.version","V7"]]'

  SANDBOX_REPO_ROOT=$REAL_REPO_ROOT
  services_options --name dev-svc
  run_command search_preferences
  preferences=$(grep '^\[' "$RUN_LOG" || true)
  SANDBOX_REPO_ROOT=$STUB_DIR/repo
  check "without it, the sandbox's Elasticsearch, with its client again, which a run with it may have changed" \
    "$RUN_STATUS $(jq -c '[.[] | select(.name | test("^search.elastic.(host|version)$")) | .value] | sort' <<<"$preferences")" \
    '0 ["V6","elasticsearch"]'
  check "which is the client of the Elasticsearch the platform's search starts FROM" \
    "$(sed -n 's/^FROM elasticsearch:\([0-9]*\)\..*/V\1/p' "$REAL_REPO_ROOT/deploy/docker/cp-search-elk/Dockerfile")" \
    "$ELASTICSEARCH_CLIENT_VERSION"
}

test_services_sequences() {
  reset_stubs
  state_set dev-seq run_id_base 123400000
  run_command cmd_services_sequences --name dev-seq
  check "services-sequences moves the run and pool node IDs to the block, and leaves them once there" \
    "$RUN_STATUS $(paste -sd '|' "$RUN_LOG")" \
    "0 SELECT setval('pipeline.s_pipeline_run', 123400000, false) WHERE (SELECT last_value FROM pipeline.s_pipeline_run) < 123400000;|SELECT setval('pipeline.s_free_nodes', 123400000, false) WHERE (SELECT last_value FROM pipeline.s_free_nodes) < 123400000;"
  state_unset dev-seq run_id_base
  run_command cmd_services_sequences --name dev-seq
  check "services-sequences fails without a block" "$RUN_STATUS $(logged 'has no run ID block')" '1 1'
  state_remove dev-seq
}

# The real api_call, with curl replaced by one that records its arguments and answers as the API
# would.
test_api_call() {
  local headers
  reset_stubs
  SERVICES_NAME=dev-call
  state_set dev-call name dev-call
  printf 'header.payload.signature\n' >"$(admin_token_file dev-call)"
  : >"$(api_tls_cert_file dev-call)"
  (
    eval "$(declare -f real_api_call | sed 's/^real_api_call/api_call/')"
    # shellcheck disable=SC2329 # called by api_call
    curl() {
      printf '%s\n' "$*" >>"$STUB_DIR/curl-args"
      [[ " $* " != *' --data-binary @- '* ]] || cat >"$STUB_DIR/curl-input"
      next_answer curl "$(printf '{"status": "OK", "payload": {"id": 7}}\n200')" | tr '|' '\n'
    }
    : >"$STUB_DIR/curl-args"
    check "api_call writes the payload of an answer that is OK" "$(api_call '' GET whoami)" '{"id":7}'
    headers=$(sed -E 's/.*--header @([^ ]+) .*/\1/' "$STUB_DIR/curl-args")
    check "the token goes in a header file for its owner only, never on curl's command line" \
      "$(cat "$headers") $(stat -c %a "$headers") $(grep -c 'header.payload.signature' "$STUB_DIR/curl-args" || true)" \
      'Authorization: Bearer header.payload.signature 600 0'
    check "the call trusts the API's own certificate, at api on the network" \
      "$(grep -c -- "--cacert $(api_tls_cert_file dev-call) " "$STUB_DIR/curl-args") $(grep -c 'https://api:9999/pipeline/restapi/whoami$' "$STUB_DIR/curl-args")" \
      '1 1'
    : >"$STUB_DIR/curl-args"
    api_call '' POST dockerRegistry/register '{"password": "pw-of-the-registry"}' >/dev/null
    check "a body goes to curl on its input, never on its command line" \
      "$(grep -c -- '--data-binary @- ' "$STUB_DIR/curl-args") $(grep -c pw-of-the-registry "$STUB_DIR/curl-args" || true) $(cat "$STUB_DIR/curl-input")" \
      '1 0 {"password": "pw-of-the-registry"}'
    queue curl '{"status": "ERROR", "message": "Preference base.api.host is invalid"}|200'
    run_command api_call '' POST preferences '[]'
    check "an answer that is not OK fails, with the API's message" \
      "$RUN_STATUS $(logged 'POST https://api:9999/pipeline/restapi/preferences: HTTP 200, Preference base.api.host is invalid')" '1 1'
    queue curl '<html>Unauthorized</html>|401'
    run_command api_call '' GET whoami
    check "an HTTP error fails, with the code and the start of the answer" \
      "$RUN_STATUS $(logged 'HTTP 401, <html>Unauthorized</html>')" '1 1'
  )
  state_remove dev-call
}

test_services_wait() {
  reset_stubs
  API_WAIT_SECONDS=60
  queue api.GET.whoami '!Connection refused' '!Connection refused' '{"userName": "PIPE_ADMIN"}'
  run_command cmd_services_wait --name dev-wait
  check "services-wait asks until the API answers, and says as whom" \
    "$RUN_STATUS $(api_called 'GET whoami' | wc -l) $(logged 'The API answers, as PIPE_ADMIN.')" '0 3 1'
  API_WAIT_SECONDS=0
  API_ANSWERS["GET whoami"]='!Connection refused'
  run_command cmd_services_wait --name dev-wait
  check "services-wait fails when the API never answers" \
    "$RUN_STATUS $(logged 'the API did not answer at https://api:9999/pipeline/restapi/')" '1 1'
  API_ANSWERS=()
}

# configure_without_networks_config <args...>: services-configure, with the networks config failing
# to be made.
configure_without_networks_config() {
  # shellcheck disable=SC2329 # called by preferences
  networks_config() {
    printf 'stubbed failure\n' >&2
    return 1
  }
  cmd_services_configure "$@"
}

test_services_configure() {
  local name=dev-conf preferences networks
  reset_stubs
  up_state "$name"
  state_set "$name" subnet_zone eu-west-1a key_pair cp-sandbox-dev-conf registry_path 10.0.0.7:5000 \
    api_url https://10.0.0.7:9999/pipeline/restapi/ distribution_url http://10.0.0.7:8090/ \
    distribution_source https://example.com/cloud-pipeline.1.tgz distribution_pipe_common published \
    run_id_base 123400000
  printf '%s\n' '-----BEGIN CERTIFICATE-----' 'ZmFrZQ==' '-----END CERTIFICATE-----' >"$(registry_cert_file "$name")"
  printf '%s\n' "$FAKE_REGISTRY_PASSWORD" >"$(registry_password_file "$name")"
  SANDBOX_REPO_ROOT=/repo
  CP_SANDBOX_WORKER_INSTANCE_PROFILE=arn:aws:iam::123456789012:instance-profile/worker
  CP_SANDBOX_SECURITY_GROUP_IDS='sg-0a, sg-0b'
  : >"$API_CALLS"
  API_ANSWERS=(["GET cloud/region"]='[]' ["POST cloud/region"]='{"id": 4}'
    ["GET dockerRegistry/loadTree"]='{"registries": []}' ["POST dockerRegistry/register"]='{"id": 5}'
    ["POST toolGroup"]='{"id": 6}' ["POST tool/register"]='{"id": 7}'
    ["GET preferences/cluster.max.size"]='{"name": "cluster.max.size", "value": "2"}')
  run_command cmd_services_configure --name "$name"
  check "services-configure succeeds on a fresh API" "$RUN_STATUS" 0
  check "it creates the region as the default one, with the sandbox's key pair for the nodes" \
    "$(api_called 'POST cloud/region' | cut -d' ' -f3- | jq -c '[.provider, .regionId, .name, .default, .sshKeyName, .mountStorageRule]')" \
    '["AWS","eu-west-1","eu-west-1",true,"cp-sandbox-dev-conf","NONE"]'
  preferences=$(api_called 'POST preferences' | cut -d' ' -f3-)
  check "the allowed instance types go first, as the instance type is checked against them" \
    "$(jq -c '[.[].name]' <<<"$preferences" | paste -sd ' ')" \
    '["cluster.allowed.instance.types","cluster.allowed.instance.types.docker"] ["cluster.networks.config","cluster.instance.type","cluster.max.size","cluster.spot","cluster.keep.alive.policy","cluster.keep.alive.minutes","base.api.host","base.pipe.distributions.url","commit.username","commit.deploy.key","commit.additional.envs.to.clean"]'
  check "the instance type, the cluster's size, on demand, idle nodes kept 5 minutes, and the addresses of the API and the distribution, all visible" \
    "$(sed -n 2p <<<"$preferences" | jq -c '[.[1:8][] | .value] + [all(.[:8][]; .visible)]')" \
    '["t3.medium","2","false","IDLE_MINUTES","5","https://10.0.0.7:9999/pipeline/restapi/","http://10.0.0.7:8090/",true]'
  check "the API logs in to a run's node as the nodes' user, with the key where the API's container keeps it, neither visible, as the installer sets them" \
    "$(sed -n 2p <<<"$preferences" | jq -c '[.[8:10][] | [.value, .visible]]')" \
    '[["ec2-user",false],["/root/.ssh/cp-sandbox-node-key.pem",false]]'
  check "a commit blanks the AWS credentials the API hands the run's container, by the region's ID, besides the API's default" \
    "$(sed -n 2p <<<"$preferences" | jq -c '.[10] | [.value, .visible]')" \
    '["CP_EXEC_TIMEOUT,CP_ACCOUNT_ID_4,CP_ACCOUNT_KEY_4,CP_ACCOUNT_TOKEN_4",true]'
  networks=$(sed -n 2p <<<"$preferences" | jq -r '.[0].value')
  check "the networks config starts nodes in the subnet and security groups, from the host image, with the AL2023 init script and the worker profile" \
    "$(jq -c '.regions[0] | [.name, .default, .networks, .security_group_ids, .amis[0].platform, .amis[0].instance_mask, .amis[0].ami, .amis[0].init_script, .amis[0].additional_spec]' <<<"$networks")" \
    '["eu-west-1",true,{"eu-west-1a":"subnet-0fake"},["sg-0a","sg-0b"],"linux","*","ami-host","/repo/scripts/autoscaling/init_multicloud_v1.15.4_al2023.sh",{"IamInstanceProfile":{"Arn":"arn:aws:iam::123456789012:instance-profile/worker"}}]'
  check "and tags them as the sandbox's workers, without a Name, which the node scripts set to the run ID" \
    "$(jq -c '.tags, .regions[0].tags' <<<"$networks" | sort -u)" \
    "{\"cp-sandbox\":\"dev-conf\",\"cp-sandbox-owner\":\"$ME\",\"cp-sandbox-role\":\"worker\",\"cp-sandbox-expires\":\"2030-01-01T00:00:00Z\"}"
  check "it registers the master's registry, with its certificate and its user's login, without the platform's auth" \
    "$(api_called 'POST dockerRegistry/register' | cut -d' ' -f3- | jq -c '[.path, .caCert, .userName, .password, .pipelineAuth, .securityScanEnabled]')" \
    "[\"10.0.0.7:5000\",\"-----BEGIN CERTIFICATE-----\\nZmFrZQ==\\n-----END CERTIFICATE-----\",\"pipe_admin\",\"$FAKE_REGISTRY_PASSWORD\",false,false]"
  check "and says so, with no password in what it prints" \
    "$(logged '                its login: pipe_admin, ') $(logged '                it notifies https://10.0.0.7:9999/pipeline/restapi/dockerRegistry/notify') $(logged "$FAKE_REGISTRY_PASSWORD")" '1 1 0'
  check "then the tool group in it, and every tool of the sandbox in the group, the built ones and the listed ones alike" \
    "$(api_called 'POST toolGroup' | cut -d' ' -f3- | jq -c '[.name, .registryId]') $(api_called 'POST tool/register' | cut -d' ' -f3- | jq -c '[.image, .toolGroupId, .cpu, .ram]' | paste -sd ' ')" \
    '["library",5] ["library/centos",6,"1","1Gi"] ["library/rockylinux",6,"1","1Gi"]'
  check "and names them with the registry" \
    "$(logged '  registry      10.0.0.7:5000, with library/centos:7 library/rockylinux:8')" 1
  check "the tool it registers names the tags the registry holds of it, the image alone going to the API, as a tool of the platform is a repository" \
    "$(logged 'Registered the tool library/rockylinux; the master'\''s registry holds 8 of it.')" 1

  check "it reads every preference back, and shows them, and the registries" \
    "$(api_called 'GET preferences/' | wc -l) $(logged '  cluster.max.size = 2') $(logged 'Registries, tool groups and tools')" '13 1 1'
  check "it says the runs get the build's pipe-common" "$(logged "  pipe-common   the build's")" 1
  state_set "$name" distribution_pipe_common 'checkout 0123abcd'
  run_command cmd_services_configure --name "$name"
  check "or the checkout's, by its hash" "$(logged "  pipe-common   the checkout's, 0123abcd, in place of the build's")" 1
  state_set "$name" distribution_pipe_common published
  : >"$STUB_DIR/jq-args"
  # shellcheck disable=SC2329 # called by services-configure
  jq() {
    printf '%s\n' "$*" >>"$STUB_DIR/jq-args"
    command jq "$@"
  }
  run_command cmd_services_configure --name "$name"
  unset -f jq
  check "no jq call is given the password on its command line" \
    "$RUN_STATUS $(grep -c "$FAKE_REGISTRY_PASSWORD" "$STUB_DIR/jq-args" || true) $([[ -s $STUB_DIR/jq-args ]] && echo called)" \
    '0 0 called'

  # A tool of the platform is one repository with a version per tag, so two tags of one image are
  # registered once: a second POST of the same image is what the API refuses.
  : >"$API_CALLS"
  CP_SANDBOX_TOOLS_LIST='cloud-pipeline:tools-base-ubuntu-16.04-0.25,cloud-pipeline:tools-base-ubuntu-18.04-0.25'
  run_command cmd_services_configure --name "$name"
  check "two tags of one image register that image once, with both tags named" \
    "$RUN_STATUS $(api_called 'POST tool/register' | cut -d' ' -f3- | jq -r .image | paste -sd ' ') $(logged 'registry holds 16.04 18.04 of it.')" \
    '0 library/centos library/ubuntu 1'

  # On a run that adds a tool, the registry is registered with the API already, so its notification
  # of the push registers the repository and the POST that follows is refused.
  : >"$API_CALLS"
  CP_SANDBOX_TOOLS_LIST=cloud-pipeline:tools-base-rockylinux-8-0.25
  API_ANSWERS+=(["POST tool/register"]='!Tool with image '"'"'library/rockylinux'"'"' already exists in group '"'"'library'"'"'')
  run_command cmd_services_configure --name "$name"
  check "a tool the registry's notification registered first is left as it is, and services-configure carries on" \
    "$RUN_STATUS $(logged 'The tool library/rockylinux is registered already, by the registry'\''s notification of its push.') $(logged '  cluster.max.size = 2')" \
    '0 1 1'
  API_ANSWERS+=(["POST tool/register"]='!Tool image is invalid')
  run_command cmd_services_configure --name "$name"
  check "while any other refusal of a tool fails the command, with the API's message" \
    "$RUN_STATUS $(logged 'POST tool/register: Tool image is invalid')" '1 1'

  : >"$API_CALLS"
  API_ANSWERS=(["GET cloud/region"]='[{"id": 4, "regionId": "eu-west-1"}]'
    ["GET cloud/region/4"]=$(jq -cn --arg cors "$(gui_cors_rules)" '{id: 4, regionId: "eu-west-1", tempCredentialsRole: null, corsRules: $cors}')
    ["GET dockerRegistry/loadTree"]='{"registries": [{"id": 5, "path": "10.0.0.7:5000", "groups": [{"id": 6, "name": "library", "tools": [{"id": 7, "image": "library/centos"}, {"id": 8, "image": "library/rockylinux"}]}]}]}')
  run_command cmd_services_configure --name "$name"
  check "a second services-configure sets the preferences and the registry's login again, and creates nothing" \
    "$RUN_STATUS $(api_called POST | cut -d' ' -f1-2 | sort | uniq -c | awk '{print $1, $3}' | paste -sd ',')" \
    '0 1 dockerRegistry/updateCredentials,2 preferences'
  check "the login goes to the registry registered, with its certificate, as the API's update takes them all" \
    "$(api_called 'POST dockerRegistry/updateCredentials' | cut -d' ' -f3- | jq -c '[.id, .path, .userName, .password, (.caCert | startswith("-----BEGIN")), .pipelineAuth]')" \
    "[5,\"10.0.0.7:5000\",\"pipe_admin\",\"$FAKE_REGISTRY_PASSWORD\",true,false]"
  check "and lists the registry with its tools" \
    "$(logged '  10.0.0.7:5000 (ID 5)') $(logged '    library: library/centos, library/rockylinux')" '1 1'

  API_ANSWERS=(["GET cloud/region"]='[{"id": 4, "regionId": "eu-west-1"}]' ["POST preferences"]='!Preference base.api.host is invalid')
  run_command cmd_services_configure --name "$name"
  check "services-configure fails when the API refuses a preference, with the API's message" \
    "$RUN_STATUS $(logged 'POST preferences: Preference base.api.host is invalid')" '1 1'

  API_ANSWERS=(["GET cloud/region"]='[{"id": 4, "regionId": "eu-west-1"}]')
  : >"$API_CALLS"
  run_command configure_without_networks_config --name "$name"
  check "services-configure fails, and sets no preference, when it cannot make them" \
    "$RUN_STATUS $(api_called 'POST preferences' | wc -l)" '1 0'
  API_ANSWERS=()
  state_remove "$name"
  reset_stubs
}

test_services_configure_with() {
  local name=dev-with lists
  reset_stubs
  up_state "$name"
  state_set "$name" subnet_zone eu-west-1a key_pair cp-sandbox-dev-with registry_path 10.0.0.7:5000 \
    api_url https://10.0.0.7:9999/pipeline/restapi/ distribution_url http://10.0.0.7:8090/ \
    distribution_source https://example.com/cloud-pipeline.1.tgz run_id_base 123400000
  printf '%s\n' '-----BEGIN CERTIFICATE-----' 'ZmFrZQ==' '-----END CERTIFICATE-----' >"$(registry_cert_file "$name")"
  printf '%s\n' "$FAKE_REGISTRY_PASSWORD" >"$(registry_password_file "$name")"
  SANDBOX_REPO_ROOT=$REAL_REPO_ROOT
  API_ANSWERS=(["GET cloud/region"]='[{"id": 4, "regionId": "eu-west-1"}]'
    ["GET dockerRegistry/loadTree"]='{"registries": [{"id": 5, "path": "10.0.0.7:5000", "groups": [{"id": 6, "name": "library", "tools": [{"id": 7, "image": "library/centos"}, {"id": 8, "image": "library/rockylinux"}]}]}]}'
    ["GET preferences/search.elastic.host"]='{"name": "search.elastic.host", "value": "elasticsearch"}')
  : >"$API_CALLS"
  run_command cmd_services_configure --name "$name" --with billing
  check "with the billing service, services-configure succeeds" "$RUN_STATUS" 0
  lists=$(api_called 'POST preferences' | cut -d' ' -f3-)
  check "and sets the installer's search preferences too, last, pointed at the sandbox's Elasticsearch" \
    "$(wc -l <<<"$lists" | tr -d ' ') $(sed -n 3p <<<"$lists" | jq -r '[.[] | select(.name == "search.elastic.host" or .name == "search.elastic.port") | .value] | join(":")')" \
    '3 elasticsearch:9200'
  check "it reads them back too" \
    "$(logged '  search.elastic.host = elasticsearch') $(api_called 'GET preferences/search.elastic.' | wc -l | tr -d ' ')" \
    "1 $(sed -n 3p <<<"$lists" | jq length)"
  check "and names the Elasticsearch and the service's container, settings and log" \
    "$(logged "  elasticsearch http://elasticsearch:9200 on the network, in the container cp-sandbox-$name-elasticsearch") $(logged "  billing       the container cp-sandbox-$name-billing, with $(service_properties_file "$name" billing); log: sandbox.sh services --log billing")" \
    '1 1'

  : >"$API_CALLS"
  run_command cmd_services_configure --name "$name" --with monitoring
  check "the monitoring service alone needs no search preference" \
    "$RUN_STATUS $(api_called 'POST preferences' | wc -l | tr -d ' ') $(logged '  monitoring    the container')" '0 2 1'

  : >"$API_CALLS"
  eval "curl() $(declare -f search_curl | sed 1d)"
  SEARCH_ANSWER='{"version": {"distribution": "opensearch", "number": "7.10.2"}}'
  run_command cmd_services_configure --name "$name" --search-url https://search-x.eu-west-1.es.amazonaws.com
  lists=$(api_called 'POST preferences' | cut -d' ' -f3-)
  check "--search-url alone points the API's search at that server, with its client" \
    "$RUN_STATUS $(wc -l <<<"$lists" | tr -d ' ') $(sed -n 3p <<<"$lists" | jq -r '[.[] | select(.name | test("^search.elastic.(host|port|version)$")) | .value] | join(":")')" \
    '0 3 search-x.eu-west-1.es.amazonaws.com:443:V7'
  check "and names it, and no Elasticsearch of the sandbox's" \
    "$(logged '  search        https://search-x.eu-west-1.es.amazonaws.com:443, with the V7 client, for the API, billing and search') $(logged '  elasticsearch')" \
    '1 0'
  : >"$API_CALLS"
  run_command cmd_services_configure --name "$name" --with monitoring --search-url https://search-x.eu-west-1.es.amazonaws.com
  check "monitoring keeps the sandbox's Elasticsearch beside it" \
    "$RUN_STATUS $(logged '  elasticsearch http://elasticsearch:9200') $(logged '  search        https://search-x')" '0 1 1'
  eval "curl() $(declare -f listing_curl | sed 1d)"
  SEARCH_ANSWER=
  check "the server is recorded" "$(state_get "$name" search_url)" https://search-x.eu-west-1.es.amazonaws.com:443
  : >"$API_CALLS"
  run_command cmd_services_configure --name "$name" --with monitoring
  lists=$(api_called 'POST preferences' | cut -d' ' -f3-)
  check "the run that drops it points the API's search back at the sandbox's Elasticsearch, and forgets the server" \
    "$RUN_STATUS $(wc -l <<<"$lists" | tr -d ' ') $(sed -n 3p <<<"$lists" | jq -r '[.[] | select(.name | test("^search.elastic.(host|port|version)$")) | .value] | join(":")') [$(state_get "$name" search_url)]" \
    '0 3 elasticsearch:9200:V6 []'

  : >"$API_CALLS"
  API_ANSWERS+=(["POST datastorage/save?cloud=false&skipPolicy=true"]='{"id": 9}')
  run_command cmd_services_configure --name "$name" --with async-tasks
  check "async-tasks without a bucket registers the sandbox's own, names it where the archives go, and runs no Elasticsearch" \
    "$RUN_STATUS $(api_called 'POST datastorage/save' | cut -d' ' -f3- | jq -r .path) $(api_called 'POST preferences' | wc -l | tr -d ' ') $(logged "  async-tasks   the container cp-sandbox-$name-async-tasks, from the checkout; log: sandbox.sh services --log async-tasks") $(logged "                archives in s3://cp-sandbox-$name-archives, the storage ID 9") $(logged '  elasticsearch')" \
    "0 cp-sandbox-$name-archives 3 1 1 0"

  : >"$API_CALLS"
  CP_SANDBOX_ASYNC_TASKS_BUCKET=cp-sandbox-archives
  API_ANSWERS+=(["GET datastorage/loadAll"]='[{"id": 3, "type": "NFS", "path": "cp-sandbox-archives"}]'
    ["POST datastorage/save?cloud=false&skipPolicy=true"]='{"id": 9, "path": "cp-sandbox-archives", "mask": 15}'
    ["GET preferences/system.async.tasks.config"]='{"name": "system.async.tasks.config", "visible": true, "value": "{\"maxUserTasks\": 3, \"tasks\": {\"storageDownloadAsArchive\": {\"destinationPrefix\": \"archives/\"}, \"storageUnpackArchive\": {\"maxFilesCount\": 100000}}}"}')
  run_command cmd_services_configure --name "$name" --with async-tasks
  check "with a bucket, it registers the bucket's S3 storage in the sandbox's region, creating nothing in the cloud" \
    "$RUN_STATUS $(api_called 'POST datastorage/save?cloud=false&skipPolicy=true' | cut -d' ' -f3- | jq -c '[.name, .path, .type, .regionId]')" \
    '0 ["cp-sandbox-archives","cp-sandbox-archives","S3",4]'
  check "and names it where the archives go, keeping the rest of the preference as the API has it" \
    "$(api_called 'POST preferences' | sed -n 3p | cut -d' ' -f3- | jq -c '.[0] | [.name, .visible, (.value | fromjson | [.tasks.storageDownloadAsArchive.destinationStorageId, .tasks.storageDownloadAsArchive.destinationPrefix, .maxUserTasks, .tasks.storageUnpackArchive.maxFilesCount])]')" \
    '["system.async.tasks.config",true,[9,"archives/",3,100000]]'
  check "and says so" "$(logged '                archives in s3://cp-sandbox-archives, the storage ID 9')" 1

  : >"$API_CALLS"
  API_ANSWERS+=(["POST datastorage/save?cloud=false&skipPolicy=true"]='{"entity": {"id": 9}}')
  run_command cmd_services_configure --name "$name" --with async-tasks
  check "an answer with no storage ID stops it before the preferences" \
    "$RUN_STATUS $(api_called 'POST preferences' | wc -l | tr -d ' ') $(logged 'its answer holds no storage ID')" '1 0 1'

  : >"$API_CALLS"
  API_ANSWERS+=(["GET datastorage/loadAll"]='[{"id": 3, "type": "NFS", "path": "cp-sandbox-archives"}, {"id": 12, "type": "S3", "path": "cp-sandbox-archives"}]')
  run_command cmd_services_configure --name "$name" --with async-tasks
  check "a storage of the bucket registered already is the one used" \
    "$RUN_STATUS $(api_called 'POST datastorage/save' | wc -l | tr -d ' ') $(api_called 'POST preferences' | sed -n 3p | cut -d' ' -f3- | jq '.[0].value | fromjson | .tasks.storageDownloadAsArchive.destinationStorageId')" \
    '0 0 12'
  CP_SANDBOX_ASYNC_TASKS_BUCKET=
  SANDBOX_REPO_ROOT=$STUB_DIR/repo
  API_ANSWERS=()
  state_remove "$name"
  reset_stubs
}

test_services_api() {
  local run
  reset_stubs
  : >"$API_CALLS"
  run='{"id": 7, "status": "RUNNING", "sshPassword": "pw-of-the-run", "envVars": {"API_TOKEN": "token-of-the-run", "CP_ACCOUNT_KEY_1": "key-of-the-account", "RUN_ID": "7"}, "env": [{"name": "SSH_PASS", "value": "pass-of-the-run"}, {"name": "RUN_ID", "value": "7"}], "instance": {"nodeId": "i-0node", "sshKeyName": "cp-sandbox-dev-api"}}'
  API_ANSWERS=(["GET run/7"]=$run ["POST run"]='{"id": 8, "status": "RUNNING"}')
  run_command cmd_services_api --name dev-api GET /run/7
  check "services-api calls the path under the REST root, as the admin, and writes the payload" \
    "$RUN_STATUS $(api_called 'GET run/7' | wc -l) $(jq -c '[.id, .status, .envVars.RUN_ID, .env[1].value, .instance.nodeId, .instance.sshKeyName]' "$RUN_LOG")" \
    '0 1 [7,"RUNNING","7","7","i-0node","cp-sandbox-dev-api"]'
  check "with the values of the keys that name a secret blanked out, nested ones too, and of the name-value pairs that do" \
    "$(jq -c '[.sshPassword, .envVars.API_TOKEN, .envVars.CP_ACCOUNT_KEY_1, .env[0].value]' "$RUN_LOG") $(grep -c -e -of-the- "$RUN_LOG" || true)" \
    '["<blanked>","<blanked>","<blanked>","<blanked>"] 0'
  run_command cmd_services_api --name dev-api --jq '.envVars.API_TOKEN, .status' GET run/7
  check "--jq filters what it writes, secrets blanked first, strings unquoted" \
    "$RUN_STATUS $(paste -sd ' ' "$RUN_LOG")" '0 <blanked> RUNNING'
  export CP_SANDBOX_TEST_SECRET=secret-in-the-environment
  # shellcheck disable=SC2016 # $ENV is jq's
  run_command cmd_services_api --name dev-api --jq '[$ENV | keys[]] | join(",")' GET run/7
  unset CP_SANDBOX_TEST_SECRET
  check "the filter runs with an empty environment, which holds no credential" "$RUN_STATUS $(cat "$RUN_LOG")" '0 PATH'
  run_command cmd_services_api --name dev-api --jq .id POST run '{"dockerImage": "10.0.0.7:5000/library/centos:7"}'
  check "it sends the body given" \
    "$RUN_STATUS $(api_called 'POST run ' | cut -d' ' -f3- | jq -c .) $(cat "$RUN_LOG")" \
    '0 {"dockerImage":"10.0.0.7:5000/library/centos:7"} 8'
  : >"$API_CALLS"
  run_command cmd_services_api --name dev-api POST run '{"dockerImage":'
  check "a body that is not JSON is refused, before any call" \
    "$RUN_STATUS $(logged 'the body is not JSON') $(wc -l <"$API_CALLS")" '1 1 0'
  run_command cmd_services_api --name dev-api PATCH run/7
  check "so is a method the REST API does not take" "$RUN_STATUS $(logged 'not PATCH')" '1 1'
  run_command cmd_services_api --name dev-api GET
  check "and a call without a path" "$RUN_STATUS $(logged 'usage: sandbox.sh api')" '1 1'
  API_ANSWERS=(["GET run/9"]='!Run 9 not found')
  run_command cmd_services_api --name dev-api GET run/9
  check "an answer that is not OK fails, with the API's message" "$RUN_STATUS $(logged 'Run 9 not found')" '1 1'
  API_ANSWERS=()
  reset_stubs
}

# The names a commit blanks are the API's own, read from the checkout: the variables it hands a run's
# container the AWS credentials in, and the default of the preference.
test_commit_envs_are_the_apis() {
  local java=$REAL_REPO_ROOT/api/src/main/java/com/epam/pipeline/manager
  check "the credential variables a commit blanks are those SystemParams names" \
    "$(sed -n -E 's/.* CLOUD_ACCOUNT(_KEY|_TOKEN)?_PREFIX = "([^"]+)";.*/\2/p' "$java/execution/SystemParams.java" | paste -sd ' ')" \
    "${COMMIT_CREDENTIAL_ENV_PREFIXES[*]}"
  check "and the rest is the API's default for commit.additional.envs.to.clean" \
    "$(sed -n -E 's/.*"commit\.additional\.envs\.to\.clean", "([^"]*)".*/\1/p' "$java/preference/SystemPreferences.java")" \
    "$COMMIT_ENVS_TO_CLEAN_DEFAULT"
}

test_down_deletes_the_key_pair() {
  reset_stubs
  DESCRIBED=$(described "$(instance i-master dev-key master running 2030-01-01T00:00:00Z)")
  state_set dev-key instance_id i-master
  STUB_OUTPUT["ec2 describe-key-pairs"]=$(jq -cn --arg me "$ME" '[
    {id: "key-0mine", name: "cp-sandbox-dev-key", tags: [{Key: "cp-sandbox", Value: "dev-key"}, {Key: "cp-sandbox-owner", Value: $me}]},
    {id: "key-0other", name: "other", tags: [{Key: "cp-sandbox", Value: "dev-key"}, {Key: "cp-sandbox-owner", Value: "someone@example.com"}]}]')
  run_command cmd_down --name dev-key
  check "down lists the sandbox's key pair to delete, and leaves another owner's" \
    "$(logged '  delete    key pair cp-sandbox-dev-key (key-0mine)') $(logged '  leave     key-0other, tagged cp-sandbox-owner=someone@example.com') $(called 'ec2 delete-key-pair')" \
    '1 1 '
  check "down looks the key pairs up by the sandbox's tag" \
    "$(called 'ec2 describe-key-pairs' | grep -c -- '--filters Name=tag:cp-sandbox,Values=dev-key' || true)" 1
  run_command cmd_down --name dev-key --yes
  check "down --yes deletes the sandbox's key pair, once the instances are gone, and not the other" \
    "$RUN_STATUS $(grep -n -e 'ec2 wait instance-terminated' -e 'ec2 delete-key-pair' "$CALLS" | cut -d: -f2- | cut -d' ' -f1-4 | paste -sd '|')" \
    '0 ec2 wait instance-terminated --instance-ids|ec2 delete-key-pair --key-pair-id key-0mine'

  DESCRIBED='{"Reservations": []}'
  run_command cmd_down --name dev-key
  check "down with only a key pair left lists it, and does not say there is nothing" \
    "$(logged '  delete    key pair cp-sandbox-dev-key') $(logged 'nothing:')" '1 0'
  reset_stubs
}

test_region_storage_access() {
  local role=arn:aws:iam::123456789012:role/cp-storage
  reset_stubs
  : >"$API_CALLS"
  state_set dev-reg name dev-reg storage_role "$role"
  API_ANSWERS=(["GET cloud/region/4"]='{"id": 4, "regionId": "eu-west-1", "provider": "AWS", "sshKeyName": "cp-sandbox-dev-reg", "tempCredentialsRole": null, "corsRules": null}')
  run_command ensure_region_storage_access dev-reg 4
  check "the region gets the storage role and the GUI's CORS rules, and keeps the rest as the API has it" \
    "$RUN_STATUS $(api_called 'PUT cloud/region/4' | cut -d' ' -f3- | jq -c '[.tempCredentialsRole, .sshKeyName, .provider, (.corsRules | fromjson | .[0].AllowedOrigins)]')" \
    "0 [\"$role\",\"cp-sandbox-dev-reg\",\"AWS\",[\"https://localhost:9999\",\"http://localhost:3100\"]]"
  API_ANSWERS["GET cloud/region/4"]=$(api_called 'PUT cloud/region/4' | cut -d' ' -f3-)
  : >"$API_CALLS"
  run_command ensure_region_storage_access dev-reg 4
  check "a region that has them already is left as it is" "$RUN_STATUS $(api_called PUT | wc -l | tr -d ' ')" '0 0'
  API_ANSWERS=()
  state_remove dev-reg
  reset_stubs
}

test_down_deletes_the_archive_bucket() {
  local mine
  reset_stubs
  state_set dev-rb name dev-rb region eu-west-1
  mine=$(jq -cn --arg me "$ME" '[{Key: "cp-sandbox", Value: "dev-rb"}, {Key: "cp-sandbox-owner", Value: $me}]')
  STUB_OUTPUT["s3api get-bucket-tagging"]=$mine
  run_command cmd_down --name dev-rb
  check "down lists the sandbox's archive bucket to delete, and deletes nothing" \
    "$(logged '  delete    bucket cp-sandbox-dev-rb-archives, and everything in it') $(grep -c 's3 rb' "$CALLS" || true)" \
    '1 0'
  run_command cmd_down --name dev-rb --yes
  check "down --yes deletes the bucket with what is in it" \
    "$RUN_STATUS $(called 's3 rb')" '0 s3 rb s3://cp-sandbox-dev-rb-archives --force'

  : >"$CALLS"
  state_set dev-rb name dev-rb region eu-west-1
  STUB_OUTPUT["s3api get-bucket-tagging"]='[{"Key": "cp-sandbox", "Value": "dev-rb"}, {"Key": "cp-sandbox-owner", "Value": "someone@example.com"}]'
  run_command cmd_down --name dev-rb --yes
  check "another owner's bucket stays" \
    "$RUN_STATUS $(logged '  leave     cp-sandbox-dev-rb-archives, tagged cp-sandbox-owner=someone@example.com') $(grep -c 's3 rb' "$CALLS" || true)" \
    '0 1 0'
  reset_stubs
}

test_render_properties
test_cidrs_overlap
test_newest_distribution
test_key_pair
test_storage_role
test_archive_bucket
test_services_prepare
test_sp_endpoint
test_sandbox_idp
test_services_master
test_services_tools_list
test_pipe_common_from_checkout
test_optional_services
test_service_settings
test_async_tasks_bucket
test_billing_schedule
test_search_preferences
test_search_url
test_search_url_settings
test_search_url_preferences
test_services_sequences
test_api_call
test_services_wait
test_services_configure
test_services_configure_with
test_region_storage_access
test_services_api
test_commit_envs_are_the_apis
test_down_deletes_the_key_pair
test_down_deletes_the_archive_bucket
finish
