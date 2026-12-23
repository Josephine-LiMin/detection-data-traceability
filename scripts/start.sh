#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
if [ "${1:-}" = model ]; then
  exec .venv/bin/python model/server.py
fi
exec java -jar target/trace-1.jar --spring.profiles.active=demo
