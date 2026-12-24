# shellcheck shell=bash
# shellcheck disable=SC2034 # every constant here is read by another file, which shellcheck cannot see
# Helpers shared by the host scripts and the ones that run in the tools image. The host may be
# macOS, so keep this to bash 3.2: no associative arrays, no mapfile, no ${var,,}.

NAME_PATTERN='^[a-z0-9]([a-z0-9-]{0,38}[a-z0-9])?$'
# The sandbox's local state directory holds the master's kubeconfig under this name.
KUBECONFIG_FILE_NAME=kubeconfig.secret

log() {
  printf '%s\n' "$*" >&2
}

die() {
  printf 'error: %s\n' "$*" >&2
  exit 1
}

# shell_quote <word>: the word as it would have to be typed at a shell prompt.
shell_quote() {
  case $1 in
    '') printf "''" ;;
    *[!A-Za-z0-9_./:=,@+-]*) printf "'%s'" "$(printf '%s' "$1" | sed "s/'/'\\\\''/g")" ;;
    *) printf '%s' "$1" ;;
  esac
}

# print_command <word>...: the words as one command line, each quoted where it needs to be.
print_command() {
  local sep=''
  while [ $# -gt 0 ]; do
    printf '%s%s' "$sep" "$(shell_quote "$1")"
    sep=' '
    shift
  done
  printf '\n'
}

is_positive_int() {
  case $1 in
    '' | *[!0-9]* | 0*) return 1 ;;
  esac
  return 0
}

# option_value <option> <value>: the value given to an option, or an error if there is none.
option_value() {
  case ${2-} in
    '' | --*) die "$1 needs a value" ;;
  esac
  printf '%s\n' "$2"
}

validate_name() {
  [[ $1 =~ $NAME_PATTERN ]] ||
    die "invalid sandbox name '$1': up to 40 lowercase letters, digits and dashes"
}

# The names of a sandbox's objects on the developer's Docker. Containers on the network reach the
# master's Kubernetes API by kube_tunnel_host, the tunnel container's alias there, which the API
# server's certificate carries.
sandbox_network() {
  printf 'cp-sandbox-%s\n' "$1"
}

tunnel_container() {
  printf 'cp-sandbox-%s-tunnel\n' "$1"
}

kube_tunnel_host() {
  printf 'cp-sandbox-%s-master\n' "$1"
}

# service_container <name> <service>: the container of one of the platform's services that
# sandbox.sh services runs for the sandbox (api, db, elasticsearch, billing, search, monitoring).
service_container() {
  printf 'cp-sandbox-%s-%s\n' "$1" "$2"
}

# service_volume <name> <service>: the Docker volume a service keeps its data in.
service_volume() {
  printf 'cp-sandbox-%s-%s\n' "$1" "$2"
}

# The platform's services that sandbox.sh services --with runs besides the API. Those in
# JAR_SERVICES are Spring Boot jars, each with settings of its own, and share an Elasticsearch, on
# the sandbox's network as ELASTICSEARCH_HOST; async-tasks is storage-async-task-service, which runs
# from the checkout's Python code.
OPTIONAL_SERVICES='billing search monitoring async-tasks'
JAR_SERVICES='billing search monitoring'

# The identity provider sandbox.sh services --idp runs: the platform's own cp-idp image, on the
# sandbox's network as IDP_HOST, serving HTTPS on IDP_PORT there and published on
# IDP_PUBLISHED_PORT here, for the browser the sign-in happens in.
IDP_IMAGE=quay.io/lifescience/cloud-pipeline:idp-0.25
# Built for amd64 only, which Docker on an arm64 workstation emulates.
IDP_PLATFORM=linux/amd64
IDP_HOST=idp
IDP_PORT=8080
IDP_PUBLISHED_PORT=8443
# Its users, in a profile database of its own, and the administrator its image adds, which the
# platform's own admin already is.
IDP_PROFILE_DB=/opt/idp/pdb/saml-idp-profiles.json
IDP_ADMIN_USER=pipe_admin
# Where its keys are, in the sandbox's local state, and where its container reads them.
IDP_PKI_DIR_NAME=idp-pki
IDP_PKI_IN_CONTAINER=/opt/idp/pki
# The names its own init script requires of them, and the service provider's certificate beside
# them, which its connection is registered with.
IDP_SSL_KEY_NAME=ssl-private-key.pem
IDP_SSL_CERT_NAME=ssl-public-cert.pem
IDP_SIGNING_KEY_NAME=idp-private-key.pem
IDP_SIGNING_CERT_NAME=idp-public-cert.pem
IDP_SP_CERT_NAME=api-sso-public-cert.pem
# What it leaves in the local state: its metadata, which the API reads in place of fetching any,
# and the service provider's key pair, which the API signs its authentication requests with.
# docker/api-entrypoint.sh carries these three names too, and api-entrypoint-test.sh checks that
# the two agree.
IDP_METADATA_NAME=idp-metadata.xml
API_SSO_KEY_NAME=api-sso-private-key.pem
API_SSO_CERT_NAME=api-sso-public-cert.pem
# The user:password of the search server services --search-url names, in the local state.
# docker/api-entrypoint.sh and docker/service-entrypoint.sh carry this name too, and
# api-entrypoint-test.sh checks that they agree.
SEARCH_AUTH_NAME=search-auth.secret
ELASTICSEARCH_HOST=elasticsearch
ELASTICSEARCH_PORT=9200
# The client the platform's services speak to it with: it is Elasticsearch 6, as the image the
# platform's search starts FROM is, which services-test.sh checks.
ELASTICSEARCH_CLIENT_VERSION=V6

# service_module <service>: the Gradle module an optional service is built from. Its jar is
# build/libs/<module>.jar there, and its settings src/main/resources/application.properties.
service_module() {
  case $1 in
    billing) printf 'billing-report-agent\n' ;;
    search) printf 'elasticsearch-agent\n' ;;
    monitoring) printf 'monitoring-service\n' ;;
    *) die "no service $1; the services are $OPTIONAL_SERVICES" ;;
  esac
}

# jar_services <services>: those of the services, words separated by spaces, that are jars.
jar_services() {
  local service
  for service in $1; do
    case " $JAR_SERVICES " in
      *" $service "*) printf '%s\n' "$service" ;;
    esac
  done | paste -sd ' ' -
}

# needs_elasticsearch <services> <search-url>: whether the optional services need the sandbox's own
# Elasticsearch: monitoring always, as its Elasticsearch is not the platform's search; billing and
# search where services --search-url names no search server for them.
needs_elasticsearch() {
  case " $1 " in
    *" monitoring "*) return 0 ;;
  esac
  [ -z "$2" ] && [ -n "$(jar_services "$1")" ]
}

# optional_services <list>: the services a comma-separated list names, every one for all, as words
# separated by spaces, in the order OPTIONAL_SERVICES has them. Fails on a word that is not one.
optional_services() {
  local word known chosen=' '
  for word in $(printf '%s' "$1" | tr ',' ' '); do
    case " all $OPTIONAL_SERVICES " in
      *" $word "*) ;;
      *) die "--with: no service $word; the services are $OPTIONAL_SERVICES, or all" ;;
    esac
    if [ "$word" = all ]; then
      chosen=" $OPTIONAL_SERVICES "
    else
      chosen="$chosen$word "
    fi
  done
  for known in $OPTIONAL_SERVICES; do
    case $chosen in
      *" $known "*) printf '%s\n' "$known" ;;
    esac
  done | paste -sd ' ' -
}
