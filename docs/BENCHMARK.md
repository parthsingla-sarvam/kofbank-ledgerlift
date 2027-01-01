# Benchmark: upstream GnuCOBOL vs Java 17 posting core

This document records how LedgerLift benchmarks the upstream KofBank COBOL
posting path against the modernized Java 17 posting core, the measured smoke
results committed in `reports/bench/raw.csv` and `reports/bench/summary.md`, and
the limits of what those numbers can claim.

## Proxy limitation

**GnuCOBOL 3.2.0 is a reproducible open-source COBOL proxy, not IBM Enterprise
COBOL on z/OS.** The COBOL side runs the upstream `BGLPST` posting path on local
indexed files with its lock wrapper. It does not use z/OS, VSAM, Db2, CICS, or
mainframe hardware. These numbers characterise the two implementations on the
recorded machine and must not be read as mainframe throughput.

## What is compared

- **COBOL (`cobol`)**: the unmodified upstream posting modules `BGLPST`,
  `BJRN`, `BHSH`, `BWR` and the `KFLOCK` native helper, compiled for this
  benchmark with `cobc -O2 -free` (GnuCOBOL 3.2.0) into
  `build/bench/cobol/lib`. `harness/bench/cobol_bench_driver.cbl` reads the
  workload in the golden journal format, submits one journal per `CALL "BGLPST"`
  and records elapsed nanoseconds around that call. The upstream duplicate
  check, journal write, balance updates on indexed files, postings-log append
  and lock wrapper all execute inside the timed call. COBOL state is isolated
  under `build/bench/home` and initialized with `ledger.init` before every run.
- **Java (`java`)**: the Java 17 posting core classes from `java/src/main/java`
  compiled with `javac` (Temurin 17.0.21.1). `harness/bench/BenchJava.java`
  parses the same golden workload format, loads the same chart of accounts
  (`etc/chart.cfg`) and records elapsed nanoseconds around `PostingEngine.post`
  for each journal. The core is the pure in-memory `LedgerState` /
  `PostingEngine` implementation.
- Both drivers consume **the same generated workload file** and the **same
  workload id**, process all journals to completion, and reject nothing. The
  drivers suppress canonical output formatting on both sides so the comparison
  is the posting core rather than display I/O.

## Deterministic fixed-seed workload

`harness/bench/gen_workload.awk` generates the workload with a Park-Miller
pseudo-random generator (state * 16807 mod 2147483647) seeded with a fixed
seed. Intermediate products fit exactly in IEEE-754 doubles, so the generator
emits identical bytes on every awk implementation for the same parameters.

Every journal has 50 balanced postings (25 debit/credit pairs), uses valid
chart-of-accounts codes, positive amounts well inside `PIC S9(15)V99`, unique
journal ids, operator `OP01`, currency `BRL` and business/value date
`20261002`. Accounts are drawn uniformly from the requested account-id space
(`A0000000001` .. `A<accounts>`). Workload id format:
`<profile>-a<accounts>-j<journals>-p<postings>-s<seed>`.

Profiles implemented in `harness/bench/run.sh`:

| Profile | Accounts | Journals | Postings | Seed | Warmup runs | Measured runs | Startup runs |
|---|---:|---:|---:|---:|---:|---:|---:|
| `smoke` | 1,000 | 100 | 5,000 | 20260101 | 1 | 3 | 5 |
| `full` | 100,000 | 20,000 | 1,000,000 | 20260101 | 5 | 10 | 5 |

The `full` profile implements the parameters from `IMPLEMENTATION_PLAN.md`
section 8 and is selectable with `make bench` (`bash harness/bench/run.sh
full`). It was **not** run to completion in the reported environment: the
upstream `BGLPST` duplicate check calls `BJRN` mode `G`, which scans the whole
`journal.log` for every journal. At 20,000 journals of 51 journal-log lines
that is roughly 10.2 billion sequential line reads in one pass, and the smoke
measurement already shows COBOL scaling with journal count (4,197.397 ms
median run for 100 journals in the committed smoke result). A full pass is
projected to take hours per measured run, which
neither the local machine nor the 90-minute CI budget can complete. The
committed benchmark numbers below are therefore from the `smoke` profile only;
no full-profile numbers are claimed.

## Metric definitions

- **Throughput** = postings divided by the median measured wall time of the
  full driver process over the workload (includes process startup, workload
  parsing and the posting core).
- **p50/p95/p99 batch latency** = nearest-rank percentiles of per-journal
  posting-core latency measured inside each driver (`CALL "BGLPST"` vs
  `PostingEngine.post`), pooled over all measured runs. One batch is one journal
  of 50 postings.
- **Peak RSS** = maximum resident set size across measured runs, taken from
  `/usr/bin/time -v` ("Maximum resident set size (kbytes)").
- **Startup time** = median wall time of fresh processes on a minimal
  one-journal workload (2 postings, balanced, same file for both sides).
- **Artifact size** = compiled posting-path artifacts: the COBOL benchmark
  driver plus `BGLPST`, `BJRN`, `BHSH`, `BWR`, `KFLOCK` modules; the Java
  `io.ledgerlift.core` classes plus the `BenchJava` driver class. OS/JVM
  runtimes are excluded on both sides.

## Method

- Single machine, sequential runs with no concurrent benchmark load.
- COBOL artifacts compiled with `cobc -O2`; Java run with fixed JVM flags
  `-Xms256m -Xmx2g`. Tool versions are recorded in `summary.md` and `raw.csv`
  metadata; compiler/runtime version strings are also printed by the harness.
- COBOL `var` state is reset and re-initialized outside the timed region before
  every run (including every warmup and startup run), so every run starts from
  the same initialized chart and empty ledger files. Java starts each run in a
  fresh JVM with an empty in-memory `LedgerState`.
- Warmup runs are executed and discarded; only measured runs feed `raw.csv`.
  Per-run wall time, throughput, peak RSS and sample counts are kept in
  `reports/bench/runs.csv`.
- Wall time is measured in the harness with bash `EPOCHREALTIME` (microsecond
  resolution). Peak RSS comes from GNU `/usr/bin/time -v`.
- `hyperfine` and Python are not assumed; the harness only requires bash, awk,
  coreutils, GNU time (with a `/proc` polling fallback), GnuCOBOL, and JDK 17.
- A driver run that does not report exactly the expected journal/posting counts
  with zero rejections fails the benchmark.
- Charts are generated from `reports/bench/raw.csv` by
  `harness/bench/ChartGen.java` into `reports/bench/charts/`:
  `throughput.svg`, `throughput.png`, `latency.svg`, `latency.png`.
- `reports/bench/summary.md` is generated from `reports/bench/raw.csv` by
  `harness/bench/summarize.awk`; its comparison table and deltas are derived
  directly from the CSV rows.

Run it with:

```bash
make bench-smoke   # smoke profile (CI pull-request gate)
make bench         # full profile (100,000 accounts / 1,000,000 postings / 20,000 journals)
```

Artifacts written by either command:

- `reports/bench/raw.csv` (summary rows per implementation, same workload id)
- `reports/bench/runs.csv` (per-run wall time, throughput, peak RSS)
- `reports/bench/summary.md` (comparison table and deltas)
- `reports/bench/charts/` (throughput and latency charts)

## Measured results (smoke profile)

These are the values recorded in `reports/bench/raw.csv`,
`reports/bench/summary.md` and `reports/bench/charts/` for profile `smoke`:

- Workload ID: `smoke-a1000-j100-p5000-s20260101`
- Workload parameters: 1,000 accounts, 100 journals, 5,000 postings across the
  journals (50 postings per journal), fixed seed 20260101
- Workload SHA-256: `6ff6a32ce80fee62d5e9a19bd89e353d53602831d634a3e7986bcb7a288e5ed0`
- Warmup runs: 1; measured runs: 3; startup runs: 5
- COBOL compiler: cobc (GnuCOBOL) 3.2.0, flags `-O2 (cobc -O2 -free)`
- Java runtime: `openjdk version "17.0.21.1" 2026-11-17`, JVM flags `-Xms256m -Xmx2g`
- Host: `MSYS_NT-10.0-26300 3.6.12-50c44b7c.x86_64`, x86_64, 12 logical CPUs
- Generated (UTC): 2027-01-01T07:55:47Z

| Metric | Upstream GnuCOBOL | Java 17 core | Delta (Java - GnuCOBOL) |
|---|---:|---:|---:|
| Throughput (postings/s) | 1191.21 | 8822.95 | +7631.74 (+640.7%) |
| p50 batch latency (ms) | 39.398 | 0.179 | -39.219 (-99.5%) |
| p95 batch latency (ms) | 74.161 | 0.390 | -73.771 (-99.5%) |
| p99 batch latency (ms) | 100.945 | 0.680 | -100.265 (-99.3%) |
| Peak RSS (KB) | 14028 | 14068 | +40 (+0.3%) |
| Startup time (ms) | 381.702 | 472.087 | +90.385 (+23.7%) |
| Artifact size (bytes) | 142109 | 87329 | -54780 (-38.5%) |

Throughput ratio: Java 17 core is 7.41x the GnuCOBOL throughput on this workload.

Per-run measured wall times from `reports/bench/raw.csv` / `runs.csv`: COBOL
median run 4,197.397 ms (runs 4,156.338 / 4,197.397 / 5,503.366 ms); Java median
run 566.704 ms (runs 536.613 / 566.704 / 623.109 ms). Peak RSS was
14,028 KB for COBOL and 14,068 KB for Java. Checksums and raw values are in
`reports/bench/raw.csv`.

### Reading these numbers

- `smoke` is intentionally small and is a regression smoke profile, not a
  headline benchmark. The Java measured wall time includes a startup of about
  0.47 s on this Windows/MSYS environment, so end-to-end throughput is diluted
  by JVM startup while the per-journal p50 latency (0.179 ms against 39.398 ms)
  shows the pure posting-core difference.
- Smoke measurements varied materially between repeated invocations on this
  host: earlier smoke runs of the same code measured COBOL at 649.46 and
  976.72 postings/s and Java at 2,605.48 and 3,046.86 postings/s, versus the
  committed run above (1,191.21 and 8,822.95 postings/s). Within the committed
  run, measured COBOL throughput ranged from 908.53 to 1,202.98 postings/s and
  Java from 8,024.28 to 9,317.70 postings/s. Use the smoke profile for
  regression checks, not headline claims.
- The COBOL side does real indexed-file work inside `BGLPST` (GL lookup,
  duplicate journal scan, journal append, balance rewrite, postings-log append
  and lock calls), while the Java core is the pure in-memory engine. This is a
  comparison of the upstream posting path against the modernized core, not an
  isolated language microbenchmark.
- Per-journal Java latency includes JIT warmup and GC effects across the pooled
  measured runs (p99 0.680 ms vs p50 0.179 ms in the committed run; larger tail
  spikes were seen in earlier runs).
- Startup times on this host include the MSYS2 process-launch overhead and are
  higher than they would be on a native Linux runner; they are reported as
  measured on the recorded host.
- Artifact sizes exclude the OS COBOL runtime and the JDK, as stated above.
- The full profile is implemented and selectable, but not run here because of
  the upstream quadratic journal-log scan described above. Do not present the
  smoke numbers as full-scale results.
