#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
repo="${M2_REPO:-$HOME/.m2/repository}"
mkdir -p build/classes
deps=""
for item in org/openjdk/jmh/jmh-core/1.37/jmh-core-1.37.jar \
  org/openjdk/jmh/jmh-generator-annprocess/1.37/jmh-generator-annprocess-1.37.jar \
  org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar \
  net/sf/jopt-simple/jopt-simple/5.0.4/jopt-simple-5.0.4.jar; do
  if [[ ! -r "$repo/$item" ]]; then echo "Missing $item. See README.md." >&2; exit 1; fi
  deps="${deps:+$deps:}$repo/$item"
done
printf '%s\n' "build/classes:$deps" > build/cp
javac --release 21 -cp "$deps" -processorpath "$deps" \
  -processor org.openjdk.jmh.generators.BenchmarkProcessor -d build/classes java/lab/*.java
printf 'Premain-Class: lab.Layout\n' > build/agent.mf
jar --create --file build/layout.jar --manifest build/agent.mf -C build/classes lab/Layout.class
clang++ -std=c++20 -O3 -DNDEBUG -fno-lto -Wall -Wextra -Wpedantic cpp/main.cpp cpp/queries.cpp -o build/scan
java -cp "$(cat build/cp)" org.openjdk.jmh.Main -l
