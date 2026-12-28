# Correctness and security properties

This file freezes the P0 properties for the LedgerLift modernization. The verified core is the pure Java 17 posting path. File parsing, storage, CLI, HTTP, identity, and deployment stay outside the proof boundary.

## Scope

Modernize the KofBank posting path:

- `cobol/transactions/BTXNPOST.cbl`: transaction type and reversal mapping to double-entry postings.
- `cobol/ledger/BGLPST.cbl`: posting validation, duplicate journal check, journal-first persistence, balance updates, and postings log.
- `cobol/transactions/BTXNLFC.cbl`: request fingerprint, idempotency, replay, audit/event emission, and completion/failure marking.

## P0 properties

| ID | Property | Formal statement | Upstream source | Evidence |
|---|---|---|---|---|
| C1 | Double-entry balance | Every accepted journal has sum of debits equal to sum of credits; otherwise rejected | `BGLPST` `VALIDATE-BALANCE` | JML/OpenJML, tests |
| C2 | Posting validation | Count 1 to 50, positive amount, valid GL, valid debit/credit; invalid input leaves state unchanged | `BGLPST` `VALIDATE-POSTINGS` | JML/OpenJML, tests |
| C3 | Journal-first atomicity | Journal is persisted before balances; failed post leaves no partial balance updates; replay recovers | ADR 0003, `BGLPST` | JML state transition, crash tests |
| C4 | Idempotency | Same request or journal ID returns stored result and never double posts | ADR 0004, `BTXNLFC`, `BGLPST` `CHECK-DUPLICATE` | JML/OpenJML, replay tests |
| C5 | Balance update correctness | Asset and liability sign rules are correct; available equals ledger minus blocked; sequence increments once per posting | `BGLPST` `UPDATE-ONE-BALANCE` | JML/OpenJML, tests |
| C6 | Posting and audit completeness | Every accepted journal writes one posting line per posting and one audit/event; no posting without journal | `BGLPST` `APPEND-POSTINGS`, `BTXNLFC` `EMIT-AUDIT` and `EMIT-EVENT` | JML/OpenJML, integration tests |
| S1 | Authorization and operator identity | Privileged posting requires an operator and allowed role; audit includes operator; unauthorized request leaves state unchanged | Gap in upstream `BGLPST`; add Java boundary guard | JML/OpenJML, auth tests |
| S2 | Replay and payload mismatch | Same request ID with a different payload is rejected | `BTXNLFC` `WS-FMISMATCH` | JML/OpenJML, tests |
| S3 | Input safety | Malformed, overflow, or out-of-range input is rejected with no state change | Copybooks and validation paths | JML/fuzz tests |

## P1 properties

| ID | Property | Upstream source | Evidence |
|---|---|---|---|
| C7 | Transaction lifecycle: only allowed state transitions are accepted; invalid transitions are rejected | `BTXNSTT`, ADR 0012 | JML/OpenJML |
| C8 | Interest correctness: accrual, compounding, fee bounds, rounding, and overflow behavior | `BINT`, `tests/test_bint.sh` | JML/OpenJML, tests |
| C9 | Limit correctness: no over-limit consumption; release floors at zero; available equals limit minus used | `BLIM`, `tests/test_blim.sh` | JML/OpenJML, tests |

## Proof boundary

Verified:

- Pure Java core logic under stated preconditions.
- Bounded retail amounts.

Not verified:

- Upstream COBOL.
- File parsing, indexed storage, CLI, HTTP, identity adapter, deployment.
- Full-system behavior, RBI compliance, or zero bugs.

## Baseline note

The Ubuntu baseline with GnuCOBOL 3.2.0 and the compatibility patches is 1624 passed and 3 failed out of 1627 tests. The three failures are in collections audit checks and must be triaged before claiming full upstream parity.
