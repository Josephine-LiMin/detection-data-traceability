#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
test -e .venv/bin/python || python3 -m venv .venv
.venv/bin/python -m pip install --index-url https://download.pytorch.org/whl/cpu torch==2.7.1+cpu
.venv/bin/python -m pip install -r model/requirements.txt
.venv/bin/python model/download.py "${1:-main}"
