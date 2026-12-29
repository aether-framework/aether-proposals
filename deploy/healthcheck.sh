#!/bin/bash
#
# The container's health check: healthy when /actuator/health answers 200, which includes the database.
#
# The image has neither curl nor wget, so the request goes through bash's own /dev/tcp.
#
set -euo pipefail

port="${SERVER_PORT:-8080}"

exec 3<>"/dev/tcp/127.0.0.1/${port}"
printf 'GET /actuator/health HTTP/1.1\r\nHost: 127.0.0.1:%s\r\nConnection: close\r\n\r\n' "$port" >&3
read -r -t 8 _ status _ <&3

if [ "$status" != '200' ]; then
  echo "GET /actuator/health answered $status"
  exit 1
fi
