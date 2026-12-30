# The cost of memory representation in Java and C++

Research notebook · 29 December 2026 · Implementation checkpoint before performance measurement

**Decision.** For repeated, single-threaded in-memory transaction scans, is there enough benefit to justify further work on Java data layout or a C++ implementation? This study cannot establish migration costs, production latency or a general language ranking.

| Phase | State | Record or next action |
|---|---|---|
| 1. Formulation | Complete | Scope and business rule below |
| 2. Related work | Initial review complete | Methods selected below |
| 3. Hypotheses | Recorded | Five predictions before timing |
| 4. Model | Storage sizes checked | Cache and bandwidth models remain illustrative |
| 5. Design | Defined | Fixed data, preserved predicate order and planned process rounds |
| 6. Implementation | Verified | Eight reference layouts and 72 correctness checks passed |
| 7. Measurements | Pending | Review pilot warm-up, then collect raw measurements |
| 8. Analysis | Pending | Investigator interprets results first, then a targeted follow-up |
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

### Open investigation

No timed experiments have run. The schedule contains 160 independent process launches grouped into five blocks. Check the eight-case pilot before the main study. The C++ harness reads its monotonic clock after each scan, whereas JMH uses a different loop. This matters for very short operations. Possible core migration, JVM relocation, compiler choices and harness effects remain open threats to validity.
