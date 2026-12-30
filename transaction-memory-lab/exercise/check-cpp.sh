#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
clang++ -std=c++20 -O3 -DNDEBUG -Dindirect=reference_indirect -c cpp/queries.cpp -o build/others.o
clang++ -std=c++20 -O3 -DNDEBUG -Icpp cpp/main.cpp exercise/Practice.cpp build/others.o -o build/practice
build/practice verify empty failed boundary wide all 10000 100000 1000000 5000000
