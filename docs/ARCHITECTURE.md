# Architecture

LedgerLift modernizes the KofBank ledger posting path from GnuCOBOL to a pure
Java 17 core. The verified boundary is the pure core; file parsing, storage,
CLI, HTTP, identity, and deployment stay outside the proof boundary.

## Upstream components in scope

| Upstream COBOL | Responsibility | Java target |
|---|---|---|
| `cobol/transactions/BTXNPOST.cbl` | Maps transaction types and reversals to double-entry postings | `TransactionPostingMapper` |
| `cobol/ledger/BGLPST.cbl` | Validates postings, checks duplicate journal, writes journal first, updates balances, appends postings log | `PostingEngine`, `LedgerState` |
| `cobol/transactions/BTXNLFC.cbl` | Request fingerprint, idempotency, replay, audit/event emission, mark complete or fail | `IdempotencyGuard`, `AuditSink`, `EventSink` |
| `cobol/transactions/BTXNSTT.cbl` (P1) | Transaction lifecycle state machine | `TransactionLifecycle` |
| `cobol/interest/BINT.cbl` (P1) | Interest accrual and rounding on ties | `InterestCalculator` |
| `copybooks/BKJRNP.cpy`, `BKPSTT.cpy`, `BTXNPSP.cpy` | Record contracts | Java records and adapters |

## Java layout

```text
java/
  pom.xml
  src/main/java/io/ledgerlift/cli/
    PostingCli.java
  src/main/java/io/ledgerlift/core/
    Posting.java
    Journal.java
    ValidationResult.java
    PostingValidator.java
    PostingRules.java
    AuthorizationGuard.java
    TransactionPostingRequest.java
    SplitLeg.java
    TransactionPostingMapper.java
    TransactionPostingResult.java
    TransactionResult.java
    GlAccount.java
    AccountBalance.java
    PostingLogEntry.java
    LedgerState.java
    PostingEngine.java
    IdempotencyGuard.java
    IdempotencyRequest.java
    IdempotencyRecord.java
    IdempotencyStore.java
    InMemoryIdempotencyStore.java
    AuditRecord.java
    AuditSink.java
    EventRecord.java
    EventSink.java
    TransactionLifecycle.java
    InterestCalculator.java
  src/test/java/io/ledgerlift/
    core/PostingValidatorTest.java
    core/TransactionPostingMapperTest.java
    core/PostingEngineTest.java
    core/IdempotencyGuardTest.java
    core/AuthorizationGuardTest.java
    core/InputSafetyTest.java
    core/PostingCompletenessTest.java
    core/TransactionLifecycleTest.java
    core/InterestCalculatorTest.java
    cli/PostingCliTest.java
```

The core uses `long` paise with explicit bounds and avoids streams, lambdas,
reflection, and `BigDecimal` so the JML/OpenJML prover can reason about it. The
pure rule predicates and rounding helper live in `PostingRules` and
`InterestCalculator`, which are proved against their JML contracts and called
directly by the production posting path.

## Posting flow

1. `PostingEngine.post` calls `AuthorizationGuard.authorize` first (S1). A
   missing or blank operator is rejected with rc `20` `OPERATOR REQUIRED`; a
   role outside `AuthorizationGuard.ALLOWED_ROLES` (`OPERATOR`, `TELLER`,
   `CLERK`, `SUPERVISOR`, `MANAGER`, `ADMIN`, `OPS`, `BATCH`; `null` role
   rejected) is rejected with rc `20` `OPERATOR ROLE NOT ALLOWED`. The guard
   runs before any journal, balance, postings-log, audit, or event mutation, so
   an unauthorized request leaves ledger state and sinks unchanged. Accepted
   audit records include the supplied operator.
2. `PostingEngine.validate` validates the journal using `PostingRules`:
   posting count 1 to 50, known GL account, `D`/`C` flag, positive amount, the
   S3 amount bound `PostingRules.MAX_AMOUNT_PAISE = 99999999999999999` paise
   (the `PIC S9(15)V99` maximum), checked `long` accumulation (overflow yields
   rc `20` `AMOUNT OVERFLOW`), and debit/credit equality. The amount bound is
   enforced at both the validation boundary (`PostingValidator.validate`,
   `PostingEngine.validate`) and the posting boundary (`PostingEngine.post`
   calls `validate` first), returning rc `20` `AMOUNT EXCEEDS MAXIMUM` with no
   state change; the exact maximum is accepted. Validation error ordering
   matches upstream `BGLPST`: the posting loop does not short-circuit, so the
   last posting error wins, then the balance check runs.
3. `PostingEngine.post` checks for a duplicate journal ID through
   `PostingRules.duplicateCheckPasses`; a duplicate returns rc `22` without
   mutation.
4. `PostingEngine` persists the journal first (`state.appendJournal`, stage
   `J`), updates balances (`PostingRules.signedDelta`,
   `PostingRules.availablePaise`, `PostingRules.nextSequence`, stage `B`), and
   appends one postings-log line per posting (stage `P`). Crash seams are
   deterministic (`CrashPoint`) and `recover` resumes from the persisted stage.
5. `emitAccepted` writes exactly one audit record and one event record per
   accepted journal; rejected and unauthorized journals write none.
   `IdempotencyGuard` fingerprints requests, returns stored results on replay,
   and rejects a same-request-ID payload mismatch (S2).
6. `AuditSink` records operator, action, entity, correlation, before/after, and
   result.

## Proof boundary

The current proof status is tracked in `docs/PROOF.md` (one row per property
C1, C2, C3, C4, C5, C6, S1, S2, S3).

- C1 double-entry balance is **proved** by OpenJML: `ProofSuite.c1DoubleEntry`
  delegates to `PostingRules.doubleEntryBalanced`, and both validation paths
  reject through that same production helper.
- The pure rule predicates for C2, C4, C5, S1, S3 and the P1 rounding helper
  C8 are proved in `ProofSuite.java` / `PostingRules.java` /
  `InterestCalculator.java`.
- State mutation, sink emission, loop integration, crash atomicity, and the
  replay paths remain honestly labeled `tested-only` with named JUnit tests.
- C3 and C6 are tested-only; C7 (`TransactionLifecycle`) is tested-only.

Verified: pure Java core logic under stated preconditions and bounded amounts.
Not verified: upstream COBOL, file parsing, indexed storage, CLI, HTTP,
identity adapter, deployment, full-system behavior, RBI compliance, or zero
bugs.

## Evidence flow

The proof-carrying evidence bundle is generated and checked as follows:

1. `make evidence` runs `tools/evidence.sh`. It hashes the COBOL source, Java
   source, JML proofs, test vectors, harness scripts, and tooling scripts;
   records tool versions, the pinned
   upstream commit `cf9e12b20e3c379d7560561806adc0c11536d3d4`, proof results
   from docs/PROOF.md plus the OpenJML log when present (with per-method timings
   normalized out of the log hash), mutation results from
   `reports/mutants.json`, the benchmark CSV, per-run CSV, and chart hashes, and
   the AI trace manifest path (`docs/AI_USAGE.md`). It writes
   `evidence/manifest.json`, then runs `tools/dashboard.sh` to build the
   self-contained static dashboard `reports/index.html` from the manifest and
   reports. The dashboard presents the mutation matrix, proof status, benchmark
   table and charts, parity cards, and links to the manifest, mutation report,
   parity report, and benchmark artifacts without any server or network
   dependency (`make dashboard` regenerates it on its own; the generated view
   is not itself hashed in the manifest).
2. `make evidence-check` runs `tools/evidence-check.sh`. It re-hashes the same
   COBOL, Java, JML, test-vector, harness, and tooling source groups and the
   committed non-doc artifacts, verifies manifest shape and required keys,
   checks the benchmark CSV hash, and checks the static dashboard links. It
   exits non-zero if any hashed
   source file is added, removed, or modified, or any artifact is stale.
3. CI runs `make evidence-check` in `.github/workflows/ci.yml` on every push
   and pull request, so a stale bundle fails the build.

## Related documents

- `docs/PROPERTIES.md`: P0/P1 correctness and security properties.
- `docs/PROOF.md`: proof status per property.
- `docs/KNOWN_DIFFERENCES.md`: intentional differences and preserved upstream quirks.
- `docs/BENCHMARK.md`: benchmark methodology and measured results.
- `docs/UPSTREAM.md`: upstream commit, baseline, and compatibility patches.
