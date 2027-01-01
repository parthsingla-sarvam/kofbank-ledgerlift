# LedgerLift

Proof-carrying modernization of KofBank's COBOL ledger posting path into a pure
Java 17 core, with JML/OpenJML proofs, a mutation gate, differential parity
against the upstream COBOL, and a fixed-seed benchmark.

LedgerLift is a fork of [KofBank](https://github.com/melmonfre/kofbank) pinned
at upstream commit `cf9e12b20e3c379d7560561806adc0c11536d3d4` (GPL-3.0).

## Judge entry points

- `make judge` runs every gate (parity report, Java tests, differential parity,
  OpenJML proofs, mutation gate, benchmark smoke, upstream COBOL tests when
  `cobc` is available, and the evidence staleness check) and prints a PASS/FAIL
  scorecard with links to `evidence/manifest.json`, `reports/mutants.json`,
  `reports/parity.md`, and the benchmark artifacts under `reports/bench/`.
- `make evidence` builds the proof-carrying evidence bundle: hashes of the
  COBOL source, Java source, JML proofs, test vectors, harness scripts, and
  tooling scripts, tool versions, proof and mutation results, benchmark CSV,
  run, and chart hashes, and the AI trace manifest into `evidence/manifest.json`,
  plus the offline static dashboard `reports/index.html`.
- `reports/index.html` is the evidence dashboard: a single self-contained page
  (no server, no network calls, no external assets) showing the mutation matrix,
  proof status, benchmark table and charts, parity cards, and hashed evidence
  links. `make dashboard` regenerates it from the committed manifest and
  reports.
- `demo/index.html` is the product demo frontend for the two-minute video:
  Story, Differential parity, an interactive Mutation Lab, Benchmark, and Trust
  views, driven by real reports and golden outputs. `make demo-page` rebuilds
  its data (`demo/demo-data.js`) from the committed manifest, reports, and
  `demo/golden-outputs.json`.
- `make parity-report` generates `reports/parity.md`, which records the
  intentional hardening differences (S1 authorization guard, S3 input bounds),
  the preserved CREDCHRG/CREDREF reversal quirk, and validation error ordering,
  each with exact old COBOL output, exact new Java output, reason, and covering
  test class and method.
- `make demo` prints the timed two-minute demo script from `docs/DEMO.md`.

## 1. The LedgerLift problem

KofBank is a real, modular GnuCOBOL core banking system. Its ledger posting path
(`BTXNPOST`, `BGLPST`, and the idempotency guard in `BTXNLFC`) validates
double-entry journals, checks duplicates, persists journal-first, updates
balances, appends a postings log, and emits audit and event records. That path
is central to the bank and hard to change safely: the guarantees live in COBOL
code and regression tests, with no machine-checked contracts and no independent
oracle for behavior changes.

LedgerLift modernizes only that posting path into pure Java 17, preserves
upstream behavior (including a documented upstream reversal quirk) unless a
change is an explicit, tested security hardening, and attaches proof-carrying
evidence to the result. The upstream COBOL remains in the tree, unchanged except
for the compatibility patches recorded in `docs/UPSTREAM.md`, and keeps passing
its own regression suite.

## 2. The modernized component

| Upstream COBOL | Responsibility | Java 17 target |
|---|---|---|
| `cobol/transactions/BTXNPOST.cbl` | Maps transaction types and reversals to double-entry postings | `TransactionPostingMapper` |
| `cobol/ledger/BGLPST.cbl` | Validates postings, checks duplicate journal, writes journal first, updates balances, appends postings log | `PostingEngine`, `LedgerState`, `Journal` |
| `cobol/transactions/BTXNLFC.cbl` | Request fingerprint, idempotency, replay, audit/event emission, mark complete or fail | `IdempotencyGuard`, `AuditSink`, `EventSink` |
| `copybooks/BKJRNP.cpy`, `BKPSTT.cpy`, `BTXNPSP.cpy` | Record contracts | Java records and adapters |
| `cobol/transactions/BTXNSTT.cbl` (P1) | Transaction lifecycle state machine | `TransactionLifecycle` |
| `cobol/interest/BINT.cbl` (P1) | Interest rounding on ties | `InterestCalculator` |

The Java 17 core lives under `java/src/main/java/io/ledgerlift/`. Its entry order
mirrors `BGLPST`: `AuthorizationGuard` (S1) runs first and rejects a missing or
blank operator or a role outside the allowed set with rc `20` before any
journal, balance, postings-log, audit, or event mutation; `PostingRules` holds
the pure predicates including the S3 `MAX_AMOUNT_PAISE = 99999999999999999`
bound (the `PIC S9(15)V99` maximum) enforced at validation and posting with rc
`20` and no state change; then validation, duplicate check, journal-first
persistence, balances, postings log, and audit/event emission. Accepted audit
records include the supplied operator. The CLI adapter (`PostingCli`) and the
differential harness are outside the verified core. See `docs/ARCHITECTURE.md`
for the full layout and flow.

## 3. Proof boundary

The verified boundary is the pure Java 17 core. JML contracts live in the Java
source and in `proofs/ProofSuite.java`, and OpenJML ESC (OpenJML 21.0.30 with
Z3) checks them via `tools/run-openjml.sh` and `make verify`. The full property
status, one row per property, is in `docs/PROOF.md`.

- **C1 double-entry balance is proved** by OpenJML: `ProofSuite.c1DoubleEntry`
  and `PostingRules.doubleEntryBalanced` are discharged, and both validation
  paths reject through that same production helper.
- **C2, C3, C4, C5, C6, S1, S2, S3** have JML contracts; their pure rule
  predicates (posting count/amount/debit-credit, duplicate check, signed delta,
  available balance, sequence, authorization predicate, amount bound) are
  proved, while state mutation, sink emission, loop integration, and failure
  atomicity are covered by named JUnit tests and are honestly labeled
  `tested-only`. No test is reported as a proof.
- **P1 helpers**: `InterestCalculator.roundHalfUp` is proved (C8) and
  `TransactionLifecycle` is tested-only (C7); both are documented in
  `docs/PROOF.md`.

Not proved: upstream COBOL, file parsing, indexed storage, CLI output, HTTP,
identity adapters, deployment, full-system behavior, RBI compliance, or zero
bugs. `make evidence` records the proof results and `make evidence-check` fails
if the hashed sources or committed artifacts go stale.

## 4. Parity versus hardening

Default policy is behavior parity with upstream `BGLPST`. The differential
harness runs the same golden journals through upstream COBOL and the Java 17
CLI and matches `4 passed, 0 failed`; the upstream suite still reports
`1627 passed, 0 failed` and concurrency `45 passed, 0 failed`.

Two intentional hardenings are isolated, documented, and tested:

- **S1 authorization guard**: upstream `BGLPST` has no operator or role check.
  Java rejects a missing/blank operator (`20 OPERATOR REQUIRED`) or disallowed
  role (`20 OPERATOR ROLE NOT ALLOWED`) with no state or sink change, and
  records the operator in the accepted audit record.
- **S3 input safety**: null journal/chart/postings, `long` overflow, non-positive
  amounts, and amounts above the `PIC S9(15)V99` maximum
  (`99,999,999,999,999,999` paise) are rejected with rc `20` and no state change;
  the exact maximum is accepted.

The upstream `CREDCHRG`/`CREDREF` reversal quirk is preserved deliberately, and
validation error ordering matches upstream's last-error-wins loop. Full old/new
outputs, reasons, and covering test methods are in `reports/parity.md`
(`make parity-report`) and `docs/KNOWN_DIFFERENCES.md`.

## 5. Mutation gate

`make mutants` seeds the nine defects from the plan (remove balance check,
remove duplicate journal check, flip asset/liability sign, skip postings log
append, skip audit/event emission, allow unauthorized operator, remove amount
bound, allow invalid transaction state transition, change interest rounding on
ties) into temporary copies, runs the Java tests, the OpenJML proof set, and the
relevant upstream COBOL checks, and writes `reports/mutants.json`.

The committed run kills all 9/9 mutants. Tests fail on all 9/9 mutants; 6 of
the 9 mutants also fail the OpenJML proofs (`proof_failed: true`), including
the double-entry balance rule, so 3/9 are caught by tests alone and 9/9 by
tests plus proofs. If any mutant survives or no proof fails, `make mutants`
exits non-zero and writes the report from that run (never a stale report).

## 6. Benchmark

`make bench-smoke` and `make bench` compare upstream GnuCOBOL 3.2.0 and the Java
17 core on one deterministic fixed-seed workload (`harness/bench/run.sh`). Both
implementations consume the same generated workload file and workload id,
record throughput, p50/p95/p99 batch latency, peak RSS, startup time, and
artifact size, and write `reports/bench/raw.csv`, `reports/bench/summary.md`, and
charts under `reports/bench/charts/`. Methodology and limitations are in
`docs/BENCHMARK.md`.

**Proxy limitation:** GnuCOBOL 3.2.0 is a reproducible open-source proxy, not
IBM Enterprise COBOL on z/OS. The COBOL side runs the upstream `BGLPST` path on
local indexed files; the Java side is the in-memory `PostingEngine`. These
numbers characterise these implementations on the recorded host and are not
mainframe throughput.

**Measured scope:** only the `smoke` profile was measured
(`smoke-a1000-j100-p5000-s20260101`: 1000 accounts, 100 journals, 5000 postings,
fixed seed 20260101). The `full` profile from the plan (100,000 accounts,
1,000,000 postings across 20,000 journals, fixed seed, 5 warmup and 10 measured
runs) is implemented and selectable with `make bench` but was not run; no
full-profile numbers are claimed.

Measured smoke results, copied from `reports/bench/summary.md` and derived from
`reports/bench/raw.csv`:

| Metric | Upstream GnuCOBOL | Java 17 core | Delta (Java - GnuCOBOL) |
|---|---:|---:|---:|
| Throughput (postings/s) | 1485.32 | 14543.97 | +13058.65 (+879.2%) |
| p50 batch latency (ms) | 29.017 | 0.120 | -28.897 (-99.6%) |
| p95 batch latency (ms) | 42.060 | 0.268 | -41.792 (-99.4%) |
| p99 batch latency (ms) | 48.845 | 0.377 | -48.468 (-99.2%) |
| Peak RSS (KB) | 19760 | 62244 | +42484 (+215.0%) |
| Startup time (ms) | 233.170 | 250.025 | +16.855 (+7.2%) |
| Artifact size (bytes) | 142109 | 87498 | -54611 (-38.4%) |

Throughput ratio: Java 17 core is 9.79x the GnuCOBOL throughput on this smoke
workload. `smoke` is a regression smoke profile, not a headline benchmark; the
Java window includes about 0.25 s of JVM startup on the recorded Windows/MSYS
host, and peak RSS is sampled from the child working set on Windows/MSYS.

## 7. Limitations

- The proof boundary covers pure Java core helpers under stated preconditions,
  not the whole system. C1 is proved; most full-state properties remain
  tested-only as listed in `docs/PROOF.md`. There is no claim of full-system
  verification, RBI compliance, or zero bugs.
- GnuCOBOL 3.2.0 is a reproducible open-source proxy, not IBM Enterprise COBOL
  on z/OS. The COBOL benchmark does real indexed-file work while the Java side
  is in-memory, so the comparison characterises these two implementations
  rather than a mainframe migration speedup.
- Only the smoke benchmark profile was measured. The full profile is
  implemented but was not run because upstream `BGLPST`'s duplicate check scans
  the whole journal log for every journal (quadratic in journal count).
- The `parity-report`, `evidence`, and `judge` scripts run with bash and assume
  the repository toolchain (GnuCOBOL, JDK 17, Maven, OpenJML); upstream COBOL
  tests are skipped by `make judge` only when `cobc` is unavailable locally and
  run in CI on Ubuntu.
- Intentional hardening (S1, S3) is a deliberate difference from upstream
  `BGLPST`; it is documented in `docs/KNOWN_DIFFERENCES.md` and
  `reports/parity.md`, and the preserved `CREDCHRG`/`CREDREF` reversal behavior
  is upstream parity, not a fix.

## Upstream KofBank

The original KofBank description and run instructions are preserved below.

Banking institution modeled as software. COBOL core first; Kof is the modern
integration layer later. Local development runs on GnuCOBOL with VSAM-like
indexed datasets; the design targets z/OS, CICS, VSAM, DB2, MQ and JCL.

### Run

```
make build
make test
make bank ARGS="account open ACC000000001 C000000001 1000 500000"
make eod
```

LedgerLift additions on top of the upstream commands:

```
make java-test
make differential
make verify
make mutants
make bench-smoke
make bench
make parity-report
make evidence
make dashboard
make demo-page
make evidence-check
make judge
make demo
```

### Layout

```
cobol/foundation   runtime: config, status, keys, hash, journal, lock, audit, idempotency
cobol/customers    party and customer lifecycle
cobol/accounts     account opening and status
cobol/ledger       double-entry chart, journal, postings, trial balance
cobol/transactions transaction lifecycle: create, authorize, post, settle, complete, cancel, reverse, return
cobol/payments     payment lifecycle, rails, return, reversal, reconciliation
cobol/products     effective-dated product catalog and rules
cobol/interest     deterministic interest, compounding and fee calculation
cobol/limits       centralized limit rules and period usage
cobol/reconciliation runs, matching, exceptions, resolution
cobol/batch        end-of-day orchestration
copybooks          shared record layouts
jcl                mainframe job skeletons
operations         operator scripts and runbooks
tests              golden datasets and invariant checks
java               Java 17 posting core, CLI, JUnit tests, JML contracts
proofs             JML proof suite checked by OpenJML
harness            differential, mutation, and benchmark harnesses
reports            parity, mutation, and benchmark reports
evidence           proof-carrying evidence manifest
docs               architecture, proof, benchmark, demo, and AI usage docs
```

### Rules

- COBOL is the core. No business logic outside it.
- No comments in code. The code expresses itself.
- Small files, Unix and KISS.
- Every financial effect is persisted, balanced and auditable.
- Unknown requirements are explicit, never guessed.

Related docs: `docs/ARCHITECTURE.md`, `docs/PROPERTIES.md`, `docs/PROOF.md`,
`docs/BENCHMARK.md`, `docs/KNOWN_DIFFERENCES.md`, `docs/DEMO.md`,
`docs/DEMO_VIDEO.md`, `docs/UPSTREAM.md`, `docs/AI_USAGE.md`.

## License

KofBank is free and open-source software licensed under the **GNU General Public License v3.0 (GPLv3)**.

LedgerLift is a fork of KofBank and remains licensed under GPL-3.0; the
`LICENSE` file is unchanged from upstream.

See the `LICENSE` file for the complete license terms.
