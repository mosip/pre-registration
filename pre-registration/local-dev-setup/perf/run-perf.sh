#!/usr/bin/env bash
# Performance load for Pre-Registration. From pre-registration/local-dev-setup/perf
#
#   ./run-perf.sh mix     [count] [workers]
#   ./run-perf.sh login   [count] [workers]
#   ./run-perf.sh k6      [scenario] [count] [vus]
set -euo pipefail
cd "$(dirname "$0")"

PY=""
if command -v python3 >/dev/null 2>&1; then
  PY=python3
elif command -v python >/dev/null 2>&1; then
  PY=python
fi

need_py() {
  [[ -n "$PY" ]] || { echo "error: Python 3 is required" >&2; exit 1; }
}

usage() {
  cat <<EOF
Local Pre-Registration performance (host :9090)

  ./run-perf.sh mix     [count] [workers]   default 40 8   weighted mix
  ./run-perf.sh login   [count] [workers]
  ./run-perf.sh create  [count] [workers]
  ./run-perf.sh book    [count] [workers]
  ./run-perf.sh edit    [count] [workers]
  ./run-perf.sh rebook  [count] [workers]
  ./run-perf.sh cancel  [count] [workers]
  ./run-perf.sh discard [count] [workers]
  ./run-perf.sh sync    [count] [workers]
  ./run-perf.sh k6      [scenario] [count] [vus]   default mix 40 8
EOF
}

cmd="${1:-help}"
case "$cmd" in
  -h|--help|help) usage ;;
  mix|login|create|book|edit|rebook|cancel|discard|sync)
    need_py
    "$PY" load.py "$cmd" --count "${2:-40}" --workers "${3:-8}"
    ;;
  k6)
    command -v k6 >/dev/null 2>&1 || { echo "error: k6 is required  https://k6.io" >&2; exit 1; }
    k6 run -e SCENARIO="${2:-mix}" -e COUNT="${3:-40}" -e VUS="${4:-8}" k6-scenarios.js
    ;;
  *) echo "error: unknown command '$cmd'" >&2; usage; exit 1 ;;
esac
