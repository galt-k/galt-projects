# Transaction memory lab

One single-threaded query across nine layouts. Sum successful amounts strictly above 100,000 cents, using a signed 64-bit accumulator. Dataset construction, parsing and field-by-field checks are outside the timed scans.

## Start here

Run from this folder on a little-endian machine with OpenJDK 21, Clang with C++20, Python 3.9+ and Bash. The build uses local Maven jars. If any are missing, populate the Maven cache once on a machine with network access.

```bash
for dep in org.openjdk.jmh:jmh-core:1.37 org.openjdk.jmh:jmh-generator-annprocess:1.37 org.apache.commons:commons-math3:3.6.1 net.sf.jopt-simple:jopt-simple:5.0.4; do
  mvn dependency:get -Dartifact="$dep"
done
```

```bash
./lab.sh check
```

This regenerates about 128 MB of inputs on first use. Expect 81 checks. Five edge fixtures cover empty input, threshold boundaries, all failed, all eligible and a sum over 32-bit range. Each language validates every row in order. The Python oracle, frozen checksums and expected results live in scripts/generate.py and checks/manifest.json. The reference verification output is in checks/validation.csv. Fresh results go into build/. Python 3.9.6 was used for the frozen inputs. Generation stops if the manifest changes.

## Write the critical loops yourself

Start with exercise/Practice.java for J1 and exercise/Practice.cpp for C3 and C4. Replace the marked exception in each file with your own scan. The exercises are deliberately unsolved and isolated from the working benchmarks.

```bash
java exercise/Practice.java
./exercise/check-cpp.sh
```

Then compare your solutions with java/lab/Queries.java and cpp/queries.cpp. The C++ exercise replaces only the indirect function in its own binary. To test a different solution in the benchmark, change the corresponding reference function and rerun the checks.

## Controlled data

All variants read one immutable file per size. Seed 20261229. For each size, one quarter of rows fall into each combination of success or failure and above or at/below threshold. Positive amounts range from 1 through 200,000 cents. At 5 million rows, exactly 1,250,000 contribute a total of 187,552,406,054 cents. This synthetic mix is a control, not an estimate of production approvals.

| Layout | Scan | Placement |
|---|---|---|
| J1 / C1 | Parallel primitive arrays or vectors | ID stored separately and unused in query |
| J2 / J3 | Same Java object loop | Construct in logical or permuted order |
| C2 | Contiguous native records | Logical order |
| C3 / C4 | Same pointer loop | Contiguous target storage in logical or permuted order |
| C5 | Vector of owning pointers | Individual allocations in permuted order |
| C6 | Vector of owning pointers | Individual allocations in logical order |

Each row has a logical index and a shuffled slot. For the permuted layouts the loader constructs or writes the record in slot order and puts its reference at the logical index. A scan always observes the original status and amount sequence. The JVM can relocate objects. Allocator order alone cannot prove physical dispersion.

The little-endian header holds eight ASCII bytes TXSCAN01 followed by three int64 values for row count, threshold and exact expected total. Each packed row contains int64 ID, int64 cents, int8 status and int32 slot. Slot metadata is discarded before timing. Array and struct strides are checked separately from timing.

## Experiment commands

```bash
./lab.sh plan    # list the randomized 180-process schedule without timing
./lab.sh pilot   # one block at 5 million rows, excluded from the main study
./lab.sh full    # five randomized blocks, all four sizes
./lab.sh sequential # five paired J2/C6 process blocks at 5 million rows
```

Keep the machine on AC power and record other activity. Review the pilot for warm-up trends before the main study. Retain the timestamped runs directory. Each run saves commands, configuration, source checksums, raw interval logs and a long-form CSV. A COMPLETE marker is written only after every scheduled interval finishes. Pilot and full timings are not included in this checkpoint.

Each cell has a fresh process, one query thread, three one-second warm-up intervals and five one-second measured intervals. JMH returns and consumes a sum and writes fork-level JSON plus GC logs. Java uses a fixed 1 GiB G1 heap. Native Google Benchmark was unavailable. The native harness uses steady_clock, separate compilation without LTO, an observable compiler barrier and explicit sum checks. Clang builds with -O3 -DNDEBUG. The native clock is read per scan, unlike JMH's timed loop. Consider that overhead for short scans. The Java setup and teardown check totals outside timing.

Aggregate intervals to a median per process, then compare the medians across five process rounds. Preserve paired round reductions and their spread. Never treat 25 within-process intervals as 25 independent processes. Distinguish measured timings, estimated bytes, and whole-process memory. This runner does not claim to measure DRAM traffic or hardware counters. See RESEARCH.md for predictions and scope.

## Apple Silicon J1/J2 hardware diagnostic

```bash
./scripts/profile-counters.sh
```

This separate macOS-only runner uses the public proc_pid_rusage RUSAGE_INFO_V4 process-accounting interface with a small JNI library. It reads cumulative CPU cycles and instructions around groups of complete scans. The original JMH benchmarks and canonical dataset are unchanged. Warm-up is 300 full scans, followed by five 40-scan windows in each of three fresh processes per layout. The script checks every total, verifies the frozen inputs, and records raw before/after snapshots, GC/JIT activity, elapsed time, process and query-thread CPU time, and physical footprint. Zero or unavailable hardware counters become blank derived values. Cache misses, stall cycles and DRAM traffic are not exposed by this interface. The other profiler capability probes are retained as separate logs.

The diagnostic output is in runs/*-counters. Use `python3 scripts/audit_counters.py <run-directory>` to independently derive the per-row metrics, CPI and process medians. The initial run had a Mach CPU-time unit correction documented in its archive and RESEARCH.md. Its original raw snapshots were retained. The fixed collector converts ticks to nanoseconds before recording them. The process hardware counters remain process-wide, even when the single query thread accounts for almost all CPU time.

J1/J2 diagnostic timings are supplemental and must never be merged with primary JMH timings.

C6 uses the same owning-pointer aggregation as C5, with allocation and query traversal in logical order. This makes J2/C6 a closer cross-language structural comparison. Actual object addresses remain allocator- and GC-dependent. Use `python3 scripts/audit_sequential.py <run-directory>` to audit the 50 measured interval averages and compute paired results.
