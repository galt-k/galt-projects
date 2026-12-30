#!/usr/bin/env bash
set -euo pipefail
export PYTHONDONTWRITEBYTECODE=1
cd "$(dirname "$0")"
case "${1:-check}" in
  check|plan|pilot|full|sequential) ;;
  *) echo 'Use check, plan, pilot, full or sequential' >&2; exit 1;;
esac
./build.sh
if [[ ! -f data/manifest.json ]]; then python3 scripts/generate.py; fi
if [[ "${1:-check}" == check ]]; then
  python3 scripts/verify.py
else
  python3 scripts/run.py "$1"
fi
