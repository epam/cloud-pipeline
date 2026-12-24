# shellcheck shell=bash
# Host side of sandbox.sh ui: the platform's GUI, client/ of this checkout, run by its dev server
# (npm start) in a container on the sandbox's network, against the API that services runs there;
# or, for a checkout whose client/ has no dev server, as an older one, built and served by its
# npm run serve, which forwards the GUI's requests to the API itself.
# The dev server and its proxy, client/scripts/dev-proxy.js, listen on every address in the
# container, and their ports are published on 127.0.0.1 only: the proxy makes every request as the
# platform's admin. Sourced by sandbox.sh after common.sh, host.sh, tunnel.sh and services.sh.
# bash 3.2, like them.

# The ports the dev server and its proxy listen on in the container, and the first ones tried
# here: those of verify-client-live, which stay clear of a developer's own npm start.
UI_PORT=3100
UI_PROXY_PORT=9199
# How many ports from each of those ui tries, for a sandbox whose GUI publishes none yet.
UI_PORT_TRIES=50
# The label of the GUI's container that names the ports it publishes here, <gui>,<proxy>.
LABEL_PORTS=cp-sandbox-ports
# dev or serve, as ui_mode tells of the checkout; cmd_ui sets it.
UI_MODE=dev
# Where npm run serve listens in the container, on 127.0.0.1 alone: the entrypoint forwards UI_PORT
# to it.
UI_SERVE_PORT=3101
# The heap of the build npm run serve serves, in MB. The checkout's npm run build asks for 6144,
# which with webpack's own memory is more than Docker Desktop has, on 8 GB, and the build is killed.
UI_BUILD_HEAP_MB=4096
# The API on the sandbox's network, as services runs it, under the path the GUI is served on.
UI_API_URL=https://api:9999/pipeline/
UI_PATH=/pipeline/
# The Node version the GUI runs on, as the tag of Node's image.
UI_NVMRC=client/.nvmrc
UI_ENTRYPOINT=/usr/local/bin/ui-entrypoint.sh
UI_FORWARD=/usr/local/bin/ui-forward.js
UI_TOKEN_FILE=/run/cp-sandbox/admin-token.secret
# npm's cache for npm ci, in the local state root, which the developer owns.
NPM_CACHE_DIR_NAME=.npm-cache
UI_WAIT_SECONDS=1200
UI_POLL_SECONDS=5
UI_LOG_LINES=40
# What the dev server logs once a compile has ended, as react-dev-utils' createCompiler words it.
UI_COMPILED_PATTERN='Compiled successfully|Compiled with warnings|Failed to compile'
# What npm run serve logs once it listens.
UI_SERVING_PATTERN='[serve] http://'

# ui_image: the Node image of client/.nvmrc.
ui_image() {
  local version
  version=$(tr -d '[:space:]' <"$REPO_ROOT/$UI_NVMRC" 2>/dev/null || true)
  [ -n "$version" ] || die "$UI_NVMRC in $REPO_ROOT names no Node version"
  printf 'node:%s\n' "$version"
}

# ui_mode: dev, where client/package.json has a start script, the dev server; serve, where it has
# a serve script alone, as an older checkout's. It reads the "scripts" block alone: a dependency
# may be named serve too.
ui_mode() {
  local package=$REPO_ROOT/client/package.json scripts
  [ -f "$package" ] || die "client/package.json is not in $REPO_ROOT"
  scripts=$(sed -n '/"scripts"[[:space:]]*:/,/}/p' "$package")
  if printf '%s\n' "$scripts" | grep -E '"start"[[:space:]]*:' >/dev/null; then
    printf 'dev\n'
  elif printf '%s\n' "$scripts" | grep -E '"serve"[[:space:]]*:' >/dev/null; then
    printf 'serve\n'
  else
    die "client/package.json in $REPO_ROOT has neither a start nor a serve script"
  fi
}

# install_client_modules <image>: client/node_modules, installed when it is missing, in the Node
# image, as the calling user, so that what it writes in the checkout stays the user's: with npm ci,
# or, for a checkout without client/package-lock.json, as an older one, with npm install, which
# writes no lock file into it.
install_client_modules() {
  local client=$REPO_ROOT/client cache=$STATE_ROOT/$NPM_CACHE_DIR_NAME
  local -a install=(npm ci)
  [ ! -d "$client/node_modules" ] || return 0
  [ -f "$client/package-lock.json" ] || install=(npm install --no-package-lock)
  log "Installing client/node_modules with ${install[*]}, in $1: several minutes, once for each \
checkout."
  if [ "$HOST_DRY_RUN" = 0 ]; then
    mkdir -p "$cache"
  fi
  docker_change run --rm --user "$(id -u):$(id -g)" --volume "$client:$client" \
    --volume "$cache:$cache" --env HOME=/tmp --env "npm_config_cache=$cache" --workdir "$client" \
    "$1" "${install[@]}" >&2 || die "${install[*]} did not install client/node_modules"
}

# port_in_use <port>: something here answers on 127.0.0.1:<port>.
port_in_use() {
  (: <"/dev/tcp/127.0.0.1/$1") 2>/dev/null
}

# published_ports: the ports here that running containers publish, a space-separated list. Docker
# Desktop answers on one only once the container listens, so port_in_use misses a GUI still
# starting.
published_ports() {
  docker ps --format '{{.Ports}}' | { grep -oE ':[0-9]+->' || true; } | tr -d ':>-' | paste -sd ' ' -
}

# port_taken <port> <taken>: the space-separated <taken> names the port, or something answers on it.
port_taken() {
  case " $2 " in *" $1 "*) return 0 ;; esac
  port_in_use "$1"
}

# free_port <first> <taken>: the first port from <first> that port_taken passes, of UI_PORT_TRIES.
free_port() {
  local port=$1 last=$(($1 + UI_PORT_TRIES))
  while [ "$port" -lt "$last" ]; do
    port_taken "$port" "$2" || { printf '%s\n' "$port"; return 0; }
    port=$((port + 1))
  done
  die "no port is free on 127.0.0.1 from $1 to $((last - 1)): free one, or name one with ui --port"
}

# ui_ports <name> [<port>]: sets UI_HOST_PORT and UI_HOST_PROXY_PORT, where the GUI and its proxy
# are published here. The GUI's is <port> where given. Otherwise both are the ones the sandbox's
# GUI container publishes, while it runs or they are free, so that the GUI keeps its address; or
# else the first free ones from UI_PORT and UI_PROXY_PORT, so that the GUIs of several sandboxes
# run side by side.
ui_ports() {
  local name=$1 port=${2-} ports gui='' proxy='' taken
  ports=$(container_label "$name" ui "$LABEL_PORTS")
  # A GUI that runs without the label publishes the first ports, as ui published every GUI once.
  [ -n "$ports" ] || [ "$(container_state "$name" ui)" != running ] || ports=$UI_PORT,$UI_PROXY_PORT
  taken=$(published_ports)
  case $ports in
    *,*)
      gui=${ports%,*} proxy=${ports#*,}
      if [ "$(container_state "$name" ui)" != running ] &&
        { port_taken "$gui" "$taken" || port_taken "$proxy" "$taken"; }; then
        gui='' proxy=''
      fi
      ;;
  esac
  if [ -n "$port" ]; then
    # Checked before start_ui removes the GUI that runs, which a port taken would leave removed.
    [ "$port" = "$gui" ] || ! port_taken "$port" "$taken" ||
      die "--port $port is taken: something answers on it, or a container publishes it"
    gui=$port
    [ -n "$proxy" ] && [ "$proxy" != "$port" ] || proxy=$(free_port "$UI_PROXY_PORT" "$taken $port")
  elif [ -z "$gui" ]; then
    gui=$(free_port "$UI_PORT" "$taken")
    proxy=$(free_port "$UI_PROXY_PORT" "$taken $gui")
  fi
  UI_HOST_PORT=$gui UI_HOST_PROXY_PORT=$proxy
}

# ui_progress <log>: compiled, failed or starting, as the dev server's log tells of its last
# compile, or that none has ended yet. In serve mode, compiled once npm run serve listens too.
ui_progress() {
  case $(printf '%s\n' "$1" | { grep -oE "$UI_COMPILED_PATTERN" || true; } | tail -n 1) in
    'Failed to compile') printf 'failed\n' ;;
    Compiled*)
      if [ "$UI_MODE" = serve ] &&
        ! printf '%s\n' "$1" | grep -F "$UI_SERVING_PATTERN" >/dev/null; then
        printf 'starting\n'
      else
        printf 'compiled\n'
      fi
      ;;
    *) printf 'starting\n' ;;
  esac
}

# show_ui_log <name>: the end of the dev server's log, on stderr. It holds no secret.
show_ui_log() {
  log "The last lines of the log of $(service_container "$1" ui):"
  docker logs --tail "$UI_LOG_LINES" "$(service_container "$1" ui)" 2>&1 | sed 's/^/  | /' >&2 || true
}

# wait_for_ui <name>: until a compile of the dev server's has ended, up to UI_WAIT_SECONDS. Fails,
# with the end of its log, when the last compile failed, when the container stops, or when no
# compile ends in time; the container stays.
wait_for_ui() {
  local name=$1 container deadline progress output state
  [ "$HOST_DRY_RUN" = 0 ] || return 0
  container=$(service_container "$name" ui)
  deadline=$((SECONDS + UI_WAIT_SECONDS))
  log "Waiting for the GUI to compile, up to $((UI_WAIT_SECONDS / 60)) minutes: the first compile takes several."
  while :; do
    output=$(docker logs "$container" 2>&1 || true)
    progress=$(ui_progress "$output")
    [ "$progress" = starting ] || break
    state=$(container_state "$name" ui)
    if [ "$state" != running ] || [ "$SECONDS" -ge "$deadline" ]; then
      show_ui_log "$name"
      if [ "$UI_MODE" = serve ] && [ "$state" != running ] &&
        ! printf '%s\n' "$output" | grep -F Compiled >/dev/null; then
        log "A build that stops with no error is one killed for memory: give Docker more, or \
lower UI_BUILD_HEAP_MB in lib/ui.sh."
      fi
      die "the GUI's dev server stopped, or did not compile in $((UI_WAIT_SECONDS / 60)) minutes; its \
container $container stays, for its log: docker logs $container"
    fi
    sleep "$UI_POLL_SECONDS"
  done
  if [ "$progress" = failed ]; then
    show_ui_log "$name"
    [ "$UI_MODE" = dev ] || die "the GUI did not compile; its container $container stays, for its \
log. Once it is fixed, sandbox.sh ui --stop, then ui, builds it again"
    die "the GUI did not compile. Its dev server runs on in $container, and compiles again when a \
file changes; sandbox.sh ui --stop removes it"
  fi
}

# start_ui <name> <image>: the dev server's container, started again when what it starts from has
# changed: the image, the checkout, or how it is run. The admin's token is mounted, alone, for the
# entrypoint to read. The dev proxy answers the GUI's own origin alone, so that no other page in
# the browser reads what it answers as the admin. Every setting of where the proxy listens and
# forwards is given here, empty where unset, since the client's .env files in the checkout set only
# what the environment does not: one there could send the admin's token elsewhere. The ports are
# UI_PORT and UI_PROXY_PORT in the container, and as ui_ports sets them here: the browser reaches
# the proxy, and the dev server's live reload, by the ports here.
start_ui() {
  local name=$1 image=$2 dir=$STATE_ROOT/$1 client=$REPO_ROOT/client container state hash
  local -a options
  container=$(service_container "$name" ui)
  options=(--network "$(sandbox_network "$name")" --publish "127.0.0.1:$UI_HOST_PORT:$UI_PORT")
  [ "$UI_MODE" = serve ] || options+=(--publish "127.0.0.1:$UI_HOST_PROXY_PORT:$UI_PROXY_PORT")
  options+=(--user "$(id -u):$(id -g)" --env HOME=/tmp --workdir "$client"
    --volume "$client:$client" --volume "$dir/admin-token.secret:$UI_TOKEN_FILE:ro"
    --volume "$SKILL_DIR/docker/ui-entrypoint.sh:$UI_ENTRYPOINT:ro"
    --env "SANDBOX_TOKEN_FILE=$UI_TOKEN_FILE" --env "SERVER=$UI_API_URL" --env PROXY_INSECURE=1)
  if [ "$UI_MODE" = serve ]; then
    # The build npm run serve would run, as it runs it, but with a heap Docker Desktop holds; then
    # the server alone. It serves the GUI and forwards the rest to SERVER, on one port, through
    # ui-forward.js, which answers the GUI's origin alone: npm run serve answers any.
    options+=(--volume "$SKILL_DIR/docker/ui-forward.js:$UI_FORWARD:ro" --env "PORT=$UI_SERVE_PORT"
      --env "SANDBOX_FORWARD=$UI_PORT:$UI_SERVE_PORT"
      --env "SANDBOX_ORIGIN=http://localhost:$UI_HOST_PORT" --env "PUBLIC_URL=${UI_PATH%/}"
      --entrypoint bash "$image" "$UI_ENTRYPOINT" bash -c
      "node --max-old-space-size=$UI_BUILD_HEAP_MB scripts/build.js \
&& exec npm run serve -- --skip-build")
  else
    options+=(--env "PROXY_TARGET=${UI_API_URL%"$UI_PATH"}" --env "PROXY_SERVER=http://localhost:$UI_HOST_PROXY_PORT$UI_PATH"
      --env PROXY_HOST=0.0.0.0 --env "PROXY_PORT=$UI_PROXY_PORT" --env "PROXY_CORS_ORIGIN=http://localhost:$UI_HOST_PORT"
      --env PROXY_DISABLED= --env SKIP_DEV_PROXY= --env HOST=0.0.0.0 --env "PORT=$UI_PORT" --env HTTPS=false
      --env CHOKIDAR_USEPOLLING=true --env BROWSER=none
      --entrypoint bash "$image" "$UI_ENTRYPOINT" npm start)
  fi
  hash=$(printf '%s\n' "${options[@]}" | git hash-object --stdin | cut -c1-12)
  state=$(container_state "$name" ui)
  if [ "$state" = running ] && [ "$(container_label "$name" ui "$LABEL_CONFIG")" = "$hash" ]; then
    log "The GUI's container $container is running already, on the same checkout and settings."
    return 0
  fi
  if [ -n "$state" ]; then
    log "Starting the GUI's container $container again: it is $state, or its settings changed."
    docker_change rm --force "$container" >/dev/null
  fi
  docker_change run --detach --init --name "$container" --label "$LABEL_SANDBOX=$name" \
    --label "$LABEL_ROLE=ui" --label "$LABEL_CONFIG=$hash" \
    --label "$LABEL_PORTS=$UI_HOST_PORT,$UI_HOST_PROXY_PORT" "${options[@]}" >/dev/null
}

# cmd_ui [--name <name>] [--port <port>] [--stop] [--dry-run]: runs the GUI of this checkout
# against the sandbox's API, as its admin, or removes its container.
cmd_ui() {
  local name='' port='' stop=0 container image
  while [ $# -gt 0 ]; do
    case $1 in
      --name) name=$(option_value "$1" "${2-}"); shift 2 ;;
      --port)
        port=$(option_value "$1" "${2-}")
        case $port in
          '' | *[!0-9]* | 0*) die "--port $port is not a port number" ;;
        esac
        [ "$port" -ge 1024 ] && [ "$port" -le 65535 ] || die "--port $port is not from 1024 to 65535"
        shift 2
        ;;
      --stop) stop=1; shift ;;
      --dry-run) HOST_DRY_RUN=1; shift ;;
      *) die "ui: unknown option $1" ;;
    esac
  done
  name=$(host_select_sandbox "$name")
  container=$(service_container "$name" ui)
  if [ "$stop" = 1 ]; then
    if [ -z "$(container_state "$name" ui)" ]; then
      printf 'Sandbox %s runs no GUI here.\n' "$name"
      return 0
    fi
    docker_change rm --force "$container" >/dev/null
    if [ "$HOST_DRY_RUN" = 1 ]; then
      printf '[dry-run] Nothing was removed.\n'
    else
      printf 'Stopped the GUI of sandbox %s: removed the container %s.\n' "$name" "$container"
    fi
    return 0
  fi

  if [ "$(container_state "$name" api)" != running ]; then
    [ "$HOST_DRY_RUN" = 1 ] || die "sandbox $name runs no API here: run sandbox.sh services first"
    log "[dry-run] Sandbox $name runs no API here; without --dry-run, ui stops here."
  fi
  if [ ! -f "$STATE_ROOT/$name/admin-token.secret" ]; then
    [ "$HOST_DRY_RUN" = 1 ] || die "sandbox $name has no admin-token.secret: run sandbox.sh services"
    log "[dry-run] Sandbox $name has no admin-token.secret; without --dry-run, ui stops here."
  fi
  UI_MODE=$(ui_mode)
  image=$(ui_image)
  install_client_modules "$image"
  ui_ports "$name" "$port"
  start_ui "$name" "$image"
  wait_for_ui "$name"
  if [ "$HOST_DRY_RUN" = 1 ]; then
    printf '[dry-run] Nothing was started.\n'
    return 0
  fi
  if [ "$UI_MODE" = serve ]; then
    cat <<EOF
Sandbox $name: the GUI of $REPO_ROOT/client, built, is served in the container $container.
  gui    http://localhost:$UI_HOST_PORT$UI_PATH, on 127.0.0.1 only: every request goes to the
         API as its admin, through it, to $UI_API_URL on the network
  log    docker logs $container
  stop   sandbox.sh ui --stop
Its client/ has no dev server, so it does not build again when a file changes: ui --stop, then ui.
EOF
    return 0
  fi
  cat <<EOF
Sandbox $name: the GUI of $REPO_ROOT/client runs in the container $container.
  gui    http://localhost:$UI_HOST_PORT/, on 127.0.0.1 only: every request goes to the API as its admin
  proxy  http://localhost:$UI_HOST_PROXY_PORT$UI_PATH, to $UI_API_URL on the network
  log    docker logs $container
  stop   sandbox.sh ui --stop
It compiles again when a file of client/ changes.
EOF
}
