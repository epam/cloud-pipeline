# shellcheck shell=bash
# services: the platform's API on the developer's workstation, against the sandbox. sandbox.sh
# runs the Docker side on the host (lib/services.sh); these are its steps in the tools image:
#   services-prepare    what the API needs of AWS and of the local state: the VPC's address ranges,
#                       an EC2 key pair for the nodes, the API's TLS and JWT keys, and its
#                       settings, api.properties and api.env
#   services-master     once the host has minted the tokens: the registry with its tools, its login
#                       and its notifications to the API, and the distribution files, on the master
#                       (host/install-services.sh); the registry's certificate and password
#   services-sequences  the SQL that moves the run and pool node IDs to the sandbox's own block
#   services-wait       waits for the API to answer, on the sandbox's Docker network
#   services-configure  the cloud region, the preferences, the registry, with its login, and its
#                       tools, through the API's REST API, and what the API reads back of them
# With --with, services-prepare also writes the settings of the optional services, and
# services-configure points the API's search at their Elasticsearch. With --search-url, both ask
# that search server for its version first, services-prepare writes the user and password the
# config gives for it, and the API, billing and search use it in place of the Elasticsearch. With
# --pipe-common-from-checkout, services-master has the master serve the runs the checkout's
# pipe-common.
#
# Nothing in api.properties, api.env, the services' settings or state.json is secret: the API's
# container reads the keys and the join token from their own files (docker/api-entrypoint.sh), and
# the services read the admin's token from its file (docker/service-entrypoint.sh); both read the
# search server's user and password from theirs.

SERVICES_API_HOST=api
SERVICES_API_PORT=$TUNNEL_API_PORT
# As install-services.sh sets them on the master.
REGISTRY_PORT=5000
REGISTRY_CERT_REMOTE=/etc/cp-sandbox/registry/registry.crt
REGISTRY_TOKEN_REMOTE=/etc/cp-sandbox/registry/notify-token.secret
REGISTRY_PASSWORD_REMOTE=/etc/cp-sandbox/registry/password.secret
REGISTRY_USER=pipe_admin
DRY_RUN_REGISTRY_PASSWORD=0000000000000000000000000000000000000000
# Where the API takes the registry's notifications, under its REST root.
REGISTRY_NOTIFY_PATH=dockerRegistry/notify
TOOL_GROUP=library
# The Dockerfiles the master builds its tools from, under the scripts directory: every
# <image>-<tag>.Dockerfile there becomes the tool <image>:<tag>. The tools CP_SANDBOX_TOOLS_LIST
# names come from the platform's published images instead, and need no file here.
TOOLS_DOCKERS_DIR=host/dockers
# As install-services.sh derives the tools, which this command registers with the API.
TOOLS_TAG_PREFIX='tools-base-'
DISTRIBUTION_PORT=8090
# Where the platform's CI publishes its builds; the newest one under the prefix is taken, unless
# CP_SANDBOX_DISTRIBUTION_URL names another.
DISTRIBUTION_BUCKET_URL=https://cloud-pipeline-oss-builds.s3.amazonaws.com
DISTRIBUTION_PREFIX=builds/develop/
DRY_RUN_DISTRIBUTION_URL=$DISTRIBUTION_BUCKET_URL/${DISTRIBUTION_PREFIX}cloud-pipeline.0.0.0.0.dryrun.tgz
SERVICES_INSTALL_TIMEOUT_SECONDS=2700
API_WAIT_SECONDS=900
API_POLL_SECONDS=10
DEV_PROFILE=api/profiles/dev/application.properties
NODE_SCRIPTS_DIR=scripts/autoscaling/aws
NODE_INIT_SCRIPT=scripts/autoscaling/init_multicloud_v1.15.4_al2023.sh
# Where the API serves the scripts it runs on a run's node over SSH, for its commit, pause and the
# other operations there: the jar holds scripts/commit-run-scripts/ there.
COMMIT_SCRIPTS_PATH=commit-run-scripts
# Where the API's container keeps the sandbox's SSH key, which the API logs in to the nodes with,
# as SSH_USER (docker/api-entrypoint.sh copies it there).
NODE_SSH_KEY_IN_API=/root/.ssh/cp-sandbox-node-key.pem
# What a commit blanks in the image's environment beyond its own list: the API's default for
# commit.additional.envs.to.clean, and, by the region's ID, the AWS credentials the API hands every
# run's container (SystemParams.CLOUD_ACCOUNT_*_PREFIX), which would go to the master's registry
# with the image.
COMMIT_ENVS_TO_CLEAN_DEFAULT=CP_EXEC_TIMEOUT
COMMIT_CREDENTIAL_ENV_PREFIXES=(CP_ACCOUNT_ID_ CP_ACCOUNT_KEY_ CP_ACCOUNT_TOKEN_)
PIPE_COMMON_DIR=workflows/pipe-common
# What launch.sh downloads pipe-common as, and what services --pipe-common-from-checkout packs.
PIPE_COMMON_ARCHIVE=pipe-common.tar.gz
DB_URL=jdbc:postgresql://db:5432/pipeline
TLS_DAYS=3650
JWT_KEY_BITS=2048
ADMIN_USER=pipe_admin
CLUSTER_MAX_SIZE=2
# A node the platform started goes once it has been idle this long. The platform's own policy,
# MINUTES_TILL_HOUR, would keep it up to the end of its first hour.
CLUSTER_KEEP_ALIVE_POLICY=IDLE_MINUTES
CLUSTER_KEEP_ALIVE_MINUTES=5
# Run IDs name the nodes' instances (tag:Name), and the platform's node scripts find an instance by
# that name alone, across the region: each sandbox takes a block of IDs of its own, at random, well
# above where a real deployment's IDs are.
RUN_ID_FLOOR=100000000
RUN_ID_BLOCK=100000
RUN_ID_BLOCKS=20000
RUN_ID_SEQUENCES=(pipeline.s_pipeline_run pipeline.s_free_nodes)
# Only a Windows node reads this token, and a sandbox launches Linux nodes alone, so nothing reads
# the value. The placeholder says so, in place of a real token.
KUBE_NODE_TOKEN_PLACEHOLDER=not-used-by-linux-nodes
# Of what the API's REST API answers, the keys whose string values sandbox.sh api blanks out, and
# the names of the {name, value} pairs whose values it blanks out: sshPassword, SSH_PASS,
# API_TOKEN, CP_ACCOUNT_KEY_1, CP_ACCOUNT_ID_1 and the like, matched whatever their case.
SECRET_KEY_PATTERN='pass|secret|token|credential|private|(^|_)(key|account_id)(_|$)'
# The platform's installer, whose api_register_search sets the API's search preferences.
INSTALLER_UTILS=deploy/contents/install/app/configure-utils.sh
INSTALLER_SEARCH_FUNCTION=api_register_search
# Where the monitoring service keeps the time it last checked the platform usage credits: its
# working directory in its container. Its own settings name /opt/monitoring, which is not there.
MONITORING_CREDITS_FILE=lastPlatformUsageCreditsMonitorTime.txt
# An optional service's settings, in its module.
SERVICE_SETTINGS=src/main/resources/application.properties
# The billing service's settings in the platform's image, whose sync.billing.schedule runs it once
# a day. The module's own schedule, every few minutes, never bills the last day of a run: a sync
# bills the days that have ended, of the runs active since the sync before it.
BILLING_DEPLOY_SETTINGS=deploy/docker/cp-billing-srv/config/application.properties
# The bucket services --with async-tasks makes for the archives when CP_SANDBOX_ASYNC_TASKS_BUCKET
# names none, cp-sandbox-<name>-archives, which down deletes with what is in it.
ARCHIVE_BUCKET_SUFFIX=archives
# The origins the GUI is served from, which a browser uploads to a bucket from: the API's own, as
# services --idp publishes it, and sandbox.sh ui's, on whichever port ui finds free.
GUI_ORIGINS='["https://localhost:*", "http://localhost:*"]'

# services_options --name <name> [--docker-subnets <subnets>] [--with <services>]
# [--search-url <url>] [--idp] [--pipe-common-from-checkout]: sets SERVICES_NAME,
# SERVICES_DOCKER_SUBNETS, SERVICES_WITH, the optional services as words, SERVICES_SEARCH_URL and
# the SEARCH_* address search_address sets, SERVICES_IDP, 1 when the sandbox runs its own identity
# provider, and SERVICES_PIPE_COMMON, 1 when the runs get the checkout's pipe-common.
services_options() {
  SERVICES_NAME=''
  SERVICES_DOCKER_SUBNETS=''
  SERVICES_WITH=''
  SERVICES_SEARCH_URL=''
  SERVICES_IDP=0
  SERVICES_PIPE_COMMON=0
  while (($#)); do
    case $1 in
      --name) SERVICES_NAME=$(option_value "$1" "${2-}"); shift 2 ;;
      --docker-subnets) SERVICES_DOCKER_SUBNETS=${2-}; shift 2 ;;
      --with) SERVICES_WITH=$(optional_services "$(option_value "$1" "${2-}")"); shift 2 ;;
      --search-url) SERVICES_SEARCH_URL=$(option_value "$1" "${2-}"); shift 2 ;;
      --idp) SERVICES_IDP=1; shift ;;
      --pipe-common-from-checkout) SERVICES_PIPE_COMMON=1; shift ;;
      *) die "unknown option $1" ;;
    esac
  done
  [[ -n $SERVICES_NAME ]] || die "--name <name> is required"
  validate_name "$SERVICES_NAME"
  search_address
}

# search_address: sets SEARCH_SCHEME, SEARCH_HOST and SEARCH_PORT, where the API, billing and search
# reach the platform's search: the server SERVICES_SEARCH_URL names, http(s)://<host>[:<port>], its
# port by its scheme where it names none, or else the sandbox's own Elasticsearch. Writes
# SERVICES_SEARCH_URL again with the port.
search_address() {
  SEARCH_SCHEME=http SEARCH_HOST=$ELASTICSEARCH_HOST SEARCH_PORT=$ELASTICSEARCH_PORT
  # What search_version answers, where the steps that need it ask.
  SEARCH_VERSION=''
  [[ -n $SERVICES_SEARCH_URL ]] || return 0
  [[ $SERVICES_SEARCH_URL =~ ^(https?)://([A-Za-z0-9.-]+)(:([0-9]+))?/?$ ]] ||
    die "--search-url $SERVICES_SEARCH_URL is not http://<host>[:<port>] or https://<host>[:<port>]"
  SEARCH_SCHEME=${BASH_REMATCH[1]} SEARCH_HOST=${BASH_REMATCH[2]} SEARCH_PORT=${BASH_REMATCH[4]}
  if [[ -z $SEARCH_PORT ]]; then
    SEARCH_PORT=80
    [[ $SEARCH_SCHEME == http ]] || SEARCH_PORT=443
  fi
  SERVICES_SEARCH_URL=$SEARCH_SCHEME://$SEARCH_HOST:$SEARCH_PORT
}

# search_version: V6 or V7, the client the platform's services and the API speak to the search
# server SERVICES_SEARCH_URL names with, as its answer at / says: V7 for OpenSearch and for
# Elasticsearch 7, V6 for Elasticsearch 6. Fails, and says what to check, when the server does
# not answer, or refuses CP_SANDBOX_SEARCH_AUTH.
search_version() {
  local answer distribution number
  # Without a password, curl would ask for one on the terminal.
  [[ -z $CP_SANDBOX_SEARCH_AUTH || $CP_SANDBOX_SEARCH_AUTH == *:* ]] ||
    die "CP_SANDBOX_SEARCH_AUTH is not user:password"
  if dry_run; then
    dry_run_note "ask $SERVICES_SEARCH_URL/ for its version, with CP_SANDBOX_SEARCH_AUTH"
    printf '<V6 or V7, as it answers>\n'
    return 0
  fi
  answer=$(search_answer) || die "the search server at $SERVICES_SEARCH_URL does not answer, or \
refuses CP_SANDBOX_SEARCH_AUTH: check the address, the user and the password, and that the \
server's access policy lets this workstation in"
  distribution=$(jq -r '.version.distribution // "elasticsearch"' <<<"$answer" 2>/dev/null || true)
  number=$(jq -r '.version.number // ""' <<<"$answer" 2>/dev/null || true)
  case $distribution:$number in
    opensearch:* | elasticsearch:7.*) printf 'V7\n' ;;
    elasticsearch:6.*) printf 'V6\n' ;;
    *) die "the search server at $SERVICES_SEARCH_URL is ${distribution:-unknown} ${number:-of no \
version}, which the platform's services do not speak: Elasticsearch 6 or 7, or OpenSearch" ;;
  esac
}

# search_answer: what the search server answers at /, with CP_SANDBOX_SEARCH_AUTH as its basic
# auth, which curl reads from a config on its stdin rather than its command line.
search_answer() {
  local auth=${CP_SANDBOX_SEARCH_AUTH//\\/\\\\}
  auth=${auth//\"/\\\"}
  if [[ -n $auth ]]; then
    printf 'user = "%s"\n' "$auth"
  fi | curl --silent --show-error --fail --max-time 30 --config - "$SERVICES_SEARCH_URL/"
}

# write_search_auth <name>: the search server's user:password, CP_SANDBOX_SEARCH_AUTH, in the
# sandbox's local state, for its owner only, where the API's and the services' containers export
# it as ELASTICSEARCH_CLIENT_AUTH, elasticsearch.client.auth to Spring; removed where
# --search-url names no server, or the config names no auth.
write_search_auth() {
  local file
  file=$(search_auth_file "$1")
  if [[ -z $SERVICES_SEARCH_URL || -z $CP_SANDBOX_SEARCH_AUTH ]]; then
    if [[ -e $file ]]; then
      if dry_run; then
        dry_run_note "remove $file"
      else
        rm -f "$file"
      fi
    fi
    return 0
  fi
  if dry_run; then
    dry_run_note "write $file: CP_SANDBOX_SEARCH_AUTH"
    return 0
  fi
  (umask 077 && printf '%s' "$CP_SANDBOX_SEARCH_AUTH" >"$file")
}

# with_service <service>...: one of the services is among the optional ones asked for.
with_service() {
  local service
  for service in "$@"; do
    [[ " $SERVICES_WITH " != *" $service "* ]] || return 0
  done
  return 1
}

# The sandbox's files the services read, beyond what up and connect leave.
api_tls_key_file() { printf '%s/api-tls-key.pem\n' "$(state_dir "$1")"; }
api_tls_cert_file() { printf '%s/api-tls.crt\n' "$(state_dir "$1")"; }
jwt_private_key_file() { printf '%s/jwt-private-key.pem\n' "$(state_dir "$1")"; }
jwt_public_key_file() { printf '%s/jwt-public-key.pem\n' "$(state_dir "$1")"; }
admin_token_file() { printf '%s/admin-token.secret\n' "$(state_dir "$1")"; }
registry_cert_file() { printf '%s/registry-ca.crt\n' "$(state_dir "$1")"; }
registry_password_file() { printf '%s/registry-password.secret\n' "$(state_dir "$1")"; }
# The token the registry notifies the API with, which the host mints (lib/services.sh).
registry_token_file() { printf '%s/registry-token.secret\n' "$(state_dir "$1")"; }
api_properties_file() { printf '%s/api.properties\n' "$(state_dir "$1")"; }
api_env_file() { printf '%s/api.env\n' "$(state_dir "$1")"; }
# The key pair the API signs its SAML authentication requests with, where the sandbox runs its own
# identity provider, which has the certificate of it.
api_sso_key_file() { printf '%s/%s\n' "$(state_dir "$1")" "$API_SSO_KEY_NAME"; }
api_sso_cert_file() { printf '%s/%s\n' "$(state_dir "$1")" "$API_SSO_CERT_NAME"; }
# service_properties_file <name> <service>: the settings of an optional service.
service_properties_file() { printf '%s/%s.properties\n' "$(state_dir "$1")" "$2"; }
# The user:password of the search server services --search-url names, as the containers' entrypoints
# read it.
search_auth_file() { printf '%s/%s\n' "$(state_dir "$1")" "$SEARCH_AUTH_NAME"; }

# services_master <name>: the sandbox's master and what up and connect recorded of it, or an error
# saying what is missing. Sets MASTER_ID and MASTER_IP, as connect_master does.
services_master() {
  local name=$1 file
  connect_master "$name"
  file=$(join_token_file "$name")
  [[ -f $file ]] || die "sandbox $name has no $(basename "$file") in its local state: run up"
  [[ -n $(state_get "$name" kube_ca_cert_hash) && -n $(state_get "$name" ami) ]] ||
    die "the local state of sandbox $name has no CA cert hash or host image: run up"
  # connect records the SOCKS proxy once it has checked it; a tunnel opened before connect had
  # one runs without it.
  if [[ -z $(state_get "$name" tunnel_socks) ]]; then
    dry_run || die "the tunnel of sandbox $name has no SOCKS proxy, which the API reaches the VPC \
through: run sandbox.sh connect --stop, then sandbox.sh connect"
    dry_run_note "the tunnel of sandbox $name has no SOCKS proxy recorded; without --dry-run, services stops here"
  fi
}

# recorded <name> <key>: a value services-prepare recorded in the sandbox's state.json. Under
# --dry-run, which records nothing, <key> stands for one that is not there.
recorded() {
  local value
  value=$(state_get "$1" "$2")
  if [[ -z $value ]] && dry_run; then
    value="<$2>"
  fi
  printf '%s\n' "$value"
}

# services_api_url <address>: the API's REST root at an address, as the platform's settings take it.
services_api_url() {
  printf 'https://%s:%s/pipeline/restapi/\n' "$1" "$SERVICES_API_PORT"
}

# vpc_cidrs: the configured VPC's IPv4 address ranges, separated by spaces.
vpc_cidrs() {
  # shellcheck disable=SC2016 # the backquotes are JMESPath's
  aws_call 10.0.0.0/16 ec2 describe-vpcs --vpc-ids "$CP_SANDBOX_VPC_ID" \
    --query 'Vpcs[0].CidrBlockAssociationSet[?CidrBlockState.State==`associated`].CidrBlock' \
    --output text | tr -s '\t\n' '  ' | sed 's/ $//'
}

subnet_zone() {
  aws_call "${SANDBOX_REGION}a" ec2 describe-subnets --subnet-ids "$CP_SANDBOX_SUBNET_ID" \
    --query 'Subnets[0].AvailabilityZone' --output text
}

# ipv4_number <a.b.c.d>
ipv4_number() {
  local a b c d
  IFS=. read -r a b c d <<<"$1"
  printf '%s\n' $(((a << 24) + (b << 16) + (c << 8) + d))
}

# cidrs_overlap <cidr> <cidr>: the two IPv4 ranges share an address.
cidrs_overlap() {
  local first=${1%/*} first_bits=${1#*/} second=${2%/*} second_bits=${2#*/} start1 end1 start2 end2
  start1=$(ipv4_number "$first")
  start2=$(ipv4_number "$second")
  start1=$((start1 & ~((1 << (32 - first_bits)) - 1) & 0xffffffff))
  start2=$((start2 & ~((1 << (32 - second_bits)) - 1) & 0xffffffff))
  end1=$((start1 + (1 << (32 - first_bits)) - 1))
  end2=$((start2 + (1 << (32 - second_bits)) - 1))
  ((start1 <= end2 && start2 <= end1))
}

# check_docker_subnets <vpc-cidrs> <docker-subnets>: the API's container routes the VPC through the
# tunnel, so the sandbox's Docker network must not take any of its addresses.
check_docker_subnets() {
  local vpc subnet
  for vpc in $1; do
    for subnet in $2; do
      [[ $subnet == *.*.*.*/* ]] || continue
      if cidrs_overlap "$vpc" "$subnet"; then
        die "the sandbox's Docker network has the addresses $subnet, which overlap the VPC's $vpc: \
the API's container could not reach the VPC. Remove the network (sandbox.sh connect --stop, then \
docker network rm $(sandbox_network "$SERVICES_NAME")), and create it with another subnet: \
docker network create --label $TAG_SANDBOX=$SERVICES_NAME --subnet <a range outside $vpc> \
$(sandbox_network "$SERVICES_NAME"); then run connect again"
      fi
    done
  done
}

# ensure_key_pair <name>: the EC2 key pair the platform launches the sandbox's nodes with, which
# holds the sandbox's SSH key: imported once, tagged as the sandbox's, and removed by down.
ensure_key_pair() {
  local name=$1 key pairs tags
  key=cp-sandbox-$name
  pairs=$(aws_call '[]' ec2 describe-key-pairs --filters "Name=key-name,Values=$key" \
    --query 'KeyPairs[].Tags' --output json)
  case $(jq length <<<"$pairs") in
    0)
      tags=$(sandbox_tags "$name" worker "$(state_get "$name" expires)")
      aws_call key-0dryrun ec2 import-key-pair --key-name "$key" \
        --public-key-material "fileb://$(ssh_key_file "$name").pub" \
        --tag-specifications "$(jq -cn --argjson tags "$tags" '[{ResourceType: "key-pair", Tags: $tags}]')" \
        --query KeyPairId --output text >/dev/null
      log "Imported the sandbox's SSH key as the EC2 key pair $key, for the platform's nodes."
      ;;
    *)
      jq -e --arg tag_sandbox "$TAG_SANDBOX" --arg tag_owner "$TAG_OWNER" --arg name "$name" \
        --arg owner "$CP_SANDBOX_OWNER" \
        '.[0] // [] | from_entries | .[$tag_sandbox] == $name and .[$tag_owner] == $owner' \
        <<<"$pairs" >/dev/null ||
        die "the EC2 key pair $key is there, but not tagged $TAG_SANDBOX=$name and \
$TAG_OWNER=$CP_SANDBOX_OWNER: pick another sandbox name"
      ;;
  esac
  state_set "$name" key_pair "$key"
}

own_archive_bucket() { printf 'cp-sandbox-%s-%s\n' "$1" "$ARCHIVE_BUCKET_SUFFIX"; }

# archive_bucket <name>: where the download tasks put their archives: CP_SANDBOX_ASYNC_TASKS_BUCKET,
# or the sandbox's own bucket.
archive_bucket() {
  if [[ -n $CP_SANDBOX_ASYNC_TASKS_BUCKET ]]; then
    printf '%s\n' "$CP_SANDBOX_ASYNC_TASKS_BUCKET"
  else
    own_archive_bucket "$1"
  fi
}

# gui_cors_rules: the CORS rules a bucket needs for the GUI to upload to it, as the platform's
# installer sets them (deploy/contents/install/cloud-configs/aws/other/storage.cors.policy.json),
# for the GUI's origins alone.
gui_cors_rules() {
  jq -cn --argjson origins "$GUI_ORIGINS" '[{AllowedOrigins: $origins,
    AllowedMethods: ["HEAD", "GET", "DELETE", "PUT", "POST"], AllowedHeaders: ["*"],
    ExposeHeaders: ["ETag", "x-amz-meta-custom-header"]}]'
}

# tagged_for <name>: whether the tags it reads, [{Key, Value}], are the sandbox's and its owner's.
tagged_for() {
  jq -e --arg tag_sandbox "$TAG_SANDBOX" --arg tag_owner "$TAG_OWNER" --arg name "$1" \
    --arg owner "$CP_SANDBOX_OWNER" \
    '(. // []) | from_entries | .[$tag_sandbox] == $name and .[$tag_owner] == $owner' >/dev/null
}

# ensure_storage_role <name>: records CP_SANDBOX_STORAGE_ROLE, a role name taken as one of the
# config's account, as the ARN the region's tempCredentialsRole is set to: the API mints the GUI's
# credentials for a storage with it, and storage-async-task-service assumes it, both with the
# config's credentials. Warns where there is none, or where those credentials cannot assume it.
ensure_storage_role() {
  local name=$1 role=$CP_SANDBOX_STORAGE_ROLE caller partition account
  if [[ -z $role ]]; then
    log "warning: CP_SANDBOX_STORAGE_ROLE names no role: the GUI cannot upload to a storage or \
download from one."
  else
    if [[ $role != arn:* ]]; then
      caller=$(aws_call arn:aws:iam::000000000000:user/dry-run sts get-caller-identity --query Arn \
        --output text)
      IFS=: read -r _ partition _ _ account _ <<<"$caller"
      role="arn:$partition:iam::$account:role/$role"
    fi
    # The answer holds the session's credentials: only its ARN is asked for, and thrown away.
    aws_call '' sts assume-role --role-arn "$role" --role-session-name "cp-sandbox-$name-check" \
      --duration-seconds 900 --query AssumedRoleUser.Arn --output text >/dev/null ||
      log "warning: the config's credentials cannot assume $role, CP_SANDBOX_STORAGE_ROLE: its \
trust must name their principal, or the GUI cannot upload to a storage or download from one."
  fi
  state_set "$name" storage_role "$role"
}

# ensure_archive_bucket <name>: the sandbox's own bucket for the archives, created once, in its
# region, tagged for it, with the CORS rules the GUI uploads by. Refuses a bucket of that name
# that is not tagged for the sandbox.
ensure_archive_bucket() {
  local name=$1 bucket owned tags
  local -a location=()
  bucket=$(archive_bucket "$name")
  owned=$(aws_call 0 s3api list-buckets --query "length(Buckets[?Name=='$bucket'])" --output text)
  if [[ ${owned:-0} != 0 ]]; then
    tags=$(aws_call '[]' s3api get-bucket-tagging --bucket "$bucket" --query TagSet --output json 2>/dev/null) ||
      tags='[]'
    tagged_for "$name" <<<"$tags" || die "the bucket $bucket is there, but not tagged \
$TAG_SANDBOX=$name and $TAG_OWNER=$CP_SANDBOX_OWNER: name one in CP_SANDBOX_ASYNC_TASKS_BUCKET"
    return 0
  fi
  [[ $SANDBOX_REGION == us-east-1 ]] ||
    location=(--create-bucket-configuration "LocationConstraint=$SANDBOX_REGION")
  aws_call '' s3api create-bucket --bucket "$bucket" ${location[@]+"${location[@]}"} >/dev/null
  if ! aws_call '' s3api put-bucket-tagging --bucket "$bucket" --tagging "$(jq -cn \
    --argjson tags "$(sandbox_tags "$name" "$ARCHIVE_BUCKET_SUFFIX" "$(state_get "$name" expires)")" \
    '{TagSet: $tags}')"; then
    # Untagged, the bucket would stop every later run, and down would leave it.
    aws_call '' s3api delete-bucket --bucket "$bucket" ||
      log "warning: could not delete the untagged bucket $bucket again: delete it by hand"
    die "could not tag the bucket $bucket for the sandbox"
  fi
  aws_call '' s3api put-bucket-cors --bucket "$bucket" \
    --cors-configuration "$(jq -cn --argjson rules "$(gui_cors_rules)" '{CORSRules: $rules}')"
  log "Created the bucket $bucket, for the archives of the download tasks."
}

# distribution_source: the published build of the platform whose pipe-common, pipe and the rest
# the sandbox's runs download, as the archive's URL.
distribution_source() {
  local listing
  if [[ -n ${CP_SANDBOX_DISTRIBUTION_URL:-} ]]; then
    printf '%s\n' "$CP_SANDBOX_DISTRIBUTION_URL"
    return 0
  fi
  if dry_run; then
    dry_run_note "$(print_command curl --silent --fail "$DISTRIBUTION_BUCKET_URL/?list-type=2&prefix=$DISTRIBUTION_PREFIX")"
    printf '%s\n' "$DRY_RUN_DISTRIBUTION_URL"
    return 0
  fi
  listing=$(curl --silent --show-error --fail \
    "$DISTRIBUTION_BUCKET_URL/?list-type=2&prefix=$DISTRIBUTION_PREFIX") ||
    die "could not list the platform's builds at $DISTRIBUTION_BUCKET_URL/$DISTRIBUTION_PREFIX; set \
CP_SANDBOX_DISTRIBUTION_URL to the URL of a cloud-pipeline.<version>.tgz"
  newest_distribution <<<"$listing"
}

# newest_distribution: of an S3 listing, the URL of the newest cloud-pipeline.<version>.tgz.
newest_distribution() {
  local newest
  newest=$({ grep -oE '<Key>[^<]*/cloud-pipeline\.[0-9][^<]*\.tgz</Key><LastModified>[^<]+' || true; } |
    sed -E 's#<Key>([^<]*)</Key><LastModified>(.*)#\2 \1#' | sort | tail -n 1 | cut -d' ' -f2)
  [[ -n $newest ]] || die "no cloud-pipeline.<version>.tgz under $DISTRIBUTION_BUCKET_URL/$DISTRIBUTION_PREFIX"
  printf '%s/%s\n' "$DISTRIBUTION_BUCKET_URL" "$newest"
}

# pack_pipe_common <archive>: the checkout's workflows/pipe-common, as the root build's buildPipe
# packs it: what the directory holds, at the archive's root, without the caches Python and pytest
# leave there. The entries go in name order, owned by root, and gzip writes no time, so that the
# same files make the same archive.
pack_pipe_common() {
  local dir=$SANDBOX_REPO_ROOT/$PIPE_COMMON_DIR
  local -a entries
  [[ -f $dir/setup.py ]] || die "$PIPE_COMMON_DIR in $SANDBOX_REPO_ROOT has no setup.py"
  mapfile -t entries < <(find "$dir" -mindepth 1 -maxdepth 1 ! -name __pycache__ ! -name .pytest_cache \
    -printf '%f\n' | sort)
  tar --create --sort=name --owner=0 --group=0 --numeric-owner --exclude=__pycache__ \
    --exclude='*.pyc' --exclude=.pytest_cache -C "$dir" "${entries[@]}" | gzip -n >"$1"
}

# tool_of_name <name>: the tool a name like rockylinux-8 gives, library/rockylinux:8. A name
# without a dash takes the tag latest. install-services.sh derives the names again on the master,
# the same way; both derivations are asserted against the same names, here in services-test.sh and
# there in services-host-test.sh.
tool_of_name() {
  local name=$1
  if [[ $name == *-* ]]; then
    printf '%s/%s:%s\n' "$TOOL_GROUP" "${name%-*}" "${name##*-}"
  else
    printf '%s/%s:latest\n' "$TOOL_GROUP" "$name"
  fi
}

# tool_name_valid <tool>: the tool is a reference Docker takes — every path component lower-case
# alphanumeric, its separators between such components and never at either end, and a tag that
# starts with an alphanumeric or an underscore. Either source can give a name that is none of
# that, and it is the master that would refuse it, a Run Command round trip away.
tool_name_valid() {
  [[ $1 =~ ^[a-z0-9]+([._-][a-z0-9]+)*(/[a-z0-9]+([._-][a-z0-9]+)*)*:[a-zA-Z0-9_][a-zA-Z0-9._-]*$ ]]
}

# sandbox_tools: the sandbox's tools, from the two sources, checked before anything is installed.
# Sets TOOL_DOCKERFILES to the Dockerfiles of TOOLS_DOCKERS_DIR, TOOL_IMAGES to the published
# images CP_SANDBOX_TOOLS_LIST names, and TOOLS to what both are pushed as, the Dockerfiles first.
sandbox_tools() {
  local dockerfile entry tag name tool
  local -a listed=() duplicates=()
  TOOL_DOCKERFILES=()
  TOOL_IMAGES=()
  TOOLS=()
  while IFS= read -r dockerfile; do
    [[ -n $dockerfile ]] || continue
    [[ $(basename "$dockerfile") != .* ]] || continue
    tool=$(tool_of_name "$(basename "$dockerfile" .Dockerfile)")
    tool_name_valid "$tool" ||
      die "$dockerfile gives the tool $tool, which is no name for a Docker image: the file is \
<image>-<tag>.Dockerfile, the image in lower case"
    TOOL_DOCKERFILES+=("$dockerfile")
    TOOLS+=("$tool")
  done < <(find "$SCRIPTS_DIR/$TOOLS_DOCKERS_DIR" -maxdepth 1 -name '*.Dockerfile' -type f | sort)
  if [[ $CP_SANDBOX_TOOLS_LIST != none ]]; then
    IFS=, read -r -a listed <<<"$CP_SANDBOX_TOOLS_LIST"
    for entry in "${listed[@]}"; do
      entry=${entry//[[:space:]]/}
      [[ -n $entry ]] || continue
      tag=${entry##*:}
      [[ $tag != "$entry" && $tag != */* ]] ||
        die "CP_SANDBOX_TOOLS_LIST in $SANDBOX_ENV_FILE names $entry without a tag: an entry is \
<repository>:<tag>, as cloud-pipeline:${TOOLS_TAG_PREFIX}rockylinux-8-0.25 is, with a registry \
before it where it is not the platform's own"
      [[ $tag == "$TOOLS_TAG_PREFIX"* ]] ||
        die "CP_SANDBOX_TOOLS_LIST in $SANDBOX_ENV_FILE names $entry, whose tag does not start \
with $TOOLS_TAG_PREFIX: an entry is one of the platform's published base tool images. Anything \
else goes in $TOOLS_DOCKERS_DIR/<image>-<tag>.Dockerfile instead"
      name=${tag#"$TOOLS_TAG_PREFIX"}
      [[ $name == *-* ]] ||
        die "CP_SANDBOX_TOOLS_LIST in $SANDBOX_ENV_FILE names $entry, whose tag holds nothing but \
$TOOLS_TAG_PREFIX and a name: the platform's version comes last, as in \
${TOOLS_TAG_PREFIX}rockylinux-8-0.25"
      tool=$(tool_of_name "${name%-*}")
      tool_name_valid "$tool" ||
        die "CP_SANDBOX_TOOLS_LIST in $SANDBOX_ENV_FILE names $entry, whose tag gives the tool \
$tool, which is no name for a Docker image: between $TOOLS_TAG_PREFIX and the version the tag \
holds <image>-<tag>, the image in lower case"
      TOOL_IMAGES+=("$entry")
      TOOLS+=("$tool")
    done
  fi
  ((${#TOOLS[@]})) ||
    die "the sandbox would get no tool: $TOOLS_DOCKERS_DIR holds no <image>-<tag>.Dockerfile, and \
CP_SANDBOX_TOOLS_LIST in $SANDBOX_ENV_FILE names none"
  # Two sources that give one tool, image and tag alike, would build it and then pull over it, and
  # the sandbox would hold whichever came last: the sandbox is asked for one or the other. Two tags
  # of one image are no conflict — they are the versions of a single tool of the platform.
  mapfile -t duplicates < <(printf '%s\n' "${TOOLS[@]}" | sort | uniq -d)
  ((${#duplicates[@]} == 0)) ||
    die "the sandbox is asked for the tool ${duplicates[*]} twice: a Dockerfile in \
$TOOLS_DOCKERS_DIR and an entry of CP_SANDBOX_TOOLS_LIST in $SANDBOX_ENV_FILE both give it, or the \
list names it twice"
}

# install_master_services <name> <instance-id> <private-ip> <distribution-source>: the registry
# notifies the API, at its address on the master, with the token the host minted, which goes to the
# master over SSH, never through Run Command; and trusts the API's certificate for it, which goes
# with the scripts. With SERVICES_PIPE_COMMON, the checkout's pipe-common goes to the master over
# SSH too, to be served in place of the build's. Sets PIPE_COMMON_SERVED to what the runs get:
# "checkout <SHA-256>" or "published".
install_master_services() {
  local name=$1 id=$2 ip=$3 source=$4 work token cert dockerfile image
  local -a options=()
  PIPE_COMMON_SERVED=published
  token=$(registry_token_file "$name")
  cert=$(api_tls_cert_file "$name")
  if ! dry_run; then
    [[ -s $token ]] || die "sandbox $name has no $(basename "$token"): run sandbox.sh services"
    [[ -s $cert ]] || die "sandbox $name has no $(basename "$cert"): run sandbox.sh services"
  fi
  sandbox_tools
  log "Copying the token the registry notifies the API with to $id over SSH."
  instance_ssh_file "$name" "$id" "$token" "$REGISTRY_TOKEN_REMOTE"
  ssm_send_files "$id" "$SCRIPTS_DIR/host/install-services.sh" "${TOOL_DOCKERFILES[@]}" "$cert"
  for dockerfile in "${TOOL_DOCKERFILES[@]}"; do
    options+=(--dockerfile "$REMOTE_DIR/$(basename "$dockerfile")")
  done
  for image in "${TOOL_IMAGES[@]}"; do
    options+=(--tool "$image")
  done
  options+=(--notify-url "$(services_api_url "$ip")$REGISTRY_NOTIFY_PATH" --api-cert "$REMOTE_DIR/$(basename "$cert")")
  if ((SERVICES_PIPE_COMMON)); then
    if dry_run; then
      dry_run_note "pack $PIPE_COMMON_DIR of $SANDBOX_REPO_ROOT into $PIPE_COMMON_ARCHIVE"
      PIPE_COMMON_SERVED='checkout <SHA-256>'
      instance_ssh_file "$name" "$id" /dev/null "$REMOTE_DIR/$PIPE_COMMON_ARCHIVE"
    else
      work=$(mktemp -d)
      pack_pipe_common "$work/$PIPE_COMMON_ARCHIVE"
      PIPE_COMMON_SERVED="checkout $(sha256sum "$work/$PIPE_COMMON_ARCHIVE" | cut -d' ' -f1)"
      log "Copying the checkout's pipe-common, $(du -k "$work/$PIPE_COMMON_ARCHIVE" | cut -f1) KB, to $id over SSH."
      instance_ssh_file "$name" "$id" "$work/$PIPE_COMMON_ARCHIVE" "$REMOTE_DIR/$PIPE_COMMON_ARCHIVE"
      rm -rf "$work"
    fi
    options+=(--pipe-common "$REMOTE_DIR/$PIPE_COMMON_ARCHIVE")
  fi
  log "Installing the registry, its tools (${TOOLS[*]}) and the distribution files on $id, up to \
$((SERVICES_INSTALL_TIMEOUT_SECONDS / 60)) minutes."
  ssm_run_script "$id" "$SERVICES_INSTALL_TIMEOUT_SECONDS" "install the sandbox's services on the master" \
    install-services.sh "$ip" "$source" "${options[@]}" >&2
}

# fetch_registry_password <name> <instance-id>: the password of the registry's user, which
# install-services.sh made on the master, over SSH, into the local state, for the API to log in to
# the registry with.
fetch_registry_password() {
  local name=$1 id=$2 file password
  file=$(registry_password_file "$name")
  password=$(instance_ssh "$DRY_RUN_REGISTRY_PASSWORD" "$name" "$id" "sudo cat $REGISTRY_PASSWORD_REMOTE")
  [[ $password =~ ^[0-9a-f]{40}$ ]] || die "$REGISTRY_PASSWORD_REMOTE on $id holds no password"
  if dry_run; then
    dry_run_note "write the registry's password to $file"
    return 0
  fi
  (umask 077 && printf '%s\n' "$password" >"$file")
}

# pipe_common_served <name>: which pipe-common the sandbox's runs get, as services-master recorded it.
pipe_common_served() {
  local served
  served=$(recorded "$1" distribution_pipe_common)
  case $served in
    'checkout '*) printf "the checkout's, %s, in place of the build's\n" "${served#checkout }" ;;
    published) printf "the build's\n" ;;
    *) printf '%s\n' "$served" ;;
  esac
}

# fetch_registry_certificate <name> <instance-id>: the registry's certificate, which is no secret,
# for the platform to trust the registry by.
fetch_registry_certificate() {
  local name=$1 id=$2 file cert
  file=$(registry_cert_file "$name")
  cert=$(instance_ssh "-----BEGIN CERTIFICATE-----
ZHJ5LXJ1bg==
-----END CERTIFICATE-----" "$name" "$id" "sudo cat $REGISTRY_CERT_REMOTE")
  [[ $cert == '-----BEGIN CERTIFICATE-----'* ]] || die "$REGISTRY_CERT_REMOTE on $id holds no certificate"
  if dry_run; then
    dry_run_note "write the registry's certificate to $file"
    return 0
  fi
  printf '%s\n' "$cert" >"$file"
}

# ensure_api_tls <name> <private-ip>: the API's TLS key and certificate, for the names it is
# reached by: api on the Docker network, and the master's private address, where the platform's
# nodes reach it through the tunnel. Made again when the address is not on the certificate.
ensure_api_tls() {
  local name=$1 ip=$2 key cert
  key=$(api_tls_key_file "$name")
  cert=$(api_tls_cert_file "$name")
  if [[ -f $key && -f $cert ]] && openssl x509 -in "$cert" -noout -checkip "$ip" | grep -q 'does match'; then
    return 0
  fi
  if dry_run; then
    dry_run_note "make the API's TLS key and certificate, for $SERVICES_API_HOST and $ip: $key, $cert"
    return 0
  fi
  openssl req -x509 -newkey rsa:2048 -nodes -days "$TLS_DAYS" -subj "/CN=$SERVICES_API_HOST" \
    -addext "subjectAltName=DNS:$SERVICES_API_HOST,DNS:localhost,IP:127.0.0.1,IP:$ip" \
    -keyout "$key" -out "$cert" 2>/dev/null
  log "Made the API's TLS certificate, for $SERVICES_API_HOST and $ip."
}

# idp_pki_dir <name>: the sandbox's keys for its own identity provider, and the certificate of the
# service provider registered with it.
idp_pki_dir() {
  printf '%s/%s\n' "$(state_dir "$1")" "$IDP_PKI_DIR_NAME"
}

# ensure_idp_keys <name>: what the sandbox's own identity provider needs, all self-signed and made
# once: the key pair it serves HTTPS with, the one it signs its assertions with, and the service
# provider's own, which the API signs its authentication requests with and which the identity
# provider has the certificate of ("An identity provider" in README.md). The two certificates a
# browser sees carry localhost, which it reaches both by.
ensure_idp_keys() {
  local name=$1 pki key cert
  pki=$(idp_pki_dir "$name")
  if [[ -f $pki/$IDP_SIGNING_CERT_NAME && -f $(api_sso_cert_file "$name") ]]; then
    return 0
  fi
  if dry_run; then
    dry_run_note "make the identity provider's keys in $pki, and the service provider's key pair"
    return 0
  fi
  mkdir -p "$pki"
  make_self_signed "$pki/$IDP_SSL_KEY_NAME" "$pki/$IDP_SSL_CERT_NAME" "$IDP_HOST" \
    "DNS:$IDP_HOST,DNS:localhost,IP:127.0.0.1"
  make_self_signed "$pki/$IDP_SIGNING_KEY_NAME" "$pki/$IDP_SIGNING_CERT_NAME" "$IDP_HOST" \
    "DNS:$IDP_HOST,DNS:localhost"
  make_self_signed "$(api_sso_key_file "$name")" "$(api_sso_cert_file "$name")" \
    "$SERVICES_API_HOST" "DNS:$SERVICES_API_HOST,DNS:localhost"
  # Where the identity provider's container reads it, to register the connection with.
  cp "$(api_sso_cert_file "$name")" "$pki/$IDP_SP_CERT_NAME"
  log "Sandbox $name: made the keys of its own identity provider, and the service provider's."
}

# make_self_signed <key> <cert> <common-name> <subject-alt-name>: one self-signed key pair, for its
# owner only, as the platform's installer makes the ones a deployment uses.
make_self_signed() {
  openssl req -x509 -newkey rsa:2048 -nodes -days "$TLS_DAYS" -subj "/CN=$3" -addext "subjectAltName=$4" \
    -keyout "$1" -out "$2" 2>/dev/null
  chmod 600 "$1"
}

# ensure_jwt_keys <name>: the key pair the API signs and checks its tokens with.
ensure_jwt_keys() {
  local private public
  private=$(jwt_private_key_file "$1")
  public=$(jwt_public_key_file "$1")
  [[ ! -f $private || ! -f $public ]] || return 0
  if dry_run; then
    dry_run_note "make the API's JWT key pair: $private, $public"
    return 0
  fi
  openssl genpkey -algorithm RSA -pkeyopt "rsa_keygen_bits:$JWT_KEY_BITS" -out "$private" 2>/dev/null
  openssl pkey -in "$private" -pubout -out "$public"
  log "Made the API's JWT key pair."
}

# ensure_run_id_base <name>: the sandbox's block of run IDs, picked once.
ensure_run_id_base() {
  local base
  base=$(state_get "$1" run_id_base)
  if [[ -z $base ]]; then
    base=$((RUN_ID_FLOOR + ((RANDOM << 15 | RANDOM) % RUN_ID_BLOCKS) * RUN_ID_BLOCK))
    state_set "$1" run_id_base "$base"
  fi
  printf '%s\n' "$base"
}

# render_properties <profile> <key=value>...: the profile, with each key given set to its value
# where the profile has it, and added at the end where it has not.
render_properties() {
  local profile=$1
  shift
  awk 'NR == FNR { key = substr($0, 1, index($0, "=") - 1); value[key] = $0; order[++count] = key; next }
    match($0, /^[A-Za-z0-9_.-]+=/) {
      key = substr($0, 1, RLENGTH - 1)
      if (key in value) { print value[key]; seen[key] = 1; next }
    }
    { print }
    END { for (i = 1; i <= count; i++) if (!(order[i] in seen)) print value[order[i]] }' \
    <(printf '%s\n' "$@") "$profile"
}

# write_api_settings <name> <private-ip>: api.properties, the dev profile with what the sandbox
# changes, and api.env, the environment the API's container starts with.
write_api_settings() {
  local name=$1 ip=$2 root=$SANDBOX_REPO_ROOT properties env url scripts cluster
  properties=$(api_properties_file "$name")
  env=$(api_env_file "$name")
  url=https://$ip:$SERVICES_API_PORT/pipeline
  scripts=$url/$COMMIT_SCRIPTS_PATH
  # Only EKS nodes are told the cluster's name, but nodeup.py fails without one, and the API leaves
  # it off nodeup.py's command line while kube.cluster.name is empty, as the dev profile has it.
  cluster=$(sandbox_network "$name")
  if dry_run; then
    dry_run_note "write $properties: $DEV_PROFILE with the database, the node scripts, the master, the API's address and the scripts it serves set"
    dry_run_note "write $env"
    return 0
  fi
  {
    printf '# Written by sandbox.sh services for sandbox %s: %s, with the settings below it\n' \
      "$name" "$DEV_PROFILE"
    printf '# changes. Written again on every run; edit the profile, or the script, instead.\n'
    render_properties "$root/$DEV_PROFILE" \
      "database.url=$DB_URL" \
      "monitoring.elasticsearch.url=localhost" \
      "cluster.nodeup.script=$root/$NODE_SCRIPTS_DIR/nodeup.py" \
      "cluster.nodedown.script=$root/$NODE_SCRIPTS_DIR/nodedown.py" \
      "cluster.reassign.script=$root/$NODE_SCRIPTS_DIR/node_reassign.py" \
      "cluster.node.terminate.script=$root/$NODE_SCRIPTS_DIR/terminate_node.py" \
      "api.host=$url/restapi/" \
      "launch.script.url.linux=$url/launch.sh" \
      "init.script.url.linux=$url/init.sh" \
      "launch.script.url.windows=$url/launch.py" \
      "commit.run.scripts.root.url=$scripts/" \
      "commit.run.script.starter.url=$scripts/commit_run_starter.sh" \
      "container.layers.script.url=$scripts/container_layers_count.sh" \
      "container.size.script.url=$scripts/container_size.sh" \
      "limit.run.bandwidth.script.url=$scripts/limit_bandwidth.sh" \
      "pause.run.script.url=$scripts/pause_run.sh" \
      "kube.master.ip=$ip:$KUBE_API_PORT" \
      "kube.kubeadm.token=\${CP_KUBE_KUBEADM_TOKEN}" \
      "kube.kubeadm.cert.hash=$(state_get "$name" kube_ca_cert_hash)" \
      "kube.node.token=$KUBE_NODE_TOKEN_PLACEHOLDER" \
      "kube.cluster.name=$cluster"
  } >"$properties"
  cat >"$env" <<EOF
SANDBOX_DIR=$(state_dir "$name")
SANDBOX_VPC_CIDRS=$(state_get "$name" vpc_cidrs)
SANDBOX_SOCKS_PROXY=$(tunnel_socks "$name")
SANDBOX_MASTER_IP=$ip
SANDBOX_NODE_SSH_KEY=$NODE_SSH_KEY_IN_API
PYTHONPATH=$root/$PIPE_COMMON_DIR
EOF
}

# sp_endpoint_id: the address the API's SAML setup names as its service provider, from the dev
# profile. An identity provider signs its assertions for it, and sends them to saml/SSO under it.
sp_endpoint_id() {
  sed -n 's/^server\.ssl\.endpoint\.id=//p' "$SANDBOX_REPO_ROOT/$DEV_PROFILE" | head -n 1
}

# check_sp_endpoint: that a browser on the workstation reaches the service provider the API names,
# which start_api publishes the API's port on 127.0.0.1 for. A profile naming another host or port
# would leave the sign-in unreachable, with nothing to say why.
check_sp_endpoint() {
  local url rest host port served
  url=$(sp_endpoint_id)
  [[ -n $url ]] ||
    die "$DEV_PROFILE names no server.ssl.endpoint.id, so the API has no service provider address \
to register with the identity provider"
  # The port the API listens on, which start_api publishes, and not the one this script knows: a
  # profile that moved one of the two and not the other would leave the browser at a dead port.
  served=$(sed -n 's/^server\.port=//p' "$SANDBOX_REPO_ROOT/$DEV_PROFILE" | tail -n 1)
  [[ -n $served ]] || die "$DEV_PROFILE names no server.port, so the API's port cannot be published"
  # The scheme has to be https: the API serves that alone, and the identity provider posts its
  # assertion to this address.
  rest=${url#https://}
  host=${rest%%/*}
  port=${host##*:}
  host=${host%%:*}
  [[ $rest != "$url" && ($host == localhost || $host == 127.0.0.1) && $port == "$served" ]] ||
    die "$DEV_PROFILE names $url as the API's service provider, which a browser here does not \
reach: the API serves HTTPS on 127.0.0.1:$served, which services publishes. Make the two agree, or \
leave --idp off"
}

# service_settings <service>: what the sandbox changes in an optional service's settings, a
# key=value a line: the API on the sandbox's network, with the admin's token, which the service's
# container exports; the Elasticsearch there, or the search server --search-url names, with the
# client and the index mappings of SEARCH_VERSION; and the database, for the search service, which
# reads the API's. Billing runs on the schedule of the platform's image. The search service's NFS
# events synchronizer is off, as the platform's search deployment has it
# (deploy/contents/k8s/cp-search/cp-search-srv-dpl.yaml): on, it needs a bucket of events, and the
# module's settings name none, so the service fails to start.
service_settings() {
  local api elasticsearch schedule
  api=$(services_api_url "$SERVICES_API_HOST")
  # shellcheck disable=SC2016 # a placeholder of the service's settings, not this shell's
  printf '%s\n' "cloud.pipeline.host=$api" 'cloud.pipeline.token=${CP_API_JWT_ADMIN}'
  elasticsearch=("elasticsearch.client.url=$SEARCH_HOST" "elasticsearch.client.port=$SEARCH_PORT"
    "elasticsearch.client.scheme=$SEARCH_SCHEME")
  if [[ -n $SERVICES_SEARCH_URL ]]; then
    elasticsearch+=("elasticsearch.client.version=$SEARCH_VERSION")
  fi
  case $1 in
    # Run billing, which the module's settings leave off; storage billing stays off, as there.
    billing)
      schedule=$(billing_schedule)
      printf '%s\n' "${elasticsearch[@]}" sync.run.disable=false "sync.billing.schedule=$schedule"
      search_mappings billing
      ;;
    search)
      printf '%s\n' "${elasticsearch[@]}" "database.url=$DB_URL" sync.nfs-file.observer.sync.disable=true
      search_mappings search
      ;;
    monitoring)
      printf '%s\n' "es.host=$ELASTICSEARCH_HOST" "es.port=$ELASTICSEARCH_PORT" \
        "platform.usage.credits.monitor.execution.timestamp.file=$MONITORING_CREDITS_FILE"
      ;;
  esac
}

# search_mappings <service>: with --search-url, the index mappings of the service's module, from
# the templates of SEARCH_VERSION in place of the V6 ones it names, as the platform's deployment
# settings pick them by the version.
search_mappings() {
  [[ -n $SERVICES_SEARCH_URL ]] || return 0
  sed -n "s#^\([A-Za-z0-9_.-]*\.index\.mapping=.*/templates/\)V6/#\1$SEARCH_VERSION/#p" \
    "$SANDBOX_REPO_ROOT/$(service_module "$1")/$SERVICE_SETTINGS"
}

# billing_schedule: sync.billing.schedule in the billing service's image, the default of a
# ${VARIABLE:default} there; the last of the key's lines, as Java's properties take.
billing_schedule() {
  local file=$SANDBOX_REPO_ROOT/$BILLING_DEPLOY_SETTINGS schedule
  [[ -f $file ]] || die "$BILLING_DEPLOY_SETTINGS is not in $SANDBOX_REPO_ROOT"
  schedule=$(sed -n 's/^sync\.billing\.schedule=//p' "$file" | tail -n 1)
  if [[ $schedule =~ ^\$\{[A-Za-z0-9_]+:(.*)\}$ ]]; then
    schedule=${BASH_REMATCH[1]}
  fi
  [[ -n $schedule && $schedule != *\$\{* ]] ||
    die "$BILLING_DEPLOY_SETTINGS in $SANDBOX_REPO_ROOT gives sync.billing.schedule no value"
  printf '%s\n' "$schedule"
}

# write_service_settings <name> <service>: <service>.properties, the settings of the service's
# module with what the sandbox changes.
write_service_settings() {
  local name=$1 service=$2 file module lines settings
  file=$(service_properties_file "$name" "$service")
  module=$(service_module "$service")
  if dry_run; then
    case $service in
      billing) lines="the API and its Elasticsearch set, and the schedule of $BILLING_DEPLOY_SETTINGS" ;;
      search) lines="the API, its Elasticsearch and its database set, and the NFS events synchronizer off" ;;
      *) lines="the API and its Elasticsearch set" ;;
    esac
    dry_run_note "write $file: $module/$SERVICE_SETTINGS with $lines"
    return 0
  fi
  [[ -f $SANDBOX_REPO_ROOT/$module/$SERVICE_SETTINGS ]] || die "$module/$SERVICE_SETTINGS is not in $SANDBOX_REPO_ROOT"
  # Not read from a process substitution, whose failure would go unnoticed.
  lines=$(service_settings "$service")
  mapfile -t settings <<<"$lines"
  {
    printf '# Written by sandbox.sh services for sandbox %s: %s, with the settings below it\n' \
      "$name" "$module/$SERVICE_SETTINGS"
    printf '# changes. Written again on every run; edit the module, or the script, instead.\n'
    render_properties "$SANDBOX_REPO_ROOT/$module/$SERVICE_SETTINGS" "${settings[@]}"
  } >"$file"
}

# check_async_tasks_bucket: the bucket CP_SANDBOX_ASYNC_TASKS_BUCKET names is in the sandbox's
# region, where services registers its storage: a link to an archive is signed for the region of
# its storage, and S3 refuses one signed for another.
check_async_tasks_bucket() {
  local bucket=$CP_SANDBOX_ASYNC_TASKS_BUCKET region
  region=$(aws_call "$SANDBOX_REGION" s3api get-bucket-location --bucket "$bucket" \
    --query LocationConstraint --output text) ||
    die "could not read the region of the bucket $bucket, CP_SANDBOX_ASYNC_TASKS_BUCKET"
  # A bucket in us-east-1 has no location constraint, and an old one in eu-west-1 has EU.
  [[ -n $region && $region != None ]] || region=us-east-1
  [[ $region != EU ]] || region=eu-west-1
  [[ $region == "$SANDBOX_REGION" ]] || die "the bucket $bucket, CP_SANDBOX_ASYNC_TASKS_BUCKET, is \
in $region, and the sandbox in $SANDBOX_REGION: name a bucket in $SANDBOX_REGION"
}

cmd_services_prepare() {
  local name cidrs zone source base service
  services_options "$@"
  name=$SERVICES_NAME
  services_master "$name"

  cidrs=$(vpc_cidrs)
  [[ -n $cidrs ]] || die "$CP_SANDBOX_VPC_ID has no IPv4 address range"
  check_docker_subnets "$cidrs" "$SERVICES_DOCKER_SUBNETS"
  # First, as the search server may refuse the address or the auth.
  if [[ -n $SERVICES_SEARCH_URL ]]; then
    SEARCH_VERSION=$(search_version)
    log "Sandbox $name: the search server at $SERVICES_SEARCH_URL takes the $SEARCH_VERSION client."
  fi
  write_search_auth "$name"
  if [[ $SERVICES_IDP = 1 ]]; then
    check_sp_endpoint
    ensure_idp_keys "$name"
  fi
  zone=$(subnet_zone)
  ensure_key_pair "$name"
  source=$(distribution_source)
  ensure_api_tls "$name" "$MASTER_IP"
  ensure_jwt_keys "$name"
  base=$(ensure_run_id_base "$name")
  state_set "$name" vpc_cidrs "$cidrs" subnet_zone "$zone" distribution_source "$source" \
    distribution_url "http://$MASTER_IP:$DISTRIBUTION_PORT/" registry_path "$MASTER_IP:$REGISTRY_PORT" \
    api_url "$(services_api_url "$MASTER_IP")" run_id_base "$base"
  write_api_settings "$name" "$MASTER_IP"
  log "Sandbox $name: wrote the API's settings, $(api_properties_file "$name")."
  ensure_storage_role "$name"
  if with_service async-tasks; then
    if [[ -n $CP_SANDBOX_ASYNC_TASKS_BUCKET ]]; then
      check_async_tasks_bucket
    else
      ensure_archive_bucket "$name"
    fi
  fi
  for service in $(jar_services "$SERVICES_WITH"); do
    write_service_settings "$name" "$service"
    log "Sandbox $name: wrote the settings of the $service service, $(service_properties_file "$name" "$service")."
  done
}

# services-master: the master's side, once services-prepare has made the API's keys and the host
# has minted the registry's token with them: the registry, its tool and the distribution files
# (host/install-services.sh), and what the API needs of them, the registry's certificate and its
# user's password.
cmd_services_master() {
  local name source
  services_options "$@"
  name=$SERVICES_NAME
  services_master "$name"
  source=$(state_get "$name" distribution_source)
  # Under --dry-run, services-prepare recorded nothing.
  [[ -n $source ]] || source=$(distribution_source)
  if ((SERVICES_PIPE_COMMON)); then
    log "Sandbox $name: the runs download pipe from $source, and pipe-common from this checkout."
  else
    log "Sandbox $name: the runs download pipe-common and pipe from $source."
  fi
  install_master_services "$name" "$MASTER_ID" "$MASTER_IP" "$source"
  fetch_registry_certificate "$name" "$MASTER_ID"
  fetch_registry_password "$name" "$MASTER_ID"
  state_set "$name" distribution_pipe_common "$PIPE_COMMON_SERVED"
}

# services-sequences: the SQL that moves the sequences of run and pool node IDs into the sandbox's
# block, and leaves one already there as it is.
cmd_services_sequences() {
  local name base sequence
  services_options "$@"
  name=$SERVICES_NAME
  base=$(state_get "$name" run_id_base)
  if [[ -z $base ]] && dry_run; then
    base=$RUN_ID_FLOOR
  fi
  [[ $base =~ ^[0-9]+$ ]] || die "the local state of sandbox $name has no run ID block: run services"
  for sequence in "${RUN_ID_SEQUENCES[@]}"; do
    printf "SELECT setval('%s', %s, false) WHERE (SELECT last_value FROM %s) < %s;\n" \
      "$sequence" "$base" "$sequence" "$base"
  done
}

# api_headers <name>: a file holding the API's authorization header, with the admin token, which
# goes away with the container.
api_headers() {
  local file token
  file=$HOME/.cp-sandbox-api-headers
  if [[ ! -f $file ]]; then
    [[ -f $(admin_token_file "$1") ]] || die "sandbox $1 has no $(basename "$(admin_token_file "$1")"): run services"
    token=$(tr -d '[:space:]' <"$(admin_token_file "$1")")
    (umask 077 && printf 'Authorization: Bearer %s\n' "$token" >"$file")
  fi
  printf '%s\n' "$file"
}

# api_call <dry-run output> <method> <path> [<json body>]: a call to the API's REST API, on the
# sandbox's Docker network, as the admin; writes the payload of the result. The body goes to curl
# on its input, as the token goes in a file: neither is on its command line. Fails, with the API's
# message, unless the API answers 200 with the status OK. Under --dry-run, prints the call, with
# no token, and writes <dry-run output>.
api_call() {
  local output=$1 method=$2 path=$3 body=${4-} url response code
  local -a data=()
  url=$(services_api_url "$SERVICES_API_HOST")$path
  if dry_run; then
    [[ -z $body ]] || data=(--data "$body")
    dry_run_note "$(print_command curl --request "$method" "$url" ${data[@]+"${data[@]}"})"
    printf '%s\n' "$output"
    return 0
  fi
  [[ -z $body ]] || data=(--data-binary @-)
  response=$(printf '%s' "$body" | curl --silent --show-error --max-time 60 \
    --cacert "$(api_tls_cert_file "$SERVICES_NAME")" --header "@$(api_headers "$SERVICES_NAME")" \
    --header 'Content-Type: application/json' --request "$method" ${data[@]+"${data[@]}"} \
    --write-out '\n%{http_code}' "$url") || die "$method $url: the API did not answer"
  code=${response##*$'\n'}
  response=${response%$'\n'*}
  if [[ $code != 200 ]] || ! jq -e '.status == "OK"' <<<"$response" >/dev/null 2>&1; then
    die "$method $url: HTTP $code, $(jq -r '.message // empty' <<<"$response" 2>/dev/null || true)$(
      jq -e . <<<"$response" >/dev/null 2>&1 || printf '%s' "${response:0:300}")"
  fi
  jq -c '.payload // null' <<<"$response"
}

# secrets_blanked: the JSON it reads, with the string value of every key that names a secret
# blanked out, a run's sshPassword and the API_TOKEN among its envVars say, and the value of every
# {name, value} pair whose name does, as an environment variable or a preference.
secrets_blanked() {
  jq --arg pattern "$SECRET_KEY_PATTERN" 'walk(if type == "object" then
    with_entries(if (.key | test($pattern; "i")) and (.value | type == "string")
      then .value = "<blanked>" else . end)
    | if (.name | type == "string") and (.value | type == "string") and (.name | test($pattern; "i"))
      then .value = "<blanked>" else . end
    else . end)'
}

# services-api --name <name> [--jq <filter>] <method> <path> [<json body>]: one call to the API's
# REST API as the admin, at <path> under the REST root, for a person or an agent to drive the API
# by without the token. Writes the payload, its secrets blanked out, through the jq filter. The
# filter runs with an empty environment: jq's $ENV and env would read the config's credentials.
cmd_services_api() {
  local name='' filter=. method path body
  local -a words=()
  while (($#)); do
    case $1 in
      --name) name=$(option_value "$1" "${2-}"); shift 2 ;;
      --jq) filter=$(option_value "$1" "${2-}"); shift 2 ;;
      *) words+=("$1"); shift ;;
    esac
  done
  [[ -n $name ]] || die "--name <name> is required"
  validate_name "$name"
  ((${#words[@]} == 2 || ${#words[@]} == 3)) || die "usage: sandbox.sh api <method> <path> [<json body>]"
  method=${words[0]} path=${words[1]#/} body=${words[2]-}
  [[ $method =~ ^(GET|POST|PUT|DELETE)$ ]] || die "the method is GET, POST, PUT or DELETE, not $method"
  if [[ -n $body ]]; then
    jq . >/dev/null 2>&1 <<<"$body" || die "the body is not JSON"
  fi
  SERVICES_NAME=$name
  api_call null "$method" "$path" "$body" | secrets_blanked | env -i "PATH=$PATH" jq -r "$filter"
}

# services-wait: until the API answers its admin, up to API_WAIT_SECONDS.
cmd_services_wait() {
  local deadline=$((SECONDS + API_WAIT_SECONDS)) user
  services_options "$@"
  log "Waiting for the API at $(services_api_url "$SERVICES_API_HOST"), up to $((API_WAIT_SECONDS / 60)) minutes."
  until user=$( (api_call "{\"userName\": \"$ADMIN_USER\"}" GET whoami) 2>/dev/null); do
    ((SECONDS < deadline)) || die "the API did not answer at $(services_api_url "$SERVICES_API_HOST") \
in $((API_WAIT_SECONDS / 60)) minutes"
    sleep "$API_POLL_SECONDS"
  done
  log "The API answers, as $(jq -r '.userName // "?"' <<<"$user")."
}

# networks_config <name>: the cluster.networks.config preference: the nodes start from the host
# image in the configured subnet and security groups, with the worker instance profile, the AL2023
# init script and the sandbox's tags.
networks_config() {
  local name=$1 tags
  tags=$(sandbox_tags "$name" worker "$(state_get "$name" expires)" | jq -c 'map(select(.Key != "Name")) | from_entries')
  jq -cn --arg region "$SANDBOX_REGION" --arg zone "$(recorded "$name" subnet_zone)" \
    --arg subnet "$CP_SANDBOX_SUBNET_ID" --arg groups "$CP_SANDBOX_SECURITY_GROUP_IDS" \
    --arg ami "$(state_get "$name" ami)" --arg init "$SANDBOX_REPO_ROOT/$NODE_INIT_SCRIPT" \
    --argjson profile "$(instance_profile_spec "$CP_SANDBOX_WORKER_INSTANCE_PROFILE")" \
    --argjson tags "$tags" '{
      regions: [{
        name: $region, default: true,
        networks: {($zone): $subnet},
        security_group_ids: ($groups | split(",") | map(gsub("^\\s+|\\s+$"; "")) | map(select(length > 0))),
        amis: [{platform: "linux", instance_mask: "*", ami: $ami, init_script: $init,
                additional_spec: {IamInstanceProfile: $profile}}],
        tags: $tags
      }],
      tags: $tags
    }'
}

# preferences <name> <region-id>: the preferences the sandbox sets, as the API's POST /preferences
# takes them, in two lists: cluster.instance.type is checked against cluster.allowed.instance.types,
# so that one goes first. The user and the key the API logs in to a run's node with, over SSH, are
# not visible, as the platform's installer sets them.
preferences() {
  local name=$1 region=$2 networks prefix envs=$COMMIT_ENVS_TO_CLEAN_DEFAULT
  # An assignment of its own, which errexit sees fail; as an argument, it would not.
  networks=$(networks_config "$name")
  for prefix in "${COMMIT_CREDENTIAL_ENV_PREFIXES[@]}"; do
    envs+=,$prefix$region
  done
  jq -cn --arg type "$CP_SANDBOX_WORKER_INSTANCE_TYPE" '[
    {name: "cluster.allowed.instance.types", value: $type, visible: true},
    {name: "cluster.allowed.instance.types.docker", value: $type, visible: true}]'
  jq -cn --arg type "$CP_SANDBOX_WORKER_INSTANCE_TYPE" --arg networks "$networks" \
    --arg max "$CLUSTER_MAX_SIZE" --arg policy "$CLUSTER_KEEP_ALIVE_POLICY" \
    --arg minutes "$CLUSTER_KEEP_ALIVE_MINUTES" --arg api "$(recorded "$name" api_url)" \
    --arg distribution "$(recorded "$name" distribution_url)" --arg user "$SSH_USER" \
    --arg key "$NODE_SSH_KEY_IN_API" --arg envs "$envs" '[
    {name: "cluster.networks.config", value: $networks, visible: true},
    {name: "cluster.instance.type", value: $type, visible: true},
    {name: "cluster.max.size", value: $max, visible: true},
    {name: "cluster.spot", value: "false", visible: true},
    {name: "cluster.keep.alive.policy", value: $policy, visible: true},
    {name: "cluster.keep.alive.minutes", value: $minutes, visible: true},
    {name: "base.api.host", value: $api, visible: true},
    {name: "base.pipe.distributions.url", value: $distribution, visible: true},
    {name: "commit.username", value: $user, visible: false},
    {name: "commit.deploy.key", value: $key, visible: false},
    {name: "commit.additional.envs.to.clean", value: $envs, visible: true}]'
}

# installer_search_lines: the search preferences the platform's installer sets, as
# INSTALLER_SEARCH_FUNCTION in INSTALLER_UTILS has them, one a line, its fields separated by tabs:
# "pref", the name, the value as written, and whether it is visible; and "doc", the variable, and a
# line of the here-document the function reads into that variable.
installer_search_lines() {
  awk -v function_name="$INSTALLER_SEARCH_FUNCTION" '
    $0 ~ "^function " function_name "[[:space:]]*[{]" { inside = 1; next }
    !inside { next }
    doc && /^[[:space:]]*EOF[[:space:]]*$/ { doc = 0; next }
    doc { sub(/^\t+/, ""); print "doc\t" variable "\t" $0; next }
    /^}/ { exit }
    /<<-?EOF[[:space:]]*$/ { count = split($0, words, /[[:space:]]+/); variable = words[count - 1]; doc = 1; next }
    match($0, /api_set_preference "search[.]elastic[.][^"]*" "[^"]*" "(true|false)"/) {
      split(substr($0, RSTART, RLENGTH), words, "\"")
      print "pref\t" words[2] "\t" words[4] "\t" words[6]
    }' "$1"
}

# search_preferences: the API's search preferences, as the platform's installer sets them, in the
# form the API's POST /preferences takes: the installer's values, and the sandbox's Elasticsearch,
# or the search server --search-url names, where the installer takes the scheme, the host or the
# port from its config; and search.elastic.version, the client the API speaks to it with, so that
# one a run with --search-url left goes with the server. Of the rest
# the installer takes from its config, each is left as the API has it, and named.
search_preferences() {
  local file=$SANDBOX_REPO_ROOT/$INSTALLER_UTILS lines preferences left
  [[ -f $file ]] || die "$INSTALLER_UTILS is not in $SANDBOX_REPO_ROOT"
  lines=$(installer_search_lines "$file")
  [[ $lines == *$'pref\t'* ]] || die "$INSTALLER_SEARCH_FUNCTION in $INSTALLER_UTILS sets no search preference"
  preferences=$(jq -cRs --arg scheme "$SEARCH_SCHEME" --arg host "$SEARCH_HOST" --arg port "$SEARCH_PORT" \
    --arg version "${SEARCH_VERSION:-$ELASTICSEARCH_CLIENT_VERSION}" '
    split("\n") | map(select(length > 0) | split("\t")) as $rows
    | ($rows | map(select(.[0] == "doc")) | group_by(.[1])
       | map({key: ("$" + .[0][1]), value: (map(.[2]) | join("\n") | fromjson | tojson)})
       | from_entries) as $documents
    | {"search.elastic.scheme": $scheme, "search.elastic.host": $host, "search.elastic.port": $port} as $own
    | $rows | map(select(.[0] == "pref") | {name: .[1], value: ($documents[.[2]] // .[2]), visible: (.[3] == "true")})
    | map(if (.value | contains("$")) and $own[.name] then .value = $own[.name] else . end)
    | . + [{name: "search.elastic.version", value: $version, visible: false}]
    | reduce .[] as $preference ({}; .[$preference.name] = $preference) | [.[]]' <<<"$lines") ||
    die "could not read the search preferences of $INSTALLER_SEARCH_FUNCTION in $INSTALLER_UTILS"
  left=$(jq -r 'map(select(.value | contains("$")) | .name) | join(", ")' <<<"$preferences")
  [[ -z $left ]] || log "Left as the API has them, since the installer sets them from its config: $left."
  jq -c 'map(select(.value | contains("$") | not))' <<<"$preferences"
}

# ensure_region: the configured region, as the platform's default one, with the sandbox's key pair
# for its nodes. Writes its ID.
ensure_region() {
  local name=$1 regions id
  regions=$(api_call '[]' GET cloud/region)
  id=$(jq -r --arg region "$SANDBOX_REGION" '[.[]? | select(.regionId == $region)][0].id // empty' <<<"$regions")
  if [[ -z $id ]]; then
    id=$(api_call '{"id": 1}' POST cloud/region "$(jq -cn --arg region "$SANDBOX_REGION" \
      --arg key "$(recorded "$name" key_pair)" '{provider: "AWS", regionId: $region, name: $region,
        default: true, sshKeyName: $key, mountStorageRule: "NONE", mountFileStorageRule: "NONE",
        mountCredentialsRule: "NONE"}')" | jq -r '.id')
    log "Created the cloud region $SANDBOX_REGION, ID $id."
  fi
  printf '%s\n' "$id"
}

# ensure_region_storage_access <name> <region-id>: the region with the storage role as its
# tempCredentialsRole, and the GUI's CORS rules, which the API puts on every bucket it creates. The
# API replaces the whole region on an update, so the update is the region as the API has it, with
# those two changed, and is made only when they differ.
ensure_region_storage_access() {
  local role region updated
  role=$(state_get "$1" storage_role)
  region=$(api_call "{\"id\": $2, \"provider\": \"AWS\"}" GET "cloud/region/$2")
  updated=$(jq -c --arg role "$role" --arg cors "$(gui_cors_rules)" \
    '.tempCredentialsRole = (if $role == "" then null else $role end) | .corsRules = $cors' <<<"$region")
  if [[ $updated != "$(jq -c . <<<"$region")" ]]; then
    api_call '{}' PUT "cloud/region/$2" "$updated" >/dev/null
    log "Set the region's tempCredentialsRole to ${role:-none} and its CORS rules to the GUI's origins."
  fi
}

# ensure_archive_storage <name> <region-id>: the storage of the archive bucket, in the sandbox's
# region, registered once, with nothing created in the cloud and no storage policy applied, which
# would set the bucket's versioning and replace its lifecycle rules. Writes its ID.
ensure_archive_storage() {
  local bucket storages id
  bucket=$(archive_bucket "$1")
  shift
  storages=$(api_call '[]' GET datastorage/loadAll)
  id=$(jq -r --arg bucket "$bucket" '[.[]? | select(.type == "S3" and .path == $bucket)][0].id // empty' <<<"$storages")
  if [[ -z $id ]]; then
    id=$(api_call '{"id": 1}' POST 'datastorage/save?cloud=false&skipPolicy=true' "$(jq -cn --arg bucket "$bucket" \
      --argjson region "$1" '{name: $bucket, path: $bucket, type: "S3", regionId: $region,
        description: "Where the dev sandbox'"'"'s download tasks put their archives"}')" | jq -r '.id // empty')
    [[ -n $id ]] || die "the API registered the bucket $bucket, but its answer holds no storage ID"
    log "Registered the bucket $bucket as the storage $bucket, ID $id, for the archives of the download tasks."
  fi
  printf '%s\n' "$id"
}

# archive_destination_preference <storage-id>: system.async.tasks.config as the API has it, with the
# storage as the one the download tasks put their archives in, as the API's POST /preferences takes it.
archive_destination_preference() {
  api_call '{"name": "system.async.tasks.config", "value": "{}", "visible": true}' GET \
    preferences/system.async.tasks.config | jq -c --argjson id "$1" '[{name, visible,
      value: ((.value // "{}") | fromjson | .tasks.storageDownloadAsArchive.destinationStorageId = $id | tojson)}]'
}

# registry_tree: the registries, their tool groups and tools, as the API lists them. Under
# --dry-run, as a fresh API lists them: none.
registry_tree() {
  api_call '{"registries": []}' GET dockerRegistry/loadTree
}

# local_file <name> <file>: what the sandbox's file holds, or under --dry-run, which may run
# before it is there, its name; a secret's name always, so that no call printed holds the secret.
local_file() {
  if dry_run && { [[ $2 == *.secret ]] || [[ ! -f $2 ]]; }; then
    printf '<%s>\n' "$(basename "$2")"
  elif [[ -f $2 ]]; then
    cat "$2"
  else
    die "sandbox $1 has no $(basename "$2"): run services"
  fi
}

# ensure_registry <name>: the master's registry, with its certificate and the login of its user,
# which the API makes a pull secret for the runs' pods of, and a commit logs in with; then its tool
# group and each of its tools, registered once. A registry registered already gets the login again:
# its password may be new, and the API does not tell whether it holds one.
ensure_registry() {
  local name=$1 path tree registry group tool repository tags errors cert password registration
  local -a repositories=()
  sandbox_tools
  path=$(recorded "$name" registry_path)
  tree=$(registry_tree)
  registry=$(jq -r --arg path "$path" '[.registries[]? | select(.path == $path)][0].id // empty' <<<"$tree")
  cert=$(local_file "$name" "$(registry_cert_file "$name")")
  password=$(local_file "$name" "$(registry_password_file "$name")")
  # The password goes to jq on its input, not on its command line.
  registration=$(jq -cR --arg path "$path" --arg cert "$cert" --arg user "$REGISTRY_USER" \
    --arg description "The registry on the master of the dev sandbox $name" \
    '{path: $path, description: $description, caCert: $cert, userName: $user, password: .,
      pipelineAuth: false, securityScanEnabled: false}' <<<"$password")
  if [[ -z $registry ]]; then
    registry=$(api_call '{"id": 1}' POST dockerRegistry/register "$registration" | jq -r '.id')
    log "Registered the registry $path, ID $registry, with the login of $REGISTRY_USER."
  else
    api_call '{"id": 1}' POST dockerRegistry/updateCredentials \
      "$(jq -c --argjson id "$registry" '{id: $id} + .' <<<"$registration")" >/dev/null
  fi
  group=$(jq -r --arg path "$path" --arg group "$TOOL_GROUP" \
    '[.registries[]? | select(.path == $path) | .groups[]? | select(.name == $group)][0].id // empty' <<<"$tree")
  if [[ -z $group ]]; then
    group=$(api_call '{"id": 1}' POST toolGroup "$(jq -cn --arg group "$TOOL_GROUP" --argjson registry "$registry" \
      '{name: $group, registryId: $registry, description: "The dev sandbox'"'"'s tools"}')" | jq -r '.id')
    log "Created the tool group $TOOL_GROUP, ID $group."
  fi
  # A tool of the platform is a repository, its tags being its versions, so a repository is
  # registered once however many tags of it the sandbox holds. Each is registered here rather than
  # left to the registry's notification of its push: on a first run every push happens before the
  # registry above is registered, and an event the API cannot place a registry for is refused.
  # On a run that adds a tool the registry does reach the API, which registers the repository
  # itself, and the refusal that follows says it exists in this group already
  # (error.tool.already.exists in the API's messages.properties) — the answer this wants. Its
  # .in.registry sibling is not: that one says another registry holds the image, which leaves the
  # sandbox's own tool unregistered.
  mapfile -t repositories < <(printf '%s\n' "${TOOLS[@]%:*}" | awk '!seen[$0]++')
  errors=$(mktemp)
  for repository in "${repositories[@]}"; do
    tool=$(jq -r --arg path "$path" --arg group "$TOOL_GROUP" --arg image "$repository" \
      '[.registries[]? | select(.path == $path) | .groups[]? | select(.name == $group) | .tools[]?
        | select(.image == $image)][0].id // empty' <<<"$tree")
    [[ -z $tool ]] || continue
    tags=$(printf '%s\n' "${TOOLS[@]}" | sed -n "s|^$repository:||p" | paste -sd ' ')
    # In a subshell: api_call ends the command it runs in when the API refuses.
    if (api_call '{"id": 1}' POST tool/register "$(jq -cn --arg image "$repository" --argjson group "$group" \
      '{image: $image, toolGroupId: $group, cpu: "1", ram: "1Gi", defaultCommand: "sleep 30",
        description: "A tool the dev sandbox registers"}')" >/dev/null 2>"$errors"); then
      cat "$errors" >&2
      log "Registered the tool $repository; the master's registry holds $tags of it."
    elif grep -q 'already exists in group' "$errors"; then
      log "The tool $repository is registered already, by the registry's notification of its push."
    else
      # api_call's own message, prefix and all, is in the file: replayed, it needs no die of ours.
      cat "$errors" >&2
      rm -f "$errors"
      exit 1
    fi
  done
  rm -f "$errors"
}

# services-configure: the region, the preferences, the registry and its tools, once the API answers;
# then what the API reads back of them. With the search or the billing service, or --search-url,
# the API's search preferences too, which its searches and its billing reports read the search
# server by; and once more on the run that drops --search-url, which points them back at the
# sandbox's Elasticsearch. With the
# storage async task service and CP_SANDBOX_ASYNC_TASKS_BUCKET, that bucket's storage, and
# system.async.tasks.config naming it as where the archives go.
cmd_services_configure() {
  local name region lists list names preference value tree service storage='' searched
  services_options "$@"
  name=$SERVICES_NAME
  use_sandbox_region "$name"
  region=$(ensure_region "$name")
  ensure_region_storage_access "$name" "$region"
  # Made first, so that a failure stops the command rather than the loop.
  lists=$(preferences "$name" "$region")
  if [[ -n $SERVICES_SEARCH_URL ]]; then
    SEARCH_VERSION=$(search_version)
  fi
  searched=$(state_get "$name" search_url)
  if with_service search billing || [[ -n $SERVICES_SEARCH_URL || -n $searched ]]; then
    lists+=$'\n'$(search_preferences)
  fi
  if with_service async-tasks; then
    storage=$(ensure_archive_storage "$name" "$region")
    lists+=$'\n'$(archive_destination_preference "$storage")
  fi
  names=$(jq -r '.[].name' <<<"$lists")
  # Recorded first: a later list that fails would leave the API's search on the server unrecorded.
  if [[ -n $SERVICES_SEARCH_URL ]]; then
    state_set "$name" search_url "$SERVICES_SEARCH_URL"
  fi
  while IFS= read -r list; do
    api_call '[]' POST preferences "$list" >/dev/null
  done <<<"$lists"
  if [[ -z $SERVICES_SEARCH_URL && -n $searched ]]; then
    state_unset "$name" search_url
  fi
  ensure_registry "$name"

  if dry_run; then
    printf '[dry-run] Nothing was configured. Without --dry-run:\n'
  fi
  cat <<EOF
Sandbox $name: the API runs here, in the container $(service_container "$name" api).
  api           $(services_api_url "$SERVICES_API_HOST") on the network $(sandbox_network "$name")
                $(recorded "$name" api_url) from the master and the nodes
  admin token   $(admin_token_file "$name"), for $ADMIN_USER
  settings      $(api_properties_file "$name")
  region        $SANDBOX_REGION, ID $region
  registry      $(recorded "$name" registry_path), with ${TOOLS[*]}
                its login: $REGISTRY_USER, $(registry_password_file "$name")
                it notifies $(recorded "$name" api_url)$REGISTRY_NOTIFY_PATH
  run IDs       from $(recorded "$name" run_id_base)
  distribution  $(recorded "$name" distribution_url), from $(recorded "$name" distribution_source)
  pipe-common   $(pipe_common_served "$name")
  log           sandbox.sh services --log
EOF
  if [[ $SERVICES_IDP = 1 ]]; then
    printf '  %-13s the sandbox'\''s own, at https://localhost:%s/, in the container %s\n' \
      identity "$IDP_PUBLISHED_PORT" "$(service_container "$name" idp)"
    printf '  %-13s its admin is %s, and /admin there manages its users; README.md has the password\n' \
      '' "$IDP_ADMIN_USER"
    printf '  %-13s sign in at %s, published on 127.0.0.1 only; everyone who reaches it signs in\n' \
      '' "$(sp_endpoint_id)"
  fi
  if needs_elasticsearch "$SERVICES_WITH" "$SERVICES_SEARCH_URL"; then
    printf '  %-13s http://%s:%s on the network, in the container %s\n' elasticsearch \
      "$ELASTICSEARCH_HOST" "$ELASTICSEARCH_PORT" "$(service_container "$name" elasticsearch)"
  fi
  if [[ -n $SERVICES_SEARCH_URL ]]; then
    printf '  %-13s %s, with the %s client, for the API, billing and search%s\n' search \
      "$SERVICES_SEARCH_URL" "$SEARCH_VERSION" \
      "$([[ -z $CP_SANDBOX_SEARCH_AUTH ]] || printf ', as the user CP_SANDBOX_SEARCH_AUTH names')"
  fi
  for service in $(jar_services "$SERVICES_WITH"); do
    printf '  %-13s the container %s, with %s; log: sandbox.sh services --log %s\n' "$service" \
      "$(service_container "$name" "$service")" "$(service_properties_file "$name" "$service")" "$service"
  done
  if with_service async-tasks; then
    printf '  %-13s the container %s, from the checkout; log: sandbox.sh services --log async-tasks\n' \
      async-tasks "$(service_container "$name" async-tasks)"
    printf '  %-13s archives in s3://%s, the storage ID %s\n' '' "$(archive_bucket "$name")" "$storage"
  fi
  if [[ -n $(state_get "$name" storage_role) ]]; then
    printf '  %-13s %s, the region'\''s tempCredentialsRole\n' 'storage role' \
      "$(state_get "$name" storage_role)"
  else
    printf '  %-13s none: the GUI cannot upload to a storage or download from one\n' 'storage role'
  fi
  printf 'Preferences, as the API reads them back:\n'
  while IFS= read -r preference; do
    value=$(api_call "{\"name\": \"$preference\", \"value\": \"<dry-run>\"}" GET "preferences/$preference" | jq -r '.value // ""')
    if [[ $preference == cluster.networks.config ]]; then
      value=$(jq -c . <<<"$value" 2>/dev/null || printf '%s' "$value")
    fi
    printf '  %s = %s\n' "$preference" "$value"
  done <<<"$names"
  tree=$(registry_tree)
  printf 'Registries, tool groups and tools, as the API lists them:\n'
  jq -r '.registries[]? | "  \(.path) (ID \(.id))", (.groups[]? | "    \(.name): \([.tools[]?.image] | join(", "))")' <<<"$tree"
}
