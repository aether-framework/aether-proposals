#!/bin/bash
#
# Tries the Docker image and compose.yaml for real: starts the server with PostgreSQL, sets it up, signs in, stops it,
# takes it down and up again, and restores a backup into an empty volume with the commands of the README.
#
# Usage: scripts/docker-smoke.sh <tag>
#
# <tag> is a local image ghcr.io/aether-framework/aether-proposals:<tag>. The run uses a Compose project of its own,
# so it never touches an installation on the same machine, and removes what it created.
#
set -euo pipefail

tag="${1:?usage: scripts/docker-smoke.sh <tag>}"
root="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"
port="${SMOKE_PORT:-18080}"
url="http://127.0.0.1:$port"
password='container-smoke-7431'
setup_token='smoke-setup-token'

compose() {
  docker compose --project-name proposals-smoke --project-directory "$root" --file "$root/compose.yaml" \
    --env-file "$work/env" "$@"
}

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

# The state is printed before it is removed; without it a failure on a build machine cannot be explained.
finish() {
  status=$?
  if [ "$status" -ne 0 ]; then
    compose ps --all || true
    compose logs --no-color --tail 200 || true
  fi
  compose down --volumes --timeout 60 >/dev/null 2>&1 || true
  rm -rf "${work:?}"
  exit "$status"
}

# Sends JSON as the browser does: the answer of GET /api/v1/setup sets the token that every change has to repeat.
post() {
  rm -f "$work/cookies"
  curl --silent --show-error --fail --output /dev/null --cookie-jar "$work/cookies" "$url/api/v1/setup"
  token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$work/cookies")"
  [ -n "$token" ] || fail 'GET /api/v1/setup set no XSRF-TOKEN cookie'
  curl --silent --show-error --output /dev/null --write-out '%{http_code}' --cookie "$work/cookies" \
    --header "X-XSRF-TOKEN: $token" --header 'Content-Type: application/json' --data "$2" "$url$1"
}

# The account is in the database: the instance no longer asks for its setup, and the password still signs in.
check_data() {
  curl --silent --show-error --fail "$url/api/v1/setup" | grep -q '"required":false' || fail "$1: the account is gone"
  [ "$(post /api/v1/session "{\"login\":\"smoke\",\"password\":\"$password\"}")" = 200 ] || fail "$1: cannot sign in"
}

# 143 is the exit code of a Java program that ended on SIGTERM; 137 is a kill.
check_stopped() {
  container="$(compose ps --all --quiet app)"
  state="$(docker inspect --format '{{.State.ExitCode}} {{.State.OOMKilled}}' "$container")"
  [ "$state" = '143 false' ] || fail "the server did not stop cleanly: exit code and out-of-memory flag are $state"
  compose logs --no-color app > "$work/log"
  grep -q 'HikariPool-1 - Shutdown completed' "$work/log" || fail 'the server did not close the database'
}

trap finish EXIT

echo '== Compose refuses to start without a database password or a secret key'
printf 'PROPOSALS_VERSION=%s\nPROPOSALS_PORT=%s\nPROPOSALS_SETUP_TOKEN=%s\n' "$tag" "$port" "$setup_token" > "$work/env"
echo "PROPOSALS_SECRET_KEY=$(openssl rand -base64 32)" > "$work/key"
if env -u POSTGRES_PASSWORD -u PROPOSALS_SECRET_KEY docker compose --project-name proposals-smoke \
    --file "$root/compose.yaml" --env-file "$work/env" --env-file "$work/key" config --quiet 2> "$work/refusal"; then
  fail 'compose.yaml is valid without POSTGRES_PASSWORD'
fi
grep -q POSTGRES_PASSWORD "$work/refusal" || fail "the refusal does not name the password: $(cat "$work/refusal")"
echo "POSTGRES_PASSWORD=$(openssl rand -hex 32)" >> "$work/env"
if env -u POSTGRES_PASSWORD -u PROPOSALS_SECRET_KEY docker compose --project-name proposals-smoke \
    --file "$root/compose.yaml" --env-file "$work/env" config --quiet 2> "$work/refusal"; then
  fail 'compose.yaml is valid without PROPOSALS_SECRET_KEY'
fi
grep -q PROPOSALS_SECRET_KEY "$work/refusal" || fail "the refusal does not name the key: $(cat "$work/refusal")"
cat "$work/key" >> "$work/env"

echo '== Start'
compose up --detach --wait --wait-timeout 300
[ "$(curl --silent --show-error --fail "$url/actuator/health")" = '{"status":"UP"}' ] || fail 'the health is not UP'
curl --silent --show-error --fail "$url/" > "$work/page"
grep -qi '<!doctype html>' "$work/page" || fail 'the start page is no HTML'
[ "$(curl --silent --output /dev/null --write-out '%{http_code}' "$url/api/openapi")" = 200 ] \
  || fail 'the API description does not answer'
[ "$(curl --silent --output /dev/null --write-out '%{http_code}' --request POST \
  --header 'Content-Type: application/json' --data '{}' "$url/mcp")" = 401 ] \
  || fail 'the MCP endpoint answers without a token'
[ "$(compose exec -T app id -u)" = 10001 ] || fail 'the server does not run as 10001'
[ -z "$(docker inspect --format '{{range .NetworkSettings.Ports}}{{range .}}{{.HostPort}}{{end}}{{end}}' \
  "$(compose ps --quiet db)")" ] || fail 'the database is published on the host'

echo '== Set up'
[ "$(post /api/v1/setup "{\"username\":\"smoke\",\"displayName\":\"Smoke\",\"password\":\"$password\"}")" = 403 ] \
  || fail 'the setup went through without the setup token'
[ "$(post /api/v1/setup "{\"username\":\"smoke\",\"displayName\":\"Smoke\",\"password\":\"$password\",\"token\":\"$setup_token\"}")" = 201 ] \
  || fail 'the setup was refused'
check_data 'after the setup'

echo '== Back up'
compose exec -T db pg_dump -U proposals -Fc proposals > "$work/proposals.dump"

echo '== Stop, take down, start again'
compose stop app
check_stopped
compose down
compose up --detach --wait --wait-timeout 300
check_data 'after down and up'

echo '== Restore the backup into an empty volume'
compose down --volumes
compose up --detach --wait db
compose exec -T db pg_restore -U proposals -d proposals --exit-on-error < "$work/proposals.dump"
compose up --detach --wait --wait-timeout 300
check_data 'after the restore'

echo 'The image and compose.yaml work.'
