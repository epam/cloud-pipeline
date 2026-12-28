#!/bin/bash
#
# Entrypoint of the platform's optional services — billing, search and monitoring — that
# sandbox.sh services --with runs in the API's image. Exports the platform admin's token, which
# their settings name as ${CP_API_JWT_ADMIN}, read from its file in the sandbox's local state,
# mounted read-only, and the user:password of the search server services --search-url names,
# where there is one, as ELASTICSEARCH_CLIENT_AUTH, which Spring reads elasticsearch.client.auth
# from before the settings; then runs the command. Neither goes to a file, or to any output.
#
# The environment sandbox.sh sets: SANDBOX_DIR, the sandbox's local state.
set -euo pipefail

: "${SANDBOX_DIR:?}"

TOKEN_FILE=$SANDBOX_DIR/admin-token.secret
# As common.sh names it.
SEARCH_AUTH_FILE=$SANDBOX_DIR/search-auth.secret

if [[ ! -s $TOKEN_FILE ]]; then
  printf 'service-entrypoint: no admin token in %s: run sandbox.sh services\n' "$TOKEN_FILE" >&2
  exit 1
fi
CP_API_JWT_ADMIN=$(tr -d '[:space:]' <"$TOKEN_FILE")
export CP_API_JWT_ADMIN
if [[ -f $SEARCH_AUTH_FILE ]]; then
  ELASTICSEARCH_CLIENT_AUTH=$(<"$SEARCH_AUTH_FILE")
  export ELASTICSEARCH_CLIENT_AUTH
fi

exec "$@"
