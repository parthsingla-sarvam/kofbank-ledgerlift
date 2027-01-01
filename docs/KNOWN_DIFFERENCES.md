# Known differences between upstream COBOL and Java

This file records every intentional behavior difference between the pinned upstream KofBank COBOL posting path (`cf9e12b20e3c379d7560561806adc0c11536d3d4`) and the Java 17 core. Default policy is behavior parity. Any intentional fix is isolated, documented, and tested. The generated companion report is `reports/parity.md` (`make parity-report`); the rc values, outputs, and test names below match that report.

## Intentional hardening

### Authorization guard (S1)

- **Upstream:** `BGLPST` does not enforce operator authorization. It relies on the surrounding transaction and control-plane layers.
- **Java:** `PostingEngine.post` calls `AuthorizationGuard.authorize` before validation, duplicate check, journal persistence, balances, postings log, audit, or events. The journal requires a non-blank operator and a role in `AuthorizationGuard.ALLOWED_ROLES` (the compatibility default role for legacy records is `OPERATOR`). An accepted journal emits one audit record that includes the supplied operator.
- **Old output** (blank or missing operator accepted by upstream `BGLPST`; upstream has no role field):

```text
RESULT|J00000000001|00|
BALANCE|A00000000001|250000.00|250000.00|0.00|BRL
```

- **New output** (missing or blank operator rejected with rc `20`; no state, audit, or event change):

```text
RESULT|J00000000001|20|OPERATOR REQUIRED
BALANCE|A00000000001|NONE
```

  Disallowed role (`GUEST`, `INTERN`, or `null`) rejected with rc `20`:

```text
RESULT|J00000000001|20|OPERATOR ROLE NOT ALLOWED
BALANCE|A00000000001|NONE
```

  Accepted journal with operator `TEL42` and role `TELLER` returns rc `00` and emits one audit record with `operator=TEL42`, `action=TXN.POST`, `entity=T00000000001`, `corr=CORR1`, `after=POSTED`, `result=00`, plus one event record keyed `T00000000001`.
- **Reason:** security hardening for the modernized boundary. Upstream `BGLPST` has no operator or role check; LedgerLift makes it explicit and records the operator in the audit record.
- **Test:** `AuthorizationGuardTest.missingOperatorIsRejectedWithRc20AndNoStateOrSinkMutation`, `AuthorizationGuardTest.blankOperatorIsRejectedWithRc20AndNoStateOrSinkMutation`, `AuthorizationGuardTest.disallowedRoleIsRejectedWithRc20AndNoStateOrSinkMutation`, `AuthorizationGuardTest.acceptedJournalIncludesOperatorInAuditAndEmitsOneEvent`.

### Null, overflow, and amount-bound guards (S3)

- **Upstream:** COBOL copybook fields are fixed-width and bounded by `PIC S9(15)V99` (`999,999,999,999,999.99`, i.e. `99_999_999_999_999_999` paise). There is no null input, no explicit overflow rejection, and no explicit rc `20` amount-bound rejection at `BGLPST`.
- **Java:** `PostingRules.MAX_AMOUNT_PAISE = 99_999_999_999_999_999L` (re-exported by `PostingValidator.MAX_AMOUNT_PAISE` and `PostingEngine.MAX_AMOUNT_PAISE`). Null journals, null chart-of-accounts sets, null postings, `long` overflow, non-positive amounts, and amounts above the maximum are rejected explicitly with rc `20` and no state change. The exact maximum is accepted.
- **Old output:** not applicable for null, overflow, and maximum-plus-one at the COBOL boundary, because fixed-width records cannot carry nulls and `PIC S9(15)V99` cannot represent `100_000_000_000_000_000` paise or overflow past its field width. For the exact maximum the old output is accepted:

```text
RESULT|J00000000001|00|
BALANCE|A00000000001|999999999999999.99|999999999999999.99|0.00|BRL
```

- **New output:**
  - Exact maximum `99_999_999_999_999_999` paise: `RESULT|J00000000001|00|` (posting log `GLP|1000|D|999999999999999.99|A00000000001|BRL|J1|20261002`).
  - Maximum plus one `100_000_000_000_000_000` paise: `RESULT|J00000000001|20|AMOUNT EXCEEDS MAXIMUM` with no journal, balance, postings-log, stage, audit, or event mutation.
  - Null journal: `ValidationResult(rc=20, message="JOURNAL REQUIRED")`.
  - Null chart-of-accounts set: `ValidationResult(rc=20, message="CHART OF ACCOUNTS REQUIRED")`. (A missing chart-of-accounts file on the engine path keeps upstream rc `35` `CHART OF ACCOUNTS MISSING`.)
  - Null posting: `ValidationResult(rc=20, message="POSTING REQUIRED")`.
  - Overflow (`Long.MAX_VALUE` plus `1` debit sum): `RESULT|J00000000001|20|AMOUNT OVERFLOW` with no state change.
  - Negative amount (preserved parity guard): `RESULT|J00000000001|20|AMOUNT MUST BE POSITIVE` with no state change.
- **Reason:** input safety at the Java boundary, where object references and 64-bit integers need explicit guards that COBOL fixed-width records enforce structurally.
- **Test:** `InputSafetyTest.boundMatchesPicS9Of15V99MaximumInPaise`, `InputSafetyTest.exactMaximumIsAcceptedAtValidationAndPosting`, `InputSafetyTest.maximumPlusOneIsRejectedWithRc20AndNoStateChange`, `InputSafetyTest.longMaxValueIsRejectedWithoutStateChange`, `InputSafetyTest.negativeAndNullGuardsAreRejectedWithRc20AndNoStateChange`, `InputSafetyTest.negativeAmountIsRejectedWithRc20AndNoStateChange`, `PostingValidatorTest.rejectsOverflow`, `PostingEngineTest.rejectsNullJournal`, `PostingEngineTest.rejectsOverflow`.

## Preserved upstream quirks

### CREDCHRG and CREDREF ignore reversal

- **Upstream:** `BTXNPOST` sets `WS-REV = "Y"` for status `RT` or `RV`, but `BUILD-CHARGE` and `BUILD-CHARGE-REF` never call `INVERT-IF-REV`, so a reversal posts in the same direction as the original.
- **Java:** `TransactionPostingMapper.creditCharge` and `creditChargeRefund` ignore the reversal flag for parity. Unlike `CREDFEE`, `CREDDISB`, `CREDREPY`, and `CREDWOFF`, which invert on reversal, these two keep the original debit/credit direction.
- **Old output** (`CREDCHRG`, status `RV`, amount `100.00`, facility `F00000000001`):

```text
POSTING|1|3000|D|100.00|F00000000001|BRL|test|20261002
POSTING|2|2000|C|100.00||BRL|test|20261002
```

  `CREDREF`, status `RV`:

```text
POSTING|1|2000|D|100.00||BRL|test|20261002
POSTING|2|3000|C|100.00|F00000000001|BRL|test|20261002
```

- **New output:** identical lines for both `CREDCHRG` and `CREDREF` (same direction as the non-reversal; no inversion):

```text
POSTING|1|3000|D|100.00|F00000000001|BRL|test|20261002
POSTING|2|2000|C|100.00||BRL|test|20261002
```

```text
POSTING|1|2000|D|100.00||BRL|test|20261002
POSTING|2|3000|C|100.00|F00000000001|BRL|test|20261002
```

- **Reason:** preserve upstream behavior for strict differential parity instead of silently changing a ledger posting rule.
- **Test:** `TransactionPostingMapperTest.mapsCredChrgIgnoresReversal`, `TransactionPostingMapperTest.mapsCredRefIgnoresReversal`.

### Validation error ordering (parity confirmed, not a difference)

- **Upstream:** `BGLPST` `VALIDATE-POSTINGS` does not short-circuit; it checks each posting in order (`UNKNOWN GL ACCOUNT`, then `INVALID DEBIT CREDIT`, then `AMOUNT MUST BE POSITIVE`) across all postings, so the last error encountered wins. `VALIDATE-BALANCE` runs only when that loop left rc `00`.
- **Java:** `PostingEngine.validate` and `PostingEngine.post` use the same last-error-wins loop and then the balance check. The standalone pure helper `PostingValidator` short-circuits on the first error for its unit-level API, but it is not the posting boundary.
- **Old output** (`9999|D|0.00|A00000000001` then `1000|C|100.00|A00000000002`): `RESULT|J00000000001|20|AMOUNT MUST BE POSITIVE`
- **New output:** `RESULT|J00000000001|20|AMOUNT MUST BE POSITIVE`
- **Old output** (`1000|X|100.00|A00000000001` then `9999|C|100.00|A00000000002`): `RESULT|J00000000001|20|UNKNOWN GL ACCOUNT`
- **New output:** `RESULT|J00000000001|20|UNKNOWN GL ACCOUNT`
- **Reason:** parity preserved. Validation error ordering is confirmed parity and is not an open item. The differential golden files contain at most one validation error per journal.
- **Test:** `PostingEngineTest.lastPostingValidationErrorWins`, `PostingEngineTest.validationRunsBeforeDuplicateCheck`.

## Open items

None. The collections audit baseline fix recorded in `docs/UPSTREAM.md` is part of the compatibility patches and is covered by the upstream baseline suite.
