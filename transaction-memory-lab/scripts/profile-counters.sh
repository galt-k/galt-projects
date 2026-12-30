#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ "$(uname -s)" != Darwin ]]; then echo "Darwin process-counter probe requires macOS" >&2; exit 1; fi
./build.sh
if [[ ! -f data/manifest.json ]]; then python3 scripts/generate.py; fi
jdk="$(/usr/libexec/java_home -v 21)"
clang -std=c11 -O2 -Wall -Wextra -Werror -dynamiclib \
  -I"$jdk/include" -I"$jdk/include/darwin" native/process_counters.c \
  -o build/libtransaction_counters.dylib
PYTHONDONTWRITEBYTECODE=1 python3 scripts/profile_counters.py
