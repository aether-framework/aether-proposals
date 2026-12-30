#!/usr/bin/env bash
#
# Copyright (c) 2026 Splatgames.de Software and Contributors
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
# Runs compose.swarm.yaml as a Docker Swarm stack, the way a Portainer stack on a Swarm environment runs it, with the
# image of the given tag: the stack must deploy, the server must come up once its database answers, take its first-run
# setup, and keep the account across a restart of the server.
#
#   scripts/swarm-smoke.sh <tag>
#
# It turns this machine into a single-node Swarm and leaves the Swarm again at its end, so it belongs on a CI runner.

set -euo pipefail

tag="${1:?usage: scripts/swarm-smoke.sh <tag>}"
root="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"
stack=proposals-swarm
port="${SMOKE_PORT:-18081}"
url="http://127.0.0.1:$port"
password='swarm-smoke-5207'

fail() {
  echo "FAILED: $*" >&2
  exit 1
}

finish() {
  status=$?
  if [ "$status" -ne 0 ]; then
    # docker service logs can wait for tasks that keep restarting, so every look ends after a minute.
    timeout 60 docker stack ps --no-trunc "$stack" || true
    timeout 60 docker service logs --no-task-ids --tail 200 "${stack}_app" || true
    timeout 60 docker service logs --no-task-ids --tail 50 "${stack}_db" || true
  fi
  timeout 120 docker stack rm "$stack" >/dev/null 2>&1 || true
  timeout 60 docker swarm leave --force >/dev/null 2>&1 || true
  rm -rf "${work:?}"
  exit "$status"
}

# Posts JSON with the XSRF token the server hands out, and prints the status code.
post() {
  rm -f "$work/cookies"
  curl --silent --show-error --fail --output /dev/null --cookie-jar "$work/cookies" "$url/api/v1/setup"
  token="$(awk '$6 == "XSRF-TOKEN" { print $7 }' "$work/cookies")"
  [ -n "$token" ] || fail 'GET /api/v1/setup set no XSRF-TOKEN cookie'
  curl --silent --show-error --output /dev/null --write-out '%{http_code}' --cookie "$work/cookies" \
    --header "X-XSRF-TOKEN: $token" --header 'Content-Type: application/json' --data "$2" "$url$1"
}

# Waits until the server reports itself and its database ready; Swarm restarts it until the database answers.
wait_up() {
  for _ in $(seq 1 120); do
    if curl --silent --fail "$url/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; then
      return 0
    fi
    sleep 2
  done
  fail "$1: the server did not come up within four minutes"
}

trap finish EXIT

docker swarm init --advertise-addr 127.0.0.1 >/dev/null

echo '== The stack deploys'
export PROPOSALS_VERSION="$tag" PROPOSALS_PORT="$port" PROPOSALS_SETUP_TOKEN='swarm-setup-token'
POSTGRES_PASSWORD="$(openssl rand -hex 32)"
PROPOSALS_SECRET_KEY="$(openssl rand -base64 32)"
export POSTGRES_PASSWORD PROPOSALS_SECRET_KEY
timeout 120 docker stack deploy --resolve-image never --compose-file "$root/compose.swarm.yaml" "$stack"

echo '== The server comes up and takes its first-run setup'
wait_up 'first start'
status="$(post /api/v1/setup \
  "{\"username\":\"smoke\",\"displayName\":\"Smoke\",\"password\":\"$password\",\"token\":\"$PROPOSALS_SETUP_TOKEN\"}")"
[ "$status" = 201 ] || fail "the first-run setup answered $status"

echo '== The account survives a restart of the server'
timeout 300 docker service update --force --quiet "${stack}_app" >/dev/null
wait_up 'after the restart'
curl --silent --show-error --fail "$url/api/v1/setup" | grep -q '"required":false' || fail 'the account is gone'
[ "$(post /api/v1/session "{\"login\":\"smoke\",\"password\":\"$password\"}")" = 200 ] || fail 'cannot sign in'

echo '== compose.swarm.yaml runs as a Swarm stack'
