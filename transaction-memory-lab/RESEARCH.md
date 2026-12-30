# The cost of memory representation in Java and C++

Research notebook · 29 December 2026 · Pilot and hardware diagnostic checkpoint

**Decision.** For repeated, single-threaded in-memory transaction scans, is there enough benefit to justify further work on Java data layout or a C++ implementation? This study cannot establish migration costs, production latency or a general language ranking.

| Phase | State | Record or next action |
|---|---|---|
| 1. Formulation | Complete | Scope and business rule below |
| 2. Related work | Initial review complete | Methods selected below |
| 3. Hypotheses | Recorded | Five predictions before timing |
| 4. Model | Storage sizes checked | Cache and bandwidth models remain illustrative |
| 5. Design | Defined | Fixed data, preserved predicate order and planned process rounds |
| 6. Implementation | Verified | Nine reference layouts and 81 correctness checks passed |
| 7. Measurements | Pilot, J1/J2 diagnostic and J2/C6 replication complete | Main multi-size study pending |
| 8. Analysis | In progress | Investigator reviewed all five pilot predictions and challenged cross-language attribution |
| 9. Validity | Pending | Review confounders and scope |
| 10. Communication | Pending | Report, mock Q&A and assessment |

## Research specification

Sum the amounts in cents of all successful transactions strictly above a fixed threshold. Use 64-bit signed IDs and amounts, an 8-bit status and a 64-bit signed accumulator. Require a data range that cannot overflow the accumulator. The timed operation includes scanning, filtering and summation. Exclude generation, loading, construction, shuffling, validation and teardown. Record GC activity and retain elapsed time for pauses occurring during the query.

Study sizes are 10,000, 100,000, 1,000,000 and 5,000,000 rows. The largest is the primary comparison. Smaller sizes describe scaling. Examine layout, indirect access, traversal order, cross-language differences under similar layouts, and changes with size.

## Predictions recorded before timing

For a candidate A against baseline B, the percentage reduction in time is 100 × (1 − median time A / median time B). Use time per complete scan at five million rows after warm-up. A negative percentage means the candidate took longer.

| ID | Candidate | Baseline | Investigator prediction |
|---|---|---|---|
| H1 | J1 | J2 | J1 lower, no magnitude specified |
| H2 | C2 | C3 | C2 takes 20–40% less time |
| H3 | C3 | C4 | C3 takes 10–20% less time |
| H4 | J2 | J3 | J2 takes 10–20% less time |
| H5 | C1 | J1 | C1 takes 5–20% less time |

Evaluate direction and magnitude separately. For example, a precise reduction outside a predicted interval can support the direction while missing the magnitude. Report uncertainty. If uncertainty spans opposite directions, leave the direction unresolved. Timing alone cannot identify a mechanism.

## Storage model

Decimal MB. Each row has 17 bytes of logical data. Estimates assume 8-byte native pointers, 4-byte Java references, 32-byte Java objects and 24-byte native records. The allocation strides were checked in separate diagnostic processes. Each row below describes one standalone representation. Exclude fixed collection headers, unused capacity, temporary copies, allocator bookkeeping and runtime overhead.

| ID | Representation | Bytes per row | Element storage at 5 million |
|---|---|---:|---:|
| J1 | Three Java primitive arrays | 17 | 85 MB |
| J2 | References in construction order | 36 | 180 MB |
| J3 | Shuffled Java references | 36 | 180 MB |
| C1 | Three primitive vectors | 17 | 85 MB |
| C2 | Vector of contiguous records | 24 | 120 MB |
| C3 | Sequential pointers into a contiguous vector | 32 | 160 MB |
| C4 | Permuted pointers into a contiguous vector | 32 | 160 MB |
| C5 | Permuted pointers to separately allocated records | 32 before allocator costs | 160 MB before allocator costs |
| C6 | Sequential pointers to separately allocated records | 32 before allocator costs | 160 MB before allocator costs |

All scans are linear. At N rows, reading both query fields for every record uses 9N logical bytes, or 45 MB at the largest size. If status is tested first and only S successful transactions require amount reads, the logical field demand is N + 8S bytes. Compiler transformations and cache-line transfers can change observed traffic.

For a cold sequential scan reading both fields once with no refetches, the estimated unique cache-line footprint is approximately 45 MB for C1 and 120 MB for C2. At a hypothetical sustained 50 GB/s this gives transfer times of 0.9 and 2.4 ms. The 64-byte line and 50 GB/s figures were teaching examples. Neither was established on this Mac. Repeated scans can reuse cached data. No observed execution times or hardware counter data exist yet.

## Environment observed

| Item | Observation |
|---|---|
| Hardware | MacBook Pro, Apple M1, arm64, four performance and four efficiency cores |
| Memory | 16 GiB installed. macOS memory_pressure reported 49% system-wide free at inspection |
| OS | macOS 27.3.1, build 26C91. Darwin 27.3.0 |
| Power | AC at inspection |
| Java | Homebrew OpenJDK 21.0.10, 64-bit Server VM. Maven 3.9.12 |
| JVM flag check | With -Xms1g -Xmx1g, compressed object and class pointers enabled, 8-byte object alignment, G1 enabled |
| Java tooling | JMH 1.37 core and annotation processor, JOL 0.17 cached locally |
| C++ | Apple Clang 15.0.0, target arm64-apple-darwin27.3.0, CMake 4.4.4 |
| Pending checks | Google Benchmark absent from pkg-config and standard Homebrew paths. Counter support unverified. Direct sysctl cache queries were denied |

Environment checks used sw_vers, uname, system_profiler SPHardwareDataType, memory_pressure -Q, pmset -g batt, java -version, java -Xms1g -Xmx1g -XX:+PrintFlagsFinal -version, mvn -version, clang++ --version and cmake --version.

## Measurement protocol before the pilot

1. Use one canonical input per size with a recorded seed, threshold, status distribution and checksum. Check every implementation against an independent exact sum, including empty, equal-to-threshold, all-failed and over-32-bit total cases.
2. Keep the logical sequence identical within each traversal comparison by assigning records to physical slots via a fixed permutation and visiting them in the original logical order. A naive shuffle changes predicate order too. Java placement can change during GC. Separate allocations do not guarantee scattering.
3. Use one query thread, JMH for Java and a separate C++ steady_clock harness because Google Benchmark was unavailable. Current builds use Java 21 with a fixed 1 GiB heap and C++20 with -O3 -DNDEBUG. Consume the sum observably, guard against loop hoisting, and keep all setup outside the timed region.
4. Start with five independent process rounds per configuration, randomize configuration order per round, and use three 1-second warm-up intervals followed by five 1-second measured intervals. Check warm-up stability in a pilot. Log any protocol changes before the main runs. Use wall time in both harnesses.
5. Report median wall time per full scan across process medians, rows/s, individual process medians, their spread and the paired reductions by round. Use process rounds as the independent units. Add rounds if uncertainty prevents interpretation. Avoid claims of statistical significance from a few runs.
6. Record footprint and process memory separately. Collect GC, allocation and supported counter diagnostics outside primary timing runs. Track scheduling and thermal variability. Save raw measurements, command lines, build flags and environment.
7. Timing contrasts have limits. C2 versus C3 introduces a pointer stream and may change generated code. C1 versus J1 compares complete implementations. C5 is exploratory.

## Method references

- [Lion et al., USENIX ATC 2022](https://www.usenix.org/system/files/atc22-lion.pdf) — match algorithms and control flow across languages while documenting implementation choices.
- [Zeuch et al., VLDB 2019](https://www.vldb.org/pvldb/vol12/p516-zeuch.pdf) — relate throughput to hardware measurements when supported.
- [Harizopoulos et al., SIGMOD 2008](https://people.csail.mit.edu/tdanford/6830papers/abadi-OLTP-peformance.pdf) — change one design element at a time and retain a working workload.
- [InfoQ virtual threads case study](https://www.infoq.com/articles/java-virtual-threads-a-case-study/) — revisit when preparing practitioner-facing conclusions.

## Observations and findings

### Phase 6 · Fixed workload

The investigator requested a constant dataset design. For reproducibility, the implementation uses seed 20261229, a threshold of 100,000 cents and exactly equal counts in the four combinations of status and above-threshold outcome. The design is synthetic. Each size has one immutable input verified by SHA-256. Permuted variants change construction or target slot order while preserving the entire logical row sequence. Fields, totals and every permutation are checked outside the timed operation.

| Rows | Successful | Qualifying | Verified sum in cents |
|---:|---:|---:|---:|
| 10,000 | 5,000 | 2,500 | 373,247,949 |
| 100,000 | 50,000 | 25,000 | 3,755,416,083 |
| 1,000,000 | 500,000 | 250,000 | 37,498,086,248 |
| 5,000,000 | 2,500,000 | 1,250,000 | 187,552,406,054 |

All 32 study cases and 40 edge cases passed. The five edge fixtures exercise empty, all-failed, strict threshold, all-qualifying and wider-than-32-bit accumulation. The Python oracle uses arbitrary precision integers. Both implementations use int64 sums.

With short-circuit filtering at the source level, the largest scan needs five million status checks and 2.5 million amount checks. Those fields represent 25 MB of logical demand, compared with 45 MB if every amount were read. Cache lines, generated instructions and hardware traffic require separate evidence.

A Java instrumentation agent reported a 32-byte shallow object and 4-byte reference stride. C++ sizeof reported a 24-byte struct and 8-byte raw and owning pointers. These observations validate the storage model on this build. They do not establish whole-process memory or allocator overhead. The Java agent is excluded from timings.

### Phase 7 · Pilot on 29 December 2026, Pacific time

The pilot ran on AC power in the writable clone at 6bb45f7f. Compared with the published project at 1cccbf1f the only changes in the project tree are the IDE ignore file and workflow guide. Benchmark sources and input definitions match. The run ID 20261230T003412Z-pilot uses UTC.

One fresh measured process per layout, one thread, 5,000,000 rows, three 1-second warm-up intervals and five 1-second measurement intervals. The table shows the median and range of the five interval averages. Throughput is 5 million divided by that median time. No interval was dropped. Exclude these data from the main comparison.

| Layout | Warm-up 1 / 2 / 3 (ms per scan) | Median (ms) | Min–max (ms) | Million rows/s |
|---|---|---:|---:|---:|
| C1 | 16.882 / 16.843 / 16.694 | 16.876 | 16.744–17.234 | 296.3 |
| C2 | 17.335 / 18.674 / 17.209 | 17.103 | 16.832–19.298 | 292.4 |
| C3 | 19.203 / 23.879 / 20.834 | 19.360 | 19.119–19.515 | 258.3 |
| C4 | 39.561 / 44.231 / 40.093 | 39.434 | 38.907–42.671 | 126.8 |
| C5 | 45.212 / 45.894 / 45.294 | 45.229 | 44.058–47.508 | 110.5 |
| J1 | 23.952 / 21.985 / 21.084 | 21.035 | 20.995–21.143 | 237.7 |
| J2 | 29.751 / 28.563 / 28.381 | 28.319 | 27.947–29.178 | 176.6 |
| J3 | 44.086 / 44.135 / 43.369 | 43.777 | 43.534–47.020 | 114.2 |

All 72 checks passed before measurement. The 40 measured intervals matched the harness outputs. Java reported six early GC pauses, all before 0.5 seconds of JVM uptime. None were logged during the measured intervals. The Mac reported no thermal warning before or after the run. There was no direct measurement of CPU core placement, cache misses or memory traffic.

C2 interval averages in order were 17.103, 16.832, 17.283, 19.298 and 17.058 ms. The source of the fourth interval's increase is unknown. These five intervals share a process. They offer no estimate of between-process repeatability. Leave the H1–H5 predictions unchanged.

### Phase 7 · J1 versus J2 hardware counter follow-up

**Investigation objective.** The investigator proposed fewer reference loads as a cause of the Java primitive-array advantage. We recorded a separate diagnostic to distinguish instruction-count effects from changes in average cycles per instruction. The experiment does not independently vary indirection or measure cache misses.

**Protocol.** Apple M1, OpenJDK 21.0.10, same five-million-row canonical dataset and J1/J2 query functions. SHA-256 d03077efb5dd2cb4a5254115ded0e5821cb495358738cbd9ab8788ccb47b9e65. Three fresh JVM processes per layout, 300 warm-up scans, five 40-scan diagnostic windows per process. Each scan checked the expected sum and consumed it through a volatile field. Mac remained on AC and no thermal warning was reported at either endpoint. Each process is an independent unit. The three randomly ordered blocks all happened to run J2 first, so order effects remain possible. Connection to the machine briefly dropped but all six processes and 30 windows completed and were audited. No intervals were excluded.

**Metric provenance.** The public macOS proc_pid_rusage RUSAGE_INFO_V4 interface reads cumulative process CPU cycles and instructions. A JNI snapshot outside each group of scans measures their differences. Record cycles and instructions per transaction, CPI (cycles/instructions), query-thread CPU time, process CPU time, GC counts, JIT compilation time, physical footprint and resident size. These counters include JVM background threads and OS work attributed to the process. xctrace list templates exited with signal 9; powermetrics required root. No privileged configuration was attempted. L1/L2 cache misses, memory stall cycles, actual DRAM traffic and core residency remain unavailable. Page-ins are OS accounting and cannot substitute for cache misses. No values are inferred for unsupported metrics.

**Observed results.** Median of three process medians, each based on five windows. MB uses decimal units.

| Metric | J1 | J2 |
|---|---:|---:|
| Cycles per transaction | 13.3713 | 17.7691 |
| Instructions per transaction | 6.4071 | 8.5658 |
| CPI | 2.0750 | 2.0675 |
| Diagnostic ms per scan | 21.3512 | 28.4945 |
| OS process physical footprint (MB) | 324.55 | 476.35 |
| Measured-window GC collection count (all processes) | 0 | 0 |
| Compilation time delta (sum across measured windows, ms) | 1 | 3 |
| Median process/query-thread CPU-time ratio | 1.0005 | 1.0009 |

Per-process cycles per transaction: J1 13.3784, 13.3713, 13.1202; J2 17.9307, 17.4968, 17.7691. Per-process instructions per transaction: J1 6.4473, 6.4026, 6.4071; J2 8.6728, 8.5658, 8.5335. Every process produced positive counter deltas. J2's median instruction count was 33.7% higher and cycles per row 32.9% higher; CPI was nearly equal (−0.36%). Numerically, the cycle difference follows the extra retired instructions with similar aggregate CPI. This supports investigating extra instructions in the object traversal, including reference addressing, control flow and generated code. It does not isolate pointer indirection or disprove a cache effect. The measured physical footprint includes the runtime and cannot be interpreted as dataset bytes alone. J2 resident memory varied substantially across runs. No measured-window GC was recorded. Primary JMH results remain separate.

**Audit correction.** The first collector incorrectly labeled raw Mach CPU-time ticks as nanoseconds. The observed mach_timebase_info was 125/3. The exact conversion was applied to raw user/system deltas in a separate audit, with original files and source hashes preserved. Hardware cycles and instructions, wall time, and thread CPU time were unaffected. A corrected native implementation was compiled and a short independent smoke run confirmed process/query-thread CPU-time ratio of 1.00575; that smoke is excluded from the table. Use audited-intervals.csv and audited-process-medians.csv in the saved archive. The original derived CPU-time ratio is invalid. Corrected collector now converts ticks and checks process/query-thread time consistency.

**Next investigation.** Inspect compiled query loops or vary access layout in a controlled experiment to determine which instruction differences account for the additional cycles. Cache/memory-stall attribution would require a separate supported counter tool. Results remain specific to these diagnostic processes on this hardware.

### Phase 8 · Sequential object cross-language follow-up

The investigator challenged the broad claim that representation is more important than language choice, observing that the original matrix had no C++ counterpart for sequentially allocated Java objects. The original H1–H5 predictions and eight-layout pilot remain unchanged. C6 was added after the pilot as an exploratory follow-up (no new directional hypothesis was preregistered).

C6 uses the same vector of unique_ptr<Tx> and query function as C5, but allocates each object in logical row order. J2 similarly constructs individual objects in logical row order. Both traverse their contiguous reference/pointer collections in that same order. This holds the query inputs and traversal sequence constant; it does not guarantee identical physical addresses, object size, allocation stride, or generated code. Java compressed references are four bytes and native pointers are eight bytes. The modeled C6 element storage is at least 160 MB at 5M rows, excluding allocator overhead.

The frozen dataset was unchanged. All 81 checks passed (36 study cases and 45 edge cases). For the new comparison, five fresh JVM processes and five fresh C++ processes ran at five million rows using the original harnesses. Every process had three one-second warm-ups and five one-second measured intervals. Three blocks ran J2 before C6 and two ran C6 before J2. All 50 measured intervals were audited. Java GC logs showed 15 pauses, last at 0.277 seconds of JVM uptime, before measured intervals. The system reported AC and no thermal warning during the run and afterward.

| Block | J2 median ms | C6 median ms | C6 time reduction |
|---|---:|---:|---:|
| 1 | 27.541 | 19.403 | 29.55% |
| 2 | 28.950 | 19.324 | 33.25% |
| 3 | 28.126 | 19.289 | 31.42% |
| 4 | 28.142 | 19.205 | 31.75% |
| 5 | 28.080 | 19.355 | 31.07% |
| Median of process medians | 28.126 | 19.324 | 31.29% |

Median paired reduction 31.42%, observed paired range 29.55–33.25%. C6 completed the same workload faster in all five blocks. The measured time difference is stable for this dataset and machine. The comparison remains between complete implementations, including compiler/JIT and allocator/layout differences, with distinct timing harnesses. It does not isolate a pure language-runtime effect. The original J1/C1 and J3/C5 comparisons are still pilot-only, and C6 has not been timed at smaller sizes. A general ranking of language choice and representation is premature.

### Open investigation

Review warm-up and timing variation before starting the main study. The initial eight-layout schedule contained 160 independent process launches. The expanded nine-layout schedule contains 180, grouped into five blocks. Check the eight-case pilot before the main study. The C++ harness reads its monotonic clock after each scan, whereas JMH uses a different loop. This matters for very short operations. Possible core migration, JVM relocation, compiler choices and harness effects remain open threats to validity.
