# Architecture

LedgerLift modernizes the KofBank ledger posting path from GnuCOBOL to a pure Java 17 core. The verified boundary is the pure core; file parsing, storage, CLI, HTTP, identity, and deployment stay outside the proof boundary.

## Upstream components in scope

| Upstream COBOL | Responsibility | Java target |
|---|---|---|
| `cobol/transactions/BTXNPOST.cbl` | Maps transaction types and reversals to double-entry postings | `TransactionPostingMapper` |
| `cobol/ledger/BGLPST.cbl` | Validates postings, checks duplicate journal, writes journal first, updates balances, appends postings log | `PostingEngine`, `LedgerState` |
| `cobol/transactions/BTXNLFC.cbl` | Request fingerprint, idempotency, replay, audit/event emission, mark complete or fail | `IdempotencyGuard`, `AuditSink` |
| `copybooks/BKJRNP.cpy`, `BKPSTT.cpy`, `BTXNPSP.cpy` | Record contracts | Java records and adapters |

## Java layout

```text
java/
  pom.xml
  src/main/java/io/ledgerlift/core/
    Posting.java
    Journal.java
    ValidationResult.java
    PostingValidator.java
    TransactionPostingRequest.java
    SplitLeg.java
    TransactionPostingMapper.java
    GlAccount.java
    AccountBalance.java
    PostingLogEntry.java
    LedgerState.java
    PostingEngine.java
    IdempotencyGuard.java
    AuditSink.java
  src/test/java/io/ledgerlift/core/
    PostingValidatorTest.java
    TransactionPostingMapperTest.java
    PostingEngineTest.java
    IdempotencyGuardTest.java
```

The core uses `long` paise with explicit bounds and avoids streams, lambdas, reflection, and `BigDecimal` so the JML/OpenJML prover can reason about it.

## Posting flow

1. `TransactionPostingMapper` maps a transaction request to a `Journal` with double-entry `Posting` lines.
2. `PostingEngine` validates the journal, checks for a duplicate journal ID, persists the journal first, updates balances, and appends one postings-log line per posting.
3. `IdempotencyGuard` fingerprints the request, returns a stored result on replay, and rejects a same-request-ID payload mismatch.
4. `AuditSink` records operator, action, entity, correlation, before/after, and result.

## Proof boundary

Verified:

- Pure Java core logic under stated preconditions.
- Bounded retail amounts.

Not verified:

- Upstream COBOL.
- File parsing, indexed storage, CLI, HTTP, identity adapter, deployment.
- Full-system behavior, RBI compliance, or zero bugs.

## Related documents

- `docs/PROPERTIES.md`: P0/P1 correctness and security properties.
- `docs/KNOWN_DIFFERENCES.md`: intentional differences and preserved upstream quirks.
- `docs/UPSTREAM.md`: upstream commit, baseline, and compatibility patches.
