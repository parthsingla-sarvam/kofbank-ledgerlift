# Proof report

This document maps every P0 property in `docs/PROPERTIES.md` to its JML
contract and its honest evidence status. `proved` means OpenJML ESC discharged
the named contract with zero invalid, timeout, error, or skipped obligations.
`tested-only` means the property is not fully machine-checked; the named JUnit
class and method cover it. A test is never reported as a proof.

## How to run

- Local or CI full proof set: `tools/run-openjml.sh` with no arguments, or
  `make verify` (which calls the same script).
- The script checks the fixed proof set below, writes
  `build/openjml/openjml-esc.log`, and exits non-zero on any unproven
  obligation, timeout, error, or skipped method.
- OpenJML version: 21.0.30 with the Z3 solver pinned in `tools/versions.env`;
  `tools/run-openjml.sh` passes `--prover z3-${Z3_VERSION}` (z3-4.16.0) so the
  proof run uses that pinned solver.

Proof set checked by `tools/run-openjml.sh`:

- `proofs/Trivial.java` (minimal contract)
- `proofs/ProofSuite.java` (property contracts C1, C2, C4, C5, S1, and P1 C8)
- `java/src/main/java/io/ledgerlift/core/PostingRules.java` (production rule
  helpers proved against their contracts)
- `java/src/main/java/io/ledgerlift/core/InterestCalculator.java` (P1 rounding
  helper proved against its contract)

The current run reports `Valid: 27`, `Invalid: 0`, `Timeout: 0`, `Error: 0`,
`Skipped: 0`, `Classes: 4 proved of 4`. `PostingRules` is the production code
called by `PostingValidator`, `PostingEngine`, and `AuthorizationGuard`, so the
proved rules are not a separate toy model.

## Property status

Contract column gives the JML contract file and class/method. For every
`tested-only` row the covering test class and method are named.

| ID | Property | Contract file | Contract class/method | Status | Evidence and covering tests |
|---|---|---|---|---|---|
| C1 | Double-entry balance | proofs/ProofSuite.java | ProofSuite.c1DoubleEntry (contract on PostingRules.doubleEntryBalanced) | proved | OpenJML log validates ProofSuite.c1DoubleEntry and io.ledgerlift.core.PostingRules.doubleEntryBalanced; PostingValidator.validate and PostingEngine.validate reject when this proved rule is false. Covered also by PostingValidatorTest.rejectsUnbalancedJournal and PostingEngineTest.rejectsUnbalancedJournal. |
| C2 | Posting validation | java/src/main/java/io/ledgerlift/core/PostingValidator.java | PostingValidator.validate | tested-only | JML contract on PostingValidator.validate; pure count/amount/dc predicates are additionally proved in ProofSuite.c2PostingValidation but state-unchanged behavior is tested. Covering tests: PostingValidatorTest.acceptsBalancedJournal, PostingValidatorTest.rejectsEmptyJournal, PostingValidatorTest.rejectsMoreThanFiftyPostings, PostingValidatorTest.rejectsUnknownGlAccount, PostingValidatorTest.rejectsInvalidDebitCreditFlag, PostingValidatorTest.rejectsNonPositiveAmount, PostingEngineTest.rejectsUnknownGlAccount, PostingEngineTest.rejectsInvalidDebitCreditFlag, PostingEngineTest.rejectsNonPositiveAmount. |
| C3 | Journal-first atomicity | java/src/main/java/io/ledgerlift/core/PostingEngine.java | PostingEngine.post | tested-only | JML contract on PostingEngine.post and crash seams; covering tests: PostingEngineTest.crashAfterJournalPersistsJournalBeforeBalances, PostingEngineTest.crashAfterBalancesUpdatesBalancesBeforePostings, PostingEngineTest.crashAfterPostingsAppendsPostingsBeforeReturning, PostingEngineTest.recoverAfterJournalCrashCompletesPosting, PostingEngineTest.recoverAfterBalancesCrashDoesNotDoubleUpdateBalances, PostingEngineTest.recoverAfterPostingsCrashIsNoOp. |
| C4 | Idempotency | java/src/main/java/io/ledgerlift/core/IdempotencyGuard.java | IdempotencyGuard.execute | tested-only | JML contract on IdempotencyGuard.execute and PostingEngine.post duplicate guard; pure duplicate check predicate is additionally proved in ProofSuite.c4DuplicateCheckPasses. Covering tests: IdempotencyGuardTest.replayReturnsStoredResultWithoutReexecuting, IdempotencyGuardTest.blankRequestSkipsIdempotency, PostingEngineTest.rejectsDuplicateJournal, PostingEngineTest.validationRunsBeforeDuplicateCheck. |
| C5 | Balance update correctness | proofs/ProofSuite.java | ProofSuite.c5SignedDelta, ProofSuite.c5AvailablePaise, ProofSuite.c5NextSequence | tested-only | JML contracts on the three pure rules are proved by OpenJML and PostingEngine.updateBalances calls them, but the per-posting loop integration is tested, not proved. Covering tests: PostingEngineTest.assetDebitIncreasesAndCreditDecreases, PostingEngineTest.liabilityDebitDecreasesAndCreditIncreases, PostingEngineTest.otherGlTypesLeaveDeltaUnchanged, PostingEngineTest.availableEqualsLedgerMinusBlockedAndPreservesBlocked, PostingEngineTest.sequenceIncrementsOncePerPostingForSameEntity. |
| C6 | Posting and audit completeness | java/src/main/java/io/ledgerlift/core/PostingEngine.java | PostingEngine.post | tested-only | JML contract on PostingEngine.post and emitAccepted; covering integration tests: PostingCompletenessTest.acceptedMultiPostingJournalWritesExactPostingsAndSingleAuditEvent, PostingCompletenessTest.eachAcceptedJournalAddsOneAuditAndOneEventAndOneLinePerPosting, PostingCompletenessTest.rejectedJournalWritesNoPostingsNoAuditAndNoEvent, PostingCompletenessTest.unauthorizedJournalWritesNoPostingsNoAuditAndNoEvent, PostingCompletenessTest.duplicateJournalDoesNotAddSecondPostingsAuditOrEvent, PostingCompletenessTest.crashAfterJournalWritesNoPostingsAuditOrEvent, PostingCompletenessTest.noPostingLogLineExistsWithoutPersistedJournal. |
| S1 | Authorization and operator identity | java/src/main/java/io/ledgerlift/core/AuthorizationGuard.java | AuthorizationGuard.authorize | tested-only | JML contract on AuthorizationGuard.authorize; pure decision predicate is additionally proved in ProofSuite.s1Authorized and PostingRules.authorized, while state/sink immutability and audit operator inclusion are tested. Covering tests: AuthorizationGuardTest.missingOperatorIsRejectedWithRc20AndNoStateOrSinkMutation, AuthorizationGuardTest.blankOperatorIsRejectedWithRc20AndNoStateOrSinkMutation, AuthorizationGuardTest.disallowedRoleIsRejectedWithRc20AndNoStateOrSinkMutation, AuthorizationGuardTest.acceptedJournalIncludesOperatorInAuditAndEmitsOneEvent, AuthorizationGuardTest.authorizationRunsBeforeDuplicateCheckAndValidation. |
| S2 | Replay and payload mismatch | java/src/main/java/io/ledgerlift/core/IdempotencyGuard.java | IdempotencyGuard.execute | tested-only | JML contract on IdempotencyGuard.execute; covering test: IdempotencyGuardTest.payloadMismatchIsRejected. |
| S3 | Input safety | java/src/main/java/io/ledgerlift/core/PostingValidator.java | PostingValidator.validate | tested-only | JML contract on PostingValidator.validate and PostingEngine.validate/post; exact PIC S9(15)V99 maximum predicate is additionally proved in ProofSuite.c2AmountWithinMaximum and PostingRules.amountWithinMaximum. Covering tests: InputSafetyTest.boundMatchesPicS9Of15V99MaximumInPaise, InputSafetyTest.exactMaximumIsAcceptedAtValidationAndPosting, InputSafetyTest.maximumPlusOneIsRejectedWithRc20AndNoStateChange, InputSafetyTest.longMaxValueIsRejectedWithoutStateChange, InputSafetyTest.negativeAndNullGuardsAreRejectedWithRc20AndNoStateChange, PostingValidatorTest.rejectsOverflow. |

## Scope notes on proved items

- C1 is the P0 posting-rule property discharged by OpenJML on production code:
  `PostingRules.doubleEntryBalanced(debits, credits)` is proved to return true
  exactly when debits equal credits, and both validation paths reject through
  that helper. The journal-level iteration that accumulates totals is covered
  by the named JUnit tests rather than a loop proof.
- C2, C4, C5, and S1 have their pure rule predicates proved by OpenJML, but
  their full statements include state mutation, sink emission, or loop
  behavior that is verified by tests, so the property rows remain honestly
  labeled `tested-only`.
- The P1 mutation targets have minimal pure models and tests:
  - C7 `BTXNSTT` lifecycle: contract on `TransactionLifecycle.apply` in
    `java/src/main/java/io/ledgerlift/core/TransactionLifecycle.java`, status
    tested-only, covered by
    `TransactionLifecycleTest.invalidTransitionsAreRejectedAndNeverProduceNextState`
    and `TransactionLifecycleTest.unknownActionIsRejectedWithUnknownActionMessage`.
  - C8 `BINT` accrual rounding: contract on `InterestCalculator.roundHalfUp` in
    `java/src/main/java/io/ledgerlift/core/InterestCalculator.java`, proved by
    OpenJML through `ProofSuite.c8RoundHalfUp`. The accrual model mirrors
    `BINT` `DO-ACCRUE` (round the exact micro-BRL value half-up to six decimal
    places, then truncate to paise on the MOVE to `INT-INTEREST`) and rejects
    numeric overflow with `IllegalArgumentException("NUMERIC OVERFLOW")`. Covered
    by `InterestCalculatorTest.accrualRoundsMicroBrlHalfUpThenTruncatesToPaise`,
    `InterestCalculatorTest.roundHalfUpHandlesTiesAndNeighbours`, and
    `InterestCalculatorTest.overflowIsRejectedInsteadOfThrowingArithmeticException`.
  - C9 `BLIM` limits are not modernized in this scope: there is no Java model,
    JML contract, or OpenJML proof; the upstream COBOL `tests/test_blim.sh`
    suite is the only evidence.

## Proof boundary

Proved: the pure posting rule helpers and rounding helper listed above under
their stated JML preconditions. Not proved: COBOL upstream, file parsing,
indexed storage, CLI output, HTTP, identity adapters, deployment, full-system
behavior, RBI compliance, or zero bugs. Full details remain in
`docs/PROPERTIES.md`.
